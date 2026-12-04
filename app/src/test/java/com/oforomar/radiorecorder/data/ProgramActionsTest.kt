package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.SlotAiring
import com.oforomar.radiorecorder.model.WeeklyProgramSlot
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.schedule.Scheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ProgramActionsTest {

    private val today = LocalDate.of(2026, 11, 30) // Monday
    private val sample = Program(id = 1L, name = "الإسلام والحياة", hour = 15, minute = 5, durationMin = 48)

    @Test
    fun formatSaveAnnouncementCoversAllStates() {
        val disabled = sample.copy(enabled = false)
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(disabled, occ = null, isNew = true, includeName = true, nowMs = 1_000L, today = today))

        assertEquals("تمت الإضافة", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = true, includeName = true, nowMs = 1_000L, today = today))
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = false, includeName = true, nowMs = 1_000L, today = today))
        assertEquals("تم الحفظ", ProgramActions.formatSaveAnnouncement(sample, occ = null, isNew = true, includeName = false, nowMs = 1_000L, today = today))

        val awaiting = ProgramActions.buildAwaitingProgram("حديث الروح")
        assertEquals(
            "سيُسجَّل «حديث الروح» تلقائياً فور ظهوره في الجدول",
            ProgramActions.formatSaveAnnouncement(awaiting, occ = null, isNew = true, includeName = true, nowMs = 1_000L, today = today),
        )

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
    fun formatToggleAnnouncementCoversDisabledNoDaysAwaitingOnAirAndFuture() {
        assertEquals(
            "تم إيقاف «الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = false), occ = null, nowMs = 1_000L, today = today),
        )
        assertEquals(
            "بانتظار ظهور «حديث الروح» في الجدول",
            ProgramActions.formatToggleAnnouncement(ProgramActions.buildAwaitingProgram("حديث الروح"), occ = null, nowMs = 1_000L, today = today),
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
    fun formatNextRecordingLabelCoversDisabledNoDaysAwaitingAndScheduled() {
        assertEquals("متوقف — لن يُسجَّل", ProgramActions.formatNextRecordingLabel(sample.copy(enabled = false), occ = null, today = today))
        assertEquals("لا توجد أيام محددة", ProgramActions.formatNextRecordingLabel(sample, occ = null, today = today))
        assertEquals(
            "بانتظار ظهوره في الجدول — سيُسجَّل تلقائياً فور إضافته",
            ProgramActions.formatNextRecordingLabel(ProgramActions.buildAwaitingProgram("حديث الروح"), occ = null, today = today),
        )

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

    @Test
    fun buildFromWeeklySlotDefaultsToAutoManagedDaysAndSkipsTodayWhenAbsent() {
        val observed = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit()
        val absentTodaySlot = WeeklyProgramSlot(
            scheduleId = "prog_iqra",
            radioProgrammeId = "uuid-iqra",
            title = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            observedDays = observed,
            singleDailySlot = true,
            distinctTimes = listOf(17 to 15, 18 to 57),
            airings = listOf(
                SlotAiring("2026-11-29", DayOfWeek.SUNDAY, 17, 15, 30),
            ),
            airsToday = false,
        )

        val autoProgram = ProgramActions.buildFromWeeklySlot(
            slot = absentTodaySlot,
            existing = null,
            folderUri = "",
            lockToObservedDays = false,
            todayCairo = today,
        )
        assertEquals(ALL_DAYS, autoProgram.days)
        assertEquals(observed, autoProgram.observedDays)
        assertEquals("2026-11-30", autoProgram.skippedDate)
        assertEquals("", autoProgram.confirmedDate)
        assertEquals("uuid-iqra", autoProgram.radioProgrammeId)
        assertTrue(autoProgram.singleDailySlot)
        assertFalse(autoProgram.awaitingSchedule)

        // Locking to observed days sets days = observedDays.
        val lockedProgram = ProgramActions.buildFromWeeklySlot(
            slot = absentTodaySlot.copy(airsToday = true),
            existing = null,
            folderUri = "",
            lockToObservedDays = true,
            todayCairo = today,
        )
        assertEquals(observed, lockedProgram.days)
        assertEquals("", lockedProgram.skippedDate)
        assertEquals("2026-11-30", lockedProgram.confirmedDate)

        // Offline add (today's schedule not fetched yet) must NOT falsely set skippedDate or confirmedDate.
        val offlineProgram = ProgramActions.buildFromWeeklySlot(
            slot = absentTodaySlot,
            existing = null,
            folderUri = "",
            lockToObservedDays = false,
            todayCairo = today,
            hasTodayFeed = false,
        )
        assertEquals("", offlineProgram.skippedDate)
        assertEquals("", offlineProgram.confirmedDate)
    }

    @Test
    fun manualTimeEditsInHomeAndEditorUpdateSlotMinutesAndClearAwaiting() {
        val synced = Program(
            id = 10L,
            name = "القرآن المجود",
            hour = 6,
            minute = 0,
            durationMin = 45,
            scheduleId = "prog_quran",
            slotMinutes = 6 * 60,
            skippedDate = "2026-11-30",
        )
        val editedHome = ProgramActions.applyManualTimeEdit(synced, hour = 20, minute = 30)
        assertEquals(20, editedHome.hour)
        assertEquals(30, editedHome.minute)
        assertEquals(20 * 60 + 30, editedHome.slotMinutes)
        assertEquals("", editedHome.skippedDate)
        assertFalse(editedHome.awaitingSchedule)

        val awaiting = ProgramActions.buildAwaitingProgram("حديث الروح").copy(id = 11L)
        val editedAwaitingHome = ProgramActions.applyManualTimeEdit(awaiting, hour = 21, minute = 0)
        assertFalse(editedAwaitingHome.awaitingSchedule)
        assertEquals(21 * 60, editedAwaitingHome.slotMinutes)

        // EditorScreen: editing time updates slotMinutes and clears awaitingSchedule.
        val editedEditor = ProgramActions.applyEditorSave(
            existing = awaiting,
            name = "حديث الروح",
            hour = 21,
            minute = 15,
            durationMin = 30,
            days = ALL_DAYS,
            folderUri = "content://folder",
            timeEdited = true,
        )
        assertFalse(editedEditor.awaitingSchedule)
        assertEquals(21 * 60 + 15, editedEditor.slotMinutes)

        // EditorScreen: folder-only edit on awaiting program keeps awaitingSchedule = true.
        val folderOnlyEditor = ProgramActions.applyEditorSave(
            existing = awaiting,
            name = "حديث الروح",
            hour = awaiting.hour,
            minute = awaiting.minute,
            durationMin = awaiting.durationMin,
            days = awaiting.days,
            folderUri = "content://folder",
            timeEdited = false,
        )
        assertTrue(folderOnlyEditor.awaitingSchedule)
    }

    @Test
    fun crossTimezoneDisplayShowsLocalAndCairoTime() {
        val synced = sample.copy(scheduleId = "prog_islam")
        val cairo = Scheduler.CAIRO_ZONE
        val newYork = ZoneId.of("America/New_York") // UTC-5 in Nov (7h behind Cairo UTC+2)
        val nowMs = ZonedDateTime.of(today, LocalTime.of(10, 0), cairo).toInstant().toEpochMilli()

        // In Cairo: single time, no secondary label.
        val cairoDisplay = ProgramActions.formatProgramDisplayTime(synced, nowMs = nowMs, deviceZone = cairo, referenceDate = today)
        assertEquals("٣:٠٥ م", cairoDisplay.primary)
        assertNull(cairoDisplay.secondary)

        // In New York: local 8:05 AM + Cairo 3:05 PM secondary label.
        val nyDisplay = ProgramActions.formatProgramDisplayTime(synced, nowMs = nowMs, deviceZone = newYork, referenceDate = today)
        assertEquals("٨:٠٥ ص", nyDisplay.primary)
        assertEquals("بتوقيتك · ٣:٠٥ م بتوقيت القاهرة", nyDisplay.secondary)

        // Next recording label in New York includes both local and Cairo time.
        val occ = Scheduler.Occurrence(airDate = today, startAt = nowMs + 60_000L, endAt = nowMs + 120_000L)
        assertEquals(
            "التسجيل القادم: اليوم ٨:٠٥ ص (٣:٠٥ م القاهرة)",
            ProgramActions.formatNextRecordingLabel(synced, occ, today = today, deviceZone = newYork, localToday = today),
        )

        // Manual program in New York never adds a Cairo secondary label.
        val manualDisplay = ProgramActions.formatProgramDisplayTime(sample, nowMs = nowMs, deviceZone = newYork, referenceDate = today)
        assertEquals("٣:٠٥ م", manualDisplay.primary)
        assertNull(manualDisplay.secondary)
    }

    @Test
    fun formatProgramSubtitleShowsObservedDaysForAutoManagedWeeklyShow() {
        val weeklyAuto = sample.copy(
            scheduleId = "prog_iqra",
            days = ALL_DAYS,
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.THURSDAY.bit(),
        )
        assertEquals("٤٨ دقيقة · الأحد، الخميس (تلقائي)", ProgramActions.formatProgramSubtitle(weeklyAuto))
        assertEquals("مراقبة تلقائية من الجدول", ProgramActions.formatProgramSubtitle(ProgramActions.buildAwaitingProgram("رمضان")))
    }
}
