package com.oforomar.radiorecorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ServerStatus
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun HomeScreen(
    resumeTick: Int,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onRecordings: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val programs by Repo.programs.collectAsState()
    val recordings by Repo.recordings.collectAsState()
    val syncState by EpisodeSync.state.collectAsState()

    val needsToken = remember(resumeTick) { Repo.apiToken.isBlank() }

    // Check SAF folder availability off the main thread.
    var folderProblems by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(programs, resumeTick) {
        folderProblems = withContext(Dispatchers.IO) {
            programs.filter { !Folders.isAvailable(ctx, it.folderUri) }.map { it.id }.toSet()
        }
    }

    val recordingCounts = remember(recordings) {
        recordings.asSequence().filter { it.uri.isNotEmpty() }.groupingBy { it.programId }.eachCount()
    }
    val statusLabels = remember(programs, resumeTick) {
        val today = LocalDate.now(ZoneId.of("Africa/Cairo"))
        programs.associate { p -> p.id to ProgramActions.formatProgramStatusLabel(p, today) }
    }

    var timeEditFor by remember { mutableStateOf<Program?>(null) }
    var deleteFor by remember { mutableStateOf<Program?>(null) }
    var checkingServer by remember { mutableStateOf(false) }
    var serverCheckResult by remember { mutableStateOf<Result<ServerStatus>?>(null) }

    HomeContent(
        programs = programs,
        recordingCounts = recordingCounts,
        statusLabels = statusLabels,
        syncState = syncState,
        needsToken = needsToken,
        folderProblems = folderProblems,
        checkingServer = checkingServer,
        snackbar = snackbar,
        onAdd = onAdd,
        onSettings = onSettings,
        onSyncNow = {
            if (Repo.apiToken.isBlank()) {
                onSettings()
            } else {
                scope.launch {
                    val res = EpisodeSync.syncAll(ctx)
                    val msg = res.fold(
                        onSuccess = { n ->
                            if (n > 0) "تم تحميل ${Ar.num(n)} حلقات جديدة ✓"
                            else "كل الحلقات محدّثة بالفعل ✓"
                        },
                        onFailure = { ServerClient.describeError(it) },
                    )
                    snackbar.showSnackbar(msg)
                }
            }
        },
        onTimeClick = { timeEditFor = it },
        onToggle = { program, enabled ->
            val msg = ProgramActions.toggleEnabled(ctx, program, enabled)
            scope.launch { snackbar.showSnackbar(msg) }
        },
        onRecordings = onRecordings,
        onEdit = onEdit,
        onDelete = { deleteFor = it },
        onTestServer = {
            scope.launch {
                checkingServer = true
                serverCheckResult = withContext(Dispatchers.IO) {
                    runCatching { ServerClient.fetchStatus() }
                }
                checkingServer = false
            }
        },
    )

    timeEditFor?.let { p ->
        TimePickerDialog(
            hour = p.hour,
            minute = p.minute,
            title = "موعد «${p.name}»",
            onDismiss = { timeEditFor = null },
            onConfirm = { h, m ->
                timeEditFor = null
                val msg = ProgramActions.updateTime(ctx, p, h, m)
                scope.launch { snackbar.showSnackbar(msg) }
            },
        )
    }

    deleteFor?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("حذف «${p.name}»؟") },
            text = { Text("لن تُحمَّل حلقات هذا البرنامج تلقائياً بعد الآن. التسجيلات المحفوظة تبقى على الهاتف.") },
            confirmButton = {
                TextButton(onClick = {
                    ProgramActions.deleteProgram(ctx, p.id)
                    deleteFor = null
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("إلغاء") } },
        )
    }

    serverCheckResult?.let { res ->
        AlertDialog(
            onDismissRequest = { serverCheckResult = null },
            title = { Text(if (res.isSuccess) "الخادم يعمل ✓" else "تعذّر الاتصال بالخادم") },
            text = {
                res.fold(
                    onSuccess = { st ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                if (st.connected) "البث المباشر: متصل ويسجّل الآن ✓"
                                else "البث المباشر: غير متصل حالياً (${st.lastError})",
                            )
                            Text("أيام الأرشيف المتاحة: ${Ar.num(st.archiveDays)}")
                            if (st.freeDiskBytes > 0) {
                                Text("المساحة المتاحة على الخادم: ${Ar.size(st.freeDiskBytes)}")
                            }
                        }
                    },
                    onFailure = { e ->
                        Text(ServerClient.describeError(e))
                    },
                )
            },
            confirmButton = { TextButton(onClick = { serverCheckResult = null }) { Text("حسناً") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    programs: List<Program>,
    recordingCounts: Map<Long, Int>,
    statusLabels: Map<Long, String>,
    syncState: EpisodeSync.SyncState,
    needsToken: Boolean,
    folderProblems: Set<Long>,
    checkingServer: Boolean,
    snackbar: SnackbarHostState,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onTimeClick: (Program) -> Unit,
    onToggle: (Program, Boolean) -> Unit,
    onRecordings: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Program) -> Unit,
    onTestServer: () -> Unit,
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("مسجّل إذاعة القرآن", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onSyncNow, enabled = !syncState.syncing) {
                        Icon(Icons.Default.Refresh, contentDescription = "مزامنة الآن")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "الإعدادات")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("إضافة برنامج", style = MaterialTheme.typography.labelLarge) },
                modifier = Modifier.heightIn(min = 64.dp),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (needsToken) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("يلزم إعداد الاتصال بالخادم", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                "أدخل رمز الخادم (API Token) في الإعدادات لبدء تحميل حلقات برامجك تلقائياً.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(onClick = onSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("فتح الإعدادات")
                            }
                        }
                    }
                }
            }

            if (syncState.syncing) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (syncState.currentTitle.isNotEmpty()) "جارٍ تحميل «${syncState.currentTitle}»…"
                                else "جارٍ مزامنة الحلقات من الخادم…",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (programs.isEmpty()) {
                item { EmptyState() }
            }

            items(programs, key = { it.id }) { p ->
                ProgramCard(
                    p = p,
                    statusLabel = statusLabels[p.id].orEmpty(),
                    folderProblem = p.id in folderProblems,
                    recordingCount = recordingCounts[p.id] ?: 0,
                    onTimeClick = { onTimeClick(p) },
                    onToggle = { enabled -> onToggle(p, enabled) },
                    onRecordings = { onRecordings(p.id) },
                    onEdit = { onEdit(p.id) },
                    onDelete = { onDelete(p) },
                )
            }

            item {
                OutlinedButton(
                    onClick = onTestServer,
                    enabled = !checkingServer,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 8.dp),
                ) {
                    if (checkingServer) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("جارٍ فحص الخادم…")
                    } else {
                        Text("اختبار الاتصال بالخادم")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramCard(
    p: Program,
    statusLabel: String,
    folderProblem: Boolean,
    recordingCount: Int,
    onTimeClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRecordings: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val dim = !p.enabled
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    p.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Switch(checked = p.enabled, onCheckedChange = onToggle)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clickable(onClickLabel = "تغيير الموعد", onClick = onTimeClick)
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    Ar.time(p.hour, p.minute),
                    style = MaterialTheme.typography.displaySmall,
                    color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "تغيير الموعد",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                "${Ar.duration(p.durationMin)} · ${Ar.days(p.days)}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (folderProblem) {
                Text(
                    "مجلد الحفظ المختار لم يعد متاحاً — ستُحفظ في المجلد الافتراضي. اضغط ✎ لاختيار مجلد.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                statusLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = onRecordings,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("التسجيلات (${Ar.num(recordingCount)})")
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "تعديل")
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "حذف")
                }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("لا توجد برامج بعد", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "اضغط «إضافة برنامج» لاختيار برامجك من جدول الإذاعة.\nالخادم يسجّل الإذاعة على مدار الساعة ويحمّل لك حلقاتك تلقائياً.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
