package com.oforomar.radiorecorder.ui.screens.editor

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.ALL_DAYS

@Immutable
data class EditorUiState(
    val isLoading: Boolean = false,
    val isNew: Boolean = true,
    val name: String = "",
    val hour: Int = 21,
    val minute: Int = 0,
    val durationMin: Int = 60,
    val days: Int = ALL_DAYS,
    val specificDays: Boolean = false,
    val folderUri: String = "",
    val folderLabel: String = "",
    val folderOk: Boolean = true,
    val awaitingSchedule: Boolean = false,
    val nameError: Boolean = false,
    val daysError: Boolean = false,
    val showTimePicker: Boolean = false,
)
