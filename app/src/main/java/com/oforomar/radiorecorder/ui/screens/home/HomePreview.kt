package com.oforomar.radiorecorder.ui.screens.home

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import java.time.DayOfWeek

internal val SampleHomeContentState = HomeUiState(
    programs = listOf(
        HomeProgramItem(
            program = Program(
                id = 1L,
                name = "قرآن الفجر",
                hour = 5,
                minute = 15,
                durationMin = 45,
                days = ALL_DAYS,
                enabled = true,
            ),
            statusLabel = "تحميل تلقائي من الخادم",
            recordingCount = 12,
            folderProblem = false,
        ),
        HomeProgramItem(
            program = Program(
                id = 2L,
                name = "بريد الإسلام",
                hour = 21,
                minute = 0,
                durationMin = 30,
                days = DayOfWeek.FRIDAY.bit() or DayOfWeek.TUESDAY.bit(),
                enabled = true,
            ),
            statusLabel = "تحميل تلقائي من الخادم",
            recordingCount = 4,
            folderProblem = false,
        ),
        HomeProgramItem(
            program = Program(
                id = 3L,
                name = "ابتهالات النقشبندي",
                hour = 23,
                minute = 30,
                durationMin = 15,
                days = ALL_DAYS,
                enabled = false,
            ),
            statusLabel = "التحميل التلقائي متوقف",
            recordingCount = 7,
            folderProblem = false,
        ),
    ),
    syncStatus = HomeSyncStatus(syncing = false),
    needsToken = false,
)

@Composable
private fun PreviewHomeHost(state: HomeUiState) {
    HomeScreen(
        state = state,
        onAdd = {},
        onSettings = {},
        onSyncNow = {},
        onDismissError = {},
        onTimeClick = {},
        onToggle = { _, _ -> },
        onRecordings = {},
        onEdit = {},
        onDelete = {},
        onTestServer = {},
        onDismissServerCheck = {},
    )
}

@Preview(name = "Home Content — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun HomeContentLightPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewHomeHost(SampleHomeContentState) }
}

@Preview(
    name = "Home Content — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun HomeContentDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { PreviewHomeHost(SampleHomeContentState) }
}

@Preview(name = "Home Content — 1.3x", showBackground = true, widthDp = 412, heightDp = 960, fontScale = 1.3f)
@Composable
fun HomeContentLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewHomeHost(SampleHomeContentState) }
}

@Preview(name = "Home Awaiting & Timezone — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun HomeAwaitingAndTimezoneLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewHomeHost(
            HomeUiState(
                programs = listOf(
                    HomeProgramItem(
                        program = Program(
                            id = 1L,
                            name = "قرآن الفجر",
                            hour = 5,
                            minute = 15,
                            durationMin = 45,
                            days = ALL_DAYS,
                            scheduleId = "prog_fajr",
                            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(),
                            enabled = true,
                        ),
                        statusLabel = "تحميل تلقائي من الخادم",
                        recordingCount = 6,
                        folderProblem = false,
                        primaryTimeText = "٣:١٥ ص",
                        secondaryTimeText = "بتوقيتك · ٥:١٥ ص بتوقيت القاهرة",
                        subtitleText = "٤٥ دقيقة · الأحد، الثلاثاء (تلقائي)",
                    ),
                    HomeProgramItem(
                        program = ProgramActions.buildAwaitingProgram("خواطر الشيخ الشعراوي").copy(id = 2L),
                        statusLabel = "سيُحمَّل تلقائياً فور ظهوره في الجدول",
                        recordingCount = 0,
                        folderProblem = false,
                        primaryTimeText = "بانتظار الجدول",
                        secondaryTimeText = null,
                        subtitleText = "مراقبة تلقائية من الجدول",
                    ),
                ),
            ),
        )
    }
}

@Preview(name = "Home Empty — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun HomeEmptyLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewHomeHost(HomeUiState(programs = emptyList(), needsToken = true))
    }
}

@Preview(
    name = "Home Empty — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun HomeEmptyDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        PreviewHomeHost(HomeUiState(programs = emptyList(), needsToken = true))
    }
}

@Preview(name = "Home Loading — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun HomeLoadingLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewHomeHost(HomeUiState(isLoading = true))
    }
}

@Preview(name = "Home Error — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun HomeErrorLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewHomeHost(
            HomeUiState(
                programs = emptyList(),
                errorMessage = "تعذّر الوصول إلى الخادم — تحقّق من الاتصال بالإنترنت.",
            ),
        )
    }
}

@Preview(
    name = "Home Error — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun HomeErrorDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        PreviewHomeHost(
            SampleHomeContentState.copy(
                errorMessage = "انتهت مهلة الاتصال بالخادم — حاول مجدداً.",
            ),
        )
    }
}
