package com.oforomar.radiorecorder.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import com.oforomar.radiorecorder.ui.RadioIcon
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
import com.oforomar.radiorecorder.util.Ar

/** Showcase Sheet 1: AppTopBar, AppButton, AppCard, AppTextField. */
@Composable
fun ComponentKitControlsSheet(modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.background)
            .padding(bottom = s.xl),
        verticalArrangement = Arrangement.spacedBy(s.xl),
    ) {
        AppTopBar(
            title = "مسجّل إذاعة القرآن",
            subtitle = "${Ar.digits("98.2")} FM · القاهرة",
            centered = true,
            actions = {
                AppTopBarAction(Icons.Default.Refresh, "مزامنة", {})
                AppTopBarAction(Icons.Default.Settings, "الإعدادات", {})
            },
        )

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = s.lg),
            verticalArrangement = Arrangement.spacedBy(s.xl),
        ) {
            // Buttons
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("الأزرار", style = t.sectionTitle, color = c.textPrimary)
                AppButton("تصفّح جدول الإذاعة", {}, icon = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
                AppButton("التسجيلات (${Ar.num(4)})", {}, variant = AppButtonVariant.Secondary, icon = Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth())
                AppButton("إضافة برنامج بوقت يدوي", {}, variant = AppButtonVariant.Text, modifier = Modifier.fillMaxWidth())
            }

            // Cards (borderless tonal separation)
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("البطاقات", style = t.sectionTitle, color = c.textPrimary)
                AppCard {
                    Text("بطاقة افتراضية", style = t.sectionTitle)
                    Text("تعتمد على التدرّج اللوني والمساحات البيضاء فقط.", style = t.secondary, color = c.textSecondary)
                }
                AppCard(tone = AppCardTone.Accent) {
                    Text("جارٍ مزامنة الحلقات من الخادم…", style = t.body)
                }
                AppCard(tone = AppCardTone.Error) {
                    Text("مجلد الحفظ المختار لم يعد متاحاً.", style = t.secondary)
                }
            }

            // Inputs
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("حقول الإدخال", style = t.sectionTitle, color = c.textPrimary)
                AppTextField(
                    value = "قرآن الفجر",
                    onValueChange = {},
                    placeholder = "ابحث عن برنامج…",
                    leadingIcon = Icons.Default.Search,
                    showClearButton = true,
                )
                AppTextField(
                    value = "",
                    onValueChange = {},
                    label = "اسم البرنامج",
                    placeholder = "مثال: قرآن الفجر",
                    supportingText = "اكتب اسماً للبرنامج",
                    isError = true,
                )
            }
        }
    }
}

/** Showcase Sheet 2: AppListRow, AppBadge, AppSheet, AppEmptyState, AppFloatingBar. */
@Composable
fun ComponentKitSurfacesSheet(modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.background),
        verticalArrangement = Arrangement.spacedBy(s.xl),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = s.lg)
                .padding(top = s.lg),
            verticalArrangement = Arrangement.spacedBy(s.xl),
        ) {
            // List rows
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("صفوف القوائم", style = t.sectionTitle, color = c.textPrimary)
                AppCard {
                    AppListRow(
                        title = "قرآن الفجر",
                        subtitle = "${Ar.time(5, 15)} · ${Ar.duration(45)}",
                        caption = "متاح للتحميل الفوري · ${Ar.size(18L * 1024 * 1024)}",
                        tabularSubtitle = true,
                        trailing = {
                            AppBadge(
                                text = "مضاف",
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                leading = {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = c.onAccent,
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
                        subtitle = "الساعة ${Ar.time(21, 0)} · ${Ar.duration(30)} · ${Ar.size(12L * 1024 * 1024)}",
                        tabularSubtitle = true,
                        leading = {
                            Box(
                                modifier = Modifier
                                    .size(AppTheme.sizes.minTouchTarget)
                                    .clip(AppTheme.radius.pillShape)
                                    .background(c.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل", tint = c.onAccent)
                            }
                        },
                    )
                }
            }

            // Empty State
            AppEmptyState(
                icon = RadioIcon,
                title = "لا توجد تسجيلات بعد",
                message = "ستظهر هنا الحلقات بعد انتهاء موعد البرنامج وتوفرها على الخادم.",
            )
        }

        // Bottom Sheet Frame
        AppSheetPreviewFrame(
            title = "بريد الإسلام",
            subtitle = "${Ar.time(21, 0)} · ${Ar.duration(30)}",
        ) {
            AppButton("إضافة للتحميل التلقائي", {}, modifier = Modifier.fillMaxWidth())
            AppButton(
                text = "تحميل هذه الحلقة الآن (${Ar.size(12L * 1024 * 1024)})",
                onClick = {},
                variant = AppButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Preview(name = "Component Kit Controls — Light", showBackground = true, widthDp = 412)
@Composable
fun ComponentKitControlsLightPreview() {
    RadioMinimalTheme(darkTheme = false) { ComponentKitControlsSheet() }
}

@Preview(
    name = "Component Kit Controls — Dark",
    showBackground = true,
    widthDp = 412,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ComponentKitControlsDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { ComponentKitControlsSheet() }
}

@Preview(name = "Component Kit Surfaces — Light", showBackground = true, widthDp = 412)
@Composable
fun ComponentKitSurfacesLightPreview() {
    RadioMinimalTheme(darkTheme = false) { ComponentKitSurfacesSheet() }
}

@Preview(
    name = "Component Kit Surfaces — Dark",
    showBackground = true,
    widthDp = 412,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ComponentKitSurfacesDarkPreview() {
    RadioMinimalTheme(darkTheme = true) { ComponentKitSurfacesSheet() }
}
