package com.oforomar.radiorecorder.ui.screens.recordings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme

private val SampleRec1 = Recording(
    id = 1L,
    programId = 1L,
    programName = "قرآن الفجر",
    uri = "content://media/external/audio/1",
    fileName = "2026-12-04.mp3",
    startedAt = 1796354100_000L,
    endedAt = 1796356800_000L,
    bytes = 18L * 1024 * 1024,
    gapSec = 0,
    status = RecStatus.OK,
    remoteId = "ep_1",
)

private val SampleRec2 = Recording(
    id = 2L,
    programId = 1L,
    programName = "قرآن الفجر",
    uri = "content://media/external/audio/2",
    fileName = "2026-12-03.mp3",
    startedAt = 1796267700_000L,
    endedAt = 1796270400_000L,
    bytes = 17L * 1024 * 1024,
    gapSec = 120,
    status = RecStatus.PARTIAL,
    remoteId = "ep_2",
)

private val SampleRemoteEp = ServerEpisode(
    episodeId = "ep_3",
    scheduleId = "prog_fajr",
    title = "قرآن الفجر",
    airDate = "2026-12-02",
    hour = 5,
    minute = 15,
    durationMin = 45,
    startEpochMs = 1796181300_000L,
    endEpochMs = 1796184000_000L,
    bytes = 18L * 1024 * 1024,
    gapSec = 0,
    status = RecStatus.OK,
)

internal val SampleRecordingsContentState = RecordingsUiState(
    title = "قرآن الفجر",
    locationBanner = "تُحفظ في: الموسيقى › إذاعة القرآن › قرآن الفجر",
    folderOk = true,
    localRecordings = listOf(SampleRec1, SampleRec2),
    pendingRemote = listOf(SampleRemoteEp),
    playback = RecordingsPlaybackState(
        currentUri = SampleRec1.uri,
        playing = true,
        positionMs = 845_000,
        durationMs = 2_700_000,
        speed = 1.25f,
    ),
)

@Composable
private fun PreviewRecordingsHost(state: RecordingsUiState) {
    RecordingsScreen(
        state = state,
        onBack = {},
        onRefresh = {},
        onPlayToggle = {},
        onShare = {},
        onDeleteRequest = {},
        onDownloadRemote = {},
        onSeekTo = {},
        onSkipBy = {},
        onCycleSpeed = {},
        onClosePlayer = {},
    )
}

@Preview(name = "Recordings Content — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun RecordingsContentLightPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewRecordingsHost(SampleRecordingsContentState) }
}

@Preview(
    name = "Recordings Content — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun RecordingsContentDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { PreviewRecordingsHost(SampleRecordingsContentState) }
}

@Preview(name = "Recordings Content — 1.3x", showBackground = true, widthDp = 412, heightDp = 1080, fontScale = 1.3f)
@Composable
fun RecordingsContentLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewRecordingsHost(SampleRecordingsContentState) }
}

@Preview(name = "Recordings Empty — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun RecordingsEmptyLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewRecordingsHost(
            RecordingsUiState(
                title = "بريد الإسلام",
                locationBanner = "تُحفظ في: الموسيقى › إذاعة القرآن › بريد الإسلام",
            ),
        )
    }
}

@Preview(name = "Recordings Loading — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun RecordingsLoadingLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewRecordingsHost(RecordingsUiState(title = "بريد الإسلام", loadingRemote = true))
    }
}

@Preview(
    name = "Recordings Error — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 892,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun RecordingsErrorDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        PreviewRecordingsHost(
            RecordingsUiState(
                title = "بريد الإسلام",
                remoteError = "تعذّر الوصول إلى الخادم — تحقّق من الاتصال بالإنترنت.",
            ),
        )
    }
}
