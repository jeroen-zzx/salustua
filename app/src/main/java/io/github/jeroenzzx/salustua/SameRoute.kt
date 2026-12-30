package io.github.jeroenzzx.salustua

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** The same route on another day: how long the shared stretch of [metres] took in [workout]. */
data class Again(val workout: Workout, val seconds: Long, val metres: Int)

/** A route with the distance and the moving time at each point. */
private class Way(val workout: Workout) {
    val track = workout.track
    val covered = workout.covered()
    val total get() = covered.last()
    private val moved = LongArray(track.size) { workout.movingUntil(track[it].at) }

    fun place(far: Double): Point {
        val i = covered.indexOfFirst { it >= far }.coerceAtLeast(1)
        val length = covered[i] - covered[i - 1]
        val part = if (length > 0) (far - covered[i - 1]) / length else 0.0
        val a = track[i - 1]
        val b = track[i]
        return Point(a.at, a.lat + part * (b.lat - a.lat), a.lon + part * (b.lon - a.lon))
    }

    /** How many metres the route passes from [point], and the moving time in milliseconds there, around the distance [about]. */
    fun passes(point: Point, about: Double, margin: Double): Pair<Double, Long>? {
        val east = 111_195 * cos(Math.toRadians(point.lat))
        var best: Pair<Double, Long>? = null
        for (i in 1 until track.size) {
            if (covered[i] < about - margin || covered[i - 1] > about + margin) continue
            // On a scale this small the earth is flat.
            val ax = (track[i - 1].lon - point.lon) * east
            val ay = (track[i - 1].lat - point.lat) * 111_195
            val dx = (track[i].lon - point.lon) * east - ax
            val dy = (track[i].lat - point.lat) * 111_195 - ay
            val square = dx * dx + dy * dy
            val part = if (square > 0) (-(ax * dx + ay * dy) / square).coerceIn(0.0, 1.0) else 0.0
            val off = hypot(ax + part * dx, ay + part * dy)
            if (best == null || off < best.first) best = off to moved[i - 1] + (part * (moved[i] - moved[i - 1])).toLong()
        }
        return best
    }
}

/**
 * This workout and the others along the same route in the same direction, the newest first. The first and last stretch do
 * not count: nobody starts and stops on exactly the same spot. Empty when there are no others.
 */
fun Workout.again(all: List<Workout>): List<Again> {
    if (!sport.gps || track.size < 2) return emptyList()
    val mine = Way(this)
    if (mine.total < 1_000) return emptyList()
    val gates = List(SAMPLES) { ENDS + it * (mine.total - 2 * ENDS) / (SAMPLES - 1) }
    val places = gates.map(mine::place)
    fun over(way: Way): Again? {
        if (way.track.size < 2 || way.total / mine.total !in 0.85..1.15) return null
        val found = gates.indices.map {
            way.passes(places[it], gates[it] * way.total / mine.total, ENDS + 0.05 * way.total) ?: return null
        }
        if (found.first().first > NEAR || found.last().first > NEAR || found.count { it.first <= NEAR } < 0.9 * SAMPLES) return null
        val seconds = (found.last().second - found.first().second) / 1000
        return Again(way.workout, seconds, (mine.total - 2 * ENDS).toInt()).takeIf { seconds > 0 }
    }
    val others = all.filter { other ->
        other.id != id && other.sport == sport && other.track.size > 1 &&
            // Looked at first, since it is quick and rules out nearly everything.
            abs(other.track.first().lat - track.first().lat) < 0.005 && metresBetween(other.track.first(), track.first()) < 300
    }.mapNotNull { over(Way(it)) }
    if (others.isEmpty()) return emptyList()
    return (others + (over(mine) ?: return emptyList())).sortedByDescending { it.workout.start }
}

private const val SAMPLES = 25
private const val ENDS = 150.0

/** Two sides of a street, and the error of two phones. */
private const val NEAR = 40.0
