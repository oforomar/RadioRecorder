package com.oforomar.radiorecorder.ui.screens.editor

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
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1060dp-xhdpi")
class EditorScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun editorContentLight() {
        composeRule.setContent { EditorContentLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/editor_content_light.png")
    }

    @Test
    fun editorContentDark() {
        composeRule.setContent { EditorContentDarkPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/editor_content_dark.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1260dp-xhdpi")
    fun editorContentLargeFont() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                RadioMinimalTheme(darkTheme = false) { EditorContentLightPreview() }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/editor_content_font130.png")
    }

    @Test
    fun editorErrorLight() {
        composeRule.setContent { EditorErrorLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/editor_error_light.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h892dp-xhdpi")
    fun editorAwaitingLight() {
        composeRule.setContent { EditorAwaitingLightPreview() }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/editor_awaiting_light.png")
    }
}
