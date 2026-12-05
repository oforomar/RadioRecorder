package com.oforomar.radiorecorder.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

internal fun isValidServerUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
    val schemeRest = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    val host = schemeRest.substringBefore('/').substringBefore('?').substringBefore(':')
    return host.isNotEmpty() && (host.contains('.') || host.equals("localhost", ignoreCase = true))
}

internal fun formatPaddingPreview(leadMin: Int, trailMin: Int): String {
    val baseStart = LocalTime.of(21, 0)
    val baseEnd = baseStart.plusMinutes(30)
    val actualStart = baseStart.minusMinutes(leadMin.coerceIn(0, 10).toLong())
    val actualEnd = baseEnd.plusMinutes(trailMin.coerceIn(0, 15).toLong())
    return "مثال: برنامج الساعة ${Ar.time(baseStart.hour, baseStart.minute)} (${Ar.duration(30)})\n" +
        "تُقصّ الحلقة من ${Ar.time(actualStart.hour, actualStart.minute)} حتى ${Ar.time(actualEnd.hour, actualEnd.minute)}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    var serverUrl by rememberSaveable { mutableStateOf(Repo.serverUrl) }
    var apiToken by rememberSaveable { mutableStateOf(Repo.apiToken) }
    var showToken by remember { mutableStateOf(false) }
    var wifiOnly by rememberSaveable { mutableStateOf(Repo.wifiOnlySync) }
    var lead by rememberSaveable { mutableIntStateOf(Repo.leadMin) }
    var trail by rememberSaveable { mutableIntStateOf(Repo.trailMin) }
    var urlError by rememberSaveable { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }

    fun save() {
        val trimmedUrl = serverUrl.trim()
        if (!isValidServerUrl(trimmedUrl)) {
            urlError = true
            return
        }
        ProgramActions.saveSettings(
            ctx = ctx,
            serverUrl = trimmedUrl,
            apiToken = apiToken.trim(),
            wifiOnlySync = wifiOnly,
            leadMin = lead,
            trailMin = trail,
        )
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
            // 1. Server connection & token
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionHeader("اتصال الخادم")

                    Text("رابط الخادم", style = MaterialTheme.typography.titleSmall)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = {
                                serverUrl = it
                                urlError = false
                                testStatus = null
                            },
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
                    if (serverUrl.trim() != Repo.DEFAULT_SERVER_URL) {
                        TextButton(
                            onClick = {
                                serverUrl = Repo.DEFAULT_SERVER_URL
                                urlError = false
                                testStatus = null
                            },
                        ) {
                            Text("استعادة الرابط الافتراضي")
                        }
                    }

                    Text("رمز الخادم (API Token)", style = MaterialTheme.typography.titleSmall)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = apiToken,
                            onValueChange = { apiToken = it; testStatus = null },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                TextButton(onClick = { showToken = !showToken }) {
                                    Text(if (showToken) "إخفاء" else "إظهار")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    FilledTonalButton(
                        enabled = !testing && isValidServerUrl(serverUrl),
                        onClick = {
                            scope.launch {
                                testing = true
                                testStatus = null
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        ServerClient.fetchStatus(
                                            baseUrl = serverUrl.trim().trimEnd('/'),
                                            apiToken = apiToken.trim(),
                                        )
                                    }
                                }
                                testing = false
                                testStatus = res.fold(
                                    onSuccess = { st ->
                                        if (st.connected) "الاتصال ناجح ✓ — الخادم يسجّل الآن (${Ar.num(st.archiveDays)} يوم أرشيف)"
                                        else "الاتصال ناجح ✓ — لكن البث متوقف حالياً على الخادم"
                                    },
                                    onFailure = { e -> ServerClient.describeError(e) },
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("جارٍ الاختبار…")
                        } else {
                            Text("اختبار الاتصال", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    testStatus?.let { msg ->
                        val ok = msg.contains("✓")
                        Surface(
                            color = if (ok) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            // 2. Wi-Fi-only background downloads
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("التحميل التلقائي عبر الواي فاي فقط", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "يوفر باقة الهاتف أثناء تنزيل الحلقات في الخلفية.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            wifiOnly = it
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "التحميل التلقائي عبر الواي فاي فقط"
                        },
                    )
                }
            }

            // 3. Lead & trail clip padding
            MinuteStepper(
                title = "دقائق إضافية قبل بداية البرنامج",
                valueText = if (lead == 0) "بدون" else Ar.minutes(lead),
                canDecrease = lead > 0,
                canIncrease = lead < 10,
                onDecrease = { lead = (lead - 1).coerceIn(0, 10) },
                onIncrease = { lead = (lead + 1).coerceIn(0, 10) },
            )
            MinuteStepper(
                title = "دقائق إضافية بعد نهاية البرنامج",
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
                        text = "الدقائق الإضافية تحمي من تأخر البث ومن البرامج التي تطول عن موعدها عند قصّ الحلقة من الخادم.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }

            // 4. Storage location hint
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "التسجيلات تُحفظ افتراضياً في: الموسيقى › إذاعة القرآن › اسم البرنامج.\nلاختيار مجلد آخر لبرنامج، افتح قائمة البرنامج «⋮» ← «تعديل البرنامج» ثم «مكان الحفظ».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}
