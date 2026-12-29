package io.github.jeroenzzx.salustua

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The best of every sport, and which way it goes. */
@Composable
fun RecordsScreen(
    workouts: List<Workout>, chosen: Sport?, onSport: (Sport) -> Unit, onOpen: (Long) -> Unit, onBack: () -> Unit,
) = Page(stringResource(R.string.records)) {
    val sports = Sport.entries.filter { sport -> workouts.any { it.sport == sport } }
    val sport = chosen?.takeIf { it in sports } ?: workouts.firstOrNull()?.sport
    if (sport == null) {
        Panel { Text(stringResource(R.string.history_empty), color = Fold.Quiet) }
        SecondaryButton(stringResource(R.string.back), onBack)
        return@Page
    }
    if (sports.size > 1) Panel { Loose { sports.forEach { Chip(stringResource(it.title), it == sport) { onSport(it) } } } }

    // Going through all routes takes a moment.
    var bests by remember(sport, workouts) { mutableStateOf<List<Best>?>(null) }
    LaunchedEffect(sport, workouts) { bests = withContext(Dispatchers.Default) { bests(workouts, sport) } }
    Panel(stringResource(R.string.best)) {
        val found = bests
        if (found == null) Text(stringResource(R.string.busy), color = Fold.Quiet)
        else if (found.isEmpty()) Text(stringResource(R.string.records_empty), color = Fold.Quiet)
        found?.forEachIndexed { index, best ->
            if (index > 0) Hairline()
            Row(
                Modifier.fillMaxWidth().ring().clickable { onOpen(best.workout.id) }.heightIn(min = 48.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(best.title())
                    Text(dateText(best.workout.start), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
                }
                Text(best.text(), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (sport == Sport.BIKE || sport == Sport.ROWING) {
            Text(stringResource(R.string.records_guess), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }

    val today = LocalDate.now()
    val mine = remember(workouts, sport) { workouts.filter { it.sport == sport } }
    val weeks = remember(mine, today) { weeks(mine, today, 12, emptyMap()) }
    Panel(stringResource(R.string.progress)) {
        Text(stringResource(R.string.minutes_twelve_weeks), color = Fold.Quiet)
        Bars(weeks.map { it.minutes })
        val further = remember(mine, today) { furtherPerBeat(mine, sport, today) }
        if (further != null) {
            Hairline()
            Text(
                when {
                    further >= 2 -> stringResource(R.string.further, further)
                    further <= -2 -> stringResource(R.string.less_far, abs(further))
                    else -> stringResource(R.string.as_far)
                },
            )
        }
        if (sport == Sport.STRENGTH) {
            Hairline()
            Text(stringResource(R.string.kilos_twelve_weeks), color = Fold.Quiet)
            Bars(
                weeks.map { week ->
                    mine.filter { ChronoUnit.DAYS.between(week.monday, it.day()) in 0..6 }.sumOf { it.lifted() }.roundToInt()
                },
            )
        }
    }
    SecondaryButton(stringResource(R.string.back), onBack)
}

@Composable
private fun Best.title() = when (feat) {
    Feat.TIME_OVER -> stringResource(
        R.string.fastest,
        when (metres) {
            21_097 -> stringResource(R.string.half_marathon)
            42_195 -> stringResource(R.string.marathon)
            else -> stringResource(R.string.whole_kilometres, metres / 1000)
        },
    )
    Feat.LONGEST -> stringResource(R.string.longest)
    Feat.LASTED -> stringResource(R.string.lasted)
    Feat.SPEED -> stringResource(R.string.best_speed)
    Feat.WATTS -> stringResource(R.string.best_watts)
    Feat.LIFTED -> stringResource(R.string.one_time, exercise)
}

@Composable
private fun Best.text() = when (feat) {
    Feat.TIME_OVER, Feat.LASTED -> durationText(value.toLong())
    Feat.LONGEST -> distanceText(value.toInt())
    Feat.SPEED -> stringResource(R.string.kmh, value)
    Feat.WATTS -> stringResource(R.string.about_watts, value.toInt())
    Feat.LIFTED -> stringResource(R.string.about, kilosText((value * 2).roundToInt() / 2.0) + " kg")
}
