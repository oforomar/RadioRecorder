package com.oforomar.radiorecorder.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * All app state lives here: programs and recordings as small JSON files,
 * settings in SharedPreferences. A handful of programs never needs a database.
 */
object Repo {
    const val DEFAULT_SERVER_URL = "https://radio.omarhomelab.uk"
    private const val MAX_RECORDINGS = 1000
    private const val MAX_DISMISSED = 500

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val lock = Any()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "repo-io").apply { isDaemon = true } }
    private var nextIdValue: Long = 1L

    private val _programs = MutableStateFlow<List<Program>>(emptyList())
    val programs: StateFlow<List<Program>> = _programs

    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> = _recordings

    fun init(context: Context) = synchronized(lock) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        nextIdValue = prefs.getLong("next_id", 1L)
        _programs.value = readArray("programs.json").map { Program.fromJson(it) }
            .sortedWith(compareBy({ it.awaitingSchedule }, { it.hour }, { it.minute }))
        _recordings.value = readArray("recordings.json").map { Recording.fromJson(it) }
            .sortedByDescending { it.startedAt }
    }

    /** Runs a quick storage/SAF maintenance task off the main thread in FIFO order. */
    internal fun runIo(task: () -> Unit) {
        io.execute(task)
    }

    // ---------- programs ----------

    fun program(id: Long): Program? = _programs.value.firstOrNull { it.id == id }

    fun upsert(p: Program): Program = synchronized(lock) {
        val saved = if (p.id == 0L) p.copy(id = newId()) else p
        val list = _programs.value.filterNot { it.id == saved.id } + saved
        _programs.value = list.sortedWith(compareBy({ it.awaitingSchedule }, { it.hour }, { it.minute }))
        writeArray("programs.json", _programs.value.map { it.toJson() })
        saved
    }

    fun deleteProgram(id: Long) = synchronized(lock) {
        _programs.value = _programs.value.filterNot { it.id == id }
        writeArray("programs.json", _programs.value.map { it.toJson() })
    }

    // ---------- recordings ----------

    fun addRecording(r: Recording) = synchronized(lock) {
        _recordings.value = (listOf(r) + _recordings.value.filterNot { it.id == r.id })
            .sortedByDescending { it.startedAt }
            .take(MAX_RECORDINGS)
        writeArray("recordings.json", _recordings.value.map { it.toJson() })
    }

    fun deleteRecording(id: Long) = synchronized(lock) {
        _recordings.value = _recordings.value.filterNot { it.id == id }
        writeArray("recordings.json", _recordings.value.map { it.toJson() })
    }

    // ---------- dismissed remote episodes (deleted by user; don't auto-re-download) ----------

    fun dismissedRemotes(): Set<String> = synchronized(lock) {
        val raw = prefs.getString("dismissed_remotes", "[]") ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapTo(LinkedHashSet()) { arr.getString(it) }
        }.getOrDefault(emptySet())
    }

    fun dismissRemote(remoteId: String) = synchronized(lock) {
        if (remoteId.isBlank()) return
        val list = dismissedRemotes().filterNot { it == remoteId } + remoteId
        val trimmed = list.takeLast(MAX_DISMISSED)
        prefs.edit().putString("dismissed_remotes", JSONArray(trimmed).toString()).apply()
    }

    fun undismissRemote(remoteId: String) = synchronized(lock) {
        if (remoteId.isBlank()) return
        val kept = dismissedRemotes().filterNot { it == remoteId }
        prefs.edit().putString("dismissed_remotes", JSONArray(kept).toString()).apply()
    }

    // ---------- settings ----------

    var serverUrl: String
        get() = prefs.getString("server_url", null)?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            ?: DEFAULT_SERVER_URL
        set(v) = prefs.edit().putString("server_url", v.trim().trimEnd('/')).apply()

    var apiToken: String
        get() = prefs.getString("api_token", "")?.trim().orEmpty()
        set(v) = prefs.edit().putString("api_token", v.trim()).apply()

    var wifiOnlySync: Boolean
        get() = prefs.getBoolean("wifi_only_sync", true)
        set(v) = prefs.edit().putBoolean("wifi_only_sync", v).apply()

    var lastSyncAt: Long
        get() = prefs.getLong("last_sync_at", 0L)
        set(v) = prefs.edit().putLong("last_sync_at", v).apply()

    /** Extra minutes included before the program's start when slicing on the server. */
    var leadMin: Int
        get() = prefs.getInt("lead_min", 1)
        set(v) = prefs.edit().putInt("lead_min", v).apply()

    /** Extra minutes included after the program's end when slicing on the server. */
    var trailMin: Int
        get() = prefs.getInt("trail_min", 2)
        set(v) = prefs.edit().putInt("trail_min", v).apply()

    fun newId(): Long = synchronized(lock) {
        val next = nextIdValue
        nextIdValue = next + 1
        prefs.edit().putLong("next_id", nextIdValue).apply()
        next
    }

    // ---------- files ----------

    private fun readArray(name: String): List<JSONObject> = runCatching {
        val f = AtomicFile(File(app.filesDir, name))
        if (!f.baseFile.exists()) return emptyList()
        val arr = JSONArray(String(f.readFully(), Charsets.UTF_8))
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }.getOrDefault(emptyList())

    private fun writeArray(name: String, items: List<JSONObject>) {
        val bytes = JSONArray(items).toString().toByteArray(Charsets.UTF_8)
        io.execute {
            val f = AtomicFile(File(app.filesDir, name))
            val out = f.startWrite()
            try {
                out.write(bytes)
                f.finishWrite(out)
            } catch (e: Exception) {
                f.failWrite(out)
            }
        }
    }
}
