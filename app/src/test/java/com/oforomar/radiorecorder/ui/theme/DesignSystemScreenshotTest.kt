package com.oforomar.radiorecorder.ui.theme

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1360dp-xhdpi")
class DesignSystemScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun designSystemLight() {
        composeRule.setContent {
            DesignSystemLightPreview()
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/design_system_light.png")
    }

    @Test
    fun designSystemDark() {
        composeRule.setContent {
            DesignSystemDarkPreview()
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/design_system_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1680dp-xhdpi")
    fun designSystemLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = base.density, fontScale = 1.3f),
            ) {
                RadioMinimalTheme(darkTheme = false) {
                    DesignSystemSheet()
                }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/design_system_font130.png")
    }
}
