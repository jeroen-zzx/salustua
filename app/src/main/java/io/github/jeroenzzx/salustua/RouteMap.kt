package io.github.jeroenzzx.salustua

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

/** The route, over a map when that is switched on. */
@Composable
fun RouteMap(track: List<Point>, pauses: List<Pause>) {
    if (track.size < 2) return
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
    val middleX = (x(west) + x(east)) / 2
    val middleY = (y(north) + y(south)) / 2
    val padding = 28 * density
    val side = 256 * density
    val zoom = if (size == IntSize.Zero) 0 else floor(
        log2(
            minOf(
                (size.width - 2 * padding) / (x(east) - x(west)).coerceAtLeast(1e-7),
                (size.height - 2 * padding) / (y(south) - y(north)).coerceAtLeast(1e-7),
            ) / side,
        ),
    ).toInt().coerceIn(1, 17)
    // Between whole zoom levels the tiles are stretched, so the route always fills the space.
    val exact = if (size == IntSize.Zero) 1.0 else minOf(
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

    LaunchedEffect(online, size, zoom) {
        if (!online || size == IntSize.Zero) return@LaunchedEffect
        val folder = File(context.cacheDir, "tiles")
        val wanted = columns.flatMap { x -> rows.map { Triple(zoom, x, it) } }
            .filter { it.second in 0 until count && it.third in 0 until count }.take(40)
        // Two at a time, as OpenStreetMap asks.
        wanted.chunked(2).forEach { pair ->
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
        Modifier.fillMaxWidth().aspectRatio(1.4f).heightIn(max = 420.dp).clipToBounds()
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
        track.forEachIndexed { index, point ->
            val at = spot(point)
            val before = track.getOrNull(index - 1)
            if (before == null || pauses.any { it.from < point.at && it.to > before.at }) path.moveTo(at.x, at.y)
            else path.lineTo(at.x, at.y)
        }
        drawPath(path, Fold.Bronze, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Fold.Obsidian, 6.dp.toPx(), spot(track.first()))
        drawCircle(Fold.Sand, 4.dp.toPx(), spot(track.first()))
        drawCircle(Fold.Obsidian, 6.dp.toPx(), spot(track.last()))
        drawCircle(Fold.Sand, 4.dp.toPx(), spot(track.last()))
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
