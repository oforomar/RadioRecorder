package com.oforomar.radiorecorder.ui.screens.schedule

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.ui.DownloadIcon
import com.oforomar.radiorecorder.ui.FolderIcon
import com.oforomar.radiorecorder.ui.LivePulseDot
import com.oforomar.radiorecorder.ui.RadioIcon
import com.oforomar.radiorecorder.ui.components.AppBadge
import com.oforomar.radiorecorder.ui.components.AppButton
import com.oforomar.radiorecorder.ui.components.AppButtonVariant
import com.oforomar.radiorecorder.ui.components.AppCard
import com.oforomar.radiorecorder.ui.components.AppCardTone
import com.oforomar.radiorecorder.ui.components.AppEmptyState
import com.oforomar.radiorecorder.ui.components.AppFloatingBar
import com.oforomar.radiorecorder.ui.components.AppListRow
import com.oforomar.radiorecorder.ui.components.AppScaffold
import com.oforomar.radiorecorder.ui.components.AppSheet
import com.oforomar.radiorecorder.ui.components.AppTextField
import com.oforomar.radiorecorder.ui.components.AppTopBar
import com.oforomar.radiorecorder.ui.components.AppTopBarAction
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.semibold
import com.oforomar.radiorecorder.ui.theme.tabular
import com.oforomar.radiorecorder.util.Ar

/** Stateful route connecting [ScheduleViewModel] to the stateless [ScheduleScreen]. */
@Composable
fun ScheduleRoute(
    viewModel: ScheduleViewModel,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        viewModel.onFolderPicked(tree)
    }

    LaunchedEffect(Unit) {
        viewModel.onOpen()
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ScheduleEvent.Toast -> Toast.makeText(ctx, event.message, Toast.LENGTH_LONG).show()
                ScheduleEvent.SavedAndDone -> onDone()
            }
        }
    }

    ScheduleScreen(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::onRefresh,
        onQueryChange = viewModel::onQueryChange,
        onSelectDate = viewModel::onSelectDate,
        onSwitchToAllPrograms = viewModel::onSwitchToAllPrograms,
        onSelectItem = viewModel::onSelectItem,
        onWatchByName = viewModel::onOpenWatchByName,
        onCustomTime = onCustomTime,
        onDismissSheet = viewModel::onDismissSheet,
        onSaveSubscription = viewModel::onSaveSubscription,
        onSaveWatchByName = viewModel::onSaveWatchByName,
        onDownloadEpisodeNow = viewModel::onDownloadEpisodeNow,
        onToggleFolderOptions = viewModel::onToggleFolderOptions,
        onToggleLockDays = viewModel::onToggleLockDays,
        onPickFolder = {
            val uri = (state.sheet?.folderUri ?: state.watchSheet?.folderUri).orEmpty()
            pickFolder.launch(if (uri.isEmpty()) Folders.musicInitialUri else Uri.parse(uri))
        },
        onResetFolder = viewModel::onResetFolder,
    )
}

/**
 * Pure stateless Schedule, deduplicated Server Catalog ("كل البرامج"), and 30-day Archive picker
 * built strictly from [AppTheme] tokens and `ui/components/`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectDate: (String) -> Unit,
    onSwitchToAllPrograms: () -> Unit = {},
    onSelectItem: (ScheduleItem) -> Unit,
    onWatchByName: () -> Unit = {},
    onCustomTime: () -> Unit,
    onDismissSheet: () -> Unit,
    onSaveSubscription: () -> Unit,
    onSaveWatchByName: () -> Unit = {},
    onDownloadEpisodeNow: () -> Unit,
    onToggleFolderOptions: () -> Unit,
    onToggleLockDays: () -> Unit = {},
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type

    AppScaffold(
        topBar = {
            AppTopBar(
                title = "جدول البرامج والأرشيف",
                onBack = onBack,
                actions = {
                    AppTopBarAction(
                        icon = Icons.Default.Refresh,
                        contentDescription = "تحديث الجدول",
                        onClick = onRefresh,
                        enabled = !state.isLoading && !state.isRefreshing,
                    )
                },
            )
        },
        bottomBar = {
            AppFloatingBar {
                AppButton(
                    text = "إضافة برنامج بوقت يدوي",
                    onClick = onCustomTime,
                    variant = AppButtonVariant.Text,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = s.lg),
        ) {
            AppTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = "ابحث عن برنامج…",
                leadingIcon = Icons.Default.Search,
                showClearButton = true,
            )

            if (state.dateOptions.size > 1) {
                Spacer(Modifier.height(s.md))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(s.sm),
                ) {
                    state.dateOptions.forEach { option ->
                        ArchiveDatePill(
                            option = option,
                            onClick = { onSelectDate(option.isoDate) },
                        )
                    }
                }
            }

            if (state.hasFeed) {
                Spacer(Modifier.height(s.md))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val baseCountText = when {
                        state.isCatalogMode -> "كل البرامج المتاحة (${Ar.num(state.totalFilteredCount)} برنامج)"
                        state.dateLabel.isNotEmpty() -> "جدول ${state.dateLabel} (${Ar.num(state.totalFilteredCount)} برنامج)"
                        else -> "${Ar.num(state.totalFilteredCount)} برنامج"
                    }
                    Text(
                        text = if (state.showCairoTzHint) "$baseCountText · بتوقيت القاهرة" else baseCountText,
                        style = t.caption.tabular(),
                        color = c.textSecondary,
                    )
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(sz.iconSm),
                            strokeWidth = sz.hairline * 2,
                            color = c.accent,
                            trackColor = c.accentSoft,
                        )
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank() && state.hasFeed) {
                Spacer(Modifier.height(s.sm))
                AppCard(
                    tone = AppCardTone.Error,
                    contentPadding = PaddingValues(horizontal = s.md, vertical = s.sm),
                ) {
                    Text(
                        text = state.errorMessage,
                        style = t.caption,
                        color = c.onErrorSoft,
                    )
                }
            }

            Spacer(Modifier.height(s.md))

            when {
                state.isLoading -> {
                    ScheduleLoadingState(modifier = Modifier.fillMaxSize())
                }
                state.isFullError -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AppEmptyState(
                            icon = Icons.Default.Warning,
                            title = "تعذّر تحميل الجدول",
                            message = state.errorMessage.orEmpty(),
                            isError = true,
                            actionLabel = "إعادة المحاولة",
                            onAction = onRefresh,
                        )
                    }
                }
                state.isEmpty -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val trimmedQuery = state.query.trim()
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(s.md),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            when {
                                !state.isSearching -> {
                                    AppEmptyState(
                                        icon = RadioIcon,
                                        title = "لا توجد برامج مطابقة",
                                        message = "لم تصل بيانات جدول هذا اليوم بعد.",
                                        actionLabel = "تحديث",
                                        onAction = onRefresh,
                                    )
                                }
                                state.canSearchAllPrograms -> {
                                    AppEmptyState(
                                        icon = RadioIcon,
                                        title = "لا توجد نتائج في هذا اليوم",
                                        message = "لم يُذع «$trimmedQuery» في هذا اليوم — ابحث عنه في كل البرامج المتاحة على الخادم.",
                                        actionLabel = "البحث في كل البرامج",
                                        onAction = onSwitchToAllPrograms,
                                    )
                                    if (state.canWatchByName) {
                                        AppButton(
                                            text = "مراقبة البرنامج فور ظهوره",
                                            onClick = onWatchByName,
                                            variant = AppButtonVariant.Secondary,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                                state.canWatchByName -> {
                                    AppEmptyState(
                                        icon = RadioIcon,
                                        title = "غير موجود في الجدول حالياً",
                                        message = "فعّل المراقبة التلقائية لـ«$trimmedQuery» ليُحمَّل فور ظهوره في الجدول.",
                                        actionLabel = "مراقبة البرنامج تلقائياً",
                                        onAction = onWatchByName,
                                    )
                                    AppButton(
                                        text = "مسح البحث",
                                        onClick = { onQueryChange("") },
                                        variant = AppButtonVariant.Text,
                                    )
                                }
                                else -> {
                                    AppEmptyState(
                                        icon = RadioIcon,
                                        title = "لا توجد برامج مطابقة",
                                        message = "هذا البرنامج مضاف بالفعل في قائمتك، أو جرّب كلمة بحث أخرى.",
                                        actionLabel = "مسح البحث",
                                        onAction = { onQueryChange("") },
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = s.xl),
                        verticalArrangement = Arrangement.spacedBy(s.sm),
                    ) {
                        if (state.isSearching) {
                            items(state.flatItems, key = { it.key }) { row ->
                                ScheduleItemCard(
                                    row = row,
                                    onClick = { onSelectItem(row.item) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            if (state.canWatchByName) {
                                item(key = "watch_by_name") {
                                    AppCard(
                                        tone = AppCardTone.Subtle,
                                        onClick = onWatchByName,
                                        clickDescription = "مراقبة البرنامج تلقائياً",
                                    ) {
                                        AppListRow(
                                            title = "مراقبة «${state.query.trim()}» تلقائياً",
                                            subtitle = "غير موجود بالاسم الكامل؟ سيُحمَّل فور ظهوره في الجدول.",
                                        )
                                    }
                                }
                            }
                        } else {
                            state.periodGroups.forEach { group ->
                                item(key = "header_${group.period.name}") {
                                    Text(
                                        text = group.period.title,
                                        style = t.secondary.semibold(),
                                        color = c.accent,
                                        modifier = Modifier.padding(top = s.sm, bottom = s.xs),
                                    )
                                }
                                items(group.items, key = { it.key }) { row ->
                                    ScheduleItemCard(
                                        row = row,
                                        onClick = { onSelectItem(row.item) },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.sheet?.let { sheet ->
        val baseSub = formatItemTimeAndDuration(sheet.item, sheet.isCatalogMode)
        AppSheet(
            onDismissRequest = onDismissSheet,
            title = sheet.item.title,
            subtitle = if (state.showCairoTzHint) "$baseSub · بتوقيت القاهرة" else baseSub,
        ) {
            ScheduleItemSheetBody(
                sheet = sheet,
                onSaveSubscription = onSaveSubscription,
                onDownloadEpisodeNow = onDownloadEpisodeNow,
                onToggleFolderOptions = onToggleFolderOptions,
                onToggleLockDays = onToggleLockDays,
                onPickFolder = onPickFolder,
                onResetFolder = onResetFolder,
            )
        }
    }

    state.watchSheet?.let { watch ->
        AppSheet(
            onDismissRequest = onDismissSheet,
            title = watch.name,
            subtitle = "مراقبة تلقائية من الجدول",
        ) {
            WatchByNameSheetBody(
                watch = watch,
                onSaveWatchByName = onSaveWatchByName,
                onToggleFolderOptions = onToggleFolderOptions,
                onPickFolder = onPickFolder,
                onResetFolder = onResetFolder,
            )
        }
    }
}

@Composable
internal fun ScheduleItemSheetBody(
    sheet: ScheduleSheetState,
    onSaveSubscription: () -> Unit,
    onDownloadEpisodeNow: () -> Unit,
    onToggleFolderOptions: () -> Unit,
    onToggleLockDays: () -> Unit = {},
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    if (sheet.item.observedDays != 0) {
        Text(
            text = "أيام الإذاعة: ${Ar.days(sheet.item.observedDays)}",
            style = t.secondary,
            color = c.textSecondary,
        )
    }

    if (sheet.isCatalogMode && !sheet.item.airsToday) {
        AppCard(
            tone = AppCardTone.Subtle,
            contentPadding = PaddingValues(horizontal = s.md, vertical = s.sm),
        ) {
            Text(
                text = "لا يُذاع اليوم — سيُحمَّل تلقائياً فور توفر حلقة جديدة.",
                style = t.caption,
                color = c.textSecondary,
            )
        }
    }

    // Single primary filled CTA inside the sheet.
    AppButton(
        text = if (sheet.existing == null) "إضافة للتحميل التلقائي" else "حفظ التعديلات",
        onClick = onSaveSubscription,
        enabled = !sheet.downloadingNow,
        modifier = Modifier.fillMaxWidth(),
    )

    if (sheet.item.available && sheet.item.episodeId.isNotEmpty()) {
        val dlLabel = when {
            sheet.downloadingNow && sheet.downloadProgress != null -> {
                val pct = (sheet.downloadProgress * 100f).toInt().coerceIn(0, 100)
                "جارٍ التحميل · ${Ar.num(pct)}٪"
            }
            sheet.downloadingNow -> "جارٍ التحميل…"
            sheet.isCatalogMode && sheet.item.bytes > 0 -> "تحميل أحدث حلقة الآن (${Ar.size(sheet.item.bytes)})"
            sheet.isCatalogMode -> "تحميل أحدث حلقة الآن"
            sheet.item.bytes > 0 -> "تحميل هذه الحلقة الآن (${Ar.size(sheet.item.bytes)})"
            else -> "تحميل هذه الحلقة الآن"
        }
        AppButton(
            text = dlLabel,
            onClick = onDownloadEpisodeNow,
            variant = AppButtonVariant.Secondary,
            icon = DownloadIcon,
            loading = sheet.downloadingNow,
            enabled = !sheet.downloadingNow,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    val optionsLabel = when {
        sheet.showFolderOptions && sheet.canLockToObservedDays -> "إخفاء خيارات الحفظ والأيام"
        sheet.showFolderOptions -> "إخفاء خيارات مجلد الحفظ"
        sheet.canLockToObservedDays -> "خيارات مجلد الحفظ والأيام"
        else -> "اختيار مجلد حفظ مخصص"
    }
    AppButton(
        text = optionsLabel,
        onClick = onToggleFolderOptions,
        variant = AppButtonVariant.Text,
        icon = if (sheet.showFolderOptions) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
        enabled = !sheet.downloadingNow,
        modifier = Modifier.fillMaxWidth(),
    )

    AnimatedVisibility(visible = sheet.showFolderOptions) {
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            if (sheet.canLockToObservedDays) {
                AppCard(
                    tone = AppCardTone.Subtle,
                    onClick = onToggleLockDays,
                    clickDescription = "قصر التحميل على هذه الأيام فقط",
                ) {
                    AppListRow(
                        title = "قصر التحميل على هذه الأيام فقط",
                        subtitle = if (sheet.lockToObservedDays) {
                            "سيُحمَّل فقط في: ${Ar.days(sheet.item.observedDays)}."
                        } else {
                            "تلقائي: يتابع البرنامج في أي يوم يظهر فيه بالجدول."
                        },
                        trailing = {
                            Switch(
                                checked = sheet.lockToObservedDays,
                                onCheckedChange = null,
                            )
                        },
                    )
                }
            }
            ScheduleFolderOptionsBlock(
                folderUri = sheet.folderUri,
                folderLabel = sheet.folderLabel,
                folderOk = sheet.folderOk,
                onPickFolder = onPickFolder,
                onResetFolder = onResetFolder,
            )
        }
    }
}

@Composable
internal fun WatchByNameSheetBody(
    watch: ScheduleWatchSheetState,
    onSaveWatchByName: () -> Unit,
    onToggleFolderOptions: () -> Unit,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
) {
    val c = AppTheme.colors
    val t = AppTheme.type

    Text(
        text = "لا يظهر هذا البرنامج في الجدول حالياً (مثل البرامج الموسمية أو الرمضانية). عند تفعيل المراقبة سنحمّل حلقاته تلقائياً فور ظهوره.",
        style = t.secondary,
        color = c.textSecondary,
    )
    AppButton(
        text = "تفعيل المراقبة والتحميل التلقائي",
        onClick = onSaveWatchByName,
        modifier = Modifier.fillMaxWidth(),
    )
    AppButton(
        text = if (watch.showFolderOptions) "إخفاء خيارات مجلد الحفظ" else "اختيار مجلد حفظ مخصص",
        onClick = onToggleFolderOptions,
        variant = AppButtonVariant.Text,
        icon = if (watch.showFolderOptions) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
        modifier = Modifier.fillMaxWidth(),
    )
    AnimatedVisibility(visible = watch.showFolderOptions) {
        ScheduleFolderOptionsBlock(
            folderUri = watch.folderUri,
            folderLabel = watch.folderLabel,
            folderOk = watch.folderOk,
            onPickFolder = onPickFolder,
            onResetFolder = onResetFolder,
        )
    }
}

@Composable
private fun ScheduleFolderOptionsBlock(
    folderUri: String,
    folderLabel: String,
    folderOk: Boolean,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val hasProblem = folderUri.isNotEmpty() && !folderOk

    Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
        AppCard(
            tone = if (hasProblem) AppCardTone.Error else AppCardTone.Subtle,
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
                    tint = if (hasProblem) c.error else c.accent,
                    modifier = Modifier.size(sz.iconMd),
                )
                Text(
                    text = folderLabel,
                    style = t.body.merge(TextStyle(textDirection = TextDirection.Content)),
                    color = if (hasProblem) c.onErrorSoft else c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "تغيير",
                    style = t.secondary.semibold(),
                    color = if (hasProblem) c.error else c.accent,
                )
            }
        }
        Text(
            text = when {
                folderUri.isEmpty() -> "المجلد الافتراضي. اضغط لاختيار مجلد آخر."
                hasProblem -> "هذا المجلد لم يعد متاحاً — اختر مجلداً آخر، وإلا ستُحفظ الحلقات في المجلد الافتراضي."
                else -> "تُحفظ تسجيلات هذا البرنامج مباشرة في هذا المجلد."
            },
            style = t.caption,
            color = if (hasProblem) c.error else c.textSecondary,
        )
        if (folderUri.isNotEmpty()) {
            AppButton(
                text = "الرجوع إلى المجلد الافتراضي",
                onClick = onResetFolder,
                variant = AppButtonVariant.Text,
            )
        }
    }
}

@Composable
private fun ArchiveDatePill(
    option: ArchiveDateOption,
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
            .background(if (option.selected) c.accentSoft else c.surfaceLow)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .heightIn(min = sz.minTouchTarget)
            .padding(horizontal = s.lg, vertical = s.sm)
            .semantics { selected = option.selected },
    ) {
        Text(
            text = option.label,
            style = if (option.selected) t.secondary.semibold().tabular() else t.secondary.tabular(),
            color = if (option.selected) c.onAccentSoft else c.textSecondary,
        )
    }
}

@Composable
private fun ScheduleItemCard(
    row: ScheduleRowItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val item = row.item

    AppCard(
        modifier = modifier,
        tone = if (row.added) AppCardTone.Accent else AppCardTone.Default,
        onClick = onClick,
        clickDescription = item.title,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
            if (row.onAirNow) {
                AppBadge(
                    text = "على الهواء الآن",
                    containerColor = c.successSoft,
                    contentColor = c.onSuccessSoft,
                    leading = { LivePulseDot(color = c.success, size = s.sm) },
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                AppListRow(
                    title = item.title,
                    subtitle = row.subtitle,
                    caption = if (item.available) {
                        if (item.bytes > 0) "متاح للتحميل الفوري · ${Ar.size(item.bytes)}"
                        else "متاح للتحميل الفوري"
                    } else null,
                    captionColor = if (row.added) c.onAccentSoft else c.accent,
                    tabularSubtitle = true,
                    trailing = if (row.added) {
                        {
                            AppBadge(
                                text = "مضاف",
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                leading = {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = c.onAccent,
                                        modifier = Modifier.size(sz.iconSm),
                                    )
                                },
                            )
                        }
                    } else null,
                )
                if (!row.daysLine.isNullOrBlank()) {
                    Text(
                        text = row.daysLine,
                        style = t.caption,
                        color = c.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleLoadingState(modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            color = c.accent,
            trackColor = c.accentSoft,
        )
        Spacer(Modifier.height(s.lg))
        Text(
            text = "جارٍ تحميل جدول الإذاعة…",
            style = AppTheme.type.secondary,
            color = c.textSecondary,
        )
    }
}
