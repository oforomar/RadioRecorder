package com.oforomar.radiorecorder.ui.screens.recordings

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode

@Immutable
data class RecordingsPlaybackState(
    val currentUri: String? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val speed: Float = 1f,
)

@Immutable
data class RecordingsUiState(
    val title: String = "التسجيلات",
    val locationBanner: String? = null,
    val folderOk: Boolean = true,
    val localRecordings: List<Recording> = emptyList(),
    val pendingRemote: List<ServerEpisode> = emptyList(),
    val loadingRemote: Boolean = false,
    val downloadingEpisodeId: String? = null,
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
