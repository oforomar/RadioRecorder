package com.oforomar.radiorecorder.data

import android.content.Context
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.SlotAiring
import com.oforomar.radiorecorder.model.WeeklyProgramSlot
import com.oforomar.radiorecorder.model.WeeklySchedule
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
 * Fetches Cairo Holy Quran Radio daily schedules from misrquran.gov.eg,
 * maintains a rolling 7-day weekly cache locally for offline discovery,
 * supports on-demand 14-day lookback, and auto-syncs saved programs.
 */
object ScheduleSync {
    const val SCHEDULE_URL = "https://api.misrquran.gov.eg/api/RadioProgrammeSchedule/GetByDay"
    private const val WEEKLY_CACHE_FILE = "cached_weekly_schedule.json"
    private const val LEGACY_CACHE_FILE = "cached_schedule.json"
    private const val WEEK_WINDOW_DAYS = 7
    private const val STALE_MS = 3L * 60 * 60 * 1000
    private const val MAX_SLOT_DRIFT_MIN = 90
    private val CAIRO_ZONE: ZoneId = Scheduler.CAIRO_ZONE
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val API_TIME_RE = Regex("^(\\d{1,2}):(\\d{2})\\s*(AM|PM)$", RegexOption.IGNORE_CASE)
    private val WHITESPACE_RE = Regex("\\s+")
    private val IGNORED_TITLES = setOf("فقرات اليوم", "جدول الترددات", "يعرض الآن", "كل الحلقات")

    internal class EmptyScheduleException(message: String) : IllegalStateException(message)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _weekly = MutableStateFlow(WeeklySchedule())
    val weekly: StateFlow<WeeklySchedule> = _weekly

    private val _feed = MutableStateFlow<ScheduleFeed?>(null)
    val feed: StateFlow<ScheduleFeed?> = _feed

    @Volatile
    private var lastRefreshMs: Long = 0L

    fun loadCached(ctx: Context): ScheduleFeed? {
        val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
        val currentWeekly = _weekly.value
        if (currentWeekly.days.isNotEmpty()) {
            val todayOrLatest = currentWeekly.feedFor(todayCairo)
                ?: currentWeekly.days.maxByOrNull { it.key }?.value
            if (todayOrLatest != null) _feed.value = todayOrLatest
            return _feed.value
        }

        val appCtx = ctx.applicationContext
        val loadedWeekly = runCatching {
            val wf = AtomicFile(File(appCtx.filesDir, WEEKLY_CACHE_FILE))
            if (wf.baseFile.exists()) {
                parseCachedWeekly(String(wf.readFully(), Charsets.UTF_8))
            } else {
                null
            }
        }.getOrNull()?.takeIf { it.days.isNotEmpty() }

        if (loadedWeekly != null) {
            _weekly.value = loadedWeekly
            val todayOrLatest = loadedWeekly.feedFor(todayCairo)
                ?: loadedWeekly.days.maxByOrNull { it.key }?.value
            _feed.value = todayOrLatest
            return todayOrLatest
        }

        val legacy = runCatching {
            val f = AtomicFile(File(appCtx.filesDir, LEGACY_CACHE_FILE))
            if (!f.baseFile.exists()) return null
            parseCachedFeed(String(f.readFully(), Charsets.UTF_8))
        }.getOrNull()

        if (legacy != null) {
            _feed.value = legacy
            if (legacy.date.isNotBlank()) {
                _weekly.value = WeeklySchedule(
                    days = mapOf(legacy.date to legacy),
                    updatedAt = legacy.updatedAt,
                )
            }
        }
        return legacy
    }

    fun hasCachedToday(ctx: Context, today: LocalDate = LocalDate.now(CAIRO_ZONE)): Boolean {
        loadCached(ctx)
        return _weekly.value.feedFor(today.toString()) != null
    }

    suspend fun refreshIfStale(ctx: Context) {
        withContext(Dispatchers.IO) { loadCached(ctx) }
        val todayCairo = LocalDate.now(CAIRO_ZONE).toString()
        val hasToday = _weekly.value.feedFor(todayCairo) != null
        if (hasToday && System.currentTimeMillis() - lastRefreshMs < STALE_MS) return
        refresh(ctx)
    }

    /**
     * Single-call daily sync: fetches today's explicit Cairo date, validates feed.date == todayCairo,
     * rolls it into cached_weekly_schedule.json (7-day window), and updates synced programs.
     */
    suspend fun refresh(ctx: Context): Result<ScheduleFeed> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        val today = LocalDate.now(CAIRO_ZONE)
        runCatching {
            val parsed = fetchFeed(date = today)
            val updatedWeekly = mergeIntoWeekly(_weekly.value, listOf(parsed), today)
            saveWeeklyCache(appCtx, serializeWeekly(updatedWeekly))
            _weekly.value = updatedWeekly
            _feed.value = parsed
            lastRefreshMs = System.currentTimeMillis()
            applyToPrograms(appCtx, parsed)
            parsed
        }
    }

    /**
     * Backfills missing dates in the rolling [today-6 .. today] Cairo window in parallel.
     * When [force] is true, refreshes the entire 7-day window.
     */
    suspend fun refreshWeek(ctx: Context, force: Boolean = false): Result<WeeklySchedule> = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        loadCached(appCtx)
        val today = LocalDate.now(CAIRO_ZONE)
        val todayStale = System.currentTimeMillis() - lastRefreshMs >= STALE_MS
        val toFetch = missingDatesForWeek(_weekly.value, today, force = force, todayStale = todayStale)
        if (toFetch.isEmpty()) {
            val pruned = mergeIntoWeekly(_weekly.value, emptyList(), today)
            if (pruned.days != _weekly.value.days) {
                saveWeeklyCache(appCtx, serializeWeekly(pruned))
                _weekly.value = pruned
            }
            return@withContext Result.success(pruned)
        }

        val results = fetchDateRange(toFetch)
        val succeeded = results.values.mapNotNull { it.getOrNull() }
        if (succeeded.isEmpty()) {
            val err = results.values.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("Failed to fetch weekly schedule")
            return@withContext Result.failure(err)
        }

        val updatedWeekly = mergeIntoWeekly(_weekly.value, succeeded, today)
        saveWeeklyCache(appCtx, serializeWeekly(updatedWeekly))
        _weekly.value = updatedWeekly

        val todayFeed = succeeded.firstOrNull { it.date == today.toString() }
        if (todayFeed != null) {
            _feed.value = todayFeed
            lastRefreshMs = System.currentTimeMillis()
            applyToPrograms(appCtx, todayFeed)
        } else {
            _feed.value = updatedWeekly.feedFor(today.toString())
                ?: updatedWeekly.days.maxByOrNull { it.key }?.value
        }
        Result.success(updatedWeekly)
    }

    /**
     * On-demand 14-day fallback: fetches [today-13 .. today-7] in parallel without
     * overwriting the rolling 7-day cache file.
     */
    suspend fun fetchPreviousWeek(ctx: Context): Result<Map<String, ScheduleFeed>> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(CAIRO_ZONE)
        val dates = (7..13).map { today.minusDays(it.toLong()) }
        val results = fetchDateRange(dates)
        val fetched = LinkedHashMap<String, ScheduleFeed>()
        var nonEmptyError: Throwable? = null
        var sawHttpSuccess = false
        for (date in dates) {
            val res = results[date] ?: continue
            val feed = res.getOrNull()
            if (feed != null) {
                fetched[feed.date] = feed
                sawHttpSuccess = true
            } else {
                val ex = res.exceptionOrNull()
                if (ex is EmptyScheduleException) {
                    sawHttpSuccess = true
                } else if (nonEmptyError == null && ex != null) {
                    nonEmptyError = ex
                }
            }
        }
        if (fetched.isEmpty() && !sawHttpSuccess && nonEmptyError != null) {
            Result.failure(nonEmptyError)
        } else {
            Result.success(fetched)
        }
    }

    internal fun missingDatesForWeek(
        existing: WeeklySchedule,
        today: LocalDate,
        force: Boolean = false,
        todayStale: Boolean = false,
    ): List<LocalDate> {
        val window = (0 until WEEK_WINDOW_DAYS).map { today.minusDays(it.toLong()) }
        if (force) return window
        return window.filter { d ->
            existing.feedFor(d.toString()) == null || (d == today && todayStale)
        }
    }

    internal suspend fun fetchDateRange(
        dates: List<LocalDate>,
        httpClient: OkHttpClient = client,
        url: String = SCHEDULE_URL,
        now: Instant = Instant.now(),
    ): Map<LocalDate, Result<ScheduleFeed>> = coroutineScope {
        dates.map { d ->
            async(Dispatchers.IO) {
                d to runCatching {
                    fetchFeed(date = d, httpClient = httpClient, url = url, now = now)
                }
            }
        }.awaitAll().toMap()
    }

    internal fun fetchFeed(
        date: LocalDate = LocalDate.now(CAIRO_ZONE),
        httpClient: OkHttpClient = client,
        url: String = SCHEDULE_URL,
        now: Instant = Instant.now(),
        requireExactDate: Boolean = true,
    ): ScheduleFeed {
        val payload = JSONObject().put("date", date.toString()).toString()
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("Origin", "https://misrquran.gov.eg")
            .header("Referer", "https://misrquran.gov.eg/")
            .header("User-Agent", "Mozilla/5.0 (compatible; RadioRecorder/1.0)")
            .build()
        val body = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            resp.body?.string() ?: error("Empty response")
        }
        val parsed = parseApiFeed(body, fallbackDate = date, now = now)
        if (parsed.programs.isEmpty()) throw EmptyScheduleException("Empty schedule")
        if (requireExactDate && parsed.date != date.toString()) {
            error("Schedule date mismatch: expected $date, got ${parsed.date}")
        }
        return parsed
    }

    internal fun mergeIntoWeekly(
        existing: WeeklySchedule?,
        incoming: List<ScheduleFeed>,
        today: LocalDate,
        windowDays: Int = WEEK_WINDOW_DAYS,
        now: Instant = Instant.now(),
    ): WeeklySchedule {
        val minDate = today.minusDays((windowDays - 1).toLong())
        val combined = LinkedHashMap<String, ScheduleFeed>()
        existing?.days?.forEach { (k, v) -> combined[k] = v }
        incoming.forEach { f ->
            if (f.date.isNotBlank()) combined[f.date] = f
        }
        val pruned = combined.entries
            .mapNotNull { (k, v) ->
                val d = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@mapNotNull null
                if (d.isBefore(minDate) || d.isAfter(today)) null else d to v
            }
            .sortedByDescending { it.first }
            .associateTo(LinkedHashMap()) { (d, v) -> d.toString() to v }
        return WeeklySchedule(days = pruned, updatedAt = now.toString())
    }

    private data class DayEntry(val date: LocalDate, val item: ScheduleItem)

    private class SlotCluster(
        val anchorMinutes: Int,
        val entries: MutableList<DayEntry>,
        val dates: MutableSet<LocalDate>,
    )

    /**
     * Aggregates multi-day schedules into [WeeklyProgramSlot] cards:
     * - Once-per-day titles collapse into a single slot ([WeeklyProgramSlot.singleDailySlot] = true)
     *   with combined observed weekdays and distinct airing times.
     * - Repeated-per-day titles (e.g. القرآن المجود, ابتهال) are clustered within ±90m
     *   without ever merging two airings from the same day.
     */
    fun aggregateWeeklySlots(
        feeds: Map<String, ScheduleFeed>,
        todayDate: LocalDate,
    ): List<WeeklyProgramSlot> {
        val entries = mutableListOf<DayEntry>()
        for ((dateKey, feed) in feeds) {
            val d = runCatching { LocalDate.parse(feed.date.ifBlank { dateKey }) }.getOrNull() ?: continue
            feed.programs.forEach { item -> entries.add(DayEntry(d, item)) }
        }
        if (entries.isEmpty()) return emptyList()

        // Link items missing radioProgrammeId to an unambiguous radioProgrammeId of the same normalized title.
        val uniqueRadioIdByNormTitle = entries
            .filter { it.item.radioProgrammeId.isNotEmpty() }
            .groupBy { Ar.normalizeSearch(it.item.title) }
            .mapNotNull { (norm, list) ->
                val ids = list.map { it.item.radioProgrammeId }.distinct()
                if (norm.isNotEmpty() && ids.size == 1) norm to ids.first() else null
            }
            .toMap()

        val grouped = entries.groupBy { entry ->
            val norm = Ar.normalizeSearch(entry.item.title)
            when {
                entry.item.radioProgrammeId.isNotEmpty() -> "rp:${entry.item.radioProgrammeId}"
                norm.isNotEmpty() && norm in uniqueRadioIdByNormTitle -> "rp:${uniqueRadioIdByNormTitle[norm]}"
                norm.isNotEmpty() -> "t:$norm"
                else -> "id:${entry.item.id}"
            }
        }

        val slots = mutableListOf<WeeklyProgramSlot>()
        for ((_, groupEntries) in grouped) {
            val maxPerDay = groupEntries.groupingBy { it.date }.eachCount().values.maxOrNull() ?: 0
            if (maxPerDay <= 1) {
                slots.add(buildWeeklySlot(groupEntries, todayDate, singleDailySlot = true))
            } else {
                val clusters = mutableListOf<SlotCluster>()
                val byDayDesc = groupEntries.groupBy { it.date }.toSortedMap(compareByDescending { it })
                for ((day, dayItems) in byDayDesc) {
                    val sortedDay = dayItems.sortedBy { it.item.startMinutes }
                    val pairs = mutableListOf<Triple<Int, Int, Int>>() // (itemIdx, clusterIdx, diff)
                    for (i in sortedDay.indices) {
                        val item = sortedDay[i].item
                        for (c in clusters.indices) {
                            val cluster = clusters[c]
                            if (day in cluster.dates) continue
                            val diff = circularMinuteDiff(cluster.anchorMinutes, item.startMinutes)
                            if (diff <= MAX_SLOT_DRIFT_MIN) {
                                pairs.add(Triple(i, c, diff))
                            }
                        }
                    }
                    pairs.sortBy { it.third }
                    val usedItems = HashSet<Int>()
                    val usedClusters = HashSet<Int>()
                    for ((i, c, _) in pairs) {
                        if (i in usedItems || c in usedClusters) continue
                        usedItems.add(i)
                        usedClusters.add(c)
                        clusters[c].entries.add(sortedDay[i])
                        clusters[c].dates.add(day)
                    }
                    for (i in sortedDay.indices) {
                        if (i in usedItems) continue
                        val entry = sortedDay[i]
                        clusters.add(
                            SlotCluster(
                                anchorMinutes = entry.item.startMinutes,
                                entries = mutableListOf(entry),
                                dates = mutableSetOf(day),
                            ),
                        )
                    }
                }
                clusters.forEach { cluster ->
                    slots.add(buildWeeklySlot(cluster.entries, todayDate, singleDailySlot = false))
                }
            }
        }

        return slots.sortedWith(compareBy<WeeklyProgramSlot>({ it.startMinutes }, { it.title }))
    }

    private fun buildWeeklySlot(
        entries: List<DayEntry>,
        todayDate: LocalDate,
        singleDailySlot: Boolean,
    ): WeeklyProgramSlot {
        val sorted = entries.sortedWith(
            compareByDescending<DayEntry> { it.date }.thenBy { it.item.startMinutes },
        )
        val rep = sorted.firstOrNull { it.date == todayDate } ?: sorted.first()
        val observedDays = sorted.fold(0) { acc, e -> acc or e.date.dayOfWeek.bit() }
        val repTime = rep.item.hour to rep.item.minute
        val distinctTimes = clusterDistinctTimes(
            orderedTimes = buildList {
                add(repTime)
                sorted.forEach { add(it.item.hour to it.item.minute) }
            },
        )
        val airings = sorted.map {
            SlotAiring(
                date = it.date.toString(),
                dayOfWeek = it.date.dayOfWeek,
                hour = it.item.hour,
                minute = it.item.minute,
                durationMin = it.item.durationMin,
            )
        }
        val radioId = rep.item.radioProgrammeId.ifEmpty {
            sorted.firstNotNullOfOrNull { it.item.radioProgrammeId.takeIf(String::isNotEmpty) }.orEmpty()
        }
        return WeeklyProgramSlot(
            scheduleId = rep.item.id,
            radioProgrammeId = radioId,
            title = rep.item.title,
            hour = rep.item.hour,
            minute = rep.item.minute,
            durationMin = rep.item.durationMin,
            observedDays = observedDays,
            singleDailySlot = singleDailySlot,
            distinctTimes = distinctTimes,
            airings = airings,
            airsToday = sorted.any { it.date == todayDate },
        )
    }

    /**
     * Collapses airing times within [maxJitterMin] minutes (circular) into one representative per cluster,
     * keeping the first-seen representative (seeded with the slot's primary time) and returning sorted times.
     */
    internal fun clusterDistinctTimes(
        orderedTimes: List<Pair<Int, Int>>,
        maxJitterMin: Int = 10,
    ): List<Pair<Int, Int>> {
        val clusters = mutableListOf<Pair<Int, Int>>()
        for (time in orderedTimes) {
            val candidateMin = time.first * 60 + time.second
            if (clusters.none { (h, m) -> circularMinuteDiff(h * 60 + m, candidateMin) <= maxJitterMin }) {
                clusters.add(time)
            }
        }
        return clusters.sortedBy { it.first * 60 + it.second }
    }

    private fun applyToPrograms(ctx: Context, feed: ScheduleFeed) {
        computeProgramUpdates(Repo.programs.value, feed).forEach { updated ->
            val saved = Repo.upsert(updated)
            Scheduler.schedule(ctx, saved, catchUp = true)
        }
    }

    /**
     * Returns updated copies for synced programs based on [feed]:
     * - Matches by [Program.radioProgrammeId] first, then [Program.scheduleId] / Arabic-normalized title.
     * - Locks [Program.awaitingSchedule] programs onto their time/duration/slot the first day they appear.
     * - Follows ±90m shifts for all synced programs, and >90m shifts when [Program.singleDailySlot] is true
     *   and only a single candidate airs on [feed.date].
     * - Sets [Program.confirmedDate] and expands [Program.observedDays] on match; sets [Program.skippedDate]
     *   when absent on [feed.date].
     */
    internal fun computeProgramUpdates(programs: List<Program>, feed: ScheduleFeed): List<Program> {
        val feedDate = runCatching { LocalDate.parse(feed.date) }.getOrNull()
        return programs.mapNotNull { p ->
            if (!p.isSynced) return@mapNotNull null

            val candidates = findCandidates(p, feed.programs)

            if (p.awaitingSchedule) {
                val best = candidates.firstOrNull() ?: return@mapNotNull null
                val newObserved = if (p.observedDays != 0 && feedDate != null) {
                    p.observedDays or feedDate.dayOfWeek.bit()
                } else {
                    p.observedDays
                }
                return@mapNotNull p.copy(
                    hour = best.hour,
                    minute = best.minute,
                    durationMin = best.durationMin,
                    scheduleId = best.id,
                    radioProgrammeId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId },
                    slotMinutes = best.startMinutes,
                    singleDailySlot = candidates.size == 1,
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
                val newObserved = if (p.observedDays != 0 && feedDate != null) {
                    p.observedDays or feedDate.dayOfWeek.bit()
                } else {
                    p.observedDays
                }
                val newRadioId = best.radioProgrammeId.ifEmpty { p.radioProgrammeId }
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
                )
                if (updated != p) updated else null
            }
        }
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

    /** Finds an already-saved program representing the same title/ID and time slot. */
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
            if (p.awaitingSchedule) return@firstOrNull true
            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            circularMinuteDiff(anchor, item.startMinutes) <= maxDriftMin
        }
    }

    /** Finds an already-saved program representing the same weekly slot. */
    fun findMatchingProgram(
        programs: List<Program>,
        slot: WeeklyProgramSlot,
        maxDriftMin: Int = 60,
    ): Program? {
        val normSlot = Ar.normalizeSearch(slot.title)
        return programs.firstOrNull { p ->
            val sameShow =
                (p.radioProgrammeId.isNotEmpty() && slot.radioProgrammeId.isNotEmpty() && p.radioProgrammeId == slot.radioProgrammeId) ||
                    (p.scheduleId.isNotEmpty() && p.scheduleId == slot.scheduleId) ||
                    (normSlot.isNotEmpty() && Ar.normalizeSearch(p.name) == normSlot)
            if (!sameShow) return@firstOrNull false
            if (p.awaitingSchedule || slot.singleDailySlot) return@firstOrNull true
            val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
            slot.distinctTimes.any { (h, m) -> circularMinuteDiff(anchor, h * 60 + m) <= maxDriftMin } ||
                circularMinuteDiff(anchor, slot.startMinutes) <= maxDriftMin
        }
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
                val rawDay = if (o.isNull("day")) "" else o.optString("day", "").trim()
                if (rawDay.length >= 10 && rawDay[4] == '-' && rawDay[7] == '-') {
                    apiDate = rawDay.substring(0, 10)
                }
            }

            val title = (if (o.isNull("title")) "" else o.optString("title", ""))
                .trim()
                .replace(WHITESPACE_RE, " ")
            if (title.isEmpty() || title in IGNORED_TITLES) continue

            val startMin = parseApiTimeMinutes(o.optString("fromTime", "")) ?: continue
            val endMin = parseApiTimeMinutes(o.optString("toTime", "")) ?: continue
            val dur = ((endMin - startMin + 1440) % 1440).let { if (it <= 0) 1 else it }

            val radioProgrammeId = if (o.isNull("radioProgrammeId")) {
                ""
            } else {
                o.optString("radioProgrammeId", "").trim()
                    .takeUnless { it.equals("null", ignoreCase = true) }
                    .orEmpty()
            }

            val id = makeProgramId(title)
            if (!seen.add("${id}_$startMin")) continue

            items.add(
                ScheduleItem(
                    id = id,
                    title = title,
                    hour = startMin / 60,
                    minute = startMin % 60,
                    durationMin = dur,
                    radioProgrammeId = radioProgrammeId,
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

    internal fun serializeFeed(feed: ScheduleFeed): String = feedToJson(feed).toString()

    internal fun parseCachedFeed(raw: String): ScheduleFeed = feedFromJson(JSONObject(raw))

    internal fun serializeWeekly(weekly: WeeklySchedule): String {
        val daysArr = JSONArray()
        weekly.days.entries
            .sortedByDescending { it.key }
            .forEach { (_, feed) -> daysArr.put(feedToJson(feed)) }
        return JSONObject()
            .put("updatedAt", weekly.updatedAt)
            .put("days", daysArr)
            .toString()
    }

    internal fun parseCachedWeekly(raw: String): WeeklySchedule {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("days") ?: JSONArray()
        val map = LinkedHashMap<String, ScheduleFeed>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val feed = feedFromJson(o)
            if (feed.date.isNotBlank()) {
                map[feed.date] = feed
            }
        }
        return WeeklySchedule(
            days = map,
            updatedAt = root.optString("updatedAt", ""),
        )
    }

    private fun feedToJson(feed: ScheduleFeed): JSONObject {
        val arr = JSONArray()
        feed.programs.forEach { item ->
            val obj = JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("start", String.format(Locale.US, "%02d:%02d", item.hour, item.minute))
                .put("durationMinutes", item.durationMin)
            if (item.radioProgrammeId.isNotEmpty()) {
                obj.put("radioProgrammeId", item.radioProgrammeId)
            }
            arr.put(obj)
        }
        return JSONObject()
            .put("date", feed.date)
            .put("updatedAt", feed.updatedAt)
            .put("programs", arr)
    }

    private fun feedFromJson(root: JSONObject): ScheduleFeed {
        val arr = root.optJSONArray("programs") ?: JSONArray()
        val list = mutableListOf<ScheduleItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val parts = o.optString("start", "").split(":")
            if (parts.size != 2) continue
            val h = parts[0].toIntOrNull() ?: continue
            val m = parts[1].toIntOrNull() ?: continue
            if (h !in 0..23 || m !in 0..59) continue
            val dur = o.optInt("durationMinutes", 15).coerceAtLeast(1)
            val title = o.optString("title", "")
            if (title.isEmpty()) continue
            list.add(
                ScheduleItem(
                    id = o.optString("id", ""),
                    title = title,
                    hour = h,
                    minute = m,
                    durationMin = dur,
                    radioProgrammeId = o.optString("radioProgrammeId", ""),
                ),
            )
        }
        return ScheduleFeed(
            date = root.optString("date", ""),
            updatedAt = root.optString("updatedAt", ""),
            programs = list,
        )
    }

    private fun saveWeeklyCache(ctx: Context, raw: String) {
        val f = AtomicFile(File(ctx.filesDir, WEEKLY_CACHE_FILE))
        val out = f.startWrite()
        try {
            out.write(raw.toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }
}
