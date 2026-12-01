package com.oforomar.radiorecorder.data

import android.content.Context
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.schedule.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

/**
 * Fetches the full 24-hour Cairo Holy Quran Radio schedule directly from misrquran.gov.eg,
 * caches a normalized copy locally for offline use, and updates synced programs whose time slot shifted.
 */
object ScheduleSync {
    const val SCHEDULE_URL = "https://api.misrquran.gov.eg/api/RadioProgrammeSchedule/GetByDay"
    private const val CACHE_FILE = "cached_schedule.json"
    private const val STALE_MS = 3L * 60 * 60 * 1000
    private const val MAX_SLOT_DRIFT_MIN = 90
    private val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val API_TIME_RE = Regex("^(\\d{1,2}):(\\d{2})\\s*(AM|PM)$", RegexOption.IGNORE_CASE)
    private val WHITESPACE_RE = Regex("\\s+")
    private val IGNORED_TITLES = setOf("فقرات اليوم", "جدول الترددات", "يعرض الآن", "كل الحلقات")

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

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

    suspend fun refresh(ctx: Context): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        runCatching {
            val parsed = fetchFeed()
            saveCache(appCtx, serializeFeed(parsed))
            _feed.value = parsed
            lastRefreshMs = System.currentTimeMillis()
            applyToPrograms(appCtx, parsed)
            parsed
        }
    }

    internal fun fetchFeed(
        httpClient: OkHttpClient = client,
        url: String = SCHEDULE_URL,
        fallbackDate: LocalDate = LocalDate.now(CAIRO_ZONE),
        now: Instant = Instant.now(),
    ): ScheduleFeed {
        val req = Request.Builder()
            .url(url)
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("Origin", "https://misrquran.gov.eg")
            .header("Referer", "https://misrquran.gov.eg/")
            .header("User-Agent", "Mozilla/5.0 (compatible; RadioRecorder/1.0)")
            .build()
        val body = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            resp.body?.string() ?: error("Empty response")
        }
        val parsed = parseApiFeed(body, fallbackDate = fallbackDate, now = now)
        if (parsed.programs.isEmpty()) error("Empty schedule")
        return parsed
    }

    private fun applyToPrograms(ctx: Context, feed: ScheduleFeed) {
        computeProgramUpdates(Repo.programs.value, feed).forEach { updated ->
            val saved = Repo.upsert(updated)
            Scheduler.schedule(ctx, saved, catchUp = true)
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

    internal fun parseApiFeed(
        raw: String,
        fallbackDate: LocalDate = LocalDate.now(CAIRO_ZONE),
        now: Instant = Instant.now(),
    ): ScheduleFeed {
        val root = JSONObject(raw)
        if (!root.optBoolean("isSuccess", false)) error("API reported failure")
        val arr = root.optJSONArray("data") ?: error("Missing schedule data")

        var apiDate: String? = null
        val seen = HashSet<String>()
        val items = mutableListOf<ScheduleItem>()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (apiDate == null) {
                val rawDay = o.optString("day", "").trim()
                if (rawDay.length >= 10 && rawDay[4] == '-' && rawDay[7] == '-') {
                    apiDate = rawDay.substring(0, 10)
                }
            }

            val title = o.optString("title", "").trim().replace(WHITESPACE_RE, " ")
            if (title.isEmpty() || title in IGNORED_TITLES) continue

            val startMin = parseApiTimeMinutes(o.optString("fromTime", "")) ?: continue
            val endMin = parseApiTimeMinutes(o.optString("toTime", "")) ?: continue
            val dur = ((endMin - startMin + 1440) % 1440).let { if (it <= 0) 1 else it }

            val id = makeProgramId(title)
            if (!seen.add("${id}_$startMin")) continue

            items.add(
                ScheduleItem(
                    id = id,
                    title = title,
                    hour = startMin / 60,
                    minute = startMin % 60,
                    durationMin = dur,
                ),
            )
        }

        items.sortBy { it.startMinutes }
        return ScheduleFeed(
            date = apiDate ?: fallbackDate.toString(),
            updatedAt = now.toString(),
            programs = items,
        )
    }

    internal fun parseApiTimeMinutes(value: String): Int? {
        val m = API_TIME_RE.matchEntire(value.trim()) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 1..12 || minute !in 0..59) return null
        val isPm = m.groupValues[3].equals("PM", ignoreCase = true)
        val hour24 = if (isPm) {
            if (hour == 12) 12 else hour + 12
        } else {
            if (hour == 12) 0 else hour
        }
        return hour24 * 60 + minute
    }

    internal fun makeProgramId(normalizedTitle: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(normalizedTitle.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(15).append("prog_")
        for (i in 0 until 5) {
            sb.append(String.format(Locale.US, "%02x", digest[i].toInt() and 0xFF))
        }
        return sb.toString()
    }

    internal fun serializeFeed(feed: ScheduleFeed): String {
        val arr = JSONArray()
        feed.programs.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("start", String.format(Locale.US, "%02d:%02d", item.hour, item.minute))
                    .put("durationMinutes", item.durationMin),
            )
        }
        return JSONObject()
            .put("date", feed.date)
            .put("updatedAt", feed.updatedAt)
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
                ),
            )
        }
        return ScheduleFeed(
            date = root.optString("date", ""),
            updatedAt = root.optString("updatedAt", ""),
            programs = list,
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
