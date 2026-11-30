package com.oforomar.radiorecorder.data

import android.content.Context
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.schedule.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

/**
 * Fetches schedule.json from GitHub, caches it locally for offline use,
 * and updates synced programs whose time slot shifted.
 */
object ScheduleSync {
    const val SCHEDULE_URL = "https://raw.githubusercontent.com/oforomar/RadioRecorder/main/schedule.json"
    private const val CACHE_FILE = "cached_schedule.json"
    private const val STALE_MS = 3L * 60 * 60 * 1000
    private const val MAX_SLOT_DRIFT_MIN = 90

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
            parseFeed(String(f.readFully(), Charsets.UTF_8))
        }.getOrNull()
        if (parsed != null) _feed.value = parsed
        return parsed
    }

    suspend fun refreshIfStale(ctx: Context) {
        loadCached(ctx)
        if (System.currentTimeMillis() - lastRefreshMs < STALE_MS && _feed.value != null) return
        refresh(ctx)
    }

    suspend fun refresh(ctx: Context): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        runCatching {
            val req = Request.Builder().url(SCHEDULE_URL).build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string() ?: error("Empty response")
            }
            val parsed = parseFeed(body)
            saveCache(appCtx, body)
            _feed.value = parsed
            lastRefreshMs = System.currentTimeMillis()
            applyToPrograms(appCtx, parsed)
            parsed
        }
    }

    private fun applyToPrograms(ctx: Context, feed: ScheduleFeed) {
        Repo.init(ctx)
        Repo.programs.value.forEach { p ->
            if (p.scheduleId.isEmpty()) return@forEach
            val candidates = feed.programs.filter { it.id == p.scheduleId || it.title == p.name }
            if (candidates.isEmpty()) return@forEach

            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            val best = candidates.minByOrNull { circularMinuteDiff(anchor, it.startMinutes) } ?: return@forEach
            if (circularMinuteDiff(anchor, best.startMinutes) > MAX_SLOT_DRIFT_MIN) return@forEach

            if (best.hour != p.hour || best.minute != p.minute || best.durationMin != p.durationMin) {
                val updated = Repo.upsert(
                    p.copy(
                        hour = best.hour,
                        minute = best.minute,
                        durationMin = best.durationMin,
                        slotMinutes = best.startMinutes,
                    ),
                )
                Scheduler.schedule(ctx, updated, catchUp = true)
            }
        }
    }

    fun circularMinuteDiff(a: Int, b: Int): Int {
        val diff = abs(a - b)
        return min(diff, 1440 - diff)
    }

    private fun parseFeed(raw: String): ScheduleFeed {
        val root = JSONObject(raw)
        val arr = root.getJSONArray("programs")
        val list = mutableListOf<ScheduleItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val parts = o.getString("start").split(":")
            if (parts.size != 2) continue
            val h = parts[0].toIntOrNull() ?: continue
            val m = parts[1].toIntOrNull() ?: continue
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