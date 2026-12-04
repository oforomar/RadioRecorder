package com.oforomar.radiorecorder.data

import android.content.Context
import android.net.Uri
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.WeeklyProgramSlot
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.MediaFiles
import com.oforomar.radiorecorder.record.RecorderService
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Coordinates multi-step mutations across Repo, Scheduler, RecorderService, and SAF Folders
 * so Compose screens stay declarative and free of duplicated side-effect chains.
 */
object ProgramActions {

    data class DisplayTime(
        val primary: String,
        val secondary: String? = null,
    )

    fun saveProgram(
        ctx: Context,
        program: Program,
        isNew: Boolean = program.id == 0L,
        includeNameInToast: Boolean = false,
    ): String {
        val saved = Repo.upsert(program)
        Folders.releaseUnusedAsync(ctx)
        val occ = Scheduler.schedule(ctx, saved, catchUp = true)
        val nowMs = System.currentTimeMillis()
        val deviceZone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(Scheduler.zoneFor(saved, deviceZone)).toLocalDate()
        val localToday = Instant.ofEpochMilli(nowMs).atZone(deviceZone).toLocalDate()
        return formatSaveAnnouncement(
            program = saved,
            occ = occ,
            isNew = isNew,
            includeName = includeNameInToast,
            nowMs = nowMs,
            today = today,
            deviceZone = deviceZone,
            localToday = localToday,
        )
    }

    fun saveFromSchedule(
        ctx: Context,
        item: ScheduleItem,
        existing: Program?,
        folderUri: String,
        todayCairo: LocalDate = LocalDate.now(Scheduler.CAIRO_ZONE),
    ): String {
        val updated = (existing ?: Program(
            id = 0,
            name = item.title,
            hour = item.hour,
            minute = item.minute,
            durationMin = item.durationMin,
        )).copy(
            hour = item.hour,
            minute = item.minute,
            durationMin = item.durationMin,
            folderUri = folderUri,
            scheduleId = item.id,
            radioProgrammeId = item.radioProgrammeId.ifEmpty { existing?.radioProgrammeId.orEmpty() },
            slotMinutes = item.startMinutes,
            confirmedDate = todayCairo.toString(),
            skippedDate = "",
            awaitingSchedule = false,
        )
        return saveProgram(ctx, updated, isNew = existing == null, includeNameInToast = true)
    }

    fun saveFromWeeklySlot(
        ctx: Context,
        slot: WeeklyProgramSlot,
        existing: Program?,
        folderUri: String,
        lockToObservedDays: Boolean = false,
        todayCairo: LocalDate = LocalDate.now(Scheduler.CAIRO_ZONE),
        hasTodayFeed: Boolean = true,
    ): String {
        val updated = buildFromWeeklySlot(
            slot = slot,
            existing = existing,
            folderUri = folderUri,
            lockToObservedDays = lockToObservedDays,
            todayCairo = todayCairo,
            hasTodayFeed = hasTodayFeed,
        )
        return saveProgram(ctx, updated, isNew = existing == null, includeNameInToast = true)
    }

    fun saveAwaitingProgram(
        ctx: Context,
        name: String,
        folderUri: String,
    ): String {
        val program = buildAwaitingProgram(name = name, folderUri = folderUri)
        return saveProgram(ctx, program, isNew = true, includeNameInToast = true)
    }

    fun toggleEnabled(ctx: Context, program: Program, enabled: Boolean): String {
        val updated = Repo.upsert(program.copy(enabled = enabled))
        val occ = Scheduler.schedule(ctx, updated, catchUp = true)
        val nowMs = System.currentTimeMillis()
        val deviceZone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(Scheduler.zoneFor(updated, deviceZone)).toLocalDate()
        val localToday = Instant.ofEpochMilli(nowMs).atZone(deviceZone).toLocalDate()
        return formatToggleAnnouncement(
            program = updated,
            occ = occ,
            nowMs = nowMs,
            today = today,
            deviceZone = deviceZone,
            localToday = localToday,
        )
    }

    fun updateTime(ctx: Context, program: Program, hour: Int, minute: Int): String {
        val updated = Repo.upsert(applyManualTimeEdit(program, hour, minute))
        val occ = Scheduler.schedule(ctx, updated, catchUp = true)
        val nowMs = System.currentTimeMillis()
        val deviceZone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(Scheduler.zoneFor(updated, deviceZone)).toLocalDate()
        val localToday = Instant.ofEpochMilli(nowMs).atZone(deviceZone).toLocalDate()
        return formatToggleAnnouncement(
            program = updated,
            occ = occ,
            nowMs = nowMs,
            today = today,
            deviceZone = deviceZone,
            localToday = localToday,
        )
    }

    fun deleteProgram(ctx: Context, programId: Long) {
        RecorderService.stop(ctx, programId)
        Scheduler.cancel(ctx, programId)
        Repo.deleteProgram(programId)
        Scheduler.scheduleDailySync(ctx)
        Folders.releaseUnusedAsync(ctx)
    }

    /** Deletes the audio file off the main thread, then removes the recording entry and unused folder permissions. */
    suspend fun deleteRecording(ctx: Context, recording: Recording): Boolean {
        val appCtx = ctx.applicationContext
        val fileDeleted = if (recording.uri.isNotEmpty()) {
            withContext(Dispatchers.IO) { MediaFiles.delete(appCtx, Uri.parse(recording.uri)) }
        } else {
            true
        }
        Repo.deleteRecording(recording.id)
        Folders.releaseUnusedAsync(appCtx)
        return fileDeleted
    }

    fun saveSettings(ctx: Context, streamUrl: String, leadMin: Int, trailMin: Int) {
        Repo.streamUrl = streamUrl
        Repo.leadMin = leadMin
        Repo.trailMin = trailMin
        Scheduler.rescheduleAll(ctx, catchUp = false)
    }

    internal fun buildFromWeeklySlot(
        slot: WeeklyProgramSlot,
        existing: Program?,
        folderUri: String,
        lockToObservedDays: Boolean = false,
        todayCairo: LocalDate = LocalDate.now(Scheduler.CAIRO_ZONE),
        hasTodayFeed: Boolean = true,
    ): Program {
        val daysMask = if (lockToObservedDays && slot.observedDays != 0) slot.observedDays else ALL_DAYS
        val todayStr = todayCairo.toString()
        val base = existing ?: Program(
            id = 0,
            name = slot.title,
            hour = slot.hour,
            minute = slot.minute,
            durationMin = slot.durationMin,
        )
        return base.copy(
            name = slot.title,
            hour = slot.hour,
            minute = slot.minute,
            durationMin = slot.durationMin,
            days = daysMask,
            folderUri = folderUri,
            scheduleId = slot.scheduleId,
            radioProgrammeId = slot.radioProgrammeId.ifEmpty { base.radioProgrammeId },
            slotMinutes = slot.startMinutes,
            observedDays = slot.observedDays,
            confirmedDate = if (hasTodayFeed && slot.airsToday) todayStr else "",
            skippedDate = if (hasTodayFeed && !slot.airsToday) todayStr else "",
            singleDailySlot = slot.singleDailySlot,
            awaitingSchedule = false,
        )
    }

    internal fun buildAwaitingProgram(name: String, folderUri: String = ""): Program {
        val trimmed = name.trim()
        return Program(
            id = 0,
            name = trimmed,
            hour = 0,
            minute = 0,
            durationMin = 30,
            days = ALL_DAYS,
            enabled = true,
            folderUri = folderUri,
            scheduleId = ScheduleSync.makeProgramId(trimmed),
            slotMinutes = -1,
            singleDailySlot = true,
            awaitingSchedule = true,
        )
    }

    internal fun applyManualTimeEdit(program: Program, hour: Int, minute: Int): Program =
        program.copy(
            hour = hour,
            minute = minute,
            slotMinutes = if (program.isSynced) hour * 60 + minute else program.slotMinutes,
            skippedDate = "",
            awaitingSchedule = false,
        )

    internal fun applyEditorSave(
        existing: Program?,
        name: String,
        hour: Int,
        minute: Int,
        durationMin: Int,
        days: Int,
        folderUri: String,
        timeEdited: Boolean = false,
    ): Program {
        val trimmedName = name.trim()
        if (existing == null) {
            return Program(
                id = 0,
                name = trimmedName,
                hour = hour,
                minute = minute,
                durationMin = durationMin,
                days = days,
                folderUri = folderUri,
            )
        }
        val nameChanged = existing.name != trimmedName
        val timeChanged = existing.hour != hour || existing.minute != minute
        val daysChanged = existing.days != days
        val changedSchedule = nameChanged || timeChanged || daysChanged
        val manualTimeUpdated = existing.isSynced && (timeChanged || timeEdited)
        return existing.copy(
            name = trimmedName,
            hour = hour,
            minute = minute,
            durationMin = durationMin,
            days = days,
            folderUri = folderUri,
            slotMinutes = if (manualTimeUpdated) hour * 60 + minute else existing.slotMinutes,
            awaitingSchedule = if (manualTimeUpdated) false else existing.awaitingSchedule,
            skippedDate = if (changedSchedule) "" else existing.skippedDate,
            scheduleId = if (nameChanged && existing.awaitingSchedule) {
                ScheduleSync.makeProgramId(trimmedName)
            } else {
                existing.scheduleId
            },
        )
    }

    internal fun isDifferentTimezoneFromCairo(
        nowMs: Long = System.currentTimeMillis(),
        deviceZone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val instant = Instant.ofEpochMilli(nowMs)
        return Scheduler.CAIRO_ZONE.rules.getOffset(instant) != deviceZone.rules.getOffset(instant)
    }

    internal fun formatProgramDisplayTime(
        program: Program,
        nowMs: Long = System.currentTimeMillis(),
        deviceZone: ZoneId = ZoneId.systemDefault(),
        referenceDate: LocalDate? = null,
    ): DisplayTime {
        if (program.awaitingSchedule) return DisplayTime("بانتظار الجدول", null)
        val cairoText = Ar.time(program.hour, program.minute)
        if (!program.isSynced) return DisplayTime(cairoText, null)
        val refDate = referenceDate ?: Instant.ofEpochMilli(nowMs).atZone(Scheduler.CAIRO_ZONE).toLocalDate()
        val cairoZdt = ZonedDateTime.of(refDate, LocalTime.of(program.hour, program.minute), Scheduler.CAIRO_ZONE)
        val localZdt = cairoZdt.withZoneSameInstant(deviceZone)
        return if (cairoZdt.offset == localZdt.offset) {
            DisplayTime(cairoText, null)
        } else {
            DisplayTime(
                primary = Ar.time(localZdt.hour, localZdt.minute),
                secondary = "بتوقيتك · $cairoText بتوقيت القاهرة",
            )
        }
    }

    internal fun formatProgramSubtitle(program: Program): String = when {
        program.awaitingSchedule -> "مراقبة تلقائية من الجدول"
        program.isSynced && program.days == ALL_DAYS && program.observedDays != 0 && (program.observedDays and ALL_DAYS) != ALL_DAYS ->
            "${Ar.duration(program.durationMin)} · ${Ar.days(program.observedDays)} (تلقائي)"
        else -> "${Ar.duration(program.durationMin)} · ${Ar.days(program.days)}"
    }

    private fun formatOccurrenceDayAndTime(
        program: Program,
        occ: Scheduler.Occurrence,
        today: LocalDate,
        deviceZone: ZoneId,
        localToday: LocalDate,
    ): Pair<String, String> {
        val cairoText = Ar.time(program.hour, program.minute)
        if (!program.isSynced) {
            return Ar.relativeDay(occ.airDate, today) to cairoText
        }
        val cairoZdt = ZonedDateTime.of(occ.airDate, LocalTime.of(program.hour, program.minute), Scheduler.CAIRO_ZONE)
        val localZdt = cairoZdt.withZoneSameInstant(deviceZone)
        return if (cairoZdt.offset == localZdt.offset) {
            Ar.relativeDay(occ.airDate, today) to cairoText
        } else {
            val dayStr = Ar.relativeDay(localZdt.toLocalDate(), localToday)
            val timeStr = "${Ar.time(localZdt.hour, localZdt.minute)} ($cairoText القاهرة)"
            dayStr to timeStr
        }
    }

    internal fun formatSaveAnnouncement(
        program: Program,
        occ: Scheduler.Occurrence?,
        isNew: Boolean,
        includeName: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(Scheduler.zoneFor(program)).toLocalDate(),
        deviceZone: ZoneId = Scheduler.zoneFor(program),
        localToday: LocalDate = today,
    ): String {
        if (!program.enabled) return "تم الحفظ"
        if (program.awaitingSchedule) return "سيُسجَّل «${program.name}» تلقائياً فور ظهوره في الجدول"
        if (occ == null) return if (isNew && includeName) "تمت الإضافة" else "تم الحفظ"
        if (occ.startAt <= nowMs + 5_000) return "البرنامج على الهواء الآن — بدأ التسجيل"
        val (dayStr, timeStr) = formatOccurrenceDayAndTime(program, occ, today, deviceZone, localToday)
        return if (includeName) {
            "سيُسجَّل «${program.name}» $dayStr الساعة $timeStr"
        } else {
            "سيُسجَّل $dayStr الساعة $timeStr"
        }
    }

    internal fun formatToggleAnnouncement(
        program: Program,
        occ: Scheduler.Occurrence?,
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(Scheduler.zoneFor(program)).toLocalDate(),
        deviceZone: ZoneId = Scheduler.zoneFor(program),
        localToday: LocalDate = today,
    ): String {
        if (!program.enabled) return "تم إيقاف «${program.name}»"
        if (program.awaitingSchedule) return "بانتظار ظهور «${program.name}» في الجدول"
        if (occ == null) return "لا توجد أيام محددة لـ«${program.name}»"
        if (occ.startAt <= nowMs + 5_000) return "البرنامج على الهواء الآن — بدأ التسجيل"
        val (dayStr, timeStr) = formatOccurrenceDayAndTime(program, occ, today, deviceZone, localToday)
        return if (program.isSkippedOn(today) && program.usuallyRunsOn(today.dayOfWeek)) {
            "لا يُذاع اليوم — سيُسجَّل «${program.name}» $dayStr الساعة $timeStr"
        } else {
            "سيُسجَّل «${program.name}» $dayStr الساعة $timeStr"
        }
    }

    internal fun formatNextRecordingLabel(
        program: Program,
        occ: Scheduler.Occurrence?,
        today: LocalDate,
        deviceZone: ZoneId = Scheduler.zoneFor(program),
        localToday: LocalDate = today,
    ): String {
        if (!program.enabled) return "متوقف — لن يُسجَّل"
        if (program.awaitingSchedule) return "بانتظار ظهوره في الجدول — سيُسجَّل تلقائياً فور إضافته"
        if (occ == null) return "لا توجد أيام محددة"
        val (dayStr, timeStr) = formatOccurrenceDayAndTime(program, occ, today, deviceZone, localToday)
        val next = "التسجيل القادم: $dayStr $timeStr"
        return if (program.isSkippedOn(today) && program.usuallyRunsOn(today.dayOfWeek)) {
            "لا يُذاع اليوم · $next"
        } else {
            next
        }
    }
}
