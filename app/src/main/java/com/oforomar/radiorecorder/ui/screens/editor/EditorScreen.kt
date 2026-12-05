package com.oforomar.radiorecorder.ui.screens.editor

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.ui.ClockIcon
import com.oforomar.radiorecorder.ui.FolderIcon
import com.oforomar.radiorecorder.ui.MinusIcon
import com.oforomar.radiorecorder.ui.TimePickerDialog
import com.oforomar.radiorecorder.ui.components.AppButton
import com.oforomar.radiorecorder.ui.components.AppButtonVariant
import com.oforomar.radiorecorder.ui.components.AppCard
import com.oforomar.radiorecorder.ui.components.AppCardTone
import com.oforomar.radiorecorder.ui.components.AppFloatingBar
import com.oforomar.radiorecorder.ui.components.AppScaffold
import com.oforomar.radiorecorder.ui.components.AppTextField
import com.oforomar.radiorecorder.ui.components.AppTopBar
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.semibold
import com.oforomar.radiorecorder.ui.theme.tabular
import com.oforomar.radiorecorder.util.Ar
import java.time.DayOfWeek

/** Stateful route connecting [EditorViewModel] to stateless [EditorScreen]. */
@Composable
fun EditorRoute(
    programId: Long?,
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        viewModel.onFolderPicked(tree)
    }

    LaunchedEffect(programId) {
        viewModel.bind(programId)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is EditorEvent.Toast -> Toast.makeText(ctx, event.message, Toast.LENGTH_LONG).show()
                EditorEvent.Saved -> onSaved()
            }
        }
    }

    EditorScreen(
        state = state,
        onBack = {
            viewModel.onExit()
            onBack()
        },
        onNameChange = viewModel::onNameChange,
        onOpenTimePicker = viewModel::onOpenTimePicker,
        onDismissTimePicker = viewModel::onDismissTimePicker,
        onConfirmTime = viewModel::onConfirmTime,
        onDecreaseDuration = viewModel::onDecreaseDuration,
        onIncreaseDuration = viewModel::onIncreaseDuration,
        onSelectDuration = viewModel::onSelectDuration,
        onSelectAllDays = viewModel::onSelectAllDays,
        onSelectSpecificDays = viewModel::onSelectSpecificDays,
        onToggleDay = viewModel::onToggleDay,
        onPickFolder = {
            val uri = state.folderUri
            pickFolder.launch(if (uri.isEmpty()) Folders.musicInitialUri else Uri.parse(uri))
        },
        onResetFolder = viewModel::onResetFolder,
        onSave = viewModel::onSave,
    )
}

/**
 * Pure stateless Program Editor screen built strictly from [AppTheme] tokens and `ui/components/`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    state: EditorUiState,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onOpenTimePicker: () -> Unit,
    onDismissTimePicker: () -> Unit,
    onConfirmTime: (Int, Int) -> Unit,
    onDecreaseDuration: () -> Unit,
    onIncreaseDuration: () -> Unit,
    onSelectDuration: (Int) -> Unit,
    onSelectAllDays: () -> Unit,
    onSelectSpecificDays: () -> Unit,
    onToggleDay: (DayOfWeek) -> Unit,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onSave: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    AppScaffold(
        topBar = {
            AppTopBar(
                title = if (state.isNew) "برنامج جديد" else "تعديل البرنامج",
                onBack = onBack,
            )
        },
        bottomBar = {
            AppFloatingBar(modifier = Modifier.imePadding()) {
                AppButton(
                    text = if (state.isNew) "إضافة البرنامج" else "حفظ التعديلات",
                    onClick = onSave,
                    enabled = !state.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { padding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = c.accent, trackColor = c.accentSoft)
            }
            return@AppScaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.lg, vertical = s.md),
            verticalArrangement = Arrangement.spacedBy(s.xl),
        ) {
            // 1. Program name
            Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                Text("اسم البرنامج", style = t.sectionTitle, color = c.textPrimary)
                AppTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    placeholder = "مثال: قرآن الفجر",
                    isError = state.nameError,
                    supportingText = if (state.nameError) "اكتب اسماً للبرنامج" else "يُحفظ التسجيل بهذا الاسم",
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                )
            }

            // 2. Broadcast time (Cairo)
            Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                Text("موعد البرنامج (بتوقيت القاهرة)", style = t.sectionTitle, color = c.textPrimary)
                AppCard(
                    tone = AppCardTone.Default,
                    onClick = onOpenTimePicker,
                    clickDescription = "تغيير موعد البرنامج",
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(s.md),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = ClockIcon,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(sz.iconMd),
                        )
                        if (state.awaitingSchedule) {
                            Text(
                                text = "يُحدَّد تلقائياً من الجدول",
                                style = t.body.semibold(),
                                color = c.accent,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "تحديد يدوي",
                                style = t.secondary.semibold(),
                                color = c.accent,
                            )
                        } else {
                            Text(
                                text = Ar.time(state.hour, state.minute),
                                style = t.screenTitle.tabular(),
                                color = c.accent,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "تغيير",
                                style = t.secondary.semibold(),
                                color = c.accent,
                            )
                        }
                    }
                }
            }

            // 3. Duration stepper + presets (hidden while awaiting automatic schedule discovery)
            if (!state.awaitingSchedule) {
                Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                    Text("مدة التسجيل", style = t.sectionTitle, color = c.textPrimary)
                    AppCard(tone = AppCardTone.Default) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            StepperIconBox(
                                icon = MinusIcon,
                                contentDescription = "إنقاص المدة",
                                enabled = state.durationMin > 5,
                                onClick = onDecreaseDuration,
                            )
                            Text(
                                text = Ar.duration(state.durationMin),
                                style = t.sectionTitle.tabular(),
                                color = c.textPrimary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                            StepperIconBox(
                                icon = Icons.Default.Add,
                                contentDescription = "زيادة المدة",
                                enabled = state.durationMin < 600,
                                onClick = onIncreaseDuration,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(s.sm),
                        verticalArrangement = Arrangement.spacedBy(s.sm),
                    ) {
                        listOf(15, 30, 45, 60, 90, 120).forEach { mins ->
                            TonalSelectablePill(
                                label = Ar.duration(mins),
                                selected = state.durationMin == mins,
                                onClick = { onSelectDuration(mins) },
                            )
                        }
                    }
                }
            }

            // 4. Days
            Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                Text("أيام التسجيل", style = t.sectionTitle, color = c.textPrimary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(s.sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    DayModeOption(
                        label = "كل يوم",
                        selected = !state.specificDays,
                        onSelect = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAllDays()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    DayModeOption(
                        label = "أيام محددة",
                        selected = state.specificDays,
                        onSelect = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectSpecificDays()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                AnimatedVisibility(visible = state.specificDays) {
                    Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(s.sm),
                            verticalArrangement = Arrangement.spacedBy(s.sm),
                        ) {
                            Ar.week.forEach { day ->
                                val selected = (state.days and day.bit()) != 0
                                TonalSelectablePill(
                                    label = Ar.dayName(day),
                                    selected = selected,
                                    onClick = { onToggleDay(day) },
                                )
                            }
                        }
                        if (state.daysError) {
                            Text(
                                text = "اختر يوماً واحداً على الأقل",
                                style = t.caption,
                                color = c.error,
                            )
                        }
                    }
                }
            }

            // 5. Save folder
            Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                Text("مكان الحفظ", style = t.sectionTitle, color = c.textPrimary)
                val folderProblem = state.folderUri.isNotEmpty() && !state.folderOk
                AppCard(
                    tone = if (folderProblem) AppCardTone.Error else AppCardTone.Default,
                    onClick = onPickFolder,
                    clickDescription = "تغيير مجلد الحفظ",
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(s.md),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = FolderIcon,
                            contentDescription = null,
                            tint = if (folderProblem) c.error else c.accent,
                            modifier = Modifier.size(sz.iconMd),
                        )
                        Text(
                            text = state.folderLabel,
                            style = t.body.merge(TextStyle(textDirection = TextDirection.Content)),
                            color = if (folderProblem) c.onErrorSoft else c.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "تغيير",
                            style = t.secondary.semibold(),
                            color = if (folderProblem) c.error else c.accent,
                        )
                    }
                }
                Text(
                    text = when {
                        state.folderUri.isEmpty() -> "المجلد الافتراضي. اضغط لاختيار مجلد آخر لهذا البرنامج."
                        folderProblem -> "هذا المجلد لم يعد متاحاً — اختر مجلداً آخر، وإلا ستُحفظ التسجيلات في المجلد الافتراضي."
                        else -> "تُحفظ تسجيلات هذا البرنامج مباشرة في هذا المجلد."
                    },
                    style = t.caption,
                    color = if (folderProblem) c.error else c.textSecondary,
                )
                if (state.folderUri.isNotEmpty()) {
                    AppButton(
                        text = "الرجوع إلى المجلد الافتراضي",
                        onClick = onResetFolder,
                        variant = AppButtonVariant.Text,
                    )
                }
            }

            Spacer(Modifier.height(s.sm))
        }
    }

    if (state.showTimePicker) {
        TimePickerDialog(
            hour = if (state.awaitingSchedule) 21 else state.hour,
            minute = if (state.awaitingSchedule) 0 else state.minute,
            title = "موعد البرنامج (بتوقيت القاهرة)",
            onDismiss = onDismissTimePicker,
            onConfirm = onConfirmTime,
        )
    }
}

@Composable
private fun StepperIconBox(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = AppTheme.colors
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val haptics = LocalHapticFeedback.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sz.minTouchTarget)
            .clip(r.mdShape)
            .background(if (enabled) c.accentSoft else c.surfaceLow)
            .clickable(enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) c.onAccentSoft else c.textTertiary,
        )
    }
}

@Composable
private fun TonalSelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(r.pillShape)
            .background(if (selected) c.accentSoft else c.surfaceLow)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .heightIn(min = sz.minTouchTarget)
            .padding(horizontal = s.lg, vertical = s.sm)
            .semantics { this.selected = selected },
    ) {
        Text(
            text = label,
            style = if (selected) t.secondary.semibold().tabular() else t.secondary.tabular(),
            color = if (selected) c.onAccentSoft else c.textSecondary,
        )
    }
}

@Composable
private fun DayModeOption(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(s.xs),
        modifier = modifier
            .clip(r.mdShape)
            .background(if (selected) c.accentSoft else c.surface)
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .heightIn(min = sz.minTouchTarget)
            .padding(horizontal = s.md, vertical = s.sm),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(
            text = label,
            style = if (selected) t.body.semibold() else t.body,
            color = if (selected) c.onAccentSoft else c.textPrimary,
        )
    }
}
