package io.github.jeroenzzx.salustua

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Page { TestScreen() } }
    }
}

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Page { Text(stringResource(R.string.privacy)) } }
    }
}

@Composable
private fun Page(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    MaterialTheme(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
            }
        }
    }
}

private val NEEDED = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

private fun Context.allowed() = NEEDED.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Composable
private fun TestScreen() {
    val context = LocalContext.current
    val measurement by Recorder.measurement.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(context.allowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.allowed()
    }
    LifecycleResumeEffect(Unit) {
        allowed = context.allowed()
        onPauseOrDispose {}
    }

    Text(stringResource(R.string.title), style = MaterialTheme.typography.headlineMedium)
    val current = measurement
    if (current?.running != true) {
        if (allowed) {
            ChooseSensors()
        } else {
            Text(stringResource(R.string.allow_intro))
            Button(onClick = { ask.launch(NEEDED + Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(stringResource(R.string.allow))
            }
        }
        if (BuildConfig.DEBUG) {
            OutlinedButton(onClick = {
                Recorder.chosen = emptyList()
                MeasureService.start(context, demo = true)
            }) { Text("Demo") }
        }
    }
    if (current != null) {
        Result(current)
        if (current.running) {
            Button(onClick = { MeasureService.stop(context) }) { Text(stringResource(R.string.stop)) }
        } else {
            Share()
            SaveToHealth(current)
        }
    }
}

@Composable
private fun ChooseSensors() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var found by remember { mutableStateOf(emptyList<Found>()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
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

    Text(stringResource(R.string.choose), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(if (bluetoothOn) R.string.searching else R.string.bluetooth_off))
    found.forEach { sensor ->
        val address = sensor.device.address
        Row(
            Modifier.fillMaxWidth().toggleable(address in chosen, role = Role.Checkbox) {
                chosen = if (it) chosen + address else chosen - address
            }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(address in chosen, onCheckedChange = null)
            Column {
                Text(sensor.name)
                if (sensor.connected) {
                    Text(stringResource(R.string.connected_elsewhere), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Button(
        enabled = chosen.isNotEmpty(),
        onClick = {
            Recorder.chosen = found.filter { it.device.address in chosen }.map { it.device }
            MeasureService.start(context)
        },
    ) { Text(stringResource(R.string.start)) }
}

@Composable
private fun Result(measurement: Measurement) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(measurement.running) {
        while (measurement.running) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val end = measurement.end ?: maxOf(now, measurement.start)
    val seconds = (end - measurement.start) / 1000
    Text(
        stringResource(if (measurement.running) R.string.measuring else R.string.last),
        style = MaterialTheme.typography.titleLarge,
    )
    Text(stringResource(R.string.duration, "%d:%02d".format(seconds / 60, seconds % 60)))
    if (measurement.running) {
        measurement.links.forEach { (name, link) -> Text("$name: ${stringResource(link.text)}") }
    }
    Meter(R.string.heart_rate, measurement.heartRate, measurement, end)
    Meter(R.string.cadence, measurement.cadence, measurement, end)
    if (measurement.power.isNotEmpty()) Meter(R.string.power, measurement.power, measurement, end)
    if (measurement.speed.isNotEmpty()) Meter(R.string.speed, measurement.speed, measurement, end)
}

private val LinkState.text
    get() = when (this) {
        LinkState.CONNECTING -> R.string.state_connecting
        LinkState.CONNECTED -> R.string.state_connected
        LinkState.LOST -> R.string.state_lost
        LinkState.UNKNOWN -> R.string.state_unknown
    }

@Composable
private fun Meter(title: Int, readings: List<Reading>, measurement: Measurement, end: Long) {
    // An old value looks like a live one, so it goes after ten seconds.
    val live = readings.lastOrNull()?.takeIf { measurement.running && end - it.at < 10_000 }
    val stats = stats(readings, measurement.start, maxOf(end, readings.lastOrNull()?.at ?: 0))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (measurement.running) {
                Text(live?.value?.toString() ?: "–", style = MaterialTheme.typography.displayMedium)
            }
            Text(
                if (stats == null) {
                    stringResource(R.string.no_readings)
                } else {
                    stringResource(R.string.stats, stats.count, stats.average, stats.longestGapSeconds)
                },
            )
        }
    }
}

@Composable
private fun Share() {
    val context = LocalContext.current
    Button(onClick = {
        val file = Recorder.logFile ?: return@Button
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    }) { Text(stringResource(R.string.share_log)) }
    Text(stringResource(R.string.share_note), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SaveToHealth(measurement: Measurement) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val store = remember { HealthStore(context.applicationContext) }
    var rowing by remember { mutableStateOf(false) }

    fun tell(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun save() = scope.launch {
        try {
            store.save(measurement, rowing)
            Recorder.log("Saved to Health Connect, rowing: $rowing")
            tell(resources.getString(R.string.health_saved))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Recorder.log("Health Connect: $e")
            tell(resources.getString(R.string.health_failed, e.message))
        }
    }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (it.containsAll(HealthStore.PERMISSIONS)) save() else tell(resources.getString(R.string.health_denied))
    }

    fun begin(asRowing: Boolean) {
        rowing = asRowing
        scope.launch {
            when {
                !store.available -> tell(resources.getString(R.string.health_missing))
                store.allowed() -> save()
                else -> ask.launch(HealthStore.PERMISSIONS)
            }
        }
    }

    Text(stringResource(R.string.health_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.health_note))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { begin(false) }) { Text(stringResource(R.string.as_bike)) }
        OutlinedButton(onClick = { begin(true) }) { Text(stringResource(R.string.as_rowing)) }
    }
}
