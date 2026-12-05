package com.oforomar.radiorecorder.ui.screens.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme

internal val SampleSettingsContentState = SettingsUiState(
    serverUrl = "https://radio.omarhomelab.uk",
    apiToken = "secret-demo-token",
    wifiOnlySync = true,
    leadMin = 2,
    trailMin = 3,
    testResult = SettingsTestResult(
        success = true,
        message = "الاتصال ناجح ✓ — الخادم يسجّل الآن (٣٠ يوم أرشيف)",
    ),
)

@Composable
private fun PreviewSettingsHost(state: SettingsUiState) {
    SettingsScreen(
        state = state,
        onBack = {},
        onServerUrlChange = {},
        onResetServerUrl = {},
        onApiTokenChange = {},
        onToggleShowToken = {},
        onTestConnection = {},
        onWifiOnlyChange = {},
        onDecreaseLead = {},
        onIncreaseLead = {},
        onDecreaseTrail = {},
        onIncreaseTrail = {},
        onSave = {},
    )
}

@Preview(name = "Settings Content — Light", showBackground = true, widthDp = 412, heightDp = 1120)
@Composable
fun SettingsContentLightPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewSettingsHost(SampleSettingsContentState) }
}

@Preview(
    name = "Settings Content — Dark",
    showBackground = true,
    widthDp = 412,
    heightDp = 1120,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun SettingsContentDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { PreviewSettingsHost(SampleSettingsContentState) }
}

@Preview(name = "Settings Content — 1.3x", showBackground = true, widthDp = 412, heightDp = 1360, fontScale = 1.3f)
@Composable
fun SettingsContentLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) { PreviewSettingsHost(SampleSettingsContentState) }
}

@Preview(name = "Settings Error — Light", showBackground = true, widthDp = 412, heightDp = 1120)
@Composable
fun SettingsErrorLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        PreviewSettingsHost(
            SettingsUiState(
                serverUrl = "bad-url",
                apiToken = "",
                urlError = true,
                testResult = SettingsTestResult(
                    success = false,
                    message = "رمز الخادم غير صحيح — راجع الإعدادات.",
                ),
            ),
        )
    }
}
