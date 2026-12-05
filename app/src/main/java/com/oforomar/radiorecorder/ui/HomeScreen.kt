package com.oforomar.radiorecorder.ui

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Enabled programs first (ordered by broadcast time), paused programs below. */
internal fun sortProgramsForHome(programs: List<Program>): List<Program> =
    programs.sortedWith(
        compareBy<Program>(
            { if (it.enabled) 0 else 1 },
            { it.hour * 60 + it.minute },
            { it.id },
        ),
    )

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
    val orderedPrograms = remember(programs) { sortProgramsForHome(programs) }

    var timeEditFor by remember { mutableStateOf<Program?>(null) }
    var deleteFor by remember { mutableStateOf<Program?>(null) }
    var checkingServer by remember { mutableStateOf(false) }
    var serverCheckResult by remember { mutableStateOf<Result<ServerStatus>?>(null) }

    HomeContent(
        programs = orderedPrograms,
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
            title = {
                Text(
                    if (res.isSuccess) "حالة الخادم" else "تعذّر الاتصال بالخادم",
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                res.fold(
                    onSuccess = { st ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatusPill(
                                text = if (st.connected) "البث المباشر متصل ويسجّل الآن" else "البث المباشر غير متصل حالياً",
                                containerColor = if (st.connected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.errorContainer,
                                contentColor = if (st.connected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onErrorContainer,
                                leadingContent = if (st.connected) {
                                    { LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 8.dp) }
                                } else null,
                            )
                            if (!st.connected && st.lastError.isNotBlank()) {
                                Text(
                                    text = st.lastError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Text(
                                text = "أيام الأرشيف المتاحة: ${Ar.num(st.archiveDays)}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            )
                            if (st.freeDiskBytes > 0) {
                                Text(
                                    text = "المساحة المتاحة على الخادم: ${Ar.size(st.freeDiskBytes)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    },
                    onFailure = { e ->
                        Text(ServerClient.describeError(e), style = MaterialTheme.typography.bodyMedium)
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "مسجّل إذاعة القرآن",
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = DisplayFontFamily),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${Ar.digits("98.2")} FM · القاهرة",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onSyncNow,
                        enabled = !syncState.syncing,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "مزامنة الآن")
                    }
                    IconButton(
                        onClick = onSettings,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "الإعدادات")
                    }
                },
            )
        },
        floatingActionButton = {
            if (programs.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp),
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("إضافة برنامج", style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.heightIn(min = 58.dp),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = if (programs.isNotEmpty()) 112.dp else 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (needsToken) {
                item(key = "token_setup") {
                    TokenSetupCard(
                        onSettings = onSettings,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (syncState.syncing) {
                item(key = "sync_banner") {
                    SyncBannerCard(
                        syncState = syncState,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (programs.isEmpty()) {
                item(key = "empty_state") {
                    EmptyState(onAdd = onAdd)
                }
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
                    modifier = Modifier.animateItem(),
                )
            }

            item(key = "test_server") {
                ServerStatusRow(
                    checking = checkingServer,
                    onTest = onTestServer,
                )
            }
        }
    }
}

@Composable
private fun TokenSetupCard(
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "يلزم إعداد الاتصال بالخادم",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                StatusPill(
                    text = "خطوة مطلوبة",
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = "أدخل رمز الخادم (API Token) في الإعدادات لبدء تحميل حلقات برامجك تلقائياً.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
            )
            Button(
                onClick = onSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("فتح الإعدادات")
            }
        }
    }
}

@Composable
private fun SyncBannerCard(
    syncState: EpisodeSync.SyncState,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 9.dp)
                Text(
                    text = if (syncState.currentTitle.isNotEmpty()) "جارٍ تحميل «${syncState.currentTitle}»…"
                    else "جارٍ مزامنة الحلقات من الخادم…",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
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
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val dim = !p.enabled
    var menuOpen by remember { mutableStateOf(false) }

    val containerColor = if (dim) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = p.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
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

            Spacer(Modifier.height(6.dp))

            // Interactive time badge — clean tonal surface instead of a loose icon.
            Surface(
                onClick = onTimeClick,
                shape = RoundedCornerShape(12.dp),
                color = if (dim) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.semantics { contentDescription = "تغيير موعد ${p.name}" },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = Ar.time(p.hour, p.minute),
                        style = MaterialTheme.typography.displaySmall,
                        color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        ClockIcon,
                        contentDescription = null,
                        tint = if (dim) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Text(
                text = "${Ar.duration(p.durationMin)} · ${Ar.days(p.days)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )

            if (folderProblem) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    Text(
                        text = "مجلد الحفظ المختار لم يعد متاحاً — سيُحفظ في المجلد الافتراضي. اختر «تعديل» من القائمة لتغييره.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (dim) FontWeight.Normal else FontWeight.Medium,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(12.dp))

            // Clean action bar: single primary tonal CTA + overflow menu (Edit / Delete).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRecordings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("التسجيلات (${Ar.num(recordingCount)})", style = MaterialTheme.typography.labelLarge)
                }
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(50.dp),
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "خيارات ${p.name}")
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("تعديل البرنامج", style = MaterialTheme.typography.bodyLarge) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "حذف البرنامج",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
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
private fun EmptyState(onAdd: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            ) {
                Icon(
                    RadioIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "سجّل برامجك المفضلة تلقائياً",
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = DisplayFontFamily),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "اختر برامجك من جدول إذاعة القرآن الكريم والأرشيف. الخادم يسجّل الإذاعة على مدار الساعة ويحمّل لك حلقاتك تلقائياً.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onAdd,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("تصفّح جدول الإذاعة", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ServerStatusRow(checking: Boolean, onTest: () -> Unit) {
    Surface(
        onClick = onTest,
        enabled = !checking,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (checking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "جارٍ فحص الخادم…",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    RadioIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "اختبار الاتصال بالخادم",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
