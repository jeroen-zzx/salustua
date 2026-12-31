package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A value as it is told in words. */
@Composable
private fun Measure.text(value: Int?): String = if (value == null) "–" else when (this) {
    Measure.REPS, Measure.WORKOUTS, Measure.LOAD -> "%,d".format(value)
    Measure.BEST_SET -> stringResource(R.string.reps_text, value)
    Measure.STRONGEST, Measure.WEIGHT -> "%.1f kg".format(value / 10.0)
    Measure.LIFTED -> "%,d kg".format((value / 10.0).roundToInt())
    Measure.DISTANCE -> distanceText(value)
    Measure.PACE -> stringResource(R.string.per_km, paceText(value.toLong()))
    Measure.SPEED -> stringResource(R.string.kmh, value / 10.0)
    Measure.WATTS -> stringResource(R.string.about_watts, value)
    Measure.MINUTES -> stringResource(R.string.minutes_text, value)
    Measure.HEART -> stringResource(R.string.bpm, value)
    Measure.KCAL -> stringResource(R.string.kcal, value)
}

/** A value beside the chart, where there is little room. */
private fun Measure.mark(value: Int): String = when (this) {
    Measure.STRONGEST, Measure.WEIGHT, Measure.SPEED -> if (value % 10 == 0) "${value / 10}" else tenths(value)
    Measure.LIFTED -> "%,d".format(value / 10)
    Measure.DISTANCE -> if (value % 1000 == 0) "${value / 1000}" else "%.1f".format(value / 1000.0)
    Measure.PACE -> paceText(value.toLong())
    else -> "%,d".format(value)
}

/** How one [subject] went over a week up to three years, next to as long a time before that. */
@Composable
fun ProgressPanel(workouts: List<Workout>, subject: Subject, limits: Map<Sport, Limits>) = Panel(stringResource(R.string.progress)) {
    val measures = remember(subject) { subject.measures() }
    var chosen by rememberSaveable(subject.sport, subject.exercise) { mutableStateOf(measures.first()) }
    var span by rememberSaveable { mutableStateOf(Span.QUARTER) }
    val measure = chosen.takeIf { it in measures } ?: measures.first()
    Loose { Span.entries.forEach { Chip(stringResource(it.title), it == span) { span = it } } }
    Hairline()
    Loose { measures.forEach { Chip(stringResource(it.title), it == measure) { chosen = it } } }
    val today = LocalDate.now()
    val found by produceState<Trend?>(null, workouts, subject, measure, span, limits, today) {
        value = withContext(Dispatchers.Default) { subject.trend(measure, span, workouts, limits, today) }
    }
    val trend = found ?: return@Panel
    if (trend.edges.size != span.parts + 1) return@Panel
    val known = trend.parts.filterNotNull()
    if (known.all { it == 0 }) {
        Text(stringResource(R.string.progress_empty), color = Fold.Quiet)
        return@Panel
    }
    @Composable
    fun line(title: Int, value: Int?) = Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), color = Fold.Quiet)
        Text(measure.text(value), style = if (title == R.string.this_time) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
    }
    line(R.string.this_time, trend.all)
    line(R.string.time_before, trend.before?.takeIf { it > 0 })
    val marks = remember(trend) {
        if (measure.adds) scale(0, known.max(), if (measure == Measure.DISTANCE) 1000 else 5) else scale(known.min(), known.max(), if (measure == Measure.PACE) 30 else 10)
    }
    val below = remember(trend) {
        val format = DateTimeFormatter.ofPattern(if (span >= Span.YEAR) "MMM yy" else "d MMM")
        listOf(trend.edges.first(), trend.edges[span.parts / 2], today).map(format::format)
    }
    val about = stringResource(R.string.progress_about, stringResource(measure.title), stringResource(span.title), measure.text(trend.all))
    Graph(marks.map(measure::mark), 160.dp, below, about) {
        val step = size.width / trend.parts.size
        val low = marks.first()
        val range = (marks.last() - low).toFloat()
        if (measure.adds) {
            trend.parts.forEachIndexed { index, value ->
                if (value == null || value == 0) return@forEachIndexed
                val height = size.height * value / range
                drawRoundRect(
                    Fold.Bronze, Offset(index * step + step * 0.18f, size.height - height), Size(step * 0.64f, height), CornerRadius(3.dp.toPx()),
                    alpha = if (index == trend.parts.lastIndex) 1f else 0.7f,
                )
            }
        } else {
            val path = Path()
            trend.parts.forEachIndexed { index, value ->
                if (value == null) return@forEachIndexed
                val place = Offset(index * step + step / 2, size.height * (1 - (value - low) / range))
                if (path.isEmpty) path.moveTo(place.x, place.y) else path.lineTo(place.x, place.y)
                drawCircle(Fold.Bronze, 3.dp.toPx(), place)
            }
            drawPath(path, Fold.Bronze, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
    if (measure == Measure.PACE) Text(stringResource(R.string.pace_lower), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
}
