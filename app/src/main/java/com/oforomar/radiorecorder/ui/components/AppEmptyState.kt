package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.RadioIcon
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme

/**
 * Calm centered empty or error state card with a soft circular icon badge,
 * clear Arabic hierarchy, and an optional single action button.
 */
@Composable
fun AppEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type

    AppCard(
        modifier = modifier,
        tone = AppCardTone.Default,
        contentPadding = PaddingValues(horizontal = s.xl, vertical = s.xxl),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(s.md),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(sz.heroBadge)
                    .clip(r.pillShape)
                    .background(if (isError) c.errorSoft else c.accentSoft),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isError) c.error else c.accent,
                    modifier = Modifier.size(sz.iconLg),
                )
            }
            Text(
                text = title,
                style = t.screenTitle,
                color = c.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = t.body,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(Modifier.height(s.sm))
                AppButton(
                    text = actionLabel,
                    onClick = onAction,
                    variant = if (isError) AppButtonVariant.Secondary else AppButtonVariant.Primary,
                    icon = actionIcon,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Preview(name = "AppEmptyState — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppEmptyStateLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.lg),
        ) {
            AppEmptyState(
                icon = RadioIcon,
                title = "سجّل برامجك المفضلة تلقائياً",
                message = "اختر برامجك من جدول إذاعة القرآن الكريم والأرشيف ليحمّل لك الخادم حلقاتها تلقائياً.",
                actionLabel = "تصفّح جدول الإذاعة",
                actionIcon = Icons.Default.Add,
                onAction = {},
            )
            AppEmptyState(
                icon = Icons.Default.Warning,
                title = "تعذّر الاتصال بالخادم",
                message = "تحقّق من الاتصال بالإنترنت أو رمز الخادم ثم أعد المحاولة.",
                isError = true,
                actionLabel = "إعادة المحاولة",
                onAction = {},
            )
        }
    }
}

@Preview(
    name = "AppEmptyState — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppEmptyStateDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
        ) {
            AppEmptyState(
                icon = RadioIcon,
                title = "سجّل برامجك المفضلة تلقائياً",
                message = "اختر برامجك من جدول إذاعة القرآن الكريم والأرشيف ليحمّل لك الخادم حلقاتها تلقائياً.",
                actionLabel = "تصفّح جدول الإذاعة",
                actionIcon = Icons.Default.Add,
                onAction = {},
            )
        }
    }
}

@Preview(name = "AppEmptyState — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppEmptyStateLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
        ) {
            AppEmptyState(
                icon = RadioIcon,
                title = "سجّل برامجك المفضلة تلقائياً",
                message = "اختر برامجك من جدول إذاعة القرآن الكريم والأرشيف.",
                actionLabel = "تصفّح جدول الإذاعة",
                actionIcon = Icons.Default.Add,
                onAction = {},
            )
        }
    }
}
