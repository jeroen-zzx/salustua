package io.github.jeroenzzx.salustua

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.tan

/** Dark map: inverted, almost without colour, so the route stands out. */
private val Night = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -0.2f, -0.35f, -0.1f, 0f, 190f,
            -0.2f, -0.35f, -0.1f, 0f, 190f,
            -0.2f, -0.35f, -0.1f, 0f, 196f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/**
 * The route, over a map when that is switched on. With [follow] it stays on the last place at that zoom level, for during a
 * workout. What is outside [kept] is drawn dim. [shape] is the width against the height.
 */
@Composable
fun RouteMap(track: List<Point>, pauses: List<Pause>, follow: Int? = null, kept: LongRange? = null, shape: Float = 1.4f) {
    if (track.size < (if (follow == null) 2 else 1)) return
    val context = LocalContext.current
    var online by remember { mutableStateOf(context.app.settings.online) }
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val tiles = remember { mutableStateMapOf<Triple<Int, Int, Int>, Bitmap>() }

    // Floats are too coarse for places on a world, so everything is relative to the middle of the route.
    val north = track.maxOf { it.lat }
    val south = track.minOf { it.lat }
    val west = track.minOf { it.lon }
    val east = track.maxOf { it.lon }
    fun x(lon: Double) = (lon + 180) / 360
    fun y(lat: Double) = (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2
    val middleX = if (follow != null) x(track.last().lon) else (x(west) + x(east)) / 2
    val middleY = if (follow != null) y(track.last().lat) else (y(north) + y(south)) / 2
    val padding = 28 * density
    val side = 256 * density
    val zoom = follow ?: if (size == IntSize.Zero) 0 else floor(
        log2(
            minOf(
                (size.width - 2 * padding) / (x(east) - x(west)).coerceAtLeast(1e-7),
                (size.height - 2 * padding) / (y(south) - y(north)).coerceAtLeast(1e-7),
            ) / side,
        ),
    ).toInt().coerceIn(1, 17)
    // Between whole zoom levels the tiles are stretched, so the route always fills the space.
    val exact = if (follow != null) side * (1L shl follow).toDouble() else if (size == IntSize.Zero) 1.0 else minOf(
        (size.width - 2 * padding) / (x(east) - x(west)).coerceAtLeast(1e-7),
        (size.height - 2 * padding) / (y(south) - y(north)).coerceAtLeast(1e-7),
        side * (1L shl 18).toDouble(),
    )
    val world = maxOf(exact, side * (1L shl zoom).toDouble())
    val count = 1 shl zoom
    val left = middleX - size.width / 2 / world
    val top = middleY - size.height / 2 / world
    val columns = floor(left * count).toInt()..floor((left + size.width / world) * count).toInt()
    val rows = floor(top * count).toInt()..floor((top + size.height / world) * count).toInt()

    LaunchedEffect(online, size, zoom, columns, rows) {
        if (!online || size == IntSize.Zero) return@LaunchedEffect
        val folder = File(context.cacheDir, "tiles")
        val wanted = columns.flatMap { x -> rows.map { Triple(zoom, x, it) } }
            .filter { it.second in 0 until count && it.third in 0 until count }.take(40)
        // A long ride passes many of them, and only these are in sight.
        tiles.keys.retainAll(wanted.toSet())
        // Two at a time, as OpenStreetMap asks.
        wanted.filter { it !in tiles }.chunked(2).forEach { pair ->
            coroutineScope {
                pair.map { tile ->
                    async(Dispatchers.IO) {
                        try {
                            Online.tile(folder, tile.first, tile.second, tile.third)
                        } catch (_: Exception) {
                            null // The route shows without the map too.
                        }?.let { bitmap -> withContext(Dispatchers.Main) { tiles[tile] = bitmap } }
                    }
                }.awaitAll()
            }
        }
    }

    val label = stringResource(R.string.route)
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(shape).heightIn(max = 420.dp).clipToBounds()
            .onSizeChanged { size = it }.semantics { contentDescription = label },
    ) {
        if (size == IntSize.Zero) return@Canvas
        for (line in 1..5) {
            drawLine(Fold.Rim, Offset(this.size.width * line / 6, 0f), Offset(this.size.width * line / 6, this.size.height))
            drawLine(Fold.Rim, Offset(0f, this.size.height * line / 6), Offset(this.size.width, this.size.height * line / 6))
        }
        tiles.forEach { (tile, bitmap) ->
            if (tile.first != zoom) return@forEach
            fun edge(index: Int, from: Double) = ((index.toDouble() / count - from) * world).toInt()
            val from = IntOffset(edge(tile.second, left), edge(tile.third, top))
            val to = IntOffset(edge(tile.second + 1, left), edge(tile.third + 1, top))
            drawImage(
                bitmap.asImageBitmap(), dstOffset = from, dstSize = IntSize(to.x - from.x, to.y - from.y),
                colorFilter = Night,
            )
        }
        fun spot(point: Point) = Offset(((x(point.lon) - left) * world).toFloat(), ((y(point.lat) - top) * world).toFloat())
        val path = Path()
        val dropped = Path()
        track.forEachIndexed { index, point ->
            val at = spot(point)
            val before = track.getOrNull(index - 1)
            if (kept != null && before != null && (before.at < kept.first || point.at > kept.last)) {
                val from = spot(before)
                dropped.moveTo(from.x, from.y)
                dropped.lineTo(at.x, at.y)
                path.moveTo(at.x, at.y)
            } else if (before == null || pauses.any { it.from < point.at && it.to > before.at }) path.moveTo(at.x, at.y)
            else path.lineTo(at.x, at.y)
        }
        drawPath(dropped, Fold.Quiet.copy(alpha = 0.5f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, Fold.Bronze, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val shown = if (kept == null) track else track.filter { it.at in kept }.ifEmpty { track }
        listOf(shown.first() to 1f, shown.last() to if (follow != null) 1.6f else 1f).forEach { (point, scale) ->
            drawCircle(Fold.Obsidian, 6.dp.toPx() * scale, spot(point))
            drawCircle(Fold.Sand, 4.dp.toPx() * scale, spot(point))
        }
    }
    if (online) {
        Text("© OpenStreetMap", style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
        return
    }
    var ask by remember { mutableStateOf(false) }
    if (ask) Text(stringResource(R.string.online_note), color = Fold.Quiet)
    QuietButton(stringResource(if (ask) R.string.map_on else R.string.map_show), {
        if (ask) {
            context.app.settings.online = true
            online = true
        } else {
            ask = true
        }
    })
}

/** Where one is, during a workout outside. */
@Composable
fun LiveMap(workout: Workout, first: Boolean, onFirst: (Boolean) -> Unit) {
    val settings = LocalContext.current.app.settings
    var shown by remember { mutableStateOf(settings.liveMap) }
    if (workout.track.isEmpty()) return
    var zoom by rememberSaveable { mutableIntStateOf(16) }
    var whole by rememberSaveable { mutableStateOf(false) }
    Panel(stringResource(R.string.route)) {
        if (shown) {
            RouteMap(workout.track, workout.pauses, zoom.takeIf { !whole || workout.track.size < 2 }, shape = if (isWide()) 2.3f else 1.4f)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (shown) {
                if (!whole) {
                    SmallKey("−", stringResource(R.string.zoom_out)) { zoom = (zoom - 1).coerceAtLeast(11) }
                    SmallKey("+", stringResource(R.string.zoom_in)) { zoom = (zoom + 1).coerceAtMost(18) }
                }
                QuietButton(stringResource(if (whole) R.string.map_follow else R.string.map_whole), { whole = !whole })
                QuietButton(stringResource(if (first) R.string.map_below else R.string.map_above), { onFirst(!first) })
            }
            QuietButton(stringResource(if (shown) R.string.map_hide else R.string.map_unhide), {
                shown = !shown
                settings.liveMap = shown
            })
        }
    }
}
