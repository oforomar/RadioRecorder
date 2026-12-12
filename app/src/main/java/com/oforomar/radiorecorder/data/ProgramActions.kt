package com.oforomar.radiorecorder.data

import android.content.Context
import android.net.Uri
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.MediaFiles
import com.oforomar.radiorecorder.sync.SyncScheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Coordinates multi-step mutations across Repo, SyncScheduler, and SAF Folders
 * so Compose screens stay declarative and free of duplicated side-effect chains.
 */
object ProgramActions {
    val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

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
        val stamped = if (isNew && program.addedAt == 0L) {
            program.copy(addedAt = System.currentTimeMillis())
        } else {
            program
        }
        val saved = Repo.upsert(stamped)
        Folders.releaseUnusedAsync(ctx)
        SyncScheduler.schedulePeriodic(ctx)
        if (saved.enabled && Repo.apiToken.isNotBlank() && (!isNew || saved.awaitingSchedule)) {
            SyncScheduler.enqueueNow(ctx)
        }
        return formatSaveAnnouncement(saved, isNew = isNew, includeName = includeNameInToast)
    }

    fun saveFromSchedule(
        ctx: Context,
        item: ScheduleItem,
        existing: Program?,
        folderUri: String,
        lockToObservedDays: Boolean = false,
        todayCairo: LocalDate = LocalDate.now(CAIRO_ZONE),
        hasTodayFeed: Boolean = true,
    ): String {
        val updated = buildFromScheduleItem(
            item = item,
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
        folderUri: String = "",
    ): String {
        val program = buildAwaitingProgram(name = name, folderUri = folderUri)
        return saveProgram(ctx, program, isNew = true, includeNameInToast = true)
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
        val updated = Repo.upsert(applyManualTimeEdit(program, hour, minute))
        SyncScheduler.schedulePeriodic(ctx)
        if (updated.enabled && Repo.apiToken.isNotBlank()) {
            SyncScheduler.enqueueNow(ctx)
        }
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

    internal fun buildFromScheduleItem(
        item: ScheduleItem,
        existing: Program?,
        folderUri: String,
        lockToObservedDays: Boolean = false,
        todayCairo: LocalDate = LocalDate.now(CAIRO_ZONE),
        hasTodayFeed: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): Program {
        val daysMask = if (lockToObservedDays && item.observedDays != 0) item.observedDays else ALL_DAYS
        val todayStr = todayCairo.toString()
        val base = existing ?: Program(
            id = 0,
            name = item.title,
            hour = item.hour,
            minute = item.minute,
            durationMin = item.durationMin,
        )
        val newObserved = if (item.observedDays != 0) item.observedDays else base.observedDays
        return base.copy(
            name = item.title,
            hour = item.hour,
            minute = item.minute,
            durationMin = item.durationMin,
            days = daysMask,
            folderUri = folderUri,
            scheduleId = item.id,
            radioProgrammeId = item.radioProgrammeId.ifEmpty { base.radioProgrammeId },
            slotMinutes = item.startMinutes,
            observedDays = newObserved,
            confirmedDate = if (hasTodayFeed && item.airsToday) todayStr else "",
            skippedDate = if (hasTodayFeed && !item.airsToday) todayStr else "",
            singleDailySlot = item.singleDailySlot || base.singleDailySlot,
            awaitingSchedule = false,
            addedAt = existing?.addedAt ?: nowMs,
        )
    }

    internal fun buildAwaitingProgram(
        name: String,
        folderUri: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): Program {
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
            addedAt = nowMs,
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
        nowMs: Long = System.currentTimeMillis(),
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
                addedAt = nowMs,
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
            addedAt = existing.addedAt,
        )
    }

    internal fun isDifferentTimezoneFromCairo(
        nowMs: Long = System.currentTimeMillis(),
        deviceZone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val instant = Instant.ofEpochMilli(nowMs)
        return CAIRO_ZONE.rules.getOffset(instant) != deviceZone.rules.getOffset(instant)
    }

    /**
     * All programs are anchored to Cairo wall-clock time on the server; converts to [deviceZone]
     * and shows the Cairo reference when the user's phone has a different UTC offset.
     */
    internal fun formatProgramDisplayTime(
        program: Program,
        nowMs: Long = System.currentTimeMillis(),
        deviceZone: ZoneId = ZoneId.systemDefault(),
        referenceDate: LocalDate? = null,
    ): DisplayTime {
        if (program.awaitingSchedule) return DisplayTime("بانتظار الجدول", null)
        val cairoText = Ar.time(program.hour, program.minute)
        val refDate = referenceDate ?: Instant.ofEpochMilli(nowMs).atZone(CAIRO_ZONE).toLocalDate()
        val cairoZdt = ZonedDateTime.of(refDate, LocalTime.of(program.hour, program.minute), CAIRO_ZONE)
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

    internal fun formatSaveAnnouncement(
        program: Program,
        isNew: Boolean,
        includeName: Boolean,
    ): String = when {
        !program.enabled -> "تم الحفظ"
        program.awaitingSchedule -> "سيُحمَّل «${program.name}» تلقائياً فور ظهوره في الجدول"
        includeName && isNew -> "تمت إضافة «${program.name}» — ستُحمَّل حلقاته تلقائياً من الخادم"
        includeName -> "تم حفظ «${program.name}»"
        isNew -> "تمت الإضافة — ستُحمَّل الحلقات تلقائياً من الخادم"
        else -> "تم الحفظ"
    }

    internal fun formatToggleAnnouncement(program: Program): String = when {
        !program.enabled -> "تم إيقاف التحميل التلقائي لـ«${program.name}»"
        program.awaitingSchedule -> "بانتظار ظهور «${program.name}» في الجدول"
        else -> "تم تفعيل التحميل التلقائي لـ«${program.name}»"
    }

    internal fun formatProgramStatusLabel(program: Program, today: LocalDate): String = when {
        !program.enabled -> "التحميل التلقائي متوقف"
        program.awaitingSchedule -> "بانتظار ظهوره في الجدول — سيُحمَّل تلقائياً فور إضافته"
        program.isSkippedOn(today) && program.usuallyRunsOn(today.dayOfWeek) ->
            "لا يُذاع اليوم · تحميل تلقائي من الخادم"
        else -> "تحميل تلقائي من الخادم · ${Ar.time(program.hour, program.minute)}"
    }
}
