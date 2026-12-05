package com.oforomar.radiorecorder.ui.screens.home

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ServerStatus
import com.oforomar.radiorecorder.util.Ar
import java.time.LocalDate

@Immutable
data class HomeProgramItem(
    val program: Program,
    val statusLabel: String,
    val recordingCount: Int,
    val folderProblem: Boolean,
    val primaryTimeText: String = Ar.time(program.hour, program.minute),
    val secondaryTimeText: String? = null,
    val subtitleText: String = ProgramActions.formatProgramSubtitle(program),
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

/** Enabled timed programs first (chronological), then enabled awaiting-schedule programs, then paused below. */
internal fun sortProgramsForHome(programs: List<Program>): List<Program> =
    programs.sortedWith(
        compareBy<Program>(
            { if (it.enabled) 0 else 1 },
            { it.awaitingSchedule },
            { it.hour * 60 + it.minute },
            { it.id },
        ),
    )

/** Distilled status copy for Home cards (omits broadcast time already shown in the time pill). */
internal fun formatHomeCardStatus(program: Program, today: LocalDate): String = when {
    !program.enabled -> "التحميل التلقائي متوقف"
    program.awaitingSchedule -> "بانتظار ظهوره في الجدول — سيُحمَّل تلقائياً فور إضافته"
    program.isSkippedOn(today) && program.usuallyRunsOn(today.dayOfWeek) -> "لا يُذاع اليوم · تحميل تلقائي من الخادم"
    else -> "تحميل تلقائي من الخادم"
}
