package com.oforomar.radiorecorder.ui.components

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
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1200dp-xhdpi")
class ComponentKitScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun controlsLight() {
        composeRule.setContent { ComponentKitControlsLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_controls_light.png")
    }

    @Test
    fun controlsDark() {
        composeRule.setContent { ComponentKitControlsDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_controls_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1480dp-xhdpi")
    fun controlsLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { ComponentKitControlsSheet() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_controls_font130.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1260dp-xhdpi")
    fun surfacesLight() {
        composeRule.setContent { ComponentKitSurfacesLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_surfaces_light.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1260dp-xhdpi")
    fun surfacesDark() {
        composeRule.setContent { ComponentKitSurfacesDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_surfaces_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1560dp-xhdpi")
    fun surfacesLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { ComponentKitSurfacesSheet() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/kit_surfaces_font130.png")
    }
}
