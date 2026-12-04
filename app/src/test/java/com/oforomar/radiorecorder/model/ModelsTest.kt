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
            radioProgrammeId = "8d8b7d42-9c3c-4e85-b10a-0f8c09c849f1",
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit(),
            confirmedDate = "2026-12-01",
            singleDailySlot = true,
            awaitingSchedule = true,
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
    fun airsOnHandlesSkippedConfirmedObservedLockedAwaitingAndManual() {
        val sunday = LocalDate.of(2026, 11, 29)
        val monday = LocalDate.of(2026, 11, 30)
        val tuesday = LocalDate.of(2026, 12, 1)

        // Manual program ignores skippedDate / observedDays and follows days only.
        val manual = Program(
            id = 1, name = "يدوي", hour = 10, minute = 0, durationMin = 30,
            days = DayOfWeek.MONDAY.bit(),
            skippedDate = monday.toString(),
            observedDays = DayOfWeek.SUNDAY.bit(),
        )
        assertTrue(manual.airsOn(monday))
        assertFalse(manual.airsOn(sunday))

        // Awaiting-schedule program never airs until sync resolves it.
        val awaiting = Program(
            id = 2, name = "رمضان", hour = 0, minute = 0, durationMin = 30,
            days = ALL_DAYS,
            scheduleId = "prog_ramadan",
            confirmedDate = monday.toString(),
            awaitingSchedule = true,
        )
        assertFalse(awaiting.airsOn(monday))

        // Auto-managed weekly show (days = ALL_DAYS, observedDays = Sun|Tue).
        val autoWeekly = Program(
            id = 3, name = "اقرؤا القرآن", hour = 17, minute = 15, durationMin = 30,
            days = ALL_DAYS,
            scheduleId = "prog_iqra",
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(),
        )
        assertTrue(autoWeekly.airsOn(sunday))
        assertFalse(autoWeekly.airsOn(monday)) // offline safety: not in observedDays
        assertTrue(autoWeekly.airsOn(tuesday))

        // Skipped date overrides observedDays.
        assertFalse(autoWeekly.copy(skippedDate = sunday.toString()).airsOn(sunday))

        // Confirmed date catches brand-new weekday automatically when online.
        assertTrue(autoWeekly.copy(confirmedDate = monday.toString()).airsOn(monday))

        // Explicitly locked days (user checked lock to observed days) ignores bonus confirmed weekday.
        val lockedWeekly = autoWeekly.copy(
            days = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit(),
            confirmedDate = monday.toString(),
        )
        assertFalse(lockedWeekly.airsOn(monday))
        assertTrue(lockedWeekly.airsOn(sunday))
        assertFalse(lockedWeekly.copy(skippedDate = sunday.toString()).airsOn(sunday))

        // Legacy synced program (observedDays = 0, days = ALL_DAYS) airs any non-skipped day.
        val legacySynced = Program(
            id = 4, name = "قديم", hour = 8, minute = 0, durationMin = 30,
            days = ALL_DAYS,
            scheduleId = "prog_legacy",
            observedDays = 0,
            skippedDate = monday.toString(),
        )
        assertFalse(legacySynced.airsOn(monday))
        assertTrue(legacySynced.airsOn(tuesday))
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
        assertEquals("", first.radioProgrammeId)
        assertEquals(0, first.observedDays)
        assertEquals("", first.confirmedDate)
        assertFalse(first.singleDailySlot)
        assertFalse(first.awaitingSchedule)

        val second = Program.fromJson(arr.getJSONObject(1))
        assertEquals(62, second.days)
        assertFalse(second.enabled)
        assertEquals("", second.radioProgrammeId)
        assertEquals(0, second.observedDays)
        assertEquals("", second.confirmedDate)
        assertFalse(second.singleDailySlot)
        assertFalse(second.awaitingSchedule)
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
        )
        assertEquals(original, Recording.fromJson(original.toJson()))

        val raw = javaClass.classLoader!!.getResource("fixtures/legacy_recordings.json")!!.readText()
        val arr = JSONArray(raw)
        val first = Recording.fromJson(arr.getJSONObject(0))
        assertEquals(RecStatus.OK, first.status)
        assertEquals("", first.note)

        val second = Recording.fromJson(arr.getJSONObject(1))
        assertEquals(RecStatus.OK, second.status)
        assertEquals("", second.uri)
        assertEquals(0L, second.bytes)
    }

    @Test
    fun weeklyProgramSlotKeyDistinguishesDifferentRadioProgrammeIds() {
        val base = WeeklyProgramSlot(
            scheduleId = "prog_same",
            radioProgrammeId = "uuid-one",
            title = "برنامج",
            hour = 10,
            minute = 0,
            durationMin = 30,
            observedDays = DayOfWeek.MONDAY.bit(),
            singleDailySlot = true,
            distinctTimes = listOf(10 to 0),
            airings = emptyList(),
            airsToday = false,
        )
        val other = base.copy(radioProgrammeId = "uuid-two")
        assertFalse(base.key == other.key)
    }
}
