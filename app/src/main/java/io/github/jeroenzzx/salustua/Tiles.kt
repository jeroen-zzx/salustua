package io.github.jeroenzzx.salustua

/** Everything that can be shown while recording. */
enum class Meter {
    TIME, DISTANCE, SPEED, AVERAGE_SPEED, PACE, AVERAGE_PACE, HEART, AVERAGE_HEART, MAX_HEART, ZONE, CADENCE, TURNS, POWER,
    KCAL, OXYGEN, STEPS, ALTITUDE, CLIMB, PHASE, CLOCK, STROKE_RATE, STROKES,
}

/** How many columns and rows a tile takes. On a narrower board it takes what there is. */
enum class TileSize(val columns: Int, val rows: Int) { SMALL(1, 1), WIDE(2, 1), LARGE(2, 2), FULL(4, 2) }

data class Tile(val meter: Meter, val size: TileSize)

data class Cell(val column: Int, val row: Int, val columns: Int, val rows: Int)

/** Gives every tile the first free place, reading like a book, so a small one can fill a gap further up. */
fun pack(tiles: List<Tile>, columns: Int): List<Cell> {
    val taken = HashSet<Pair<Int, Int>>()
    return tiles.map { tile ->
        val width = minOf(tile.size.columns, columns)
        val height = tile.size.rows
        val spot = generateSequence(0) { it + 1 }.first { at ->
            val column = at % columns
            column + width <= columns && (0 until width).all { x ->
                (0 until height).all { y -> (column + x to at / columns + y) !in taken }
            }
        }
        val cell = Cell(spot % columns, spot / columns, width, height)
        for (x in 0 until width) for (y in 0 until height) taken += cell.column + x to cell.row + y
        cell
    }
}

fun List<Tile>.asText() = joinToString(",") { "${it.meter}:${it.size}" }

/** Skips what this version does not know. */
fun tilesFrom(text: String): List<Tile> = text.split(',').mapNotNull { part ->
    val (meter, size) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
    Tile(
        Meter.entries.find { it.name == meter } ?: return@mapNotNull null,
        TileSize.entries.find { it.name == size } ?: return@mapNotNull null,
    )
}.distinctBy { it.meter }

fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    if (from == to || from !in indices) this else toMutableList().apply { add(to.coerceIn(0, size - 1), removeAt(from)) }

/** Four for the small window: the first ones of the cover screen, with the phase in the last place once there is one. */
fun List<Tile>.small(phase: Boolean): List<Meter> {
    val first = map { it.meter }.filter { it != Meter.PHASE }
    return if (phase) first.take(3) + Meter.PHASE else map { it.meter }.take(4)
}

/** What makes sense for a sport. */
fun metersFor(sport: Sport): List<Meter> = Meter.entries.filter {
    when (it) {
        Meter.DISTANCE -> sport.gps || sport == Sport.BIKE || sport == Sport.ROWING
        Meter.SPEED, Meter.AVERAGE_SPEED -> sport.gps || sport == Sport.BIKE
        Meter.PACE, Meter.AVERAGE_PACE -> sport == Sport.RUNNING || sport == Sport.WALKING
        Meter.CADENCE, Meter.TURNS -> sport == Sport.BIKE || sport == Sport.CYCLING
        Meter.POWER -> sport == Sport.BIKE || sport == Sport.CYCLING || sport == Sport.ROWING
        Meter.STROKE_RATE, Meter.STROKES -> sport == Sport.ROWING
        Meter.ALTITUDE, Meter.CLIMB -> sport.gps
        Meter.PHASE -> sport.phases
        else -> true
    }
}

/** What someone starts with: the main things on the cover screen, and everything on the big one. */
fun usualTiles(sport: Sport, wide: Boolean): List<Tile> {
    val main = when (sport) {
        Sport.BIKE -> listOf(Meter.TIME, Meter.HEART, Meter.CADENCE, Meter.SPEED, Meter.DISTANCE, Meter.POWER, Meter.OXYGEN)
        Sport.RUNNING, Sport.WALKING -> listOf(Meter.TIME, Meter.DISTANCE, Meter.PACE, Meter.HEART, Meter.AVERAGE_PACE)
        Sport.CYCLING -> listOf(Meter.TIME, Meter.DISTANCE, Meter.SPEED, Meter.HEART, Meter.AVERAGE_SPEED)
        Sport.ROWING -> listOf(Meter.TIME, Meter.STROKE_RATE, Meter.STROKES, Meter.HEART, Meter.DISTANCE, Meter.POWER, Meter.KCAL)
        else -> listOf(Meter.TIME, Meter.HEART, Meter.ZONE, Meter.KCAL, Meter.OXYGEN)
    }
    if (!wide) return main.mapIndexed { index, meter -> Tile(meter, if (index == 0) TileSize.WIDE else TileSize.SMALL) }
    val large = listOf(Meter.HEART) + when (sport) {
        Sport.BIKE -> listOf(Meter.CADENCE)
        Sport.RUNNING, Sport.WALKING -> listOf(Meter.PACE)
        Sport.CYCLING -> listOf(Meter.SPEED)
        Sport.ROWING -> listOf(Meter.STROKE_RATE)
        else -> listOf(Meter.TIME)
    }
    return large.map { Tile(it, TileSize.LARGE) } +
        (main + metersFor(sport)).distinct().filter { it !in large }.map { Tile(it, TileSize.SMALL) }
}
