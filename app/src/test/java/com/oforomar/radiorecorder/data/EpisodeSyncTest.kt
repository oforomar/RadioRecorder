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
