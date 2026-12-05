package com.oforomar.radiorecorder.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.model.ServerEpisode
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(programId: Long, player: Player, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val programs by Repo.programs.collectAsState()
    val all by Repo.recordings.collectAsState()
    val list = remember(all, programId) { all.filter { it.programId == programId } }
    val program = programs.firstOrNull { it.id == programId }
    val title = program?.name ?: list.firstOrNull()?.programName ?: "التسجيلات"
    var folderOk by remember { mutableStateOf(true) }
    LaunchedEffect(program?.folderUri) {
        val uri = program?.folderUri.orEmpty()
        folderOk = if (uri.isEmpty()) true else withContext(Dispatchers.IO) { Folders.isAvailable(ctx, uri) }
    }
    val location = program?.let {
        (if (folderOk) "تُحفظ في: " else "المجلد المختار غير متاح — تُحفظ مؤقتاً في: ") +
            Folders.labelFor(it.name, if (folderOk) it.folderUri else "")
    }

    var remoteEpisodes by remember { mutableStateOf<List<ServerEpisode>>(emptyList()) }
    var loadingRemote by remember { mutableStateOf(false) }
    var downloadingId by remember { mutableStateOf<String?>(null) }

    fun loadRemote() {
        val p = program ?: return
        if (Repo.apiToken.isBlank()) return
        scope.launch {
            loadingRemote = true
            remoteEpisodes = withContext(Dispatchers.IO) {
                runCatching {
                    if (p.scheduleId.isNotEmpty()) {
                        ServerClient.fetchEpisodes(
                            scheduleId = p.scheduleId,
                            title = p.name,
                            slotMinutes = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute,
                            days = 30,
                            leadMin = Repo.leadMin,
                            trailMin = Repo.trailMin,
                        )
                    } else {
                        EpisodeSync.customOccurrences(
                            program = p,
                            nowMs = System.currentTimeMillis(),
                            daysBack = 14,
                            leadMin = Repo.leadMin,
                            trailMin = Repo.trailMin,
                        ).mapNotNull { occ ->
                            val st = runCatching { ServerClient.fetchClipStatus(occ.fromMs, occ.toMs) }.getOrNull()
                                ?: return@mapNotNull null
                            if (!st.available) return@mapNotNull null
                            ServerEpisode(
                                episodeId = occ.remoteId,
                                scheduleId = "",
                                title = p.name,
                                airDate = occ.airDate.toString(),
                                hour = p.hour,
                                minute = p.minute,
                                durationMin = p.durationMin,
                                startEpochMs = occ.fromMs,
                                endEpochMs = occ.toMs,
                                bytes = st.bytes,
                                gapSec = st.gapSec,
                                status = st.status,
                            )
                        }
                    }
                }.getOrDefault(emptyList())
            }
            loadingRemote = false
        }
    }

    LaunchedEffect(program?.id) { loadRemote() }

    val downloadedRemoteIds = remember(list) {
        list.asSequence().filter { it.uri.isNotEmpty() && it.remoteId.isNotEmpty() }.map { it.remoteId }.toSet()
    }
    val pendingRemote = remember(remoteEpisodes, downloadedRemoteIds) {
        remoteEpisodes.filterNot { it.episodeId in downloadedRemoteIds }
    }

    val activeRecording = remember(list, player.currentUri) {
        val uri = player.currentUri
        if (uri.isNullOrEmpty()) null else list.firstOrNull { it.uri == uri }
    }

    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.tick()
            delay(350)
        }
    }

    var deleteFor by remember { mutableStateOf<Recording?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = { loadRemote() }, enabled = !loadingRemote) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث من الخادم")
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = activeRecording != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                activeRecording?.let { rec ->
                    NowPlayingBar(
                        recording = rec,
                        player = player,
                        onClose = { player.release() },
                    )
                }
            }
        },
    ) { padding ->
        if (list.isEmpty() && pendingRemote.isEmpty() && !loadingRemote) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                ) {
                    Icon(
                        RadioIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text("لا توجد تسجيلات بعد", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "ستظهر هنا الحلقات بعد انتهاء موعد البرنامج وتوفرها على الخادم.",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                location?.let {
                    Spacer(Modifier.height(18.dp))
                    FolderLocationBanner(text = it, folderOk = folderOk)
                }
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            location?.let {
                item(key = "folder_banner") {
                    FolderLocationBanner(text = it, folderOk = folderOk)
                }
            }

            if (list.isNotEmpty()) {
                item(key = "local_header") {
                    SectionHeader(
                        text = "المحفوظة على الهاتف (${Ar.num(list.size)})",
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(list, key = { it.id }) { r ->
                    RecordingRow(
                        r = r,
                        isCurrent = player.currentUri == r.uri && r.uri.isNotEmpty(),
                        isPlaying = player.currentUri == r.uri && player.playing,
                        onPlay = {
                            if (!player.toggle(r.uri)) {
                                Toast.makeText(ctx, "الملف غير موجود — ربما حُذف من مدير الملفات", Toast.LENGTH_LONG).show()
                            }
                        },
                        onShare = { shareAudio(ctx, r.uri, r.fileName) },
                        onDelete = { deleteFor = r },
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (loadingRemote) {
                item(key = "loading_remote") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "جارٍ التحقق من الحلقات المتاحة على الخادم…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (pendingRemote.isNotEmpty() && program != null) {
                item(key = "remote_header") {
                    SectionHeader(
                        text = "متاحة للتحميل من الخادم (${Ar.num(pendingRemote.size)})",
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(pendingRemote, key = { it.episodeId }) { ep ->
                    RemoteEpisodeRow(
                        ep = ep,
                        downloading = downloadingId == ep.episodeId,
                        enabled = downloadingId == null,
                        onDownload = {
                            scope.launch {
                                downloadingId = ep.episodeId
                                val res = if (program.scheduleId.isNotEmpty()) {
                                    EpisodeSync.downloadSingleEpisode(
                                        ctx = ctx,
                                        episode = ep,
                                        programId = program.id,
                                        programName = program.name,
                                        folderUri = program.folderUri,
                                    )
                                } else {
                                    val airDate = runCatching { LocalDate.parse(ep.airDate) }
                                        .getOrDefault(LocalDate.now())
                                    EpisodeSync.downloadCustomOccurrence(
                                        ctx = ctx,
                                        occ = EpisodeSync.CustomOccurrence(
                                            remoteId = ep.episodeId,
                                            airDate = airDate,
                                            fromMs = ep.startEpochMs,
                                            toMs = ep.endEpochMs,
                                        ),
                                        programId = program.id,
                                        programName = program.name,
                                        folderUri = program.folderUri,
                                    )
                                }
                                downloadingId = null
                                res.fold(
                                    onSuccess = {
                                        Toast.makeText(ctx, "تم تحميل الحلقة ✓", Toast.LENGTH_SHORT).show()
                                    },
                                    onFailure = { e ->
                                        Toast.makeText(ctx, ServerClient.describeError(e), Toast.LENGTH_LONG).show()
                                    },
                                )
                            }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    deleteFor?.let { r ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("حذف التسجيل؟") },
            text = { Text(if (r.uri.isEmpty()) "سيُزال من القائمة." else "سيُحذف الملف «${r.fileName}» من الهاتف.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = r
                    deleteFor = null
                    if (player.currentUri == target.uri) player.release()
                    scope.launch {
                        val deleted = ProgramActions.deleteRecording(ctx, target)
                        if (!deleted) {
                            Toast.makeText(ctx, "أُزيل من القائمة؛ احذف الملف من مدير الملفات إن بقي.", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun FolderLocationBanner(text: String, folderOk: Boolean) {
    Surface(
        color = if (folderOk) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (folderOk) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(
                FolderIcon,
                contentDescription = null,
                tint = if (folderOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (folderOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun RemoteEpisodeRow(
    ep: ServerEpisode,
    downloading: Boolean,
    enabled: Boolean,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(Ar.date(ep.startEpochMs), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "الساعة ${Ar.time(ep.hour, ep.minute)} · ${Ar.duration(ep.durationMin)} · ${Ar.size(ep.bytes)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ep.status == RecStatus.PARTIAL) {
                    StatusPill(
                        text = "ناقص · انقطع ${Ar.minutes(maxOf(1, ep.gapSec / 60))}",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            FilledTonalButton(
                onClick = onDownload,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (downloading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(DownloadIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تحميل", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun RecordingRow(
    r: Recording,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val failed = r.status == RecStatus.FAILED
    val containerColor = when {
        failed -> MaterialTheme.colorScheme.errorContainer
        isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = when {
        failed -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        isCurrent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (isCurrent) 1.5.dp else 1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            if (!failed) {
                FilledIconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        if (isPlaying) PauseIcon else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = Ar.date(r.startedAt),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = recordingMeta(r),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (failed) MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )

                when (r.status) {
                    RecStatus.FAILED -> {
                        StatusPill(
                            text = r.error.ifEmpty { "فشل التحميل" },
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    RecStatus.PARTIAL -> {
                        StatusPill(
                            text = "ناقص · انقطع ${Ar.minutes(maxOf(1, r.gapSec / 60))}",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    RecStatus.STOPPED -> {
                        StatusPill(
                            text = "أُوقف يدوياً",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    RecStatus.OK -> Unit
                }

                if (r.note.isNotEmpty()) {
                    Text(
                        text = r.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (!failed) {
                IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "مشاركة")
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Delete, contentDescription = "حذف")
            }
        }
    }
}

/** Persistent docked playback bar with ±15s skip and speed cycle so list rows never jump. */
@Composable
private fun NowPlayingBar(
    recording: Recording,
    player: Player,
    onClose: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Ar.date(recording.startedAt),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "الساعة ${Ar.time(recording.startedAt)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        onClick = { player.cycleSpeed() },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .semantics { contentDescription = "سرعة التشغيل ${formatPlaybackSpeed(player.speed)}" },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = formatPlaybackSpeed(player.speed),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق المشغل")
                    }
                }

                // Scrubber and skip buttons run left-to-right like every media player.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (player.duration > 0) {
                            Slider(
                                value = player.position.toFloat().coerceIn(0f, player.duration.toFloat()),
                                onValueChange = { player.seekTo(it.toInt()) },
                                valueRange = 0f..player.duration.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    text = clock(player.position),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = clock(player.duration),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        ) {
                            TextButton(
                                onClick = { player.skipBy(-15_000) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(RewindIcon, contentDescription = "ترجيع ١٥ ثانية", modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${Ar.num(15)} ث", style = MaterialTheme.typography.labelMedium)
                            }

                            FilledIconButton(
                                onClick = { player.toggle(recording.uri) },
                                modifier = Modifier.size(54.dp),
                            ) {
                                Icon(
                                    if (player.playing) PauseIcon else Icons.Default.PlayArrow,
                                    contentDescription = if (player.playing) "إيقاف مؤقت" else "تشغيل",
                                )
                            }

                            TextButton(
                                onClick = { player.skipBy(15_000) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("${Ar.num(15)} ث", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.width(4.dp))
                                Icon(ForwardIcon, contentDescription = "تقديم ١٥ ثانية", modifier = Modifier.size(20.dp))
                            }
                        }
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
