package com.oforomar.radiorecorder.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import com.oforomar.radiorecorder.ui.MinusIcon
import com.oforomar.radiorecorder.ui.components.AppButton
import com.oforomar.radiorecorder.ui.components.AppButtonVariant
import com.oforomar.radiorecorder.ui.components.AppCard
import com.oforomar.radiorecorder.ui.components.AppCardTone
import com.oforomar.radiorecorder.ui.components.AppFloatingBar
import com.oforomar.radiorecorder.ui.components.AppListRow
import com.oforomar.radiorecorder.ui.components.AppScaffold
import com.oforomar.radiorecorder.ui.components.AppTextField
import com.oforomar.radiorecorder.ui.components.AppTopBar
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.tabular
import com.oforomar.radiorecorder.util.Ar

/** Stateful route connecting [SettingsViewModel] to stateless [SettingsScreen]. */
@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadFromRepo()
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.Toast -> Toast.makeText(ctx, event.message, Toast.LENGTH_SHORT).show()
                SettingsEvent.Saved -> onBack()
            }
        }
    }

    SettingsScreen(
        state = state,
        onBack = onBack,
        onServerUrlChange = viewModel::onServerUrlChange,
        onResetServerUrl = viewModel::onResetServerUrl,
        onApiTokenChange = viewModel::onApiTokenChange,
        onToggleShowToken = viewModel::onToggleShowToken,
        onTestConnection = viewModel::onTestConnection,
        onWifiOnlyChange = viewModel::onWifiOnlyChange,
        onDecreaseLead = viewModel::onDecreaseLead,
        onIncreaseLead = viewModel::onIncreaseLead,
        onDecreaseTrail = viewModel::onDecreaseTrail,
        onIncreaseTrail = viewModel::onIncreaseTrail,
        onSave = viewModel::onSave,
    )
}

/**
 * Pure stateless Settings screen built strictly from [AppTheme] tokens and `ui/components/`.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onServerUrlChange: (String) -> Unit,
    onResetServerUrl: () -> Unit,
    onApiTokenChange: (String) -> Unit,
    onToggleShowToken: () -> Unit,
    onTestConnection: () -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onDecreaseLead: () -> Unit,
    onIncreaseLead: () -> Unit,
    onDecreaseTrail: () -> Unit,
    onIncreaseTrail: () -> Unit,
    onSave: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    AppScaffold(
        topBar = { AppTopBar(title = "الإعدادات", onBack = onBack) },
        bottomBar = {
            AppFloatingBar(modifier = Modifier.imePadding()) {
                AppButton(
                    text = "حفظ الإعدادات",
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.lg, vertical = s.md),
            verticalArrangement = Arrangement.spacedBy(s.xl),
        ) {
            // 1. Server Connection
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("اتصال الخادم", style = t.sectionTitle, color = c.textPrimary)
                AppCard(tone = AppCardTone.Default) {
                    Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                        AppTextField(
                            value = state.serverUrl,
                            onValueChange = onServerUrlChange,
                            label = "رابط الخادم",
                            ltr = true,
                            isError = state.urlError,
                            supportingText = if (state.urlError) {
                                "أدخل رابطاً صحيحاً يبدأ بـ \u2066https://\u2069 أو \u2066http://\u2069"
                            } else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                        if (state.canResetUrl) {
                            AppButton(
                                text = "استعادة الرابط الافتراضي",
                                onClick = onResetServerUrl,
                                variant = AppButtonVariant.Text,
                            )
                        }

                        AppTextField(
                            value = state.apiToken,
                            onValueChange = onApiTokenChange,
                            label = "رمز الخادم (API Token)",
                            placeholder = "أدخل رمز الوصول",
                            ltr = true,
                            visualTransformation = if (state.showToken) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailing = {
                                AppButton(
                                    text = if (state.showToken) "إخفاء" else "إظهار",
                                    onClick = onToggleShowToken,
                                    variant = AppButtonVariant.Text,
                                )
                            },
                        )

                        AppButton(
                            text = if (state.testingConnection) "جارٍ الاختبار…" else "اختبار الاتصال",
                            onClick = onTestConnection,
                            variant = AppButtonVariant.Secondary,
                            enabled = state.canTestConnection,
                            loading = state.testingConnection,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        state.testResult?.let { result ->
                            AppCard(
                                tone = if (result.success) AppCardTone.Success else AppCardTone.Error,
                                contentPadding = PaddingValues(horizontal = s.md, vertical = s.sm),
                            ) {
                                Text(
                                    text = result.message,
                                    style = t.secondary,
                                    color = if (result.success) c.onSuccessSoft else c.onErrorSoft,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Downloads over Wi-Fi only
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("التنزيل التلقائي", style = t.sectionTitle, color = c.textPrimary)
                AppCard(tone = AppCardTone.Default) {
                    AppListRow(
                        title = "التحميل التلقائي عبر الواي فاي فقط",
                        subtitle = "يوفر باقة الهاتف أثناء تنزيل الحلقات في الخلفية.",
                        trailing = {
                            Switch(
                                checked = state.wifiOnlySync,
                                onCheckedChange = { enabled ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onWifiOnlyChange(enabled)
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = "التحميل التلقائي عبر الواي فاي فقط"
                                },
                            )
                        },
                    )
                }
            }

            // 3. Lead & Trail clipping padding
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("دقائق الأمان عند قصّ الحلقات", style = t.sectionTitle, color = c.textPrimary)
                PaddingStepperCard(
                    title = "قبل بداية البرنامج",
                    valueText = if (state.leadMin == 0) "بدون" else Ar.minutes(state.leadMin),
                    canDecrease = state.leadMin > 0,
                    canIncrease = state.leadMin < 10,
                    onDecrease = onDecreaseLead,
                    onIncrease = onIncreaseLead,
                )
                PaddingStepperCard(
                    title = "بعد نهاية البرنامج",
                    valueText = if (state.trailMin == 0) "بدون" else Ar.minutes(state.trailMin),
                    canDecrease = state.trailMin > 0,
                    canIncrease = state.trailMin < 15,
                    onDecrease = onDecreaseTrail,
                    onIncrease = onIncreaseTrail,
                )
                AppCard(tone = AppCardTone.Accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                        Text(
                            text = formatPaddingPreview(state.leadMin, state.trailMin),
                            style = t.secondary.tabular(),
                            color = c.onAccentSoft,
                        )
                        Text(
                            text = "الدقائق الإضافية تحمي من تأخر البث ومن البرامج التي تطول عن موعدها عند قصّ الحلقة من الخادم.",
                            style = t.caption,
                            color = c.onAccentSoft,
                        )
                    }
                }
            }

            // 4. Default storage info
            AppCard(tone = AppCardTone.Subtle) {
                Text(
                    text = "التسجيلات تُحفظ افتراضياً في: الموسيقى › إذاعة القرآن › اسم البرنامج.\nلاختيار مجلد آخر لبرنامج، افتح قائمة البرنامج «⋮» ← «تعديل البرنامج» ثم «مكان الحفظ».",
                    style = t.caption,
                    color = c.textSecondary,
                )
            }

            Spacer(Modifier.height(s.sm))
        }
    }
}

@Composable
private fun PaddingStepperCard(
    title: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    AppCard(tone = AppCardTone.Default) {
        Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
            Text(title, style = t.secondary, color = c.textSecondary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(sz.minTouchTarget)
                        .clip(r.mdShape)
                        .background(if (canDecrease) c.accentSoft else c.surfaceLow)
                        .clickable(enabled = canDecrease) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDecrease()
                        }
                        .semantics { contentDescription = "إنقاص $title" },
                ) {
                    Icon(
                        imageVector = MinusIcon,
                        contentDescription = null,
                        tint = if (canDecrease) c.onAccentSoft else c.textTertiary,
                    )
                }

                Text(
                    text = valueText,
                    style = t.sectionTitle.tabular(),
                    color = c.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(sz.minTouchTarget)
                        .clip(r.mdShape)
                        .background(if (canIncrease) c.accentSoft else c.surfaceLow)
                        .clickable(enabled = canIncrease) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onIncrease()
                        }
                        .semantics { contentDescription = "زيادة $title" },
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = if (canIncrease) c.onAccentSoft else c.textTertiary,
                    )
                }
            }
        }
    }
}
