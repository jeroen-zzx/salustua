package io.github.jeroenzzx.salustua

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
        show { Screens() }
    }

    override fun onStart() {
        super.onStart()
        Lock.back()
        app.scope.launch { app.health.sync() }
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

private val Tabs = listOf(
    Tab(R.string.train, Icons.Pulse),
    Tab(R.string.history, Icons.Bars),
    Tab(R.string.health, Icons.Heart),
    Tab(R.string.profile, Icons.Person),
    Tab(R.string.settings, Icons.Sliders),
)

private const val ENTER_ROWING = "rowing"

/** A recording takes over the screen. Otherwise a tab, with [ENTER_ROWING] or the id of a workout on top of it. */
@Composable
private fun Screens() {
    val app = LocalContext.current.app
    val live by Recorder.live.collectAsStateWithLifecycle()
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    fun finished(id: Long?) {
        open = id?.toString()
        if (id != null) tab = 1
    }

    val current = live
    if (current != null) {
        Shell(emptyList(), 0, {}) {
            if (current.running) RecordingScreen(current) else FinishScreen(current.workout, ::finished)
        }
        return
    }
    // A workout that is running stays within reach, so stopping it never waits for a fingerprint.
    if (app.settings.lock && !Lock.open) return LockScreen()
    BackHandler(enabled = open != null || tab != 0) { if (open != null) open = null else tab = 0 }
    Shell(Tabs, tab, {
        tab = it
        open = null
    }) {
        val workout = open?.let { id -> workouts.find { it.id.toString() == id } }
        key(tab, open) {
            when {
                open == ENTER_ROWING -> EnterRowingScreen(::finished)
                workout != null -> WorkoutScreen(workout) { open = null }
                tab == 0 -> TrainScreen { open = ENTER_ROWING }
                tab == 1 -> HistoryScreen(workouts) { open = it.toString() }
                tab == 2 -> HealthScreen(workouts)
                tab == 3 -> ProfileScreen()
                else -> SettingsScreen()
            }
        }
    }
}
