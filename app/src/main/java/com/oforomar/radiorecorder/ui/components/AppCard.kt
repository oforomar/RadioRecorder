package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.theme.AppMotion
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme

enum class AppCardTone {
    /** Default elevated card surface separated tonally from canvas (zero border). */
    Default,
    /** Quiet recessed tonal surface (paused items, subtle callouts). */
    Subtle,
    /** Soft emerald tonal highlight (active/selected items, live sync). */
    Accent,
    /** Soft semantic success highlight. */
    Success,
    /** Soft semantic error highlight. */
    Error,
}

/**
 * Borderless tonal container using [AppTheme] surface steps and whitespace instead of outlines.
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    tone: AppCardTone = AppCardTone.Default,
    contentPadding: PaddingValues? = null,
    onClick: (() -> Unit)? = null,
    clickDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius

    val containerColor = when (tone) {
        AppCardTone.Default -> c.surface
        AppCardTone.Subtle -> c.surfaceLow
        AppCardTone.Accent -> c.accentSoft
        AppCardTone.Success -> c.successSoft
        AppCardTone.Error -> c.errorSoft
    }
    val contentColor = when (tone) {
        AppCardTone.Default, AppCardTone.Subtle -> c.textPrimary
        AppCardTone.Accent -> c.onAccentSoft
        AppCardTone.Success -> c.onSuccessSoft
        AppCardTone.Error -> c.onErrorSoft
    }
    val pad = contentPadding ?: PaddingValues(s.lg)
    val baseModifier = modifier
        .fillMaxWidth()
        .animateContentSize(animationSpec = AppMotion.standardSpring())
        .then(
            if (clickDescription != null) {
                Modifier.semantics { contentDescription = clickDescription }
            } else {
                Modifier
            },
        )

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = r.lgShape,
            color = containerColor,
            contentColor = contentColor,
            modifier = baseModifier,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(pad),
                content = content,
            )
        }
    } else {
        Surface(
            shape = r.lgShape,
            color = containerColor,
            contentColor = contentColor,
            modifier = baseModifier,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(pad),
                content = content,
            )
        }
    }
}

@Preview(name = "AppCard — Light", showBackground = true, widthDp = 390)
@Composable
private fun AppCardLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppCard {
                Text("بطاقة افتراضية", style = AppTheme.type.sectionTitle)
                Text("تباين لوني هادئ بدون حدود", style = AppTheme.type.secondary, color = AppTheme.colors.textSecondary)
            }
            AppCard(tone = AppCardTone.Subtle) {
                Text("بطاقة هادئة (متوقف)", style = AppTheme.type.sectionTitle)
            }
            AppCard(tone = AppCardTone.Accent) {
                Text("تمييز زمردي خفيف", style = AppTheme.type.sectionTitle)
            }
            AppCard(tone = AppCardTone.Error) {
                Text("تنبيه خطأ دلالي", style = AppTheme.type.sectionTitle)
            }
        }
    }
}

@Preview(
    name = "AppCard — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppCardDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppCard {
                Text("بطاقة افتراضية", style = AppTheme.type.sectionTitle)
                Text("تباين لوني هادئ بدون حدود", style = AppTheme.type.secondary, color = AppTheme.colors.textSecondary)
            }
            AppCard(tone = AppCardTone.Accent) {
                Text("تمييز زمردي خفيف", style = AppTheme.type.sectionTitle)
            }
            AppCard(tone = AppCardTone.Error) {
                Text("تنبيه خطأ دلالي", style = AppTheme.type.sectionTitle)
            }
        }
    }
}

@Preview(name = "AppCard — 1.3x", showBackground = true, widthDp = 390, fontScale = 1.3f)
@Composable
private fun AppCardLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        Column(
            modifier = Modifier.background(AppTheme.colors.background).padding(AppTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.md),
        ) {
            AppCard {
                Text("بطاقة افتراضية", style = AppTheme.type.sectionTitle)
                Text("تباين لوني هادئ بدون حدود مع تكبير الخط", style = AppTheme.type.secondary, color = AppTheme.colors.textSecondary)
            }
        }
    }
}
