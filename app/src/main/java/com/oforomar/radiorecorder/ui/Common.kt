package com.oforomar.radiorecorder.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar

/** Custom glyphs not in material-icons-core so runtime dependencies stay minimal. */
val PauseIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Pause") {
        materialPath {
            moveTo(6f, 19f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineTo(6f); close()
            moveTo(14f, 5f); verticalLineToRelative(14f); horizontalLineToRelative(4f); verticalLineTo(5f); close()
        }
    }
}

val FolderIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Folder") {
        materialPath {
            moveTo(10f, 4f); horizontalLineTo(4f)
            curveToRelative(-1.1f, 0f, -1.99f, 0.9f, -1.99f, 2f)
            lineTo(2f, 18f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(8f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-8f)
            lineToRelative(-2f, -2f)
            close()
        }
    }
}

val StopIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Stop") {
        materialPath {
            moveTo(6f, 6f); horizontalLineToRelative(12f); verticalLineToRelative(12f); horizontalLineTo(6f); close()
        }
    }
}

val MinusIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Remove") {
        materialPath {
            moveTo(5f, 11f); horizontalLineToRelative(14f); verticalLineToRelative(2f); horizontalLineTo(5f); close()
        }
    }
}

val ClockIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Schedule") {
        materialPath {
            moveTo(11.99f, 2f)
            curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f)
            reflectiveCurveToRelative(4.47f, 10f, 9.99f, 10f)
            curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
            reflectiveCurveTo(17.52f, 2f, 11.99f, 2f)
            close()
            moveTo(12f, 20f)
            curveToRelative(-4.42f, 0f, -8f, -3.58f, -8f, -8f)
            reflectiveCurveToRelative(3.58f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.58f, 8f, 8f)
            reflectiveCurveToRelative(-3.58f, 8f, -8f, 8f)
            close()
            moveTo(12.5f, 7f)
            horizontalLineTo(11f)
            verticalLineToRelative(6f)
            lineToRelative(5.25f, 3.15f)
            lineToRelative(0.75f, -1.23f)
            lineToRelative(-4.5f, -2.67f)
            close()
        }
    }
}

val RadioIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Radio") {
        materialPath {
            moveTo(3.24f, 6.15f)
            curveTo(2.51f, 6.43f, 2f, 7.17f, 2f, 8f)
            verticalLineToRelative(12f)
            curveToRelative(0f, 1.1f, 0.89f, 2f, 2f, 2f)
            horizontalLineToRelative(16f)
            curveToRelative(1.11f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(8f)
            curveToRelative(0f, -1.11f, -0.89f, -2f, -2f, -2f)
            horizontalLineTo(8.3f)
            lineToRelative(8.26f, -3.34f)
            lineTo(15.88f, 1f)
            lineTo(3.24f, 6.15f)
            close()
            moveTo(7f, 20f)
            curveToRelative(-1.66f, 0f, -3f, -1.34f, -3f, -3f)
            reflectiveCurveToRelative(1.34f, -3f, 3f, -3f)
            reflectiveCurveToRelative(3f, 1.34f, 3f, 3f)
            reflectiveCurveToRelative(-1.34f, 3f, -3f, 3f)
            close()
            moveTo(20f, 12f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(2f)
            horizontalLineTo(4f)
            verticalLineTo(8f)
            horizontalLineToRelative(16f)
            verticalLineToRelative(4f)
            close()
        }
    }
}

val RewindIcon: ImageVector by lazy {
    materialIcon(name = "Filled.FastRewind") {
        materialPath {
            moveTo(11f, 18f); verticalLineTo(6f); lineToRelative(-8.5f, 6f); lineToRelative(8.5f, 6f); close()
            moveTo(11.5f, 12f); lineToRelative(8.5f, 6f); verticalLineTo(6f); lineToRelative(-8.5f, 6f); close()
        }
    }
}

val ForwardIcon: ImageVector by lazy {
    materialIcon(name = "Filled.FastForward") {
        materialPath {
            moveTo(4f, 18f); lineToRelative(8.5f, -6f); lineTo(4f, 6f); verticalLineToRelative(12f); close()
            moveTo(13f, 6f); verticalLineToRelative(12f); lineToRelative(8.5f, -6f); lineTo(13f, 6f); close()
        }
    }
}

val DownloadIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Download") {
        materialPath {
            moveTo(5f, 20f); horizontalLineToRelative(14f); verticalLineToRelative(-2f); horizontalLineTo(5f); verticalLineToRelative(2f); close()
            moveTo(19f, 9f); horizontalLineToRelative(-4f); verticalLineTo(3f); horizontalLineTo(9f); verticalLineToRelative(6f); horizontalLineTo(5f)
            lineToRelative(7f, 7f); lineToRelative(7f, -7f); close()
        }
    }
}

/** Shared emerald section label with comfortable Arabic rhythm. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(bottom = 8.dp),
    )
}

/** Compact semantic status pill used across cards (live, added, partial, failed, etc.). */
@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            if (leadingContent != null) leadingContent()
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Gently pulsing broadcast indicator dot for active live recordings. */
@Composable
fun LivePulseDot(
    color: Color = LocalRadioColors.current.liveRed,
    size: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "live_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_alpha",
    )
    Box(
        modifier = modifier
            .size(size)
            .scale(0.88f + 0.16f * pulse)
            .alpha(pulse)
            .background(color, CircleShape),
    )
}

/** Accessible numeric stepper shared by EditorScreen and SettingsScreen. */
@Composable
fun MinuteStepper(
    title: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val haptics = LocalHapticFeedback.current
    Column(modifier = modifier) {
        SectionHeader(title)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDecrease()
                    },
                    enabled = canDecrease,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(MinusIcon, contentDescription = "إنقاص")
                }
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onIncrease()
                    },
                    enabled = canIncrease,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "زيادة")
                }
            }
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Consistent SAF folder picker card shared by EditorScreen and SchedulePickerScreen. */
@Composable
fun FolderPickerField(
    programTitle: String,
    folderUri: String,
    folderOk: Boolean,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    val hasProblem = folderUri.isNotEmpty() && !folderOk
    Column(modifier = modifier) {
        if (showHeader) {
            SectionHeader("مكان الحفظ")
        }
        Surface(
            onClick = onPickFolder,
            shape = RoundedCornerShape(16.dp),
            color = if (hasProblem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                1.dp,
                if (hasProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Icon(
                    FolderIcon,
                    contentDescription = null,
                    tint = if (hasProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = Folders.labelFor(programTitle, folderUri),
                    style = MaterialTheme.typography.bodyLarge.merge(TextStyle(textDirection = TextDirection.Content)),
                    color = if (hasProblem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "تغيير",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            text = when {
                folderUri.isEmpty() -> "المجلد الافتراضي. اضغط لاختيار مجلد آخر لهذا البرنامج."
                !folderOk -> "هذا المجلد لم يعد متاحاً — اختر مجلداً آخر، وإلا ستُحفظ التسجيلات في المجلد الافتراضي."
                else -> "تُحفظ تسجيلات هذا البرنامج مباشرة في هذا المجلد."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (hasProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (folderUri.isNotEmpty()) {
            TextButton(onClick = onResetFolder) {
                Text("الرجوع إلى المجلد الافتراضي")
            }
        }
    }
}

/** A clock-face time picker in a dialog. The dial is kept left-to-right so numbers sit where people expect. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(
    hour: Int,
    minute: Int,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = state)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}

internal fun clampSeekPosition(positionMs: Int, deltaMs: Int, durationMs: Int): Int {
    if (durationMs <= 0) return 0
    return (positionMs.toLong() + deltaMs.toLong()).coerceIn(0L, durationMs.toLong()).toInt()
}

internal fun nextPlaybackSpeed(current: Float): Float = when {
    current < 1.1f -> 1.25f
    current < 1.4f -> 1.5f
    else -> 1f
}

internal fun formatPlaybackSpeed(speed: Float): String = when {
    speed >= 1.4f -> "${Ar.digits("1.5")}×"
    speed >= 1.1f -> "${Ar.digits("1.25")}×"
    else -> "${Ar.digits("1")}×"
}

/** One shared player for the recordings list, with ±15s skip and playback speed. */
class Player(private val ctx: Context) {
    var currentUri by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var duration by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    private var mp: MediaPlayer? = null

    /** Play/pause [uri]. Returns false if the file can't be played. */
    fun toggle(uri: String): Boolean {
        val current = mp
        if (uri == currentUri && current != null) {
            if (current.isPlaying) {
                current.pause(); playing = false
            } else {
                applySpeed(current, speed)
                current.start(); playing = true
            }
            return true
        }
        release()
        return try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(ctx, Uri.parse(uri))
                setOnCompletionListener { playing = false; position = 0 }
                prepare()
                applySpeed(this, speed)
                start()
            }
            mp = player
            currentUri = uri
            duration = player.duration.coerceAtLeast(0)
            playing = true
            true
        } catch (e: Exception) {
            release()
            false
        }
    }

    fun seekTo(ms: Int) {
        val clamped = clampSeekPosition(ms, 0, duration)
        mp?.seekTo(clamped)
        position = clamped
    }

    fun skipBy(deltaMs: Int) {
        val target = clampSeekPosition(position, deltaMs, duration)
        seekTo(target)
    }

    fun cycleSpeed() {
        val next = nextPlaybackSpeed(speed)
        speed = next
        mp?.let { player ->
            val wasPlaying = player.isPlaying
            applySpeed(player, next)
            if (!wasPlaying && player.isPlaying) {
                runCatching { player.pause() }
            }
        }
    }

    private fun applySpeed(player: MediaPlayer, value: Float) {
        if (value == 1f && !player.isPlaying) return
        runCatching {
            player.playbackParams = player.playbackParams.setSpeed(value)
        }
    }

    fun tick() {
        mp?.let { runCatching { position = it.currentPosition } }
    }

    fun release() {
        mp?.let { runCatching { it.release() } }
        mp = null
        currentUri = null
        playing = false
        position = 0
        duration = 0
        speed = 1f
    }
}

fun shareAudio(ctx: Context, uri: String, title: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("audio/mpeg")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** 3725000 ms → "١:٠٢:٠٥" */
fun clock(ms: Int): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    val text = if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.US, "%d:%02d", m, s)
    return Ar.digits(text)
}
