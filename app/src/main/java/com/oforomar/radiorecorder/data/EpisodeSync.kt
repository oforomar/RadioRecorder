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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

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

    data class SyncState(
        val syncing: Boolean = false,
        val currentTitle: String = "",
        val downloadedCount: Int = 0,
        val lastError: String = "",
    )

    data class CustomOccurrence(
        val remoteId: String,
        val airDate: LocalDate,
        val fromMs: Long,
        val toMs: Long,
    )

    private val syncMutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state

    /**
     * Syncs today's schedule and auto-downloads finished episodes for every enabled program.
     * Safe to invoke from WorkManager or the UI; concurrent calls serialize cleanly.
     */
    suspend fun syncAll(ctx: Context): Result<Int> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        syncMutex.withLock {
            _state.value = SyncState(syncing = true)
            var downloaded = 0
            var firstError: Throwable? = null
            try {
                // Keep displayed times and catalog metadata fresh for schedule-backed programs.
                ScheduleSync.refresh(appCtx).onFailure { if (firstError == null) firstError = it }
                ScheduleSync.refreshCatalog(appCtx)

                val enabled = Repo.programs.value.filter { it.enabled }
                val lead = Repo.leadMin
                val trail = Repo.trailMin
                val nowMs = System.currentTimeMillis()

                for (originalProgram in enabled) {
                    var p = originalProgram
                    if (p.isSynced) {
                        val episodesRes = runCatching {
                            ServerClient.fetchEpisodes(
                                scheduleId = p.scheduleId,
                                title = p.name,
                                slotMinutes = if (p.awaitingSchedule) -1 else if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute,
                                days = AUTO_SYNC_DAYS,
                                leadMin = lead,
                                trailMin = trail,
                                radioProgrammeId = p.radioProgrammeId,
                                singleDailySlot = p.singleDailySlot,
                            )
                        }
                        if (episodesRes.isFailure) {
                            if (firstError == null) firstError = episodesRes.exceptionOrNull()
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
                            maxPerSync = MAX_AUTO_PER_PROGRAM,
                        )
                        for (ep in pending) {
                            _state.value = _state.value.copy(currentTitle = p.name, downloadedCount = downloaded)
                            val res = downloadEpisodeInternal(
                                ctx = appCtx,
                                episode = ep,
                                programId = p.id,
                                programName = p.name,
                                folderUri = p.folderUri,
                                leadMin = lead,
                                trailMin = trail,
                                notify = true,
                            )
                            if (res.isSuccess) {
                                downloaded++
                                _state.value = _state.value.copy(downloadedCount = downloaded)
                            } else if (firstError == null) {
                                firstError = res.exceptionOrNull()
                            }
                        }
                    } else {
                        val candidates = customOccurrences(
                            program = p,
                            nowMs = nowMs,
                            daysBack = AUTO_SYNC_DAYS,
                            leadMin = lead,
                            trailMin = trail,
                        ).filterNot { occ ->
                            isAlreadyHandled(occ.remoteId, Repo.recordings.value, Repo.dismissedRemotes())
                        }.take(MAX_AUTO_PER_PROGRAM)

                        for (occ in candidates) {
                            val clipStatusRes = runCatching {
                                ServerClient.fetchClipStatus(occ.fromMs, occ.toMs)
                            }
                            if (clipStatusRes.isFailure) {
                                if (firstError == null) firstError = clipStatusRes.exceptionOrNull()
                                continue
                            }
                            if (!clipStatusRes.getOrThrow().available) continue
                            _state.value = _state.value.copy(currentTitle = p.name, downloadedCount = downloaded)
                            val res = downloadCustomOccurrenceInternal(
                                ctx = appCtx,
                                occ = occ,
                                programId = p.id,
                                programName = p.name,
                                folderUri = p.folderUri,
                                notify = true,
                            )
                            if (res.isSuccess) {
                                downloaded++
                                _state.value = _state.value.copy(downloadedCount = downloaded)
                            } else if (firstError == null) {
                                firstError = res.exceptionOrNull()
                            }
                        }
                    }
                }

                Repo.lastSyncAt = System.currentTimeMillis()
                val errMsg = firstError?.let { ServerClient.describeError(it) }.orEmpty()
                _state.value = SyncState(syncing = false, downloadedCount = downloaded, lastError = errMsg)
                if (firstError != null && downloaded == 0) Result.failure(firstError!!) else Result.success(downloaded)
            } catch (e: Exception) {
                val msg = ServerClient.describeError(e)
                _state.value = SyncState(syncing = false, downloadedCount = downloaded, lastError = msg)
                Result.failure(e)
            }
        }
    }

    /** Downloads a single server episode on-demand (from RecordingsScreen or SchedulePickerScreen). */
    suspend fun downloadSingleEpisode(
        ctx: Context,
        episode: ServerEpisode,
        programId: Long,
        programName: String,
        folderUri: String,
    ): Result<Recording> = withContext(Dispatchers.IO) {
        Repo.undismissRemote(episode.episodeId)
        downloadEpisodeInternal(
            ctx = ctx.applicationContext,
            episode = episode,
            programId = programId,
            programName = programName,
            folderUri = folderUri,
            leadMin = Repo.leadMin,
            trailMin = Repo.trailMin,
            notify = false,
        )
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

    /** Downloads a single custom-time occurrence on-demand from RecordingsScreen. */
    suspend fun downloadCustomOccurrence(
        ctx: Context,
        occ: CustomOccurrence,
        programId: Long,
        programName: String,
        folderUri: String,
    ): Result<Recording> = withContext(Dispatchers.IO) {
        Repo.undismissRemote(occ.remoteId)
        downloadCustomOccurrenceInternal(
            ctx = ctx.applicationContext,
            occ = occ,
            programId = programId,
            programName = programName,
            folderUri = folderUri,
            notify = false,
        )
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
        ) { out ->
            ServerClient.downloadEpisode(
                episodeId = episode.episodeId,
                leadMin = leadMin,
                trailMin = trailMin,
                output = out,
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
    ) { out ->
        ServerClient.downloadClip(
            fromMs = occ.fromMs,
            toMs = occ.toMs,
            title = programName,
            airDate = occ.airDate.toString(),
            output = out,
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
        writer: (OutputStream) -> ServerClient.DownloadResult,
    ): Result<Recording> {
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

        return try {
            val rawOut = ctx.contentResolver.openOutputStream(created.uri, "w")
                ?: throw IOException("cannot open output stream")
            val result = rawOut.use { raw ->
                BufferedOutputStream(raw, 64 * 1024).use { buffered ->
                    writer(buffered)
                }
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
        } catch (e: Exception) {
            MediaFiles.delete(ctx, created.uri)
            Result.failure(e)
        }
    }

    // ---------- pure testable planning helpers ----------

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
        maxPerSync: Int = MAX_AUTO_PER_PROGRAM,
    ): List<ServerEpisode> {
        if (!program.enabled || program.awaitingSchedule) return emptyList()
        return remoteEpisodes.asSequence()
            .filter { ep ->
                val date = runCatching { LocalDate.parse(ep.airDate) }.getOrNull() ?: return@filter false
                program.runsOn(date.dayOfWeek)
            }
            .filterNot { ep -> isAlreadyHandled(ep.episodeId, existingRecordings, dismissedIds) }
            .sortedByDescending { it.startEpochMs }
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
