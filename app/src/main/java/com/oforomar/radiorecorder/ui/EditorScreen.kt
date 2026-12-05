package com.oforomar.radiorecorder.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.bit
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Add or edit a program: name, Cairo time, duration, weekdays, and save folder. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    programId: Long?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val ctx = LocalContext.current
    val existing = remember(programId) { programId?.let { Repo.program(it) } }

    var name by rememberSaveable(programId) { mutableStateOf(existing?.name ?: "") }
    var hour by rememberSaveable(programId) { mutableIntStateOf(existing?.hour ?: 21) }
    var minute by rememberSaveable(programId) { mutableIntStateOf(existing?.minute ?: 0) }
    var duration by rememberSaveable(programId) { mutableIntStateOf(existing?.durationMin ?: 60) }
    var days by rememberSaveable(programId) { mutableIntStateOf(existing?.days ?: ALL_DAYS) }
    var specificDays by rememberSaveable(programId) { mutableStateOf(existing != null && existing.days != ALL_DAYS) }
    var folderUri by rememberSaveable(programId) { mutableStateOf(existing?.folderUri ?: "") }
    var folderOk by remember { mutableStateOf(true) }
    LaunchedEffect(folderUri) {
        folderOk = if (folderUri.isEmpty()) true else withContext(Dispatchers.IO) { Folders.isAvailable(ctx, folderUri) }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        when {
            !Folders.isSupported(tree) ->
                Toast.makeText(ctx, "اختر مجلداً على الهاتف أو بطاقة الذاكرة", Toast.LENGTH_LONG).show()
            !Folders.takePermission(ctx, tree) ->
                Toast.makeText(ctx, "تعذّر الحصول على إذن الكتابة في هذا المجلد", Toast.LENGTH_LONG).show()
            else -> {
                folderUri = tree.toString()
                folderOk = true
            }
        }
    }
    var showTime by rememberSaveable(programId) { mutableStateOf(false) }
    var timeEdited by rememberSaveable(programId) { mutableStateOf(false) }
    var nameError by rememberSaveable(programId) { mutableStateOf(false) }
    var daysError by rememberSaveable(programId) { mutableStateOf(false) }

    fun submit() {
        val missingName = name.isBlank()
        val finalDays = if (specificDays) days else ALL_DAYS
        val missingDays = finalDays == 0
        nameError = missingName
        daysError = missingDays
        if (missingName || missingDays) return

        val trimmedName = name.trim()
        val changedSchedule = existing == null ||
            existing.name != trimmedName ||
            existing.hour != hour ||
            existing.minute != minute
        val updatedSlot = if (timeEdited && existing?.scheduleId?.isNotEmpty() == true) {
            hour * 60 + minute
        } else {
            existing?.slotMinutes ?: -1
        }
        val msg = ProgramActions.saveProgram(
            ctx = ctx,
            program = (existing ?: Program(id = 0, name = "", hour = 0, minute = 0, durationMin = 0)).copy(
                name = trimmedName,
                hour = hour,
                minute = minute,
                durationMin = duration,
                days = finalDays,
                folderUri = folderUri,
                slotMinutes = updatedSlot,
                skippedDate = if (changedSchedule) "" else existing?.skippedDate.orEmpty(),
            ),
            isNew = existing == null,
        )
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        onSaved()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text(if (existing == null) "برنامج جديد" else "تعديل البرنامج") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Button(
                        onClick = { submit() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .heightIn(min = 56.dp),
                    ) {
                        Text(
                            text = if (existing == null) "إضافة البرنامج" else "حفظ التعديلات",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // 1. Name
            Column {
                SectionHeader("اسم البرنامج")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = false },
                    placeholder = { Text("مثال: قرآن الفجر") },
                    singleLine = true,
                    isError = nameError,
                    supportingText = {
                        Text(if (nameError) "اكتب اسماً للبرنامج" else "يُحفظ التسجيل بهذا الاسم")
                    },
                    textStyle = MaterialTheme.typography.titleMedium,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 2. Time — clean 16dp tonal card instead of a stretched pill button.
            Column {
                SectionHeader("موعد البرنامج (بتوقيت القاهرة)")
                Surface(
                    onClick = { showTime = true },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        Icon(
                            ClockIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = Ar.time(hour, minute),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "تغيير",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 3. Duration
            Column {
                MinuteStepper(
                    title = "مدة التسجيل",
                    valueText = Ar.duration(duration),
                    canDecrease = duration > 5,
                    canIncrease = duration < 600,
                    onDecrease = { duration = (duration - 5).coerceAtLeast(5) },
                    onIncrease = { duration = (duration + 5).coerceAtMost(600) },
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                        FilterChip(
                            selected = duration == m,
                            onClick = { duration = m },
                            label = { Text(Ar.duration(m)) },
                        )
                    }
                }
            }

            // 4. Days — full-row accessible radio touch targets + inline validation.
            Column {
                SectionHeader("أيام التسجيل")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RadioOptionCard(
                        label = "كل يوم",
                        selected = !specificDays,
                        onSelect = {
                            specificDays = false
                            daysError = false
                        },
                        modifier = Modifier.weight(1f),
                    )
                    RadioOptionCard(
                        label = "أيام محددة",
                        selected = specificDays,
                        onSelect = {
                            specificDays = true
                            if (days == ALL_DAYS) days = 0
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                AnimatedVisibility(visible = specificDays) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Ar.week.forEach { d ->
                                val on = (days and d.bit()) != 0
                                FilterChip(
                                    selected = on,
                                    onClick = {
                                        days = days xor d.bit()
                                        if (days != 0) daysError = false
                                    },
                                    label = { Text(Ar.dayName(d)) },
                                )
                            }
                        }
                        if (daysError) {
                            Text(
                                text = "اختر يوماً واحداً على الأقل",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }

            // 5. Save location
            FolderPickerField(
                programTitle = name.ifBlank { "اسم البرنامج" },
                folderUri = folderUri,
                folderOk = folderOk,
                onPickFolder = {
                    pickFolder.launch(if (folderUri.isEmpty()) Folders.musicInitialUri else Uri.parse(folderUri))
                },
                onResetFolder = { folderUri = ""; folderOk = true },
            )

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showTime) {
        TimePickerDialog(
            hour = hour,
            minute = minute,
            title = "موعد البرنامج (بتوقيت القاهرة)",
            onDismiss = { showTime = false },
            onConfirm = { h, m ->
                hour = h
                minute = m
                timeEdited = true
                showTime = false
            },
        )
    }
}

@Composable
private fun RadioOptionCard(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .selectable(
                selected = selected,
                onClick = onSelect,
                role = Role.RadioButton,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
