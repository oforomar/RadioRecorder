package com.oforomar.radiorecorder.ui.screens.recordings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.record.Folders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Owns local/remote recordings state, SAF folder checks, server archive fetches,
 * episode downloads, and file deletion off the main thread.
 */
class RecordingsViewModel(application: Application) : AndroidViewModel(application) {

    private val currentProgramId = MutableStateFlow<Long?>(null)
    private val folderOk = MutableStateFlow(true)
    private val remoteEpisodes = MutableStateFlow<List<ServerEpisode>>(emptyList())
    private val loadingRemote = MutableStateFlow(false)
    private val downloadingEpisodeId = MutableStateFlow<String?>(null)
    private val remoteError = MutableStateFlow<String?>(null)

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    private val remoteState = combine(
        remoteEpisodes,
        loadingRemote,
        downloadingEpisodeId,
        remoteError,
    ) { episodes, loading, downloadingId, err ->
        RemoteSlice(episodes, loading, downloadingId, err)
    }

    val uiState: StateFlow<RecordingsUiState> = combine(
        currentProgramId,
        Repo.programs,
        Repo.recordings,
        folderOk,
        remoteState,
    ) { programId, programs, allRecordings, isFolderOk, remote ->
        val list = if (programId == null) emptyList() else allRecordings.filter { it.programId == programId }
        val program = programId?.let { id -> programs.firstOrNull { it.id == id } }
        val title = program?.name ?: list.firstOrNull()?.programName ?: "التسجيلات"
        val location = program?.let {
            (if (isFolderOk) "تُحفظ في: " else "المجلد المختار غير متاح — تُحفظ مؤقتاً في: ") +
                Folders.labelFor(it.name, if (isFolderOk) it.folderUri else "")
        }
        val downloadedRemoteIds = list.asSequence()
            .filter { it.uri.isNotEmpty() && it.remoteId.isNotEmpty() }
            .map { it.remoteId }
            .toSet()
        val pending = remote.episodes.filterNot { it.episodeId in downloadedRemoteIds }

        RecordingsUiState(
            title = title,
            locationBanner = location,
            folderOk = isFolderOk,
            localRecordings = list,
            pendingRemote = pending,
            loadingRemote = remote.loading,
            downloadingEpisodeId = remote.downloadingId,
            remoteError = remote.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecordingsUiState(),
    )

    fun bindProgram(programId: Long) {
        if (currentProgramId.value == programId) return
        currentProgramId.value = programId
        remoteEpisodes.value = emptyList()
        remoteError.value = null
        downloadingEpisodeId.value = null
        checkFolderFor(programId)
        refreshRemote()
    }

    fun onLeave() {
        currentProgramId.value = null
    }

    fun refreshRemote() {
        val programId = currentProgramId.value ?: return
        val program = Repo.programs.value.firstOrNull { it.id == programId } ?: return
        if (Repo.apiToken.isBlank()) {
            remoteEpisodes.value = emptyList()
            remoteError.value = null
            return
        }
        viewModelScope.launch {
            loadingRemote.value = true
            remoteError.value = null
            val res = withContext(Dispatchers.IO) {
                runCatching { fetchRemoteFor(program) }
            }
            loadingRemote.value = false
            res.fold(
                onSuccess = { remoteEpisodes.value = it },
                onFailure = { err -> remoteError.value = ServerClient.describeError(err) },
            )
        }
    }

    fun downloadEpisode(ep: ServerEpisode) {
        val programId = currentProgramId.value ?: return
        val program = Repo.programs.value.firstOrNull { it.id == programId } ?: return
        if (downloadingEpisodeId.value != null) return

        viewModelScope.launch {
            downloadingEpisodeId.value = ep.episodeId
            val ctx = getApplication<Application>()
            val res = if (program.isSynced) {
                EpisodeSync.downloadSingleEpisode(
                    ctx = ctx,
                    episode = ep,
                    programId = program.id,
                    programName = program.name,
                    folderUri = program.folderUri,
                )
            } else {
                val airDate = runCatching { LocalDate.parse(ep.airDate) }.getOrDefault(LocalDate.now())
                EpisodeSync.downloadCustomOccurrence(
                    ctx = ctx,
                    occ = EpisodeSync.CustomOccurrence(
                        remoteId = ep.episodeId,
                        airDate = airDate,
                        fromMs = ep.startEpochMs,
                        toMs = ep.endEpochMs,
                    ),
                    programId = program.id,
                    programName = program.name,
                    folderUri = program.folderUri,
                )
            }
            downloadingEpisodeId.value = null
            res.fold(
                onSuccess = { _toasts.tryEmit("تم تحميل الحلقة ✓") },
                onFailure = { e -> _toasts.tryEmit(ServerClient.describeError(e)) },
            )
        }
    }

    fun deleteRecording(recording: Recording) {
        viewModelScope.launch {
            val deleted = ProgramActions.deleteRecording(getApplication(), recording)
            if (!deleted) {
                _toasts.tryEmit("أُزيل من القائمة؛ احذف الملف من مدير الملفات إن بقي.")
            }
        }
    }

    private fun checkFolderFor(programId: Long) {
        val uri = Repo.programs.value.firstOrNull { it.id == programId }?.folderUri.orEmpty()
        if (uri.isEmpty()) {
            folderOk.value = true
            return
        }
        viewModelScope.launch {
            folderOk.value = withContext(Dispatchers.IO) { Folders.isAvailable(getApplication(), uri) }
        }
    }

    private fun fetchRemoteFor(p: Program): List<ServerEpisode> {
        return if (p.isSynced) {
            ServerClient.fetchEpisodes(
                scheduleId = p.scheduleId,
                title = p.name,
                slotMinutes = if (p.awaitingSchedule) -1 else if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute,
                days = 30,
                leadMin = Repo.leadMin,
                trailMin = Repo.trailMin,
                radioProgrammeId = p.radioProgrammeId,
                singleDailySlot = p.singleDailySlot,
            )
        } else {
            EpisodeSync.customOccurrences(
                program = p,
                nowMs = System.currentTimeMillis(),
                daysBack = 14,
                leadMin = Repo.leadMin,
                trailMin = Repo.trailMin,
            ).mapNotNull { occ ->
                val st = runCatching { ServerClient.fetchClipStatus(occ.fromMs, occ.toMs) }.getOrNull()
                    ?: return@mapNotNull null
                if (!st.available) return@mapNotNull null
                ServerEpisode(
                    episodeId = occ.remoteId,
                    scheduleId = "",
                    title = p.name,
                    airDate = occ.airDate.toString(),
                    hour = p.hour,
                    minute = p.minute,
                    durationMin = p.durationMin,
                    startEpochMs = occ.fromMs,
                    endEpochMs = occ.toMs,
                    bytes = st.bytes,
                    gapSec = st.gapSec,
                    status = st.status,
                )
            }
        }
    }

    private data class RemoteSlice(
        val episodes: List<ServerEpisode>,
        val loading: Boolean,
        val downloadingId: String?,
        val error: String?,
    )
}
