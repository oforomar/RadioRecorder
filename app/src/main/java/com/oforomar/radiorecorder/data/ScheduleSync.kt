package com.oforomar.radiorecorder.data

import android.content.Context
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Fetches normalized Cairo Quran Radio schedules and the deduplicated multi-day catalog
 * from our server, caches them locally, and keeps subscribed programs in sync.
 */
object ScheduleSync {
    private const val CACHE_FILE = "cached_schedule.json"
    private const val CATALOG_CACHE_FILE = "cached_catalog.json"
    private const val STALE_MS = 60L * 60 * 1000
    private const val MAX_SLOT_DRIFT_MIN = 90
    private val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    private val _feed = MutableStateFlow<ScheduleFeed?>(null)
    val feed: StateFlow<ScheduleFeed?> = _feed

    private val _catalog = MutableStateFlow<ScheduleFeed?>(null)
    val catalog: StateFlow<ScheduleFeed?> = _catalog

    @Volatile
    private var lastRefreshMs: Long = 0L

    @Volatile
    private var lastCatalogRefreshMs: Long = 0L

    fun loadCached(ctx: Context): ScheduleFeed? {
        _feed.value?.let { return it }
        val parsed = readCachedFile(ctx, CACHE_FILE)
        if (parsed != null) _feed.value = parsed
        return parsed
    }

    fun loadCachedCatalog(ctx: Context): ScheduleFeed? {
        _catalog.value?.let { return it }
        val parsed = readCachedFile(ctx, CATALOG_CACHE_FILE)
        if (parsed != null) _catalog.value = parsed
        return parsed
    }

    private fun readCachedFile(ctx: Context, fileName: String): ScheduleFeed? = runCatching {
        val f = AtomicFile(File(ctx.applicationContext.filesDir, fileName))
        if (!f.baseFile.exists()) return null
        parseCachedFeed(String(f.readFully(), Charsets.UTF_8))
    }.getOrNull()

    suspend fun refreshIfStale(ctx: Context) {
        withContext(Dispatchers.IO) {
            loadCached(ctx)
            loadCachedCatalog(ctx)
        }
        val current = _feed.value
        val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
        if (current != null && current.date == todayCairo && System.currentTimeMillis() - lastRefreshMs < STALE_MS) {
            if (_catalog.value == null || System.currentTimeMillis() - lastCatalogRefreshMs >= STALE_MS) {
                refreshCatalog(ctx)
            }
            return
        }
        refresh(ctx)
    }

    suspend fun refreshIfOlderThan(ctx: Context, maxAgeMs: Long): Result<ScheduleFeed> {
        val appCtx = ctx.applicationContext
        if (maxAgeMs > 0L) {
            withContext(Dispatchers.IO) { loadCached(appCtx) }
            val current = _feed.value
            val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
            if (current != null && current.date == todayCairo && System.currentTimeMillis() - lastRefreshMs < maxAgeMs) {
                return Result.success(current)
            }
        }
        return refresh(appCtx)
    }

    suspend fun refreshCatalogIfOlderThan(ctx: Context, maxAgeMs: Long): Result<ScheduleFeed> {
        val appCtx = ctx.applicationContext
        if (maxAgeMs > 0L) {
            withContext(Dispatchers.IO) { loadCachedCatalog(appCtx) }
            val current = _catalog.value
            val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
            if (current != null && current.todayDate == todayCairo && System.currentTimeMillis() - lastCatalogRefreshMs < maxAgeMs) {
                return Result.success(current)
            }
        }
        return refreshCatalog(appCtx)
    }

    suspend fun refresh(ctx: Context, date: String? = null): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        runCatching {
            val parsed = ServerClient.fetchSchedule(date = date)
            if (date.isNullOrBlank()) {
                saveCache(appCtx, CACHE_FILE, serializeFeed(parsed))
                _feed.value = parsed
                lastRefreshMs = System.currentTimeMillis()
                applyToPrograms(parsed)
            }
            parsed
        }
    }

    suspend fun refreshCatalog(ctx: Context): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCachedCatalog(appCtx)
        runCatching {
            val parsed = ServerClient.fetchSchedule(date = "all")
            saveCache(appCtx, CATALOG_CACHE_FILE, serializeFeed(parsed))
            _catalog.value = parsed
            lastCatalogRefreshMs = System.currentTimeMillis()
            applyCatalogToPrograms(parsed)
            parsed
        }
    }

    internal fun applyToPrograms(feed: ScheduleFeed) {
        computeProgramUpdates(Repo.programs.value, feed).forEach { updated ->
            Repo.upsert(updated)
        }
    }

    internal fun applyCatalogToPrograms(catalogFeed: ScheduleFeed) {
        computeCatalogProgramUpdates(Repo.programs.value, catalogFeed).forEach { updated ->
            Repo.upsert(updated)
        }
    }

    /**
     * Returns updated copies for synced programs based on a single-day [feed]:
     * - Matches by [Program.radioProgrammeId] first, then [Program.scheduleId] / Arabic-normalized title.
     * - Locks [Program.awaitingSchedule] programs onto their time/duration/slot the first day they appear.
     * - Follows ±90m shifts for all synced programs, and >90m shifts when [Program.singleDailySlot] is true
     *   and only a single candidate airs on [feed.date].
     * - Sets [Program.confirmedDate] and updates [Program.observedDays] on match; sets [Program.skippedDate]
     *   when absent on [feed.date].
     */
    internal fun computeProgramUpdates(programs: List<Program>, feed: ScheduleFeed): List<Program> {
        val feedDate = runCatching { LocalDate.parse(feed.date) }.getOrNull()
        return programs.mapNotNull { p ->
            if (!p.isSynced) return@mapNotNull null

            val candidates = findCandidates(p, feed.programs)

            if (p.awaitingSchedule) {
                val best = candidates.firstOrNull() ?: return@mapNotNull null
                val newObserved = computeUpdatedObserved(p.observedDays, best.observedDays, feedDate)
                return@mapNotNull p.copy(
                    hour = best.hour,
                    minute = best.minute,
                    durationMin = best.durationMin,
                    scheduleId = best.id,
                    radioProgrammeId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId },
                    slotMinutes = best.startMinutes,
                    singleDailySlot = best.singleDailySlot || candidates.size == 1,
                    awaitingSchedule = false,
                    confirmedDate = feed.date,
                    skippedDate = "",
                    observedDays = newObserved,
                )
            }

            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            val withinDrift = candidates.minByOrNull { circularMinuteDiff(anchor, it.startMinutes) }
                ?.takeIf { circularMinuteDiff(anchor, it.startMinutes) <= MAX_SLOT_DRIFT_MIN }
            val best = withinDrift ?: if (p.singleDailySlot && candidates.size == 1) candidates.first() else null

            if (best == null) {
                if (feed.date.isBlank()) return@mapNotNull null
                val newConfirmed = if (p.confirmedDate == feed.date) "" else p.confirmedDate
                if (p.skippedDate == feed.date && newConfirmed == p.confirmedDate) return@mapNotNull null
                p.copy(skippedDate = feed.date, confirmedDate = newConfirmed)
            } else {
                val newObserved = computeUpdatedObserved(p.observedDays, best.observedDays, feedDate)
                val newRadioId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId }
                val newSingleDaily = p.singleDailySlot || best.singleDailySlot
                val newConfirmed = if (feed.date.isNotBlank()) feed.date else p.confirmedDate
                val updated = p.copy(
                    hour = best.hour,
                    minute = best.minute,
                    durationMin = best.durationMin,
                    slotMinutes = best.startMinutes,
                    radioProgrammeId = newRadioId,
                    observedDays = newObserved,
                    confirmedDate = newConfirmed,
                    skippedDate = "",
                    singleDailySlot = newSingleDaily,
                )
                if (updated != p) updated else null
            }
        }
    }

    /**
     * Safely resolves [Program.awaitingSchedule] programs and enriches observed metadata
     * from the server's multi-day catalog without falsely marking unscheduled slots skipped.
     */
    internal fun computeCatalogProgramUpdates(programs: List<Program>, catalogFeed: ScheduleFeed): List<Program> {
        val todayStr = if (catalogFeed.hasToday && catalogFeed.todayDate.isNotBlank()) {
            catalogFeed.todayDate
        } else {
            ""
        }
        return programs.mapNotNull { p ->
            if (!p.isSynced) return@mapNotNull null
            val candidates = findCandidates(p, catalogFeed.programs)

            if (p.awaitingSchedule) {
                val best = candidates.firstOrNull() ?: return@mapNotNull null
                val newConfirmed = if (todayStr.isNotEmpty() && best.airsToday) todayStr else p.confirmedDate
                val newSkipped = if (todayStr.isNotEmpty() && !best.airsToday) todayStr else ""
                return@mapNotNull p.copy(
                    hour = best.hour,
                    minute = best.minute,
                    durationMin = best.durationMin,
                    scheduleId = best.id,
                    radioProgrammeId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId },
                    slotMinutes = best.startMinutes,
                    singleDailySlot = best.singleDailySlot || candidates.size == 1,
                    observedDays = if (best.observedDays != 0) best.observedDays else p.observedDays,
                    confirmedDate = newConfirmed,
                    skippedDate = newSkipped,
                    awaitingSchedule = false,
                )
            }

            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            val withinDrift = candidates.minByOrNull { circularMinuteDiff(anchor, it.startMinutes) }
                ?.takeIf { circularMinuteDiff(anchor, it.startMinutes) <= MAX_SLOT_DRIFT_MIN }
            val best = withinDrift
                ?: if (p.singleDailySlot && candidates.size == 1) candidates.first() else null

            if (best == null) {
                if (todayStr.isEmpty()) return@mapNotNull null
                val newConfirmed = if (p.confirmedDate == todayStr) "" else p.confirmedDate
                if (p.skippedDate == todayStr && newConfirmed == p.confirmedDate) return@mapNotNull null
                return@mapNotNull p.copy(skippedDate = todayStr, confirmedDate = newConfirmed)
            }

            val newRadioId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId }
            val newObserved = if (best.observedDays != 0) best.observedDays else p.observedDays
            val newSingleDaily = p.singleDailySlot || best.singleDailySlot

            val updated = if (todayStr.isNotEmpty()) {
                if (best.airsToday) {
                    p.copy(
                        hour = best.hour,
                        minute = best.minute,
                        durationMin = best.durationMin,
                        slotMinutes = best.startMinutes,
                        radioProgrammeId = newRadioId,
                        observedDays = newObserved,
                        singleDailySlot = newSingleDaily,
                        confirmedDate = todayStr,
                        skippedDate = "",
                    )
                } else {
                    p.copy(
                        radioProgrammeId = newRadioId,
                        observedDays = newObserved,
                        singleDailySlot = newSingleDaily,
                        confirmedDate = if (p.confirmedDate == todayStr) "" else p.confirmedDate,
                        skippedDate = todayStr,
                    )
                }
            } else {
                p.copy(
                    radioProgrammeId = newRadioId,
                    observedDays = newObserved,
                    singleDailySlot = newSingleDaily,
                )
            }
            if (updated != p) updated else null
        }
    }

    private fun computeUpdatedObserved(
        currentObserved: Int,
        itemObserved: Int,
        feedDate: LocalDate?,
    ): Int {
        val base = if (itemObserved != 0) itemObserved else currentObserved
        return if (base != 0 && feedDate != null) base or feedDate.dayOfWeek.bit() else base
    }

    private fun findCandidates(p: Program, items: List<ScheduleItem>): List<ScheduleItem> {
        if (p.radioProgrammeId.isNotEmpty()) {
            val byRadioId = items.filter {
                it.radioProgrammeId.isNotEmpty() && it.radioProgrammeId == p.radioProgrammeId
            }
            if (byRadioId.isNotEmpty()) return byRadioId
        }
        val normName = Ar.normalizeSearch(p.name)
        return items.filter { item ->
            (p.scheduleId.isNotEmpty() && item.id == p.scheduleId) ||
                (normName.isNotEmpty() && Ar.normalizeSearch(item.title) == normName)
        }
    }

    /** Finds an already-saved program representing the same title/schedule/UUID and time slot. */
    fun findMatchingProgram(
        programs: List<Program>,
        item: ScheduleItem,
        maxDriftMin: Int = 60,
    ): Program? {
        val normItem = Ar.normalizeSearch(item.title)
        return programs.firstOrNull { p ->
            val sameShow =
                (p.radioProgrammeId.isNotEmpty() && item.radioProgrammeId.isNotEmpty() && p.radioProgrammeId == item.radioProgrammeId) ||
                    (p.scheduleId.isNotEmpty() && p.scheduleId == item.id) ||
                    (normItem.isNotEmpty() && Ar.normalizeSearch(p.name) == normItem)
            if (!sameShow) return@firstOrNull false
            if (p.awaitingSchedule || item.singleDailySlot) return@firstOrNull true
            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            item.distinctTimes.any { (h, m) -> circularMinuteDiff(anchor, h * 60 + m) <= maxDriftMin } ||
                circularMinuteDiff(anchor, item.startMinutes) <= maxDriftMin
        }
    }

    fun circularMinuteDiff(a: Int, b: Int): Int {
        val diff = abs(a - b)
        return min(diff, 1440 - diff)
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
            val timesArr = JSONArray()
            item.distinctTimes.forEach { (h, m) ->
                timesArr.put(String.format(Locale.US, "%02d:%02d", h, m))
            }
            val obj = JSONObject()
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
                .put("gapSec", item.gapSec)
                .put("observedDays", item.observedDays)
                .put("singleDailySlot", item.singleDailySlot)
                .put("airsToday", item.airsToday)
            if (item.radioProgrammeId.isNotEmpty()) {
                obj.put("radioProgrammeId", item.radioProgrammeId)
            }
            if (timesArr.length() > 0) {
                obj.put("distinctTimes", timesArr)
            }
            arr.put(obj)
        }
        return JSONObject()
            .put("date", feed.date)
            .put("updatedAt", feed.updatedAt)
            .put("hasToday", feed.hasToday)
            .put("todayDate", feed.todayDate)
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
            val timesArr = o.optJSONArray("distinctTimes")
            val distinctTimes = if (timesArr != null) {
                (0 until timesArr.length()).mapNotNull { idx ->
                    val tp = timesArr.optString(idx, "").split(":")
                    if (tp.size != 2) return@mapNotNull null
                    val th = tp[0].toIntOrNull() ?: return@mapNotNull null
                    val tm = tp[1].toIntOrNull() ?: return@mapNotNull null
                    if (th in 0..23 && tm in 0..59) th to tm else null
                }
            } else {
                emptyList()
            }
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
                    radioProgrammeId = o.optString("radioProgrammeId", ""),
                    observedDays = o.optInt("observedDays", 0),
                    singleDailySlot = o.optBoolean("singleDailySlot", false),
                    distinctTimes = distinctTimes,
                    airsToday = o.optBoolean("airsToday", true),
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
            hasToday = root.optBoolean("hasToday", true),
            todayDate = root.optString("todayDate", ""),
        )
    }

    private fun saveCache(ctx: Context, fileName: String, raw: String) {
        val f = AtomicFile(File(ctx.filesDir, fileName))
        val out = f.startWrite()
        try {
            out.write(raw.toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }
}
