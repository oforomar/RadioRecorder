package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.ClipStatus
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.model.ServerStatus
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * HTTP client for the RadioRecorder server (radio.omarhomelab.uk).
 * Every method accepts injectable [httpClient], [baseUrl], and [apiToken] so it is
 * directly testable on the JVM with MockWebServer.
 */
object ServerClient {

    class ServerException(val code: Int, message: String) : IOException(message)

    data class DownloadResult(
        val bytes: Long,
        val status: RecStatus,
        val gapSec: Int,
    )

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun fetchStatus(
        httpClient: OkHttpClient = apiClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): ServerStatus {
        val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/status")
            .build()
        val body = executeGetString(httpClient, url.toString(), apiToken)
        return parseStatus(body)
    }

    fun fetchSchedule(
        date: String? = null,
        httpClient: OkHttpClient = apiClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): ScheduleFeed {
        val builder = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/schedule")
        if (!date.isNullOrBlank()) builder.addQueryParameter("date", date)
        val body = executeGetString(httpClient, builder.build().toString(), apiToken)
        return parseSchedule(body)
    }

    fun fetchEpisodes(
        scheduleId: String,
        title: String,
        slotMinutes: Int,
        days: Int = 30,
        leadMin: Int = 1,
        trailMin: Int = 2,
        radioProgrammeId: String = "",
        singleDailySlot: Boolean = false,
        httpClient: OkHttpClient = apiClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): List<ServerEpisode> {
        val builder = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/episodes")
            .addQueryParameter("days", days.toString())
            .addQueryParameter("leadMin", leadMin.toString())
            .addQueryParameter("trailMin", trailMin.toString())
        if (radioProgrammeId.isNotBlank()) builder.addQueryParameter("radioProgrammeId", radioProgrammeId)
        if (scheduleId.isNotBlank()) builder.addQueryParameter("scheduleId", scheduleId)
        if (title.isNotBlank()) builder.addQueryParameter("title", title)
        if (slotMinutes >= 0) builder.addQueryParameter("slotMinutes", slotMinutes.toString())
        if (singleDailySlot) builder.addQueryParameter("singleDailySlot", "true")
        val body = executeGetString(httpClient, builder.build().toString(), apiToken)
        return parseEpisodes(body)
    }

    fun fetchClipStatus(
        fromMs: Long,
        toMs: Long,
        httpClient: OkHttpClient = apiClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): ClipStatus {
        val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/clip/status")
            .addQueryParameter("from", fromMs.toString())
            .addQueryParameter("to", toMs.toString())
            .build()
        val body = executeGetString(httpClient, url.toString(), apiToken)
        return parseClipStatus(body)
    }

    fun downloadEpisode(
        episodeId: String,
        leadMin: Int,
        trailMin: Int,
        output: OutputStream,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        onCallCreated: (Call) -> Unit = {},
        httpClient: OkHttpClient = downloadClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): DownloadResult {
        val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/episodes")
            .addPathSegment("$episodeId.mp3")
            .addQueryParameter("leadMin", leadMin.toString())
            .addQueryParameter("trailMin", trailMin.toString())
            .build()
        return executeDownload(httpClient, url.toString(), apiToken, output, onProgress, onCallCreated)
    }

    fun downloadClip(
        fromMs: Long,
        toMs: Long,
        title: String,
        airDate: String,
        output: OutputStream,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        onCallCreated: (Call) -> Unit = {},
        httpClient: OkHttpClient = downloadClient,
        baseUrl: String = Repo.serverUrl,
        apiToken: String = Repo.apiToken,
    ): DownloadResult {
        val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments("api/clip")
            .addQueryParameter("from", fromMs.toString())
            .addQueryParameter("to", toMs.toString())
            .addQueryParameter("title", title)
            .addQueryParameter("airDate", airDate)
            .build()
        return executeDownload(httpClient, url.toString(), apiToken, output, onProgress, onCallCreated)
    }

    fun describeError(e: Throwable): String = when (e) {
        is ServerException -> when (e.code) {
            401, 403 -> "رمز الخادم غير صحيح — راجع الرمز في الإعدادات."
            404 -> "التسجيل غير متاح في أرشيف الخادم."
            else -> "خطأ من الخادم (HTTP ${e.code})."
        }
        is UnknownHostException -> "لا يوجد اتصال بالإنترنت أو تعذّر الوصول للخادم."
        is SocketTimeoutException -> "انتهت مهلة الاتصال بالخادم."
        is SSLException -> "تعذّر الاتصال الآمن بالخادم."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "تعذّر الاتصال بالخادم."
    }

    private fun buildRequest(url: String, apiToken: String): Request {
        val b = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "RadioRecorder/2.0 (Android)")
        if (apiToken.isNotBlank()) {
            b.header("Authorization", "Bearer $apiToken")
        }
        return b.build()
    }

    private fun executeGetString(httpClient: OkHttpClient, url: String, apiToken: String): String {
        val req = buildRequest(url, apiToken)
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ServerException(resp.code, "HTTP ${resp.code}")
            }
            return resp.body?.string() ?: throw IOException("Empty response")
        }
    }

    private fun executeDownload(
        httpClient: OkHttpClient,
        url: String,
        apiToken: String,
        output: OutputStream,
        onProgress: (Long, Long) -> Unit,
        onCallCreated: (Call) -> Unit,
    ): DownloadResult {
        val req = buildRequest(url, apiToken).newBuilder()
            .header("Accept", "audio/mpeg")
            .header("Accept-Encoding", "identity")
            .build()
        val call = httpClient.newCall(req)
        onCallCreated(call)
        call.execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ServerException(resp.code, "HTTP ${resp.code}")
            }
            val body = resp.body ?: throw IOException("Empty response body")
            val total = body.contentLength()
            val status = parseRecStatus(resp.header("X-Recording-Status"))
            val gapSec = resp.header("X-Recording-Gap-Sec")?.toIntOrNull() ?: 0
            val buf = ByteArray(64 * 1024)
            var downloaded = 0L
            onProgress(0L, total)
            body.byteStream().use { input ->
                while (true) {
                    if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                        throw IOException("Canceled")
                    }
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    output.write(buf, 0, n)
                    downloaded += n
                    onProgress(downloaded, total)
                }
            }
            output.flush()
            return DownloadResult(bytes = downloaded, status = status, gapSec = gapSec)
        }
    }

    internal fun parseStatus(raw: String): ServerStatus {
        val o = JSONObject(raw)
        return ServerStatus(
            connected = o.optBoolean("connected", false),
            lastByteAt = o.optString("lastByteAt", ""),
            archiveDays = o.optInt("archiveDays", 0),
            availableDates = jsonStringList(o.optJSONArray("availableDates")),
            freeDiskBytes = o.optLong("freeDiskBytes", 0L),
            lastError = o.optString("lastError", ""),
        )
    }

    internal fun parseSchedule(raw: String): ScheduleFeed {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("programs") ?: JSONArray()
        val items = mutableListOf<ScheduleItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val hour = o.optInt("hour", -1)
            val minute = o.optInt("minute", -1)
            if (hour !in 0..23 || minute !in 0..59) continue
            items.add(
                ScheduleItem(
                    id = o.optString("id", ""),
                    title = o.optString("title", ""),
                    hour = hour,
                    minute = minute,
                    durationMin = o.optInt("durationMin", 15).coerceAtLeast(1),
                    episodeId = o.optString("episodeId", ""),
                    airDate = o.optString("airDate", root.optString("date", "")),
                    startEpochMs = o.optLong("startEpochMs", 0L),
                    endEpochMs = o.optLong("endEpochMs", 0L),
                    available = o.optBoolean("available", false),
                    status = o.optString("status", ""),
                    bytes = o.optLong("bytes", 0L),
                    gapSec = o.optInt("gapSec", 0),
                    radioProgrammeId = cleanOptionalId(o, "radioProgrammeId"),
                    observedDays = o.optInt("observedDays", 0),
                    singleDailySlot = o.optBoolean("singleDailySlot", false),
                    distinctTimes = parseDistinctTimes(o.optJSONArray("distinctTimes")),
                    airsToday = o.optBoolean("airsToday", true),
                ),
            )
        }
        items.sortWith(compareBy<ScheduleItem>({ it.startMinutes }, { it.title }))
        return ScheduleFeed(
            date = root.optString("date", ""),
            updatedAt = root.optString("updatedAt", ""),
            programs = items,
            availableDates = jsonStringList(root.optJSONArray("availableDates")),
            hasToday = root.optBoolean("hasToday", true),
            todayDate = root.optString("todayDate", ""),
        )
    }

    internal fun parseEpisodes(raw: String): List<ServerEpisode> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("episodes") ?: JSONArray()
        val list = mutableListOf<ServerEpisode>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val epId = o.optString("episodeId", "")
            if (epId.isBlank()) continue
            list.add(
                ServerEpisode(
                    episodeId = epId,
                    scheduleId = o.optString("id", ""),
                    title = o.optString("title", ""),
                    airDate = o.optString("airDate", ""),
                    hour = o.optInt("hour", 0),
                    minute = o.optInt("minute", 0),
                    durationMin = o.optInt("durationMin", 15).coerceAtLeast(1),
                    startEpochMs = o.optLong("startEpochMs", 0L),
                    endEpochMs = o.optLong("endEpochMs", 0L),
                    bytes = o.optLong("bytes", 0L),
                    gapSec = o.optInt("gapSec", 0),
                    status = parseRecStatus(o.optString("status", "OK")),
                    radioProgrammeId = cleanOptionalId(o, "radioProgrammeId"),
                    singleDailySlot = o.optBoolean("singleDailySlot", false),
                ),
            )
        }
        return list
    }

    internal fun parseClipStatus(raw: String): ClipStatus {
        val o = JSONObject(raw)
        return ClipStatus(
            available = o.optBoolean("available", false),
            status = parseRecStatus(o.optString("status", "OK")),
            bytes = o.optLong("bytes", 0L),
            gapSec = o.optInt("gapSec", 0),
        )
    }

    private fun cleanOptionalId(o: JSONObject, key: String): String {
        if (o.isNull(key)) return ""
        return o.optString(key, "").trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
    }

    private fun parseDistinctTimes(arr: JSONArray?): List<Pair<Int, Int>> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Pair<Int, Int>>()
        for (i in 0 until arr.length()) {
            val raw = arr.optString(i, "")
            val parts = raw.split(":")
            if (parts.size != 2) continue
            val h = parts[0].toIntOrNull() ?: continue
            val m = parts[1].toIntOrNull() ?: continue
            if (h in 0..23 && m in 0..59) out.add(h to m)
        }
        return out
    }

    private fun parseRecStatus(raw: String?): RecStatus = when (raw?.uppercase()) {
        "PARTIAL" -> RecStatus.PARTIAL
        "STOPPED" -> RecStatus.STOPPED
        "FAILED" -> RecStatus.FAILED
        else -> RecStatus.OK
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }
}
