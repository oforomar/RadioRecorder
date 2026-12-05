package com.oforomar.radiorecorder.ui.screens.schedule

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.ui.components.AppSheetPreviewFrame
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.util.Ar
import java.time.DayOfWeek

private val SampleFajr = ScheduleItem(
    id = "prog_fajr",
    title = "قرآن الفجر",
    hour = 5,
    minute = 15,
    durationMin = 45,
    episodeId = "ep_fajr_20261204",
    available = true,
    bytes = 18L * 1024 * 1024,
    observedDays = ALL_DAYS,
    singleDailySlot = true,
    airsToday = true,
)

private val SampleDhuhr = ScheduleItem(
    id = "prog_dhuhr",
    title = "تلاوة الظهيرة — الشيخ محمود خليل الحصري",
    hour = 13,
    minute = 0,
    durationMin = 30,
    episodeId = "ep_dhuhr_20261204",
    available = true,
    bytes = 12L * 1024 * 1024,
    observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit(),
    singleDailySlot = true,
    airsToday = true,
)

private val SampleIsha = ScheduleItem(
    id = "prog_isha",
    title = "بريد الإسلام",
    hour = 21,
    minute = 0,
    durationMin = 30,
    available = false,
    observedDays = DayOfWeek.FRIDAY.bit(),
    singleDailySlot = true,
    airsToday = false,
)

internal val SampleScheduleContentState = ScheduleUiState(
    hasFeed = true,
    isCatalogMode = true,
    dateLabel = "كل البرامج",
    dateOptions = listOf(
        ArchiveDateOption(ALL_PROGRAMS_KEY, "كل البرامج", selected = true),
        ArchiveDateOption("2026-12-04", "اليوم", selected = false),
        ArchiveDateOption("2026-12-03", "أمس", selected = false),
        ArchiveDateOption("2026-12-02", "الأربعاء ٢ ديسمبر", selected = false),
    ),
    periodGroups = listOf(
        SchedulePeriodGroup(
            period = BroadcastPeriod.FAJR_MORNING,
            items = listOf(
                ScheduleRowItem(
                    key = "prog_fajr_315",
                    item = SampleFajr,
                    added = true,
                    onAirNow = false,
                    subtitle = formatItemTimeAndDuration(SampleFajr, isCatalogMode = true),
                    daysLine = formatItemDaysLine(SampleFajr, isCatalogMode = true, hasToday = true),
                ),
            ),
        ),
        SchedulePeriodGroup(
            period = BroadcastPeriod.NOON_ASR,
            items = listOf(
                ScheduleRowItem(
                    key = "prog_dhuhr_780",
                    item = SampleDhuhr,
                    added = false,
                    onAirNow = true,
                    subtitle = formatItemTimeAndDuration(SampleDhuhr, isCatalogMode = true),
                    daysLine = formatItemDaysLine(SampleDhuhr, isCatalogMode = true, hasToday = true),
                ),
            ),
        ),
        SchedulePeriodGroup(
            period = BroadcastPeriod.MAGHRIB_ISHA,
            items = listOf(
                ScheduleRowItem(
                    key = "prog_isha_1260",
                    item = SampleIsha,
                    added = false,
                    onAirNow = false,
                    subtitle = formatItemTimeAndDuration(SampleIsha, isCatalogMode = true),
                    daysLine = formatItemDaysLine(SampleIsha, isCatalogMode = true, hasToday = true),
                ),
            ),
        ),
    ),
    totalFilteredCount = 3,
)

@Composable
private fun PreviewScheduleHost(state: ScheduleUiState) {
    ScheduleScreen(
        state = state,
        onBack = {},
        onRefresh = {},
        onQueryChange = {},
        onSelectDate = {},
        onSwitchToAllPrograms = {},
        onSelectItem = {},
        onWatchByName = {},
        onCustomTime = {},
        onDismissSheet = {},
        onSaveSubscription = {},
        onSaveWatchByName = {},
        onDownloadEpisodeNow = {},
        onToggleFolderOptions = {},
        onToggleLockDays = {},
        onPickFolder = {},
        onResetFolder = {},
    )
}

@Preview(name = "Schedule Content — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun ScheduleContentLightPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewScheduleHost(SampleScheduleContentState) }
}

@Preview(
    name = "Schedule Content — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScheduleContentDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { PreviewScheduleHost(SampleScheduleContentState) }
}

@Preview(name = "Schedule Content — 1.3x", showBackground = true, widthDp = 412, heightDp = 1040, fontScale = 1.3f)
@Composable
fun ScheduleContentLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewScheduleHost(SampleScheduleContentState) }
}

@Preview(name = "Schedule Empty — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun ScheduleEmptyLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewScheduleHost(
            ScheduleUiState(
                hasFeed = true,
                isCatalogMode = true,
                dateLabel = "كل البرامج",
                query = "برنامج غير موجود",
                totalFilteredCount = 0,
                canWatchByName = true,
            ),
        )
    }
}

@Preview(name = "Schedule Loading — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun ScheduleLoadingLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewScheduleHost(ScheduleUiState(isLoading = true, isCatalogMode = true))
    }
}

@Preview(
    name = "Schedule Error — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScheduleErrorDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        PreviewScheduleHost(
            ScheduleUiState(
                hasFeed = false,
                errorMessage = "تعذّر الوصول إلى الخادم — تحقّق من الاتصال بالإنترنت.",
            ),
        )
    }
}

@Preview(name = "Schedule Sheet — Light", showBackground = true, widthDp = 412)
@Composable
fun ScheduleSheetLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppSheetPreviewFrame(
            title = SampleDhuhr.title,
            subtitle = formatItemTimeAndDuration(SampleDhuhr, isCatalogMode = true),
        ) {
            ScheduleItemSheetBody(
                sheet = ScheduleSheetState(
                    item = SampleDhuhr,
                    existing = null,
                    folderUri = "",
                    folderLabel = "الموسيقى › إذاعة القرآن › تلاوة الظهيرة",
                    folderOk = true,
                    showFolderOptions = true,
                    downloadingNow = false,
                    isCatalogMode = true,
                    canLockToObservedDays = true,
                    lockToObservedDays = false,
                ),
                onSaveSubscription = {},
                onDownloadEpisodeNow = {},
                onToggleFolderOptions = {},
                onToggleLockDays = {},
                onPickFolder = {},
                onResetFolder = {},
            )
        }
    }
}

@Preview(name = "Schedule Watch Sheet — Light", showBackground = true, widthDp = 412)
@Composable
fun ScheduleWatchSheetLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppSheetPreviewFrame(
            title = "خواطر الشيخ الشعراوي",
            subtitle = "مراقبة تلقائية من الجدول",
        ) {
            WatchByNameSheetBody(
                watch = ScheduleWatchSheetState(
                    name = "خواطر الشيخ الشعراوي",
                    folderUri = "",
                    folderLabel = "الموسيقى › إذاعة القرآن › خواطر الشيخ الشعراوي",
                    folderOk = true,
                    showFolderOptions = true,
                ),
                onSaveWatchByName = {},
                onToggleFolderOptions = {},
                onPickFolder = {},
                onResetFolder = {},
            )
        }
    }
}
