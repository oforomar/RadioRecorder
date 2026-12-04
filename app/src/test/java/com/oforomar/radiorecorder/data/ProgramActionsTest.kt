package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ProgramActionsTest {

    private val today = LocalDate.of(2026, 11, 30) // Monday
    private val sample = Program(id = 1L, name = "الإسلام والحياة", hour = 15, minute = 5, durationMin = 48)

    @Test
    fun formatSaveAnnouncementCoversAllStates() {
        val disabled = sample.copy(enabled = false)
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(disabled, isNew = true, includeName = true))
        assertEquals(
            "تمت إضافة «الإسلام والحياة» — ستُحمَّل حلقاته تلقائياً من الخادم",
            ProgramActions.formatSaveAnnouncement(sample, isNew = true, includeName = true),
        )
        assertEquals(
            "تم حفظ «الإسلام والحياة»",
            ProgramActions.formatSaveAnnouncement(sample, isNew = false, includeName = true),
        )
        assertEquals(
            "تمت الإضافة — ستُحمَّل الحلقات تلقائياً من الخادم",
            ProgramActions.formatSaveAnnouncement(sample, isNew = true, includeName = false),
        )
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(sample, isNew = false, includeName = false))
    }

    @Test
    fun formatToggleAnnouncementCoversEnabledAndDisabled() {
        assertEquals(
            "تم تفعيل التحميل التلقائي لـ«الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = true)),
        )
        assertEquals(
            "تم إيقاف التحميل التلقائي لـ«الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = false)),
        )
    }

    @Test
    fun formatProgramStatusLabelCoversDisabledActiveAndSkipped() {
        assertEquals(
            "التحميل التلقائي متوقف",
            ProgramActions.formatProgramStatusLabel(sample.copy(enabled = false), today),
        )
        assertEquals(
            "تحميل تلقائي من الخادم · ٣:٠٥ م",
            ProgramActions.formatProgramStatusLabel(sample, today),
        )

        val skippedToday = sample.copy(scheduleId = "prog_1", skippedDate = "2026-11-30")
        assertEquals(
            "لا يُذاع اليوم · تحميل تلقائي من الخادم",
            ProgramActions.formatProgramStatusLabel(skippedToday, today),
        )

        val fridayOnly = skippedToday.copy(days = DayOfWeek.FRIDAY.bit())
        assertEquals(
            "تحميل تلقائي من الخادم · ٣:٠٥ م",
            ProgramActions.formatProgramStatusLabel(fridayOnly, today),
        )
    }
}
