package com.oforomar.radiorecorder.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.WeeklyProgramSlot
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

internal sealed interface ScheduleFilter {
    data object Today : ScheduleFilter
    data object AllWeek : ScheduleFilter
    data class Weekday(val day: DayOfWeek) : ScheduleFilter

    fun toSavedKey(): String = when (this) {
        Today -> "today"
        AllWeek -> "all_week"
        is Weekday -> "day:${day.name}"
    }

    companion object {
        fun fromSavedKey(key: String): ScheduleFilter = when {
            key == "today" -> Today
            key == "all_week" -> AllWeek
            key.startsWith("day:") -> runCatching { Weekday(DayOfWeek.valueOf(key.removePrefix("day:"))) }
                .getOrDefault(AllWeek)
            else -> AllWeek
        }
    }
}

internal enum class BroadcastPeriod(val title: String) {
    FAJR_MORNING("الفجر والصباح"),
    NOON_ASR("الظهر والعصر"),
    MAGHRIB_ISHA("المغرب والعشاء"),
    NIGHT("الليل والسحر"),
}

internal fun periodForHour(hour: Int): BroadcastPeriod = when (hour) {
    in 4..11 -> BroadcastPeriod.FAJR_MORNING
    in 12..16 -> BroadcastPeriod.NOON_ASR
    in 17..21 -> BroadcastPeriod.MAGHRIB_ISHA
    else -> BroadcastPeriod.NIGHT
}

internal fun groupSlotsByPeriod(
    slots: List<WeeklyProgramSlot>,
    specificDay: DayOfWeek? = null,
): List<Pair<BroadcastPeriod, List<WeeklyProgramSlot>>> {
    val buckets = linkedMapOf<BroadcastPeriod, MutableList<WeeklyProgramSlot>>()
    BroadcastPeriod.entries.forEach { buckets[it] = mutableListOf() }
    for (slot in slots) {
        val h = specificDay?.let { slot.airingOn(it)?.hour } ?: slot.hour
        buckets.getValue(periodForHour(h)).add(slot)
    }
    return buckets.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value }
}

internal fun isSlotOnAirNow(
    slot: WeeklyProgramSlot,
    nowMinutesCairo: Int,
    hasTodayFeed: Boolean,
): Boolean {
    if (!hasTodayFeed || !slot.airsToday || slot.durationMin <= 0) return false
    val start = slot.startMinutes
    val end = start + slot.durationMin
    return if (end <= 1440) {
        nowMinutesCairo in start until end
    } else {
        nowMinutesCairo >= start || nowMinutesCairo < (end - 1440)
    }
}

internal fun filterWeeklySlots(
    slots: List<WeeklyProgramSlot>,
    filter: ScheduleFilter,
    query: String,
): List<WeeklyProgramSlot> {
    val normQuery = Ar.normalizeSearch(query)
    if (normQuery.isNotEmpty()) {
        return slots.filter { Ar.normalizeSearch(it.title).contains(normQuery) }
    }
    return when (filter) {
        ScheduleFilter.Today -> slots.filter { it.airsToday }
        ScheduleFilter.AllWeek -> slots
        is ScheduleFilter.Weekday -> slots
            .filter { (it.observedDays and filter.day.bit()) != 0 }
            .sortedWith(compareBy({ it.airingOn(filter.day)?.startMinutes ?: it.startMinutes }, { it.title }))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulePickerScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val weekly by ScheduleSync.weekly.collectAsState()
    val savedPrograms by Repo.programs.collectAsState()

    val nowCairo = remember { ZonedDateTime.now(Scheduler.CAIRO_ZONE) }
    val todayCairo = nowCairo.toLocalDate()
    val nowMinutesCairo = nowCairo.hour * 60 + nowCairo.minute

    var query by rememberSaveable { mutableStateOf("") }
    var filterKey by rememberSaveable { mutableStateOf(ScheduleFilter.AllWeek.toSavedKey()) }
    val filter = remember(filterKey) { ScheduleFilter.fromSavedKey(filterKey) }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var prevWeekFeeds by remember { mutableStateOf<Map<String, ScheduleFeed>>(emptyMap()) }
    var prevWeekLoaded by remember { mutableStateOf(false) }
    var loadingPrevWeek by remember { mutableStateOf(false) }
    var prevWeekError by remember { mutableStateOf<String?>(null) }

    var pendingSlotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingWatchName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFolderUri by rememberSaveable { mutableStateOf("") }
    var pendingLockDays by rememberSaveable { mutableStateOf(false) }
    var pendingShowOptions by rememberSaveable { mutableStateOf(false) }
    var pendingFolderOk by remember { mutableStateOf(true) }

    val allLoadedFeeds = remember(weekly, prevWeekFeeds) { prevWeekFeeds + weekly.days }
    val hasTodayFeed = remember(allLoadedFeeds, todayCairo) { allLoadedFeeds.containsKey(todayCairo.toString()) }

    val allSlots = remember(allLoadedFeeds, todayCairo) {
        ScheduleSync.aggregateWeeklySlots(allLoadedFeeds, todayCairo)
    }

    val pendingSlot = remember(allSlots, pendingSlotKey) {
        pendingSlotKey?.let { key -> allSlots.firstOrNull { it.key == key } }
    }
    val pendingExisting = remember(savedPrograms, pendingSlot) {
        pendingSlot?.let { ScheduleSync.findMatchingProgram(savedPrograms, it) }
    }

    LaunchedEffect(pendingFolderUri) {
        pendingFolderOk = if (pendingFolderUri.isEmpty()) true
        else withContext(Dispatchers.IO) { Folders.isAvailable(ctx, pendingFolderUri) }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        when {
            !Folders.isSupported(tree) ->
                Toast.makeText(ctx, "اختر مجلداً على الهاتف أو بطاقة الذاكرة", Toast.LENGTH_LONG).show()
            !Folders.takePermission(ctx, tree) ->
                Toast.makeText(ctx, "تعذّر الحصول على إذن الكتابة في هذا المجلد", Toast.LENGTH_LONG).show()
            else -> {
                pendingFolderUri = tree.toString()
                pendingFolderOk = true
            }
        }
    }

    fun triggerRefresh(force: Boolean) {
        scope.launch {
            loading = true
            error = null
            val res = ScheduleSync.refreshWeek(ctx, force = force)
            loading = false
            if (res.isFailure) {
                error = "تعذّر تحديث الجدول — تحقق من الاتصال بالإنترنت"
            }
        }
    }

    fun triggerPreviousWeek() {
        if (loadingPrevWeek || prevWeekLoaded) return
        scope.launch {
            loadingPrevWeek = true
            prevWeekError = null
            val res = ScheduleSync.fetchPreviousWeek(ctx)
            loadingPrevWeek = false
            res.onSuccess { extra ->
                prevWeekFeeds = extra
                prevWeekLoaded = true
            }.onFailure {
                prevWeekError = "تعذّر تحميل الأسبوع السابق — تحقق من الاتصال بالإنترنت"
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { ScheduleSync.loadCached(ctx) }
        triggerRefresh(force = false)
    }

    val filtered = remember(allSlots, filter, query) {
        filterWeeklySlots(allSlots, filter, query)
    }

    val addedKeys = remember(filtered, savedPrograms) {
        filtered.filter { ScheduleSync.findMatchingProgram(savedPrograms, it) != null }
            .map { it.key }
            .toSet()
    }

    val alreadySavedByName = remember(query, savedPrograms) {
        val norm = Ar.normalizeSearch(query)
        norm.isNotEmpty() && savedPrograms.any { Ar.normalizeSearch(it.name) == norm }
    }

    SchedulePickerContent(
        loadedDaysCount = allLoadedFeeds.size,
        hasTodayFeed = hasTodayFeed,
        nowMinutesCairo = nowMinutesCairo,
        filtered = filtered,
        addedKeys = addedKeys,
        filter = filter,
        query = query,
        loading = loading,
        error = error,
        prevWeekLoaded = prevWeekLoaded,
        loadingPrevWeek = loadingPrevWeek,
        prevWeekError = prevWeekError,
        alreadySavedByName = alreadySavedByName,
        onQueryChange = { query = it },
        onFilterChange = { newFilter ->
            filterKey = newFilter.toSavedKey()
            if (query.isNotEmpty()) query = ""
        },
        onRefresh = { triggerRefresh(force = true) },
        onLoadPreviousWeek = { triggerPreviousWeek() },
        onSelectSlot = { slot ->
            val existing = ScheduleSync.findMatchingProgram(savedPrograms, slot)
            pendingSlotKey = slot.key
            pendingWatchName = null
            pendingFolderUri = existing?.folderUri ?: ""
            pendingLockDays = existing != null && existing.days != ALL_DAYS
            pendingShowOptions = existing != null && (existing.folderUri.isNotEmpty() || existing.days != ALL_DAYS)
        },
        onWatchByName = { name ->
            pendingSlotKey = null
            pendingWatchName = name.trim()
            pendingFolderUri = ""
            pendingShowOptions = false
        },
        onBack = onBack,
        onCustomTime = onCustomTime,
    )

    pendingSlot?.let { slot ->
        val existing: Program? = pendingExisting
        val canLockDays = slot.observedDays != 0 && (slot.observedDays and ALL_DAYS) != ALL_DAYS
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                pendingSlotKey = null
                Folders.releaseUnusedAsync(ctx)
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(slot.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = formatSlotTimeAndDuration(slot),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
                if (slot.observedDays != 0) {
                    Text(
                        text = "أيام الإذاعة: ${Ar.days(slot.observedDays)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!slot.airsToday && hasTodayFeed) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "لا يُذاع اليوم — سيُسجَّل تلقائياً في موعده القادم.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                // Primary 1-tap CTA right in thumb reach.
                Button(
                    onClick = {
                        val msg = ProgramActions.saveFromWeeklySlot(
                            ctx = ctx,
                            slot = slot,
                            existing = existing,
                            folderUri = pendingFolderUri,
                            lockToObservedDays = canLockDays && pendingLockDays,
                            todayCairo = todayCairo,
                            hasTodayFeed = hasTodayFeed,
                        )
                        pendingSlotKey = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        onDone()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(
                        text = if (existing == null) "إضافة البرنامج" else "حفظ التعديلات",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                // Secondary options tucked cleanly out of the default 1-tap path.
                Surface(
                    onClick = { pendingShowOptions = !pendingShowOptions },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("خيارات الحفظ والأيام", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (pendingFolderUri.isEmpty()) "المجلد الافتراضي" else Folders.labelFor(slot.title, pendingFolderUri),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            if (pendingShowOptions) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                        )
                    }
                }

                AnimatedVisibility(visible = pendingShowOptions) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (canLockDays) {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { pendingLockDays = !pendingLockDays }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Checkbox(
                                        checked = pendingLockDays,
                                        onCheckedChange = { pendingLockDays = it },
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "تقييد التسجيل بالأيام المرصودة فقط",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                Text(
                                    if (pendingLockDays) {
                                        "سيُسجَّل فقط في: ${Ar.days(slot.observedDays)}."
                                    } else {
                                        "تلقائي: يُسجَّل في أيامه المرصودة ويتابع أي يوم جديد يظهر في الجدول."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FolderPickerField(
                            programTitle = slot.title,
                            folderUri = pendingFolderUri,
                            folderOk = pendingFolderOk,
                            onPickFolder = {
                                pickFolder.launch(
                                    if (pendingFolderUri.isEmpty()) Folders.musicInitialUri else Uri.parse(pendingFolderUri),
                                )
                            },
                            onResetFolder = { pendingFolderUri = ""; pendingFolderOk = true },
                        )
                    }
                }
            }
        }
    }

    pendingWatchName?.let { watchName ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                pendingWatchName = null
                Folders.releaseUnusedAsync(ctx)
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(watchName, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "سيتم مراقبة جدول الإذاعة يومياً، وبمجرد ظهور «$watchName» سيُضبط موعده تلقائياً ويبدأ التسجيل.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        val msg = ProgramActions.saveAwaitingProgram(ctx, watchName, pendingFolderUri)
                        pendingWatchName = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        onDone()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text("إضافة للمراقبة التلقائية", style = MaterialTheme.typography.labelLarge)
                }
                FolderPickerField(
                    programTitle = watchName,
                    folderUri = pendingFolderUri,
                    folderOk = pendingFolderOk,
                    onPickFolder = {
                        pickFolder.launch(
                            if (pendingFolderUri.isEmpty()) Folders.musicInitialUri else Uri.parse(pendingFolderUri),
                        )
                    },
                    onResetFolder = { pendingFolderUri = ""; pendingFolderOk = true },
                )
            }
        }
    }
}

internal fun formatSlotTimeAndDuration(
    slot: WeeklyProgramSlot,
    specificDay: DayOfWeek? = null,
): String {
    if (specificDay != null) {
        val airing = slot.airingOn(specificDay)
        if (airing != null) {
            return "${Ar.time(airing.hour, airing.minute)} • ${Ar.duration(airing.durationMin)}"
        }
    }
    val times = when {
        slot.distinctTimes.size > 3 -> "${Ar.time(slot.hour, slot.minute)} (مواعيد متعددة)"
        slot.distinctTimes.size > 1 -> slot.distinctTimes.joinToString(" / ") { (h, m) -> Ar.time(h, m) }
        else -> Ar.time(slot.hour, slot.minute)
    }
    return "$times • ${Ar.duration(slot.durationMin)}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulePickerContent(
    loadedDaysCount: Int,
    hasTodayFeed: Boolean,
    nowMinutesCairo: Int,
    filtered: List<WeeklyProgramSlot>,
    addedKeys: Set<String>,
    filter: ScheduleFilter,
    query: String,
    loading: Boolean,
    error: String?,
    prevWeekLoaded: Boolean,
    loadingPrevWeek: Boolean,
    prevWeekError: String?,
    alreadySavedByName: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ScheduleFilter) -> Unit,
    onRefresh: () -> Unit,
    onLoadPreviousWeek: () -> Unit,
    onSelectSlot: (WeeklyProgramSlot) -> Unit,
    onWatchByName: (String) -> Unit,
    onBack: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val searching = query.trim().isNotEmpty()
    val trimmedQuery = query.trim()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text("جدول الإذاعة") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث الجدول")
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(
                            onClick = onCustomTime,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "إضافة برنامج بوقت يدوي",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .animateContentSize(),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("ابحث عن برنامج في جدول الأسبوع…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // Hide day filter chips while searching so scope is unambiguous ("searching across all loaded days").
            AnimatedVisibility(visible = !searching) {
                val filterItems = remember {
                    buildList {
                        add(ScheduleFilter.Today to "اليوم")
                        add(ScheduleFilter.AllWeek to "كل الأسبوع")
                        Ar.week.forEach { d -> add(ScheduleFilter.Weekday(d) to Ar.dayName(d)) }
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    items(filterItems, key = { it.first.toSavedKey() }) { (itemFilter, label) ->
                        FilterChip(
                            selected = filter == itemFilter,
                            onClick = { onFilterChange(itemFilter) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val subtitle = when {
                    loadedDaysCount == 0 && loading -> "جارٍ تحميل جدول الأسبوع…"
                    loadedDaysCount == 0 -> "لم يُحمَّل الجدول بعد"
                    searching -> "نتائج البحث في ${Ar.dayCount(loadedDaysCount)} (${Ar.num(filtered.size)} برنامج)"
                    filter == ScheduleFilter.Today -> "جدول اليوم (${Ar.num(filtered.size)} برنامج)"
                    filter == ScheduleFilter.AllWeek -> "جدول ${Ar.dayCount(loadedDaysCount)} (${Ar.num(filtered.size)} برنامج)"
                    filter is ScheduleFilter.Weekday -> "${Ar.dayName(filter.day)} (${Ar.num(filtered.size)} برنامج)"
                    else -> ""
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }

            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            if (filtered.isEmpty() && !loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        Text(
                            when {
                                loadedDaysCount == 0 -> "تعذّر تحميل الجدول"
                                searching -> "لا توجد نتائج لـ«$trimmedQuery» في ${Ar.dayCount(loadedDaysCount)}"
                                else -> "لا توجد برامج في هذا اليوم"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (loadedDaysCount == 0) {
                            OutlinedButton(onClick = onRefresh, shape = RoundedCornerShape(12.dp)) {
                                Text("إعادة المحاولة")
                            }
                        }
                        if (searching) {
                            SearchFallbackActions(
                                trimmedQuery = trimmedQuery,
                                hasResults = false,
                                prevWeekLoaded = prevWeekLoaded,
                                loadingPrevWeek = loadingPrevWeek,
                                prevWeekError = prevWeekError,
                                alreadySavedByName = alreadySavedByName,
                                onLoadPreviousWeek = onLoadPreviousWeek,
                                onWatchByName = { onWatchByName(trimmedQuery) },
                            )
                        }
                    }
                }
            } else {
                val activeDayFilter = (filter as? ScheduleFilter.Weekday)?.takeIf { !searching }?.day
                val grouped = remember(filtered, activeDayFilter, searching) {
                    if (searching) emptyList() else groupSlotsByPeriod(filtered, activeDayFilter)
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (searching) {
                        items(filtered, key = { it.key }) { slot ->
                            ScheduleSlotCard(
                                slot = slot,
                                added = slot.key in addedKeys,
                                onAirNow = isSlotOnAirNow(slot, nowMinutesCairo, hasTodayFeed),
                                hasTodayFeed = hasTodayFeed,
                                specificDay = null,
                                onClick = { onSelectSlot(slot) },
                            )
                        }
                    } else {
                        grouped.forEach { (period, periodSlots) ->
                            item(key = "header_${period.name}") {
                                Text(
                                    text = period.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                )
                            }
                            items(periodSlots, key = { it.key }) { slot ->
                                ScheduleSlotCard(
                                    slot = slot,
                                    added = slot.key in addedKeys,
                                    onAirNow = isSlotOnAirNow(slot, nowMinutesCairo, hasTodayFeed),
                                    hasTodayFeed = hasTodayFeed,
                                    specificDay = activeDayFilter,
                                    onClick = { onSelectSlot(slot) },
                                )
                            }
                        }
                    }

                    if (searching) {
                        item(key = "search_fallbacks") {
                            Spacer(Modifier.height(4.dp))
                            SearchFallbackActions(
                                trimmedQuery = trimmedQuery,
                                hasResults = true,
                                prevWeekLoaded = prevWeekLoaded,
                                loadingPrevWeek = loadingPrevWeek,
                                prevWeekError = prevWeekError,
                                alreadySavedByName = alreadySavedByName,
                                onLoadPreviousWeek = onLoadPreviousWeek,
                                onWatchByName = { onWatchByName(trimmedQuery) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleSlotCard(
    slot: WeeklyProgramSlot,
    added: Boolean,
    onAirNow: Boolean,
    hasTodayFeed: Boolean,
    specificDay: DayOfWeek?,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (added) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(
            width = if (added || onAirNow) 1.25.dp else 1.dp,
            color = when {
                added -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                onAirNow -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (onAirNow) {
                    StatusPill(
                        text = "على الهواء الآن",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        leadingContent = { LivePulseDot(color = MaterialTheme.colorScheme.secondary, size = 7.dp) },
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                Text(
                    text = slot.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (added) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatSlotTimeAndDuration(slot = slot, specificDay = specificDay),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (added) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (slot.observedDays != 0) {
                    Spacer(Modifier.height(2.dp))
                    val daysLine = buildString {
                        append(Ar.days(slot.observedDays))
                        if (!slot.airsToday && hasTodayFeed) append(" · لا يُذاع اليوم")
                    }
                    Text(
                        text = daysLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (added) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (added) {
                StatusPill(
                    text = "مضاف",
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    leadingContent = {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchFallbackActions(
    trimmedQuery: String,
    hasResults: Boolean,
    prevWeekLoaded: Boolean,
    loadingPrevWeek: Boolean,
    prevWeekError: String?,
    alreadySavedByName: Boolean,
    onLoadPreviousWeek: () -> Unit,
    onWatchByName: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!prevWeekLoaded) {
            OutlinedButton(
                onClick = onLoadPreviousWeek,
                enabled = !loadingPrevWeek,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                if (loadingPrevWeek) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("جارٍ البحث في الأسبوع السابق…")
                } else {
                    Text("بحث في الأسبوع السابق (١٤ يوماً)")
                }
            }
        }
        if (prevWeekError != null) {
            Text(
                prevWeekError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        if (!alreadySavedByName && (!hasResults || prevWeekLoaded)) {
            if (!hasResults && prevWeekLoaded) {
                Button(
                    onClick = onWatchByName,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Text("سجّل «$trimmedQuery» فور ظهوره في الجدول")
                }
            } else {
                FilledTonalButton(
                    onClick = onWatchByName,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Text("سجّل «$trimmedQuery» فور ظهوره في الجدول")
                }
            }
        }
    }
}
