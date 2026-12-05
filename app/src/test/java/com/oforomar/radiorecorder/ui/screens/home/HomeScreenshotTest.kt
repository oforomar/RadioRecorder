package com.oforomar.radiorecorder.ui.screens.home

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
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h892dp-xhdpi")
class HomeScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeContentLight() {
        composeRule.setContent { HomeContentLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_content_light.png")
    }

    @Test
    fun homeContentDark() {
        composeRule.setContent { HomeContentDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_content_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1060dp-xhdpi")
    fun homeContentLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { HomeContentLightPreview() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_content_font130.png")
    }

    @Test
    fun homeEmptyLight() {
        composeRule.setContent { HomeEmptyLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_empty_light.png")
    }

    @Test
    fun homeLoadingLight() {
        composeRule.setContent { HomeLoadingLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_loading_light.png")
    }

    @Test
    fun homeErrorDark() {
        composeRule.setContent { HomeErrorDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_error_dark.png")
    }

    @Test
    fun homeAwaitingAndTimezoneLight() {
        composeRule.setContent { HomeAwaitingAndTimezoneLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/home_awaiting_timezone_light.png")
    }
}
