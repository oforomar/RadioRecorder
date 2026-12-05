package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme

/**
 * Edge-to-edge application scaffold bound strictly to [AppTheme] tokens.
 * Draws behind system bars while keeping interactive chrome safely inset.
 */
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppTheme.colors.background,
        contentColor = AppTheme.colors.textPrimary,
        contentWindowInsets = contentWindowInsets,
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        snackbarHost = {
            if (snackbarHostState != null) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        content = content,
    )
}

/**
 * Soft translucent floating bar container for bottom actions and docked playback controls.
 * Uses a subtle vertical surface fade instead of heavy borders or drop shadows.
 */
@Composable
fun AppFloatingBar(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        c.background.copy(alpha = 0f),
                        c.surfaceHigh.copy(alpha = 0.94f),
                        c.surfaceHigh,
                    ),
                ),
            ),
    ) {
        Surface(
            color = c.surfaceHigh.copy(alpha = 0.96f),
            contentColor = c.textPrimary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = s.lg, vertical = s.md),
            ) {
                content()
            }
        }
    }
}

@Preview(name = "AppScaffold — Light", showBackground = true, widthDp = 390, heightDp = 320)
@Composable
private fun AppScaffoldLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppScaffold(
            topBar = { AppTopBar(title = "مسجّل إذاعة القرآن", subtitle = "٩٨.٢ FM · القاهرة", centered = true) },
            bottomBar = {
                AppFloatingBar {
                    AppButton(text = "حفظ", onClick = {}, modifier = Modifier.fillMaxWidth())
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).padding(AppTheme.spacing.lg)) {
                Text("محتوى الشاشة الرئيسي", style = AppTheme.type.body, color = AppTheme.colors.textPrimary)
            }
        }
    }
}

@Preview(
    name = "AppScaffold — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 320,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppScaffoldDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        AppScaffold(
            topBar = { AppTopBar(title = "مسجّل إذاعة القرآن", subtitle = "٩٨.٢ FM · القاهرة", centered = true) },
            bottomBar = {
                AppFloatingBar {
                    AppButton(text = "حفظ", onClick = {}, modifier = Modifier.fillMaxWidth())
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).padding(AppTheme.spacing.lg)) {
                Text("محتوى الشاشة الرئيسي", style = AppTheme.type.body, color = AppTheme.colors.textPrimary)
            }
        }
    }
}

@Preview(name = "AppScaffold — 1.3x", showBackground = true, widthDp = 390, heightDp = 360, fontScale = 1.3f)
@Composable
private fun AppScaffoldLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppScaffold(
            topBar = { AppTopBar(title = "مسجّل إذاعة القرآن", subtitle = "٩٨.٢ FM · القاهرة", centered = true) },
            bottomBar = {
                AppFloatingBar {
                    AppButton(text = "حفظ", onClick = {}, modifier = Modifier.fillMaxWidth())
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).padding(AppTheme.spacing.lg)) {
                Text("محتوى الشاشة الرئيسي", style = AppTheme.type.body, color = AppTheme.colors.textPrimary)
            }
        }
    }
}
