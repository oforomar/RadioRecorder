package com.oforomar.radiorecorder.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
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

@Composable
fun SchedulePickerScreen(
    onDone: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val weekly by ScheduleSync.weekly.collectAsState()
    val savedPrograms by Repo.programs.collectAsState()

    val todayCairo = remember { LocalDate.now(Scheduler.CAIRO_ZONE) }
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
        },
        onWatchByName = { name ->
            pendingSlotKey = null
            pendingWatchName = name.trim()
            pendingFolderUri = ""
        },
        onBack = onDone,
        onCustomTime = onCustomTime,
    )

    pendingSlot?.let { slot ->
        val existing: Program? = pendingExisting
        val canLockDays = slot.observedDays != 0 && (slot.observedDays and ALL_DAYS) != ALL_DAYS
        AlertDialog(
            onDismissRequest = {
                pendingSlotKey = null
                Folders.releaseUnusedAsync(ctx)
            },
            title = { Text(slot.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        formatSlotTimeAndDuration(slot),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (slot.observedDays != 0) {
                        Text(
                            "أيام الإذاعة: ${Ar.days(slot.observedDays)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!slot.airsToday && hasTodayFeed) {
                        Text(
                            "لا يُذاع اليوم — سيُسجَّل تلقائياً في موعده القادم.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (canLockDays) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { pendingLockDays = !pendingLockDays },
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
                    PickerFolderSection(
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
            },
            confirmButton = {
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
                ) {
                    Text(if (existing == null) "إضافة" else "حفظ")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingSlotKey = null
                        Folders.releaseUnusedAsync(ctx)
                    },
                ) {
                    Text("إلغاء")
                }
            },
        )
    }

    pendingWatchName?.let { watchName ->
        AlertDialog(
            onDismissRequest = {
                pendingWatchName = null
                Folders.releaseUnusedAsync(ctx)
            },
            title = { Text(watchName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "سيتم مراقبة جدول الإذاعة يومياً، وبمجرد ظهور «$watchName» سيُضبط موعده تلقائياً ويبدأ التسجيل.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PickerFolderSection(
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
            },
            confirmButton = {
                Button(
                    onClick = {
                        val msg = ProgramActions.saveAwaitingProgram(ctx, watchName, pendingFolderUri)
                        pendingWatchName = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        onDone()
                    },
                ) {
                    Text("إضافة")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingWatchName = null
                        Folders.releaseUnusedAsync(ctx)
                    },
                ) {
                    Text("إلغاء")
                }
            },
        )
    }
}

@Composable
private fun PickerFolderSection(
    programTitle: String,
    folderUri: String,
    folderOk: Boolean,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
) {
    Text(
        "مكان الحفظ",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
    OutlinedButton(
        onClick = onPickFolder,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Icon(FolderIcon, contentDescription = null)
        Spacer(Modifier.size(10.dp))
        Text(
            Folders.labelFor(programTitle, folderUri),
            style = MaterialTheme.typography.bodyMedium.merge(TextStyle(textDirection = TextDirection.Content)),
            modifier = Modifier.weight(1f),
        )
    }
    Text(
        when {
            folderUri.isEmpty() -> "المجلد الافتراضي. اضغط لاختيار مجلد آخر."
            !folderOk -> "هذا المجلد لم يعد متاحاً — اختر مجلداً آخر، وإلا ستُحفظ التسجيلات في المجلد الافتراضي."
            else -> "تُحفظ تسجيلات هذا البرنامج مباشرة في هذا المجلد."
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (folderUri.isNotEmpty() && !folderOk) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
    if (folderUri.isNotEmpty()) {
        TextButton(onClick = onResetFolder) {
            Text("الرجوع إلى المجلد الافتراضي")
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
        topBar = {
            TopAppBar(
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextButton(onClick = onCustomTime) {
                    Text(
                        "إضافة برنامج بوقت يدوي",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("ابحث عن برنامج في جدول الأسبوع...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))

            val filterItems = remember {
                buildList {
                    add(ScheduleFilter.Today to "اليوم")
                    add(ScheduleFilter.AllWeek to "كل الأسبوع")
                    Ar.week.forEach { d -> add(ScheduleFilter.Weekday(d) to Ar.dayName(d)) }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(filterItems, key = { it.first.toSavedKey() }) { (itemFilter, label) ->
                    FilterChip(
                        selected = !searching && filter == itemFilter,
                        onClick = { onFilterChange(itemFilter) },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val subtitle = when {
                    loadedDaysCount == 0 && loading -> "جاري تحميل جدول الأسبوع..."
                    loadedDaysCount == 0 -> "لم يُحمَّل الجدول بعد"
                    searching -> "البحث في ${Ar.dayCount(loadedDaysCount)} (${Ar.num(filtered.size)} برنامج)"
                    filter == ScheduleFilter.Today -> "جدول اليوم (${Ar.num(filtered.size)} برنامج)"
                    filter == ScheduleFilter.AllWeek -> "جدول ${Ar.dayCount(loadedDaysCount)} (${Ar.num(filtered.size)} برنامج)"
                    filter is ScheduleFilter.Weekday -> "${Ar.dayName(filter.day)} (${Ar.num(filtered.size)} برنامج)"
                    else -> ""
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }

            if (error != null) {
                Text(
                    error,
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
                            OutlinedButton(onClick = onRefresh) {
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
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.key }) { slot ->
                        val added = slot.key in addedKeys
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSlot(slot) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (added) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        slot.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        formatSlotTimeAndDuration(
                                            slot = slot,
                                            specificDay = activeDayFilter,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (slot.observedDays != 0) {
                                        Spacer(Modifier.height(2.dp))
                                        val daysLine = buildString {
                                            append(Ar.days(slot.observedDays))
                                            if (!slot.airsToday && hasTodayFeed) append(" · لا يُذاع اليوم")
                                        }
                                        Text(
                                            daysLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (added) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "مضاف",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.size(4.dp))
                                        Text(
                                            "مضاف",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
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
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                if (loadingPrevWeek) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("جاري البحث في الأسبوع السابق…")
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Text("سجّل «$trimmedQuery» فور ظهوره في الجدول")
                }
            } else {
                FilledTonalButton(
                    onClick = onWatchByName,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("سجّل «$trimmedQuery» فور ظهوره في الجدول")
                }
            }
        }
    }
}
