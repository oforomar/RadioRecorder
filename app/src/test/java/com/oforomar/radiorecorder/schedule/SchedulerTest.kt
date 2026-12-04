package com.oforomar.radiorecorder.schedule

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SchedulerTest {

    private val cairo = ZoneId.of("Africa/Cairo")

    private fun ms(date: LocalDate, hour: Int, minute: Int, second: Int = 0, zone: ZoneId = cairo): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute, second), zone).toInstant().toEpochMilli()

    @Test
    fun disabledOrEmptyDaysReturnsNull() {
        val date = LocalDate.of(2026, 11, 30)
        val disabled = Program(id = 1, name = "برنامج", hour = 10, minute = 0, durationMin = 30, enabled = false)
        val noDays = Program(id = 2, name = "برنامج", hour = 10, minute = 0, durationMin = 30, days = 0)

        assertNull(Scheduler.nextOccurrence(disabled, ms(date, 9, 0), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo))
        assertNull(Scheduler.nextOccurrence(noDays, ms(date, 9, 0), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo))
    }

    @Test
    fun schedulesSameDayWithLeadAndTrailPadding() {
        val date = LocalDate.of(2026, 11, 30)
        val p = Program(id = 1, name = "الإسلام والحياة", hour = 15, minute = 5, durationMin = 48)

        val occ = Scheduler.nextOccurrence(
            p = p,
            from = ms(date, 14, 0),
            catchUp = false,
            lead = 1,
            trail = 2,
            handledUntil = 0,
            zone = cairo,
        )
        assertNotNull(occ)
        assertEquals(date, occ!!.airDate)
        assertEquals(ms(date, 15, 4), occ.startAt)
        assertEquals(ms(date, 15, 55), occ.endAt)
    }

    @Test
    fun skipsNonMatchingDaysOfWeek() {
        // 2026-11-30 is Monday; program runs on Friday only (2026-12-04).
        val monday = LocalDate.of(2026, 11, 30)
        val p = Program(id = 1, name = "خطبة الجمعة", hour = 12, minute = 0, durationMin = 45, days = DayOfWeek.FRIDAY.bit())

        val occ = Scheduler.nextOccurrence(p, ms(monday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertNotNull(occ)
        assertEquals(LocalDate.of(2026, 12, 4), occ!!.airDate)
    }

    @Test
    fun catchUpPicksActiveAiringUnlessAlreadyHandledOrAlmostOver() {
        val date = LocalDate.of(2026, 11, 30)
        val p = Program(id = 1, name = "برنامج", hour = 15, minute = 0, durationMin = 30)
        val expectedEnd = ms(date, 15, 32)

        // Mid-program at 15:10 with catchUp = true -> returns today's occurrence.
        val caughtUp = Scheduler.nextOccurrence(p, ms(date, 15, 10), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(date, caughtUp!!.airDate)

        // With catchUp = false -> moves to tomorrow.
        val noCatchUp = Scheduler.nextOccurrence(p, ms(date, 15, 10), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(date.plusDays(1), noCatchUp!!.airDate)

        // Already handled -> moves to tomorrow.
        val handled = Scheduler.nextOccurrence(p, ms(date, 15, 10), catchUp = true, lead = 1, trail = 2, handledUntil = expectedEnd, zone = cairo)
        assertEquals(date.plusDays(1), handled!!.airDate)

        // Less than 60s remaining (15:31:30, end is 15:32:00) -> moves to tomorrow.
        val almostOver = Scheduler.nextOccurrence(p, ms(date, 15, 31, 30), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(date.plusDays(1), almostOver!!.airDate)
    }

    @Test
    fun catchUpHandlesMidnightCrossingFromPreviousDay() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val p = Program(id = 1, name = "ابتهال", hour = 23, minute = 50, durationMin = 30, days = ALL_DAYS)

        // At 00:05 on Dec 1, Nov 30's 23:50 airing (ends 00:22) is still on air.
        val occ = Scheduler.nextOccurrence(p, ms(dec1, 0, 5), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertNotNull(occ)
        assertEquals(LocalDate.of(2026, 11, 30), occ!!.airDate)
        assertEquals(ms(dec1, 0, 22), occ.endAt)
    }

    @Test
    fun cairoDstSpringForwardPreservesWallClockTime() {
        // Egypt DST starts last Friday of April (2026-04-24 00:00 -> 01:00, UTC+2 -> UTC+3).
        val beforeDst = LocalDate.of(2026, 4, 23)
        val p = Program(id = 1, name = "برنامج المساء", hour = 21, minute = 0, durationMin = 30)

        val occ = Scheduler.nextOccurrence(p, ms(beforeDst, 22, 0), catchUp = false, lead = 0, trail = 0, handledUntil = 0, zone = cairo)
        assertNotNull(occ)
        val scheduledLocal = Instant.ofEpochMilli(occ!!.startAt).atZone(cairo)
        assertEquals(LocalDate.of(2026, 4, 24), scheduledLocal.toLocalDate())
        assertEquals(21, scheduledLocal.hour)
        assertEquals(0, scheduledLocal.minute)
    }

    @Test
    fun nextSyncAtTargetsNext0005CairoStrictlyOverOneMinuteAhead() {
        val date = LocalDate.of(2026, 11, 30)

        // Before 00:05 -> same day 00:05.
        val sameDay = Scheduler.nextSyncAt(ms(date, 0, 0))
        assertEquals(ms(date, 0, 5), sameDay)

        // At 00:04:30 (only 30s away) -> next day 00:05.
        val withinMinute = Scheduler.nextSyncAt(ms(date, 0, 4, 30))
        assertEquals(ms(date.plusDays(1), 0, 5), withinMinute)

        // After 00:05 -> next day 00:05.
        val afterSync = Scheduler.nextSyncAt(ms(date, 14, 0))
        assertEquals(ms(date.plusDays(1), 0, 5), afterSync)
    }

    @Test
    fun hasSyncedProgramsRequiresEnabledAndSyncedState() {
        val manual = Program(id = 1, name = "يدوي", hour = 10, minute = 0, durationMin = 30, enabled = true, scheduleId = "")
        val disabledSynced = Program(id = 2, name = "متوقف", hour = 11, minute = 0, durationMin = 30, enabled = false, scheduleId = "prog_abc")
        val activeSynced = Program(id = 3, name = "متزامن", hour = 12, minute = 0, durationMin = 30, enabled = true, scheduleId = "prog_def")
        val awaiting = Program(id = 4, name = "مراقب", hour = 0, minute = 0, durationMin = 30, enabled = true, awaitingSchedule = true)

        assertFalse(Scheduler.hasSyncedPrograms(listOf(manual, disabledSynced)))
        assertTrue(Scheduler.hasSyncedPrograms(listOf(manual, disabledSynced, activeSynced)))
        assertTrue(Scheduler.hasSyncedPrograms(listOf(manual, awaiting)))
    }

    @Test
    fun nextOccurrenceReturnsNullForAwaitingSchedule() {
        val date = LocalDate.of(2026, 11, 30)
        val awaiting = Program(
            id = 1, name = "حديث الروح", hour = 0, minute = 0, durationMin = 30,
            scheduleId = "prog_watch", awaitingSchedule = true,
        )
        assertNull(Scheduler.nextOccurrence(awaiting, ms(date, 9, 0), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo))
    }

    @Test
    fun nextOccurrenceUsesObservedDaysAndConfirmedDate() {
        val monday = LocalDate.of(2026, 11, 30)
        val tuesday = LocalDate.of(2026, 12, 1)
        val weeklyAuto = Program(
            id = 1,
            name = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            days = ALL_DAYS,
            scheduleId = "prog_iqra",
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit(),
        )

        // On Monday without confirmedDate -> skips Monday and targets Tuesday.
        val nextTue = Scheduler.nextOccurrence(weeklyAuto, ms(monday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(tuesday, nextTue!!.airDate)

        // If online sync confirms Monday airing -> schedules Monday automatically.
        val confirmedMon = weeklyAuto.copy(confirmedDate = monday.toString())
        val nextMon = Scheduler.nextOccurrence(confirmedMon, ms(monday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(monday, nextMon!!.airDate)
    }

    @Test
    fun nextOccurrencePinsSyncedProgramsToCairoByDefault() {
        val newYork = ZoneId.of("America/New_York")
        val synced = Program(
            id = 1, name = "الإسلام والحياة", hour = 15, minute = 5, durationMin = 48,
            scheduleId = "prog_islam",
        )
        val manual = synced.copy(scheduleId = "")

        assertEquals(Scheduler.CAIRO_ZONE, Scheduler.zoneFor(synced, newYork))
        assertEquals(newYork, Scheduler.zoneFor(manual, newYork))

        // Call nextOccurrence without passing zone; synced program must still compute in Africa/Cairo.
        val date = LocalDate.of(2026, 11, 30)
        val from = ms(date, 12, 0, zone = cairo)
        val occ = Scheduler.nextOccurrence(synced, from, catchUp = false, lead = 0, trail = 0, handledUntil = 0)
        assertNotNull(occ)
        assertEquals(date, occ!!.airDate)
        assertEquals(ms(date, 15, 5, zone = cairo), occ.startAt)
    }

    @Test
    fun nextOccurrenceSkipsAbsentSyncedDateAndFallsBackOnNextDay() {
        val monday = LocalDate.of(2026, 11, 30)
        val tuesday = LocalDate.of(2026, 12, 1)
        val dailySynced = Program(
            id = 1,
            name = "برنامج يومي",
            hour = 15,
            minute = 0,
            durationMin = 30,
            scheduleId = "prog_daily",
            skippedDate = "2026-11-30",
        )

        // On Monday before air time -> skips Monday and schedules Tuesday.
        val skippedMonday = Scheduler.nextOccurrence(dailySynced, ms(monday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(tuesday, skippedMonday!!.airDate)

        // On Monday during normal air time with catchUp = true -> still skips Monday.
        val noCatchUpOnSkipped = Scheduler.nextOccurrence(dailySynced, ms(monday, 15, 10), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(tuesday, noCatchUpOnSkipped!!.airDate)

        // On Tuesday (e.g., if offline so skippedDate is still Monday) -> falls back and records Tuesday.
        val offlineFallbackTuesday = Scheduler.nextOccurrence(dailySynced, ms(tuesday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(tuesday, offlineFallbackTuesday!!.airDate)

        // Manual program is never skipped even if skippedDate is populated.
        val manual = dailySynced.copy(scheduleId = "")
        val manualMonday = Scheduler.nextOccurrence(manual, ms(monday, 10, 0), catchUp = false, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertEquals(monday, manualMonday!!.airDate)
    }

    @Test
    fun nextOccurrenceSkipsWeeklyProgramToFollowingWeekAndAvoidsMidnightCatchUp() {
        // Friday 2026-12-04 skipped -> schedules next Friday 2026-12-11.
        val friday = LocalDate.of(2026, 12, 4)
        val weekly = Program(
            id = 1,
            name = "خطبة الجمعة",
            hour = 12,
            minute = 0,
            durationMin = 45,
            days = DayOfWeek.FRIDAY.bit(),
            scheduleId = "prog_friday",
            skippedDate = "2026-12-04",
        )
        val nextWeek = Scheduler.nextOccurrence(weekly, ms(friday, 10, 0), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertNotNull(nextWeek)
        assertEquals(LocalDate.of(2026, 12, 11), nextWeek!!.airDate)

        // Late-night program skipped on Nov 30 does not catch up at 00:05 on Dec 1.
        val dec1 = LocalDate.of(2026, 12, 1)
        val lateNight = Program(
            id = 2,
            name = "ابتهال",
            hour = 23,
            minute = 50,
            durationMin = 30,
            scheduleId = "prog_ibtihal",
            skippedDate = "2026-11-30",
        )
        val dec1Occ = Scheduler.nextOccurrence(lateNight, ms(dec1, 0, 5), catchUp = true, lead = 1, trail = 2, handledUntil = 0, zone = cairo)
        assertNotNull(dec1Occ)
        assertEquals(dec1, dec1Occ!!.airDate)
    }
}
