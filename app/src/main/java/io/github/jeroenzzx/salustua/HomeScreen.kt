package io.github.jeroenzzx.salustua

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private val NEEDED = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

private fun Context.bluetoothAllowed() =
    NEEDED.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun HomeScreen(
    workouts: List<Workout>,
    onProfile: () -> Unit,
    onEnterRowing: () -> Unit,
    onOpen: (Long) -> Unit,
) = Page {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.bluetoothAllowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.bluetoothAllowed()
    }
    LifecycleResumeEffect(Unit) {
        allowed = context.bluetoothAllowed()
        onPauseOrDispose {}
    }

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        TextButton(onProfile) { Text(stringResource(R.string.profile)) }
    }
    if (allowed) {
        StartWorkout()
    } else {
        Text(stringResource(R.string.allow_intro))
        Button({ ask.launch(NEEDED + Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.allow)) }
    }
    TextButton(onEnterRowing) { Text(stringResource(R.string.enter_rowing)) }

    Text(stringResource(R.string.history), style = MaterialTheme.typography.titleLarge)
    if (workouts.isEmpty()) Text(stringResource(R.string.history_empty))
    workouts.forEach { workout ->
        Card({ onOpen(workout.id) }, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(workout.sport.title), style = MaterialTheme.typography.titleMedium)
                Text(dateText(workout.start), style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOfNotNull(
                        durationText(workout.seconds),
                        workout.heartRate.average()?.let { stringResource(R.string.bpm, it) },
                        workout.rowing?.let { stringResource(R.string.strokes_count, it.strokes) },
                        workout.kcal?.let { stringResource(R.string.kcal, it) },
                    ).joinToString(" · "),
                )
            }
        }
    }
}

@Composable
private fun StartWorkout() {
    val context = LocalContext.current
    val settings = context.app.settings
    val owner = LocalLifecycleOwner.current
    var found by remember { mutableStateOf(emptyList<Found>()) }
    var chosen by remember { mutableStateOf(settings.sensors) }
    var bluetoothOn by remember { mutableStateOf(true) }
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            while (adapter?.isEnabled != true) {
                bluetoothOn = false
                delay(1_000)
            }
            bluetoothOn = true
            searchSensors(context).collect { found = it }
        }
    }

    fun start(sport: Sport, demo: Boolean = false) {
        Recorder.chosen = found.filter { it.device.address in chosen }.map { it.device }
        MeasureService.start(context, sport, demo)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Sport.entries.forEach { sport ->
            Button({ start(sport) }, Modifier.weight(1f).heightIn(min = 72.dp)) {
                Text(stringResource(sport.title), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    if (BuildConfig.DEBUG) OutlinedButton({ start(Sport.ROWING, demo = true) }) { Text("Demo") }

    Text(stringResource(R.string.sensors), style = MaterialTheme.typography.titleLarge)
    val ready = found.count { it.device.address in chosen }
    Text(
        when {
            !bluetoothOn -> stringResource(R.string.bluetooth_off)
            chosen.isNotEmpty() && ready == chosen.size -> stringResource(R.string.sensors_ready)
            chosen.isNotEmpty() -> stringResource(R.string.sensors_missing, chosen.size - ready)
            else -> stringResource(R.string.searching)
        },
    )
    var all by remember { mutableStateOf(false) }
    // The neighbours' televisions are only shown when asked for.
    found.filter { all || it.likely || it.device.address in chosen }.forEach { sensor ->
        val address = sensor.device.address
        Row(
            Modifier.fillMaxWidth().toggleable(address in chosen, role = Role.Checkbox) {
                chosen = if (it) chosen + address else chosen - address
                settings.sensors = chosen
            }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(address in chosen, onCheckedChange = null)
            Text(sensor.name)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton({ all = !all }) { Text(stringResource(if (all) R.string.show_likely else R.string.show_all)) }
        if (chosen.isNotEmpty()) {
            TextButton({
                chosen = emptySet()
                settings.sensors = chosen
            }) { Text(stringResource(R.string.forget_sensors)) }
        }
    }
}
