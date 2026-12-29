package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Everything that is about one sport. */
@Composable
fun SportSettings(sport: Sport) {
    val settings = LocalContext.current.app.settings
    HeartSettings(sport)
    if (sport.phases) PlanSettings(sport)
    if (sport.gps) Panel(stringResource(R.string.outside)) {
        Flag(R.string.auto_pause, settings.autoPause(sport)) { settings.autoPause(sport, it) }
        Hairline()
        Flag(R.string.speak_splits, settings.speakSplits(sport)) { settings.speakSplits(sport, it) }
    }
    when (sport) {
        Sport.PADEL -> Panel(stringResource(R.string.score)) {
            Flag(R.string.golden_point, settings.goldenPoint) { settings.goldenPoint = it }
        }
        Sport.BIKE -> Panel(stringResource(R.string.speed)) {
            val profile by settings.profile.collectAsStateWithLifecycle()
            Text(stringResource(R.string.per_turn_note), color = Fold.Quiet)
            SavedNumber(stringResource(R.string.per_turn), profile.metresPerTurn, 0.5..15.0) {
                settings.save(settings.profile.value.copy(metresPerTurn = it))
            }
        }
        Sport.ROWING -> Panel(stringResource(R.string.calibration)) {
            val profile by settings.profile.collectAsStateWithLifecycle()
            Text(stringResource(R.string.calibration_note), color = Fold.Quiet)
            SavedNumber(stringResource(R.string.stroke_length), profile.strokeMetres, 0.3..2.5) {
                settings.save(settings.profile.value.copy(strokeMetres = it ?: Profile().strokeMetres))
            }
            for (level in 1..Profile.LEVELS) {
                val guess = kilosText(Profile.guessedForce(level))
                SavedNumber(stringResource(R.string.force, level, guess), profile.forceKg[level], 0.5..200.0) { force ->
                    val now = settings.profile.value
                    settings.save(now.copy(forceKg = if (force == null) now.forceKg - level else now.forceKg + (level to force)))
                }
            }
        }
        Sport.STRENGTH -> {
            Panel(stringResource(R.string.rest_between)) {
                var rest by remember { mutableIntStateOf(settings.restSeconds) }
                val shown = if (rest == 0) stringResource(R.string.off) else durationText(rest.toLong())
                Rail(stringResource(R.string.rest_reminder), rest / 15, 0..20, shown) {
                    rest = it * 15
                    settings.restSeconds = rest
                }
                Flag(R.string.speak_timer, settings.speakTimer(sport)) { settings.speakTimer(sport, it) }
            }
            Routines()
        }
        else -> Unit
    }
    PlaylistSettings(sport)
}

/** A switch that keeps its own place. */
@Composable
fun Flag(title: Int, first: Boolean, note: Int? = null, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(first) }
    ToggleRow(stringResource(title), on, note?.let { stringResource(it) }) {
        on = it
        onChange(it)
    }
}

/** A number that is kept as soon as it makes sense. Empty is fine too. */
@Composable
private fun SavedNumber(label: String, first: Double?, range: ClosedRange<Double>, onChange: (Double?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(first?.toString()?.removeSuffix(".0").orEmpty()) }
    val fits = text.isBlank() || text.number()?.let { it in range } == true
    NumberField(label, text) {
        text = it
        if (it.isBlank()) onChange(null) else it.number()?.takeIf { value -> value in range }?.let(onChange)
    }
    if (!fits) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun HeartSettings(sport: Sport) = Panel(stringResource(R.string.heart_rate)) {
    val app = LocalContext.current.app
    val all by app.limits.collectAsStateWithLifecycle()
    val hearts by app.settings.hearts.collectAsStateWithLifecycle()
    val heart = hearts.getValue(sport)
    val limits = all[sport]
    if (limits == null) {
        Text(stringResource(R.string.limits_need_year), color = Fold.Quiet)
        return@Panel
    }
    Text(stringResource(R.string.limits_low, limits.low))
    Text(stringResource(R.string.limits_middle, limits.low, limits.high - 1))
    Text(stringResource(R.string.limits_high, limits.high, limits.highest))
    Text(
        when {
            !heart.learn -> stringResource(R.string.limits_fixed)
            limits.lessons == 0 -> stringResource(R.string.limits_usual)
            else -> pluralStringResource(R.plurals.limits_learned, limits.lessons, limits.lessons)
        },
        color = Fold.Quiet,
    )
    Hairline()
    ToggleRow(stringResource(R.string.limits_learn), heart.learn, stringResource(R.string.limits_learn_note)) {
        app.settings.save(sport, heart.copy(learn = it))
    }
    Hairline()
    var edit by rememberSaveable { mutableStateOf(false) }
    if (edit) {
        // Sliders keep their own place, so they start from what holds at this moment.
        var low by remember { mutableIntStateOf(limits.low) }
        var high by remember { mutableIntStateOf(limits.high) }
        val range = 80..limits.highest
        fun keep() = app.settings.save(sport, heart.copy(low = low, high = maxOf(high, low + 5), since = System.currentTimeMillis()))
        Text(stringResource(R.string.limits_own_note), color = Fold.Quiet)
        Rail(stringResource(R.string.limits_from_middle), low, range) {
            low = it
            keep()
        }
        Rail(stringResource(R.string.limits_from_high), high, range) {
            high = it
            keep()
        }
    }
    QuietButton(stringResource(if (edit) R.string.done_editing else R.string.limits_own), { edit = !edit })
    if (heart.low != null || heart.high != null) {
        QuietButton(stringResource(R.string.limits_reset), {
            edit = false
            app.settings.save(sport, Heart(learn = heart.learn))
        })
    }
}

@Composable
private fun PlanSettings(sport: Sport) = Panel(stringResource(R.string.timer)) {
    val settings = LocalContext.current.app.settings
    var plan by remember { mutableStateOf(settings.plan(sport)) }
    fun change(new: Plan) {
        plan = new
        settings.save(sport, new)
    }
    fun time(seconds: Int) = durationText(seconds.toLong())
    Text(stringResource(R.string.timer_note, time(plan.seconds)), color = Fold.Quiet)
    Rail(stringResource(R.string.effort_warmup), plan.warmup.coerceAtMost(20), 0..20, time(plan.warmup * 60)) { change(plan.copy(warmup = it)) }
    Rail(stringResource(R.string.effort_fast), (plan.work / 15).coerceIn(1, 40), 1..40, time(plan.work)) { change(plan.copy(work = it * 15)) }
    Rail(stringResource(R.string.effort_easy), (plan.rest / 15).coerceIn(0, 40), 0..40, time(plan.rest)) { change(plan.copy(rest = it * 15)) }
    Rail(stringResource(R.string.rounds), plan.rounds.coerceAtMost(30), 1..30, "${plan.rounds}") { change(plan.copy(rounds = it)) }
    Rail(stringResource(R.string.effort_cooldown), plan.cooldown.coerceAtMost(20), 0..20, time(plan.cooldown * 60)) { change(plan.copy(cooldown = it)) }
    Hairline()
    Flag(R.string.speak_timer, settings.speakTimer(sport)) { settings.speakTimer(sport, it) }
}

/** Texts as typed: the name, and per exercise its name, sets, times and kilos. Lists of text survive folding the phone. */
@Composable
private fun Routines() {
    val settings = LocalContext.current.app.settings
    var routines by remember { mutableStateOf(settings.routines) }
    // -1 for none, or else the place in the list, with the one after the last for a new one.
    var open by rememberSaveable { mutableIntStateOf(-1) }
    var name by rememberSaveable { mutableStateOf("") }
    var goals by rememberSaveable { mutableStateOf(listOf<List<String>>()) }

    fun edit(index: Int) {
        val routine = routines.getOrNull(index)
        name = routine?.name.orEmpty()
        goals = routine?.goals?.map { listOf(it.exercise, "${it.sets}", "${it.reps}", kilosText(it.kg)) } ?: listOf(EMPTY)
        open = index
    }

    fun keep(new: List<Routine>) {
        routines = new
        settings.routines = new
        open = -1
    }

    if (open < 0) {
        Panel(stringResource(R.string.routines)) {
            Text(stringResource(R.string.routines_note), color = Fold.Quiet)
            routines.forEachIndexed { index, routine ->
                Hairline()
                Text(routine.name, style = MaterialTheme.typography.titleMedium)
                routine.goals.forEach { Text("${it.exercise}: ${it.sets} × ${if (it.kg > 0) setText(it.reps, it.kg) else it.reps.toString()}", color = Fold.Quiet) }
                QuietButton(stringResource(R.string.change), { edit(index) })
            }
            SecondaryButton(stringResource(R.string.new_routine), { edit(routines.size) })
        }
        return
    }
    Panel(stringResource(R.string.routines)) {
        WordField(stringResource(R.string.routine_name), name) { name = it }
        goals.forEachIndexed { index, goal ->
            key(index) {
                fun put(at: Int, text: String) {
                    goals = goals.mapIndexed { i, old -> if (i == index) old.mapIndexed { j, part -> if (j == at) text else part } else old }
                }
                Hairline()
                WordField(stringResource(R.string.exercise), goal[0]) { put(0, it) }
                NumberField(stringResource(R.string.sets), goal[1]) { put(1, it) }
                NumberField(stringResource(R.string.reps), goal[2]) { put(2, it) }
                NumberField(stringResource(R.string.kilos), goal[3]) { put(3, it) }
                if (goals.size > 1) QuietButton(stringResource(R.string.remove), { goals = goals.filterIndexed { i, _ -> i != index } })
            }
        }
        QuietButton(stringResource(R.string.add_exercise), { goals = goals + listOf(EMPTY) })
    }
    val read = goals.map { (exercise, sets, reps, kg) ->
        Goal(
            exercise.trim().ifEmpty { return@map null }, sets.trim().toIntOrNull()?.takeIf { it in 1..20 } ?: return@map null,
            reps.trim().toIntOrNull()?.takeIf { it in 1..999 } ?: return@map null,
            (if (kg.isBlank()) 0.0 else kg.number())?.takeIf { it in 0.0..999.0 } ?: return@map null,
        )
    }
    val taken = routines.withIndex().any { it.index != open && it.value.name == name.trim() }
    val fits = name.isNotBlank() && !taken && null !in read
    PrimaryButton(stringResource(R.string.save), {
        val routine = Routine(name.trim(), read.filterNotNull())
        keep(if (open < routines.size) routines.mapIndexed { i, old -> if (i == open) routine else old } else routines + routine)
    }, Modifier.fillMaxWidth(), enabled = fits)
    if (!fits) Panel { Text(stringResource(if (taken) R.string.routine_taken else R.string.routine_wrong), color = Fold.Quiet) }
    if (open < routines.size) SecondaryButton(stringResource(R.string.delete), { keep(routines.filterIndexed { i, _ -> i != open }) })
    SecondaryButton(stringResource(R.string.cancel), { open = -1 })
}

private val EMPTY = listOf("", "3", "10", "0")
