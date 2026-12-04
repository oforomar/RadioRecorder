package com.oforomar.radiorecorder.ui

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.record.RecorderState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {

    @Test
    fun sortProgramsForHomePinsLiveThenSoonestThenAwaitingThenPaused() {
        val paused = Program(id = 1, name = "متوقف", hour = 6, minute = 0, durationMin = 30, enabled = false)
        val later = Program(id = 2, name = "لاحقاً", hour = 21, minute = 0, durationMin = 30, enabled = true)
        val soon = Program(id = 3, name = "قريباً", hour = 10, minute = 0, durationMin = 30, enabled = true)
        val live = Program(id = 4, name = "مباشر", hour = 18, minute = 0, durationMin = 30, enabled = true)
        val awaiting = Program(id = 5, name = "منتظر", hour = 0, minute = 0, durationMin = 30, enabled = true, awaitingSchedule = true)

        val sorted = sortProgramsForHome(
            programs = listOf(paused, later, awaiting, soon, live),
            activeIds = setOf(4L),
            nextStartById = mapOf(2L to 2_000L, 3L to 1_000L, 4L to 3_000L),
        )

        assertEquals(listOf(4L, 3L, 2L, 5L, 1L), sorted.map { it.id })
    }

    @Test
    fun recordingProgressCalculatesAndClampsCorrectly() {
        val active = RecorderState.Active(
            programId = 1L,
            name = "برنامج",
            startedAt = 1_000L,
            endAt = 5_000L,
            bytes = 1024L,
            connected = true,
        )
        assertEquals(0.5f, recordingProgress(active, nowMs = 3_000L)!!, 0.001f)
        assertEquals(0f, recordingProgress(active, nowMs = 500L)!!, 0.001f)
        assertEquals(1f, recordingProgress(active, nowMs = 9_000L)!!, 0.001f)

        val unknownStart = active.copy(startedAt = 0L)
        assertNull(recordingProgress(unknownStart, nowMs = 3_000L))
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
    fun streamUrlValidationAndPaddingPreviewWork() {
        assertTrue(isValidStreamUrl("https://stream.radiojar.com/8s5u5tpdtwzuv"))
        assertTrue(isValidStreamUrl("http://example.org:8000/live.mp3"))
        assertFalse(isValidStreamUrl(""))
        assertFalse(isValidStreamUrl("ftp://stream.radiojar.com/live"))
        assertFalse(isValidStreamUrl("https://stream.radiojar.com/has space"))
        assertFalse(isValidStreamUrl("https://localhost"))

        val preview = formatPaddingPreview(leadMin = 2, trailMin = 3)
        assertTrue(preview.contains("٨:٥٨ م"))
        assertTrue(preview.contains("٩:٣٣ م"))
    }
}
