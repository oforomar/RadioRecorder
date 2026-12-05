package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppMotion
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.ui.theme.semibold

enum class AppButtonVariant {
    /** Single filled accent CTA per screen. */
    Primary,
    /** Calm tonal neutral/soft surface button for secondary actions. */
    Secondary,
    /** Minimal text-only action. */
    Text,
    /** Destructive semantic action (delete/remove). */
    Destructive,
}

/**
 * Unified button component with spring press feedback, haptics, loading state,
 * and guaranteed >= 48dp touch targets.
 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: AppButtonVariant = AppButtonVariant.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.98f else 1f,
        animationSpec = AppMotion.snappySpring(),
        label = "button_press_scale",
    )

    val triggerClick: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }

    val buttonModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .heightIn(
            min = when (variant) {
                AppButtonVariant.Primary -> sz.primaryButtonHeight
                AppButtonVariant.Secondary -> sz.buttonHeight
                AppButtonVariant.Text, AppButtonVariant.Destructive -> sz.minTouchTarget
            },
        )

    val contentColor = when (variant) {
        AppButtonVariant.Primary -> c.onAccent
        AppButtonVariant.Secondary -> c.onAccentSoft
        AppButtonVariant.Text -> c.accent
        AppButtonVariant.Destructive -> c.error
    }

    val innerContent: @Composable () -> Unit = {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(sz.iconSm),
                strokeWidth = sz.hairline * 2,
                color = contentColor,
            )
            Spacer(Modifier.width(s.sm))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(sz.iconSm),
            )
            Spacer(Modifier.width(s.sm))
        }
        Text(
            text = text,
            style = AppTheme.type.body.semibold(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    when (variant) {
        AppButtonVariant.Primary -> {
            Button(
                onClick = triggerClick,
                enabled = enabled && !loading,
                shape = r.mdShape,
                interactionSource = interactionSource,
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    disabledContainerColor = c.surfaceLow,
                    disabledContentColor = c.textTertiary,
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = s.xs - s.xs,
                    pressedElevation = s.xs - s.xs,
                ),
                contentPadding = PaddingValues(horizontal = s.lg, vertical = s.md),
                modifier = buttonModifier,
            ) { innerContent() }
        }
        AppButtonVariant.Secondary -> {
            Button(
                onClick = triggerClick,
                enabled = enabled && !loading,
                shape = r.mdShape,
                interactionSource = interactionSource,
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accentSoft,
                    contentColor = c.onAccentSoft,
                    disabledContainerColor = c.surfaceLow,
                    disabledContentColor = c.textTertiary,
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = s.xs - s.xs,
                    pressedElevation = s.xs - s.xs,
                ),
                contentPadding = PaddingValues(horizontal = s.lg, vertical = s.md),
                modifier = buttonModifier,
            ) { innerContent() }
        }
        AppButtonVariant.Text, AppButtonVariant.Destructive -> {
            TextButton(
                onClick = triggerClick,
                enabled = enabled && !loading,
                shape = r.mdShape,
                interactionSource = interactionSource,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = contentColor,
                    disabledContentColor = c.textTertiary,
                ),
                contentPadding = PaddingValues(horizontal = s.md, vertical = s.sm),
                modifier = buttonModifier,
            ) { innerContent() }
        }
    }
}

@Preview(name = "AppButton — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppButtonLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppButton("تصفّح جدول الإذاعة", {}, icon = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
            AppButton("التسجيلات (٤)", {}, variant = AppButtonVariant.Secondary, icon = Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth())
            AppButton("جارٍ التحميل…", {}, variant = AppButtonVariant.Secondary, loading = true, modifier = Modifier.fillMaxWidth())
            AppButton("إضافة برنامج بوقت يدوي", {}, variant = AppButtonVariant.Text, modifier = Modifier.fillMaxWidth())
            AppButton("حذف البرنامج", {}, variant = AppButtonVariant.Destructive)
        }
    }
}

@Preview(
    name = "AppButton — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppButtonDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppButton("تصفّح جدول الإذاعة", {}, icon = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
            AppButton("التسجيلات (٤)", {}, variant = AppButtonVariant.Secondary, icon = Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth())
            AppButton("إضافة برنامج بوقت يدوي", {}, variant = AppButtonVariant.Text, modifier = Modifier.fillMaxWidth())
            AppButton("حذف البرنامج", {}, variant = AppButtonVariant.Destructive)
        }
    }
}

@Preview(name = "AppButton — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppButtonLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppButton("تصفّح جدول الإذاعة", {}, icon = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
            AppButton("التسجيلات (٤)", {}, variant = AppButtonVariant.Secondary, icon = Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth())
        }
    }
}
