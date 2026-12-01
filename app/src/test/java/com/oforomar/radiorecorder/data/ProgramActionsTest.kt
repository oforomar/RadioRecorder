package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.schedule.Scheduler
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ProgramActionsTest {

    private val today = LocalDate.of(2026, 11, 30)
    private val sample = Program(id = 1L, name = "الإسلام والحياة", hour = 15, minute = 5, durationMin = 48)

    @Test
    fun formatSaveAnnouncementCoversAllStates() {
        val disabled = sample.copy(enabled = false)
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(disabled, occ = null, isNew = true, includeName = true, nowMs = 1_000L, today = today))

        assertEquals("تمت الإضافة", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = true, includeName = true, nowMs = 1_000L, today = today))
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = false, includeName = true, nowMs = 1_000L, today = today))
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = true, includeName = false, nowMs = 1_000L, today = today))

        val onAir = Scheduler.Occurrence(airDate = today, startAt = 5_000L, endAt = 100_000L)
        assertEquals(
            "البرنامج على الهواء الآن — بدأ التسجيل",
            ProgramActions.formatSaveAnnouncement(sample, onAir, isNew = true, includeName = true, nowMs = 1_000L, today = today),
        )

        val future = Scheduler.Occurrence(airDate = today.plusDays(1), startAt = 60_000L, endAt = 120_000L)
        assertEquals(
            "سيُسجَّل «الإسلام والحياة» غداً الساعة ٣:٠٥ م",
            ProgramActions.formatSaveAnnouncement(sample, future, isNew = true, includeName = true, nowMs = 1_000L, today = today),
        )
        assertEquals(
            "سيُسجَّل غداً الساعة ٣:٠٥ م",
            ProgramActions.formatSaveAnnouncement(sample, future, isNew = true, includeName = false, nowMs = 1_000L, today = today),
        )
    }

    @Test
    fun formatToggleAnnouncementCoversDisabledNoDaysOnAirAndFuture() {
        assertEquals(
            "تم إيقاف «الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = false), occ = null, nowMs = 1_000L, today = today),
        )
        assertEquals(
            "لا توجد أيام محددة لـ«الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample, occ = null, nowMs = 1_000L, today = today),
        )
        val onAir = Scheduler.Occurrence(airDate = today, startAt = 4_000L, endAt = 100_000L)
        assertEquals(
            "البرنامج على الهواء الآن — بدأ التسجيل",
            ProgramActions.formatToggleAnnouncement(sample, onAir, nowMs = 1_000L, today = today),
        )
        val laterToday = Scheduler.Occurrence(airDate = today, startAt = 50_000L, endAt = 100_000L)
        assertEquals(
            "سيُسجَّل «الإسلام والحياة» اليوم الساعة ٣:٠٥ م",
            ProgramActions.formatToggleAnnouncement(sample, laterToday, nowMs = 1_000L, today = today),
        )
    }

    @Test
    fun formatNextRecordingLabelCoversDisabledNoDaysAndScheduled() {
        assertEquals("متوقف — لن يُسجَّل", ProgramActions.formatNextRecordingLabel(sample.copy(enabled = false), occ = null, today = today))
        assertEquals("لا توجد أيام محددة", ProgramActions.formatNextRecordingLabel(sample, occ = null, today = today))

        val occ = Scheduler.Occurrence(airDate = today, startAt = 50_000L, endAt = 100_000L)
        assertEquals("التسجيل القادم: اليوم ٣:٠٥ م", ProgramActions.formatNextRecordingLabel(sample, occ, today = today))

        // Synced program skipped today (Monday 2026-11-30) shows "لا يُذاع اليوم" prefix.
        val skippedToday = sample.copy(scheduleId = "prog_1", skippedDate = "2026-11-30")
        val tomorrowOcc = Scheduler.Occurrence(airDate = today.plusDays(1), startAt = 50_000L, endAt = 100_000L)
        assertEquals(
            "لا يُذاع اليوم · التسجيل القادم: غداً ٣:٠٥ م",
            ProgramActions.formatNextRecordingLabel(skippedToday, tomorrowOcc, today = today),
        )
        assertEquals(
            "لا يُذاع اليوم — سيُسجَّل «الإسلام والحياة» غداً الساعة ٣:٠٥ م",
            ProgramActions.formatToggleAnnouncement(skippedToday, tomorrowOcc, nowMs = 1_000L, today = today),
        )

        // Friday-only program on Monday does not show "لا يُذاع اليوم" even if skippedDate is Monday.
        val fridayOnly = skippedToday.copy(days = DayOfWeek.FRIDAY.bit())
        val fridayOcc = Scheduler.Occurrence(airDate = LocalDate.of(2026, 12, 4), startAt = 50_000L, endAt = 100_000L)
        assertEquals(
            "التسجيل القادم: الجمعة ٣:٠٥ م",
            ProgramActions.formatNextRecordingLabel(fridayOnly, fridayOcc, today = today),
        )
    }
}
