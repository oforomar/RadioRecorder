package com.oforomar.radiorecorder.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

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

internal fun groupItemsByPeriod(
    items: List<ScheduleItem>,
): List<Pair<BroadcastPeriod, List<ScheduleItem>>> {
    val buckets = linkedMapOf<BroadcastPeriod, MutableList<ScheduleItem>>()
    BroadcastPeriod.entries.forEach { buckets[it] = mutableListOf() }
    items.forEach { item ->
        buckets.getValue(periodForHour(item.hour)).add(item)
    }
    return buckets.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value }
}

internal fun isItemOnAirNow(
    item: ScheduleItem,
    nowMinutesCairo: Int,
    isToday: Boolean,
): Boolean {
    if (!isToday || item.durationMin <= 0) return false
    val start = item.startMinutes
    val end = start + item.durationMin
    return if (end <= 24 * 60) {
        nowMinutesCairo in start until end
    } else {
        nowMinutesCairo >= start || nowMinutesCairo < (end - 24 * 60)
    }
}

internal fun formatArchiveDateChip(isoDate: String, todayCairo: LocalDate): String {
    val parsed = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return Ar.digits(isoDate)
    return when (parsed) {
        todayCairo -> "اليوم"
        todayCairo.minusDays(1) -> "أمس"
        else -> Ar.shortDate(parsed)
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
    val cachedFeed by ScheduleSync.feed.collectAsState()
    val savedPrograms by Repo.programs.collectAsState()

    val nowCairo = remember { ZonedDateTime.now(ZoneId.of("Africa/Cairo")) }
    val todayCairo = remember(nowCairo) { nowCairo.toLocalDate() }
    val nowMinutesCairo = remember(nowCairo) { nowCairo.hour * 60 + nowCairo.minute }

    var selectedDate by rememberSaveable { mutableStateOf("") }
    var activeFeed by remember { mutableStateOf<ScheduleFeed?>(null) }
    val displayFeed = activeFeed ?: cachedFeed

    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var downloadingNow by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var pendingItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFolderUri by rememberSaveable { mutableStateOf("") }
    var pendingFolderOk by remember { mutableStateOf(true) }
    var pendingShowOptions by rememberSaveable { mutableStateOf(false) }

    val pendingItem = remember(displayFeed, pendingItemKey) {
        pendingItemKey?.let { key ->
            displayFeed?.programs?.firstOrNull { "${it.id}_${it.startMinutes}" == key }
        }
    }
    val pendingExisting = remember(savedPrograms, pendingItem) {
        pendingItem?.let { ScheduleSync.findMatchingProgram(savedPrograms, it) }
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

    fun loadDate(date: String?) {
        scope.launch {
            loading = true
            error = null
            val res = ScheduleSync.refresh(ctx, date = date?.takeIf { it.isNotBlank() })
            loading = false
            res.fold(
                onSuccess = { loaded ->
                    activeFeed = loaded
                    if (selectedDate.isBlank()) selectedDate = loaded.date
                },
                onFailure = { e ->
                    error = ServerClient.describeError(e)
                },
            )
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { ScheduleSync.loadCached(ctx) }
        loadDate(selectedDate.takeIf { it.isNotBlank() })
    }

    val filtered = remember(displayFeed, query) {
        val list = displayFeed?.programs.orEmpty()
        val q = query.trim()
        if (q.isEmpty()) list else list.filter { it.title.contains(q, ignoreCase = true) }
    }

    val addedKeys = remember(filtered, savedPrograms) {
        filtered.filter { ScheduleSync.findMatchingProgram(savedPrograms, it) != null }
            .map { "${it.id}_${it.startMinutes}" }
            .toSet()
    }

    SchedulePickerContent(
        feed = displayFeed,
        selectedDate = selectedDate.ifBlank { displayFeed?.date.orEmpty() },
        todayCairo = todayCairo,
        nowMinutesCairo = nowMinutesCairo,
        filtered = filtered,
        addedKeys = addedKeys,
        query = query,
        loading = loading,
        error = error,
        onQueryChange = { query = it },
        onSelectDate = { d ->
            selectedDate = d
            loadDate(d)
        },
        onRefresh = { loadDate(selectedDate.takeIf { it.isNotBlank() }) },
        onSelectItem = { item ->
            val existing = ScheduleSync.findMatchingProgram(savedPrograms, item)
            pendingItemKey = "${item.id}_${item.startMinutes}"
            pendingFolderUri = existing?.folderUri ?: ""
            pendingShowOptions = existing != null && existing.folderUri.isNotEmpty()
        },
        onBack = onBack,
        onCustomTime = onCustomTime,
    )

    pendingItem?.let { item ->
        val existing: Program? = pendingExisting
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (!downloadingNow) {
                    pendingItemKey = null
                    Folders.releaseUnusedAsync(ctx)
                }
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
                Text(item.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )

                // Primary 1-tap subscribe CTA right in thumb reach.
                Button(
                    enabled = !downloadingNow,
                    onClick = {
                        val msg = ProgramActions.saveFromSchedule(ctx, item, existing, pendingFolderUri)
                        pendingItemKey = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        onDone()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(
                        text = if (existing == null) "إضافة للتحميل التلقائي" else "حفظ التعديلات",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                if (item.available && item.episodeId.isNotEmpty()) {
                    FilledTonalButton(
                        enabled = !downloadingNow,
                        onClick = {
                            scope.launch {
                                downloadingNow = true
                                val res = EpisodeSync.downloadScheduleItem(
                                    ctx = ctx,
                                    item = item,
                                    programId = existing?.id ?: 0L,
                                    folderUri = pendingFolderUri,
                                )
                                downloadingNow = false
                                res.fold(
                                    onSuccess = {
                                        Toast.makeText(ctx, "تم تحميل الحلقة وحفظها ✓", Toast.LENGTH_LONG).show()
                                        pendingItemKey = null
                                    },
                                    onFailure = { e ->
                                        Toast.makeText(ctx, ServerClient.describeError(e), Toast.LENGTH_LONG).show()
                                    },
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        if (downloadingNow) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("جارٍ التحميل…")
                        } else {
                            Icon(DownloadIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "تحميل هذه الحلقة الآن (${Ar.size(item.bytes)})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                // Optional folder customization kept tidy until needed.
                TextButton(
                    enabled = !downloadingNow,
                    onClick = { pendingShowOptions = !pendingShowOptions },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (pendingShowOptions) "إخفاء خيارات مجلد الحفظ" else "اختيار مجلد حفظ مخصص",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        if (pendingShowOptions) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                    )
                }

                AnimatedVisibility(visible = pendingShowOptions) {
                    FolderPickerField(
                        programTitle = item.title,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulePickerContent(
    feed: ScheduleFeed?,
    selectedDate: String,
    todayCairo: LocalDate,
    nowMinutesCairo: Int,
    filtered: List<ScheduleItem>,
    addedKeys: Set<String>,
    query: String,
    loading: Boolean,
    error: String?,
    onQueryChange: (String) -> Unit,
    onSelectDate: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectItem: (ScheduleItem) -> Unit,
    onBack: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val searching = query.trim().isNotEmpty()
    val viewingToday = selectedDate == todayCairo.toString() || (selectedDate.isBlank() && feed?.date == todayCairo.toString())
    val grouped = remember(filtered, searching) {
        if (searching) emptyList() else groupItemsByPeriod(filtered)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text("جدول البرامج والأرشيف") },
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
                placeholder = { Text("ابحث عن برنامج…") },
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

            val dates = feed?.availableDates.orEmpty()
            if (dates.size > 1) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    dates.forEach { d ->
                        FilterChip(
                            selected = d == selectedDate,
                            onClick = { onSelectDate(d) },
                            label = { Text(formatArchiveDateChip(d, todayCairo)) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val subtitle = when {
                    feed != null && feed.date.isNotEmpty() ->
                        "جدول ${formatArchiveDateChip(feed.date, todayCairo)} (${Ar.num(filtered.size)} برنامج)"
                    loading -> "جارٍ تحميل الجدول…"
                    else -> "لم يُحمَّل الجدول بعد"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }

            if (error != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (filtered.isEmpty() && !loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (feed == null) "تعذّر تحميل الجدول" else "لا توجد برامج مطابقة",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (feed == null) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("إعادة المحاولة")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (searching) {
                        items(filtered, key = { "${it.id}_${it.startMinutes}" }) { item ->
                            val key = "${item.id}_${item.startMinutes}"
                            ScheduleItemCard(
                                item = item,
                                added = key in addedKeys,
                                onAirNow = isItemOnAirNow(item, nowMinutesCairo, viewingToday),
                                onClick = { onSelectItem(item) },
                            )
                        }
                    } else {
                        grouped.forEach { (period, periodItems) ->
                            item(key = "header_${period.name}") {
                                Text(
                                    text = period.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                )
                            }
                            items(periodItems, key = { "${it.id}_${it.startMinutes}" }) { item ->
                                val key = "${item.id}_${item.startMinutes}"
                                ScheduleItemCard(
                                    item = item,
                                    added = key in addedKeys,
                                    onAirNow = isItemOnAirNow(item, nowMinutesCairo, viewingToday),
                                    onClick = { onSelectItem(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleItemCard(
    item: ScheduleItem,
    added: Boolean,
    onAirNow: Boolean,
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
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (added) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (added) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.available) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (item.bytes > 0) "متاح للتحميل الفوري · ${Ar.size(item.bytes)}"
                        else "متاح للتحميل الفوري",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = if (added) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        else MaterialTheme.colorScheme.primary,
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
