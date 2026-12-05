package com.oforomar.radiorecorder.ui.screens.editor

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import java.time.DayOfWeek

internal val SampleEditorContentState = EditorUiState(
    isNew = false,
    name = "قرآن الفجر",
    hour = 5,
    minute = 15,
    durationMin = 45,
    days = DayOfWeek.FRIDAY.bit() or DayOfWeek.MONDAY.bit() or DayOfWeek.THURSDAY.bit(),
    specificDays = true,
    folderUri = "",
    folderLabel = "الموسيقى › إذاعة القرآن › قرآن الفجر",
    folderOk = true,
)

@Composable
private fun PreviewEditorHost(state: EditorUiState) {
    EditorScreen(
        state = state,
        onBack = {},
        onNameChange = {},
        onOpenTimePicker = {},
        onDismissTimePicker = {},
        onConfirmTime = { _, _ -> },
        onDecreaseDuration = {},
        onIncreaseDuration = {},
        onSelectDuration = {},
        onSelectAllDays = {},
        onSelectSpecificDays = {},
        onToggleDay = {},
        onPickFolder = {},
        onResetFolder = {},
        onSave = {},
    )
}

@Preview(name = "Editor Content — Light", showBackground = true, widthDp = 412, heightDp = 980)
@Composable
fun EditorContentLightPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewEditorHost(SampleEditorContentState) }
}

@Preview(
    name = "Editor Content — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 980,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun EditorContentDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { PreviewEditorHost(SampleEditorContentState) }
}

@Preview(name = "Editor Content — 1.3x", showBackground = true, widthDp = 412, heightDp = 1220, fontScale = 1.3f)
@Composable
fun EditorContentLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewEditorHost(SampleEditorContentState) }
}

@Preview(name = "Editor Error — Light", showBackground = true, widthDp = 412, heightDp = 980)
@Composable
fun EditorErrorLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewEditorHost(
            EditorUiState(
                isNew = true,
                name = "",
                specificDays = true,
                days = 0,
                nameError = true,
                daysError = true,
                folderLabel = "الموسيقى › إذاعة القرآن › اسم البرنامج",
            ),
        )
    }
}

@Preview(name = "Editor Awaiting — Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
fun EditorAwaitingLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewEditorHost(
            EditorUiState(
                isNew = false,
                name = "خواطر الشيخ الشعراوي",
                awaitingSchedule = true,
                folderLabel = "الموسيقى › إذاعة القرآن › خواطر الشيخ الشعراوي",
            ),
        )
    }
}
