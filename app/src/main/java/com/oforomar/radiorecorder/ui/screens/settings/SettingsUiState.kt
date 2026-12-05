package com.oforomar.radiorecorder.ui.screens.settings

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.util.Ar
import java.time.LocalTime

internal fun isValidServerUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
    val schemeRest = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    val host = schemeRest.substringBefore('/').substringBefore('?').substringBefore(':')
    return host.isNotEmpty() && (host.contains('.') || host.equals("localhost", ignoreCase = true))
}

internal fun formatPaddingPreview(leadMin: Int, trailMin: Int): String {
    val baseStart = LocalTime.of(21, 0)
    val baseEnd = baseStart.plusMinutes(30)
    val actualStart = baseStart.minusMinutes(leadMin.coerceIn(0, 10).toLong())
    val actualEnd = baseEnd.plusMinutes(trailMin.coerceIn(0, 15).toLong())
    return "مثال: برنامج الساعة ${Ar.time(baseStart.hour, baseStart.minute)} (${Ar.duration(30)})\n" +
        "تُقصّ الحلقة من ${Ar.time(actualStart.hour, actualStart.minute)} حتى ${Ar.time(actualEnd.hour, actualEnd.minute)}"
}

@Immutable
data class SettingsTestResult(
    val success: Boolean,
    val message: String,
)

@Immutable
data class SettingsUiState(
    val serverUrl: String = Repo.DEFAULT_SERVER_URL,
    val apiToken: String = "",
    val showToken: Boolean = false,
    val wifiOnlySync: Boolean = true,
    val leadMin: Int = 2,
    val trailMin: Int = 3,
    val urlError: Boolean = false,
    val testingConnection: Boolean = false,
    val testResult: SettingsTestResult? = null,
) {
    val canResetUrl: Boolean get() = serverUrl.trim() != Repo.DEFAULT_SERVER_URL
    val canTestConnection: Boolean get() = !testingConnection && isValidServerUrl(serverUrl)
}
