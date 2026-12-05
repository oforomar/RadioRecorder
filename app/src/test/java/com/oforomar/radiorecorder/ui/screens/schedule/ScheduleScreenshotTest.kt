package com.oforomar.radiorecorder.ui.screens.schedule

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
class ScheduleScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun scheduleContentLight() {
        composeRule.setContent { ScheduleContentLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_content_light.png")
    }

    @Test
    fun scheduleContentDark() {
        composeRule.setContent { ScheduleContentDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_content_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1060dp-xhdpi")
    fun scheduleContentLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { ScheduleContentLightPreview() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_content_font130.png")
    }

    @Test
    fun scheduleEmptyLight() {
        composeRule.setContent { ScheduleEmptyLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_empty_light.png")
    }

    @Test
    fun scheduleLoadingLight() {
        composeRule.setContent { ScheduleLoadingLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_loading_light.png")
    }

    @Test
    fun scheduleErrorDark() {
        composeRule.setContent { ScheduleErrorDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_error_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h720dp-xhdpi")
    fun scheduleSheetLight() {
        composeRule.setContent { ScheduleSheetLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_sheet_light.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h640dp-xhdpi")
    fun scheduleWatchSheetLight() {
        composeRule.setContent { ScheduleWatchSheetLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/schedule_watch_sheet_light.png")
    }
}
