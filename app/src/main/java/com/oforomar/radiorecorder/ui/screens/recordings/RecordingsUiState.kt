package com.oforomar.radiorecorder.ui.screens.recordings

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.util.Ar
import java.util.Locale

@Immutable
data class RecordingsPlaybackState(
    val currentUri: String? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val speed: Float = 1f,
)

@Immutable
data class EpisodeDownloadUi(
    val progressFraction: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val queued: Boolean = false,
)

@Immutable
data class RecordingsUiState(
    val title: String = "التسجيلات",
    val locationBanner: String? = null,
    val folderOk: Boolean = true,
    val localRecordings: List<Recording> = emptyList(),
    val pendingRemote: List<ServerEpisode> = emptyList(),
    val loadingRemote: Boolean = false,
    val downloads: Map<String, EpisodeDownloadUi> = emptyMap(),
    val remoteError: String? = null,
    val playback: RecordingsPlaybackState = RecordingsPlaybackState(),
) {
    val activeRecording: Recording?
        get() = playback.currentUri?.takeIf { it.isNotEmpty() }?.let { uri ->
            localRecordings.firstOrNull { it.uri == uri }
        }

    val isInitialLoading: Boolean
        get() = loadingRemote && localRecordings.isEmpty() && pendingRemote.isEmpty()

    val isFullError: Boolean
        get() = !loadingRemote && localRecordings.isEmpty() && pendingRemote.isEmpty() && !remoteError.isNullOrBlank()

    val isEmpty: Boolean
        get() = !loadingRemote && localRecordings.isEmpty() && pendingRemote.isEmpty() && remoteError.isNullOrBlank()
}

internal fun formatEpisodeDownloadLabel(state: EpisodeDownloadUi): String = when {
    state.queued -> "في قائمة الانتظار…"
    state.totalBytes > 0L -> {
        val pct = ((state.downloadedBytes * 100L) / state.totalBytes).toInt().coerceIn(0, 100)
        val dlMb = Ar.digits(String.format(Locale.US, "%.1f", state.downloadedBytes / 1_048_576.0))
        val totMb = Ar.digits(String.format(Locale.US, "%.1f", state.totalBytes / 1_048_576.0))
        "جارٍ التحميل · ${Ar.num(pct)}٪ ($dlMb / $totMb م.ب)"
    }
    state.downloadedBytes > 0L -> "جارٍ التحميل · ${Ar.size(state.downloadedBytes)}"
    else -> "جارٍ بدء التحميل…"
}
