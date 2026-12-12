package com.oforomar.radiorecorder.ui.screens.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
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
import java.time.Instant
import java.time.ZoneId

/**
 * Owns all Home screen state, background folder availability checks, server sync,
 * and server connectivity tests so [HomeScreen] remains completely stateless.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val resumeTick = MutableStateFlow(0)
    private val folderProblems = MutableStateFlow<Set<Long>>(emptySet())
    private val checkingServer = MutableStateFlow(false)
    private val serverCheckResult = MutableStateFlow<HomeServerCheckResult?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val extrasFlow = combine(
        resumeTick,
        folderProblems,
        checkingServer,
        serverCheckResult,
        errorMessage,
    ) { tick, badFolders, checking, checkRes, error ->
        Extras(tick, badFolders, checking, checkRes, error)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        Repo.programs,
        Repo.recordings,
        EpisodeSync.state,
        extrasFlow,
    ) { programs, recordings, syncState, extras ->
        val nowMs = System.currentTimeMillis()
        val deviceZone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(ProgramActions.CAIRO_ZONE).toLocalDate()
        val recordingCounts = recordings.asSequence()
            .filter { it.uri.isNotEmpty() }
            .groupingBy { it.programId }
            .eachCount()
        val ordered = sortProgramsForHome(programs).map { program ->
            val displayTime = ProgramActions.formatProgramDisplayTime(
                program = program,
                nowMs = nowMs,
                deviceZone = deviceZone,
                referenceDate = today,
            )
            HomeProgramItem(
                program = program,
                statusLabel = formatHomeCardStatus(program, today),
                recordingCount = recordingCounts[program.id] ?: 0,
                folderProblem = program.id in extras.folderProblems,
                primaryTimeText = displayTime.primary,
                secondaryTimeText = displayTime.secondary,
                subtitleText = ProgramActions.formatProgramSubtitle(program),
            )
        }
        HomeUiState(
            isLoading = false,
            programs = ordered,
            syncStatus = HomeSyncStatus(
                syncing = syncState.syncing,
                currentTitle = syncState.currentTitle,
                downloadedCount = syncState.downloadedCount,
                totalToDownload = syncState.totalToDownload,
                progressFraction = syncState.progressFraction,
                downloadedBytes = syncState.currentBytes,
                totalBytes = syncState.currentTotalBytes,
            ),
            needsToken = Repo.apiToken.isBlank(),
            checkingServer = extras.checkingServer,
            serverCheckResult = extras.serverCheckResult,
            errorMessage = extras.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(isLoading = true, needsToken = Repo.apiToken.isBlank()),
    )

    init {
        viewModelScope.launch {
            combine(Repo.programs, resumeTick) { programs, _ -> programs }
                .collect { programs ->
                    val ctx = getApplication<Application>()
                    val problems = withContext(Dispatchers.IO) {
                        programs.filter { !Folders.isAvailable(ctx, it.folderUri) }
                            .map { it.id }
                            .toSet()
                    }
                    folderProblems.value = problems
                }
        }
    }

    fun onResume() {
        resumeTick.value += 1
    }

    fun syncNow(onNeedsSettings: () -> Unit) {
        if (Repo.apiToken.isBlank()) {
            onNeedsSettings()
            return
        }
        viewModelScope.launch {
            errorMessage.value = null
            val res = EpisodeSync.syncAll(getApplication(), force = true)
            val wasCancelled = EpisodeSync.state.value.cancelled
            res.fold(
                onSuccess = { n ->
                    val msg = when {
                        n > 0 -> "تم تحميل ${Ar.num(n)} حلقات جديدة ✓"
                        wasCancelled -> "تم إيقاف المزامنة"
                        else -> "كل الحلقات محدّثة بالفعل ✓"
                    }
                    _events.tryEmit(msg)
                },
                onFailure = { e ->
                    val desc = ServerClient.describeError(e)
                    errorMessage.value = desc
                    _events.tryEmit(desc)
                },
            )
        }
    }

    fun cancelSync() {
        EpisodeSync.cancelSync()
    }

    fun dismissError() {
        errorMessage.value = null
    }

    fun toggleEnabled(program: Program, enabled: Boolean) {
        val msg = ProgramActions.toggleEnabled(getApplication(), program, enabled)
        _events.tryEmit(msg)
    }

    fun updateTime(program: Program, hour: Int, minute: Int) {
        val msg = ProgramActions.updateTime(getApplication(), program, hour, minute)
        _events.tryEmit(msg)
    }

    fun deleteProgram(programId: Long) {
        ProgramActions.deleteProgram(getApplication(), programId)
    }

    fun testServer() {
        if (checkingServer.value) return
        viewModelScope.launch {
            checkingServer.value = true
            val res = withContext(Dispatchers.IO) {
                runCatching { ServerClient.fetchStatus() }
            }
            checkingServer.value = false
            serverCheckResult.value = res.fold(
                onSuccess = { status -> HomeServerCheckResult(success = true, status = status) },
                onFailure = { err -> HomeServerCheckResult(success = false, errorMessage = ServerClient.describeError(err)) },
            )
        }
    }

    fun dismissServerCheck() {
        serverCheckResult.value = null
    }

    private data class Extras(
        val resumeTick: Int,
        val folderProblems: Set<Long>,
        val checkingServer: Boolean,
        val serverCheckResult: HomeServerCheckResult?,
        val errorMessage: String?,
    )
}
