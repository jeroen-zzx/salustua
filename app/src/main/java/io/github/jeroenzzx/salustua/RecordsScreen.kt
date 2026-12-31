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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The best of every sport, and which way it goes. */
@Composable
fun RecordsScreen(
    workouts: List<Workout>, chosen: String?, onSport: (String) -> Unit, onOpen: (Long) -> Unit, onBack: () -> Unit,
) = Page(stringResource(R.string.records)) {
    val sports = Sport.entries.filter { sport -> workouts.any { it.sport == sport } }
    if (sports.isEmpty()) {
        Panel { Text(stringResource(R.string.history_empty), color = Fold.Quiet) }
        SecondaryButton(stringResource(R.string.back), onBack)
        return@Page
    }
    // Empty stands for all of them together.
    val sport = if (chosen == "") null else sports.find { it.name == chosen } ?: workouts.first().sport
    if (sports.size > 1) Panel {
        Loose {
            Chip(stringResource(R.string.all_sports), sport == null) { onSport("") }
            sports.forEach { Chip(stringResource(it.title), it == sport) { onSport(it.name) } }
        }
    }
    val limits by LocalContext.current.app.limits.collectAsStateWithLifecycle()
    if (sport == null) {
        ProgressPanel(workouts, Subject(), limits)
        SecondaryButton(stringResource(R.string.back), onBack)
        return@Page
    }

    var exercise by rememberSaveable { mutableStateOf<String?>(null) }
    if (sport == Sport.STRENGTH) {
        val names = remember(workouts) { exercises(workouts) }
        Panel(stringResource(R.string.exercise)) {
            Loose {
                Chip(stringResource(R.string.all_exercises), exercise == null) { exercise = null }
                names.forEach { Chip(it, it == exercise) { exercise = it } }
            }
        }
    }
    ProgressPanel(workouts, Subject(sport, exercise.takeIf { sport == Sport.STRENGTH }), limits)
    val further = remember(workouts, sport) { furtherPerBeat(workouts, sport, LocalDate.now()) }
    if (further != null) Panel {
        Text(
            when {
                further >= 2 -> stringResource(R.string.further, further)
                further <= -2 -> stringResource(R.string.less_far, abs(further))
                else -> stringResource(R.string.as_far)
            },
        )
    }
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
    Feat.REPS -> stringResource(R.string.most_reps, exercise)
}

@Composable
private fun Best.text() = when (feat) {
    Feat.TIME_OVER, Feat.LASTED -> durationText(value.toLong())
    Feat.LONGEST -> distanceText(value.toInt())
    Feat.SPEED -> stringResource(R.string.kmh, value)
    Feat.WATTS -> stringResource(R.string.about_watts, value.toInt())
    Feat.LIFTED -> stringResource(R.string.about, kilosText((value * 2).roundToInt() / 2.0) + " kg")
    Feat.REPS -> stringResource(R.string.reps_text, value.toInt())
}
