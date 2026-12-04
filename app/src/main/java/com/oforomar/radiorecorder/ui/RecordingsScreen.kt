package com.oforomar.radiorecorder.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.tick()
            delay(500)
        }
    }

    var deleteFor by remember { mutableStateOf<Recording?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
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
    ) { padding ->
        if (list.isEmpty() && pendingRemote.isEmpty() && !loadingRemote) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("لا توجد تسجيلات بعد", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "ستظهر هنا الحلقات بعد انتهاء موعد البرنامج وتوفرها على الخادم.",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                location?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(FolderIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(8.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (list.isNotEmpty()) {
                item {
                    Text(
                        "المحفوظة على الهاتف (${Ar.num(list.size)})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(list, key = { it.id }) { r ->
                    RecordingRow(
                        r = r,
                        player = player,
                        onPlay = {
                            if (!player.toggle(r.uri)) {
                                Toast.makeText(ctx, "الملف غير موجود — ربما حُذف من مدير الملفات", Toast.LENGTH_LONG).show()
                            }
                        },
                        onShare = { shareAudio(ctx, r.uri, r.fileName) },
                        onDelete = { deleteFor = r },
                    )
                }
            }

            if (loadingRemote) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(10.dp))
                        Text("جارٍ التحقق من الحلقات المتاحة على الخادم…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (pendingRemote.isNotEmpty() && program != null) {
                item {
                    Text(
                        "متاحة للتحميل من الخادم (${Ar.num(pendingRemote.size)})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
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
                                    val airDate = runCatching { java.time.LocalDate.parse(ep.airDate) }
                                        .getOrDefault(java.time.LocalDate.now())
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
private fun RemoteEpisodeRow(
    ep: ServerEpisode,
    downloading: Boolean,
    enabled: Boolean,
    onDownload: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(Ar.date(ep.startEpochMs), style = MaterialTheme.typography.titleMedium)
                Text(
                    "الساعة ${Ar.time(ep.hour, ep.minute)} · ${Ar.duration(ep.durationMin)} · ${Ar.size(ep.bytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ep.status == RecStatus.PARTIAL) {
                    Text(
                        "ناقص: انقطع البث ${Ar.minutes(maxOf(1, ep.gapSec / 60))} تقريباً",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            FilledTonalButton(onClick = onDownload, enabled = enabled) {
                if (downloading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("تحميل")
                }
            }
        }
    }
}

@Composable
private fun RecordingRow(
    r: Recording,
    player: Player,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val failed = r.status == RecStatus.FAILED
    val isCurrent = player.currentUri == r.uri && r.uri.isNotEmpty()
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (failed) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!failed) {
                    FilledIconButton(onClick = onPlay, modifier = Modifier.size(56.dp)) {
                        Icon(
                            if (isCurrent && player.playing) PauseIcon else Icons.Default.PlayArrow,
                            contentDescription = if (isCurrent && player.playing) "إيقاف مؤقت" else "تشغيل",
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(Ar.date(r.startedAt), style = MaterialTheme.typography.titleMedium)
                    Text(subtitle(r), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.note.isNotEmpty()) {
                        Text(r.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (r.status == RecStatus.PARTIAL || failed) {
                        Text(
                            if (failed) r.error.ifEmpty { "فشل التحميل" }
                            else "ناقص: انقطع البث ${Ar.minutes(maxOf(1, r.gapSec / 60))} تقريباً",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                if (!failed) {
                    IconButton(onClick = onShare, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Default.Share, contentDescription = "مشاركة")
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "حذف")
                }
            }
            if (isCurrent && player.duration > 0) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column {
                        Slider(
                            value = player.position.toFloat().coerceIn(0f, player.duration.toFloat()),
                            onValueChange = { player.seekTo(it.toInt()) },
                            valueRange = 0f..player.duration.toFloat(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth()) {
                            Text(clock(player.position), style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.weight(1f))
                            Text(clock(player.duration), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private fun subtitle(r: Recording): String {
    val start = Ar.time(r.startedAt)
    if (r.status == RecStatus.FAILED) return "الساعة $start"
    val minutes = ((r.endedAt - r.startedAt) / 60_000).toInt().coerceAtLeast(1)
    return "الساعة $start · ${Ar.duration(minutes)} · ${Ar.size(r.bytes)}"
}
