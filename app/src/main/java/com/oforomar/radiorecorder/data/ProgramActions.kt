package com.oforomar.radiorecorder.data

import android.content.Context
import android.net.Uri
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.MediaFiles
import com.oforomar.radiorecorder.sync.SyncScheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Coordinates multi-step mutations across Repo, SyncScheduler, and SAF Folders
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
        SyncScheduler.schedulePeriodic(ctx)
        if (saved.enabled && Repo.apiToken.isNotBlank()) {
            SyncScheduler.enqueueNow(ctx)
        }
        return formatSaveAnnouncement(saved, isNew = isNew, includeName = includeNameInToast)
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
        SyncScheduler.schedulePeriodic(ctx)
        if (updated.enabled && Repo.apiToken.isNotBlank()) {
            SyncScheduler.enqueueNow(ctx)
        }
        return formatToggleAnnouncement(updated)
    }

    fun updateTime(ctx: Context, program: Program, hour: Int, minute: Int): String {
        val updated = Repo.upsert(program.copy(hour = hour, minute = minute, skippedDate = ""))
        SyncScheduler.schedulePeriodic(ctx)
        return formatToggleAnnouncement(updated)
    }

    fun deleteProgram(ctx: Context, programId: Long) {
        Repo.deleteProgram(programId)
        SyncScheduler.schedulePeriodic(ctx)
        Folders.releaseUnusedAsync(ctx)
    }

    /** Deletes the audio file off the main thread, removes the recording entry, and marks remoteId dismissed. */
    suspend fun deleteRecording(ctx: Context, recording: Recording): Boolean {
        val appCtx = ctx.applicationContext
        val fileDeleted = if (recording.uri.isNotEmpty()) {
            withContext(Dispatchers.IO) { MediaFiles.delete(appCtx, Uri.parse(recording.uri)) }
        } else {
            true
        }
        if (recording.remoteId.isNotEmpty()) {
            Repo.dismissRemote(recording.remoteId)
        }
        Repo.deleteRecording(recording.id)
        Folders.releaseUnusedAsync(appCtx)
        return fileDeleted
    }

    fun saveSettings(
        ctx: Context,
        serverUrl: String,
        apiToken: String,
        wifiOnlySync: Boolean,
        leadMin: Int,
        trailMin: Int,
    ) {
        Repo.serverUrl = serverUrl
        Repo.apiToken = apiToken
        Repo.wifiOnlySync = wifiOnlySync
        Repo.leadMin = leadMin
        Repo.trailMin = trailMin
        SyncScheduler.schedulePeriodic(ctx)
    }

    internal fun formatSaveAnnouncement(
        program: Program,
        isNew: Boolean,
        includeName: Boolean,
    ): String = when {
        !program.enabled -> "تم الحفظ"
        includeName && isNew -> "تمت إضافة «${program.name}» — ستُحمَّل حلقاته تلقائياً من الخادم"
        includeName -> "تم حفظ «${program.name}»"
        isNew -> "تمت الإضافة — ستُحمَّل الحلقات تلقائياً من الخادم"
        else -> "تم الحفظ"
    }

    internal fun formatToggleAnnouncement(program: Program): String =
        if (program.enabled) "تم تفعيل التحميل التلقائي لـ«${program.name}»"
        else "تم إيقاف التحميل التلقائي لـ«${program.name}»"

    internal fun formatProgramStatusLabel(program: Program, today: LocalDate): String {
        if (!program.enabled) return "التحميل التلقائي متوقف"
        if (program.isSkippedOn(today) && program.runsOn(today.dayOfWeek)) {
            return "لا يُذاع اليوم · تحميل تلقائي من الخادم"
        }
        return "تحميل تلقائي من الخادم · ${Ar.time(program.hour, program.minute)}"
    }
}
