package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun HealthScreen(workouts: List<Workout>) = Page(stringResource(R.string.health)) {
    val app = LocalContext.current.app
    val settings = app.settings
    val limits by app.limits.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val weeks = remember(workouts, today, limits) { weeks(workouts, today, 8, limits) }
    var goalMinutes by remember { mutableIntStateOf(settings.goalMinutes) }
    var goalWorkouts by remember { mutableIntStateOf(settings.goalWorkouts) }
    var edit by remember { mutableStateOf(false) }

    Panel(stringResource(R.string.this_week)) {
        val week = weeks.last()
        Progress(stringResource(R.string.minutes_of, week.minutes, goalMinutes), week.minutes, goalMinutes)
        Progress(stringResource(R.string.workouts_of, week.workouts, goalWorkouts), week.workouts, goalWorkouts)
        if (edit) {
            Rail(stringResource(R.string.goal_minutes), goalMinutes / 15, 1..40, "$goalMinutes") {
                goalMinutes = it * 15
                settings.goalMinutes = goalMinutes
            }
            Rail(stringResource(R.string.goal_workouts), goalWorkouts, 1..14) {
                goalWorkouts = it
                settings.goalWorkouts = it
            }
        }
        QuietButton(stringResource(if (edit) R.string.done_editing else R.string.change_goals), { edit = !edit })
    }
    Panel(stringResource(R.string.eight_weeks)) {
        Text(stringResource(R.string.minutes_per_week), color = Fold.Quiet)
        Bars(weeks.map { it.minutes }, goalMinutes)
    }
    Panel(stringResource(R.string.load)) {
        val balance = remember(workouts, today, limits) { balance(workouts, today, limits) }
        if (balance == null) {
            Text(stringResource(R.string.load_empty), color = Fold.Quiet)
        } else {
            Figure(stringResource(R.string.load_week), balance.week.toString())
            Figure(stringResource(R.string.load_usual), balance.usual.toString())
            Text(
                stringResource(
                    when {
                        balance.week > balance.usual * 1.5 -> R.string.load_high
                        balance.week < balance.usual * 0.6 -> R.string.load_low
                        else -> R.string.load_even
                    },
                ),
            )
        }
        Text(stringResource(R.string.load_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    }
    Daily(workouts, limits)
}

@Composable
private fun Progress(text: String, done: Int, goal: Int) = Column(
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(text)
    val part = (done / goal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Gauge(part)
}

@Composable
private fun Figure(title: String, value: String) =
    Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Fold.Quiet)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }

/** What other apps, such as Samsung Health and Gadgetbridge, put into Health Connect. */
@Composable
private fun Daily(workouts: List<Workout>, limits: Map<Sport, Limits>) {
    val health = LocalContext.current.app.health
    var days by remember { mutableStateOf<List<Day>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    var complete by remember { mutableStateOf(true) }
    LaunchedEffect(round) {
        try {
            days = health.days()
            complete = health.allowed(HealthStore.DAILY)
            trouble = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trouble = e.message
        }
    }
    val allow = rememberHealthAction(HealthStore.DAILY) { round++ }

    val found = days.orEmpty()
    if (!complete || !health.available) {
        Panel(stringResource(R.string.daily)) {
            Text(stringResource(R.string.daily_note), color = Fold.Quiet)
            SecondaryButton(stringResource(R.string.allow), allow)
        }
    }
    if (complete && days != null && found.all { it == Day(it.date) }) {
        Panel(stringResource(R.string.daily)) { Text(stringResource(R.string.daily_empty), color = Fold.Quiet) }
    }
    val today = LocalDate.now()
    if (days != null) remember(days, workouts, limits, today) { advice(found, workouts, limits, today) }?.let { AdvicePanel(it) }
    trouble?.let { Text(stringResource(R.string.health_failed, it), color = MaterialTheme.colorScheme.error) }
    DailyPanel(R.string.steps, found.map { it.steps }) { "%,d".format(it) }
    DailyPanel(R.string.sleep, found.map { it.sleepMinutes }) { "%d:%02d".format(it / 60, it % 60) }
    DailyPanel(R.string.resting_heart_rate, found.map { it.restingHeartRate }) { "$it bpm" }
    DailyPanel(R.string.oxygen, found.map { it.oxygen }) { "$it%" }
}

@Composable
private fun DailyPanel(title: Int, values: List<Int?>, text: (Int) -> String) {
    val known = values.filterNotNull()
    if (known.isEmpty()) return
    Panel(stringResource(title)) {
        Figure(stringResource(R.string.latest), text(known.last()))
        Figure(stringResource(R.string.last_seven_days), values.takeLast(7).filterNotNull().averageText(text))
        Figure(stringResource(R.string.three_weeks_before), values.dropLast(7).filterNotNull().averageText(text))
        Bars(values)
    }
}

private fun List<Int>.averageText(text: (Int) -> String) = if (isEmpty()) "–" else text(average().roundToInt())
