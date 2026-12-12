package com.oforomar.radiorecorder.ui.screens.recordings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.ui.DownloadIcon
import com.oforomar.radiorecorder.ui.FolderIcon
import com.oforomar.radiorecorder.ui.ForwardIcon
import com.oforomar.radiorecorder.ui.PauseIcon
import com.oforomar.radiorecorder.ui.Player
import com.oforomar.radiorecorder.ui.RadioIcon
import com.oforomar.radiorecorder.ui.RewindIcon
import com.oforomar.radiorecorder.ui.clock
import com.oforomar.radiorecorder.ui.components.AppBadge
import com.oforomar.radiorecorder.ui.components.AppButton
import com.oforomar.radiorecorder.ui.components.AppButtonVariant
import com.oforomar.radiorecorder.ui.components.AppCard
import com.oforomar.radiorecorder.ui.components.AppCardTone
import com.oforomar.radiorecorder.ui.components.AppEmptyState
import com.oforomar.radiorecorder.ui.components.AppFloatingBar
import com.oforomar.radiorecorder.ui.components.AppScaffold
import com.oforomar.radiorecorder.ui.components.AppTopBar
import com.oforomar.radiorecorder.ui.components.AppTopBarAction
import com.oforomar.radiorecorder.ui.formatPlaybackSpeed
import com.oforomar.radiorecorder.ui.shareAudio
import com.oforomar.radiorecorder.ui.theme.AppMotion
import com.oforomar.radiorecorder.ui.theme.AppTheme
import com.oforomar.radiorecorder.ui.theme.semibold
import com.oforomar.radiorecorder.ui.theme.tabular
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.delay

/** Stateful route connecting [RecordingsViewModel] + [Player] to stateless [RecordingsScreen]. */
@Composable
fun RecordingsRoute(
    programId: Long,
    viewModel: RecordingsViewModel,
    player: Player,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val baseState by viewModel.uiState.collectAsState()
    var deleteFor by remember { mutableStateOf<Recording?>(null) }

    LaunchedEffect(programId) {
        viewModel.bindProgram(programId)
    }
    LaunchedEffect(viewModel) {
        viewModel.toasts.collect { msg -> Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.tick()
            delay(350)
        }
    }

    val state = baseState.copy(
        playback = RecordingsPlaybackState(
            currentUri = player.currentUri,
            playing = player.playing,
            positionMs = player.position,
            durationMs = player.duration,
            speed = player.speed,
        ),
    )

    RecordingsScreen(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refreshRemote,
        onPlayToggle = { rec ->
            if (!player.toggle(rec.uri)) {
                Toast.makeText(ctx, "الملف غير موجود — ربما حُذف من مدير الملفات", Toast.LENGTH_LONG).show()
            }
        },
        onShare = { rec -> shareAudio(ctx, rec.uri, rec.fileName) },
        onDeleteRequest = { deleteFor = it },
        onDownloadRemote = viewModel::downloadEpisode,
        onCancelDownload = viewModel::cancelDownload,
        onSeekTo = player::seekTo,
        onSkipBy = player::skipBy,
        onCycleSpeed = player::cycleSpeed,
        onClosePlayer = player::release,
    )

    deleteFor?.let { r ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            containerColor = AppTheme.colors.surfaceHigh,
            title = { Text("حذف التسجيل؟", style = AppTheme.type.sectionTitle) },
            text = {
                Text(
                    if (r.uri.isEmpty()) "سيُزال من القائمة." else "سيُحذف الملف «${r.fileName}» من الهاتف.",
                    style = AppTheme.type.body,
                    color = AppTheme.colors.textSecondary,
                )
            },
            confirmButton = {
                AppButton(
                    text = "حذف",
                    variant = AppButtonVariant.Destructive,
                    onClick = {
                        val target = r
                        deleteFor = null
                        if (player.currentUri == target.uri) player.release()
                        viewModel.deleteRecording(target)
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
 * Pure stateless Recordings screen built strictly from [AppTheme] tokens and `ui/components/`.
 * Handles Loading, Empty, Content, Error states plus docked NowPlayingBar.
 */
@Composable
fun RecordingsScreen(
    state: RecordingsUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPlayToggle: (Recording) -> Unit,
    onShare: (Recording) -> Unit,
    onDeleteRequest: (Recording) -> Unit,
    onDownloadRemote: (ServerEpisode) -> Unit,
    onCancelDownload: (String) -> Unit = {},
    onSeekTo: (Int) -> Unit,
    onSkipBy: (Int) -> Unit,
    onCycleSpeed: () -> Unit,
    onClosePlayer: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    val t = AppTheme.type

    AppScaffold(
        topBar = {
            AppTopBar(
                title = state.title,
                onBack = onBack,
                actions = {
                    AppTopBarAction(
                        icon = Icons.Default.Refresh,
                        contentDescription = "تحديث من الخادم",
                        onClick = onRefresh,
                        enabled = !state.loadingRemote,
                    )
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = state.activeRecording != null,
                enter = slideInVertically(AppMotion.slideSpring()) { it },
                exit = slideOutVertically(AppMotion.slideSpring()) { it },
            ) {
                state.activeRecording?.let { rec ->
                    AppFloatingBar {
                        DockedNowPlayingBar(
                            recording = rec,
                            playback = state.playback,
                            onPlayToggle = { onPlayToggle(rec) },
                            onSeekTo = onSeekTo,
                            onSkipBy = onSkipBy,
                            onCycleSpeed = onCycleSpeed,
                            onClose = onClosePlayer,
                        )
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.isInitialLoading -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = c.accent, trackColor = c.accentSoft)
                    Spacer(Modifier.height(s.lg))
                    Text("جارٍ التحقق من الحلقات على الخادم…", style = t.secondary, color = c.textSecondary)
                }
            }
            state.isFullError -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(s.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    AppEmptyState(
                        icon = Icons.Default.Warning,
                        title = "تعذّر تحميل الحلقات",
                        message = state.remoteError.orEmpty(),
                        isError = true,
                        actionLabel = "إعادة المحاولة",
                        onAction = onRefresh,
                    )
                }
            }
            state.isEmpty -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(s.lg),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppEmptyState(
                        icon = RadioIcon,
                        title = "لا توجد تسجيلات بعد",
                        message = "ستظهر هنا الحلقات بعد انتهاء موعد البرنامج وتوفرها على الخادم.",
                    )
                    state.locationBanner?.let { loc ->
                        Spacer(Modifier.height(s.md))
                        FolderBanner(text = loc, folderOk = state.folderOk)
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(s.lg),
                    verticalArrangement = Arrangement.spacedBy(s.md),
                ) {
                    state.locationBanner?.let { loc ->
                        item(key = "folder_banner") {
                            FolderBanner(text = loc, folderOk = state.folderOk)
                        }
                    }

                    if (!state.remoteError.isNullOrBlank()) {
                        item(key = "remote_error") {
                            AppCard(tone = AppCardTone.Error) {
                                Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                                    Text(
                                        text = "تعذّر تحديث حلقات الخادم",
                                        style = t.sectionTitle,
                                        color = c.onErrorSoft,
                                    )
                                    Text(state.remoteError, style = t.secondary, color = c.onErrorSoft)
                                    AppButton(
                                        text = "إعادة المحاولة",
                                        onClick = onRefresh,
                                        variant = AppButtonVariant.Text,
                                    )
                                }
                            }
                        }
                    }

                    if (state.localRecordings.isNotEmpty()) {
                        item(key = "local_header") {
                            Text(
                                text = "المحفوظة على الهاتف (${Ar.num(state.localRecordings.size)})",
                                style = t.secondary.semibold().tabular(),
                                color = c.accent,
                            )
                        }
                        items(state.localRecordings, key = { it.id }) { rec ->
                            val isCurrent = state.playback.currentUri == rec.uri && rec.uri.isNotEmpty()
                            LocalRecordingCard(
                                r = rec,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && state.playback.playing,
                                onPlay = { onPlayToggle(rec) },
                                onShare = { onShare(rec) },
                                onDelete = { onDeleteRequest(rec) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    if (state.loadingRemote) {
                        item(key = "loading_remote") {
                            AppCard(tone = AppCardTone.Subtle) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(sz.iconSm),
                                        strokeWidth = sz.hairline * 2,
                                        color = c.accent,
                                        trackColor = c.accentSoft,
                                    )
                                    Spacer(Modifier.width(s.md))
                                    Text(
                                        text = "جارٍ التحقق من الحلقات المتاحة على الخادم…",
                                        style = t.secondary,
                                        color = c.textSecondary,
                                    )
                                }
                            }
                        }
                    }

                    if (state.pendingRemote.isNotEmpty()) {
                        item(key = "remote_header") {
                            Text(
                                text = "متاحة للتحميل من الخادم (${Ar.num(state.pendingRemote.size)})",
                                style = t.secondary.semibold().tabular(),
                                color = c.accent,
                                modifier = Modifier.padding(top = s.xs),
                            )
                        }
                        items(state.pendingRemote, key = { it.episodeId }) { ep ->
                            RemoteEpisodeCard(
                                ep = ep,
                                downloadState = state.downloads[ep.episodeId],
                                onDownload = { onDownloadRemote(ep) },
                                onCancel = { onCancelDownload(ep.episodeId) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderBanner(text: String, folderOk: Boolean) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val sz = AppTheme.sizes
    AppCard(
        tone = if (folderOk) AppCardTone.Subtle else AppCardTone.Error,
        contentPadding = PaddingValues(horizontal = s.md, vertical = s.md),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.md),
        ) {
            Icon(
                imageVector = FolderIcon,
                contentDescription = null,
                tint = if (folderOk) c.accent else c.error,
                modifier = Modifier.size(sz.iconMd),
            )
            Text(
                text = text,
                style = AppTheme.type.caption,
                color = if (folderOk) c.textSecondary else c.onErrorSoft,
            )
        }
    }
}

@Composable
private fun LocalRecordingCard(
    r: Recording,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val rds = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current
    val failed = r.status == RecStatus.FAILED

    val tone = when {
        failed -> AppCardTone.Error
        isCurrent -> AppCardTone.Accent
        else -> AppCardTone.Default
    }

    AppCard(modifier = modifier, tone = tone) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.md),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (!failed) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(sz.buttonHeight)
                        .clip(rds.pillShape)
                        .background(if (isCurrent) c.accent else c.accentSoft)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPlay()
                        }
                        .semantics {
                            contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل"
                        },
                ) {
                    Icon(
                        imageVector = if (isPlaying) PauseIcon else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (isCurrent) c.onAccent else c.onAccentSoft,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(s.xs),
            ) {
                Text(
                    text = Ar.date(r.startedAt),
                    style = t.body.semibold(),
                    color = when {
                        failed -> c.onErrorSoft
                        isCurrent -> c.onAccentSoft
                        else -> c.textPrimary
                    },
                )
                Text(
                    text = recordingMeta(r),
                    style = t.secondary.tabular(),
                    color = when {
                        failed -> c.onErrorSoft
                        isCurrent -> c.onAccentSoft
                        else -> c.textSecondary
                    },
                )

                when (r.status) {
                    RecStatus.FAILED -> AppBadge(
                        text = r.error.ifEmpty { "فشل التحميل" },
                        containerColor = c.error.copy(alpha = 0.16f),
                        contentColor = c.onErrorSoft,
                    )
                    RecStatus.PARTIAL -> AppBadge(
                        text = "ناقص · انقطع ${Ar.minutes(maxOf(1, r.gapSec / 60))}",
                        containerColor = if (isCurrent) c.surface else c.surfaceLow,
                        contentColor = c.textSecondary,
                    )
                    RecStatus.STOPPED -> AppBadge(
                        text = "أُوقف يدوياً",
                        containerColor = if (isCurrent) c.surface else c.surfaceLow,
                        contentColor = c.textSecondary,
                    )
                    RecStatus.OK -> Unit
                }

                if (r.note.isNotEmpty()) {
                    Text(r.note, style = t.caption, color = c.textSecondary)
                }
            }

            if (!failed) {
                IconButton(onClick = onShare, modifier = Modifier.size(sz.minTouchTarget)) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = "مشاركة",
                        tint = if (isCurrent) c.onAccentSoft else c.textSecondary,
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(sz.minTouchTarget)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "حذف",
                    tint = if (failed) c.onErrorSoft else c.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun RemoteEpisodeCard(
    ep: ServerEpisode,
    downloadState: EpisodeDownloadUi?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type

    AppCard(modifier = modifier, tone = AppCardTone.Subtle) {
        Column(verticalArrangement = Arrangement.spacedBy(s.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
                Text(Ar.date(ep.startEpochMs), style = t.body.semibold(), color = c.textPrimary)
                Text(
                    text = "الساعة ${Ar.time(ep.hour, ep.minute)} · ${Ar.duration(ep.durationMin)} · ${Ar.size(ep.bytes)}",
                    style = t.secondary.tabular(),
                    color = c.textSecondary,
                )
                if (ep.status == RecStatus.PARTIAL) {
                    AppBadge(
                        text = "ناقص · انقطع ${Ar.minutes(maxOf(1, ep.gapSec / 60))}",
                        containerColor = c.surface,
                        contentColor = c.textSecondary,
                    )
                }
            }
            if (downloadState == null) {
                AppButton(
                    text = "تحميل الحلقة",
                    onClick = onDownload,
                    variant = AppButtonVariant.Secondary,
                    icon = DownloadIcon,
                    enabled = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(s.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(s.sm),
                    ) {
                        Text(
                            text = formatEpisodeDownloadLabel(downloadState),
                            style = t.secondary.semibold().tabular(),
                            color = c.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        AppButton(
                            text = "إلغاء",
                            onClick = onCancel,
                            variant = AppButtonVariant.Text,
                        )
                    }
                    if (!downloadState.queued) {
                        val fraction = downloadState.progressFraction
                        if (fraction != null) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                color = c.accent,
                                trackColor = c.accentSoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(sz.progressHeight)
                                    .clip(r.pillShape),
                            )
                        } else {
                            LinearProgressIndicator(
                                color = c.accent,
                                trackColor = c.accentSoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(sz.progressHeight)
                                    .clip(r.pillShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockedNowPlayingBar(
    recording: Recording,
    playback: RecordingsPlaybackState,
    onPlayToggle: () -> Unit,
    onSeekTo: (Int) -> Unit,
    onSkipBy: (Int) -> Unit,
    onCycleSpeed: () -> Unit,
    onClose: () -> Unit,
) {
    val c = AppTheme.colors
    val s = AppTheme.spacing
    val r = AppTheme.radius
    val sz = AppTheme.sizes
    val t = AppTheme.type
    val haptics = LocalHapticFeedback.current

    Column(verticalArrangement = Arrangement.spacedBy(s.xs)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = Ar.date(recording.startedAt),
                    style = t.body.semibold(),
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "الساعة ${Ar.time(recording.startedAt)}",
                    style = t.caption.tabular(),
                    color = c.textSecondary,
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(r.pillShape)
                    .background(c.accentSoft)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCycleSpeed()
                    }
                    .heightIn(min = sz.minTouchTarget)
                    .padding(horizontal = s.md)
                    .semantics { contentDescription = "سرعة التشغيل ${formatPlaybackSpeed(playback.speed)}" },
            ) {
                Text(
                    text = formatPlaybackSpeed(playback.speed),
                    style = t.secondary.semibold().tabular(),
                    color = c.onAccentSoft,
                )
            }

            IconButton(onClick = onClose, modifier = Modifier.size(sz.minTouchTarget)) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق المشغل", tint = c.textSecondary)
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (playback.durationMs > 0) {
                    Slider(
                        value = playback.positionMs.toFloat().coerceIn(0f, playback.durationMs.toFloat()),
                        onValueChange = { onSeekTo(it.toInt()) },
                        valueRange = 0f..playback.durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = c.accent,
                            activeTrackColor = c.accent,
                            inactiveTrackColor = c.surfaceLow,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(clock(playback.positionMs), style = t.caption.tabular(), color = c.textSecondary)
                        Spacer(Modifier.weight(1f))
                        Text(clock(playback.durationMs), style = t.caption.tabular(), color = c.textSecondary)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(s.lg, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = s.xs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(s.xs),
                        modifier = Modifier
                            .clip(r.mdShape)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSkipBy(-15_000)
                            }
                            .heightIn(min = sz.minTouchTarget)
                            .padding(horizontal = s.md)
                            .semantics { contentDescription = "ترجيع ١٥ ثانية" },
                    ) {
                        Icon(RewindIcon, contentDescription = null, tint = c.accent, modifier = Modifier.size(sz.iconSm))
                        Text("${Ar.num(15)} ث", style = t.body.semibold().tabular(), color = c.accent)
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(sz.primaryButtonHeight)
                            .clip(r.pillShape)
                            .background(c.accent)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPlayToggle()
                            }
                            .semantics {
                                contentDescription = if (playback.playing) "إيقاف مؤقت" else "تشغيل"
                            },
                    ) {
                        Icon(
                            imageVector = if (playback.playing) PauseIcon else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = c.onAccent,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(s.xs),
                        modifier = Modifier
                            .clip(r.mdShape)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSkipBy(15_000)
                            }
                            .heightIn(min = sz.minTouchTarget)
                            .padding(horizontal = s.md)
                            .semantics { contentDescription = "تقديم ١٥ ثانية" },
                    ) {
                        Text("${Ar.num(15)} ث", style = t.body.semibold().tabular(), color = c.accent)
                        Icon(ForwardIcon, contentDescription = null, tint = c.accent, modifier = Modifier.size(sz.iconSm))
                    }
                }
            }
        }
    }
}

private fun recordingMeta(r: Recording): String {
    val start = Ar.time(r.startedAt)
    if (r.status == RecStatus.FAILED) return "الساعة $start"
    val minutes = ((r.endedAt - r.startedAt) / 60_000).toInt().coerceAtLeast(1)
    return "الساعة $start · ${Ar.duration(minutes)} · ${Ar.size(r.bytes)}"
}
