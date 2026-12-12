package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class EpisodeSyncTest {

    @Test
    fun selectPendingScheduleEpisodesRespectsDaysDownloadedAndDismissed() {
        // 2026-12-05 is Saturday, 2026-12-04 is Friday, 2026-12-03 is Thursday.
        val prog = Program(
            id = 1L,
            name = "خطبة الجمعة",
            hour = 12,
            minute = 0,
            durationMin = 45,
            days = DayOfWeek.FRIDAY.bit() or DayOfWeek.SATURDAY.bit(),
            scheduleId = "prog_fri",
        )
        val epSat = ServerEpisode("ep_sat", "prog_fri", "خطبة", "2026-12-05", 12, 0, 45, 3000, 4000, 100_000, 0, RecStatus.OK)
        val epFri = ServerEpisode("ep_fri", "prog_fri", "خطبة", "2026-12-04", 12, 0, 45, 2000, 3000, 100_000, 0, RecStatus.OK)
        val epThu = ServerEpisode("ep_thu", "prog_fri", "خطبة", "2026-12-03", 12, 0, 45, 1000, 2000, 100_000, 0, RecStatus.OK)

        val alreadyDownloaded = listOf(
            Recording(
                id = 10L, programId = 1L, programName = "خطبة الجمعة",
                uri = "content://media/1", fileName = "f.mp3",
                startedAt = 2000, endedAt = 3000, bytes = 100_000, gapSec = 0,
                status = RecStatus.OK, remoteId = "ep_fri",
            ),
        )

        val pending = EpisodeSync.selectPendingScheduleEpisodes(
            program = prog,
            remoteEpisodes = listOf(epThu, epFri, epSat),
            existingRecordings = alreadyDownloaded,
            dismissedIds = emptySet(),
        )
        // Thursday excluded by day mask, Friday excluded because downloaded; only Saturday remains.
        assertEquals(listOf("ep_sat"), pending.map { it.episodeId })

        // If user dismissed Saturday, nothing remains.
        val afterDismiss = EpisodeSync.selectPendingScheduleEpisodes(
            program = prog,
            remoteEpisodes = listOf(epSat),
            existingRecordings = alreadyDownloaded,
            dismissedIds = setOf("ep_sat"),
        )
        assertTrue(afterDismiss.isEmpty())

        // Awaiting programs never download until resolveAwaitingFromEpisodes locks them onto a slot.
        val awaiting = ProgramActions.buildAwaitingProgram("خطبة الجمعة")
        assertTrue(
            EpisodeSync.selectPendingScheduleEpisodes(
                program = awaiting,
                remoteEpisodes = listOf(epSat),
                existingRecordings = emptyList(),
                dismissedIds = emptySet(),
            ).isEmpty(),
        )
    }

    @Test
    fun resolveAwaitingFromEpisodesLocksSlotObservedDaysAndUuid() {
        val awaiting = ProgramActions.buildAwaitingProgram("اقرؤا القرآن", nowMs = 500L)
        val epSun = ServerEpisode(
            episodeId = "2026-11-29_prog_iqra_1715",
            scheduleId = "prog_iqra",
            title = "اقرؤا القرآن",
            airDate = "2026-11-29", // Sunday
            hour = 17,
            minute = 15,
            durationMin = 30,
            startEpochMs = 1_000L,
            endEpochMs = 2_000L,
            bytes = 500_000L,
            gapSec = 0,
            status = RecStatus.OK,
            radioProgrammeId = "uuid-iqra",
            singleDailySlot = true,
        )
        val epTue = epSun.copy(
            episodeId = "2026-12-01_prog_iqra_1845",
            airDate = "2026-12-01", // Tuesday
            hour = 18,
            minute = 45,
            startEpochMs = 3_000L,
            endEpochMs = 4_000L,
        )

        val resolved = EpisodeSync.resolveAwaitingFromEpisodes(awaiting, listOf(epSun, epTue))!!
        assertEquals(false, resolved.awaitingSchedule)
        assertEquals(18, resolved.hour)
        assertEquals(45, resolved.minute)
        assertEquals(18 * 60 + 45, resolved.slotMinutes)
        assertEquals("prog_iqra", resolved.scheduleId)
        assertEquals("uuid-iqra", resolved.radioProgrammeId)
        assertEquals(DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(), resolved.observedDays)
        assertTrue(resolved.singleDailySlot)

        // Once resolved with ALL_DAYS, both Sunday and Tuesday episodes qualify for auto-download.
        val pending = EpisodeSync.selectPendingScheduleEpisodes(
            program = resolved,
            remoteEpisodes = listOf(epSun, epTue),
            existingRecordings = emptyList(),
            dismissedIds = emptySet(),
        )
        assertEquals(2, pending.size)
    }

    @Test
    fun selectPendingScheduleEpisodesSkipsEpisodesOlderThanAddedAtAndInFlight() {
        val prog = Program(
            id = 1L,
            name = "تفسير",
            hour = 10,
            minute = 0,
            durationMin = 30,
            scheduleId = "prog_tafseer",
            addedAt = 5_000L,
        )
        val oldEp = ServerEpisode("ep_old", "prog_tafseer", "تفسير", "2026-12-04", 10, 0, 30, 1_000, 4_000, 100_000, 0, RecStatus.OK)
        val boundaryEp = ServerEpisode("ep_eq", "prog_tafseer", "تفسير", "2026-12-04", 10, 0, 30, 2_000, 5_000, 100_000, 0, RecStatus.OK)
        val newEp = ServerEpisode("ep_new", "prog_tafseer", "تفسير", "2026-12-05", 10, 0, 30, 6_000, 9_000, 100_000, 0, RecStatus.OK)
        val inFlightEp = ServerEpisode("ep_fly", "prog_tafseer", "تفسير", "2026-12-05", 11, 0, 30, 10_000, 13_000, 100_000, 0, RecStatus.OK)

        val pending = EpisodeSync.selectPendingScheduleEpisodes(
            program = prog,
            remoteEpisodes = listOf(oldEp, boundaryEp, newEp, inFlightEp),
            existingRecordings = emptyList(),
            dismissedIds = emptySet(),
            inFlightIds = setOf("ep_fly"),
        )
        assertEquals(listOf("ep_new"), pending.map { it.episodeId })

        // Legacy program (addedAt == 0L) preserves full backfill behavior.
        val legacyPending = EpisodeSync.selectPendingScheduleEpisodes(
            program = prog.copy(addedAt = 0L),
            remoteEpisodes = listOf(oldEp, boundaryEp, newEp),
            existingRecordings = emptyList(),
            dismissedIds = emptySet(),
        )
        assertEquals(listOf("ep_new", "ep_eq", "ep_old"), legacyPending.map { it.episodeId })
    }

    @Test
    fun selectPendingCustomOccurrencesAndAutoSyncDaysRespectAddedAtAndInFlight() {
        val cairo = ZoneId.of("Africa/Cairo")
        val nowMs = ZonedDateTime.of(2026, 12, 5, 10, 0, 0, 0, cairo).toInstant().toEpochMilli()
        val dec4EndMs = ZonedDateTime.of(2026, 12, 4, 8, 32, 0, 0, cairo).toInstant().toEpochMilli()

        val prog = Program(
            id = 7L,
            name = "ورد الصباح",
            hour = 8,
            minute = 0,
            durationMin = 30,
            addedAt = dec4EndMs,
        )
        val occs = EpisodeSync.customOccurrences(prog, nowMs = nowMs, daysBack = 4, zone = cairo)
        val pending = EpisodeSync.selectPendingCustomOccurrences(
            program = prog,
            occurrences = occs,
            existingRecordings = emptyList(),
            dismissedIds = emptySet(),
            inFlightIds = emptySet(),
        )
        // Dec 4 ended at addedAt (excluded); Dec 3 and Dec 2 are older (excluded); only Dec 5 qualifies.
        assertEquals(listOf("2026-12-05"), pending.map { it.airDate.toString() })

        // In-flight occurrence is skipped.
        assertTrue(
            EpisodeSync.selectPendingCustomOccurrences(
                program = prog,
                occurrences = occs,
                existingRecordings = emptyList(),
                dismissedIds = emptySet(),
                inFlightIds = setOf(pending.first().remoteId),
            ).isEmpty(),
        )

        // autoSyncDaysFor narrows sync window for recently added programs.
        val added1HourAgo = nowMs - 3_600_000L
        assertEquals(1, EpisodeSync.autoSyncDaysFor(prog.copy(addedAt = added1HourAgo), nowMs))
        assertEquals(3, EpisodeSync.autoSyncDaysFor(prog.copy(addedAt = nowMs - 2 * 86_400_000L - 1_000L), nowMs))
        assertEquals(7, EpisodeSync.autoSyncDaysFor(prog.copy(addedAt = 0L), nowMs))
        assertEquals(7, EpisodeSync.autoSyncDaysFor(prog.copy(addedAt = added1HourAgo, awaitingSchedule = true), nowMs))
    }

    @Test
    fun customOccurrencesComputesFinishedCairoWindowsWithLeadAndTrail() {
        val cairo = ZoneId.of("Africa/Cairo")
        // Now is 2026-12-05 10:00 Cairo (Saturday).
        val nowMs = ZonedDateTime.of(2026, 12, 5, 10, 0, 0, 0, cairo).toInstant().toEpochMilli()
        val morningProg = Program(id = 7L, name = "ورد الصباح", hour = 8, minute = 0, durationMin = 30)

        val occs = EpisodeSync.customOccurrences(
            program = morningProg,
            nowMs = nowMs,
            daysBack = 3,
            leadMin = 1,
            trailMin = 2,
            zone = cairo,
        )
        assertEquals(3, occs.size)
        assertEquals("2026-12-05", occs[0].airDate.toString())
        val expectedFrom = ZonedDateTime.of(2026, 12, 5, 7, 59, 0, 0, cairo).toInstant().toEpochMilli()
        val expectedTo = ZonedDateTime.of(2026, 12, 5, 8, 32, 0, 0, cairo).toInstant().toEpochMilli()
        assertEquals(expectedFrom, occs[0].fromMs)
        assertEquals(expectedTo, occs[0].toMs)

        // Evening program at 20:00 hasn't finished yet on 2026-12-05, so only previous 2 days qualify.
        val eveningProg = Program(id = 8L, name = "ورد المساء", hour = 20, minute = 0, durationMin = 30)
        val eveningOccs = EpisodeSync.customOccurrences(
            program = eveningProg,
            nowMs = nowMs,
            daysBack = 3,
            leadMin = 1,
            trailMin = 2,
            zone = cairo,
        )
        assertEquals(listOf("2026-12-04", "2026-12-03"), eveningOccs.map { it.airDate.toString() })
    }
}
