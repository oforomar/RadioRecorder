package com.oforomar.radiorecorder.ui

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.SlotAiring
import com.oforomar.radiorecorder.model.WeeklyProgramSlot
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class SchedulePickerFilterTest {

    private val dailySlot = WeeklyProgramSlot(
        scheduleId = "prog_islam",
        radioProgrammeId = "uuid-islam",
        title = "الإسلام والحياة",
        hour = 15,
        minute = 5,
        durationMin = 48,
        observedDays = ALL_DAYS,
        singleDailySlot = true,
        distinctTimes = listOf(15 to 5),
        airings = listOf(SlotAiring("2026-11-30", DayOfWeek.MONDAY, 15, 5, 48)),
        airsToday = true,
    )

    private val weeklySlot = WeeklyProgramSlot(
        scheduleId = "prog_iqra",
        radioProgrammeId = "uuid-iqra",
        title = "اقرؤا القرآن",
        hour = 17,
        minute = 15,
        durationMin = 30,
        observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit(),
        singleDailySlot = true,
        distinctTimes = listOf(17 to 15, 18 to 57),
        airings = listOf(
            SlotAiring("2026-12-01", DayOfWeek.TUESDAY, 18, 57, 30),
            SlotAiring("2026-11-29", DayOfWeek.SUNDAY, 17, 15, 30),
        ),
        airsToday = false,
    )

    @Test
    fun scheduleFilterKeyRoundTrips() {
        assertEquals(ScheduleFilter.Today, ScheduleFilter.fromSavedKey(ScheduleFilter.Today.toSavedKey()))
        assertEquals(ScheduleFilter.AllWeek, ScheduleFilter.fromSavedKey(ScheduleFilter.AllWeek.toSavedKey()))
        val tue = ScheduleFilter.Weekday(DayOfWeek.TUESDAY)
        assertEquals(tue, ScheduleFilter.fromSavedKey(tue.toSavedKey()))
        assertEquals(ScheduleFilter.AllWeek, ScheduleFilter.fromSavedKey("unknown"))
    }

    @Test
    fun filterWeeklySlotsAppliesChipFilterWhenNotSearchingAndSearchesAllDaysWithArabicNormalization() {
        val slots = listOf(dailySlot, weeklySlot)

        // Today chip filters to airsToday only.
        assertEquals(listOf(dailySlot), filterWeeklySlots(slots, ScheduleFilter.Today, ""))

        // AllWeek chip returns all loaded slots.
        assertEquals(slots, filterWeeklySlots(slots, ScheduleFilter.AllWeek, ""))

        // Weekday chip filters by observedDays.
        assertEquals(listOf(dailySlot, weeklySlot), filterWeeklySlots(slots, ScheduleFilter.Weekday(DayOfWeek.TUESDAY), ""))
        assertEquals(listOf(dailySlot), filterWeeklySlots(slots, ScheduleFilter.Weekday(DayOfWeek.MONDAY), ""))

        // Typing a search query ALWAYS searches across ALL loaded days (even while Today chip is active!)
        // and uses Arabic normalization (اقروا القران matches اقرؤا القرآن).
        assertEquals(listOf(weeklySlot), filterWeeklySlots(slots, ScheduleFilter.Today, "اقروا القران"))
        assertEquals(listOf(dailySlot), filterWeeklySlots(slots, ScheduleFilter.Weekday(DayOfWeek.FRIDAY), "الاسلام والحياه"))
    }

    @Test
    fun formatSlotTimeAndDurationShowsMultipleTimesAndSpecificDayTime() {
        assertEquals("٣:٠٥ م • ٤٨ دقيقة", formatSlotTimeAndDuration(dailySlot))
        assertEquals("٥:١٥ م / ٦:٥٧ م • ٣٠ دقيقة", formatSlotTimeAndDuration(weeklySlot))
        assertEquals("٦:٥٧ م • ٣٠ دقيقة", formatSlotTimeAndDuration(weeklySlot, specificDay = DayOfWeek.TUESDAY))
        assertEquals("٥:١٥ م • ٣٠ دقيقة", formatSlotTimeAndDuration(weeklySlot, specificDay = DayOfWeek.SUNDAY))

        val threeTimes = weeklySlot.copy(distinctTimes = listOf(10 to 0, 14 to 30, 18 to 57))
        assertEquals("١٠:٠٠ ص / ٢:٣٠ م / ٦:٥٧ م • ٣٠ دقيقة", formatSlotTimeAndDuration(threeTimes))

        val fourTimes = weeklySlot.copy(distinctTimes = listOf(8 to 0, 12 to 30, 17 to 15, 21 to 0))
        assertEquals("٥:١٥ م (مواعيد متعددة) • ٣٠ دقيقة", formatSlotTimeAndDuration(fourTimes))
    }

    @Test
    fun groupSlotsByPeriodPartitionsBroadcastDayCleanly() {
        val fajrSlot = dailySlot.copy(scheduleId = "fajr", hour = 5, minute = 0)
        val nightSlot = dailySlot.copy(scheduleId = "night", hour = 23, minute = 30)
        val grouped = groupSlotsByPeriod(listOf(nightSlot, weeklySlot, dailySlot, fajrSlot))

        assertEquals(
            listOf(
                BroadcastPeriod.FAJR_MORNING,
                BroadcastPeriod.NOON_ASR,
                BroadcastPeriod.MAGHRIB_ISHA,
                BroadcastPeriod.NIGHT,
            ),
            grouped.map { it.first },
        )
        assertEquals(listOf(fajrSlot), grouped[0].second)
        assertEquals(listOf(dailySlot), grouped[1].second)
        assertEquals(listOf(weeklySlot), grouped[2].second)
        assertEquals(listOf(nightSlot), grouped[3].second)
    }

    @Test
    fun isSlotOnAirNowHandlesRegularAndOvernightPrograms() {
        // dailySlot is 15:05 for 48 min -> 905..952
        assertTrue(isSlotOnAirNow(dailySlot, nowMinutesCairo = 15 * 60 + 10, hasTodayFeed = true))
        assertFalse(isSlotOnAirNow(dailySlot, nowMinutesCairo = 15 * 60 + 53, hasTodayFeed = true))
        assertFalse(isSlotOnAirNow(dailySlot, nowMinutesCairo = 15 * 60 + 10, hasTodayFeed = false))
        assertFalse(isSlotOnAirNow(weeklySlot, nowMinutesCairo = 17 * 60 + 20, hasTodayFeed = true))

        // Overnight slot: 23:45 for 30 min -> 23:45..00:15
        val overnight = dailySlot.copy(hour = 23, minute = 45, durationMin = 30, airsToday = true)
        assertTrue(isSlotOnAirNow(overnight, nowMinutesCairo = 23 * 60 + 50, hasTodayFeed = true))
        assertTrue(isSlotOnAirNow(overnight, nowMinutesCairo = 10, hasTodayFeed = true))
        assertFalse(isSlotOnAirNow(overnight, nowMinutesCairo = 15, hasTodayFeed = true))
    }
}
