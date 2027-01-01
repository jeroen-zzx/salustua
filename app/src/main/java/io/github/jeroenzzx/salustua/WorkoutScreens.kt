package io.github.jeroenzzx.salustua

import kotlin.math.abs
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Sport.title
    get() = when (this) {
        Sport.BIKE -> R.string.bike
        Sport.ROWING -> R.string.rowing
        Sport.RUNNING -> R.string.running
        Sport.WALKING -> R.string.walking
        Sport.CYCLING -> R.string.cycling
        Sport.OTHER -> R.string.other_sport
        Sport.TENNIS -> R.string.tennis
        Sport.PADEL -> R.string.padel
        Sport.STRENGTH -> R.string.strength
    }

fun durationText(seconds: Long): String =
    if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

@Composable
fun distanceText(metres: Int) =
    if (metres < 1000) stringResource(R.string.metres, metres) else stringResource(R.string.kilometres, metres / 1000.0)

fun paceText(seconds: Long?) = if (seconds == null) "–" else "%d:%02d".format(seconds / 60, seconds % 60)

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
fun RecordingScreen(live: Live, scroll: ScrollState = rememberScrollState()) = Page(
    stringResource(live.workout.sport.title) + when {
        live.autoPaused -> " · " + stringResource(R.string.auto_paused)
        live.pausedAt != null -> " · " + stringResource(R.string.paused)
        else -> ""
    },
    widest = 1100.dp,
    scroll = scroll,
    bottom = {
        val context = LocalContext.current
        val paused = live.pausedAt != null
        val large = Modifier.weight(1f).heightIn(min = 60.dp)
        // Pausing by mistake does less harm than stopping, so that is the key next to it.
        if (live.workout.sport.phases && !paused) SegmentKey(live, large)
        SecondaryButton(
            stringResource(if (paused) R.string.resume else R.string.pause),
            { if (paused) Recorder.resume() else Recorder.pause() }, large,
        )
        PrimaryButton(stringResource(R.string.stop), { MeasureService.stop(context) }, large)
    },
) {
    val context = LocalContext.current
    val settings = context.app.settings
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
    val soFar = live.until(maxOf(now, workout.start))
    val wide = isWide()
    var tiles by remember(workout.sport, wide) { mutableStateOf(settings.meters(workout.sport, wide)) }
    var edit by rememberSaveable { mutableStateOf(false) }

    fun arrange(new: List<Tile>) {
        tiles = new
        settings.saveMeters(workout.sport, wide, new)
    }

    // Whoever trains by a plan looks for what to do before anything else.
    val steered = live.plan != null || live.routine != null || live.drill != null
    @Composable
    fun keys() {
        if (workout.sport.phases) SegmentKeys(live, soFar, now)
        if (workout.sport == Sport.STRENGTH) LiftKeys(live, now)
        if (workout.sport == Sport.ROWING) Panel {
            if (settings.countStrokes && workout.strokes.isEmpty()) Text(stringResource(R.string.strokes_waiting), color = Fold.Quiet)
            LevelRail(live.level) {
                settings.rowingLevel = it
                Recorder.level(it)
            }
        }
    }
    if (steered) keys()
    var mapFirst by remember { mutableStateOf(settings.mapFirst) }
    val map = @Composable {
        LiveMap(workout, mapFirst) {
            mapFirst = it
            settings.mapFirst = it
        }
    }
    if (workout.sport.gps && mapFirst) map()
    MeterBoard(live, soFar, now, tiles, edit, ::arrange)
    if (edit) {
        SpareMeters(workout.sport, tiles, ::arrange) {
            settings.saveMeters(workout.sport, wide, null)
            tiles = settings.meters(workout.sport, wide)
        }
    }
    if (!steered) keys()
    if (workout.sport.gps && !mapFirst) map()
    if (workout.sport.racket) ScoreKeys(workout, workout.sport == Sport.PADEL && settings.goldenPoint)
    if (settings.musicKeys) MusicKeys(workout.sport)
    val scope = rememberCoroutineScope()
    // Little is left of the screen next to a video, so that is for the meters.
    if (!workout.sport.gps) VideoKeys { scope.launch { scroll.scrollTo(0) } }
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            QuietButton(stringResource(if (edit) R.string.done_editing else R.string.arrange), { edit = !edit })
            if (Recorder.measureOxygen != null && !live.oxygenBusy) {
                QuietButton(stringResource(R.string.measure_oxygen), { Recorder.measureOxygen?.invoke() })
            }
            if (Recorder.buzzBand != null) QuietButton(stringResource(R.string.try_band), { Recorder.buzzBand?.invoke(2) })
        }
        if (workout.sport.gps) {
            Text(
                stringResource(
                    when (live.place) {
                        PlaceState.SEARCHING -> R.string.gps_searching
                        PlaceState.VAGUE -> R.string.gps_vague
                        PlaceState.GOOD -> R.string.gps_good
                        PlaceState.OFF -> R.string.gps_off
                    },
                ),
                color = Fold.Quiet,
            )
        }
        if (live.lookingFor > 0) Text(stringResource(R.string.still_looking, live.lookingFor), color = Fold.Quiet)
        live.links.forEach { (name, link) ->
            val battery = live.battery[name]?.let { " · $it%" }.orEmpty()
            Text("$name: ${stringResource(link.text)}$battery", color = Fold.Quiet)
        }
    }
}

/** Stores a workout, and hands it to Health Connect when that goes by itself. */
private fun Context.keep(workout: Workout) {
    app.workouts.save(workout)
    app.scope.launch { app.health.sync() }
    app.scope.launch { app.backup.run(always = true) }
}

/** After stopping. [onDone] gets the id of the saved workout, or null when it was thrown away. */
@Composable
fun FinishScreen(workout: Workout, onDone: (Long?) -> Unit) = Page(stringResource(R.string.done)) {
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    var felt by rememberSaveable { mutableStateOf<Int?>(null) }
    Panel { Text("${stringResource(workout.sport.title)} · ${durationText(workout.seconds)}") }
    FeltPanel(felt) { felt = it }
    var note by rememberSaveable { mutableStateOf(workout.note) }
    if (workout.sets.isNotEmpty()) Panel(stringResource(R.string.sets)) { SetsEditor(workout.sets, Recorder::sets) }
    Panel { NoteField(note) { note = it } }

    fun save(entry: Pair<Int, Int>?) {
        context.keep(workout.copy(felt = felt, note = note.trim()).calculated(context.app.settings.profile.value, entry))
        Recorder.clear(context)
        onDone(workout.id)
    }

    if (workout.sport == Sport.ROWING) {
        val counted = workout.strokes.size
        RowingForm(if (counted > 0) context.app.settings.rowingLevel else 0, counted, if (counted > 0) R.string.strokes_counted else null, onSave = ::save)
        SecondaryButton(stringResource(R.string.save_without_strokes), {
            context.keep(workout.copy(felt = felt, note = note.trim(), strokes = emptyList()).calculated(context.app.settings.profile.value))
            Recorder.clear(context)
            onDone(workout.id)
        })
    } else {
        PrimaryButton(stringResource(R.string.save), { save(null) })
    }
    SecondaryButton(stringResource(R.string.discard), { discard = true })
    if (discard) {
        Confirm(R.string.discard_question, R.string.discard, { discard = false }) {
            Recorder.clear(context)
            onDone(null)
        }
    }
}

@Composable
fun Confirm(question: Int, yes: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(stringResource(question)) },
    confirmButton = {
        QuietButton(stringResource(yes), {
            onClose()
            onYes()
        })
    },
    dismissButton = { QuietButton(stringResource(R.string.cancel), onClose) },
)

@Composable
fun NumberField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )

/** Accepts a decimal comma. */
fun String.number() = trim().replace(',', '.').toDoubleOrNull()

/** What a rowing machine is set to. Zero stands for not chosen yet, so a forgotten level never slips through. */
@Composable
fun LevelRail(level: Int, onChange: (Int) -> Unit) =
    Rail(stringResource(R.string.level_short), level, 0..Profile.LEVELS, if (level == 0) "–" else "$level", onChange)

/** Level and strokes. Either is 0 when it is not known yet. */
@Composable
private fun RowingForm(firstLevel: Int, firstStrokes: Int, note: Int? = null, minutesOk: Boolean = true, onSave: (Pair<Int, Int>) -> Unit) {
    var level by rememberSaveable { mutableIntStateOf(firstLevel) }
    var strokes by rememberSaveable { mutableStateOf(if (firstStrokes > 0) "$firstStrokes" else "") }
    val strokesValue = strokes.trim().toIntOrNull()?.takeIf { it in 1..99_999 }
    Panel {
        if (note != null) Text(stringResource(note), color = Fold.Quiet)
        LevelRail(level) { level = it }
        NumberField(stringResource(R.string.strokes), strokes) { strokes = it }
    }
    PrimaryButton(
        stringResource(R.string.save), { if (strokesValue != null) onSave(level to strokesValue) },
        enabled = level > 0 && strokesValue != null && minutesOk,
    )
}

/** Rowing that was not recorded, entered afterwards. */
@Composable
fun EnterRowingScreen(onDone: (Long?) -> Unit) = Page(stringResource(R.string.enter_rowing)) {
    val context = LocalContext.current
    var minutes by rememberSaveable { mutableStateOf("") }
    val length = minutes.number()?.takeIf { it > 0 && it <= 600 }
    Panel {
        Text(stringResource(R.string.enter_rowing_note), color = Fold.Quiet)
        NumberField(stringResource(R.string.minutes), minutes) { minutes = it }
    }
    RowingForm(0, 0, minutesOk = length != null) { entry ->
        val end = System.currentTimeMillis()
        val workout = Workout(Sport.ROWING, end - ((length ?: 0.0) * 60_000).toLong(), end)
            .calculated(context.app.settings.profile.value, entry)
        context.keep(workout)
        onDone(workout.id)
    }
    SecondaryButton(stringResource(R.string.cancel), { onDone(null) })
}

@Composable
fun WorkoutScreen(workout: Workout, onOpen: (Long) -> Unit, onBack: () -> Unit) = Page(stringResource(workout.sport.title)) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.app
    val profile by app.settings.profile.collectAsStateWithLifecycle()
    var edit by rememberSaveable { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }

    val splits = remember(workout) { workout.splits() }
    if (workout.track.size > 1) Panel(stringResource(R.string.route)) { RouteMap(workout.track, workout.pauses) }
    Panel {
        Text(listOfNotNull(dateText(workout.start), workout.plan).joinToString(" · "), color = Fold.Quiet)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            workout.metres?.takeIf { workout.rowing == null && it > 0 }?.let {
                val far = distanceText(it)
                Fact(R.string.distance, if (workout.distanceIsGuess) stringResource(R.string.about, far) else far)
                if (workout.sport in setOf(Sport.BIKE, Sport.CYCLING) && workout.seconds > 0) {
                    Fact(R.string.average_speed, stringResource(R.string.kmh, it * 3.6 / workout.seconds))
                }
                if (workout.sport in setOf(Sport.RUNNING, Sport.WALKING)) {
                    Fact(R.string.pace, stringResource(R.string.per_km, paceText(workout.seconds * 1000 / it)))
                }
            }
            Fact(R.string.climb, remember(workout) { workout.climb() }?.let { stringResource(R.string.metres, it) })
            workout.weather?.let {
                Fact(R.string.weather, stringResource(R.string.weather_text, it.celsius, it.humidity, it.windKmh))
            }
            Fact(R.string.duration, durationText(workout.seconds))
            if (workout.rallies.isNotEmpty()) {
                val score = score(workout.rallies, workout.sport == Sport.PADEL && app.settings.goldenPoint)
                Fact(R.string.score, setsText(score) + "  ${score.games.first}-${score.games.second}")
            }
            Fact(R.string.average_heart, workout.heartRate.average()?.let { stringResource(R.string.bpm, it) })
            Fact(R.string.average_power, workout.power.average()?.let { stringResource(R.string.about_watts, it) })
            Fact(R.string.turns, remember(workout) { workout.turns() }?.toString())
            Fact(R.string.steps, workout.steps?.takeIf { it > 0 }?.toString())
            Fact(R.string.oxygen, workout.oxygen.average()?.let { "$it%" })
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
    NotePanel(workout) { app.workouts.save(workout.copy(note = it)) }
    AgainPanel(workout, onOpen)
    if (workout.sets.isNotEmpty()) Panel(stringResource(R.string.sets)) {
        workout.drills.forEach { drill ->
            val day = drill.kind?.let { ", " + stringResource(R.string.day_short, drill.day + 1, stringResource(it.title)) }.orEmpty()
            Text(stringResource(R.string.asked, stringResource(drill.move.title) + day, askedText(drill.kind, drill.sets)), color = Fold.Quiet)
        }
        SetsEditor(workout.sets) { app.workouts.save(workout.copy(sets = it)) }
        if (workout.lifted() > 0) Fact(R.string.lifted, kilosText(workout.lifted()) + " kg")
    }
    val limits by app.limits.collectAsStateWithLifecycle()
    val mine = limits[workout.sport]
    PartsPanel(workout, mine) { app.workouts.save(it) }
    FeltPanel(workout.felt) { app.workouts.save(workout.copy(felt = it)) }
    if (splits.size > 1 || splits.any { it.metres == 1000 }) {
        Panel(stringResource(R.string.splits)) {
            splits.forEachIndexed { index, split ->
                if (index > 0) Hairline()
                Row(Modifier.fillMaxWidth().together(), Arrangement.SpaceBetween) {
                    Text(if (split.metres == 1000) "${index + 1}" else distanceText(split.metres))
                    Text(rateText(workout.sport, split.metres, split.seconds))
                }
            }
        }
    }
    // On glass, so the words never run across the bronze line.
    if (workout.kcal == null || workout.rowing != null) Panel {
        if (workout.kcal == null) Text(stringResource(R.string.kcal_needs_profile), color = Fold.Quiet)
        if (workout.rowing != null) {
            val measured = workout.rowing.forceKg != Profile.guessedForce(workout.rowing.level)
            Text(stringResource(if (measured) R.string.estimate_measured else R.string.estimate_guessed), color = Fold.Quiet)
        }
    }
    Chart(R.string.heart_rate, workout.heartRate, workout)
    if (mine != null && workout.heartRate.isNotEmpty()) {
        Panel(stringResource(R.string.zones)) { ZoneRows(remember(workout, mine) { workout.zones(mine) }, mine) }
    }
    Chart(R.string.speed_kmh, workout.speed, workout, tenths = true)
    Chart(R.string.power_watts, workout.power, workout)
    Chart(R.string.cadence, workout.cadence, workout)
    Chart(R.string.stroke_rate, remember(workout) { workout.strokeRates() }, workout)
    Chart(R.string.altitude, remember(workout) { workout.track.mapNotNull { p -> p.alt?.let { Reading(p.at, it.roundToInt()) } } }, workout)

    if (edit) {
        RowingForm(workout.rowing?.level ?: 0, workout.rowing?.strokes ?: workout.strokes.size) {
            // Changed, so Health Connect has to get it again.
            context.keep(workout.calculated(profile, it).copy(inHealth = false))
            edit = false
        }
    } else if (workout.sport == Sport.ROWING) {
        SecondaryButton(stringResource(R.string.edit_rowing), { edit = true })
    }
    SecondaryButton(stringResource(R.string.recalculate), {
        val again = workout.calculated(profile, workout.rowing?.let { it.level to it.strokes })
        if (again != workout) context.keep(again.copy(inHealth = false))
        Toast.makeText(context, R.string.recalculated, Toast.LENGTH_SHORT).show()
    })

    var cutting by rememberSaveable { mutableStateOf(false) }
    if (cutting) {
        CutPanel(workout, { cutting = false }) { from, to ->
            app.scope.launch {
                // What went to Health Connect goes first, since there it is known by when it began.
                try {
                    if (workout.inHealth) app.health.delete(workout.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, resources.getString(R.string.health_failed, e.message), Toast.LENGTH_LONG).show()
                    return@launch
                }
                val part = workout.cut(from, to).copy(inHealth = false)
                val short = part.calculated(profile, workout.rowingWithin(part))
                context.keep(short)
                if (short.id != workout.id) {
                    onOpen(short.id)
                    app.workouts.delete(workout.id)
                }
                cutting = false
            }
        }
    } else if (workout.end - workout.start >= 60_000) {
        SecondaryButton(stringResource(R.string.cut), { cutting = true })
    }

    HealthButton(workout.inHealth, if (workout.track.isEmpty()) HealthStore.WRITE else HealthStore.ALL) { app.health.save(workout) }
    SecondaryButton(stringResource(R.string.export), {
        val folder = File(context.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        val name = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
            .format(Instant.ofEpochMilli(workout.start).atZone(ZoneId.systemDefault()))
        val file = File(folder, "salustua-$name.tcx")
        file.writeText(workout.toTcx(app.settings.shareRowingDistance))
        context.share(file, "application/octet-stream")
    })
    SecondaryButton(stringResource(R.string.delete), { delete = true })
    SecondaryButton(stringResource(R.string.back), onBack)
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

@Composable
private fun NoteField(note: String, onChange: (String) -> Unit) = OutlinedTextField(
    note, { onChange(it.take(2_000)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) }, minLines = 2, maxLines = 8,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
)

@Composable
private fun NotePanel(workout: Workout, onSave: (String) -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable(workout.note) { mutableStateOf(workout.note) }
    Panel(stringResource(R.string.note).takeIf { !edit }) {
        if (edit) NoteField(note) { note = it } else if (workout.note.isNotEmpty()) Text(workout.note)
        QuietButton(stringResource(if (edit) R.string.save else if (workout.note.isEmpty()) R.string.note_add else R.string.change), {
            if (edit && note.trim() != workout.note) onSave(note.trim())
            edit = !edit
        })
    }
}

/** For whoever forgot to stop, or started too soon. */
@Composable
private fun CutPanel(workout: Workout, onClose: () -> Unit, onCut: (Long, Long) -> Unit) = Panel(stringResource(R.string.cut)) {
    val steps = ((workout.end - workout.start) / CUT_STEP).toInt()
    var from by rememberSaveable { mutableIntStateOf(0) }
    var to by rememberSaveable { mutableIntStateOf(steps) }
    var sure by remember { mutableStateOf(false) }
    // At the ends of the sliders nothing is lost, also when the length is no whole number of steps.
    val start = workout.start + from * CUT_STEP
    val end = if (to == steps) workout.end else workout.start + to * CUT_STEP
    val left = remember(workout, start, end) { workout.cut(start, end) }
    Text(stringResource(R.string.cut_note), color = Fold.Quiet)
    if (workout.track.size > 1) RouteMap(workout.track, workout.pauses, kept = start..end)
    CutRail(stringResource(R.string.cut_from), from, steps) { from = it.coerceIn(0, to - 2) }
    CutRail(stringResource(R.string.cut_to), to, steps) { to = it.coerceIn(from + 2, steps) }
    val far = left.metres?.takeIf { it > 0 && workout.rowing == null }?.let { distanceText(it) }
    Fact(R.string.cut_left, listOfNotNull(durationText(left.seconds), far?.replace(' ', '\u00a0')).joinToString(" · "))
    Loose {
        if (from > 0 || to < steps) SecondaryButton(stringResource(R.string.cut_do), { sure = true })
        QuietButton(stringResource(R.string.cancel), onClose)
    }
    if (sure) Confirm(R.string.cut_question, R.string.cut_do, { sure = false }) { onCut(start, end) }
}

private const val CUT_STEP = 5_000L

/** A slider for the large steps, with keys for the small ones. */
@Composable
private fun CutRail(label: String, value: Int, steps: Int, onChange: (Int) -> Unit) {
    var round by remember { mutableIntStateOf(0) }
    fun move(by: Int) {
        onChange(value + by)
        round++
    }
    key(round) { Rail(label, value, 0..steps, durationText(value * CUT_STEP / 1000), onChange) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallKey("−", stringResource(R.string.earlier_by, label)) { move(-1) }
        SmallKey("+", stringResource(R.string.later_by, label)) { move(1) }
    }
}

/** How it went on the same route before. */
@Composable
private fun AgainPanel(workout: Workout, onOpen: (Long) -> Unit) {
    if (!workout.sport.gps || workout.track.size < 2) return
    val all by LocalContext.current.app.workouts.all.collectAsStateWithLifecycle()
    val found by produceState(emptyList<Again>(), workout, all) { value = withContext(Dispatchers.Default) { workout.again(all) } }
    val now = found.find { it.workout.id == workout.id } ?: return
    val before = found.filter { it.workout.start < workout.start }
    Panel(stringResource(R.string.again)) {
        @Composable
        fun against(other: Again, faster: Int, slower: Int, even: Int) {
            val seconds = other.seconds - now.seconds
            Text(if (seconds == 0L) stringResource(even) else stringResource(if (seconds > 0) faster else slower, durationText(abs(seconds))))
        }
        before.firstOrNull()?.let { against(it, R.string.again_faster, R.string.again_slower, R.string.again_even) }
        val best = found.minBy { it.seconds }
        if (best.seconds == now.seconds) Text(stringResource(R.string.again_best))
        else if (best != before.firstOrNull()) against(best, R.string.again_best, R.string.again_from_best, R.string.again_best)
        // This one is always among them, also when it is long ago.
        (found.filter { it != now }.take(5) + now).sortedByDescending { it.workout.start }.forEach { one ->
            Hairline()
            val here = one == now
            Row(
                Modifier.fillMaxWidth().then(if (here) Modifier else Modifier.clickable { onOpen(one.workout.id) }).heightIn(min = 48.dp).together(),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Text(if (here) stringResource(R.string.again_this) else dayText(one.workout.start), Modifier.weight(1f), color = if (here) Fold.Sand else Fold.Quiet)
                Text(rateText(workout.sport, one.metres, one.seconds), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(stringResource(R.string.again_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    }
}

private fun dayText(at: Long): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

fun Context.share(file: File, type: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null))
}

/** Minutes per kilometre on foot, km/h on wheels. */
@Composable
private fun rateText(sport: Sport, metres: Int, seconds: Long) =
    if (sport == Sport.BIKE || sport == Sport.CYCLING) stringResource(R.string.kmh, metres * 3.6 / seconds.coerceAtLeast(1))
    else stringResource(R.string.per_km, paceText(seconds * 1000 / metres.coerceAtLeast(1)))

/** Every phase in order, and then per kind added up. Without phases the heart rate can suggest them. */
@Composable
private fun PartsPanel(workout: Workout, limits: Limits?, onChange: (Workout) -> Unit) {
    val parts = remember(workout) { workout.parts() }
    if (parts.isEmpty()) {
        val found = remember(workout, limits) { limits?.let(workout::suggestedMarks).orEmpty() }
        if (found.isNotEmpty()) Panel(stringResource(R.string.segments)) {
            SecondaryButton(stringResource(R.string.suggest_phases), { onChange(workout.copy(marks = found)) })
        }
        return
    }
    var edit by rememberSaveable { mutableStateOf(false) }
    Panel(stringResource(R.string.segments)) {
        PartLines(parts, workout.sport, edit) { part, effort -> onChange(workout.withEffort(part.from, effort)) }
        if (edit) Text(stringResource(R.string.phases_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
        QuietButton(stringResource(if (edit) R.string.done_editing else R.string.change_phases), { edit = !edit })
    }
}

@Composable
private fun PartLines(parts: List<Part>, sport: Sport, edit: Boolean, onChange: (Part, Effort) -> Unit) {
    @Composable
    fun line(title: String, seconds: Long, metres: Int?, beats: Int?) = Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(title)
            Text(durationText(seconds), style = MaterialTheme.typography.titleMedium)
        }
        val rest = listOfNotNull(
            metres?.takeIf { it > 0 }?.let { distanceText(it) },
            metres?.takeIf { it >= 20 }?.let { rateText(sport, it, seconds) },
            beats?.let { stringResource(R.string.bpm, it) },
        )
        if (rest.isNotEmpty()) Text(rest.joinToString(" · "), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    }
    parts.forEachIndexed { index, part ->
        if (index > 0) Hairline()
        line(
            part.effort?.let { "${index + 1} · ${stringResource(it.title)}" } ?: stringResource(R.string.segment, index + 1),
            part.seconds, part.metres, part.heartRate,
        )
        if (edit) Loose { Effort.KEYS.forEach { Chip(stringResource(it.title), it == part.effort) { onChange(part, it) } } }
    }
    val kinds = parts.filter { it.effort != null }.groupBy { it.effort }
    if (kinds.values.any { it.size > 1 }) {
        Text(stringResource(R.string.added_up), style = MaterialTheme.typography.titleMedium)
        kinds.toSortedMap(compareBy { it }).forEach { (effort, same) ->
            val metres = same.mapNotNull { it.metres }.takeIf { it.isNotEmpty() }?.sum()
            line("${same.size} × ${stringResource(effort!!.title)}", same.sumOf { it.seconds }, metres, null)
        }
    }
}

@Composable
private fun Fact(title: Int, value: String?) {
    if (value == null) return
    Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(16.dp)) {
        Text(stringResource(title), if (letters() < 1.3f) Modifier else Modifier.weight(1f))
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
    }
}

/**
 * A line over the length of the workout, broken where the sensor was silent for more than fifteen seconds. With [tenths]
 * the readings are ten times what they mean.
 */
@Composable
private fun Chart(title: Int, readings: List<Reading>, workout: Workout, tenths: Boolean = false) {
    val average = readings.average() ?: return
    val low = readings.minOf { it.value }
    val high = readings.maxOf { it.value }
    fun text(value: Int) = if (tenths) tenths(value) else "$value"
    val marks = remember(low, high) { scale(low, high, if (tenths) 20 else 10) }
    Panel(stringResource(title)) {
        Text(stringResource(R.string.chart_summary, text(average), text(low), text(high)))
        val length = (workout.end - workout.start) / 1000
        Graph(marks.map { if (tenths && marks.all { mark -> mark % 10 == 0 }) "${it / 10}" else text(it) }, 160.dp, listOf(0, length / 2, length).map(::durationText)) {
            val time = (workout.end - workout.start).coerceAtLeast(1).toFloat()
            val range = (marks.last() - marks.first()).toFloat()
            val path = Path()
            var before: Reading? = null
            readings.forEach { reading ->
                val x = (reading.at - workout.start) / time * size.width
                val y = size.height * (1 - (reading.value - marks.first()) / range)
                val last = before
                if (last == null || reading.at - last.at > 15_000) path.moveTo(x, y) else path.lineTo(x, y)
                before = reading
            }
            for (line in 0..4) {
                val x = size.width * line / 4
                drawLine(Fold.Rim, Offset(x, 0f), Offset(x, size.height))
            }
            // A line where a new phase began.
            workout.marks.forEach {
                val x = (it.at - workout.start) / time * size.width
                drawLine(Fold.Sand.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            }
            drawPath(path, Fold.Bronze, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
