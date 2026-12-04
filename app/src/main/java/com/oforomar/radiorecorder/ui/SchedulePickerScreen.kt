package com.oforomar.radiorecorder.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.style.TextDirection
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

@Composable
fun SchedulePickerScreen(
    onDone: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cachedFeed by ScheduleSync.feed.collectAsState()
    val savedPrograms by Repo.programs.collectAsState()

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
        },
        onBack = onDone,
        onCustomTime = onCustomTime,
    )

    pendingItem?.let { item ->
        val existing: Program? = pendingExisting
        AlertDialog(
            onDismissRequest = {
                if (!downloadingNow) {
                    pendingItemKey = null
                    Folders.releaseUnusedAsync(ctx)
                }
            },
            title = { Text(item.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (item.available && item.episodeId.isNotEmpty()) {
                        OutlinedButton(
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
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) {
                            if (downloadingNow) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(8.dp))
                                Text("جارٍ التحميل…")
                            } else {
                                Text("تحميل هذه الحلقة الآن (${Ar.size(item.bytes)})")
                            }
                        }
                    }
                    Text(
                        "مكان الحفظ",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedButton(
                        onClick = {
                            pickFolder.launch(
                                if (pendingFolderUri.isEmpty()) Folders.musicInitialUri else Uri.parse(pendingFolderUri),
                            )
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Icon(FolderIcon, contentDescription = null)
                        Spacer(Modifier.size(10.dp))
                        Text(
                            Folders.labelFor(item.title, pendingFolderUri),
                            style = MaterialTheme.typography.bodyMedium.merge(TextStyle(textDirection = TextDirection.Content)),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        when {
                            pendingFolderUri.isEmpty() -> "المجلد الافتراضي. اضغط لاختيار مجلد آخر."
                            !pendingFolderOk -> "هذا المجلد لم يعد متاحاً — اختر مجلداً آخر، وإلا ستُحفظ التسجيلات في المجلد الافتراضي."
                            else -> "تُحفظ تسجيلات هذا البرنامج مباشرة في هذا المجلد."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pendingFolderUri.isNotEmpty() && !pendingFolderOk) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (pendingFolderUri.isNotEmpty()) {
                        TextButton(onClick = { pendingFolderUri = ""; pendingFolderOk = true }) {
                            Text("الرجوع إلى المجلد الافتراضي")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !downloadingNow,
                    onClick = {
                        val msg = ProgramActions.saveFromSchedule(ctx, item, existing, pendingFolderUri)
                        pendingItemKey = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        onDone()
                    },
                ) {
                    Text(if (existing == null) "إضافة للتحميل التلقائي" else "حفظ")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !downloadingNow,
                    onClick = {
                        pendingItemKey = null
                        Folders.releaseUnusedAsync(ctx)
                    },
                ) {
                    Text("إلغاء")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulePickerContent(
    feed: ScheduleFeed?,
    selectedDate: String,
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
    Scaffold(
        topBar = {
            TopAppBar(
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
                placeholder = { Text("ابحث عن برنامج...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            val dates = feed?.availableDates.orEmpty()
            if (dates.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    dates.forEach { d ->
                        FilterChip(
                            selected = d == selectedDate,
                            onClick = { onSelectDate(d) },
                            label = { Text(d) },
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
                    feed != null && feed.date.isNotEmpty() -> "جدول ${feed.date} (${Ar.num(filtered.size)} برنامج)"
                    loading -> "جاري تحميل الجدول..."
                    else -> "لم يُحمَّل الجدول بعد"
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (feed == null) "تعذّر تحميل الجدول" else "لا توجد برامج مطابقة",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (feed == null) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onRefresh) {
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
                    items(filtered, key = { "${it.id}_${it.startMinutes}" }) { item ->
                        val added = "${item.id}_${item.startMinutes}" in addedKeys
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectItem(item) },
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
                                        item.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    val meta = buildString {
                                        append("${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}")
                                        if (item.available) append(" • متاح للتحميل")
                                    }
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (item.available) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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
                }
            }
        }
    }
}
