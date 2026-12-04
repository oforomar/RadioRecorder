package com.oforomar.radiorecorder.data

import android.content.Context
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Fetches normalized Cairo Quran Radio schedules from our server, caches today's schedule
 * locally for instant offline browsing, and keeps subscribed programs' displayed time slots in sync.
 */
object ScheduleSync {
    private const val CACHE_FILE = "cached_schedule.json"
    private const val STALE_MS = 60L * 60 * 1000
    private const val MAX_SLOT_DRIFT_MIN = 90
    private val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    private val _feed = MutableStateFlow<ScheduleFeed?>(null)
    val feed: StateFlow<ScheduleFeed?> = _feed

    @Volatile
    private var lastRefreshMs: Long = 0L

    fun loadCached(ctx: Context): ScheduleFeed? {
        _feed.value?.let { return it }
        val parsed = runCatching {
            val f = AtomicFile(File(ctx.applicationContext.filesDir, CACHE_FILE))
            if (!f.baseFile.exists()) return null
            parseCachedFeed(String(f.readFully(), Charsets.UTF_8))
        }.getOrNull()
        if (parsed != null) _feed.value = parsed
        return parsed
    }

    suspend fun refreshIfStale(ctx: Context) {
        withContext(Dispatchers.IO) { loadCached(ctx) }
        val current = _feed.value
        val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
        if (current != null && current.date == todayCairo && System.currentTimeMillis() - lastRefreshMs < STALE_MS) return
        refresh(ctx)
    }

    suspend fun refresh(ctx: Context, date: String? = null): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        runCatching {
            val parsed = ServerClient.fetchSchedule(date = date)
            if (date.isNullOrBlank()) {
                saveCache(appCtx, serializeFeed(parsed))
                _feed.value = parsed
                lastRefreshMs = System.currentTimeMillis()
                applyToPrograms(parsed)
            }
            parsed
        }
    }

    internal fun applyToPrograms(feed: ScheduleFeed) {
        computeProgramUpdates(Repo.programs.value, feed).forEach { updated ->
            Repo.upsert(updated)
        }
    }

    /**
     * Returns updated copies for synced programs based on [feed]:
     * - If a matching slot exists within ±90 minutes, updates shifted time/duration and clears any skip.
     * - If no matching slot exists on [feed.date], marks the program skipped for [feed.date] while
     *   preserving its saved time for future days.
     */
    internal fun computeProgramUpdates(programs: List<Program>, feed: ScheduleFeed): List<Program> =
        programs.mapNotNull { p ->
            if (p.scheduleId.isEmpty()) return@mapNotNull null
            val candidates = feed.programs.filter { it.id == p.scheduleId || it.title == p.name }
            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            val best = candidates.minByOrNull { circularMinuteDiff(anchor, it.startMinutes) }
                ?.takeIf { circularMinuteDiff(anchor, it.startMinutes) <= MAX_SLOT_DRIFT_MIN }

            if (best == null) {
                if (feed.date.isBlank() || p.skippedDate == feed.date) return@mapNotNull null
                p.copy(skippedDate = feed.date)
            } else {
                val clearSkip = p.skippedDate.isNotEmpty()
                if (best.hour != p.hour || best.minute != p.minute || best.durationMin != p.durationMin || clearSkip) {
                    p.copy(
                        hour = best.hour,
                        minute = best.minute,
                        durationMin = best.durationMin,
                        slotMinutes = best.startMinutes,
                        skippedDate = "",
                    )
                } else {
                    null
                }
            }
        }

    /** Finds an already-saved program representing the same title/schedule ID and time slot. */
    fun findMatchingProgram(
        programs: List<Program>,
        item: ScheduleItem,
        maxDriftMin: Int = 60,
    ): Program? = programs.firstOrNull { p ->
        val sameTitle = (p.scheduleId.isNotEmpty() && p.scheduleId == item.id) || p.name == item.title
        if (!sameTitle) return@firstOrNull false
        val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
        circularMinuteDiff(anchor, item.startMinutes) <= maxDriftMin
    }

    fun circularMinuteDiff(a: Int, b: Int): Int {
        val diff = abs(a - b)
        return min(diff, 1440 - diff)
    }

    internal fun serializeFeed(feed: ScheduleFeed): String {
        val arr = JSONArray()
        feed.programs.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("start", String.format(Locale.US, "%02d:%02d", item.hour, item.minute))
                    .put("durationMinutes", item.durationMin)
                    .put("episodeId", item.episodeId)
                    .put("airDate", item.airDate)
                    .put("startEpochMs", item.startEpochMs)
                    .put("endEpochMs", item.endEpochMs)
                    .put("available", item.available)
                    .put("status", item.status)
                    .put("bytes", item.bytes)
                    .put("gapSec", item.gapSec),
            )
        }
        return JSONObject()
            .put("date", feed.date)
            .put("updatedAt", feed.updatedAt)
            .put("availableDates", JSONArray(feed.availableDates))
            .put("programs", arr)
            .toString()
    }

    internal fun parseCachedFeed(raw: String): ScheduleFeed {
        val root = JSONObject(raw)
        val arr = root.getJSONArray("programs")
        val list = mutableListOf<ScheduleItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val parts = o.getString("start").split(":")
            if (parts.size != 2) continue
            val h = parts[0].toIntOrNull() ?: continue
            val m = parts[1].toIntOrNull() ?: continue
            if (h !in 0..23 || m !in 0..59) continue
            val dur = o.optInt("durationMinutes", 15).coerceAtLeast(1)
            list.add(
                ScheduleItem(
                    id = o.optString("id", ""),
                    title = o.getString("title"),
                    hour = h,
                    minute = m,
                    durationMin = dur,
                    episodeId = o.optString("episodeId", ""),
                    airDate = o.optString("airDate", root.optString("date", "")),
                    startEpochMs = o.optLong("startEpochMs", 0L),
                    endEpochMs = o.optLong("endEpochMs", 0L),
                    available = o.optBoolean("available", false),
                    status = o.optString("status", ""),
                    bytes = o.optLong("bytes", 0L),
                    gapSec = o.optInt("gapSec", 0),
                ),
            )
        }
        val datesArr = root.optJSONArray("availableDates")
        val dates = if (datesArr != null) {
            (0 until datesArr.length()).mapNotNull { datesArr.optString(it).takeIf { s -> s.isNotBlank() } }
        } else {
            emptyList()
        }
        return ScheduleFeed(
            date = root.optString("date", ""),
            updatedAt = root.optString("updatedAt", ""),
            programs = list,
            availableDates = dates,
        )
    }

    private fun saveCache(ctx: Context, raw: String) {
        val f = AtomicFile(File(ctx.filesDir, CACHE_FILE))
        val out = f.startWrite()
        try {
            out.write(raw.toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }
}
