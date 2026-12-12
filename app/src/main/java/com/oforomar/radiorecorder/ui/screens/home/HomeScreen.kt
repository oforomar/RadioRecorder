package com.oforomar.radiorecorder.ui.screens.home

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.ui.ClockIcon
import com.oforomar.radiorecorder.ui.LivePulseDot
import com.oforomar.radiorecorder.ui.RadioIcon
import com.oforomar.radiorecorder.ui.TimePickerDialog
import com.oforomar.radiorecorder.ui.components.AppBadge
import com.oforomar.radiorecorder.ui.components.AppButton
import com.oforomar.radiorecorder.ui.components.AppButtonVariant
import com.oforomar.radiorecorder.ui.components.AppCard
import com.oforomar.radiorecorder.ui.components.AppCardTone
import com.oforomar.radiorecorder.ui.components.AppEmptyState
import com.oforomar.radiorecorder.ui.components.AppScaffold
import com.oforomar.radiorecorder.ui.components.AppTopBar
import com.oforomar.radiorecorder.ui.components.AppTopBarAction
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.medium
import com.oforomar.radiorecorder.ui.theme.semibold
import com.oforomar.radiorecorder.ui.theme.tabular
import com.oforomar.radiorecorder.util.Ar

/** Stateful route connecting [HomeViewModel] to the stateless [HomeScreen]. */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    resumeTick: Int,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onRecordings: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var timeEditFor by remember { mutableStateOf<Program?>(null) }
    var deleteFor by remember { mutableStateOf<Program?>(null) }

    LaunchedEffect(resumeTick) {
        viewModel.onResume()
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg -> snackbar.showSnackbar(msg) }
    }

    HomeScreen(
        state = state,
        snackbarHostState = snackbar,
        onAdd = onAdd,
        onSettings = onSettings,
        onSyncNow = { viewModel.syncNow(onNeedsSettings = onSettings) },
        onCancelSync = viewModel::cancelSync,
        onDismissError = viewModel::dismissError,
        onTimeClick = { timeEditFor = it },
        onToggle = viewModel::toggleEnabled,
        onRecordings = onRecordings,
        onEdit = onEdit,
        onDelete = { deleteFor = it },
        onTestServer = viewModel::testServer,
        onDismissServerCheck = viewModel::dismissServerCheck,
    )

    timeEditFor?.let { program ->
        TimePickerDialog(
            hour = program.hour,
            minute = program.minute,
            title = "موعد «${program.name}» (بتوقيت القاهرة)",
            onDismiss = { timeEditFor = null },
            onConfirm = { h, m ->
                timeEditFor = null
                viewModel.updateTime(program, h, m)
            },
        )
    }

    deleteFor?.let { program ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            containerColor = AppTheme.colors.surfaceHigh,
            title = { Text("حذف «${program.name}»؟", style = AppTheme.type.sectionTitle) },
            text = {
                Text(
                    "لن تُحمَّل حلقات هذا البرنامج تلقائياً بعد الآن. التسجيلات المحفوظة تبقى على الهاتف.",
                    style = AppTheme.type.body,
                    color = AppTheme.colors.textSecondary,
                )
            },
            confirmButton = {
                AppButton(
                    text = "حذف",
                    variant = AppButtonVariant.Destructive,
                    onClick = {
                        viewModel.deleteProgram(program.id)
                        deleteFor = null
                    },
                )
            },
            dismissButton = {
                AppButton(
                    text = "إلغاء",
                    variant = AppButtonVariant.Text,
                    onClick = { deleteFor = null },
                )
            },
        )
    }
}

/**
 * Pure stateless Home screen built exclusively from [AppTheme] tokens and `ui/components/`.
 * Handles Loading, Empty, Content, and Error states cleanly.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState? = null,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onCancelSync: () -> Unit = {},
    onDismissError: () -> Unit,
    onTimeClick: (Program) -> Unit,
    onToggle: (Program, Boolean) -> Unit,
    onRecordings: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Program) -> Unit,
    onTestServer: () -> Unit,
    onDismissServerCheck: () -> Unit,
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
                title = "مسجّل إذاعة القرآن",
                subtitle = "${Ar.digits("98.2")} FM · القاهرة",
                centered = true,
                actions = {
                    AppTopBarAction(
                        icon = Icons.Default.Refresh,
                        contentDescription = "مزامنة الآن",
                        onClick = onSyncNow,
                        enabled = !state.syncStatus.syncing && !state.isLoading,
                    )
                    AppTopBarAction(
                        icon = Icons.Default.Settings,
                        contentDescription = "الإعدادات",
                        onClick = onSettings,
                    )
                },
            )
        },
        floatingActionButton = {
            // Strictly one filled primary action per screen: FAB only when content list is shown.
            if (!state.isLoading && state.programs.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAdd()
                    },
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    shape = r.lgShape,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("إضافة برنامج", style = t.body.semibold()) },
                    modifier = Modifier.heightIn(min = sz.primaryButtonHeight),
                )
            }
        },
        snackbarHostState = snackbarHostState,
    ) { padding ->
        if (state.isLoading) {
            HomeLoadingState(modifier = Modifier.fillMaxSize().padding(padding))
            return@AppScaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = s.lg,
                end = s.lg,
                top = s.sm,
                bottom = if (state.programs.isNotEmpty()) sz.fabBottomClearance else s.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(s.md),
        ) {
            if (state.needsToken) {
                item(key = "token_setup") {
                    TokenSetupBanner(
                        onSettings = onSettings,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (state.syncStatus.syncing) {
                item(key = "sync_banner") {
                    SyncProgressBanner(
                        syncStatus = state.syncStatus,
                        onCancel = onCancelSync,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            val error = state.errorMessage
            if (!error.isNullOrBlank() && state.programs.isNotEmpty()) {
                item(key = "error_banner") {
                    HomeErrorBanner(
                        message = error,
                        onRetry = onSyncNow,
                        onDismiss = onDismissError,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (state.isEmpty) {
                item(key = "empty_or_error_state") {
                    if (!error.isNullOrBlank()) {
                        AppEmptyState(
                            icon = Icons.Default.Warning,
                            title = "تعذّر تحديث الحلقات",
                            message = error,
                            isError = true,
                            actionLabel = "إعادة المحاولة",
                            onAction = onSyncNow,
                        )
                    } else {
                        AppEmptyState(
                            icon = RadioIcon,
                            title = "سجّل برامجك المفضلة تلقائياً",
                            message = "اختر برامجك من جدول إذاعة القرآن الكريم والأرشيف. الخادم يسجّل الإذاعة على مدار الساعة ويحمّل لك حلقاتك تلقائياً.",
                            actionLabel = "تصفّح جدول الإذاعة",
                            actionIcon = Icons.Default.Add,
                            onAction = onAdd,
                        )
                    }
                }
            }

            items(state.programs, key = { it.program.id }) { item ->
                HomeProgramCard(
                    item = item,
                    onTimeClick = { onTimeClick(item.program) },
                    onToggle = { enabled -> onToggle(item.program, enabled) },
                    onRecordings = { onRecordings(item.program.id) },
                    onEdit = { onEdit(item.program.id) },
                    onDelete = { onDelete(item.program) },
                    modifier = Modifier.animateItem(),
                )
            }

            if (!state.needsToken) {
                item(key = "server_check") {
                    ServerCheckRow(
                        checking = state.checkingServer,
                        onTest = onTestServer,
                    )
                }
            }
        }
    }

    state.serverCheckResult?.let { result ->
        ServerStatusDialog(result = result, onDismiss = onDismissServerCheck)
    }
}

@Composable
private fun HomeLoadingState(modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    Column(
        modifier = modifier.padding(horizontal = s.lg, vertical = s.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            color = c.accent,
            trackColor = c.accentSoft,
        )
        Spacer(Modifier.height(s.lg))
        Text(
            text = "جارٍ تحميل برامجك…",
            style = AppTheme.type.secondary,
            color = c.textSecondary,
        )
    }
}

@Composable
private fun TokenSetupBanner(
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    AppCard(modifier = modifier, tone = AppCardTone.Subtle) {
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "إعداد الاتصال بالخادم",
                    style = t.sectionTitle,
                    color = c.textPrimary,
                )
                AppBadge(text = "خطوة مطلوبة")
            }
            Text(
                text = "أدخل رمز الخادم (API Token) في الإعدادات لبدء تحميل حلقات برامجك تلقائياً.",
                style = t.secondary,
                color = c.textSecondary,
            )
            AppButton(
                text = "فتح الإعدادات",
                onClick = onSettings,
                variant = AppButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SyncProgressBanner(
    syncStatus: HomeSyncStatus,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val detail = formatSyncProgressDetail(syncStatus)

    AppCard(modifier = modifier, tone = AppCardTone.Accent) {
        Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(s.sm),
            ) {
                LivePulseDot(color = c.accent, size = s.sm)
                Column(modifier = Modifier.weight(1f)) {
                    val titleText = if (syncStatus.currentTitle.isNotEmpty()) {
                        if (syncStatus.totalToDownload > 1) {
                            "جارٍ تحميل «${syncStatus.currentTitle}» (${Ar.num(syncStatus.downloadedCount + 1)}/${Ar.num(syncStatus.totalToDownload)})…"
                        } else {
                            "جارٍ تحميل «${syncStatus.currentTitle}»…"
                        }
                    } else {
                        "جارٍ مزامنة الحلقات من الخادم…"
                    }
                    Text(
                        text = titleText,
                        style = t.body.semibold(),
                        color = c.onAccentSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = t.caption.tabular(),
                            color = c.onAccentSoft,
                        )
                    }
                }
                AppButton(
                    text = "إيقاف",
                    onClick = onCancel,
                    variant = AppButtonVariant.Text,
                )
            }
            val fraction = syncStatus.progressFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    color = c.accent,
                    trackColor = c.accent.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sz.progressHeight)
                        .clip(r.pillShape),
                )
            } else {
                LinearProgressIndicator(
                    color = c.accent,
                    trackColor = c.accent.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sz.progressHeight)
                        .clip(r.pillShape),
                )
            }
        }
    }
}

@Composable
private fun HomeErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    AppCard(modifier = modifier, tone = AppCardTone.Error) {
        Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
            Text(
                text = "تعذّرت المزامنة",
                style = t.sectionTitle,
                color = c.onErrorSoft,
            )
            Text(
                text = message,
                style = t.secondary,
                color = c.onErrorSoft,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(s.sm)) {
                AppButton(
                    text = "إعادة المحاولة",
                    onClick = onRetry,
                    variant = AppButtonVariant.Text,
                )
                AppButton(
                    text = "إخفاء",
                    onClick = onDismiss,
                    variant = AppButtonVariant.Text,
                )
            }
        }
    }
}

@Composable
private fun HomeProgramCard(
    item: HomeProgramItem,
    onTimeClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRecordings: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    val p = item.program
    val dim = !p.enabled
    var menuOpen by remember { mutableStateOf(false) }

    AppCard(
        modifier = modifier,
        tone = if (dim) AppCardTone.Subtle else AppCardTone.Default,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            // Header: title + toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = p.name,
                    style = t.sectionTitle,
                    color = if (dim) c.textSecondary else c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = s.sm),
                )
                Switch(
                    checked = p.enabled,
                    onCheckedChange = { enabled ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggle(enabled)
                    },
                    modifier = Modifier.semantics {
                        contentDescription = if (p.enabled) "إيقاف تحميل ${p.name}" else "تفعيل تحميل ${p.name}"
                    },
                )
            }

            // Broadcast time badge (tappable for timed programs, calm non-interactive pill when awaiting schedule)
            Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(s.md),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (p.awaitingSchedule) {
                        AppBadge(
                            text = item.primaryTimeText,
                            containerColor = if (dim) c.background else c.accentSoft,
                            contentColor = if (dim) c.textSecondary else c.onAccentSoft,
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(s.sm),
                            modifier = Modifier
                                .clip(r.mdShape)
                                .background(if (dim) c.background else c.surfaceLow)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTimeClick()
                                }
                                .heightIn(min = sz.minTouchTarget)
                                .padding(horizontal = s.md, vertical = s.sm)
                                .semantics { contentDescription = "تغيير موعد ${p.name}" },
                        ) {
                            Text(
                                text = item.primaryTimeText,
                                style = t.screenTitle.tabular(),
                                color = if (dim) c.textSecondary else c.accent,
                            )
                            Icon(
                                imageVector = ClockIcon,
                                contentDescription = null,
                                tint = if (dim) c.textTertiary else c.accent,
                                modifier = Modifier.size(sz.iconSm),
                            )
                        }
                    }

                    Text(
                        text = item.subtitleText,
                        style = t.secondary.tabular(),
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                }

                item.secondaryTimeText?.let { cairoNote ->
                    Text(
                        text = cairoNote,
                        style = t.caption.tabular(),
                        color = if (dim) c.textTertiary else c.textSecondary,
                    )
                }
            }

            Text(
                text = item.statusLabel,
                style = if (dim) t.secondary else t.secondary.medium(),
                color = if (dim) c.textTertiary else c.textPrimary,
            )

            if (item.folderProblem) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(r.mdShape)
                        .background(c.errorSoft)
                        .padding(horizontal = s.md, vertical = s.sm),
                ) {
                    Text(
                        text = "مجلد الحفظ المختار لم يعد متاحاً — سيُحفظ في المجلد الافتراضي. افتح «تعديل» لتغييره.",
                        style = t.caption,
                        color = c.onErrorSoft,
                    )
                }
            }

            // Action bar: Secondary recordings CTA + overflow menu separating destructive delete
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(s.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                AppButton(
                    text = "التسجيلات (${Ar.num(item.recordingCount)})",
                    onClick = onRecordings,
                    variant = AppButtonVariant.Secondary,
                    icon = Icons.Default.PlayArrow,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            menuOpen = true
                        },
                        modifier = Modifier.size(sz.minTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "خيارات ${p.name}",
                            tint = c.textSecondary,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = c.surfaceHigh,
                    ) {
                        DropdownMenuItem(
                            text = { Text("تعديل البرنامج", style = t.body, color = c.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = c.textPrimary) },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("حذف البرنامج", style = t.body, color = c.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = c.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerCheckRow(
    checking: Boolean,
    onTest: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type

    AppCard(
        tone = AppCardTone.Subtle,
        onClick = if (checking) null else onTest,
        clickDescription = "اختبار الاتصال بالخادم",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (checking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(sz.iconSm),
                    strokeWidth = sz.hairline * 2,
                    color = c.accent,
                )
                Spacer(Modifier.width(s.sm))
                Text("جارٍ فحص الخادم…", style = t.body.semibold(), color = c.accent)
            } else {
                Icon(
                    imageVector = RadioIcon,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(sz.iconSm),
                )
                Spacer(Modifier.width(s.sm))
                Text("اختبار الاتصال بالخادم", style = t.body.semibold(), color = c.accent)
            }
        }
    }
}

@Composable
private fun ServerStatusDialog(
    result: HomeServerCheckResult,
    onDismiss: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val t = AppTheme.type

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceHigh,
        title = {
            Text(
                text = if (result.success) "حالة الخادم" else "تعذّر الاتصال بالخادم",
                style = t.sectionTitle,
                color = c.textPrimary,
            )
        },
        text = {
            val st = result.status
            if (result.success && st != null) {
                Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
                    AppBadge(
                        text = if (st.connected) "البث المباشر متصل ويسجّل الآن" else "البث المباشر غير متصل حالياً",
                        containerColor = if (st.connected) c.successSoft else c.errorSoft,
                        contentColor = if (st.connected) c.onSuccessSoft else c.onErrorSoft,
                        leading = if (st.connected) {
                            { LivePulseDot(color = c.success, size = s.sm) }
                        } else null,
                    )
                    if (!st.connected && st.lastError.isNotBlank()) {
                        Text(st.lastError, style = t.caption, color = c.error)
                    }
                    Text(
                        text = "أيام الأرشيف المتاحة: ${Ar.num(st.archiveDays)}",
                        style = t.secondary.tabular(),
                        color = c.textPrimary,
                    )
                    if (st.freeDiskBytes > 0) {
                        Text(
                            text = "المساحة المتاحة على الخادم: ${Ar.size(st.freeDiskBytes)}",
                            style = t.secondary.tabular(),
                            color = c.textPrimary,
                        )
                    }
                }
            } else {
                Text(result.errorMessage, style = t.secondary, color = c.textSecondary)
            }
        },
        confirmButton = {
            AppButton(text = "حسناً", variant = AppButtonVariant.Text, onClick = onDismiss)
        },
    )
}
