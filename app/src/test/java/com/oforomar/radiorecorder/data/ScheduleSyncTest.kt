package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleSyncTest {

    @Test
    fun cacheSerializationRoundTripPreservesArchiveFields() {
        val original = ScheduleFeed(
            date = "2026-12-05",
            updatedAt = "2026-12-05T01:30:00Z",
            availableDates = listOf("2026-12-05", "2026-12-04"),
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
                ),
            ),
        )
        val roundTripped = ScheduleSync.parseCachedFeed(ScheduleSync.serializeFeed(original))
        assertEquals(original, roundTripped)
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
        val quranId = "prog_quran"
        val ibtihalId = "prog_ibtihal"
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
        val eveningQuranUnchanged = Program(id = 2, name = "القرآن المجود", hour = 20, minute = 30, durationMin = 45, scheduleId = quranId, slotMinutes = 20 * 60 + 30)
        val midnightIbtihal = Program(id = 3, name = "ابتهال", hour = 23, minute = 50, durationMin = 20, scheduleId = ibtihalId, slotMinutes = 23 * 60 + 50)
        val tooFarDrift = Program(id = 4, name = "القرآن المجود", hour = 14, minute = 0, durationMin = 30, scheduleId = quranId, slotMinutes = 14 * 60)
        val manualProgram = Program(id = 5, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 30, scheduleId = "")
        val missingProgram = Program(id = 6, name = "برنامج أسبوعي", hour = 10, minute = 0, durationMin = 30, scheduleId = "prog_missing", slotMinutes = 600)

        val updates = ScheduleSync.computeProgramUpdates(
            listOf(morningQuran, eveningQuranUnchanged, midnightIbtihal, tooFarDrift, manualProgram, missingProgram),
            feed,
        )

        assertEquals(4, updates.size)
        val updatedMorning = updates.first { it.id == 1L }
        assertEquals(6, updatedMorning.hour)
        assertEquals(15, updatedMorning.minute)
        assertEquals(50, updatedMorning.durationMin)
        assertEquals("", updatedMorning.skippedDate)

        val updatedMidnight = updates.first { it.id == 3L }
        assertEquals(0, updatedMidnight.hour)
        assertEquals(5, updatedMidnight.minute)
        assertEquals(15, updatedMidnight.durationMin)

        val skippedTooFar = updates.first { it.id == 4L }
        assertEquals("2026-11-30", skippedTooFar.skippedDate)

        val skippedMissing = updates.first { it.id == 6L }
        assertEquals("2026-11-30", skippedMissing.skippedDate)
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
        assertTrue(ScheduleSync.computeProgramUpdates(listOf(returned.copy(skippedDate = "")), feed.copy(date = "")).isEmpty())
    }

    @Test
    fun findMatchingProgramDistinguishesRepeatedTitlesBySlot() {
        val quranId = "prog_quran"
        val saved = listOf(
            Program(id = 1, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 45, scheduleId = quranId, slotMinutes = 6 * 60),
        )
        val morningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 6, minute = 30, durationMin = 45)
        val eveningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45)

        assertNotNull(ScheduleSync.findMatchingProgram(saved, morningSlot))
        assertNull(ScheduleSync.findMatchingProgram(saved, eveningSlot))
    }
}
