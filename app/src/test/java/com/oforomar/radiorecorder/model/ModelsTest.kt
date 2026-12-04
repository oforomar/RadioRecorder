package com.oforomar.radiorecorder.model

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ModelsTest {

    @Test
    fun dayOfWeekBitmaskCoversAllSevenDays() {
        var mask = 0
        for (day in DayOfWeek.entries) {
            mask = mask or day.bit()
        }
        assertEquals(ALL_DAYS, mask)
        val fridayOnly = Program(id = 1, name = "خطبة الجمعة", hour = 12, minute = 0, durationMin = 45, days = DayOfWeek.FRIDAY.bit())
        assertTrue(fridayOnly.runsOn(DayOfWeek.FRIDAY))
        assertFalse(fridayOnly.runsOn(DayOfWeek.SATURDAY))
    }

    @Test
    fun programJsonRoundTripPreservesAllFields() {
        val original = Program(
            id = 42L,
            name = "الإسلام والحياة",
            hour = 15,
            minute = 5,
            durationMin = 48,
            days = DayOfWeek.SATURDAY.bit() or DayOfWeek.TUESDAY.bit(),
            enabled = false,
            folderUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic",
            scheduleId = "prog_5f537da153",
            slotMinutes = 905,
            skippedDate = "2026-11-30",
        )
        val decoded = Program.fromJson(original.toJson())
        assertEquals(original, decoded)
    }

    @Test
    fun isSkippedOnMatchesOnlySyncedProgramOnExactDate() {
        val date = LocalDate.of(2026, 11, 30)
        val synced = Program(
            id = 1L,
            name = "برنامج",
            hour = 10,
            minute = 0,
            durationMin = 30,
            scheduleId = "prog_abc",
            skippedDate = "2026-11-30",
        )
        val manual = synced.copy(scheduleId = "")

        assertTrue(synced.isSkippedOn(date))
        assertFalse(synced.isSkippedOn(date.plusDays(1)))
        assertFalse(synced.copy(skippedDate = "").isSkippedOn(date))
        assertFalse(manual.isSkippedOn(date))
    }

    @Test
    fun legacyProgramsFixtureLoadsWithSafeDefaults() {
        val raw = javaClass.classLoader!!.getResource("fixtures/legacy_programs.json")!!.readText()
        val arr = JSONArray(raw)
        assertEquals(2, arr.length())

        val first = Program.fromJson(arr.getJSONObject(0))
        assertEquals(1L, first.id)
        assertEquals("حديث الصباح", first.name)
        assertEquals(7, first.hour)
        assertEquals(30, first.minute)
        assertEquals(30, first.durationMin)
        assertEquals(ALL_DAYS, first.days)
        assertTrue(first.enabled)
        assertEquals("", first.folderUri)
        assertEquals("", first.scheduleId)
        assertEquals(-1, first.slotMinutes)
        assertEquals("", first.skippedDate)

        val second = Program.fromJson(arr.getJSONObject(1))
        assertEquals(62, second.days)
        assertFalse(second.enabled)
    }

    @Test
    fun recordingJsonRoundTripAndLegacyFallback() {
        val original = Recording(
            id = 99L,
            programId = 42L,
            programName = "الإسلام والحياة",
            uri = "content://media/external/audio/media/99",
            fileName = "الإسلام والحياة 2026-11-30.mp3",
            startedAt = 1_700_000_000_000L,
            endedAt = 1_700_001_800_000L,
            bytes = 3_500_000L,
            gapSec = 18,
            status = RecStatus.PARTIAL,
            error = "انقطع الاتصال بالإذاعة.",
            note = "المجلد المختار غير متاح",
            remoteId = "2026-11-30_prog_5f537da153_1505",
        )
        assertEquals(original, Recording.fromJson(original.toJson()))

        val raw = javaClass.classLoader!!.getResource("fixtures/legacy_recordings.json")!!.readText()
        val arr = JSONArray(raw)
        val first = Recording.fromJson(arr.getJSONObject(0))
        assertEquals(RecStatus.OK, first.status)
        assertEquals("", first.note)
        assertEquals("", first.remoteId)

        val second = Recording.fromJson(arr.getJSONObject(1))
        assertEquals(RecStatus.OK, second.status)
        assertEquals("", second.uri)
        assertEquals(0L, second.bytes)
        assertEquals("", second.remoteId)
    }
}
