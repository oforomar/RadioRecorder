package com.oforomar.radiorecorder.ui

import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.ui.screens.home.HomeSyncStatus
import com.oforomar.radiorecorder.ui.screens.home.formatHomeCardStatus
import com.oforomar.radiorecorder.ui.screens.home.formatSyncProgressDetail
import com.oforomar.radiorecorder.ui.screens.home.sortProgramsForHome
import com.oforomar.radiorecorder.ui.screens.recordings.EpisodeDownloadUi
import com.oforomar.radiorecorder.ui.screens.recordings.formatEpisodeDownloadLabel
import com.oforomar.radiorecorder.ui.screens.schedule.ALL_PROGRAMS_KEY
import com.oforomar.radiorecorder.ui.screens.schedule.BroadcastPeriod
import com.oforomar.radiorecorder.ui.screens.schedule.formatArchiveDateChip
import com.oforomar.radiorecorder.ui.screens.schedule.formatItemDaysLine
import com.oforomar.radiorecorder.ui.screens.schedule.formatItemTimeAndDuration
import com.oforomar.radiorecorder.ui.screens.schedule.groupItemsByPeriod
import com.oforomar.radiorecorder.ui.screens.schedule.isItemOnAirNow
import com.oforomar.radiorecorder.ui.screens.schedule.normalizeArabicSearch
import com.oforomar.radiorecorder.ui.screens.schedule.periodForHour
import com.oforomar.radiorecorder.ui.screens.settings.formatPaddingPreview
import com.oforomar.radiorecorder.ui.screens.settings.isValidServerUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class UiLogicTest {

    @Test
    fun sortProgramsForHomeOrdersEnabledChronologicallyThenAwaitingThenPaused() {
        val pausedEarly = Program(id = 1, name = "متوقف", hour = 6, minute = 0, durationMin = 30, enabled = false)
        val evening = Program(id = 2, name = "مسائي", hour = 21, minute = 0, durationMin = 30, enabled = true)
        val morning = Program(id = 3, name = "صباحي", hour = 8, minute = 30, durationMin = 30, enabled = true)
        val pausedLate = Program(id = 4, name = "متوقف ليلي", hour = 22, minute = 0, durationMin = 30, enabled = false)
        val awaiting = ProgramActions.buildAwaitingProgram("رمضاني").copy(id = 5)

        val sorted = sortProgramsForHome(listOf(pausedLate, evening, awaiting, pausedEarly, morning))

        assertEquals(listOf(3L, 2L, 5L, 1L, 4L), sorted.map { it.id })

        val today = LocalDate.of(2026, 12, 4) // Friday
        assertEquals("التحميل التلقائي متوقف", formatHomeCardStatus(pausedEarly, today))
        assertEquals("تحميل تلقائي من الخادم", formatHomeCardStatus(morning, today))
        assertEquals(
            "سيُحمَّل تلقائياً فور ظهوره في الجدول",
            formatHomeCardStatus(awaiting, today),
        )
        val skipped = morning.copy(scheduleId = "prog_1", skippedDate = "2026-12-04")
        assertEquals("لا يُذاع اليوم · تحميل تلقائي من الخادم", formatHomeCardStatus(skipped, today))

        // Weekly show observed on Sun|Tue does not falsely say "لا يُذاع اليوم" on Friday.
        val weeklyOffDay = skipped.copy(observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit())
        assertEquals("تحميل تلقائي من الخادم", formatHomeCardStatus(weeklyOffDay, today))
    }

    @Test
    fun arabicSearchNormalizationMatchesAcrossHamzaAndDiacritics() {
        assertTrue(normalizeArabicSearch("قُرْآنُ الفَجْر").contains(normalizeArabicSearch("قران")))
        assertTrue(normalizeArabicSearch("إذاعة القرآن الكريم").contains(normalizeArabicSearch("اذاعه")))
        assertTrue(normalizeArabicSearch("على مائدة القرآن").contains(normalizeArabicSearch("علي مائده")))
        assertTrue(normalizeArabicSearch("اقـــرؤا\u0670 القُرْءَان\u06D6").contains(normalizeArabicSearch("اقروا القرءان")))
    }

    @Test
    fun playerSeekAndSpeedHelpersWorkAcrossBounds() {
        assertEquals(0, clampSeekPosition(positionMs = 5_000, deltaMs = -15_000, durationMs = 60_000))
        assertEquals(20_000, clampSeekPosition(positionMs = 5_000, deltaMs = 15_000, durationMs = 60_000))
        assertEquals(60_000, clampSeekPosition(positionMs = 55_000, deltaMs = 15_000, durationMs = 60_000))
        assertEquals(0, clampSeekPosition(positionMs = 10_000, deltaMs = 15_000, durationMs = 0))

        assertEquals(1.25f, nextPlaybackSpeed(1f), 0.001f)
        assertEquals(1.5f, nextPlaybackSpeed(1.25f), 0.001f)
        assertEquals(1f, nextPlaybackSpeed(1.5f), 0.001f)

        assertEquals("١×", formatPlaybackSpeed(1f))
        assertEquals("١.٢٥×", formatPlaybackSpeed(1.25f))
        assertEquals("١.٥×", formatPlaybackSpeed(1.5f))
    }

    @Test
    fun serverUrlValidationAndPaddingPreviewWork() {
        assertTrue(isValidServerUrl("https://radio.omarhomelab.uk"))
        assertTrue(isValidServerUrl("http://localhost:8080"))
        assertTrue(isValidServerUrl("http://192.168.1.5:8080/api"))
        assertFalse(isValidServerUrl(""))
        assertFalse(isValidServerUrl("ftp://radio.omarhomelab.uk"))
        assertFalse(isValidServerUrl("https://radio.omarhomelab.uk/has space"))
        assertFalse(isValidServerUrl("https://notadomain"))

        val preview = formatPaddingPreview(leadMin = 2, trailMin = 3)
        assertTrue(preview.contains("٨:٥٨ م"))
        assertTrue(preview.contains("٩:٣٣ م"))
    }

    @Test
    fun schedulePeriodsOnAirArchiveDatesAndCatalogFormatCorrectly() {
        assertEquals(BroadcastPeriod.FAJR_MORNING, periodForHour(5))
        assertEquals(BroadcastPeriod.NOON_ASR, periodForHour(14))
        assertEquals(BroadcastPeriod.MAGHRIB_ISHA, periodForHour(20))
        assertEquals(BroadcastPeriod.NIGHT, periodForHour(23))
        assertEquals(BroadcastPeriod.NIGHT, periodForHour(2))

        val items = listOf(
            ScheduleItem(id = "a", title = "فجر", hour = 5, minute = 0, durationMin = 30),
            ScheduleItem(id = "b", title = "عشاء", hour = 20, minute = 0, durationMin = 45),
            ScheduleItem(id = "c", title = "سحر", hour = 23, minute = 30, durationMin = 60),
        )
        val grouped = groupItemsByPeriod(items)
        assertEquals(
            listOf(BroadcastPeriod.FAJR_MORNING, BroadcastPeriod.MAGHRIB_ISHA, BroadcastPeriod.NIGHT),
            grouped.map { it.first },
        )

        assertTrue(isItemOnAirNow(items[0], nowMinutesCairo = 5 * 60 + 15, isToday = true))
        assertFalse(isItemOnAirNow(items[0], nowMinutesCairo = 5 * 60 + 30, isToday = true))
        assertFalse(isItemOnAirNow(items[0], nowMinutesCairo = 5 * 60 + 15, isToday = false))
        // Midnight wrap: 23:30 + 60m -> active at 00:15
        assertTrue(isItemOnAirNow(items[2], nowMinutesCairo = 15, isToday = true))
        assertFalse(isItemOnAirNow(items[2], nowMinutesCairo = 30, isToday = true))

        val today = LocalDate.of(2026, 12, 4)
        assertEquals("كل البرامج", formatArchiveDateChip(ALL_PROGRAMS_KEY, today))
        assertEquals("اليوم", formatArchiveDateChip("2026-12-04", today))
        assertEquals("أمس", formatArchiveDateChip("2026-12-03", today))
        assertEquals("الأربعاء ٢ ديسمبر", formatArchiveDateChip("2026-12-02", today))
        assertEquals("٢٠٢٦-٩٩", formatArchiveDateChip("2026-99", today))

        val multiTime = ScheduleItem(
            id = "iqra",
            title = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            distinctTimes = listOf(17 to 15, 19 to 0),
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(),
            airsToday = false,
        )
        assertEquals("٥:١٥ م / ٧:٠٠ م · ٣٠ دقيقة", formatItemTimeAndDuration(multiTime, isCatalogMode = true))
        assertEquals("٥:١٥ م · ٣٠ دقيقة", formatItemTimeAndDuration(multiTime, isCatalogMode = false))
        assertEquals("الأحد، الثلاثاء · لا يُذاع اليوم", formatItemDaysLine(multiTime, isCatalogMode = true, hasToday = true))
        assertEquals("الأحد، الثلاثاء", formatItemDaysLine(multiTime, isCatalogMode = false, hasToday = true))

        val dailyItem = multiTime.copy(observedDays = ALL_DAYS, airsToday = true)
        assertEquals("كل يوم", formatItemDaysLine(dailyItem, isCatalogMode = true, hasToday = true))
        assertNull(formatItemDaysLine(dailyItem, isCatalogMode = false, hasToday = true))
    }

    @Test
    fun downloadProgressFormattingProducesArabicLabels() {
        assertEquals("في قائمة الانتظار…", formatEpisodeDownloadLabel(EpisodeDownloadUi(queued = true)))
        assertEquals("جارٍ بدء التحميل…", formatEpisodeDownloadLabel(EpisodeDownloadUi()))
        assertEquals(
            "جارٍ التحميل · ٤٥٪ (٩.٠ / ٢٠.٠ م.ب)",
            formatEpisodeDownloadLabel(
                EpisodeDownloadUi(
                    progressFraction = 0.45f,
                    downloadedBytes = 9L * 1_048_576,
                    totalBytes = 20L * 1_048_576,
                ),
            ),
        )
        assertEquals(
            "جارٍ التحميل · ٣ م.ب",
            formatEpisodeDownloadLabel(EpisodeDownloadUi(downloadedBytes = 3L * 1_048_576, totalBytes = -1L)),
        )

        assertNull(formatSyncProgressDetail(HomeSyncStatus(syncing = true)))
        assertEquals(
            "٣.٢ م.ب",
            formatSyncProgressDetail(
                HomeSyncStatus(
                    syncing = true,
                    downloadedBytes = (3.2 * 1_048_576).toLong(),
                    totalBytes = -1L,
                ),
            ),
        )
        assertEquals(
            "٤٥٪ · ٩.٠ / ٢٠.٠ م.ب",
            formatSyncProgressDetail(
                HomeSyncStatus(
                    syncing = true,
                    progressFraction = 0.45f,
                    downloadedBytes = 9L * 1_048_576,
                    totalBytes = 20L * 1_048_576,
                ),
            ),
        )
    }
}
