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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.schedule.Scheduler
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulePickerScreen(
    onDone: () -> Unit,
    onCustomTime: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val feed by ScheduleSync.feed.collectAsState()
    val savedPrograms by Repo.programs.collectAsState()

    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var pendingItem by remember { mutableStateOf<ScheduleItem?>(null) }
    var pendingExisting by remember { mutableStateOf<Program?>(null) }
    var pendingFolderUri by remember { mutableStateOf("") }
    var pendingFolderOk by remember { mutableStateOf(true) }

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

    fun triggerRefresh() {
        scope.launch {
            loading = true
            error = null
            val res = ScheduleSync.refresh(ctx)
            loading = false
            if (res.isFailure) {
                error = "تعذّر تحديث الجدول — تحقق من الاتصال بالإنترنت"
            }
        }
    }

    LaunchedEffect(Unit) {
        ScheduleSync.loadCached(ctx)
        triggerRefresh()
    }

    val filtered = remember(feed, query) {
        val list = feed?.programs.orEmpty()
        val q = query.trim()
        if (q.isEmpty()) list else list.filter { it.title.contains(q, ignoreCase = true) }
    }

    fun matchingProgram(item: ScheduleItem): Program? = savedPrograms.firstOrNull { p ->
        val sameTitle = (p.scheduleId.isNotEmpty() && p.scheduleId == item.id) || p.name == item.title
        if (!sameTitle) return@firstOrNull false
        val anchor = if (p.slotMinutes >= 0) p.slotMinutes else p.hour * 60 + p.minute
        ScheduleSync.circularMinuteDiff(anchor, item.startMinutes) <= 60
    }

    fun openConfirm(item: ScheduleItem) {
        val existing = matchingProgram(item)
        pendingItem = item
        pendingExisting = existing
        pendingFolderUri = existing?.folderUri ?: ""
        pendingFolderOk = Folders.isAvailable(ctx, pendingFolderUri)
    }

    fun saveProgram(item: ScheduleItem, existing: Program?, folderUri: String) {
        val saved = Repo.upsert(
            (existing ?: Program(id = 0, name = item.title, hour = item.hour, minute = item.minute, durationMin = item.durationMin)).copy(
                hour = item.hour,
                minute = item.minute,
                durationMin = item.durationMin,
                folderUri = folderUri,
                scheduleId = item.id,
                slotMinutes = item.startMinutes,
            ),
        )
        Folders.releaseUnused(ctx)
        val occ = Scheduler.schedule(ctx, saved, catchUp = true)
        val msg = when {
            !saved.enabled -> "تم الحفظ"
            occ == null -> if (existing == null) "تمت الإضافة" else "تم الحفظ"
            occ.startAt <= System.currentTimeMillis() + 5_000 -> "البرنامج على الهواء الآن — بدأ التسجيل"
            else -> "سيُسجَّل «${saved.name}» ${Ar.relativeDay(occ.airDate)} الساعة ${Ar.time(saved.hour, saved.minute)}"
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        onDone()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("برامج اليوم") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = { triggerRefresh() }, enabled = !loading) {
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
                onValueChange = { query = it },
                placeholder = { Text("ابحث عن برنامج...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val subtitle = when {
                    feed != null && feed!!.date.isNotEmpty() -> "جدول ${feed!!.date} (${filtered.size} برنامج)"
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
                    error!!,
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
                            OutlinedButton(onClick = { triggerRefresh() }) {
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
                        val added = matchingProgram(item) != null
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openConfirm(item) },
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
                                    Text(
                                        "${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

    pendingItem?.let { item ->
        val existing = pendingExisting
        AlertDialog(
            onDismissRequest = {
                pendingItem = null
                pendingExisting = null
                Folders.releaseUnused(ctx)
            },
            title = { Text(item.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${Ar.time(item.hour, item.minute)} • ${Ar.duration(item.durationMin)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                    onClick = {
                        saveProgram(item, existing, pendingFolderUri)
                        pendingItem = null
                        pendingExisting = null
                    },
                ) {
                    Text(if (existing == null) "إضافة" else "حفظ")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingItem = null
                        pendingExisting = null
                        Folders.releaseUnused(ctx)
                    },
                ) {
                    Text("إلغاء")
                }
            },
        )
    }
}