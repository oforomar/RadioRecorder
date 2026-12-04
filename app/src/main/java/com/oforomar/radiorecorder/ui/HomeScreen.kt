package com.oforomar.radiorecorder.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.RecorderService
import com.oforomar.radiorecorder.record.RecorderState
import com.oforomar.radiorecorder.record.TEST_ID
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import com.oforomar.radiorecorder.util.Health
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Orders programs for calm, temporal scanning:
 * 1. Currently recording live (pinned to top so Stop is always reachable without scrolling)
 * 2. Enabled programs sorted by soonest next recording
 * 3. Enabled awaiting-schedule / unscheduled programs
 * 4. Paused/disabled programs (visually recessed at the bottom)
 */
internal fun sortProgramsForHome(
    programs: List<Program>,
    activeIds: Set<Long>,
    nextStartById: Map<Long, Long>,
): List<Program> = programs.sortedWith(
    compareBy<Program>(
        { p ->
            when {
                p.id in activeIds -> 0
                p.enabled && nextStartById.containsKey(p.id) -> 1
                p.enabled -> 2
                else -> 3
            }
        },
        { p -> nextStartById[p.id] ?: Long.MAX_VALUE },
        { p -> p.hour * 60 + p.minute },
        { p -> p.id },
    ),
)

internal fun recordingProgress(active: RecorderState.Active, nowMs: Long): Float? {
    val total = active.endAt - active.startedAt
    if (active.startedAt <= 0L || total <= 0L) return null
    return ((nowMs - active.startedAt).toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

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
    val active by RecorderState.active.collectAsState()
    val testResult by RecorderState.test.collectAsState()

    val hasLiveProgram = active.keys.any { it != TEST_ID }
    // Refresh "next recording" labels every 20s, and every 2s while a recording is live for smooth progress.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasLiveProgram) {
        while (true) {
            delay(if (hasLiveProgram) 2_000L else 20_000L)
            now = System.currentTimeMillis()
        }
    }

    var healthRefresh by remember { mutableIntStateOf(0) }
    val issues = remember(resumeTick, healthRefresh) { Health.issues(ctx) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Health.fix(ctx, Health.Issue.NOTIFICATIONS)
        healthRefresh++
    }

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
    val deviceZone = ZoneId.systemDefault()
    val (nextLabels, displayTimes, nextStarts) = remember(programs, now, deviceZone) {
        val localToday = Instant.ofEpochMilli(now).atZone(deviceZone).toLocalDate()
        val labels = HashMap<Long, String>(programs.size)
        val times = HashMap<Long, ProgramActions.DisplayTime>(programs.size)
        val starts = HashMap<Long, Long>(programs.size)
        for (p in programs) {
            val occ = if (p.enabled) Scheduler.nextOccurrence(p, now, catchUp = false) else null
            if (occ != null) starts[p.id] = occ.startAt
            val programToday = Instant.ofEpochMilli(now).atZone(Scheduler.zoneFor(p, deviceZone)).toLocalDate()
            labels[p.id] = ProgramActions.formatNextRecordingLabel(
                program = p,
                occ = occ,
                today = programToday,
                deviceZone = deviceZone,
                localToday = localToday,
            )
            times[p.id] = ProgramActions.formatProgramDisplayTime(
                program = p,
                nowMs = now,
                deviceZone = deviceZone,
                referenceDate = occ?.airDate,
            )
        }
        Triple(labels, times, starts)
    }

    val orderedPrograms = remember(programs, active, nextStarts) {
        sortProgramsForHome(programs, active.keys, nextStarts)
    }

    var timeEditFor by remember { mutableStateOf<Program?>(null) }
    var deleteFor by remember { mutableStateOf<Program?>(null) }

    HomeContent(
        programs = orderedPrograms,
        recordingCounts = recordingCounts,
        nextLabels = nextLabels,
        displayTimes = displayTimes,
        active = active,
        nowMs = now,
        issues = issues,
        folderProblems = folderProblems,
        testRunning = active.containsKey(TEST_ID),
        snackbar = snackbar,
        onAdd = onAdd,
        onSettings = onSettings,
        onFixIssue = { issue ->
            if (issue == Health.Issue.NOTIFICATIONS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Health.fix(ctx, issue)
            }
        },
        onAutostartDone = {
            Repo.autostartAcknowledged = true
            healthRefresh++
        },
        onTimeClick = { timeEditFor = it },
        onToggle = { program, enabled ->
            val msg = ProgramActions.toggleEnabled(ctx, program, enabled)
            scope.launch { snackbar.showSnackbar(msg) }
        },
        onStop = { RecorderService.stop(ctx, it) },
        onRecordings = onRecordings,
        onEdit = onEdit,
        onDelete = { deleteFor = it },
        onTest = { RecorderService.startTest(ctx) },
    )

    timeEditFor?.let { p ->
        val showCairoHint = p.isSynced && ProgramActions.isDifferentTimezoneFromCairo(now, deviceZone)
        TimePickerDialog(
            hour = p.hour,
            minute = p.minute,
            title = if (showCairoHint) "موعد «${p.name}» (بتوقيت القاهرة)" else "موعد «${p.name}»",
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
            text = { Text("لن يُسجَّل هذا البرنامج بعد الآن. التسجيلات المحفوظة تبقى في مجلد الموسيقى.") },
            confirmButton = {
                TextButton(onClick = {
                    ProgramActions.deleteProgram(ctx, p.id)
                    deleteFor = null
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("إلغاء") } },
        )
    }

    testResult?.let { r ->
        TestResultDialog(r = r, onClose = { RecorderState.clearTest() })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    programs: List<Program>,
    recordingCounts: Map<Long, Int>,
    nextLabels: Map<Long, String>,
    displayTimes: Map<Long, ProgramActions.DisplayTime>,
    active: Map<Long, RecorderState.Active>,
    nowMs: Long,
    issues: List<Health.Issue>,
    folderProblems: Set<Long>,
    testRunning: Boolean,
    snackbar: SnackbarHostState,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onFixIssue: (Health.Issue) -> Unit,
    onAutostartDone: () -> Unit,
    onTimeClick: (Program) -> Unit,
    onToggle: (Program, Boolean) -> Unit,
    onStop: (Long) -> Unit,
    onRecordings: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Program) -> Unit,
    onTest: () -> Unit,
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
                    IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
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
            if (issues.isNotEmpty()) {
                item(key = "health_banner") {
                    HealthCard(
                        issues = issues,
                        onFix = onFixIssue,
                        onAutostartDone = onAutostartDone,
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
                    nextLabel = nextLabels[p.id].orEmpty(),
                    displayTime = displayTimes[p.id] ?: ProgramActions.formatProgramDisplayTime(p),
                    active = active[p.id],
                    nowMs = nowMs,
                    folderProblem = p.id in folderProblems,
                    recordingCount = recordingCounts[p.id] ?: 0,
                    onTimeClick = { onTimeClick(p) },
                    onToggle = { enabled -> onToggle(p, enabled) },
                    onStop = { onStop(p.id) },
                    onRecordings = { onRecordings(p.id) },
                    onEdit = { onEdit(p.id) },
                    onDelete = { onDelete(p) },
                    modifier = Modifier.animateItem(),
                )
            }

            item(key = "test_row") {
                TestRow(
                    running = testRunning,
                    onTest = onTest,
                )
            }
        }
    }
}

@Composable
private fun ProgramCard(
    p: Program,
    nextLabel: String,
    displayTime: ProgramActions.DisplayTime,
    active: RecorderState.Active?,
    nowMs: Long,
    folderProblem: Boolean,
    recordingCount: Int,
    onTimeClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onStop: () -> Unit,
    onRecordings: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val radioColors = LocalRadioColors.current
    val haptics = LocalHapticFeedback.current
    val dim = !p.enabled && active == null
    var menuOpen by remember { mutableStateOf(false) }

    val containerColor = when {
        active != null -> radioColors.liveSurface
        dim -> MaterialTheme.colorScheme.surfaceContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = when {
        active != null -> radioColors.liveBorder
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (active != null) 1.5.dp else 1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            // Live broadcast banner when actively recording.
            if (active != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                ) {
                    StatusPill(
                        text = if (active.connected) "على الهواء" else "جارٍ الاتصال…",
                        containerColor = radioColors.liveRed,
                        contentColor = radioColors.onLiveRed,
                        leadingContent = { LivePulseDot(color = radioColors.onLiveRed, size = 8.dp) },
                    )
                    Text(
                        text = if (active.connected) "حتى ${Ar.time(active.endAt)} · ${Ar.size(active.bytes)}"
                        else "ينتظر بدء البث…",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = radioColors.onLiveSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                val progress = recordingProgress(active, nowMs)
                if (active.connected && progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = radioColors.liveRed,
                        trackColor = radioColors.liveTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = radioColors.liveRed,
                        trackColor = radioColors.liveTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            // Header: program name + toggle switch.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = p.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    color = when {
                        active != null -> radioColors.onLiveSurface
                        dim -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    },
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
                        contentDescription = if (p.enabled) "إيقاف تسجيل ${p.name}" else "تفعيل تسجيل ${p.name}"
                    },
                )
            }

            Spacer(Modifier.height(10.dp))

            // Tactile time chip: single clear entry point for quick schedule adjustment (no duplicate pencil).
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = when {
                    active != null -> radioColors.liveTrack.copy(alpha = 0.45f)
                    dim -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "تغيير موعد ${p.name}", onClick = onTimeClick),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = displayTime.primary,
                        style = if (p.awaitingSchedule) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall,
                        color = when {
                            active != null -> radioColors.onLiveSurface
                            dim -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        ClockIcon,
                        contentDescription = null,
                        tint = when {
                            active != null -> radioColors.onLiveSurface.copy(alpha = 0.75f)
                            dim -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (displayTime.secondary != null) {
                Text(
                    text = displayTime.secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active != null) radioColors.onLiveSurface.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            Text(
                text = ProgramActions.formatProgramSubtitle(p),
                style = MaterialTheme.typography.bodyMedium,
                color = if (active != null) radioColors.onLiveSurface.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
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

            Spacer(Modifier.height(12.dp))

            if (active != null) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = radioColors.liveRed,
                        contentColor = radioColors.onLiveRed,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Icon(StopIcon, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إيقاف التسجيل", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(10.dp))
            } else {
                Text(
                    text = nextLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (dim) FontWeight.Normal else FontWeight.Medium,
                    color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(12.dp))
            }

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

/** Guided single-step health card so first-run setup feels calm instead of a wall of warnings. */
@Composable
private fun HealthCard(
    issues: List<Health.Issue>,
    onFix: (Health.Issue) -> Unit,
    onAutostartDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = issues.first()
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
                        text = "لكي يعمل التسجيل في موعده",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                StatusPill(
                    text = if (issues.size == 1) "خطوة أخيرة" else "متبقي ${Ar.num(issues.size)}",
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = current.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = current.why,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onFix(current) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (current == Health.Issue.AUTOSTART) "فتح الإعداد" else "إصلاح")
                }
                if (current == Health.Issue.AUTOSTART) {
                    OutlinedButton(
                        onClick = onAutostartDone,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("تم")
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
                text = "اختر برامجك مباشرة من جدول إذاعة القرآن الكريم من القاهرة، وستُحفظ حلقاتها تلقائياً كل يوم في مجلد الموسيقى.",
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
private fun TestRow(running: Boolean, onTest: () -> Unit) {
    Surface(
        onClick = onTest,
        enabled = !running,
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
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "جارٍ تجربة البث… (${Ar.num(15)} ثانية)",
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
                    text = "جرّب التسجيل الآن (${Ar.num(15)} ثانية)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun TestResultDialog(r: RecorderState.TestResult, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember { Player(ctx) }
    DisposableEffect(Unit) { onDispose { player.release() } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (r.ok) "التسجيل يعمل ✓" else "تعذّر التسجيل") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r.ok) {
                    Text("سُجّلت ١٥ ثانية من الإذاعة وحُفظت في:\nالموسيقى ← إذاعة القرآن ← تجربة")
                    Button(
                        onClick = {
                            if (!player.toggle(r.uri)) Toast.makeText(ctx, "تعذّر تشغيل الملف", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(if (player.playing) PauseIcon else Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (player.playing) "إيقاف مؤقت" else "استمع")
                    }
                } else {
                    Text(r.message)
                    Text(
                        "تأكد من اتصال الإنترنت. إن استمرت المشكلة فقد يكون رابط البث تغيّر — يمكن تعديله من الإعدادات.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("حسناً") } },
    )
}
