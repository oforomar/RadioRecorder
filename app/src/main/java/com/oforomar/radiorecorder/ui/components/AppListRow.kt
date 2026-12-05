package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.ui.theme.semibold
import com.oforomar.radiorecorder.ui.theme.tabular

/**
 * Clean horizontal row for schedule items, recordings, settings toggles, and menus.
 * Enforces >= 48dp height, generous Arabic spacing, and zero hardcoded values.
 */
@Composable
fun AppListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    caption: String? = null,
    captionColor: Color? = null,
    tabularSubtitle: Boolean = false,
    titleMaxLines: Int = 2,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    clickDescription: String? = null,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    val rowModifier = modifier
        .fillMaxWidth()
        .heightIn(min = sz.minTouchTarget)
        .then(
            if (onClick != null) {
                Modifier.clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            } else {
                Modifier
            },
        )
        .then(
            if (clickDescription != null) {
                Modifier.semantics { contentDescription = clickDescription }
            } else {
                Modifier
            },
        )

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(s.md),
    ) {
        if (leading != null) {
            leading()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(s.xs),
        ) {
            Text(
                text = title,
                style = t.body.semibold(),
                color = c.textPrimary,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = if (tabularSubtitle) t.secondary.tabular() else t.secondary,
                    color = c.textSecondary,
                )
            }
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    style = t.caption.tabular(),
                    color = captionColor ?: c.accent,
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

/** Compact borderless tonal badge for status indicators (added, on-air, partial, error). */
@Composable
fun AppBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = AppTheme.colors.accentSoft,
    contentColor: Color = AppTheme.colors.onAccentSoft,
    leading: (@Composable () -> Unit)? = null,
) {
    val s = AppTheme.spacing
    val r = AppTheme.radius
    Row(
        modifier = modifier
            .clip(r.pillShape)
            .background(containerColor)
            .padding(horizontal = s.md, vertical = s.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(s.xs),
    ) {
        if (leading != null) leading()
        Text(
            text = text,
            style = AppTheme.type.caption.tabular(),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(name = "AppListRow — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppListRowLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppCard {
                AppListRow(
                    title = "قرآن الفجر",
                    subtitle = "٥:١٥ ص · ٤٥ دقيقة",
                    caption = "متاح للتحميل الفوري · ١٨ م.ب",
                    tabularSubtitle = true,
                    trailing = {
                        AppBadge(
                            text = "مضاف",
                            containerColor = AppTheme.colors.accent,
                            contentColor = AppTheme.colors.onAccent,
                            leading = {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = AppTheme.colors.onAccent,
                                    modifier = Modifier.size(AppTheme.sizes.iconSm),
                                )
                            },
                        )
                    },
                )
            }
            AppCard {
                AppListRow(
                    title = "التحميل التلقائي عبر الواي فاي فقط",
                    subtitle = "يوفر باقة الهاتف أثناء تنزيل الحلقات في الخلفية.",
                    trailing = { Switch(checked = true, onCheckedChange = {}) },
                )
            }
            AppCard {
                AppListRow(
                    title = "الخميس ٣ ديسمبر ٢٠٢٦",
                    subtitle = "الساعة ٩:٠٠ م · ٣٠ دقيقة · ١٢ م.ب",
                    tabularSubtitle = true,
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(AppTheme.sizes.minTouchTarget)
                                .clip(AppTheme.radius.pillShape)
                                .background(AppTheme.colors.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل", tint = AppTheme.colors.onAccent)
                        }
                    },
                )
            }
        }
    }
}

@Preview(
    name = "AppListRow — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppListRowDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppCard {
                AppListRow(
                    title = "قرآن الفجر",
                    subtitle = "٥:١٥ ص · ٤٥ دقيقة",
                    caption = "متاح للتحميل الفوري · ١٨ م.ب",
                    tabularSubtitle = true,
                    trailing = { AppBadge("مضاف") },
                )
            }
        }
    }
}

@Preview(name = "AppListRow — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppListRowLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
        ) {
            AppCard {
                AppListRow(
                    title = "التحميل التلقائي عبر الواي فاي فقط",
                    subtitle = "يوفر باقة الهاتف أثناء تنزيل الحلقات في الخلفية.",
                    trailing = { Switch(checked = true, onCheckedChange = {}) },
                )
            }
        }
    }
}
