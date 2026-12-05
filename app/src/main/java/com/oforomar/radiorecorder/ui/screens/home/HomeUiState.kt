package com.oforomar.radiorecorder.ui.screens.home

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ServerStatus
import java.time.LocalDate

@Immutable
data class HomeProgramItem(
    val program: Program,
    val statusLabel: String,
    val recordingCount: Int,
    val folderProblem: Boolean,
)

@Immutable
data class HomeSyncStatus(
    val syncing: Boolean = false,
    val currentTitle: String = "",
)

@Immutable
data class HomeServerCheckResult(
    val success: Boolean,
    val status: ServerStatus? = null,
    val errorMessage: String = "",
)

/**
 * Complete UI state for the Home screen covering Loading, Empty, Content, and Error states.
 */
@Immutable
data class HomeUiState(
    val isLoading: Boolean = false,
    val programs: List<HomeProgramItem> = emptyList(),
    val syncStatus: HomeSyncStatus = HomeSyncStatus(),
    val needsToken: Boolean = false,
    val checkingServer: Boolean = false,
    val serverCheckResult: HomeServerCheckResult? = null,
    val errorMessage: String? = null,
) {
    val isEmpty: Boolean get() = !isLoading && programs.isEmpty()
}

/** Enabled programs first (ordered by broadcast time), paused programs below. */
internal fun sortProgramsForHome(programs: List<Program>): List<Program> =
    programs.sortedWith(
        compareBy<Program>(
            { if (it.enabled) 0 else 1 },
            { it.hour * 60 + it.minute },
            { it.id },
        ),
    )

/** Distilled status copy for Home cards (omits broadcast time already shown in the time pill). */
internal fun formatHomeCardStatus(program: Program, today: LocalDate): String = when {
    !program.enabled -> "التحميل التلقائي متوقف"
    program.isSkippedOn(today) && program.runsOn(today.dayOfWeek) -> "لا يُذاع اليوم · تحميل تلقائي من الخادم"
    else -> "تحميل تلقائي من الخادم"
}
