package com.oforomar.radiorecorder.data

import android.content.Context
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.MediaFiles
import com.oforomar.radiorecorder.record.Notifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates downloading finished MP3 episodes from the RadioRecorder server into local
 * MediaStore/SAF storage, deduplicating against already-saved and user-deleted episodes.
 */
object EpisodeSync {
    private val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")
    private const val MIN_FREE_BYTES = 50L * 1024 * 1024
    private const val FINISH_GRACE_MS = 60_000L
    private const val AUTO_SYNC_DAYS = 7
    private const val MAX_AUTO_PER_PROGRAM = 5
    private const val SCHEDULE_CACHE_FRESH_MS = 10L * 60 * 1000
    private const val PROGRESS_EMIT_INTERVAL_MS = 150L
    private const val MS_PER_DAY = 86_400_000L

    data class DownloadProgress(
        val episodeId: String,
        val programId: Long,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = -1L,
        val queued: Boolean = false,
        val token: Long = 0L,
    ) {
        val fraction: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }

    sealed interface DownloadEvent {
        data class Completed(val programId: Long, val episodeId: String, val recording: Recording) : DownloadEvent
        data class Failed(val programId: Long, val episodeId: String, val message: String) : DownloadEvent
    }

    data class SyncState(
        val syncing: Boolean = false,
        val currentTitle: String = "",
        val downloadedCount: Int = 0,
        val totalToDownload: Int = 0,
        val currentBytes: Long = 0L,
        val currentTotalBytes: Long = -1L,
        val lastError: String = "",
        val cancelled: Boolean = false,
    ) {
        val progressFraction: Float?
            get() = if (currentTotalBytes > 0L) (currentBytes.toFloat() / currentTotalBytes.toFloat()).coerceIn(0f, 1f) else null
    }

    data class CustomOccurrence(
        val remoteId: String,
        val airDate: LocalDate,
        val fromMs: Long,
        val toMs: Long,
    )

    private data class QueuedDownload(
        val token: Long,
        val ctx: Context,
        val episode: ServerEpisode,
        val programId: Long,
        val programName: String,
        val folderUri: String,
        val isCustom: Boolean,
    )

    private class ProgressThrottle(
        private val minIntervalMs: Long = PROGRESS_EMIT_INTERVAL_MS,
        private val onEmit: (downloaded: Long, total: Long) -> Unit,
    ) {
        private var lastEmitMs = 0L
        private var lastTotal = -2L

        fun report(downloaded: Long, total: Long) {
            val now = System.currentTimeMillis()
            val isFirst = lastTotal == -2L
            val isDone = total > 0L && downloaded >= total
            if (isFirst || isDone || now - lastEmitMs >= minIntervalMs) {
                lastEmitMs = now
                lastTotal = total
                onEmit(downloaded, total)
            }
        }
    }

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val queueLock = Any()
    private val manualQueue = ArrayDeque<QueuedDownload>()
    private var nextQueueToken = 0L
    private var queueJob: Job? = null
    private var activeManualEpisodeId: String? = null
    private var activeManualToken: Long = 0L
    private val activeManualItemJob = AtomicReference<Job?>(null)
    private val activeManualCall = AtomicReference<Call?>(null)
    private val activeSyncJob = AtomicReference<Job?>(null)
    private val activeSyncCall = AtomicReference<Call?>(null)
    private val activeSyncEpisodeId = AtomicReference<String?>(null)
    private val cancelledTokens = Collections.synchronizedSet(mutableSetOf<Long>())

    @Volatile
    private var syncCancelledByUser = false

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val _activeDownloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, DownloadProgress>> = _activeDownloads.asStateFlow()

    private val _downloadEvents = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 16)
    val downloadEvents: SharedFlow<DownloadEvent> = _downloadEvents.asSharedFlow()

    /**
     * Syncs today's schedule and auto-downloads finished episodes for every enabled program.
     * Safe to invoke from WorkManager or the UI; concurrent calls serialize cleanly.
     */
    suspend fun syncAll(ctx: Context, force: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        syncMutex.withLock {
            syncCancelledByUser = false
            _state.value = SyncState(syncing = true)
            var downloaded = 0
            var totalPlanned = 0
            var firstError: Throwable? = null
            try {
                coroutineScope {
                    val worker = launch {
                        val maxCacheAge = if (force) 0L else SCHEDULE_CACHE_FRESH_MS
                        ScheduleSync.refreshIfOlderThan(appCtx, maxCacheAge)
                            .onFailure { if (firstError == null) firstError = it }
                        if (!isActive || syncCancelledByUser) return@launch
                        ScheduleSync.refreshCatalogIfOlderThan(appCtx, maxCacheAge)
                        if (!isActive || syncCancelledByUser) return@launch

                        val enabled = Repo.programs.value.filter { it.enabled }
                        val lead = Repo.leadMin
                        val trail = Repo.trailMin
                        val nowMs = System.currentTimeMillis()

                        for (originalProgram in enabled) {
                            if (!isActive || syncCancelledByUser) break
                            var p = originalProgram
                            if (p.addedAt > 0L && !p.awaitingSchedule && nowMs < p.addedAt + FINISH_GRACE_MS) {
                                continue
                            }

                            if (p.isSynced) {
                                val syncDays = autoSyncDaysFor(p, nowMs)
                                val episodesRes = runCatching {
                                    ServerClient.fetchEpisodes(
                                        scheduleId = p.scheduleId,
                                        title = p.name,
                                        slotMinutes = if (p.awaitingSchedule) -1 else if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute,
                                        days = syncDays,
                                        leadMin = lead,
                                        trailMin = trail,
                                        radioProgrammeId = p.radioProgrammeId,
                                        singleDailySlot = p.singleDailySlot,
                                    )
                                }
                                val err = episodesRes.exceptionOrNull()
                                if (err is CancellationException) throw err
                                if (episodesRes.isFailure) {
                                    if (firstError == null) firstError = err
                                    continue
                                }
                                val remoteEpisodes = episodesRes.getOrThrow()
                                resolveAwaitingFromEpisodes(p, remoteEpisodes)?.let { resolved ->
                                    p = Repo.upsert(resolved)
                                }
                                val pending = selectPendingScheduleEpisodes(
                                    program = p,
                                    remoteEpisodes = remoteEpisodes,
                                    existingRecordings = Repo.recordings.value,
                                    dismissedIds = Repo.dismissedRemotes(),
                                    inFlightIds = _activeDownloads.value.keys,
                                    maxPerSync = MAX_AUTO_PER_PROGRAM,
                                )
                                totalPlanned += pending.size
                                for (ep in pending) {
                                    if (!isActive || syncCancelledByUser) break
                                    if (ep.episodeId in _activeDownloads.value) continue
                                    if (isAlreadyHandled(ep.episodeId, Repo.recordings.value, Repo.dismissedRemotes())) continue

                                    activeSyncEpisodeId.set(ep.episodeId)
                                    _activeDownloads.update {
                                        it + (ep.episodeId to DownloadProgress(ep.episodeId, p.id))
                                    }
                                    _state.value = _state.value.copy(
                                        currentTitle = p.name,
                                        downloadedCount = downloaded,
                                        totalToDownload = totalPlanned,
                                        currentBytes = 0L,
                                        currentTotalBytes = ep.bytes.takeIf { it > 0L } ?: -1L,
                                    )
                                    val throttle = ProgressThrottle { dl, tot ->
                                        val effectiveTotal = if (tot > 0L) tot else ep.bytes.takeIf { it > 0L } ?: -1L
                                        _activeDownloads.update { map ->
                                            val cur = map[ep.episodeId] ?: return@update map
                                            map + (ep.episodeId to cur.copy(downloadedBytes = dl, totalBytes = effectiveTotal))
                                        }
                                        _state.value = _state.value.copy(
                                            currentBytes = dl,
                                            currentTotalBytes = effectiveTotal,
                                        )
                                    }
                                    try {
                                        val res = downloadEpisodeInternal(
                                            ctx = appCtx,
                                            episode = ep,
                                            programId = p.id,
                                            programName = p.name,
                                            folderUri = p.folderUri,
                                            leadMin = lead,
                                            trailMin = trail,
                                            notify = true,
                                            onProgress = throttle::report,
                                            onCallCreated = { call ->
                                                activeSyncCall.set(call)
                                                if (syncCancelledByUser) call.cancel()
                                            },
                                            isCancelled = { syncCancelledByUser || !isActive },
                                        )
                                        if (res.isSuccess) {
                                            downloaded++
                                            _state.value = _state.value.copy(downloadedCount = downloaded)
                                        } else if (firstError == null && !syncCancelledByUser) {
                                            firstError = res.exceptionOrNull()
                                        }
                                    } finally {
                                        activeSyncCall.set(null)
                                        activeSyncEpisodeId.set(null)
                                        _activeDownloads.update { it - ep.episodeId }
                                        _state.value = _state.value.copy(currentBytes = 0L, currentTotalBytes = -1L)
                                    }
                                }
                            } else {
                                val syncDays = autoSyncDaysFor(p, nowMs)
                                val occurrences = customOccurrences(
                                    program = p,
                                    nowMs = nowMs,
                                    daysBack = syncDays,
                                    leadMin = lead,
                                    trailMin = trail,
                                )
                                val candidates = selectPendingCustomOccurrences(
                                    program = p,
                                    occurrences = occurrences,
                                    existingRecordings = Repo.recordings.value,
                                    dismissedIds = Repo.dismissedRemotes(),
                                    inFlightIds = _activeDownloads.value.keys,
                                    maxPerSync = MAX_AUTO_PER_PROGRAM,
                                )

                                for (occ in candidates) {
                                    if (!isActive || syncCancelledByUser) break
                                    val clipStatusRes = runCatching {
                                        ServerClient.fetchClipStatus(occ.fromMs, occ.toMs)
                                    }
                                    val err = clipStatusRes.exceptionOrNull()
                                    if (err is CancellationException) throw err
                                    if (clipStatusRes.isFailure) {
                                        if (firstError == null) firstError = err
                                        continue
                                    }
                                    val clipStatus = clipStatusRes.getOrThrow()
                                    if (!clipStatus.available) continue
                                    if (occ.remoteId in _activeDownloads.value) continue
                                    if (isAlreadyHandled(occ.remoteId, Repo.recordings.value, Repo.dismissedRemotes())) continue

                                    totalPlanned++
                                    activeSyncEpisodeId.set(occ.remoteId)
                                    _activeDownloads.update {
                                        it + (occ.remoteId to DownloadProgress(occ.remoteId, p.id))
                                    }
                                    _state.value = _state.value.copy(
                                        currentTitle = p.name,
                                        downloadedCount = downloaded,
                                        totalToDownload = totalPlanned,
                                        currentBytes = 0L,
                                        currentTotalBytes = clipStatus.bytes.takeIf { it > 0L } ?: -1L,
                                    )
                                    val throttle = ProgressThrottle { dl, tot ->
                                        val effectiveTotal = if (tot > 0L) tot else clipStatus.bytes.takeIf { it > 0L } ?: -1L
                                        _activeDownloads.update { map ->
                                            val cur = map[occ.remoteId] ?: return@update map
                                            map + (occ.remoteId to cur.copy(downloadedBytes = dl, totalBytes = effectiveTotal))
                                        }
                                        _state.value = _state.value.copy(
                                            currentBytes = dl,
                                            currentTotalBytes = effectiveTotal,
                                        )
                                    }
                                    try {
                                        val res = downloadCustomOccurrenceInternal(
                                            ctx = appCtx,
                                            occ = occ,
                                            programId = p.id,
                                            programName = p.name,
                                            folderUri = p.folderUri,
                                            notify = true,
                                            onProgress = throttle::report,
                                            onCallCreated = { call ->
                                                activeSyncCall.set(call)
                                                if (syncCancelledByUser) call.cancel()
                                            },
                                            isCancelled = { syncCancelledByUser || !isActive },
                                        )
                                        if (res.isSuccess) {
                                            downloaded++
                                            _state.value = _state.value.copy(downloadedCount = downloaded)
                                        } else if (firstError == null && !syncCancelledByUser) {
                                            firstError = res.exceptionOrNull()
                                        }
                                    } finally {
                                        activeSyncCall.set(null)
                                        activeSyncEpisodeId.set(null)
                                        _activeDownloads.update { it - occ.remoteId }
                                        _state.value = _state.value.copy(currentBytes = 0L, currentTotalBytes = -1L)
                                    }
                                }
                            }
                        }
                    }
                    activeSyncJob.set(worker)
                    try {
                        worker.join()
                    } finally {
                        activeSyncJob.set(null)
                        activeSyncCall.set(null)
                        activeSyncEpisodeId.getAndSet(null)?.let { epId ->
                            _activeDownloads.update { it - epId }
                        }
                    }
                }

                if (syncCancelledByUser) {
                    _state.value = SyncState(syncing = false, downloadedCount = downloaded, cancelled = true)
                    return@withLock Result.success(downloaded)
                }

                Repo.lastSyncAt = System.currentTimeMillis()
                val errMsg = firstError?.let { ServerClient.describeError(it) }.orEmpty()
                _state.value = SyncState(syncing = false, downloadedCount = downloaded, lastError = errMsg)
                if (firstError != null && downloaded == 0) Result.failure(firstError!!) else Result.success(downloaded)
            } catch (e: CancellationException) {
                _state.value = SyncState(syncing = false, downloadedCount = downloaded, cancelled = syncCancelledByUser)
                if (syncCancelledByUser) Result.success(downloaded) else throw e
            } catch (e: Exception) {
                val msg = ServerClient.describeError(e)
                _state.value = SyncState(syncing = false, downloadedCount = downloaded, lastError = msg)
                Result.failure(e)
            }
        }
    }

    /**
     * Enqueues a manual episode download on the app-scoped queue. Cancels any running background
     * auto-sync so the user's download gets full bandwidth immediately, and skips duplicates.
     */
    fun enqueueEpisodeDownload(
        ctx: Context,
        episode: ServerEpisode,
        programId: Long,
        programName: String,
        folderUri: String,
        isCustom: Boolean,
    ): Boolean {
        val appCtx = ctx.applicationContext
        val episodeId = episode.episodeId
        if (episodeId.isBlank()) return false

        cancelSync()

        synchronized(queueLock) {
            if (episodeId in _activeDownloads.value) return false
            if (Repo.recordings.value.any { it.remoteId == episodeId && it.uri.isNotEmpty() }) return false
            val token = ++nextQueueToken
            _activeDownloads.update {
                it + (
                    episodeId to DownloadProgress(
                        episodeId = episodeId,
                        programId = programId,
                        downloadedBytes = 0L,
                        totalBytes = episode.bytes.takeIf { b -> b > 0L } ?: -1L,
                        queued = true,
                        token = token,
                    )
                    )
            }
            manualQueue.addLast(
                QueuedDownload(
                    token = token,
                    ctx = appCtx,
                    episode = episode,
                    programId = programId,
                    programName = programName,
                    folderUri = folderUri,
                    isCustom = isCustom,
                ),
            )
            if (queueJob?.isActive != true) {
                queueJob = downloadScope.launch { processManualQueue() }
            }
            return true
        }
    }

    /** Cancels a queued or active download (manual or background auto-sync). */
    fun cancelDownload(episodeId: String) {
        if (episodeId.isBlank()) return
        if (activeSyncEpisodeId.get() == episodeId) {
            cancelSync()
            _activeDownloads.update { it - episodeId }
        }
        var shouldCancelCurrent = false
        var activeTokenToCancel = 0L
        synchronized(queueLock) {
            val iter = manualQueue.iterator()
            while (iter.hasNext()) {
                val item = iter.next()
                if (item.episode.episodeId == episodeId) {
                    iter.remove()
                    cancelledTokens.add(item.token)
                    _activeDownloads.update { map ->
                        val cur = map[episodeId]
                        if (cur != null && cur.token == item.token) map - episodeId else map
                    }
                }
            }
            if (activeManualEpisodeId == episodeId && activeManualToken != 0L) {
                shouldCancelCurrent = true
                activeTokenToCancel = activeManualToken
                cancelledTokens.add(activeTokenToCancel)
                _activeDownloads.update { map ->
                    val cur = map[episodeId]
                    if (cur != null && cur.token == activeTokenToCancel) map - episodeId else map
                }
            }
        }
        if (shouldCancelCurrent) {
            activeManualCall.get()?.cancel()
            activeManualItemJob.get()?.cancel()
        }
    }

    /** Immediately stops any running background auto-sync. */
    fun cancelSync() {
        syncCancelledByUser = true
        activeSyncCall.get()?.cancel()
        activeSyncJob.get()?.cancel()
    }

    private suspend fun processManualQueue() {
        while (true) {
            val task = synchronized(queueLock) {
                if (manualQueue.isEmpty()) {
                    queueJob = null
                    return
                }
                val next = manualQueue.removeFirst()
                activeManualEpisodeId = next.episode.episodeId
                activeManualToken = next.token
                next
            }
            val epId = task.episode.episodeId
            if (task.token in cancelledTokens) {
                synchronized(queueLock) {
                    cancelledTokens.remove(task.token)
                    if (activeManualToken == task.token) {
                        activeManualEpisodeId = null
                        activeManualToken = 0L
                    }
                }
                _activeDownloads.update { map ->
                    val cur = map[epId]
                    if (cur != null && cur.token == task.token) map - epId else map
                }
                continue
            }

            _activeDownloads.update { map ->
                val cur = map[epId]
                if (cur != null && cur.token == task.token) {
                    map + (epId to cur.copy(queued = false))
                } else {
                    map + (epId to DownloadProgress(epId, task.programId, token = task.token))
                }
            }

            try {
                coroutineScope {
                    val itemJob = launch {
                        runQueuedDownload(task)
                    }
                    activeManualItemJob.set(itemJob)
                    try {
                        itemJob.join()
                    } finally {
                        activeManualItemJob.set(null)
                    }
                }
            } finally {
                activeManualCall.set(null)
                synchronized(queueLock) {
                    if (activeManualToken == task.token) {
                        activeManualEpisodeId = null
                        activeManualToken = 0L
                    }
                }
                _activeDownloads.update { map ->
                    val cur = map[epId]
                    if (cur != null && cur.token == task.token) map - epId else map
                }
                cancelledTokens.remove(task.token)
            }
        }
    }

    private suspend fun runQueuedDownload(task: QueuedDownload) {
        val ep = task.episode
        val epId = ep.episodeId
        val throttle = ProgressThrottle { dl, tot ->
            val effectiveTotal = if (tot > 0L) tot else ep.bytes.takeIf { it > 0L } ?: -1L
            _activeDownloads.update { map ->
                val cur = map[epId] ?: return@update map
                if (cur.token != task.token) return@update map
                map + (epId to cur.copy(downloadedBytes = dl, totalBytes = effectiveTotal, queued = false))
            }
        }
        val onCallCreated: (Call) -> Unit = { call ->
            activeManualCall.set(call)
            if (task.token in cancelledTokens) call.cancel()
        }
        val isCancelled = { task.token in cancelledTokens }

        val res = try {
            Repo.undismissRemote(epId)
            if (!task.isCustom) {
                downloadEpisodeInternal(
                    ctx = task.ctx,
                    episode = ep,
                    programId = task.programId,
                    programName = task.programName,
                    folderUri = task.folderUri,
                    leadMin = Repo.leadMin,
                    trailMin = Repo.trailMin,
                    notify = false,
                    onProgress = throttle::report,
                    onCallCreated = onCallCreated,
                    isCancelled = isCancelled,
                )
            } else {
                val airDate = runCatching { LocalDate.parse(ep.airDate) }.getOrDefault(LocalDate.now(CAIRO_ZONE))
                downloadCustomOccurrenceInternal(
                    ctx = task.ctx,
                    occ = CustomOccurrence(
                        remoteId = epId,
                        airDate = airDate,
                        fromMs = ep.startEpochMs,
                        toMs = ep.endEpochMs,
                    ),
                    programId = task.programId,
                    programName = task.programName,
                    folderUri = task.folderUri,
                    notify = false,
                    onProgress = throttle::report,
                    onCallCreated = onCallCreated,
                    isCancelled = isCancelled,
                )
            }
        } catch (e: CancellationException) {
            throw e
        }

        if (task.token in cancelledTokens) return
        res.fold(
            onSuccess = { rec ->
                _downloadEvents.tryEmit(DownloadEvent.Completed(task.programId, epId, rec))
            },
            onFailure = { e ->
                _downloadEvents.tryEmit(DownloadEvent.Failed(task.programId, epId, ServerClient.describeError(e)))
            },
        )
    }

    /** Downloads a single server episode on-demand (from SchedulePickerScreen). */
    suspend fun downloadSingleEpisode(
        ctx: Context,
        episode: ServerEpisode,
        programId: Long,
        programName: String,
        folderUri: String,
    ): Result<Recording> = withContext(Dispatchers.IO) {
        cancelSync()
        val epId = episode.episodeId
        val callRef = AtomicReference<Call?>()
        val job = currentCoroutineContext()[Job]
        val cancelHook = job?.invokeOnCompletion { err ->
            if (err is CancellationException) callRef.get()?.cancel()
        }
        _activeDownloads.update {
            it + (
                epId to DownloadProgress(
                    episodeId = epId,
                    programId = programId,
                    downloadedBytes = 0L,
                    totalBytes = episode.bytes.takeIf { b -> b > 0L } ?: -1L,
                    queued = false,
                )
                )
        }
        val throttle = ProgressThrottle { dl, tot ->
            val effectiveTotal = if (tot > 0L) tot else episode.bytes.takeIf { it > 0L } ?: -1L
            _activeDownloads.update { map ->
                val cur = map[epId] ?: return@update map
                map + (epId to cur.copy(downloadedBytes = dl, totalBytes = effectiveTotal, queued = false))
            }
        }
        try {
            Repo.undismissRemote(epId)
            downloadEpisodeInternal(
                ctx = ctx.applicationContext,
                episode = episode,
                programId = programId,
                programName = programName,
                folderUri = folderUri,
                leadMin = Repo.leadMin,
                trailMin = Repo.trailMin,
                notify = false,
                onProgress = throttle::report,
                onCallCreated = { call ->
                    callRef.set(call)
                    if (!isActive) call.cancel()
                },
                isCancelled = { !isActive },
            )
        } finally {
            cancelHook?.dispose()
            _activeDownloads.update { it - epId }
        }
    }

    /** Downloads a single schedule item directly from the Schedule Picker archive. */
    suspend fun downloadScheduleItem(
        ctx: Context,
        item: ScheduleItem,
        programId: Long,
        folderUri: String,
    ): Result<Recording> {
        val ep = ServerEpisode(
            episodeId = item.episodeId,
            scheduleId = item.id,
            title = item.title,
            airDate = item.airDate,
            hour = item.hour,
            minute = item.minute,
            durationMin = item.durationMin,
            startEpochMs = item.startEpochMs,
            endEpochMs = item.endEpochMs,
            bytes = item.bytes,
            gapSec = item.gapSec,
            status = if (item.status == "PARTIAL") RecStatus.PARTIAL else RecStatus.OK,
        )
        return downloadSingleEpisode(ctx, ep, programId, item.title, folderUri)
    }

    /** Downloads a single custom-time occurrence on-demand. */
    suspend fun downloadCustomOccurrence(
        ctx: Context,
        occ: CustomOccurrence,
        programId: Long,
        programName: String,
        folderUri: String,
    ): Result<Recording> = withContext(Dispatchers.IO) {
        cancelSync()
        val callRef = AtomicReference<Call?>()
        val job = currentCoroutineContext()[Job]
        val cancelHook = job?.invokeOnCompletion { err ->
            if (err is CancellationException) callRef.get()?.cancel()
        }
        _activeDownloads.update {
            it + (occ.remoteId to DownloadProgress(episodeId = occ.remoteId, programId = programId))
        }
        val throttle = ProgressThrottle { dl, tot ->
            _activeDownloads.update { map ->
                val cur = map[occ.remoteId] ?: return@update map
                map + (occ.remoteId to cur.copy(downloadedBytes = dl, totalBytes = tot))
            }
        }
        try {
            Repo.undismissRemote(occ.remoteId)
            downloadCustomOccurrenceInternal(
                ctx = ctx.applicationContext,
                occ = occ,
                programId = programId,
                programName = programName,
                folderUri = folderUri,
                notify = false,
                onProgress = throttle::report,
                onCallCreated = { call ->
                    callRef.set(call)
                    if (!isActive) call.cancel()
                },
                isCancelled = { !isActive },
            )
        } finally {
            cancelHook?.dispose()
            _activeDownloads.update { it - occ.remoteId }
        }
    }

    private fun downloadEpisodeInternal(
        ctx: Context,
        episode: ServerEpisode,
        programId: Long,
        programName: String,
        folderUri: String,
        leadMin: Int,
        trailMin: Int,
        notify: Boolean,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onCallCreated: (Call) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result<Recording> {
        val airDate = runCatching { LocalDate.parse(episode.airDate) }.getOrDefault(LocalDate.now(CAIRO_ZONE))
        return downloadToMediaFile(
            ctx = ctx,
            programId = programId,
            programName = programName,
            airDate = airDate,
            folderUri = folderUri,
            remoteId = episode.episodeId,
            startedAt = episode.startEpochMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
            endedAt = episode.endEpochMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
            notify = notify,
            isCancelled = isCancelled,
        ) { out, captureCall ->
            ServerClient.downloadEpisode(
                episodeId = episode.episodeId,
                leadMin = leadMin,
                trailMin = trailMin,
                output = out,
                onProgress = onProgress,
                onCallCreated = { call ->
                    captureCall(call)
                    onCallCreated(call)
                },
            )
        }
    }

    private fun downloadCustomOccurrenceInternal(
        ctx: Context,
        occ: CustomOccurrence,
        programId: Long,
        programName: String,
        folderUri: String,
        notify: Boolean,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onCallCreated: (Call) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result<Recording> = downloadToMediaFile(
        ctx = ctx,
        programId = programId,
        programName = programName,
        airDate = occ.airDate,
        folderUri = folderUri,
        remoteId = occ.remoteId,
        startedAt = occ.fromMs,
        endedAt = occ.toMs,
        notify = notify,
        isCancelled = isCancelled,
    ) { out, captureCall ->
        ServerClient.downloadClip(
            fromMs = occ.fromMs,
            toMs = occ.toMs,
            title = programName,
            airDate = occ.airDate.toString(),
            output = out,
            onProgress = onProgress,
            onCallCreated = { call ->
                captureCall(call)
                onCallCreated(call)
            },
        )
    }

    private fun downloadToMediaFile(
        ctx: Context,
        programId: Long,
        programName: String,
        airDate: LocalDate,
        folderUri: String,
        remoteId: String,
        startedAt: Long,
        endedAt: Long,
        notify: Boolean,
        isCancelled: () -> Boolean,
        writer: (OutputStream, (Call) -> Unit) -> ServerClient.DownloadResult,
    ): Result<Recording> {
        if (isCancelled()) throw CancellationException("Cancelled before download start")
        if (MediaFiles.freeBytes() < MIN_FREE_BYTES) {
            return Result.failure(IOException("لا توجد مساحة كافية على الهاتف."))
        }
        val created = try {
            MediaFiles.create(ctx, programName, airDate, folderUri)
        } catch (e: Exception) {
            return Result.failure(IOException("تعذّر إنشاء ملف الحفظ."))
        }
        val note = if (created.fellBack) {
            "المجلد المختار غير متاح، فحُفظ في: ${Folders.defaultLabel(programName)}"
        } else ""
        val callRef = AtomicReference<Call?>()

        return try {
            val rawOut = ctx.contentResolver.openOutputStream(created.uri, "w")
                ?: throw IOException("cannot open output stream")
            val result = rawOut.use { raw ->
                BufferedOutputStream(raw, 64 * 1024).use { buffered ->
                    writer(buffered) { call -> callRef.set(call) }
                }
            }
            if (isCancelled() || callRef.get()?.isCanceled() == true) {
                throw CancellationException("Download canceled")
            }
            if (result.bytes < 1024L) {
                MediaFiles.delete(ctx, created.uri)
                return Result.failure(IOException("الملف المُنزّل فارغ."))
            }
            MediaFiles.publish(ctx, created.uri)
            val rec = Recording(
                id = Repo.newId(),
                programId = programId,
                programName = programName,
                uri = created.uri.toString(),
                fileName = created.fileName,
                startedAt = startedAt,
                endedAt = endedAt,
                bytes = result.bytes,
                gapSec = result.gapSec,
                status = result.status,
                note = note,
                remoteId = remoteId,
            )
            Repo.addRecording(rec)
            if (notify) Notifier.done(ctx, rec)
            Result.success(rec)
        } catch (e: CancellationException) {
            MediaFiles.delete(ctx, created.uri)
            throw e
        } catch (e: Exception) {
            MediaFiles.delete(ctx, created.uri)
            if (isCancelled() || callRef.get()?.isCanceled() == true) {
                throw CancellationException("Download canceled", e)
            }
            Result.failure(e)
        }
    }

    // ---------- pure testable planning helpers ----------

    internal fun autoSyncDaysFor(
        program: Program,
        nowMs: Long,
        maxDays: Int = AUTO_SYNC_DAYS,
    ): Int {
        if (program.addedAt <= 0L || program.awaitingSchedule) return maxDays
        val elapsedMs = (nowMs - program.addedAt).coerceAtLeast(0L)
        val daysSinceAdded = (elapsedMs / MS_PER_DAY).toInt() + 1
        return daysSinceAdded.coerceIn(1, maxDays)
    }

    internal fun resolveAwaitingFromEpisodes(
        program: Program,
        remoteEpisodes: List<ServerEpisode>,
    ): Program? {
        if (!program.awaitingSchedule || remoteEpisodes.isEmpty()) return null
        val latest = remoteEpisodes.maxByOrNull { it.startEpochMs } ?: return null
        var observed = program.observedDays
        for (ep in remoteEpisodes) {
            val d = runCatching { LocalDate.parse(ep.airDate) }.getOrNull() ?: continue
            observed = observed or d.dayOfWeek.bit()
        }
        return program.copy(
            hour = latest.hour,
            minute = latest.minute,
            durationMin = latest.durationMin,
            scheduleId = latest.scheduleId.ifEmpty { program.scheduleId },
            radioProgrammeId = latest.radioProgrammeId.ifEmpty { program.radioProgrammeId },
            slotMinutes = latest.hour * 60 + latest.minute,
            singleDailySlot = latest.singleDailySlot || program.singleDailySlot,
            observedDays = observed,
            awaitingSchedule = false,
        )
    }

    internal fun selectPendingScheduleEpisodes(
        program: Program,
        remoteEpisodes: List<ServerEpisode>,
        existingRecordings: List<Recording>,
        dismissedIds: Set<String>,
        inFlightIds: Set<String> = emptySet(),
        maxPerSync: Int = MAX_AUTO_PER_PROGRAM,
    ): List<ServerEpisode> {
        if (!program.enabled || program.awaitingSchedule) return emptyList()
        return remoteEpisodes.asSequence()
            .filter { ep ->
                if (program.addedAt > 0L && ep.endEpochMs > 0L && ep.endEpochMs <= program.addedAt) {
                    return@filter false
                }
                val date = runCatching { LocalDate.parse(ep.airDate) }.getOrNull() ?: return@filter false
                program.runsOn(date.dayOfWeek)
            }
            .filterNot { ep ->
                ep.episodeId in inFlightIds || isAlreadyHandled(ep.episodeId, existingRecordings, dismissedIds)
            }
            .sortedByDescending { it.startEpochMs }
            .take(maxPerSync)
            .toList()
    }

    internal fun selectPendingCustomOccurrences(
        program: Program,
        occurrences: List<CustomOccurrence>,
        existingRecordings: List<Recording>,
        dismissedIds: Set<String>,
        inFlightIds: Set<String> = emptySet(),
        maxPerSync: Int = MAX_AUTO_PER_PROGRAM,
    ): List<CustomOccurrence> {
        if (!program.enabled) return emptyList()
        return occurrences.asSequence()
            .filter { occ -> program.addedAt <= 0L || occ.toMs > program.addedAt }
            .filterNot { occ ->
                occ.remoteId in inFlightIds || isAlreadyHandled(occ.remoteId, existingRecordings, dismissedIds)
            }
            .take(maxPerSync)
            .toList()
    }

    internal fun customOccurrences(
        program: Program,
        nowMs: Long,
        daysBack: Int = AUTO_SYNC_DAYS,
        leadMin: Int = 1,
        trailMin: Int = 2,
        zone: ZoneId = CAIRO_ZONE,
    ): List<CustomOccurrence> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val out = mutableListOf<CustomOccurrence>()
        for (offset in 0 until daysBack) {
            val date = today.minusDays(offset.toLong())
            if (!program.runsOn(date.dayOfWeek)) continue
            val start = ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, program.hour, program.minute, 0, 0, zone)
            val fromMs = start.minusMinutes(leadMin.toLong()).toInstant().toEpochMilli()
            val toMs = start.plusMinutes((program.durationMin + trailMin).toLong()).toInstant().toEpochMilli()
            if (nowMs < toMs + FINISH_GRACE_MS) continue
            val remoteId = "clip_${program.id}_${date}_${String.format(Locale.US, "%02d%02d", program.hour, program.minute)}"
            out.add(CustomOccurrence(remoteId = remoteId, airDate = date, fromMs = fromMs, toMs = toMs))
        }
        return out
    }

    internal fun isAlreadyHandled(
        remoteId: String,
        existingRecordings: List<Recording>,
        dismissedIds: Set<String>,
    ): Boolean {
        if (remoteId.isBlank()) return false
        if (remoteId in dismissedIds) return true
        return existingRecordings.any { it.remoteId == remoteId && it.uri.isNotEmpty() }
    }
}
