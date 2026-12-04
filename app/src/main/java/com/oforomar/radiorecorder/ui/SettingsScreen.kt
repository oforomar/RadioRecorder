package com.oforomar.radiorecorder.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var serverUrl by rememberSaveable { mutableStateOf(Repo.serverUrl) }
    var apiToken by rememberSaveable { mutableStateOf(Repo.apiToken) }
    var showToken by remember { mutableStateOf(false) }
    var wifiOnly by rememberSaveable { mutableStateOf(Repo.wifiOnlySync) }
    var lead by rememberSaveable { mutableIntStateOf(Repo.leadMin) }
    var trail by rememberSaveable { mutableIntStateOf(Repo.trailMin) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }

    fun save() {
        ProgramActions.saveSettings(
            ctx = ctx,
            serverUrl = serverUrl,
            apiToken = apiToken,
            wifiOnlySync = wifiOnly,
            leadMin = lead,
            trailMin = trail,
        )
        Toast.makeText(ctx, "تم الحفظ", Toast.LENGTH_SHORT).show()
        onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الإعدادات") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("رابط الخادم", style = MaterialTheme.typography.titleMedium)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it; testStatus = null },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(onClick = { serverUrl = Repo.DEFAULT_SERVER_URL }) {
                    Text("استعادة الرابط الافتراضي")
                }

                Text("رمز الخادم (API Token)", style = MaterialTheme.typography.titleMedium)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = apiToken,
                        onValueChange = { apiToken = it; testStatus = null },
                        singleLine = true,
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

                OutlinedButton(
                    enabled = !testing && serverUrl.isNotBlank(),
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    if (testing) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("جارٍ الاختبار…")
                    } else {
                        Text("اختبار الاتصال")
                    }
                }
                testStatus?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (msg.contains("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("التحميل التلقائي عبر الواي فاي فقط", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "يوفر باقة الهاتف أثناء تنزيل الحلقات في الخلفية.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
            }

            HorizontalDivider()

            Stepper(
                title = "دقائق إضافية قبل بداية البرنامج",
                value = lead,
                range = 0..10,
                onChange = { lead = it },
            )
            Stepper(
                title = "دقائق إضافية بعد نهاية البرنامج",
                value = trail,
                range = 0..15,
                onChange = { trail = it },
            )
            Text(
                "الدقائق الإضافية تحمي من تأخر البث ومن البرامج التي تطول عن موعدها عند قصّ الحلقة من الخادم.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
                Text("حفظ", style = MaterialTheme.typography.titleMedium)
            }

            Text(
                "التسجيلات تُحفظ افتراضياً في: الموسيقى › إذاعة القرآن › اسم البرنامج.\nلاختيار مجلد آخر لبرنامج، افتح «تعديل» البرنامج ثم «مكان الحفظ».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Stepper(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            FilledTonalIconButton(
                onClick = { onChange((value - 1).coerceIn(range)) },
                modifier = Modifier.size(56.dp),
            ) { Text("−", style = MaterialTheme.typography.headlineSmall) }
            Text(
                if (value == 0) "بدون" else Ar.minutes(value),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = { onChange((value + 1).coerceIn(range)) },
                modifier = Modifier.size(56.dp),
            ) { Icon(Icons.Default.Add, contentDescription = "زيادة") }
        }
    }
}
