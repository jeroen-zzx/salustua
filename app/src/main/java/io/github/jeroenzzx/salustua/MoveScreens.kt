package io.github.jeroenzzx.salustua

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val Move.how
    get() = when (this) {
        Move.PUSHUP -> R.string.how_pushup
        Move.SITUP -> R.string.how_situp
        Move.PULLUP -> R.string.how_pullup
    }

val DayKind.title
    get() = when (this) {
        DayKind.TEST -> R.string.day_test
        DayKind.REST -> R.string.day_rest
        DayKind.EASY -> R.string.day_easy
        DayKind.NORMAL -> R.string.day_normal
        DayKind.FULL -> R.string.day_full
    }

/** The sets of a day: "12 · 14 · 10", with a plus where the last one goes on for as long as it can. */
@Composable
fun askedText(kind: DayKind?, sets: List<Int>): String = when {
    kind == null -> pluralStringResource(R.plurals.goal_reps, sets.sum(), sets.sum())
    kind == DayKind.TEST -> stringResource(R.string.as_many)
    else -> sets.joinToString(" · ") + if (kind == DayKind.FULL) "+" else ""
}

/** Starts a strength workout with [drill], from wherever that was chosen. */
private fun Context.train(drill: Drill) {
    Recorder.chosen = emptyList()
    Recorder.missing = app.settings.sensors
    Recorder.planned = null
    Recorder.routine = null
    Recorder.drill = drill
    app.settings.lastSport = Sport.STRENGTH
    MeasureService.start(this, Sport.STRENGTH)
}

/** The challenges that are going on, with where they are. */
@Composable
private fun standings(): List<Standing> {
    val app = LocalContext.current.app
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    return remember(workouts) { app.settings.challenges.map { Standing(it, workouts) } }
}

/** What there is to do today, for the page to start from. */
@Composable
fun DueToday() {
    val context = LocalContext.current
    val today = LocalDate.now()
    val due = standings().filter { it.daysToGo(today) == 0 }
    if (due.isEmpty()) return
    Panel(stringResource(R.string.challenge_today)) {
        due.forEachIndexed { index, standing ->
            val day = standing.next ?: return@forEachIndexed
            if (index > 0) Hairline()
            Text(dayTitle(standing, day), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(standing.days[day].title) + ": " + askedText(standing.days[day], standing.sets(day)), color = Fold.Quiet)
            SecondaryButton(stringResource(R.string.start_move, stringResource(standing.challenge.move.title)), { context.train(standing.drill(day, 0)) })
        }
    }
}

@Composable
private fun dayTitle(standing: Standing, day: Int) =
    stringResource(R.string.challenge_day, stringResource(standing.challenge.move.title), day + 1, standing.challenge.length)

/** Other challenges that can go along in the same workout. */
@Composable
private fun MoreToday(live: Live) {
    val today = LocalDate.now()
    val busy = live.workout.drills.map { it.challenge }
    val due = standings().filter { it.challenge.id !in busy && it.daysToGo(today) == 0 }
    if (due.isEmpty()) return
    Text(stringResource(R.string.challenge_today), color = Fold.Quiet)
    Loose { due.forEach { standing -> standing.next?.let { day -> Chip(dayTitle(standing, day), false) { Recorder.drill(standing.drill(day, 0)) } } } }
}

/** For push-ups and the like without a plan: let the phone count, or choose how many it should become. */
@Composable
fun MoveKeys(live: Live, move: Move, exercise: String, kg: Double) {
    SecondaryButton(stringResource(R.string.count_with_phone), { Counter.open(move, exercise, null, kg) }, Modifier.fillMaxWidth())
    if (live.routine != null) return
    var open by rememberSaveable { mutableStateOf(false) }
    var goal by rememberSaveable { mutableStateOf("50") }
    if (open) {
        Amount(stringResource(R.string.open_goal), goal, 5.0) { goal = it }
        val number = goal.trim().toIntOrNull()?.takeIf { it in 1..9_999 }
        if (number == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
        else SecondaryButton(stringResource(R.string.open_goal_start, number), { Recorder.drill(Drill(0, move, listOf(number))) })
    }
    QuietButton(stringResource(if (open) R.string.fewer_choices else R.string.open_goal_set), { open = !open })
}

@Composable
fun ChallengeChips(live: Live) = MoreToday(live)

/** The sets of a [drill], one after the other, with the rest in between. */
@Composable
fun DrillKeys(live: Live, drill: Drill, now: Long) = Panel(stringResource(drill.move.title)) {
    val app = LocalContext.current.app
    val workout = live.workout
    val name = stringResource(drill.move.title)
    val done = workout.setsOf(drill)
    val ready = drill.ready(done)
    val total = done.sumOf { it.reps }
    val asked = when {
        drill.kind == null -> (drill.sets.sum() - total).coerceAtLeast(0)
        drill.kind == DayKind.TEST -> 0
        else -> drill.sets.getOrNull(done.size) ?: 0
    }
    val about = drill.kind?.let { stringResource(R.string.day_short, drill.day + 1, stringResource(it.title)) } ?: askedText(null, drill.sets)
    Text(about, color = Fold.Quiet)
    if (drill.kind == null) {
        Text("$total / ${drill.sets.sum()}", style = MaterialTheme.typography.displayLarge)
        Gauge(total / drill.sets.sum().coerceAtLeast(1).toFloat())
    } else if (drill.kind != DayKind.TEST) {
        drill.sets.forEachIndexed { index, reps ->
            val more = drill.kind == DayKind.FULL && index == drill.sets.lastIndex
            Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(stringResource(R.string.set_of, index + 1, drill.sets.size), Modifier.weight(1f), color = if (index == done.size) Fold.Sand else Fold.Quiet)
                val was = done.getOrNull(index)?.let { stringResource(R.string.done_of, it.reps, reps) }
                Text(was ?: if (more) "$reps+" else "$reps", style = if (index == done.size) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
            }
        }
        if (drill.kind == DayKind.FULL && done.size == drill.sets.lastIndex) Text(stringResource(R.string.last_all_out))
    }
    val last = done.lastOrNull()
    if (ready) {
        val best = done.maxOfOrNull { it.reps } ?: 0
        Text(
            if (drill.kind == DayKind.TEST) stringResource(R.string.test_result, best) else pluralStringResource(R.plurals.drill_done, total, total),
            Modifier.announced(), style = MaterialTheme.typography.titleLarge,
        )
        if (drill.kind == DayKind.TEST) Text(stringResource(R.string.test_after), color = Fold.Quiet)
    } else if (last != null) {
        val gone = ((now - last.at) / 1000).coerceAtLeast(0)
        val rest = live.rest(app.settings.restSeconds)
        Row(Modifier.fillMaxWidth().together(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(if (rest in 1..gone) R.string.rest_over else R.string.rest))
            Text(durationText(if (rest > gone) rest - gone else gone), style = MaterialTheme.typography.headlineMedium)
        }
    } else if (drill.kind == DayKind.TEST) {
        Text(stringResource(R.string.test_how))
    }
    if (!ready) {
        SecondaryButton(stringResource(R.string.count_with_phone), { Counter.open(drill.move, name, asked) }, Modifier.fillMaxWidth())
        var typing by rememberSaveable { mutableStateOf(false) }
        var reps by rememberSaveable(done.size) { mutableStateOf(if (asked > 0) "$asked" else "10") }
        if (typing) {
            Amount(stringResource(R.string.reps), reps, 1.0) { reps = it }
            val count = reps.trim().toIntOrNull()?.takeIf { it in 1..999 }
            if (count == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
            else SecondaryButton(stringResource(R.string.set_done), { Recorder.lifted(name, count, 0.0) }, Modifier.fillMaxWidth())
        }
        QuietButton(stringResource(if (typing) R.string.fewer_choices else R.string.type_it), { typing = !typing })
    }
    if (workout.sets.isNotEmpty()) {
        Hairline()
        SetsEditor(workout.sets, Recorder::sets)
    }
    if (ready) MoreToday(live)
    QuietButton(stringResource(if (ready) R.string.other_exercise else R.string.goal_stop), { Recorder.drill(null) })
}

/** The sets as they were, and on request a way to put them right. */
@Composable
fun SetsEditor(sets: List<LiftSet>, onChange: (List<LiftSet>) -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableIntStateOf(-1) }
    if (!edit) {
        if (sets.isNotEmpty()) SetRows(sets)
        QuietButton(stringResource(R.string.change_sets), { edit = true })
        return
    }
    sets.forEachIndexed { index, set ->
        if (index > 0) Hairline()
        fun put(new: LiftSet?) = onChange(sets.mapIndexedNotNull { at, old -> if (at == index) new else old })
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(set.exercise)
                Text(setText(set.reps, set.kg), color = Fold.Quiet)
            }
            SmallKey("−", stringResource(R.string.one_less)) { if (set.reps > 1) put(set.copy(reps = set.reps - 1)) }
            SmallKey("+", stringResource(R.string.one_more)) { if (set.reps < 999) put(set.copy(reps = set.reps + 1)) }
        }
        if (open == index) {
            var reps by remember(index) { mutableStateOf("${set.reps}") }
            var kg by remember(index) { mutableStateOf(weightText(set.kg)) }
            NumberField(stringResource(R.string.reps), reps) {
                reps = it
                it.trim().toIntOrNull()?.takeIf { count -> count in 1..999 }?.let { count -> put(set.copy(reps = count)) }
            }
            NumberField(stringResource(R.string.kilos), kg) {
                kg = it
                it.number()?.takeIf { weight -> weight in 0.0..999.0 }?.let { weight -> put(set.copy(kg = weight)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            QuietButton(stringResource(if (open == index) R.string.done_editing else R.string.type_it), { open = if (open == index) -1 else index })
            QuietButton(stringResource(R.string.remove), {
                open = -1
                put(null)
            })
        }
    }
    Loose {
        sets.lastOrNull()?.let { last -> SecondaryButton(stringResource(R.string.add_set), { onChange(sets + last.copy(at = last.at + 1)) }) }
        QuietButton(stringResource(R.string.done_editing), {
            edit = false
            open = -1
        })
    }
}

/** Takes over the screen while the phone counts. */
@Composable
fun CountScreen(count: Count) {
    val context = LocalContext.current
    val title = stringResource(count.move.title)
    when (count.step) {
        CountStep.READY -> Page(title) {
            Panel {
                Text(count.goal?.let { pluralStringResource(R.plurals.goal_reps, it, it) } ?: stringResource(R.string.as_many), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(count.move.how))
                Text(stringResource(R.string.count_over), color = Fold.Quiet)
                var aloud by remember { mutableStateOf(context.app.settings.countAloud) }
                ToggleRow(stringResource(R.string.count_aloud), aloud) {
                    aloud = it
                    context.app.settings.countAloud = it
                }
            }
            PrimaryButton(stringResource(R.string.count_start), { Counter.begin(context) }, Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.cancel), Counter::close)
        }
        CountStep.DONE -> Page(title) {
            var reps by rememberSaveable { mutableStateOf("${count.reps}") }
            val number = reps.trim().toIntOrNull()?.takeIf { it in 0..999 }
            Panel {
                Text(stringResource(R.string.count_right), color = Fold.Quiet)
                Amount(stringResource(R.string.reps), reps, 1.0) { reps = it }
                if (number == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
            }
            PrimaryButton(stringResource(R.string.save_set), { number?.let(Counter::save) }, Modifier.fillMaxWidth(), enabled = number != null && number > 0)
            SecondaryButton(stringResource(R.string.count_on), { Counter.begin(context) })
            QuietButton(stringResource(R.string.discard), Counter::close)
        }
        else -> Counting(count)
    }
}

@Composable
private fun Counting(count: Count) {
    val view = LocalView.current
    DisposableEffect(view) {
        // A nose near the edge would otherwise pull down the notifications.
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(200)
        }
    }
    val waiting = count.step == CountStep.WAITING
    val stop = stringResource(R.string.count_stop)
    Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(16.dp)) {
        // It has to be held, since a nose or a chest may touch it too.
        Box(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).glass().pointerInput(Unit) { detectTapGestures(onLongPress = { Counter.stop() }) }
                .semantics {
                    role = Role.Button
                    onClick(stop) {
                        Counter.stop()
                        true
                    }
                }.padding(16.dp, 8.dp),
            Alignment.Center,
        ) { Text(stringResource(R.string.count_hold), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
        val touch = stringResource(R.string.count_one)
        Box(
            Modifier.weight(1f).fillMaxWidth().glass().then(
                if (count.move != Move.PUSHUP) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        Counter.touched()
                        waitForUpOrCancellation()
                    }
                }.semantics {
                    onClick(touch) {
                        Counter.touched()
                        true
                    }
                },
            ).padding(16.dp),
            Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val number = if (waiting) ((count.startsAt - now + 999) / 1000).coerceAtLeast(0).toInt() else count.reps
                Text("$number", Modifier.announced(), style = MaterialTheme.typography.displayLarge.copy(fontSize = 150.sp / letters(), lineHeight = 160.sp / letters()), maxLines = 1)
                Text(
                    when {
                        waiting -> stringResource(count.move.how)
                        count.goal != null -> pluralStringResource(R.plurals.goal_reps, count.goal, count.goal)
                        else -> stringResource(R.string.as_many)
                    },
                    color = Fold.Quiet, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** For the page with plans: one line for each of the three. */
@Composable
fun ChallengeRows(onOpen: (Move) -> Unit) = Panel(stringResource(R.string.challenges)) {
    val today = LocalDate.now()
    val all = standings()
    Move.entries.forEachIndexed { index, move ->
        if (index > 0) Hairline()
        val standing = all.find { it.challenge.move == move }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(move.title), style = MaterialTheme.typography.titleMedium)
                val next = standing?.next
                Text(
                    when {
                        standing == null -> stringResource(R.string.challenge_none)
                        next == null -> stringResource(R.string.challenge_finished)
                        else -> stringResource(R.string.day_of, next + 1, standing.challenge.length) + " · " + whenText(standing.daysToGo(today) ?: 0)
                    },
                    color = Fold.Quiet,
                )
            }
            QuietButton(stringResource(if (standing == null) R.string.challenge_choose else R.string.look), { onOpen(move) })
        }
    }
}

@Composable
private fun whenText(days: Int) = if (days == 0) stringResource(R.string.today) else pluralStringResource(R.plurals.in_days, days, days)

/** Begins a challenge, or shows where it is. */
@Composable
fun ChallengeScreen(move: Move, onTrain: () -> Unit, onBack: () -> Unit) = Page(stringResource(move.title)) {
    val context = LocalContext.current
    val app = context.app
    val workouts by app.workouts.all.collectAsStateWithLifecycle()
    var challenges by remember { mutableStateOf(app.settings.challenges) }
    val challenge = challenges.find { it.move == move }
    val today = LocalDate.now()

    fun put(new: Challenge?) {
        challenges = challenges.filter { it.move != move } + listOfNotNull(new)
        app.settings.challenges = challenges
    }

    fun start(drill: Drill) {
        if (context.bluetoothAllowed()) return context.train(drill)
        // The page to start from asks for what is needed first, and then begins with this.
        Recorder.drill = drill
        app.settings.lastSport = Sport.STRENGTH
        onTrain()
    }

    if (challenge == null) {
        var length by rememberSaveable { mutableIntStateOf(30) }
        Panel(stringResource(R.string.challenge)) {
            Text(stringResource(R.string.challenge_what))
            Loose { Challenge.LENGTHS.forEach { Chip(stringResource(R.string.days, it), it == length) { length = it } } }
            Text(stringResource(R.string.challenge_how), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.challenge_care), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
            PrimaryButton(stringResource(R.string.challenge_begin), {
                val new = Challenge(System.currentTimeMillis(), move, length)
                put(new)
                start(Standing(new, workouts).drill(0, 0))
            }, Modifier.fillMaxWidth())
        }
    } else {
        val standing = remember(challenge, workouts) { Standing(challenge, workouts) }
        val next = standing.next
        var stop by remember { mutableStateOf(false) }
        var again by remember { mutableStateOf(false) }
        Panel(stringResource(R.string.challenge_of, challenge.length)) {
            Gauge((next ?: challenge.length) / challenge.length.toFloat())
            val tests = standing.tests.values.toList()
            if (next == null) {
                Text(stringResource(R.string.challenge_finished), style = MaterialTheme.typography.titleLarge)
                if (tests.isNotEmpty()) Text(stringResource(R.string.from_to, tests.first(), tests.last()))
                PrimaryButton(stringResource(R.string.challenge_new), { put(null) }, Modifier.fillMaxWidth())
            } else {
                val days = standing.daysToGo(today) ?: 0
                Text(stringResource(R.string.day_of, next + 1, challenge.length) + " · " + whenText(days), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(standing.days[next].title) + ": " + askedText(standing.days[next], standing.sets(next)))
                if (tests.isNotEmpty()) Text(stringResource(R.string.last_test, tests.last()), color = Fold.Quiet)
                if (days == 0) {
                    PrimaryButton(stringResource(R.string.start), { start(standing.drill(next, 0)) }, Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.rest_today), color = Fold.Quiet)
                    SecondaryButton(stringResource(R.string.start_anyway), { start(standing.drill(next, 0)) })
                }
                val week = standing.weekStart(next)?.takeIf { first -> standing.done.keys.any { it >= first } } ?: standing.weekStart(next)?.let { it - 7 }?.takeIf { it > 0 && it % 30 > 1 && standing.done.keys.any { day -> day >= it } }
                if (week != null) QuietButton(stringResource(R.string.week_again), { again = true })
                if (again && week != null) Confirm(R.string.week_again_question, R.string.week_again, { again = false }) {
                    put(challenge.copy(repeats = challenge.repeats + Repeat(week, System.currentTimeMillis())))
                }
                QuietButton(stringResource(R.string.challenge_stop), { stop = true })
                if (stop) Confirm(R.string.challenge_stop_question, R.string.challenge_stop, { stop = false }) { put(null) }
            }
        }
        DaysPanel(standing, today)
    }
    Panel(stringResource(R.string.open_goal_title)) {
        Text(stringResource(R.string.open_goal_what), color = Fold.Quiet)
        var goal by rememberSaveable { mutableStateOf("50") }
        Amount(stringResource(R.string.open_goal), goal, 5.0) { goal = it }
        val number = goal.trim().toIntOrNull()?.takeIf { it in 1..9_999 }
        if (number == null) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
        else SecondaryButton(stringResource(R.string.open_goal_start, number), { start(Drill(0, move, listOf(number))) })
    }
    val limits by app.limits.collectAsStateWithLifecycle()
    ProgressPanel(workouts, Subject(Sport.STRENGTH, stringResource(move.title)), limits)
    SecondaryButton(stringResource(R.string.back), onBack)
}

/** Every day of training: what was done, and what is still to come. */
@Composable
private fun DaysPanel(standing: Standing, today: LocalDate) = Panel(stringResource(R.string.all_days)) {
    val next = standing.next ?: Int.MAX_VALUE
    var all by rememberSaveable { mutableStateOf(false) }
    val training = standing.days.indices.filter { standing.days[it] != DayKind.REST }
    val near = training.indexOfFirst { it >= next }.let { if (it < 0) training.size else it }
    val shown = if (all) training else training.subList((near - 3).coerceAtLeast(0), (near + 5).coerceAtMost(training.size))
    val due = standing.due(today)
    val format = remember { DateTimeFormatter.ofPattern("EEE d MMM") }
    shown.forEachIndexed { index, day ->
        if (index > 0) Hairline()
        val done = standing.done[day]
        val date = done?.workout?.day() ?: due?.takeIf { day >= next }?.plusDays((day - next).toLong())
        Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.day_short, day + 1, stringResource(standing.days[day].title)), color = if (day == next) Fold.Sand else Fold.Quiet)
                if (date != null) Text(format.format(date), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
            }
            val asked = askedText(standing.days[day], standing.sets(day))
            Text(
                when {
                    done == null && day != 0 && standing.tests.isEmpty() -> "–"
                    done == null -> asked
                    standing.days[day] == DayKind.TEST -> stringResource(R.string.reps_text, standing.tests[day] ?: 0)
                    else -> stringResource(R.string.done_of, done.reps, done.asked.sum())
                },
                Modifier.weight(1f), textAlign = TextAlign.End, color = if (done != null || day == next) Fold.Sand else Fold.Quiet,
            )
        }
    }
    if (shown.size < training.size || all) QuietButton(stringResource(if (all) R.string.fewer_choices else R.string.show_all_days), { all = !all })
    Text(stringResource(R.string.days_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
}
