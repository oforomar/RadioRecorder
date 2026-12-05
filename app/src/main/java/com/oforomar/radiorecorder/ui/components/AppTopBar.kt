package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.ui.theme.tabular

/**
 * Native Material 3 top bar styled with warm neutral canvas background and
 * guaranteed 48dp touch targets on navigation and action icons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    centered: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = AppTheme.colors
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    val titleBlock: @Composable () -> Unit = {
        Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
            Text(
                text = title,
                style = t.sectionTitle,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = t.caption.tabular(),
                    color = c.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val navIcon: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onBack()
                },
                modifier = Modifier.size(AppTheme.sizes.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "رجوع",
                    tint = c.textPrimary,
                )
            }
        }
    }

    if (centered) {
        CenterAlignedTopAppBar(
            modifier = modifier,
            title = titleBlock,
            navigationIcon = navIcon,
            actions = actions,
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = c.background,
                titleContentColor = c.textPrimary,
                navigationIconContentColor = c.textPrimary,
                actionIconContentColor = c.textPrimary,
            ),
        )
    } else {
        TopAppBar(
            modifier = modifier,
            title = titleBlock,
            navigationIcon = navIcon,
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = c.background,
                titleContentColor = c.textPrimary,
                navigationIconContentColor = c.textPrimary,
                actionIconContentColor = c.textPrimary,
            ),
        )
    }
}

/** Accessible 48dp top-bar icon action with subtle haptic feedback. */
@Composable
fun AppTopBarAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val c = AppTheme.colors
    IconButton(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        modifier = modifier.size(AppTheme.sizes.minTouchTarget),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) c.textPrimary else c.textTertiary,
        )
    }
}

@Preview(name = "AppTopBar — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppTopBarLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column {
            AppTopBar(
                title = "مسجّل إذاعة القرآن",
                subtitle = "٩٨.٢ FM · القاهرة",
                centered = true,
                actions = {
                    AppTopBarAction(Icons.Default.Refresh, "مزامنة", {})
                    AppTopBarAction(Icons.Default.Settings, "الإعدادات", {})
                },
            )
            AppTopBar(
                title = "جدول البرامج والأرشيف",
                onBack = {},
                actions = { AppTopBarAction(Icons.Default.Refresh, "تحديث", {}) },
            )
        }
    }
}

@Preview(
    name = "AppTopBar — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppTopBarDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column {
            AppTopBar(
                title = "مسجّل إذاعة القرآن",
                subtitle = "٩٨.٢ FM · القاهرة",
                centered = true,
                actions = { AppTopBarAction(Icons.Default.Settings, "الإعدادات", {}) },
            )
            AppTopBar(title = "الإعدادات", onBack = {})
        }
    }
}

@Preview(name = "AppTopBar — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppTopBarLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        AppTopBar(
            title = "جدول البرامج والأرشيف",
            subtitle = "٩٨.٢ FM · القاهرة",
            onBack = {},
            actions = { AppTopBarAction(Icons.Default.Refresh, "تحديث", {}) },
        )
    }
}
