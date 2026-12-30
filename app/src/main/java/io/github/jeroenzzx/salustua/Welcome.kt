package io.github.jeroenzzx.salustua

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

private const val STEPS = 3

/** What someone who has never seen the app wants to know first. Nothing in it has to be answered. */
@Composable
fun WelcomeScreen(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }
    val last = step == STEPS - 1
    key(step) {
        Page(
            stringResource(
                when (step) {
                    0 -> R.string.welcome
                    1 -> R.string.sensors
                    else -> R.string.welcome_places
                },
            ),
            bottom = {
                if (!last) SecondaryButton(stringResource(R.string.skip), onDone, Modifier.weight(1f))
                PrimaryButton(stringResource(if (last) R.string.begin else R.string.next_page), { if (last) onDone() else step++ }, Modifier.weight(1f))
            },
        ) {
            when (step) {
                0 -> AboutApp()
                1 -> AboutSensors()
                else -> AboutPlaces()
            }
            Text(stringResource(R.string.page_of, step + 1, STEPS), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** All of it on one page, to read again from the settings. */
@Composable
fun Explanation() {
    AboutApp()
    AboutSensors()
    AboutPlaces()
}

@Composable
private fun AboutApp() {
    Panel {
        Text(stringResource(R.string.welcome_what), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.welcome_how), color = Fold.Quiet)
    }
    Panel(stringResource(R.string.welcome_yours)) {
        Text(stringResource(R.string.welcome_yours_note), color = Fold.Quiet)
        Hairline()
        Text(stringResource(R.string.welcome_medical), color = Fold.Quiet)
    }
}

@Composable
private fun AboutSensors() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.bluetoothAllowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.bluetoothAllowed()
    }
    LifecycleResumeEffect(Unit) {
        allowed = context.bluetoothAllowed()
        onPauseOrDispose {}
    }
    Panel(stringResource(R.string.welcome_devices)) {
        Text(stringResource(R.string.welcome_devices_note), color = Fold.Quiet)
        Hairline()
        if (allowed) {
            Text(stringResource(R.string.welcome_allowed))
        } else {
            Text(stringResource(R.string.welcome_allow), color = Fold.Quiet)
            SecondaryButton(stringResource(R.string.allow), { ask.launch(NEEDED + Manifest.permission.POST_NOTIFICATIONS) })
        }
    }
    Panel(stringResource(R.string.welcome_without)) { Text(stringResource(R.string.welcome_without_note), color = Fold.Quiet) }
}

@Composable
private fun AboutPlaces() {
    val notes = listOf(R.string.about_train, R.string.about_plans, R.string.about_history, R.string.about_health, R.string.about_settings)
    Panel {
        Tabs.zip(notes).forEachIndexed { index, (tab, note) ->
            if (index > 0) Hairline()
            Row(Modifier.together(), Arrangement.spacedBy(16.dp)) {
                Icon(tab.icon, null, Modifier.padding(top = 2.dp).size(20.dp), Fold.Sand)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(tab.title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(note), color = Fold.Quiet)
                }
            }
        }
    }
}
