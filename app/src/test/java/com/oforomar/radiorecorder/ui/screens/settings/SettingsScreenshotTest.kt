package com.oforomar.radiorecorder.ui.screens.settings

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1140dp-xhdpi")
class SettingsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsContentLight() {
        composeRule.setContent { SettingsContentLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/settings_content_light.png")
    }

    @Test
    fun settingsContentDark() {
        composeRule.setContent { SettingsContentDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/settings_content_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1380dp-xhdpi")
    fun settingsContentLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { SettingsContentLightPreview() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/settings_content_font130.png")
    }

    @Test
    fun settingsErrorLight() {
        composeRule.setContent { SettingsErrorLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/settings_error_light.png")
    }
}
