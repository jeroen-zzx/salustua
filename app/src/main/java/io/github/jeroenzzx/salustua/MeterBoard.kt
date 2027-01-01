package io.github.jeroenzzx.salustua

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

val Meter.title
    get() = when (this) {
        Meter.TIME -> R.string.duration
        Meter.DISTANCE -> R.string.distance
        Meter.SPEED -> R.string.speed
        Meter.AVERAGE_SPEED -> R.string.average_speed
        Meter.PACE -> R.string.pace
        Meter.AVERAGE_PACE -> R.string.average_pace
        Meter.HEART -> R.string.heart_rate
        Meter.AVERAGE_HEART -> R.string.average_heart
        Meter.MAX_HEART -> R.string.max_heart
        Meter.ZONE -> R.string.zone
        Meter.CADENCE -> R.string.cadence
        Meter.TURNS -> R.string.turns
        Meter.POWER -> R.string.power
        Meter.KCAL -> R.string.calories
        Meter.OXYGEN -> R.string.oxygen
        Meter.STEPS -> R.string.steps
        Meter.ALTITUDE -> R.string.altitude_short
        Meter.CLIMB -> R.string.climb
        Meter.PHASE -> R.string.phase
        Meter.CLOCK -> R.string.clock
        Meter.STROKE_RATE -> R.string.stroke_rate
        Meter.STROKES -> R.string.strokes_short
    }

private class Shown(val value: String, val unit: String = "", val note: String? = null, val line: List<Reading> = emptyList())

/** An old value looks like a live one, so it goes after ten seconds. */
private fun List<Reading>.fresh(now: Long) = lastOrNull()?.takeIf { now - it.at < 10_000 }?.value

@Composable
private fun show(meter: Meter, live: Live, soFar: Workout, now: Long, profile: Profile, limits: Limits?): Shown {
    val workout = live.workout
    val beats = workout.heartRate.fresh(now)
    val rowed = soFar.rowed(live.level, profile)
    val guess = stringResource(R.string.estimated).takeIf { rowed.distanceIsGuess }
    fun number(value: Int?, unit: String = "", note: String? = null, line: List<Reading> = emptyList()) =
        Shown(value?.toString() ?: "–", unit, note, line)

    val metres = rowed.metres
    return when (meter) {
        Meter.TIME -> Shown(durationText(soFar.seconds))
        Meter.DISTANCE -> Shown(if (metres == null) "–" else "%.2f".format(metres / 1000.0), "km", guess)
        Meter.SPEED -> Shown(
            workout.speed.fresh(now)?.let { "%.1f".format(it / 10.0) } ?: "–", stringResource(R.string.speed_unit), guess, workout.speed,
        )
        Meter.AVERAGE_SPEED -> Shown(
            if (metres == null || soFar.seconds < 5) "–" else "%.1f".format(metres * 3.6 / soFar.seconds), stringResource(R.string.speed_unit), guess,
        )
        Meter.PACE -> Shown(paceText(if (live.pausedAt != null) null else workout.paceNow(now)), "/km")
        Meter.AVERAGE_PACE ->
            Shown(paceText(metres?.takeIf { it >= 50 }?.let { soFar.seconds * 1000 / it }), "/km")
        Meter.HEART -> number(
            beats, "bpm", workout.heartRate.average()?.let { stringResource(R.string.average, it) }, workout.heartRate,
        )
        Meter.AVERAGE_HEART -> number(workout.heartRate.average(), "bpm")
        Meter.MAX_HEART -> number(workout.heartRate.maxOfOrNull { it.value }, "bpm")
        Meter.ZONE -> number(
            if (beats == null || limits == null) null else limits.zone(beats),
            note = if (limits == null) stringResource(R.string.zone_needs_year) else beats?.let { stringResource(limits.effort(it).title) },
        )
        Meter.CADENCE -> number(
            workout.cadence.fresh(now), "rpm", workout.cadence.average()?.let { stringResource(R.string.average, it) },
            workout.cadence,
        )
        Meter.TURNS -> number(remember(workout.cadence) { workout.turns() })
        Meter.POWER -> if (workout.sport == Sport.ROWING) number(
            // As hard as the level asks, as often as now.
            workout.strokes.strokeRate(now)?.takeIf { live.level > 0 }?.let { row(live.level, it, 60, profile).watts }, "W",
            stringResource(if (live.level > 0) R.string.estimated else R.string.needs_level),
        ) else number(
            workout.power.fresh(now), "W", stringResource(R.string.by_sensor).takeIf { workout.power.isNotEmpty() },
            workout.power,
        )
        Meter.KCAL -> number(
            remember(workout.heartRate.size, metres, soFar.seconds / 10, profile) { calories(rowed, profile) }, "kcal",
            stringResource(R.string.estimated),
        )
        Meter.OXYGEN -> {
            val last = workout.oxygen.lastOrNull() ?: live.earlierOxygen
            number(
                last?.value, "%",
                if (live.oxygenBusy) stringResource(R.string.measuring) else last?.let { timeText(it.at) },
            )
        }
        Meter.STEPS -> number(workout.steps)
        Meter.ALTITUDE -> number(
            workout.track.lastOrNull()?.alt?.let { (it + live.offset).roundToInt() }, "m",
            line = remember(workout.track) { workout.track.mapNotNull { p -> p.alt?.let { Reading(p.at, it.roundToInt()) } } },
        )
        Meter.CLIMB -> number(remember(workout.track) { workout.climb() }, "m")
        Meter.PHASE -> {
            val mark = workout.marks.lastOrNull()
            Shown(
                mark?.let { workout.segmentTitle(it) } ?: "–",
                note = mark?.let { durationText((soFar.movingUntil(soFar.end) - soFar.movingUntil(it.at)) / 1000) },
            )
        }
        Meter.CLOCK -> Shown(timeText(now))
        Meter.STROKE_RATE -> number(
            workout.strokes.strokeRate(now), line = remember(workout.strokes) { workout.strokeRates() },
            note = workout.strokes.size.takeIf { it > 0 && soFar.seconds > 0 }?.let { stringResource(R.string.average, (it * 60.0 / soFar.seconds).roundToInt()) },
        )
        Meter.STROKES -> number(workout.strokes.size.takeIf { it > 0 })
    }
}

fun timeText(at: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

/** Whether the unfolded screen is in use, by the same measure as [Shell]. */
@Composable
fun isWide() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() >= 600.dp }

/**
 * The meters of a sport on one sheet of glass, two columns on the cover screen and four unfolded. While [edit] is on
 * they can be dragged after a long press, resized and taken off.
 */
@Composable
fun MeterBoard(live: Live, soFar: Workout, now: Long, tiles: List<Tile>, edit: Boolean, onChange: (List<Tile>) -> Unit) {
    val profile by LocalContext.current.app.settings.profile.collectAsStateWithLifecycle()
    val limits by LocalContext.current.app.limits.collectAsStateWithLifecycle()
    val columns = if (isWide()) 4 else 2
    val haptic = LocalHapticFeedback.current
    var held by remember { mutableStateOf<Meter?>(null) }
    var pull by remember { mutableStateOf(Offset.Zero) }
    val current by rememberUpdatedState(tiles)
    val change by rememberUpdatedState(onChange)

    BoxWithConstraints(Modifier.fillMaxWidth().glass()) {
        val density = LocalDensity.current
        val tileWidth = maxWidth / columns
        val rowHeight = (if (columns == 4) 128.dp else 112.dp) * letters().coerceIn(1f, 1.6f)
        val width = with(density) { maxWidth.toPx() } / columns
        val height = with(density) { rowHeight.toPx() }
        val cells = pack(tiles, columns)
        val rows = cells.maxOfOrNull { it.row + it.rows } ?: 0
        Box(Modifier.fillMaxWidth().height(rowHeight * rows)) {
            tiles.forEachIndexed { index, tile ->
                val cell = cells[index]
                val home = IntOffset((cell.column * width).roundToInt(), (cell.row * height).roundToInt())
                key(tile.meter) {
                    val place by animateIntOffsetAsState(home, label = "tile")
                    val isHeld = held == tile.meter
                    val earlier = stringResource(R.string.earlier)
                    val later = stringResource(R.string.later)
                    Box(
                        Modifier.zIndex(if (isHeld) 1f else 0f)
                            .offset { if (isHeld) IntOffset(pull.x.roundToInt(), pull.y.roundToInt()) else place }
                            .size(tileWidth * cell.columns, rowHeight * cell.rows)
                            .then(if (isHeld) Modifier.background(Fold.Glass, Fold.Corner).border(1.dp, Fold.Bronze, Fold.Corner) else Modifier)
                            .drawBehind {
                                // Hairlines between the meters, none along the edge of the glass.
                                val line = 1.dp.toPx()
                                if (cell.column + cell.columns < columns) {
                                    drawLine(Fold.Rim, Offset(size.width, 12.dp.toPx()), Offset(size.width, size.height - 12.dp.toPx()), line)
                                }
                                if (cell.row + cell.rows < rows) {
                                    drawLine(Fold.Rim, Offset(12.dp.toPx(), size.height), Offset(size.width - 12.dp.toPx(), size.height), line)
                                }
                            }
                            .then(
                                if (!edit) Modifier else Modifier.semantics {
                                    customActions = listOf(
                                        CustomAccessibilityAction(earlier) { change(current.moved(index, index - 1)); true },
                                        CustomAccessibilityAction(later) { change(current.moved(index, index + 1)); true },
                                    )
                                }.pointerInput(tile.meter, columns, width) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            held = tile.meter
                                            val at = pack(current, columns)[current.indexOfFirst { it.meter == tile.meter }]
                                            pull = Offset(at.column * width, at.row * height)
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = { held = null },
                                        onDragCancel = { held = null },
                                    ) { event, step ->
                                        event.consume()
                                        pull += step
                                        val from = current.indexOfFirst { it.meter == tile.meter }
                                        val middle = pull + Offset(size.width / 2f, size.height / 2f)
                                        val to = pack(current, columns).indexOfFirst {
                                            middle.x >= it.column * width && middle.x < (it.column + it.columns) * width &&
                                                middle.y >= it.row * height && middle.y < (it.row + it.rows) * height
                                        }
                                        if (to >= 0 && to != from) change(current.moved(from, to))
                                    }
                                },
                            ),
                    ) {
                        TileFace(tile, show(tile.meter, live, soFar, now, profile, limits[live.workout.sport]), live, edit)
                        if (edit) {
                            Row(Modifier.align(Alignment.TopEnd), Arrangement.spacedBy(0.dp)) {
                                SmallKey(stringResource(tile.size.label), stringResource(R.string.resize) + ", " + stringResource(tile.meter.title)) {
                                    val sizes = TileSize.entries.filter { it.columns <= columns }
                                    val next = sizes[(sizes.indexOf(tile.size) + 1) % sizes.size]
                                    change(current.map { if (it.meter == tile.meter) it.copy(size = next) else it })
                                }
                                SmallKey("×", stringResource(R.string.remove) + ", " + stringResource(tile.meter.title)) {
                                    change(current.filter { it.meter != tile.meter })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** All there is room for in the small window. The keys on it are drawn by Android. */
@Composable
fun SmallBoard() {
    val live by Recorder.live.collectAsStateWithLifecycle()
    val app = LocalContext.current.app
    val limits by app.limits.collectAsStateWithLifecycle()
    val profile by app.settings.profile.collectAsStateWithLifecycle()
    val current = live
    Box(Modifier.fillMaxSize().background(Fold.Obsidian).padding(10.dp, 6.dp), Alignment.Center) {
        if (current?.running != true) {
            Text(stringResource(if (current == null) R.string.app_name else R.string.small_done), textAlign = TextAlign.Center)
            return@Box
        }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(500)
            }
        }
        val workout = current.workout
        val soFar = current.until(maxOf(now, workout.start))
        val meters = remember(workout.sport, workout.marks.isEmpty()) {
            app.settings.meters(workout.sport, false).small(workout.marks.isNotEmpty())
        }
        Column(Modifier.fillMaxSize()) {
            meters.chunked(2).forEach { pair ->
                Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    pair.forEach { meter ->
                        val left = current.plan?.takeIf { meter == Meter.PHASE }?.let { run ->
                            run.secondsLeft(current.moved(now))?.let { durationText(it.toLong()) }
                                ?: run.metresLeft(workout.metres ?: 0)?.let { distanceText(it) }
                        }
                        val shown = show(meter, current, soFar, now, profile, limits[workout.sport])
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    left != null -> shown.value
                                    meter == Meter.TIME && current.pausedAt != null -> stringResource(R.string.paused)
                                    else -> stringResource(meter.title)
                                },
                                color = Fold.Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            )
                            BasicText(
                                left ?: shown.value, Modifier.weight(1f), maxLines = 1, softWrap = false,
                                style = MaterialTheme.typography.displayLarge.copy(color = Fold.Sand),
                                autoSize = TextAutoSize.StepBased(13.sp, 84.sp, 1.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val TileSize.label
    get() = when (this) {
        TileSize.SMALL -> R.string.size_small
        TileSize.WIDE -> R.string.size_wide
        TileSize.LARGE -> R.string.size_large
        TileSize.FULL -> R.string.size_full
    }

@Composable
private fun TileFace(tile: Tile, shown: Shown, live: Live, edit: Boolean) {
    val large = tile.size.rows > 1
    Column(Modifier.fillMaxSize().padding(14.dp, 10.dp).together()) {
        Text(
            if (edit) stringResource(tile.meter.title) + " " else stringResource(tile.meter.title),
            Modifier.padding(end = if (edit) 88.dp else 0.dp), Fold.Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
        )
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                shown.value, Modifier.weight(1f, fill = false).padding(end = 6.dp), maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.displayLarge.copy(color = Fold.Sand),
                autoSize = TextAutoSize.StepBased(18.sp, if (large) 84.sp else 44.sp, 2.sp),
            )
            if (shown.unit.isNotEmpty()) {
                Text(shown.unit, color = Fold.Quiet, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        if (large && shown.line.size > 1) {
            Trace(shown.line, live.workout.start, Modifier.fillMaxWidth().weight(0.8f).padding(vertical = 6.dp))
        }
        if (shown.note != null) {
            Text(
                shown.note, color = Fold.Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** The last five minutes. */
@Composable
private fun Trace(readings: List<Reading>, start: Long, modifier: Modifier) = Canvas(modifier) {
    val end = readings.last().at
    val from = maxOf(start, end - 300_000)
    val seen = readings.subList(readings.indexOfFirst { it.at >= from }, readings.size)
    val low = seen.minOf { it.value }
    val range = (seen.maxOf { it.value } - low).coerceAtLeast(8).toFloat()
    val line = Path()
    seen.forEachIndexed { index, reading ->
        val x = (reading.at - from) / (end - from).coerceAtLeast(1).toFloat() * size.width
        val y = size.height * (0.95f - 0.9f * (reading.value - low) / range)
        if (index == 0 || reading.at - seen[index - 1].at > 15_000) line.moveTo(x, y) else line.lineTo(x, y)
    }
    drawPath(line, Fold.Bronze, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
fun SmallKey(text: String, about: String, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).tapped(about, onClick).padding(8.dp).slot(Fold.Radius),
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1) }

/** The meters that are not on the board yet. */
@Composable
fun SpareMeters(sport: Sport, tiles: List<Tile>, onChange: (List<Tile>) -> Unit, onReset: () -> Unit) =
    Panel(stringResource(R.string.add_meters)) {
        Text(stringResource(R.string.arrange_note), color = Fold.Quiet)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            metersFor(sport).filter { meter -> tiles.none { it.meter == meter } }.forEach { meter ->
                Chip("+ " + stringResource(meter.title), false) { onChange(tiles + Tile(meter, TileSize.SMALL)) }
            }
        }
        QuietButton(stringResource(R.string.usual_layout), onReset)
    }

@Composable
fun ScoreKeys(workout: Workout, golden: Boolean) = Panel(stringResource(R.string.score)) {
    val score = remember(workout.rallies, golden) { score(workout.rallies, golden) }
    val spoken = stringResource(R.string.score_spoken, score.points.first, score.points.second, score.games.first, score.games.second, setsText(score))
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        Text(score.points.first, style = MaterialTheme.typography.displayLarge)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${score.games.first} – ${score.games.second}", style = MaterialTheme.typography.headlineMedium)
            Text(setsText(score), color = Fold.Quiet)
        }
        Text(score.points.second, style = MaterialTheme.typography.displayLarge)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(stringResource(R.string.point_us), { Recorder.rally(1) }, Modifier.weight(1f).heightIn(min = 72.dp))
        SecondaryButton(stringResource(R.string.point_them), { Recorder.rally(2) }, Modifier.weight(1f).heightIn(min = 72.dp))
    }
    if (workout.rallies.isNotEmpty()) QuietButton(stringResource(R.string.undo), { Recorder.rally(null) })
}

fun setsText(score: Score) = score.sets.joinToString("  ") { "${it.first}-${it.second}" }

/** Bars for a row of days or weeks. The last one is now. */
@Composable
fun Bars(values: List<Int?>, goal: Int? = null) {
    val about = stringResource(R.string.bars_summary, values.joinToString { it?.toString() ?: "–" })
    val marks = scale(0, maxOf(values.maxOf { it ?: 0 }, goal ?: 0), 5)
    Graph(marks.map { "$it" }, 120.dp, emptyList(), about) {
        val top = marks.last().toFloat()
        val step = size.width / values.size
        values.forEachIndexed { index, value ->
            if (value == null || value == 0) return@forEachIndexed
            val height = size.height * value / top
            drawRoundRect(
                Fold.Bronze, Offset(index * step + step * 0.18f, size.height - height),
                Size(step * 0.64f, height),
                CornerRadius(3.dp.toPx()), alpha = if (index == values.lastIndex) 1f else 0.7f,
            )
        }
        if (goal != null) {
            val y = size.height * (1 - goal / top)
            drawLine(Fold.Sand.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}

/**
 * Room to draw in, with the values of the lines that lie across it on the left, from low to high, and [below] what goes
 * from left to right. A screen reader only says what it is [about], since the summary already told the rest.
 */
@Composable
fun Graph(marks: List<String>, height: Dp, below: List<String>, about: String = "", draw: DrawScope.() -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall.copy(color = Fold.Quiet)
    val density = LocalDensity.current
    val words = remember(marks, style, density) { marks.map { measurer.measure(it, style, maxLines = 1) } }
    val room = with(density) { words.maxOf { it.size.width }.toDp() } + 10.dp
    val half = with(density) { words.maxOf { it.size.height }.toDp() } / 2
    // Large letters get higher lines, so the values never touch.
    val high = maxOf(height, half * 2.2f * marks.size)
    Column(Modifier.clearAndSetSemantics { if (about.isNotEmpty()) contentDescription = about }) {
        Canvas(Modifier.fillMaxWidth().height(high + half * 2)) {
            val left = room.toPx()
            val edge = half.toPx()
            inset(left, edge, 0f, edge) {
                marks.indices.forEach {
                    val y = size.height * (1 - it / marks.lastIndex.toFloat())
                    drawLine(Fold.Rim, Offset(0f, y), Offset(size.width, y))
                }
                draw()
            }
            words.forEachIndexed { index, word ->
                val y = edge + (size.height - 2 * edge) * (1 - index / marks.lastIndex.toFloat())
                drawText(word, topLeft = Offset(left - 10.dp.toPx() - word.size.width, y - word.size.height / 2f))
            }
        }
        if (below.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = room), Arrangement.SpaceBetween) {
            below.forEach { Text(it, style = style) }
        }
    }
}

/** How long was spent in each heart rate zone. */
@Composable
fun ZoneRows(zones: LongArray, limits: Limits) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val total = zones.sum().coerceAtLeast(1)
    zones.forEachIndexed { index, seconds ->
        val zone = stringResource(R.string.zone_spoken, index + 1)
        Row(Modifier.fillMaxWidth().together(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val from = if (index == 0) 0 else limits.edges[index - 1]
            Text("${index + 1}", Modifier.semantics { contentDescription = zone }, style = MaterialTheme.typography.titleMedium)
            Text(if (index == 0) "" else "$from+", Modifier.width(44.dp * letters()), Fold.Quiet, style = MaterialTheme.typography.bodySmall)
            Gauge(seconds / total.toFloat(), Modifier.weight(1f))
            Text(durationText(seconds), style = MaterialTheme.typography.bodySmall)
        }
    }
    Text(stringResource(R.string.zones_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
}
