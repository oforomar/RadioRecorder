package com.oforomar.radiorecorder.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.util.Ar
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

sealed interface SettingsEvent {
    data class Toast(val message: String) : SettingsEvent
    data object Saved : SettingsEvent
}

/**
 * Owns settings form state, live server connection tests, and persistence side-effects.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsEvent> = _events.asSharedFlow()

    fun loadFromRepo() {
        _uiState.value = SettingsUiState(
            serverUrl = Repo.serverUrl,
            apiToken = Repo.apiToken,
            wifiOnlySync = Repo.wifiOnlySync,
            leadMin = Repo.leadMin,
            trailMin = Repo.trailMin,
        )
    }

    fun onServerUrlChange(value: String) {
        _uiState.update { it.copy(serverUrl = value, urlError = false, testResult = null) }
    }

    fun onResetServerUrl() {
        _uiState.update { it.copy(serverUrl = Repo.DEFAULT_SERVER_URL, urlError = false, testResult = null) }
    }

    fun onApiTokenChange(value: String) {
        _uiState.update { it.copy(apiToken = value, testResult = null) }
    }

    fun onToggleShowToken() {
        _uiState.update { it.copy(showToken = !it.showToken) }
    }

    fun onWifiOnlyChange(enabled: Boolean) {
        _uiState.update { it.copy(wifiOnlySync = enabled) }
    }

    fun onDecreaseLead() {
        _uiState.update { it.copy(leadMin = (it.leadMin - 1).coerceIn(0, 10)) }
    }

    fun onIncreaseLead() {
        _uiState.update { it.copy(leadMin = (it.leadMin + 1).coerceIn(0, 10)) }
    }

    fun onDecreaseTrail() {
        _uiState.update { it.copy(trailMin = (it.trailMin - 1).coerceIn(0, 15)) }
    }

    fun onIncreaseTrail() {
        _uiState.update { it.copy(trailMin = (it.trailMin + 1).coerceIn(0, 15)) }
    }

    fun onTestConnection() {
        val st = _uiState.value
        if (!st.canTestConnection) return
        viewModelScope.launch {
            _uiState.update { it.copy(testingConnection = true, testResult = null) }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    ServerClient.fetchStatus(
                        baseUrl = st.serverUrl.trim().trimEnd('/'),
                        apiToken = st.apiToken.trim(),
                    )
                }
            }
            val result = res.fold(
                onSuccess = { status ->
                    val msg = if (status.connected) {
                        "الاتصال ناجح ✓ — الخادم يسجّل الآن (${Ar.num(status.archiveDays)} يوم أرشيف)"
                    } else {
                        "الاتصال ناجح ✓ — لكن البث متوقف حالياً على الخادم"
                    }
                    SettingsTestResult(success = true, message = msg)
                },
                onFailure = { e ->
                    SettingsTestResult(success = false, message = ServerClient.describeError(e))
                },
            )
            _uiState.update { it.copy(testingConnection = false, testResult = result) }
        }
    }

    fun onSave() {
        val st = _uiState.value
        val trimmedUrl = st.serverUrl.trim()
        if (!isValidServerUrl(trimmedUrl)) {
            _uiState.update { it.copy(urlError = true) }
            return
        }
        ProgramActions.saveSettings(
            ctx = getApplication(),
            serverUrl = trimmedUrl,
            apiToken = st.apiToken.trim(),
            wifiOnlySync = st.wifiOnlySync,
            leadMin = st.leadMin,
            trailMin = st.trailMin,
        )
        _events.tryEmit(SettingsEvent.Toast("تم الحفظ"))
        _events.tryEmit(SettingsEvent.Saved)
    }
}
