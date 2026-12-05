package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ScheduleSyncTest {

    @Test
    fun cacheSerializationRoundTripPreservesArchiveAndCatalogFields() {
        val original = ScheduleFeed(
            date = "all",
            updatedAt = "2026-12-05T01:30:00Z",
            availableDates = listOf("2026-12-05", "2026-12-04"),
            hasToday = true,
            todayDate = "2026-12-05",
            programs = listOf(
                ScheduleItem(
                    id = "prog_1111111111",
                    title = "القرآن المجود",
                    hour = 6,
                    minute = 0,
                    durationMin = 45,
                    episodeId = "2026-12-05_prog_1111111111_0600",
                    airDate = "2026-12-05",
                    startEpochMs = 1_796_443_200_000L,
                    endEpochMs = 1_796_445_900_000L,
                    available = true,
                    status = "OK",
                    bytes = 2_700_000L,
                    gapSec = 0,
                    radioProgrammeId = "uuid-qm",
                    observedDays = DayOfWeek.SATURDAY.bit() or DayOfWeek.SUNDAY.bit(),
                    singleDailySlot = false,
                    distinctTimes = listOf(6 to 0, 6 to 20),
                    airsToday = true,
                ),
            ),
        )
        val roundTripped = ScheduleSync.parseCachedFeed(ScheduleSync.serializeFeed(original))
        assertEquals(original, roundTripped)

        // Legacy cache JSON without catalog keys loads safely with defaults.
        val legacyRaw = """{"date":"2026-12-05","updatedAt":"t","programs":[{"id":"p1","title":"ب","start":"08:00","durationMinutes":30}]}"""
        val legacyParsed = ScheduleSync.parseCachedFeed(legacyRaw)
        assertEquals("", legacyParsed.programs[0].radioProgrammeId)
        assertEquals(0, legacyParsed.programs[0].observedDays)
        assertFalse(legacyParsed.programs[0].singleDailySlot)
        assertTrue(legacyParsed.programs[0].airsToday)
        assertTrue(legacyParsed.hasToday)
    }

    @Test
    fun circularMinuteDiffHandlesMidnightWraparound() {
        assertEquals(0, ScheduleSync.circularMinuteDiff(600, 600))
        assertEquals(20, ScheduleSync.circularMinuteDiff(23 * 60 + 50, 10))
        assertEquals(20, ScheduleSync.circularMinuteDiff(10, 23 * 60 + 50))
        assertEquals(720, ScheduleSync.circularMinuteDiff(0, 720))
    }

    @Test
    fun computeProgramUpdatesMatchesOnlySpecificSlotWithinDriftLimit() {
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")
        val ibtihalId = ScheduleSync.makeProgramId("ابتهال")
        val feed = ScheduleFeed(
            date = "2026-11-30",
            updatedAt = "2026-11-30T10:00:00Z",
            programs = listOf(
                ScheduleItem(quranId, "القرآن المجود", hour = 6, minute = 15, durationMin = 50),
                ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45),
                ScheduleItem(ibtihalId, "ابتهال", hour = 0, minute = 5, durationMin = 15),
            ),
        )

        val morningQuran = Program(id = 1, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 45, scheduleId = quranId, slotMinutes = 6 * 60)
        val eveningQuranAlreadyConfirmed = Program(
            id = 2, name = "القرآن المجود", hour = 20, minute = 30, durationMin = 45,
            scheduleId = quranId, slotMinutes = 20 * 60 + 30, confirmedDate = "2026-11-30",
        )
        val midnightIbtihal = Program(id = 3, name = "ابتهال", hour = 23, minute = 50, durationMin = 20, scheduleId = ibtihalId, slotMinutes = 23 * 60 + 50)
        val tooFarDrift = Program(id = 4, name = "القرآن المجود", hour = 14, minute = 0, durationMin = 30, scheduleId = quranId, slotMinutes = 14 * 60)
        val manualProgram = Program(id = 5, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 30, scheduleId = "")
        val missingProgram = Program(id = 6, name = "برنامج أسبوعي", hour = 10, minute = 0, durationMin = 30, scheduleId = "prog_missing", slotMinutes = 600)

        val updates = ScheduleSync.computeProgramUpdates(
            listOf(morningQuran, eveningQuranAlreadyConfirmed, midnightIbtihal, tooFarDrift, manualProgram, missingProgram),
            feed,
        )

        assertEquals(4, updates.size)
        val updatedMorning = updates.first { it.id == 1L }
        assertEquals(6, updatedMorning.hour)
        assertEquals(15, updatedMorning.minute)
        assertEquals(50, updatedMorning.durationMin)
        assertEquals("", updatedMorning.skippedDate)
        assertEquals("2026-11-30", updatedMorning.confirmedDate)

        val updatedMidnight = updates.first { it.id == 3L }
        assertEquals(0, updatedMidnight.hour)
        assertEquals(5, updatedMidnight.minute)
        assertEquals(15, updatedMidnight.durationMin)
        assertEquals("2026-11-30", updatedMidnight.confirmedDate)

        val skippedTooFar = updates.first { it.id == 4L }
        assertEquals("2026-11-30", skippedTooFar.skippedDate)

        val skippedMissing = updates.first { it.id == 6L }
        assertEquals("2026-11-30", skippedMissing.skippedDate)

        // Second run same day is idempotent.
        assertTrue(ScheduleSync.computeProgramUpdates(updates, feed).isEmpty())
    }

    @Test
    fun computeProgramUpdatesClearsSkipWhenProgramReappears() {
        val quranId = "prog_quran"
        val feed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "2026-12-01T01:30:00Z",
            programs = listOf(ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45)),
        )
        val returned = Program(
            id = 1, name = "القرآن المجود", hour = 20, minute = 30, durationMin = 45,
            scheduleId = quranId, slotMinutes = 20 * 60 + 30, skippedDate = "2026-11-30",
        )
        val updates = ScheduleSync.computeProgramUpdates(listOf(returned), feed)
        assertEquals(1, updates.size)
        assertEquals("", updates[0].skippedDate)
        assertEquals("2026-12-01", updates[0].confirmedDate)
        assertTrue(ScheduleSync.computeProgramUpdates(listOf(returned.copy(skippedDate = "")), feed.copy(date = "")).isEmpty())
    }

    @Test
    fun computeProgramUpdatesHandlesUuidArabicNormalizationSingleDailyShiftsAndAwaitingLockOn() {
        val iqra = Program(
            id = 10L,
            name = "إقرأوا القران",
            hour = 17,
            minute = 15,
            durationMin = 30,
            scheduleId = "prog_old",
            radioProgrammeId = "uuid-iqra",
            slotMinutes = 17 * 60 + 15,
            observedDays = DayOfWeek.SUNDAY.bit(),
            singleDailySlot = true,
        )
        val awaiting = ProgramActions.buildAwaitingProgram("سهرة  رمضانية")

        val shiftedFeed = ScheduleFeed(
            date = "2026-12-01", // Tuesday
            updatedAt = "t",
            programs = listOf(
                ScheduleItem(
                    id = "prog_renamed",
                    title = "اقرؤا القرآن",
                    hour = 19,
                    minute = 30, // >90m shift allowed for singleDailySlot with 1 candidate
                    durationMin = 35,
                    radioProgrammeId = "uuid-iqra",
                ),
                ScheduleItem(
                    id = "prog_ramadan",
                    title = "سهرة رمضانية",
                    hour = 22,
                    minute = 15,
                    durationMin = 45,
                    radioProgrammeId = "uuid-ramadan",
                ),
            ),
        )

        val updates = ScheduleSync.computeProgramUpdates(listOf(iqra, awaiting), shiftedFeed)
        assertEquals(2, updates.size)

        val updatedIqra = updates.first { it.id == 10L }
        assertEquals(19, updatedIqra.hour)
        assertEquals(30, updatedIqra.minute)
        assertEquals(DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(), updatedIqra.observedDays)
        assertEquals("2026-12-01", updatedIqra.confirmedDate)

        val lockedAwaiting = updates.first { it.id == 0L }
        assertFalse(lockedAwaiting.awaitingSchedule)
        assertEquals(22, lockedAwaiting.hour)
        assertEquals(15, lockedAwaiting.minute)
        assertEquals(45, lockedAwaiting.durationMin)
        assertEquals("uuid-ramadan", lockedAwaiting.radioProgrammeId)
        assertEquals("prog_ramadan", lockedAwaiting.scheduleId)
    }

    @Test
    fun computeCatalogProgramUpdatesResolvesAwaitingAndBackfillsObservedMetadata() {
        val awaiting = ProgramActions.buildAwaitingProgram("اقراوا القران")
        val existingWeekly = Program(
            id = 2L,
            name = "ندوة الأسبوع",
            hour = 11,
            minute = 0,
            durationMin = 40,
            scheduleId = "prog_nadwa",
            slotMinutes = 660,
        )
        val absentToday = Program(
            id = 3L,
            name = "برنامج قديم",
            hour = 9,
            minute = 0,
            durationMin = 30,
            scheduleId = "prog_absent",
            slotMinutes = 540,
            confirmedDate = "2026-12-05",
        )
        val catalog = ScheduleFeed(
            date = "all",
            updatedAt = "t",
            hasToday = true,
            todayDate = "2026-12-05",
            programs = listOf(
                ScheduleItem(
                    id = "prog_iqra",
                    title = "اقْرَأُوا القُرْآن",
                    hour = 17,
                    minute = 15,
                    durationMin = 30,
                    radioProgrammeId = "uuid-iqra",
                    observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(),
                    singleDailySlot = true,
                    airsToday = false,
                ),
                ScheduleItem(
                    id = "prog_nadwa",
                    title = "ندوة الأسبوع",
                    hour = 11,
                    minute = 0,
                    durationMin = 40,
                    radioProgrammeId = "uuid-nadwa",
                    observedDays = DayOfWeek.SATURDAY.bit(),
                    singleDailySlot = true,
                    airsToday = true,
                ),
            ),
        )

        val updates = ScheduleSync.computeCatalogProgramUpdates(listOf(awaiting, existingWeekly, absentToday), catalog)
        assertEquals(3, updates.size)

        val resolved = updates[0]
        assertFalse(resolved.awaitingSchedule)
        assertEquals("2026-12-05", resolved.skippedDate)
        assertEquals(DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(), resolved.observedDays)

        val enriched = updates[1]
        assertEquals("uuid-nadwa", enriched.radioProgrammeId)
        assertEquals(DayOfWeek.SATURDAY.bit(), enriched.observedDays)
        assertEquals("2026-12-05", enriched.confirmedDate)

        val skippedAbsent = updates[2]
        assertEquals("2026-12-05", skippedAbsent.skippedDate)
        assertEquals("", skippedAbsent.confirmedDate)
    }

    @Test
    fun findMatchingProgramDistinguishesRepeatedSlotsAndMatchesSingleDailyAndUuid() {
        val quranId = "prog_quran"
        val saved = listOf(
            Program(id = 1, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 45, scheduleId = quranId, slotMinutes = 6 * 60),
            Program(id = 2, name = "اقرأوا القرآن", hour = 17, minute = 15, durationMin = 30, radioProgrammeId = "uuid-iqra", slotMinutes = 1035, singleDailySlot = true),
        )
        val morningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 6, minute = 30, durationMin = 45, distinctTimes = listOf(6 to 0))
        val eveningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45, distinctTimes = listOf(20 to 30))
        val shiftedIqra = ScheduleItem("prog_new", "اقرؤا القرآن", hour = 19, minute = 45, durationMin = 30, radioProgrammeId = "uuid-iqra", singleDailySlot = true)

        assertNotNull(ScheduleSync.findMatchingProgram(saved, morningSlot))
        assertNull(ScheduleSync.findMatchingProgram(saved, eveningSlot))
        assertNotNull(ScheduleSync.findMatchingProgram(saved, shiftedIqra))
    }
}
