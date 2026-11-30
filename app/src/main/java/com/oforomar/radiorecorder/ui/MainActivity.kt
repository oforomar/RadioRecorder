package com.oforomar.radiorecorder.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.record.Notifier
import com.oforomar.radiorecorder.schedule.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object PickSchedule : Screen
    data class Edit(val programId: Long?) : Screen
    data class Recordings(val programId: Long) : Screen
    data object Settings : Screen

    fun toSavedKey(): String = when (this) {
        Home -> "home"
        PickSchedule -> "pick"
        is Edit -> if (programId == null) "edit:new" else "edit:$programId"
        is Recordings -> "recordings:$programId"
        Settings -> "settings"
    }

    companion object {
        fun fromSavedKey(key: String): Screen = when {
            key == "home" -> Home
            key == "pick" -> PickSchedule
            key == "edit:new" -> Edit(null)
            key.startsWith("edit:") -> Edit(key.removePrefix("edit:").toLongOrNull())
            key.startsWith("recordings:") -> key.removePrefix("recordings:").toLongOrNull()?.let { Recordings(it) } ?: Home
            key == "settings" -> Settings
            else -> Home
        }
    }
}

private val ScreenSaver = Saver<Screen, String>(
    save = { it.toSavedKey() },
    restore = { Screen.fromSavedKey(it) },
)

/** Keeps recording playback alive across screen rotation and dark-mode changes. */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    val player = Player(application)

    override fun onCleared() {
        player.release()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private val openProgram = mutableStateOf<Long?>(null)
    private val resumeTick = mutableIntStateOf(0)
    private val playerVm by lazy { ViewModelProvider(this)[PlayerViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) { ScheduleSync.loadCached(applicationContext) }
        enableEdgeToEdge()
        readIntent(intent)
        setContent {
            RadioTheme {
                AppRoot(
                    openProgram = openProgram,
                    resumeTick = resumeTick.intValue,
                    player = playerVm.player,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        // Cheap and safe: re-arm every alarm, and pick up anything that should be on air now.
        Scheduler.rescheduleAll(this, catchUp = true)
        lifecycleScope.launch(Dispatchers.IO) { ScheduleSync.refreshIfStale(applicationContext) }
    }

    private fun readIntent(intent: Intent?) {
        val id = intent?.getLongExtra(Notifier.EXTRA_OPEN_PROGRAM, -1L) ?: -1L
        if (id >= 0) openProgram.value = id
    }
}

@Composable
private fun AppRoot(openProgram: MutableState<Long?>, resumeTick: Int, player: Player) {
    var screen by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Home) }

    LaunchedEffect(openProgram.value) {
        openProgram.value?.let {
            screen = Screen.Recordings(it)
            openProgram.value = null
        }
    }
    LaunchedEffect(screen) {
        if (screen !is Screen.Recordings) player.release()
    }
    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    when (val s = screen) {
        Screen.Home -> HomeScreen(
            resumeTick = resumeTick,
            onAdd = { screen = Screen.PickSchedule },
            onEdit = { screen = Screen.Edit(it) },
            onRecordings = { screen = Screen.Recordings(it) },
            onSettings = { screen = Screen.Settings },
        )
        Screen.PickSchedule -> SchedulePickerScreen(
            onDone = { screen = Screen.Home },
            onCustomTime = { screen = Screen.Edit(null) },
        )
        is Screen.Edit -> EditorScreen(programId = s.programId, onDone = { screen = Screen.Home })
        is Screen.Recordings -> RecordingsScreen(
            programId = s.programId,
            player = player,
            onBack = { screen = Screen.Home },
        )
        Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Home })
    }
}
