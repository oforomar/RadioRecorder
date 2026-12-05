package com.oforomar.radiorecorder.ui.screens.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.record.Folders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek

sealed interface EditorEvent {
    data class Toast(val message: String) : EditorEvent
    data object Saved : EditorEvent
}

/**
 * Owns form state, SAF folder validation, and save side-effects for [EditorScreen].
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private var boundKey: String? = null
    private var existingProgram: Program? = null
    private var timeEdited = false

    private val _uiState = MutableStateFlow(EditorUiState(isLoading = true))
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<EditorEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<EditorEvent> = _events.asSharedFlow()

    fun bind(programId: Long?) {
        val key = programId?.toString() ?: "new"
        if (boundKey == key) return
        boundKey = key
        timeEdited = false

        val existing = programId?.let { Repo.program(it) }
        existingProgram = existing

        val initialName = existing?.name.orEmpty()
        val initialFolder = existing?.folderUri.orEmpty()
        _uiState.value = EditorUiState(
            isLoading = false,
            isNew = existing == null,
            name = initialName,
            hour = existing?.hour ?: 21,
            minute = existing?.minute ?: 0,
            durationMin = existing?.durationMin ?: 60,
            days = existing?.days ?: ALL_DAYS,
            specificDays = existing != null && existing.days != ALL_DAYS,
            folderUri = initialFolder,
            folderLabel = Folders.labelFor(initialName.ifBlank { "اسم البرنامج" }, initialFolder),
            folderOk = true,
        )
        checkFolder(initialFolder)
    }

    fun onNameChange(value: String) {
        _uiState.update { st ->
            st.copy(
                name = value,
                nameError = false,
                folderLabel = Folders.labelFor(value.ifBlank { "اسم البرنامج" }, st.folderUri),
            )
        }
    }

    fun onOpenTimePicker() {
        _uiState.update { it.copy(showTimePicker = true) }
    }

    fun onDismissTimePicker() {
        _uiState.update { it.copy(showTimePicker = false) }
    }

    fun onConfirmTime(hour: Int, minute: Int) {
        timeEdited = true
        _uiState.update { it.copy(hour = hour, minute = minute, showTimePicker = false) }
    }

    fun onDecreaseDuration() {
        _uiState.update { it.copy(durationMin = (it.durationMin - 5).coerceAtLeast(5)) }
    }

    fun onIncreaseDuration() {
        _uiState.update { it.copy(durationMin = (it.durationMin + 5).coerceAtMost(600)) }
    }

    fun onSelectDuration(minutes: Int) {
        _uiState.update { it.copy(durationMin = minutes.coerceIn(5, 600)) }
    }

    fun onSelectAllDays() {
        _uiState.update { it.copy(specificDays = false, daysError = false) }
    }

    fun onSelectSpecificDays() {
        _uiState.update { st ->
            st.copy(
                specificDays = true,
                days = if (st.days == ALL_DAYS) 0 else st.days,
            )
        }
    }

    fun onToggleDay(day: DayOfWeek) {
        _uiState.update { st ->
            val updated = st.days xor day.bit()
            st.copy(days = updated, daysError = if (updated != 0) false else st.daysError)
        }
    }

    fun onFolderPicked(tree: Uri?) {
        if (tree == null) return
        val ctx = getApplication<Application>()
        when {
            !Folders.isSupported(tree) ->
                _events.tryEmit(EditorEvent.Toast("اختر مجلداً على الهاتف أو بطاقة الذاكرة"))
            !Folders.takePermission(ctx, tree) ->
                _events.tryEmit(EditorEvent.Toast("تعذّر الحصول على إذن الكتابة في هذا المجلد"))
            else -> {
                val uriStr = tree.toString()
                _uiState.update { st ->
                    st.copy(
                        folderUri = uriStr,
                        folderLabel = Folders.labelFor(st.name.ifBlank { "اسم البرنامج" }, uriStr),
                        folderOk = true,
                    )
                }
            }
        }
    }

    fun onResetFolder() {
        _uiState.update { st ->
            st.copy(
                folderUri = "",
                folderLabel = Folders.labelFor(st.name.ifBlank { "اسم البرنامج" }, ""),
                folderOk = true,
            )
        }
    }

    fun onSave() {
        val st = _uiState.value
        val missingName = st.name.isBlank()
        val finalDays = if (st.specificDays) st.days else ALL_DAYS
        val missingDays = finalDays == 0
        if (missingName || missingDays) {
            _uiState.update { it.copy(nameError = missingName, daysError = missingDays) }
            return
        }

        val existing = existingProgram
        val trimmedName = st.name.trim()
        val changedSchedule = existing == null ||
            existing.name != trimmedName ||
            existing.hour != st.hour ||
            existing.minute != st.minute
        val updatedSlot = if (timeEdited && existing?.scheduleId?.isNotEmpty() == true) {
            st.hour * 60 + st.minute
        } else {
            existing?.slotMinutes ?: -1
        }
        val msg = ProgramActions.saveProgram(
            ctx = getApplication(),
            program = (existing ?: Program(id = 0, name = "", hour = 0, minute = 0, durationMin = 0)).copy(
                name = trimmedName,
                hour = st.hour,
                minute = st.minute,
                durationMin = st.durationMin,
                days = finalDays,
                folderUri = st.folderUri,
                slotMinutes = updatedSlot,
                skippedDate = if (changedSchedule) "" else existing?.skippedDate.orEmpty(),
            ),
            isNew = existing == null,
        )
        boundKey = null
        _events.tryEmit(EditorEvent.Toast(msg))
        _events.tryEmit(EditorEvent.Saved)
    }

    fun onExit() {
        boundKey = null
        Folders.releaseUnusedAsync(getApplication())
    }

    private fun checkFolder(uri: String) {
        if (uri.isEmpty()) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { Folders.isAvailable(getApplication(), uri) }
            _uiState.update { it.copy(folderOk = ok) }
        }
    }
}
