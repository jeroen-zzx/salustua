package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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

/** The place of a mark among the segments, counting from one. */
private fun Workout.number(mark: Mark) = marks.indexOf(mark) + if (marks.first().at > start) 2 else 1

@Composable
fun Workout.segmentTitle(mark: Mark) = mark.effort?.let { stringResource(it.title) } ?: stringResource(R.string.segment, number(mark))

/** For the next segment or step. It stays in sight, to be found without looking for it. */
@Composable
fun SegmentKey(live: Live, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    SecondaryButton(stringResource(if (live.plan != null) R.string.next_step else R.string.new_segment), {
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        Recorder.segment()
    }, modifier)
}

/** The segment of this moment, what kind it is for whoever wants that, or the step of a plan. */
@Composable
fun SegmentKeys(live: Live, soFar: Workout, now: Long) = Panel(stringResource(R.string.segments)) {
    val app = LocalContext.current.app
    val workout = live.workout
    val limits by app.limits.collectAsStateWithLifecycle()
    val run = live.plan
    val turn = run?.turn
    if (turn != null) {
        val covered = workout.metres ?: 0
        val left = run.secondsLeft(live.moved(now))?.let { durationText(it.toLong()) }
            ?: run.metresLeft(covered)?.let { distanceText(it) }
            ?: durationText(((live.moved(now) - run.from) / 1000).coerceAtLeast(0))
        Text("${run.plan.name} · ${stringResource(R.string.step_of, run.at + 1, run.plan.turns.size)}", color = Fold.Quiet)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(turn.step.effort.title), style = MaterialTheme.typography.titleLarge)
                Text(
                    listOfNotNull(
                        turn.takeIf { it.rounds > 1 }?.let { stringResource(R.string.round_of, it.round, it.rounds) },
                        run.next?.let { stringResource(R.string.then, stringResource(it.step.effort.title)) },
                    ).joinToString(" · "),
                    color = Fold.Quiet,
                )
            }
            Text(left, style = MaterialTheme.typography.displayLarge, maxLines = 1)
        }
        QuietButton(stringResource(R.string.plan_stop), { Recorder.plan(null) })
        return@Panel
    }

    val parts = remember(workout, soFar.end / 1000) { soFar.parts().ifEmpty { listOf(Part(null, soFar.start, soFar.end, soFar.seconds, soFar.metres, null)) } }
    parts.lastOrNull()?.let { part ->
        val mark = workout.marks.lastOrNull()
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.segment, mark?.let(workout::number) ?: 1), style = MaterialTheme.typography.titleLarge)
                val about = listOfNotNull(mark?.effort?.let { stringResource(it.title) }, part.metres?.takeIf { it > 0 }?.let { distanceText(it) })
                if (about.isNotEmpty()) Text(about.joinToString(" · "), color = Fold.Quiet)
            }
            Text(durationText(part.seconds), style = MaterialTheme.typography.displayLarge, maxLines = 1)
        }
    }
    if (parts.size > 1) {
        val last = parts[parts.lastIndex - 1]
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(
                stringResource(
                    R.string.last_segment,
                    listOfNotNull(durationText(last.seconds), last.metres?.takeIf { it > 0 }?.let { distanceText(it) }).joinToString(" · "),
                ),
                Modifier.weight(1f), color = Fold.Quiet,
            )
            QuietButton(stringResource(R.string.undo_segment), Recorder::undoSegment)
        }
    }
    limits[workout.sport]?.takeIf { live.pausedAt == null }?.let { workout.suggestion(now, it) }?.let { effort ->
        SecondaryButton(
            stringResource(R.string.suggest_phase, workout.heartRate.last().value, stringResource(effort.title)),
            { Recorder.mark(effort, guessed = true) }, Modifier.fillMaxWidth(),
        )
    }
    var kinds by rememberSaveable { mutableStateOf(false) }
    if (kinds) {
        Text(stringResource(R.string.kinds_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
        Loose { Effort.KEYS.forEach { effort -> Chip(stringResource(effort.title), effort == workout.marks.lastOrNull()?.effort) { Recorder.mark(effort) } } }
        val plans = remember(workout.sport) { app.settings.plans.filter { it.sport == workout.sport } }
        if (plans.isNotEmpty()) {
            Text(stringResource(R.string.plan_start), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
            Loose { plans.forEach { Chip(it.name, false) { Recorder.plan(it) } } }
        }
    }
    QuietButton(stringResource(if (kinds) R.string.fewer_choices else R.string.more_choices), { kinds = !kinds })
}

/** Whole numbers without a point. */
fun kilosText(kg: Double): String = if (kg % 1.0 == 0.0) "%.0f".format(kg) else "%.1f".format(kg)

@Composable
fun setText(reps: Int, kg: Double) =
    (if (kg > 0) stringResource(R.string.set_text, reps, kilosText(kg)) else stringResource(R.string.reps_text, reps)).replace(' ', '\u00a0')

@Composable
fun WordField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(60)) }, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
)

/** A number to type, with keys to go a [step] down or up. */
@Composable
fun Amount(label: String, value: String, step: Double, onChange: (String) -> Unit) =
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
fun LiftKeys(live: Live, now: Long) = live.drill?.let { DrillKeys(live, it, now) } ?: FreeKeys(live, now)

@Composable
private fun FreeKeys(live: Live, now: Long) = Panel(live.routine?.name ?: stringResource(R.string.sets)) {
    val app = LocalContext.current.app
    val workout = live.workout
    val routine = live.routine
    val left = remember(routine, workout.sets) { routine?.left(workout.sets).orEmpty() }
    val turn = left.firstOrNull()
    val next = turn?.goal
    val last = workout.sets.lastOrNull()
    val lastReal = workout.sets.lastOrNull { !it.warmup }
    var exercise by rememberSaveable { mutableStateOf(last?.exercise.orEmpty()) }
    var reps by rememberSaveable { mutableStateOf(lastReal?.reps?.toString() ?: "10") }
    var kg by rememberSaveable { mutableStateOf(lastReal?.let { kilosText(it.kg) } ?: "0") }
    val earlier = remember(exercise) { app.workouts.all.value.lastSets(exercise.trim()) }
    LaunchedEffect(turn) {
        if (next == null) return@LaunchedEffect
        // Within an exercise what was really lifted counts for more than the plan.
        val same = workout.sets.lastOrNull { it.exercise == next.exercise && !it.warmup }
        exercise = next.exercise
        reps = (same?.reps ?: next.reps).toString()
        kg = kilosText(same?.kg ?: next.kg.takeIf { it > 0 } ?: app.workouts.all.value.lastSets(next.exercise).lastOrNull()?.kg ?: 0.0)
    }

    if (turn != null) {
        Text(turn.goal.exercise, style = MaterialTheme.typography.headlineMedium)
        val after = left.drop(1).firstOrNull { it.goal.exercise != turn.goal.exercise }
        Text(
            listOfNotNull(
                stringResource(R.string.set_of, turn.set, turn.goal.sets),
                stringResource(R.string.superset).takeIf { routine!!.groups.any { group -> group.size > 1 && turn.goal in group } },
                after?.let { stringResource(R.string.then, it.goal.exercise) },
            ).joinToString(" · "),
            color = Fold.Quiet,
        )
    } else if (routine != null) {
        Text(stringResource(R.string.routine_done))
    }
    if (last != null && (routine == null || turn != null)) {
        val gone = ((now - last.at) / 1000).coerceAtLeast(0)
        val usual = app.settings.restSeconds
        val rest = if (last.warmup) 0 else routine?.restAfter(workout.sets, usual) ?: usual
        // Halfway a superset there is no rest, only the other exercise.
        if (routine != null && rest == 0 && !last.warmup) {
            Text(stringResource(R.string.straight_on), color = Fold.Quiet)
        } else {
            Row(Modifier.fillMaxWidth().together(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(if (rest in 1..gone) R.string.rest_over else R.string.rest))
                Text(durationText(if (rest > gone) rest - gone else gone), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
    if (routine == null && workout.sets.isEmpty()) {
        val routines = remember { app.settings.routines }
        if (routines.isNotEmpty()) Loose { routines.forEach { Chip(it.name, false) { Recorder.routine(it) } } }
    }
    val usual = stringArrayResource(R.array.exercises)
    val counted = Move.entries.map { stringResource(it.title) }
    val known = remember {
        counted + (app.workouts.all.value.take(50).flatMap { it.sets.asReversed() }.map { it.exercise } + usual).distinct().filter { Move.of(it) == null }.take(8)
    }
    if (routine == null) ChallengeChips(live)
    if (next == null) Loose { known.forEach { Chip(it, it == exercise) {
        exercise = it
        (workout.sets.lastOrNull { set -> set.exercise == it && !set.warmup } ?: app.workouts.all.value.lastSets(it).lastOrNull())?.let { set ->
            reps = "${set.reps}"
            kg = kilosText(set.kg)
        }
    } } }
    WordField(stringResource(R.string.exercise), exercise) { exercise = it }
    if (earlier.isNotEmpty()) {
        Text(stringResource(R.string.last_time, earlier.map { setText(it.reps, it.kg) }.joinToString(" · ")), color = Fold.Quiet)
    }
    Amount(stringResource(R.string.reps), reps, 1.0) { reps = it }
    Amount(stringResource(R.string.kilos), kg, 2.5) { kg = it }
    val count = reps.trim().toIntOrNull()?.takeIf { it in 1..999 }
    val weight = if (kg.isBlank()) 0.0 else kg.number()?.takeIf { it in 0.0..999.0 }
    if (exercise.isNotBlank() && weight != null && weight > 0) LoadHelp(exercise.trim(), weight, workout.sets)
    SecondaryButton(
        stringResource(R.string.set_done),
        { if (count != null && weight != null && exercise.isNotBlank()) Recorder.lifted(exercise.trim(), count, weight) },
        Modifier.fillMaxWidth(),
    )
    Move.of(exercise)?.let { if (weight != null) MoveKeys(live, it, exercise.trim(), weight) }
    if (exercise.isBlank()) Text(stringResource(R.string.name_exercise), color = Fold.Quiet)
    else if (count == null || weight == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
    if (workout.sets.isNotEmpty()) {
        Hairline()
        SetsEditor(workout.sets, Recorder::sets)
        QuietButton(stringResource(R.string.undo_set), Recorder::undoSet)
    }
    if (routine != null) {
        Hairline()
        val open = left.groupingBy { it.goal }.eachCount()
        routine.goals.forEach { goal ->
            Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(12.dp)) {
                Text(goal.exercise, Modifier.weight(1f), color = if (goal in open) Fold.Sand else Fold.Quiet)
                Text("${(goal.sets - (open[goal] ?: 0)).coerceAtLeast(0)} / ${goal.sets}", color = Fold.Quiet)
            }
        }
        QuietButton(stringResource(R.string.routine_stop), { Recorder.routine(null) })
    }
}

/** The plates for a barbell, and light sets to begin with. */
@Composable
private fun LoadHelp(exercise: String, kg: Double, sets: List<LiftSet>) {
    val settings = LocalContext.current.app.settings
    // The first five of the usual exercises go with one.
    val usual = stringArrayResource(R.array.exercises).take(5)
    var withBar by remember(exercise) { mutableStateOf(settings.withBar(exercise) ?: (exercise in usual)) }
    val barbell = remember { settings.barbell }
    if (withBar) {
        val load = remember(kg) { barbell.load(kg) }
        Text(
            when {
                load == null -> stringResource(R.string.under_bar, weightText(barbell.bar))
                load.side.isEmpty() && load.kg == kg -> stringResource(R.string.just_bar, weightText(barbell.bar))
                else -> stringResource(R.string.per_side, load.side.joinToString(" + ", transform = ::weightText).ifEmpty { "–" }, weightText(barbell.bar)) +
                    if (load.kg < kg) ". " + stringResource(R.string.plates_short, weightText(load.kg)) else ""
            },
        )
    }
    var open by rememberSaveable(exercise) { mutableStateOf(false) }
    if (open) {
        ToggleRow(stringResource(R.string.with_bar), withBar) {
            withBar = it
            settings.withBar(exercise, it)
        }
        val warmups = remember(kg, withBar) { warmups(kg, barbell.takeIf { withBar }) }
        if (warmups.isEmpty()) Text(stringResource(R.string.no_warmups), color = Fold.Quiet)
        val done = sets.filter { it.exercise == exercise && it.warmup }
        warmups.forEach { (reps, light) ->
            val ready = done.any { it.kg == light }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(setText(reps, light), color = if (ready) Fold.Quiet else Fold.Sand)
                    val side = if (withBar) barbell.load(light)?.side.orEmpty() else emptyList()
                    if (side.isNotEmpty()) {
                        Text(
                            stringResource(R.string.per_side_short, side.joinToString(" + ", transform = ::weightText)),
                            color = Fold.Quiet, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (ready) Text(stringResource(R.string.warmup_ready), color = Fold.Quiet)
                else QuietButton(stringResource(R.string.warmup_done), { Recorder.lifted(exercise, reps, light, warmup = true) })
            }
        }
    }
    QuietButton(stringResource(if (open) R.string.fewer_choices else R.string.warmups), { open = !open })
}

/** Up to two decimals, since the smallest plates have those. */
fun weightText(kg: Double): String = when {
    kg % 1.0 == 0.0 -> "%.0f".format(kg)
    kg * 10 % 1.0 == 0.0 -> "%.1f".format(kg)
    else -> "%.2f".format(kg)
}

/** The sets per exercise, in the order they were first done. */
@Composable
fun SetRows(sets: List<LiftSet>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    sets.groupBy { it.exercise }.forEach { (exercise, own) ->
        Column {
            Text(exercise, style = MaterialTheme.typography.titleMedium)
            val (light, real) = own.partition { it.warmup }
            if (light.isNotEmpty()) {
                Text(
                    stringResource(R.string.warmups_were, light.map { setText(it.reps, it.kg) }.joinToString(" · ")),
                    color = Fold.Quiet, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (real.isNotEmpty()) Text(real.map { setText(it.reps, it.kg) }.joinToString(" · "), color = Fold.Quiet)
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
