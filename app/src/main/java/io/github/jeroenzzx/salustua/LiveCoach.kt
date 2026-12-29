package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

val Effort.title
    get() = when (this) {
        Effort.WARMUP -> R.string.effort_warmup
        Effort.EASY -> R.string.effort_easy
        Effort.STEADY -> R.string.effort_steady
        Effort.FAST -> R.string.effort_fast
        Effort.SPRINT -> R.string.effort_sprint
        Effort.RECOVERY -> R.string.effort_recovery
        Effort.COOLDOWN -> R.string.effort_cooldown
    }

@Composable
fun Loose(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Phases by hand, with what the heart rate suggests, or by the interval timer. */
@Composable
fun PhaseKeys(live: Live, now: Long) = Panel(stringResource(R.string.phase)) {
    val app = LocalContext.current.app
    val workout = live.workout
    val chosen = workout.marks.lastOrNull()?.effort
    val limits by app.limits.collectAsStateWithLifecycle()
    val plan = remember(workout.sport) { app.settings.plan(workout.sport) }

    live.timer?.let { timer ->
        val moved = live.moved(now)
        val step = timer.step(moved) ?: return@let
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column {
                Text(stringResource(step.effort.title), style = MaterialTheme.typography.titleLarge)
                val next = timer.plan.steps.getOrNull(timer.plan.steps.indexOf(step) + 1)
                Text(
                    listOfNotNull(
                        step.round.takeIf { it > 0 }?.let { stringResource(R.string.round_of, it, timer.plan.rounds) },
                        next?.let { stringResource(R.string.then, stringResource(it.effort.title)) },
                    ).joinToString(" · "),
                    color = Fold.Quiet,
                )
            }
            Text(durationText(timer.secondsLeft(moved).toLong()), style = MaterialTheme.typography.displayLarge)
        }
    }
    Loose {
        Effort.KEYS.forEach { effort -> Chip(stringResource(effort.title), effort == chosen) { Recorder.mark(effort) } }
    }
    if (live.timer != null) {
        QuietButton(stringResource(R.string.timer_stop), { Recorder.timer(null) })
        return@Panel
    }
    limits[workout.sport]?.takeIf { live.pausedAt == null }?.let { workout.suggestion(now, it) }?.let { effort ->
        SecondaryButton(
            stringResource(R.string.suggest_phase, workout.heartRate.last().value, stringResource(effort.title)),
            { Recorder.mark(effort, guessed = true) }, Modifier.fillMaxWidth(),
        )
    }
    QuietButton(
        stringResource(R.string.timer_start, plan.rounds, durationText(plan.work.toLong()), durationText(plan.rest.toLong())),
        { Recorder.timer(plan) },
    )
}

/** Whole numbers without a point. */
fun kilosText(kg: Double): String = if (kg % 1.0 == 0.0) "%.0f".format(kg) else "%.1f".format(kg)

@Composable
fun setText(reps: Int, kg: Double) =
    if (kg > 0) stringResource(R.string.set_text, reps, kilosText(kg)) else stringResource(R.string.reps_text, reps)

@Composable
fun WordField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(60)) }, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
)

/** A number to type, with keys to go a [step] down or up. */
@Composable
private fun Amount(label: String, value: String, step: Double, onChange: (String) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        fun move(by: Double) = onChange(kilosText(((value.number() ?: 0.0) + by).coerceAtLeast(0.0)))
        SmallKey("−", stringResource(R.string.less, label)) { move(-step) }
        OutlinedTextField(
            value, onChange, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        SmallKey("+", stringResource(R.string.more, label)) { move(step) }
    }

/** Sets of a strength workout, freely or along a routine. */
@Composable
fun LiftKeys(workout: Workout, now: Long) = Panel(stringResource(R.string.sets)) {
    val app = LocalContext.current.app
    val routines = remember { app.settings.routines }
    var name by rememberSaveable { mutableStateOf(app.settings.lastRoutine?.takeIf { last -> routines.any { it.name == last } }) }
    val routine = routines.find { it.name == name }
    val next = routine?.next(workout.sets)
    val last = workout.sets.lastOrNull()
    var exercise by rememberSaveable { mutableStateOf(last?.exercise.orEmpty()) }
    var reps by rememberSaveable { mutableStateOf(last?.reps?.toString() ?: "10") }
    var kg by rememberSaveable { mutableStateOf(last?.let { kilosText(it.kg) } ?: "0") }
    LaunchedEffect(next) {
        if (next == null) return@LaunchedEffect
        // Within an exercise what was really lifted counts for more than the plan.
        val same = workout.sets.lastOrNull()?.takeIf { it.exercise == next.exercise }
        exercise = next.exercise
        if (same == null) {
            reps = next.reps.toString()
            kg = kilosText(next.kg)
        }
    }

    if (last != null) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.rest))
            Text(durationText(((now - last.at) / 1000).coerceAtLeast(0)), style = MaterialTheme.typography.headlineMedium)
        }
    }
    if (routines.isNotEmpty()) {
        Loose {
            routines.forEach {
                Chip(it.name, it.name == name) {
                    name = if (name == it.name) null else it.name
                    app.settings.lastRoutine = name
                }
            }
        }
        if (next != null) {
            val done = workout.sets.count { it.exercise == next.exercise }
            Text(stringResource(R.string.next_set, next.exercise, done + 1, next.sets), color = Fold.Quiet)
        } else if (routine != null) {
            Text(stringResource(R.string.routine_done), color = Fold.Quiet)
        }
    }
    val usual = stringArrayResource(R.array.exercises)
    val known = remember {
        (app.workouts.all.value.take(50).flatMap { it.sets.asReversed() }.map { it.exercise } + usual).distinct().take(8)
    }
    if (next == null) Loose { known.forEach { Chip(it, it == exercise) { exercise = it } } }
    WordField(stringResource(R.string.exercise), exercise) { exercise = it }
    Amount(stringResource(R.string.reps), reps, 1.0) { reps = it }
    Amount(stringResource(R.string.kilos), kg, 2.5) { kg = it }
    val count = reps.trim().toIntOrNull()?.takeIf { it in 1..999 }
    val weight = if (kg.isBlank()) 0.0 else kg.number()?.takeIf { it in 0.0..999.0 }
    SecondaryButton(
        stringResource(R.string.set_done),
        { if (count != null && weight != null && exercise.isNotBlank()) Recorder.lifted(exercise.trim(), count, weight) },
        Modifier.fillMaxWidth(),
    )
    if (exercise.isBlank()) Text(stringResource(R.string.name_exercise), color = Fold.Quiet)
    else if (count == null || weight == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
    if (workout.sets.isNotEmpty()) {
        Hairline()
        SetRows(workout.sets)
        QuietButton(stringResource(R.string.undo_set), Recorder::undoSet)
    }
}

/** The sets per exercise, in the order they were first done. */
@Composable
fun SetRows(sets: List<LiftSet>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    sets.groupBy { it.exercise }.forEach { (exercise, own) ->
        Column {
            Text(exercise, style = MaterialTheme.typography.titleMedium)
            Text(own.map { setText(it.reps, it.kg) }.joinToString(" · "), color = Fold.Quiet)
        }
    }
}

private val FELT = listOf(R.string.felt_easy, R.string.felt_middle, R.string.felt_hard, R.string.felt_max)

/** How hard a workout was, which is what the heart rate limits learn from. */
@Composable
fun FeltPanel(felt: Int?, onChange: (Int?) -> Unit) = Panel(stringResource(R.string.felt)) {
    Loose { FELT.forEachIndexed { index, title -> Chip(stringResource(title), felt == index + 1) { onChange((index + 1).takeIf { it != felt }) } } }
    Text(stringResource(R.string.felt_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
}

/** Whether to go all out today, and unless it is [brief] also why. */
@Composable
fun AdvicePanel(advice: Advice, brief: Boolean = false) = Panel(stringResource(R.string.advice)) {
    Text(
        stringResource(
            when (advice.go) {
                Go.FULL -> R.string.go_full
                Go.MIDDLE -> R.string.go_middle
                Go.EASY -> R.string.go_easy
            },
        ),
        style = MaterialTheme.typography.titleLarge,
    )
    fun hours(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)
    Text(stringResource(R.string.slept, hours(advice.slept), hours(advice.usual)), color = Fold.Quiet)
    if (brief) return@Panel
    advice.reasons.forEach {
        Text(
            stringResource(
                when (it) {
                    Reason.SHORT_NIGHT -> R.string.reason_short_night
                    Reason.LESS_THAN_USUAL -> R.string.reason_less
                    Reason.SHORT_NIGHTS -> R.string.reason_short_nights
                    Reason.RESTING_HEART, Reason.RESTING_HEART_HIGH -> R.string.reason_resting
                    Reason.HARD_JUST_NOW -> R.string.reason_hard
                    Reason.MUCH_LOAD -> R.string.reason_load
                },
            ),
            color = Fold.Quiet,
        )
    }
    Text(stringResource(R.string.advice_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
}
