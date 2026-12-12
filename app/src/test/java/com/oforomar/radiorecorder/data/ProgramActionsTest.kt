package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

        val awaiting = ProgramActions.buildAwaitingProgram("برنامج رمضان")
        assertEquals(
            "سيُحمَّل «برنامج رمضان» تلقائياً فور ظهوره في الجدول",
            ProgramActions.formatSaveAnnouncement(awaiting, isNew = true, includeName = true),
        )
    }

    @Test
    fun formatToggleAnnouncementCoversEnabledDisabledAndAwaiting() {
        assertEquals(
            "تم تفعيل التحميل التلقائي لـ«الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = true)),
        )
        assertEquals(
            "تم إيقاف التحميل التلقائي لـ«الإسلام والحياة»",
            ProgramActions.formatToggleAnnouncement(sample.copy(enabled = false)),
        )
        val awaiting = ProgramActions.buildAwaitingProgram("برنامج رمضان")
        assertEquals(
            "بانتظار ظهور «برنامج رمضان» في الجدول",
            ProgramActions.formatToggleAnnouncement(awaiting),
        )
    }

    @Test
    fun formatProgramStatusLabelCoversDisabledActiveAwaitingAndSkipped() {
        assertEquals(
            "التحميل التلقائي متوقف",
            ProgramActions.formatProgramStatusLabel(sample.copy(enabled = false), today),
        )
        assertEquals(
            "تحميل تلقائي من الخادم · ٣:٠٥ م",
            ProgramActions.formatProgramStatusLabel(sample, today),
        )
        assertEquals(
            "بانتظار ظهوره في الجدول — سيُحمَّل تلقائياً فور إضافته",
            ProgramActions.formatProgramStatusLabel(ProgramActions.buildAwaitingProgram("رمضان"), today),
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

    @Test
    fun applyManualTimeEditUpdatesSlotMinutesAndClearsSkipAndAwaiting() {
        val synced = Program(
            id = 5L,
            name = "القرآن المجود",
            hour = 6,
            minute = 0,
            durationMin = 45,
            scheduleId = "prog_qm",
            slotMinutes = 360,
            skippedDate = "2026-11-30",
        )
        val edited = ProgramActions.applyManualTimeEdit(synced, hour = 20, minute = 30)
        assertEquals(20, edited.hour)
        assertEquals(30, edited.minute)
        assertEquals(20 * 60 + 30, edited.slotMinutes)
        assertEquals("", edited.skippedDate)
        assertFalse(edited.awaitingSchedule)

        val awaiting = ProgramActions.buildAwaitingProgram("برنامج")
        val manualFromAwaiting = ProgramActions.applyManualTimeEdit(awaiting, hour = 9, minute = 15)
        assertFalse(manualFromAwaiting.awaitingSchedule)
        assertEquals(9 * 60 + 15, manualFromAwaiting.slotMinutes)
    }

    @Test
    fun applyEditorSaveUpdatesSlotMinutesAndAwaitingScheduleIdOnRename() {
        val awaiting = ProgramActions.buildAwaitingProgram("الاسم القديم")
        val renamed = ProgramActions.applyEditorSave(
            existing = awaiting,
            name = "الاسم الجديد",
            hour = 0,
            minute = 0,
            durationMin = 30,
            days = ALL_DAYS,
            folderUri = "",
            timeEdited = false,
        )
        assertTrue(renamed.awaitingSchedule)
        assertEquals(ScheduleSync.makeProgramId("الاسم الجديد"), renamed.scheduleId)

        val timeAssigned = ProgramActions.applyEditorSave(
            existing = renamed,
            name = "الاسم الجديد",
            hour = 14,
            minute = 30,
            durationMin = 45,
            days = ALL_DAYS,
            folderUri = "",
            timeEdited = true,
        )
        assertFalse(timeAssigned.awaitingSchedule)
        assertEquals(14 * 60 + 30, timeAssigned.slotMinutes)
    }

    @Test
    fun buildFromScheduleItemRespectsObservedDaysAndLockOption() {
        val observed = DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit()
        val item = ScheduleItem(
            id = "prog_iqra",
            title = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            radioProgrammeId = "uuid-iqra",
            observedDays = observed,
            singleDailySlot = true,
            airsToday = false,
        )

        val auto = ProgramActions.buildFromScheduleItem(
            item = item,
            existing = null,
            folderUri = "",
            lockToObservedDays = false,
            todayCairo = today,
            hasTodayFeed = true,
        )
        assertEquals(ALL_DAYS, auto.days)
        assertEquals(observed, auto.observedDays)
        assertEquals("2026-11-30", auto.skippedDate)
        assertEquals("", auto.confirmedDate)
        assertEquals("uuid-iqra", auto.radioProgrammeId)
        assertTrue(auto.singleDailySlot)
        assertEquals("٣٠ دقيقة · الأحد، الثلاثاء (تلقائي)", ProgramActions.formatProgramSubtitle(auto))

        val locked = ProgramActions.buildFromScheduleItem(
            item = item,
            existing = null,
            folderUri = "",
            lockToObservedDays = true,
            todayCairo = today,
            hasTodayFeed = true,
        )
        assertEquals(observed, locked.days)
        assertEquals("٣٠ دقيقة · الأحد، الثلاثاء", ProgramActions.formatProgramSubtitle(locked))
    }

    @Test
    fun formatProgramDisplayTimeConvertsCairoToDeviceOffsetWhenDifferent() {
        val nowMs = Instant.parse("2026-12-05T10:00:00Z").toEpochMilli()
        val cairoZone = ZoneId.of("Africa/Cairo") // UTC+2 in Dec
        val nyZone = ZoneId.of("America/New_York") // UTC-5 in Dec (7h behind Cairo)

        val prog = Program(id = 1L, name = "ورد الصباح", hour = 15, minute = 0, durationMin = 30)
        val sameZone = ProgramActions.formatProgramDisplayTime(prog, nowMs, deviceZone = cairoZone, referenceDate = LocalDate.of(2026, 12, 5))
        assertEquals("٣:٠٠ م", sameZone.primary)
        assertNull(sameZone.secondary)

        val diffZone = ProgramActions.formatProgramDisplayTime(prog, nowMs, deviceZone = nyZone, referenceDate = LocalDate.of(2026, 12, 5))
        assertEquals("٨:٠٠ ص", diffZone.primary)
        assertEquals("بتوقيتك · ٣:٠٠ م بتوقيت القاهرة", diffZone.secondary)

        val awaiting = ProgramActions.buildAwaitingProgram("موسمي")
        val awaitingDisplay = ProgramActions.formatProgramDisplayTime(awaiting, nowMs, deviceZone = nyZone)
        assertEquals("بانتظار الجدول", awaitingDisplay.primary)
        assertNull(awaitingDisplay.secondary)
    }

    @Test
    fun buildersStampAddedAtForNewProgramsAndPreserveOnEdit() {
        val item = ScheduleItem(id = "prog_1", title = "حديث", hour = 8, minute = 0, durationMin = 30)
        val createdFromSched = ProgramActions.buildFromScheduleItem(
            item = item,
            existing = null,
            folderUri = "",
            todayCairo = today,
            nowMs = 12_345L,
        )
        assertEquals(12_345L, createdFromSched.addedAt)

        val updatedFromSched = ProgramActions.buildFromScheduleItem(
            item = item,
            existing = createdFromSched,
            folderUri = "",
            todayCairo = today,
            nowMs = 99_999L,
        )
        assertEquals(12_345L, updatedFromSched.addedAt)

        val awaiting = ProgramActions.buildAwaitingProgram("موسمي", nowMs = 54_321L)
        assertEquals(54_321L, awaiting.addedAt)

        val createdCustom = ProgramActions.applyEditorSave(
            existing = null,
            name = "يدوي",
            hour = 9,
            minute = 0,
            durationMin = 30,
            days = ALL_DAYS,
            folderUri = "",
            nowMs = 77_777L,
        )
        assertEquals(77_777L, createdCustom.addedAt)

        val editedCustom = ProgramActions.applyEditorSave(
            existing = createdCustom,
            name = "يدوي معدّل",
            hour = 10,
            minute = 0,
            durationMin = 45,
            days = ALL_DAYS,
            folderUri = "",
            nowMs = 88_888L,
        )
        assertEquals(77_777L, editedCustom.addedAt)
    }
}
