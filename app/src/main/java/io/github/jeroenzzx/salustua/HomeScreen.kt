package io.github.jeroenzzx.salustua

import androidx.compose.ui.text.style.TextOverflow
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

val NEEDED = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

fun Context.bluetoothAllowed() =
    NEEDED.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

private fun Context.may(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Composable
fun TrainScreen(onEnterRowing: () -> Unit) = Page(stringResource(R.string.train)) {
    val context = LocalContext.current
    val app = context.app
    var allowed by remember { mutableStateOf(context.bluetoothAllowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.bluetoothAllowed()
    }
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    var blocked by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(workouts) { blocked = app.health.blocked() }
    LifecycleResumeEffect(Unit) {
        allowed = context.bluetoothAllowed()
        round++
        onPauseOrDispose {}
    }

    // Nothing here when there is no sleep to go by. The page about health tells how to get that.
    val limits by app.limits.collectAsStateWithLifecycle()
    var days by remember { mutableStateOf(emptyList<Day>()) }
    LaunchedEffect(round) {
        days = try {
            app.health.days()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    if (days.isNotEmpty()) remember(days, workouts, limits) { advice(days, workouts, limits, LocalDate.now()) }?.let { AdvicePanel(it, brief = true) }

    if (blocked) {
        Panel(stringResource(R.string.health_title)) {
            Text(stringResource(R.string.health_blocked))
            val allow = rememberHealthAction(HealthStore.ALL) {
                app.health.sync()
                blocked = app.health.blocked()
            }
            SecondaryButton(stringResource(R.string.allow), allow)
        }
    }
    if (allowed) {
        DueToday()
        StartWorkout()
    } else {
        Panel {
            Text(stringResource(R.string.allow_intro))
            PrimaryButton(stringResource(R.string.allow), { ask.launch(NEEDED + Manifest.permission.POST_NOTIFICATIONS) })
        }
    }
    SecondaryButton(stringResource(R.string.enter_rowing), onEnterRowing)
}

@Composable
fun Guard.text() = when {
    low == 0 -> stringResource(R.string.guard_under, high)
    high == 0 -> stringResource(R.string.guard_over, low)
    else -> stringResource(R.string.guard_between, low, high)
}

@Composable
fun PaceGuard.text(sport: Sport) =
    if (sport.byPace) stringResource(R.string.pace_range, paceText(target - margin.toLong()), paceText(target + margin.toLong()))
    else stringResource(R.string.speed_range, target - margin, target + margin)

val RECORDED = Sport.entries - Sport.OTHER

val Sport.icon
    get() = when (this) {
        Sport.BIKE -> Icons.Bike
        Sport.ROWING -> Icons.Waves
        Sport.RUNNING -> Icons.Route
        Sport.WALKING -> Icons.Steps
        Sport.CYCLING -> Icons.Bicycle
        Sport.TENNIS, Sport.PADEL -> Icons.Racket
        Sport.STRENGTH -> Icons.Dumbbell
        Sport.OTHER -> Icons.Pulse
    }

@Composable
private fun StartWorkout() {
    val context = LocalContext.current
    val settings = context.app.settings
    val owner = LocalLifecycleOwner.current
    var sport by remember { mutableStateOf(settings.lastSport) }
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

    val names = remember(sport) { settings.planNames(sport) }
    var plan by remember(sport) {
        val chosen = settings.chosenPlan(sport)
        val today = if (sport == Sport.STRENGTH) context.app.workouts.all.value.firstOrNull { it.sport == sport && it.plan != null }?.plan else null
        val usual = if (sport == Sport.STRENGTH) settings.routines.after(today)?.name else null
        mutableStateOf((chosen ?: usual)?.takeIf { it in names })
    }

    fun start(demo: Boolean = false) {
        Recorder.chosen = found.filter { it.device.address in chosen }.map { it.device }
        Recorder.missing = if (demo) emptySet() else chosen - Recorder.chosen.map { it.address }.toSet()
        Recorder.planned = settings.plans.find { it.sport == sport && it.name == plan }
        Recorder.routine = if (sport == Sport.STRENGTH) settings.routines.find { it.name == plan } else null
        // Next time it is the turn of the day after this one.
        if (Recorder.routine != null) settings.chosenPlan(sport, null)
        MeasureService.start(context, sport, demo)
    }

    var refused by remember { mutableStateOf(false) }
    val askPlace = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) start() else refused = true
    }

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Two beside each other only while the names fit.
            RECORDED.chunked(if (letters() < 1.3f) 2 else 1).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { option ->
                    Box(Modifier.weight(1f)) {
                        ChoiceRow(stringResource(option.title), sport == option, option.icon) {
                            sport = option
                            settings.lastSport = option
                        }
                    }
                }
            } }
        }
        if (names.isNotEmpty()) {
            Hairline()
            Text(stringResource(R.string.with_plan), color = Fold.Quiet)
            Loose {
                (listOf(null) + names).forEach { name ->
                    Chip(name ?: stringResource(R.string.no_plan), name == plan) {
                        plan = name
                        settings.chosenPlan(sport, name.orEmpty())
                    }
                }
            }
        }
        var guard by remember(sport) { mutableStateOf(settings.guard(sport)) }
        if (sport != Sport.STRENGTH && (guard.low > 0 || guard.high > 0)) {
            Hairline()
            ToggleRow(stringResource(R.string.guard_on), guard.on, guard.text()) {
                guard = guard.copy(on = it)
                settings.guard(sport, guard)
            }
        }
        var pace by remember(sport) { mutableStateOf(settings.paceGuard(sport)) }
        if (pace.target > 0) {
            Hairline()
            ToggleRow(stringResource(R.string.pace_on), pace.on, pace.text(sport)) {
                pace = pace.copy(on = it)
                settings.paceGuard(sport, pace)
            }
        }
        if (sport == Sport.ROWING) {
            var count by remember { mutableStateOf(settings.countStrokes) }
            var level by remember { mutableIntStateOf(settings.rowingLevel) }
            Hairline()
            ToggleRow(stringResource(R.string.count_strokes), count, stringResource(R.string.count_strokes_note)) {
                count = it
                settings.countStrokes = it
            }
            LevelRail(level) {
                level = it
                settings.rowingLevel = it
            }
        }
        if (refused) Text(stringResource(R.string.place_refused), color = MaterialTheme.colorScheme.error)
        PrimaryButton(
            stringResource(R.string.start),
            {
                if (sport.gps && !context.may(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    askPlace.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                } else {
                    start()
                }
            },
            Modifier.fillMaxWidth(),
        )
        if (BuildConfig.DEBUG) QuietButton("Demo", { start(demo = true) })
    }

    if (sport.gps) BackgroundNotice()

    Panel(stringResource(R.string.sensors)) {
        val ready = found.count { it.device.address in chosen }
        Text(
            when {
                !bluetoothOn -> stringResource(R.string.bluetooth_off)
                chosen.isNotEmpty() && ready == chosen.size -> stringResource(R.string.sensors_ready)
                chosen.isNotEmpty() -> stringResource(R.string.sensors_missing, chosen.size - ready)
                else -> stringResource(R.string.searching)
            },
            color = Fold.Quiet,
        )
        var all by remember { mutableStateOf(false) }
        // The neighbours' televisions are only shown when asked for.
        found.filter { all || it.likely || it.device.address in chosen }.forEach { sensor ->
            val address = sensor.device.address
            Hairline()
            ToggleRow(sensor.name, address in chosen) {
                chosen = if (it) chosen + address else chosen - address
                settings.sensors = chosen
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuietButton(stringResource(if (all) R.string.show_likely else R.string.show_all), { all = !all })
            if (chosen.isNotEmpty()) {
                QuietButton(stringResource(R.string.forget_sensors), {
                    chosen = emptySet()
                    settings.sensors = chosen
                })
            }
        }
    }
}

/** Lazy, since an import can bring in hundreds. */
@Composable
fun HistoryScreen(workouts: List<Workout>, onRecords: () -> Unit, onOpen: (Long) -> Unit) = Column(Modifier.fillMaxSize()) {
    val wide = isWide()
    if (!wide) Strip(stringResource(R.string.history))
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
        contentPadding = PaddingValues(16.dp, if (wide) 28.dp else 16.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val width = Modifier.widthIn(max = 640.dp).fillMaxWidth()
        if (wide) {
            item { Text(stringResource(R.string.history), width, style = MaterialTheme.typography.headlineMedium) }
        }
        if (workouts.isEmpty()) item { Box(width) { Panel { Text(stringResource(R.string.history_empty), color = Fold.Quiet) } } }
        else item { Box(width) { SecondaryButton(stringResource(R.string.records), onRecords) } }
        items(workouts, key = { it.id }) { workout -> WorkoutRow(workout, width) { onOpen(workout.id) } }
    }
}

@Composable
private fun WorkoutRow(workout: Workout, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.glass().clip(Fold.Corner).clickable(onClick = onClick).padding(16.dp, 14.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(workout.sport.icon, null, Modifier.size(20.dp), Fold.Quiet)
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(workout.sport.title), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
            Text(dateText(workout.start), style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
        }
        Text(
            listOfNotNull(
                    durationText(workout.seconds),
                    workout.metres?.takeIf { workout.rowing == null }?.let { distanceText(it) },
                    workout.heartRate.average()?.let { stringResource(R.string.bpm, it) },
                    workout.rowing?.let { stringResource(R.string.strokes_count, it.strokes) },
                    workout.kcal?.let { stringResource(R.string.kcal, it) },
                ).joinToString(" · ") { it.replace(' ', '\u00a0') },
                color = Fold.Quiet,
            )
        if (workout.note.isNotEmpty()) {
            Text(workout.note, color = Fold.Quiet, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
