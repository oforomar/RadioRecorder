package com.oforomar.radiorecorder.ui

import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.record.Notifier
import com.oforomar.radiorecorder.sync.SyncScheduler
import com.oforomar.radiorecorder.ui.screens.editor.EditorRoute
import com.oforomar.radiorecorder.ui.screens.editor.EditorViewModel
import com.oforomar.radiorecorder.ui.screens.home.HomeRoute
import com.oforomar.radiorecorder.ui.screens.home.HomeViewModel
import com.oforomar.radiorecorder.ui.screens.recordings.RecordingsRoute
import com.oforomar.radiorecorder.ui.screens.recordings.RecordingsViewModel
import com.oforomar.radiorecorder.ui.screens.schedule.ScheduleRoute
import com.oforomar.radiorecorder.ui.screens.schedule.ScheduleViewModel
import com.oforomar.radiorecorder.ui.screens.settings.SettingsRoute
import com.oforomar.radiorecorder.ui.screens.settings.SettingsViewModel
import com.oforomar.radiorecorder.ui.theme.AppMotion
import com.oforomar.radiorecorder.ui.theme.RadioMinimalTheme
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

internal fun pushScreen(stack: List<Screen>, target: Screen): List<Screen> {
    if (stack.lastOrNull() == target) return stack
    return if (target == Screen.Home) listOf(Screen.Home) else stack + target
}

internal fun popScreen(stack: List<Screen>): List<Screen> =
    if (stack.size > 1) stack.dropLast(1) else listOf(Screen.Home)

internal fun serializeBackStack(stack: List<Screen>): String =
    stack.ifEmpty { listOf(Screen.Home) }.joinToString("|") { it.toSavedKey() }

internal fun deserializeBackStack(saved: String): List<Screen> {
    if (saved.isBlank()) return listOf(Screen.Home)
    val parsed = saved.split("|").map { Screen.fromSavedKey(it) }
    return if (parsed.firstOrNull() == Screen.Home) parsed else listOf(Screen.Home) + parsed
}

private val BackStackSaver = Saver<List<Screen>, String>(
    save = { serializeBackStack(it) },
    restore = { deserializeBackStack(it) },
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
    private val homeVm by lazy { ViewModelProvider(this)[HomeViewModel::class.java] }
    private val scheduleVm by lazy { ViewModelProvider(this)[ScheduleViewModel::class.java] }
    private val recordingsVm by lazy { ViewModelProvider(this)[RecordingsViewModel::class.java] }
    private val editorVm by lazy { ViewModelProvider(this)[EditorViewModel::class.java] }
    private val settingsVm by lazy { ViewModelProvider(this)[SettingsViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) {
            ScheduleSync.loadCached(applicationContext)
            ScheduleSync.loadCachedCatalog(applicationContext)
        }
        enableEdgeToEdge()
        readIntent(intent)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                )
                onDispose {}
            }
            RadioMinimalTheme(darkTheme = darkTheme, dynamicColor = false) {
                AppRoot(
                    openProgram = openProgram,
                    resumeTick = resumeTick.intValue,
                    player = playerVm.player,
                    homeViewModel = homeVm,
                    scheduleViewModel = scheduleVm,
                    recordingsViewModel = recordingsVm,
                    editorViewModel = editorVm,
                    settingsViewModel = settingsVm,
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
        SyncScheduler.schedulePeriodic(this)
        if (Repo.apiToken.isNotBlank()) {
            lifecycleScope.launch(Dispatchers.IO) { ScheduleSync.refreshIfStale(applicationContext) }
        }
    }

    private fun readIntent(intent: Intent?) {
        val id = intent?.getLongExtra(Notifier.EXTRA_OPEN_PROGRAM, -1L) ?: -1L
        if (id >= 0) openProgram.value = id
    }
}

@Composable
private fun AppRoot(
    openProgram: MutableState<Long?>,
    resumeTick: Int,
    player: Player,
    homeViewModel: HomeViewModel,
    scheduleViewModel: ScheduleViewModel,
    recordingsViewModel: RecordingsViewModel,
    editorViewModel: EditorViewModel,
    settingsViewModel: SettingsViewModel,
) {
    var backStack by rememberSaveable(stateSaver = BackStackSaver) { mutableStateOf(listOf<Screen>(Screen.Home)) }
    val currentScreen = backStack.lastOrNull() ?: Screen.Home
    var lastDepth by rememberSaveable { mutableIntStateOf(1) }

    fun navigate(target: Screen) {
        lastDepth = backStack.size
        backStack = pushScreen(backStack, target)
    }

    fun goBack() {
        lastDepth = backStack.size
        backStack = popScreen(backStack)
    }

    fun returnHome() {
        lastDepth = backStack.size
        backStack = listOf(Screen.Home)
    }

    LaunchedEffect(openProgram.value) {
        openProgram.value?.let {
            lastDepth = backStack.size
            backStack = listOf(Screen.Home, Screen.Recordings(it))
            openProgram.value = null
        }
    }
    LaunchedEffect(currentScreen) {
        if (currentScreen !is Screen.Recordings) {
            player.release()
            recordingsViewModel.onLeave()
        }
        if (currentScreen !is Screen.Edit) {
            editorViewModel.onExit()
        }
    }
    BackHandler(enabled = backStack.size > 1) { goBack() }

    val forward = backStack.size >= lastDepth

    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            // RTL direction: pushing enters from left (-x), popping enters from right (+x).
            val enterOffset: (Int) -> Int = { width -> if (forward) -width / 6 else width / 6 }
            val exitOffset: (Int) -> Int = { width -> if (forward) width / 8 else -width / 8 }
            (slideInHorizontally(AppMotion.slideSpring(), enterOffset) + fadeIn(AppMotion.standardSpring()))
                .togetherWith(slideOutHorizontally(AppMotion.slideSpring(), exitOffset) + fadeOut(AppMotion.standardSpring()))
        },
        label = "screen_transition",
    ) { screen ->
        when (screen) {
            Screen.Home -> HomeRoute(
                viewModel = homeViewModel,
                resumeTick = resumeTick,
                onAdd = { navigate(Screen.PickSchedule) },
                onEdit = { navigate(Screen.Edit(it)) },
                onRecordings = { navigate(Screen.Recordings(it)) },
                onSettings = { navigate(Screen.Settings) },
            )
            Screen.PickSchedule -> ScheduleRoute(
                viewModel = scheduleViewModel,
                onBack = { goBack() },
                onDone = { returnHome() },
                onCustomTime = { navigate(Screen.Edit(null)) },
            )
            is Screen.Edit -> EditorRoute(
                programId = screen.programId,
                viewModel = editorViewModel,
                onBack = { goBack() },
                onSaved = { returnHome() },
            )
            is Screen.Recordings -> RecordingsRoute(
                programId = screen.programId,
                viewModel = recordingsViewModel,
                player = player,
                onBack = { goBack() },
            )
            Screen.Settings -> SettingsRoute(
                viewModel = settingsViewModel,
                onBack = { goBack() },
            )
        }
    }
}
