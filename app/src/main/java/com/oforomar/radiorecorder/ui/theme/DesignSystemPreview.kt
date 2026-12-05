package com.oforomar.radiorecorder.ui.theme

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.util.Ar

/**
 * Visual token sheet displaying surfaces, accent & semantic roles, spacing rhythm,
 * corner radii, and the 5-level Arabic typography scale (plus tabular numerals).
 */
@Composable
fun DesignSystemSheet(modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val t = AppTheme.type
    val s = AppTheme.spacing
    val r = AppTheme.radius

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.background)
            .padding(s.lg),
        verticalArrangement = Arrangement.spacedBy(s.xl),
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
            Text(
                text = "مسجّل إذاعة القرآن",
                style = t.screenTitle,
                color = c.textPrimary,
            )
            Text(
                text = "نظام التصميم · ${if (c.isDark) "الوضع الليلي" else "الوضع النهاري"} · ${Ar.digits("98.2")} FM",
                style = t.secondary.tabular(),
                color = c.textSecondary,
            )
        }

        // 1. Neutral Surface Steps (no borders — pure tonal contrast)
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            Text("الأسطح المحايدة (تدرّج لوني بدون حدود)", style = t.sectionTitle, color = c.textPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(s.sm),
            ) {
                SurfaceSwatch("الخلفية", "Canvas", c.background, c.textPrimary, Modifier.weight(1f))
                SurfaceSwatch("منخفض", "Low", c.surfaceLow, c.textPrimary, Modifier.weight(1f))
                SurfaceSwatch("البطاقة", "Surface", c.surface, c.textPrimary, Modifier.weight(1f))
                SurfaceSwatch("مرتفع", "High", c.surfaceHigh, c.textPrimary, Modifier.weight(1f))
            }

            // Nested card demonstration showing real tonal separation without borders
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(r.lgShape)
                    .background(c.surface)
                    .padding(s.lg),
                verticalArrangement = Arrangement.spacedBy(s.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                        Text("قرآن الفجر", style = t.sectionTitle, color = c.textPrimary)
                        Text("كل يوم · ${Ar.duration(45)}", style = t.secondary, color = c.textSecondary)
                    }
                    Box(
                        modifier = Modifier
                            .clip(r.mdShape)
                            .background(c.surfaceLow)
                            .padding(horizontal = s.md, vertical = s.sm),
                    ) {
                        Text(
                            text = Ar.time(5, 15),
                            style = t.screenTitle.tabular(),
                            color = c.accent,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(r.mdShape)
                        .background(c.accent)
                        .padding(vertical = s.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("إجراء أساسي واحد", style = t.body.semibold(), color = c.onAccent)
                }
            }
        }

        // 2. Single Accent + 2 Semantics
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            Text("اللون المميّز والألوان الدلالية", style = t.sectionTitle, color = c.textPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(s.sm),
            ) {
                ColorChip("زمردي (الأساسي)", c.accent, c.onAccent, Modifier.weight(1f))
                ColorChip("تمييز خفيف", c.accentSoft, c.onAccentSoft, Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(s.sm),
            ) {
                ColorChip("نجاح / متصل", c.successSoft, c.onSuccessSoft, Modifier.weight(1f))
                ColorChip("خطأ / تعذّر", c.errorSoft, c.onErrorSoft, Modifier.weight(1f))
            }
        }

        // 3. 5-Level Typography + Tabular Numerals
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(r.lgShape)
                .background(c.surface)
                .padding(s.lg),
            verticalArrangement = Arrangement.spacedBy(s.md),
        ) {
            Text("الخطوط (٥ مستويات)", style = t.sectionTitle, color = c.textPrimary)
            TypeSample("١. عنوان الشاشة", "مسجّل إذاعة القرآن · ${Ar.time(21, 0)}", t.screenTitle.tabular(), c.textPrimary)
            TypeSample("٢. عنوان القسم", "البرامج المسجّلة اليوم", t.sectionTitle, c.textPrimary)
            TypeSample("٣. النص الأساسي", "يُسجّل الخادم الإذاعة على مدار الساعة ويحمّل حلقاتك تلقائياً.", t.body, c.textPrimary)
            TypeSample("٤. نص ثانوي", "الساعة ${Ar.time(21, 0)} · ${Ar.duration(30)} · ${Ar.size(18L * 1024 * 1024)}", t.secondary.tabular(), c.textSecondary)
            TypeSample("٥. تسمية صغيرة", "مؤقت جدولي: ${Ar.digits("01:23:45")} · متصل الآن", t.caption.tabular(), c.textTertiary)
        }

        // 4. Spacing & Radii
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(r.lgShape)
                .background(c.surface)
                .padding(s.lg),
            verticalArrangement = Arrangement.spacedBy(s.md),
        ) {
            Text("المسافات والانحناءات", style = t.sectionTitle, color = c.textPrimary)
            Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                SpacingRow("xs", s.xs)
                SpacingRow("sm", s.sm)
                SpacingRow("md", s.md)
                SpacingRow("lg", s.lg)
                SpacingRow("xl", s.xl)
                SpacingRow("xxl", s.xxl)
            }
            Spacer(Modifier.height(s.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(s.sm),
            ) {
                RadiusTile("sm", r.sm, r.smShape, Modifier.weight(1f))
                RadiusTile("md", r.md, r.mdShape, Modifier.weight(1f))
                RadiusTile("lg", r.lg, r.lgShape, Modifier.weight(1f))
                RadiusTile("xl", r.xl, r.xlShape, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SurfaceSwatch(
    title: String,
    token: String,
    color: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val t = AppTheme.type
    Column(
        modifier = modifier
            .clip(r.mdShape)
            .background(color)
            .padding(vertical = s.md, horizontal = s.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(s.xs),
    ) {
        Text(title, style = t.caption, color = textColor)
        Text(token, style = t.caption, color = AppTheme.colors.textSecondary)
    }
}

@Composable
private fun ColorChip(
    label: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
) {
    val s = AppTheme.spacing
    val r = AppTheme.radius
    Box(
        modifier = modifier
            .clip(r.mdShape)
            .background(container)
            .padding(horizontal = s.md, vertical = s.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = AppTheme.type.secondary.semibold(), color = content)
    }
}

@Composable
private fun TypeSample(
    meta: String,
    sample: String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.xs)) {
        Text(meta, style = AppTheme.type.caption, color = AppTheme.colors.accent)
        Text(sample, style = style, color = color)
    }
}

@Composable
private fun SpacingRow(name: String, size: Dp) {
    val c = AppTheme.colors
    val r = AppTheme.radius
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$name (${Ar.num(size.value.toInt())}dp)",
            style = AppTheme.type.caption.tabular(),
            color = c.textSecondary,
            modifier = Modifier.width(84.dp),
        )
        Box(
            modifier = Modifier
                .width(size * 3)
                .height(AppTheme.spacing.sm)
                .clip(r.pillShape)
                .background(c.accent),
        )
    }
}

@Composable
private fun RadiusTile(
    name: String,
    radiusDp: Dp,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    Column(
        modifier = modifier
            .clip(shape)
            .background(c.surfaceLow)
            .padding(vertical = s.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = AppTheme.type.caption.semibold(), color = c.textPrimary)
        Text("${Ar.num(radiusDp.value.toInt())}dp", style = AppTheme.type.caption.tabular(), color = c.textSecondary)
    }
}

@Preview(name = "Design System — Light", showBackground = true, widthDp = 412)
@Composable
fun DesignSystemLightPreview() {
    RadioMinimalTheme(darkTheme = false) {
        DesignSystemSheet()
    }
}

@Preview(
    name = "Design System — Dark",
    showBackground = true,
    widthDp = 412,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun DesignSystemDarkPreview() {
    RadioMinimalTheme(darkTheme = true) {
        DesignSystemSheet()
    }
}

@Preview(name = "Design System — 1.3x Font", showBackground = true, widthDp = 412, fontScale = 1.3f)
@Composable
fun DesignSystemLargeFontPreview() {
    RadioMinimalTheme(darkTheme = false) {
        DesignSystemSheet()
    }
}
