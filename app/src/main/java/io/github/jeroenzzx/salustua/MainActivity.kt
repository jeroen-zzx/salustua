package io.github.jeroenzzx.salustua

import androidx.compose.runtime.remember
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private fun ComponentActivity.show(content: @Composable () -> Unit) {
    val bars = SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(bars, bars)
    setContent { FoldTheme(content) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideFromRecents(app.settings.lock)
        small = isInPictureInPictureMode
        show {
            // What was typed or opened is still there after the small window.
            val holder = rememberSaveableStateHolder()
            if (small) SmallBoard() else holder.SaveableStateProvider("screens") { Screens() }
        }
        lifecycleScope.launch {
            Recorder.live.map { it?.running to it?.pausedAt }.distinctUntilChanged().collect { SmallWindow.prepare(this@MainActivity) }
        }
    }

    private var small by mutableStateOf(false)

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        Lock.back()
        app.scope.launch { app.health.sync() }
        app.scope.launch { app.backup.run() }
    }

    override fun onStop() {
        super.onStop()
        Lock.left()
    }
}

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show {
            Shell(emptyList(), 0, {}) {
                Page(stringResource(R.string.app_name)) { Text(stringResource(R.string.privacy)) }
            }
        }
    }
}

val Tabs = listOf(
    Tab(R.string.train, Icons.Pulse),
    Tab(R.string.plans, Icons.List),
    Tab(R.string.history, Icons.Bars),
    Tab(R.string.health, Icons.Heart),
    Tab(R.string.settings, Icons.Sliders),
)

private const val ENTER_ROWING = "rowing"
private const val RECORDS = "records"
private val MOVES = Move.entries.map { it.name }
private const val SETTINGS = 4
private const val HISTORY = 2

/** A recording takes over the screen. Otherwise a tab, with [ENTER_ROWING], [RECORDS], a part of the settings or the id of a workout on top of it. */
@Composable
private fun Screens() {
    val app = LocalContext.current.app
    val live by Recorder.live.collectAsStateWithLifecycle()
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    fun finished(id: Long?) {
        open = id?.toString()
        if (id != null) tab = HISTORY
    }

    // From a record to its workout and back.
    var recordsOf by rememberSaveable { mutableStateOf<String?>(null) }
    var plansOf by rememberSaveable { mutableStateOf(app.settings.lastSport.takeIf { it in PLANNED } ?: Sport.RUNNING) }
    var fromRecords by rememberSaveable { mutableStateOf(false) }
    fun back() {
        open = if (fromRecords) RECORDS else null
        fromRecords = false
    }

    val current = live
    if (current != null) {
        Shell(emptyList(), 0, {}) {
            val count by Counter.count.collectAsStateWithLifecycle()
            val counting = count
            if (!current.running) FinishScreen(current.workout, ::finished)
            else if (counting != null) CountScreen(counting) else RecordingScreen(current)
        }
        return
    }
    // A workout that is running stays within reach, so stopping it never waits for a fingerprint.
    if (app.settings.lock && !Lock.open) return LockScreen()
    var welcomed by remember { mutableStateOf(app.settings.welcomed || workouts.isNotEmpty()) }
    if (!welcomed) return Shell(emptyList(), 0, {}) {
        WelcomeScreen {
            app.settings.welcomed = true
            welcomed = true
        }
    }
    BackHandler(enabled = open != null || tab != 0) { if (open != null) back() else tab = 0 }
    Shell(Tabs, tab, {
        tab = it
        open = null
        fromRecords = false
    }, side = if (tab == SETTINGS) ({ SettingsMenu(open) { open = it } }) else null) {
        val workout = open?.let { id -> workouts.find { it.id.toString() == id } }
        key(tab, open) {
            when {
                open == ENTER_ROWING -> EnterRowingScreen(::finished)
                workout != null -> WorkoutScreen(workout, { open = it.toString() }, ::back)
                tab == 0 -> TrainScreen { open = ENTER_ROWING }
                tab == 1 && open == null -> PlansScreen(plansOf, { plansOf = it }, { open = it.toString() }, { open = it.name }) { tab = 0 }
                tab == 1 && open in MOVES -> ChallengeScreen(Move.valueOf(open!!), {
                    tab = 0
                    open = null
                }) { open = null }
                tab == 1 -> open?.toIntOrNull()?.let { index ->
                    if (plansOf == Sport.STRENGTH) RoutineScreen(index) { open = null } else PlanScreen(plansOf, index) { open = null }
                }
                tab == HISTORY && open == RECORDS -> RecordsScreen(workouts, recordsOf, { recordsOf = it }, {
                    fromRecords = true
                    open = it.toString()
                }) { open = null }
                tab == HISTORY -> HistoryScreen(workouts, { open = RECORDS }) { open = it.toString() }
                tab == 3 -> HealthScreen(workouts)
                else -> SettingsScreen(open) { open = it }
            }
        }
    }
}
