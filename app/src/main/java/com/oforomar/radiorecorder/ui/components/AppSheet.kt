package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.ui.theme.tabular

/**
 * Native Material 3 ModalBottomSheet styled with warm [AppTheme.colors.surfaceHigh],
 * generous top rounding, haptic feedback on presentation, and safe navigation-bar insets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = AppTheme.colors
    val r = AppTheme.radius
    val s = AppTheme.spacing
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = c.surfaceHigh,
        contentColor = c.textPrimary,
        shape = RoundedCornerShape(topStart = r.xl, topEnd = r.xl),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = s.md)
                    .width(s.xxl)
                    .height(s.xs)
                    .clip(r.pillShape)
                    .background(c.textTertiary.copy(alpha = 0.45f)),
            )
        },
        modifier = modifier,
    ) {
        AppSheetContent(
            title = title,
            subtitle = subtitle,
            content = content,
        )
    }
}

/**
 * Inner sheet layout extracted so previews and Roborazzi snapshot tests can render
 * sheet geometry cleanly without an activity window dialog.
 */
@Composable
fun AppSheetContent(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = s.lg)
            .padding(bottom = s.xl),
        verticalArrangement = Arrangement.spacedBy(s.md),
    ) {
        if (!title.isNullOrBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                Text(text = title, style = t.screenTitle, color = c.textPrimary)
                if (!subtitle.isNullOrBlank()) {
                    Text(text = subtitle, style = t.body.tabular(), color = c.accent)
                }
            }
        }
        content()
    }
}

@Composable
internal fun AppSheetPreviewFrame(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = AppTheme.colors
    val r = AppTheme.radius
    val s = AppTheme.spacing
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.background)
            .padding(top = s.lg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = r.xl, topEnd = r.xl))
                .background(c.surfaceHigh),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .padding(vertical = s.md)
                    .width(s.xxl)
                    .height(s.xs)
                    .clip(r.pillShape)
                    .background(c.textTertiary.copy(alpha = 0.45f)),
            )
            AppSheetContent(title = title, subtitle = subtitle, content = content)
        }
    }
}

@Preview(name = "AppSheet — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppSheetLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppSheetPreviewFrame(
            title = "بريد الإسلام",
            subtitle = "٩:٠٠ م · ٣٠ دقيقة",
        ) {
            AppButton("إضافة للتحميل التلقائي", {}, modifier = Modifier.fillMaxWidth())
            AppButton(
                text = "تحميل هذه الحلقة الآن (١٢ م.ب)",
                onClick = {},
                variant = AppButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Preview(
    name = "AppSheet — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppSheetDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        AppSheetPreviewFrame(
            title = "بريد الإسلام",
            subtitle = "٩:٠٠ م · ٣٠ دقيقة",
        ) {
            AppButton("إضافة للتحميل التلقائي", {}, modifier = Modifier.fillMaxWidth())
            AppButton(
                text = "تحميل هذه الحلقة الآن (١٢ م.ب)",
                onClick = {},
                variant = AppButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Preview(name = "AppSheet — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppSheetLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppSheetPreviewFrame(
            title = "بريد الإسلام",
            subtitle = "٩:٠٠ م · ٣٠ دقيقة",
        ) {
            AppButton("إضافة للتحميل التلقائي", {}, modifier = Modifier.fillMaxWidth())
        }
    }
}
