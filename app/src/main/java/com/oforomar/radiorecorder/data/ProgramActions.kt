package com.oforomar.radiorecorder.data

import android.content.Context
import android.net.Uri
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.MediaFiles
import com.oforomar.radiorecorder.record.RecorderService
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Coordinates multi-step mutations across Repo, Scheduler, RecorderService, and SAF Folders
 * so Compose screens stay declarative and free of duplicated side-effect chains.
 */
object ProgramActions {

    fun saveProgram(
        ctx: Context,
        program: Program,
        isNew: Boolean = program.id == 0L,
        includeNameInToast: Boolean = false,
    ): String {
        val saved = Repo.upsert(program)
        Folders.releaseUnusedAsync(ctx)
        val occ = Scheduler.schedule(ctx, saved, catchUp = true)
        return formatSaveAnnouncement(saved, occ, isNew = isNew, includeName = includeNameInToast)
    }

    fun saveFromSchedule(
        ctx: Context,
        item: ScheduleItem,
        existing: Program?,
        folderUri: String,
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
            slotMinutes = item.startMinutes,
            skippedDate = "",
        )
        return saveProgram(ctx, updated, isNew = existing == null, includeNameInToast = true)
    }

    fun toggleEnabled(ctx: Context, program: Program, enabled: Boolean): String {
        val updated = Repo.upsert(program.copy(enabled = enabled))
        val occ = Scheduler.schedule(ctx, updated, catchUp = true)
        return formatToggleAnnouncement(updated, occ)
    }

    fun updateTime(ctx: Context, program: Program, hour: Int, minute: Int): String {
        val updated = Repo.upsert(program.copy(hour = hour, minute = minute, skippedDate = ""))
        val occ = Scheduler.schedule(ctx, updated, catchUp = true)
        return formatToggleAnnouncement(updated, occ)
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

    internal fun formatSaveAnnouncement(
        program: Program,
        occ: Scheduler.Occurrence?,
        isNew: Boolean,
        includeName: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate(),
    ): String = when {
        !program.enabled -> "تم الحفظ"
        occ == null -> if (isNew && includeName) "تمت الإضافة" else "تم الحفظ"
        occ.startAt <= nowMs + 5_000 -> "البرنامج على الهواء الآن — بدأ التسجيل"
        includeName -> "سيُسجَّل «${program.name}» ${Ar.relativeDay(occ.airDate, today)} الساعة ${Ar.time(program.hour, program.minute)}"
        else -> "سيُسجَّل ${Ar.relativeDay(occ.airDate, today)} الساعة ${Ar.time(program.hour, program.minute)}"
    }

    internal fun formatToggleAnnouncement(
        program: Program,
        occ: Scheduler.Occurrence?,
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate(),
    ): String = when {
        !program.enabled -> "تم إيقاف «${program.name}»"
        occ == null -> "لا توجد أيام محددة لـ«${program.name}»"
        occ.startAt <= nowMs + 5_000 -> "البرنامج على الهواء الآن — بدأ التسجيل"
        program.isSkippedOn(today) && program.runsOn(today.dayOfWeek) ->
            "لا يُذاع اليوم — سيُسجَّل «${program.name}» ${Ar.relativeDay(occ.airDate, today)} الساعة ${Ar.time(program.hour, program.minute)}"
        else -> "سيُسجَّل «${program.name}» ${Ar.relativeDay(occ.airDate, today)} الساعة ${Ar.time(program.hour, program.minute)}"
    }

    internal fun formatNextRecordingLabel(
        program: Program,
        occ: Scheduler.Occurrence?,
        today: LocalDate,
    ): String {
        if (!program.enabled) return "متوقف — لن يُسجَّل"
        if (occ == null) return "لا توجد أيام محددة"
        val next = "التسجيل القادم: ${Ar.relativeDay(occ.airDate, today)} ${Ar.time(program.hour, program.minute)}"
        return if (program.isSkippedOn(today) && program.runsOn(today.dayOfWeek)) {
            "لا يُذاع اليوم · $next"
        } else {
            next
        }
    }
}
