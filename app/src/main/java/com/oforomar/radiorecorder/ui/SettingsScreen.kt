package com.oforomar.radiorecorder.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.util.Ar
import java.time.LocalTime

internal fun isValidStreamUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
    val schemeRest = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    val host = schemeRest.substringBefore('/').substringBefore('?').substringBefore(':')
    return host.isNotEmpty() && host.contains('.')
}

internal fun formatPaddingPreview(leadMin: Int, trailMin: Int): String {
    val baseStart = LocalTime.of(21, 0)
    val baseEnd = baseStart.plusMinutes(30)
    val actualStart = baseStart.minusMinutes(leadMin.coerceIn(0, 10).toLong())
    val actualEnd = baseEnd.plusMinutes(trailMin.coerceIn(0, 15).toLong())
    return "مثال: برنامج الساعة ${Ar.time(baseStart.hour, baseStart.minute)} (${Ar.duration(30)})\n" +
        "يُسجَّل من ${Ar.time(actualStart.hour, actualStart.minute)} حتى ${Ar.time(actualEnd.hour, actualEnd.minute)}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var url by rememberSaveable { mutableStateOf(Repo.streamUrl) }
    var lead by rememberSaveable { mutableIntStateOf(Repo.leadMin) }
    var trail by rememberSaveable { mutableIntStateOf(Repo.trailMin) }
    var showAdvanced by rememberSaveable { mutableStateOf(Repo.streamUrl != Repo.DEFAULT_STREAM_URL) }
    var urlError by rememberSaveable { mutableStateOf(false) }

    fun save() {
        val trimmed = url.trim()
        if (!isValidStreamUrl(trimmed)) {
            urlError = true
            showAdvanced = true
            return
        }
        ProgramActions.saveSettings(ctx, streamUrl = trimmed, leadMin = lead, trailMin = trail)
        Toast.makeText(ctx, "تم الحفظ", Toast.LENGTH_SHORT).show()
        onBack()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text("الإعدادات") },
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
                        onClick = { save() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .heightIn(min = 56.dp),
                    ) {
                        Text("حفظ الإعدادات", style = MaterialTheme.typography.labelLarge)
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
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            MinuteStepper(
                title = "يبدأ التسجيل قبل الموعد بـ",
                valueText = if (lead == 0) "بدون" else Ar.minutes(lead),
                canDecrease = lead > 0,
                canIncrease = lead < 10,
                onDecrease = { lead = (lead - 1).coerceIn(0, 10) },
                onIncrease = { lead = (lead + 1).coerceIn(0, 10) },
            )
            MinuteStepper(
                title = "ويستمر بعد نهاية البرنامج بـ",
                valueText = if (trail == 0) "بدون" else Ar.minutes(trail),
                canDecrease = trail > 0,
                canIncrease = trail < 15,
                onDecrease = { trail = (trail - 1).coerceIn(0, 15) },
                onIncrease = { trail = (trail + 1).coerceIn(0, 15) },
            )

            // Live example preview so non-technical users see the exact effect immediately.
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = formatPaddingPreview(lead, trail),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "الدقائق الإضافية تحمي من تأخر البث على الإنترنت ومن البرامج التي تطول عن موعدها.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }

            // Collapsible advanced stream URL section so casual users aren't intimidated.
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { showAdvanced = !showAdvanced },
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("خيارات متقدمة", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "رابط البث المباشر للإذاعة",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                if (showAdvanced) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                            )
                        }
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "لا تغيّره إلا إذا توقف التسجيل عن العمل وعرفت الرابط الجديد للإذاعة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = url,
                                    onValueChange = { url = it; urlError = false },
                                    singleLine = true,
                                    isError = urlError,
                                    supportingText = if (urlError) {
                                        { Text("أدخل رابطاً صحيحاً يبدأ بـ https:// أو http://") }
                                    } else null,
                                    shape = RoundedCornerShape(12.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            TextButton(
                                onClick = {
                                    url = Repo.DEFAULT_STREAM_URL
                                    urlError = false
                                },
                            ) {
                                Text("استعادة الرابط الأصلي")
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "التسجيلات تُحفظ افتراضياً في: الموسيقى › إذاعة القرآن › اسم البرنامج.\nلاختيار مجلد آخر لبرنامج، افتح قائمة البرنامج «⋮» ← «تعديل» ثم «مكان الحفظ».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}
