package io.github.jeroenzzx.salustua

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Theme { Screens() } }
    }

    override fun onStart() {
        super.onStart()
        app.scope.launch { app.health.sync() }
    }
}

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Theme { Page { Text(stringResource(R.string.privacy)) } } }
    }
}

@Composable
private fun Theme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    MaterialTheme(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

/** One scrolling column, no wider than reads well on the unfolded screen. */
@Composable
fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().imePadding().padding(20.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
    }
}

private const val HOME = "home"
private const val PROFILE = "profile"
private const val ENTER_ROWING = "rowing"

/** A recording takes over the screen. Otherwise [HOME], [PROFILE], [ENTER_ROWING] or the id of a workout. */
@Composable
private fun Screens() {
    val app = LocalContext.current.app
    val live by Recorder.live.collectAsStateWithLifecycle()
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(HOME) }
    val home = { screen = HOME }
    val current = live
    if (current != null) {
        if (current.running) RecordingScreen(current) else FinishScreen(current.workout) { screen = it?.toString() ?: HOME }
        return
    }
    BackHandler(enabled = screen != HOME) { home() }
    key(screen) {
        when (screen) {
            HOME -> HomeScreen(
                workouts,
                onProfile = { screen = PROFILE },
                onEnterRowing = { screen = ENTER_ROWING },
                onOpen = { screen = it.toString() },
            )
            PROFILE -> ProfileScreen(home)
            ENTER_ROWING -> EnterRowingScreen { screen = it?.toString() ?: HOME }
            else -> workouts.find { it.id.toString() == screen }?.let { WorkoutScreen(it, home) } ?: home()
        }
    }
}
