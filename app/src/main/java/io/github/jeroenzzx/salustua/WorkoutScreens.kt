package io.github.jeroenzzx.salustua

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val Sport.title
    get() = when (this) {
        Sport.BIKE -> R.string.bike
        Sport.ROWING -> R.string.rowing
    }

fun durationText(seconds: Long): String =
    if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

fun dateText(at: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

private val LinkState.text
    get() = when (this) {
        LinkState.CONNECTING -> R.string.state_connecting
        LinkState.CONNECTED -> R.string.state_connected
        LinkState.LOST -> R.string.state_lost
        LinkState.UNKNOWN -> R.string.state_unknown
    }

@Composable
fun RecordingScreen(live: Live) = Page {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val workout = live.workout
    val paused = live.pausedAt != null
    Text(
        stringResource(workout.sport.title) + if (paused) " · " + stringResource(R.string.paused) else "",
        style = MaterialTheme.typography.headlineMedium,
    )
    Text(durationText(live.until(maxOf(now, workout.start)).seconds), style = MaterialTheme.typography.displayLarge)
    LiveValue(R.string.heart_rate, workout.heartRate, now)
    if (workout.sport == Sport.BIKE || workout.cadence.isNotEmpty()) LiveValue(R.string.cadence, workout.cadence, now)
    live.links.forEach { (name, link) -> Text("$name: ${stringResource(link.text)}") }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            { if (paused) Recorder.resume() else Recorder.pause() }, Modifier.weight(1f).heightIn(min = 64.dp),
        ) { Text(stringResource(if (paused) R.string.resume else R.string.pause)) }
        Button({ MeasureService.stop(context) }, Modifier.weight(1f).heightIn(min = 64.dp)) {
            Text(stringResource(R.string.stop))
        }
    }
}

@Composable
private fun LiveValue(title: Int, readings: List<Reading>, now: Long) {
    // An old value looks like a live one, so it goes after ten seconds.
    val value = readings.lastOrNull()?.takeIf { now - it.at < 10_000 }?.value
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(value?.toString() ?: "–", style = MaterialTheme.typography.displayLarge)
            readings.average()?.let { Text(stringResource(R.string.average, it)) }
        }
    }
}

/** Stores a workout, and hands it to Health Connect when that goes by itself. */
private fun Context.keep(workout: Workout) {
    app.workouts.save(workout)
    app.scope.launch { app.health.sync() }
}

/** After stopping. [onDone] gets the id of the saved workout, or null when it was thrown away. */
@Composable
fun FinishScreen(workout: Workout, onDone: (Long?) -> Unit) = Page {
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    Text(stringResource(R.string.done), style = MaterialTheme.typography.headlineMedium)
    Text("${stringResource(workout.sport.title)} · ${durationText(workout.seconds)}")

    fun save(entry: Pair<Int, Int>?) {
        context.keep(workout.calculated(context.app.settings.profile.value, entry))
        Recorder.clear(context)
        onDone(workout.id)
    }

    if (workout.sport == Sport.ROWING) {
        RowingForm(null, onSave = ::save)
        TextButton({ save(null) }) { Text(stringResource(R.string.save_without_strokes)) }
    } else {
        Button({ save(null) }) { Text(stringResource(R.string.save)) }
    }
    TextButton({ discard = true }) { Text(stringResource(R.string.discard)) }
    if (discard) {
        Confirm(R.string.discard_question, R.string.discard, { discard = false }) {
            Recorder.clear(context)
            onDone(null)
        }
    }
}

@Composable
private fun Confirm(question: Int, yes: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(stringResource(question)) },
    confirmButton = {
        TextButton({
            onClose()
            onYes()
        }) { Text(stringResource(yes)) }
    },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun NumberField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )

/** Accepts a decimal comma. */
fun String.number() = trim().replace(',', '.').toDoubleOrNull()

/** Level and strokes. With [minutes], only complete once that is a number too. */
@Composable
private fun RowingForm(rowing: Rowing?, minutesOk: Boolean = true, onSave: (Pair<Int, Int>) -> Unit) {
    var level by rememberSaveable { mutableStateOf(rowing?.level?.toString().orEmpty()) }
    var strokes by rememberSaveable { mutableStateOf(rowing?.strokes?.toString().orEmpty()) }
    val levelValue = level.trim().toIntOrNull()?.takeIf { it in 1..Profile.LEVELS }
    val strokesValue = strokes.trim().toIntOrNull()?.takeIf { it in 1..99_999 }
    NumberField(stringResource(R.string.level, Profile.LEVELS), level) { level = it }
    NumberField(stringResource(R.string.strokes), strokes) { strokes = it }
    Button(
        { if (levelValue != null && strokesValue != null) onSave(levelValue to strokesValue) },
        enabled = levelValue != null && strokesValue != null && minutesOk,
    ) { Text(stringResource(R.string.save)) }
}

/** Rowing that was not recorded, entered afterwards. */
@Composable
fun EnterRowingScreen(onDone: (Long?) -> Unit) = Page {
    val context = LocalContext.current
    var minutes by rememberSaveable { mutableStateOf("") }
    val length = minutes.number()?.takeIf { it > 0 && it <= 600 }
    Text(stringResource(R.string.enter_rowing), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.enter_rowing_note))
    NumberField(stringResource(R.string.minutes), minutes) { minutes = it }
    RowingForm(null, minutesOk = length != null) { entry ->
        val end = System.currentTimeMillis()
        val workout = Workout(Sport.ROWING, end - ((length ?: 0.0) * 60_000).toLong(), end)
            .calculated(context.app.settings.profile.value, entry)
        context.keep(workout)
        onDone(workout.id)
    }
    TextButton({ onDone(null) }) { Text(stringResource(R.string.cancel)) }
}

@Composable
fun WorkoutScreen(workout: Workout, onBack: () -> Unit) = Page {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.app
    val profile by app.settings.profile.collectAsStateWithLifecycle()
    var edit by rememberSaveable { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }

    TextButton(onBack) { Text(stringResource(R.string.back)) }
    Text(stringResource(workout.sport.title), style = MaterialTheme.typography.headlineMedium)
    Text(dateText(workout.start))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact(R.string.duration, durationText(workout.seconds))
            Fact(R.string.calories, workout.kcal?.let { stringResource(R.string.about_kcal, it) })
            workout.rowing?.let {
                Fact(R.string.level_short, it.level.toString())
                Fact(R.string.strokes, it.strokes.toString())
                if (workout.seconds > 0) {
                    Fact(R.string.stroke_rate, "%.1f".format(it.strokes * 60.0 / workout.seconds))
                }
                Fact(R.string.power, stringResource(R.string.about_watts, it.watts))
                Fact(R.string.distance, stringResource(R.string.about_metres, it.metres))
            }
        }
    }
    if (workout.kcal == null) Text(stringResource(R.string.kcal_needs_profile))
    if (workout.rowing != null) {
        val measured = workout.rowing.forceKg != Profile.guessedForce(workout.rowing.level)
        Text(
            stringResource(if (measured) R.string.estimate_measured else R.string.estimate_guessed),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Chart(R.string.heart_rate, workout.heartRate, workout)
    Chart(R.string.cadence, workout.cadence, workout)

    if (edit) {
        RowingForm(workout.rowing) {
            // Changed, so Health Connect has to get it again.
            context.keep(workout.calculated(profile, it).copy(inHealth = false))
            edit = false
        }
    } else if (workout.sport == Sport.ROWING) {
        OutlinedButton({ edit = true }) { Text(stringResource(R.string.edit_rowing)) }
    }
    OutlinedButton({
        val again = workout.calculated(profile, workout.rowing?.let { it.level to it.strokes })
        if (again != workout) context.keep(again.copy(inHealth = false))
        Toast.makeText(context, R.string.recalculated, Toast.LENGTH_SHORT).show()
    }) { Text(stringResource(R.string.recalculate)) }

    HealthButton(workout.inHealth, HealthStore.WRITE) { app.health.save(workout) }
    OutlinedButton({
        val folder = File(context.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        val name = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
            .format(Instant.ofEpochMilli(workout.start).atZone(ZoneId.systemDefault()))
        val file = File(folder, "salustua-$name.tcx")
        file.writeText(workout.toTcx(app.settings.shareRowingDistance))
        context.share(file, "application/octet-stream")
    }) { Text(stringResource(R.string.export)) }
    TextButton({ delete = true }) { Text(stringResource(R.string.delete)) }
    if (delete) {
        Confirm(R.string.delete_question, R.string.delete, { delete = false }) {
            app.scope.launch {
                try {
                    if (workout.inHealth) app.health.delete(workout.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val text = resources.getString(R.string.health_failed, e.message)
                    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                }
                app.workouts.delete(workout.id)
            }
        }
    }
}

fun Context.share(file: File, type: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null))
}

@Composable
private fun Fact(title: Int, value: String?) {
    if (value == null) return
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(stringResource(title))
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

/** A line over the length of the workout, broken where the sensor was silent for more than fifteen seconds. */
@Composable
private fun Chart(title: Int, readings: List<Reading>, workout: Workout) {
    val average = readings.average() ?: return
    val low = readings.minOf { it.value }
    val high = readings.maxOf { it.value }
    val colour = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.chart_summary, average, low, high))
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                val time = (workout.end - workout.start).coerceAtLeast(1).toFloat()
                val range = (high - low).coerceAtLeast(10).toFloat()
                val path = Path()
                var before: Reading? = null
                readings.forEach { reading ->
                    val x = (reading.at - workout.start) / time * size.width
                    val y = size.height - (reading.value - low) / range * size.height
                    val last = before
                    if (last == null || reading.at - last.at > 15_000) path.moveTo(x, y) else path.lineTo(x, y)
                    before = reading
                }
                listOf(0f, size.height / 2, size.height).forEach {
                    drawLine(grid, androidx.compose.ui.geometry.Offset(0f, it), androidx.compose.ui.geometry.Offset(size.width, it))
                }
                drawPath(path, colour, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("0:00", style = MaterialTheme.typography.bodySmall)
                Text(durationText((workout.end - workout.start) / 1000), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
