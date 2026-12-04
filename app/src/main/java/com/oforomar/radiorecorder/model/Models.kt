package com.oforomar.radiorecorder.model

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/** Days are a bitmask: bit (DayOfWeek.value - 1), so Monday = bit 0 … Sunday = bit 6. */
const val ALL_DAYS = 0b1111111

fun DayOfWeek.bit(): Int = 1 shl (value - 1)

data class Program(
    val id: Long,
    val name: String,
    val hour: Int,
    val minute: Int,
    val durationMin: Int,
    val days: Int = ALL_DAYS,
    val enabled: Boolean = true,
    /** Storage-Access-Framework tree uri of the folder chosen for this program; empty = default Music folder. */
    val folderUri: String = "",
    /** Non-empty when picked from the daily schedule feed; used to match server episodes and time shifts. */
    val scheduleId: String = "",
    /** Anchor time slot (minutes since midnight) so repeated titles only match the chosen slot. */
    val slotMinutes: Int = -1,
    /** ISO date (YYYY-MM-DD) when a synced schedule confirmed this program is not airing. */
    val skippedDate: String = "",
) {
    fun runsOn(day: DayOfWeek): Boolean = (days and day.bit()) != 0

    fun isSkippedOn(date: LocalDate): Boolean =
        scheduleId.isNotEmpty() && skippedDate.isNotEmpty() && skippedDate == date.toString()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("hour", hour)
        .put("minute", minute)
        .put("durationMin", durationMin)
        .put("days", days)
        .put("enabled", enabled)
        .put("folderUri", folderUri)
        .put("scheduleId", scheduleId)
        .put("slotMinutes", slotMinutes)
        .put("skippedDate", skippedDate)

    companion object {
        fun fromJson(o: JSONObject) = Program(
            id = o.getLong("id"),
            name = o.getString("name"),
            hour = o.getInt("hour"),
            minute = o.getInt("minute"),
            durationMin = o.getInt("durationMin"),
            days = o.optInt("days", ALL_DAYS),
            enabled = o.optBoolean("enabled", true),
            folderUri = o.optString("folderUri", ""),
            scheduleId = o.optString("scheduleId", ""),
            slotMinutes = o.optInt("slotMinutes", -1),
            skippedDate = o.optString("skippedDate", ""),
        )
    }
}

data class ScheduleItem(
    val id: String,
    val title: String,
    val hour: Int,
    val minute: Int,
    val durationMin: Int,
    val episodeId: String = "",
    val airDate: String = "",
    val startEpochMs: Long = 0L,
    val endEpochMs: Long = 0L,
    val available: Boolean = false,
    val status: String = "",
    val bytes: Long = 0L,
    val gapSec: Int = 0,
) {
    val startMinutes: Int get() = hour * 60 + minute
}

data class ScheduleFeed(
    val date: String,
    val updatedAt: String,
    val programs: List<ScheduleItem>,
    val availableDates: List<String> = emptyList(),
)

data class ServerEpisode(
    val episodeId: String,
    val scheduleId: String,
    val title: String,
    val airDate: String,
    val hour: Int,
    val minute: Int,
    val durationMin: Int,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val bytes: Long,
    val gapSec: Int,
    val status: RecStatus,
)

data class ServerStatus(
    val connected: Boolean,
    val lastByteAt: String,
    val archiveDays: Int,
    val availableDates: List<String>,
    val freeDiskBytes: Long,
    val lastError: String,
)

data class ClipStatus(
    val available: Boolean,
    val status: RecStatus,
    val bytes: Long,
    val gapSec: Int,
)

enum class RecStatus { OK, PARTIAL, STOPPED, FAILED }

data class Recording(
    val id: Long,
    val programId: Long,
    val programName: String,
    /** content:// uri of the saved file, empty when the recording failed. */
    val uri: String,
    val fileName: String,
    val startedAt: Long,
    val endedAt: Long,
    val bytes: Long,
    val gapSec: Int,
    val status: RecStatus,
    val error: String = "",
    /** Shown under the recording, e.g. when the chosen folder was unavailable and the default was used. */
    val note: String = "",
    /** Server episode or clip identifier used to prevent duplicate downloads. */
    val remoteId: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("programId", programId)
        .put("programName", programName)
        .put("uri", uri)
        .put("fileName", fileName)
        .put("startedAt", startedAt)
        .put("endedAt", endedAt)
        .put("bytes", bytes)
        .put("gapSec", gapSec)
        .put("status", status.name)
        .put("error", error)
        .put("note", note)
        .put("remoteId", remoteId)

    companion object {
        fun fromJson(o: JSONObject) = Recording(
            id = o.getLong("id"),
            programId = o.getLong("programId"),
            programName = o.getString("programName"),
            uri = o.optString("uri"),
            fileName = o.optString("fileName"),
            startedAt = o.getLong("startedAt"),
            endedAt = o.getLong("endedAt"),
            bytes = o.optLong("bytes"),
            gapSec = o.optInt("gapSec"),
            status = runCatching { RecStatus.valueOf(o.getString("status")) }.getOrDefault(RecStatus.OK),
            error = o.optString("error"),
            note = o.optString("note"),
            remoteId = o.optString("remoteId", ""),
        )
    }
}
