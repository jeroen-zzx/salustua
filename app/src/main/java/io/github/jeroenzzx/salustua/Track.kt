package io.github.jeroenzzx.salustua

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on the way. [alt] in metres above the sea. */
data class Point(val at: Long, val lat: Double, val lon: Double, val alt: Double? = null)

data class Weather(val celsius: Double, val humidity: Int, val windKmh: Double)

/** A kilometre, or the part of one at the end. */
data class Split(val metres: Int, val seconds: Long)

fun metresBetween(a: Point, b: Point): Double {
    val lat = Math.toRadians(b.lat - a.lat)
    val lon = Math.toRadians(b.lon - a.lon)
    val h = sin(lat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(lon / 2).pow(2)
    return 2 * 6_371_008.8 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Metres covered at every point. What was moved during a pause does not count. */
fun Workout.covered(): DoubleArray {
    val result = DoubleArray(track.size)
    for (i in 1 until track.size) {
        val a = track[i - 1]
        val b = track[i]
        val paused = pauses.any { it.from < b.at && it.to > a.at }
        result[i] = result[i - 1] + if (paused) 0.0 else metresBetween(a, b)
    }
    return result
}

/** Milliseconds from the start to [at] without the pauses. */
fun Workout.movingUntil(at: Long) =
    at - start - pauses.sumOf { (minOf(it.to, at) - it.from).coerceAtLeast(0) }

fun Workout.splits(): List<Split> {
    if (track.size < 2) return emptyList()
    val covered = covered()
    val splits = mutableListOf<Split>()
    var from = 0.0
    for (i in 1 until track.size) {
        while (covered[i] >= (splits.size + 1) * 1000) {
            val part = ((splits.size + 1) * 1000 - covered[i - 1]) / (covered[i] - covered[i - 1])
            val before = movingUntil(track[i - 1].at)
            val now = before + part * (movingUntil(track[i].at) - before)
            splits += Split(1000, ((now - from) / 1000).toLong())
            from = now
        }
    }
    val rest = (covered.last() - splits.size * 1000).toInt()
    if (rest >= 10) splits += Split(rest, ((movingUntil(track.last().at) - from) / 1000).toLong())
    return splits
}

/** Metres gained. Changes under the threshold are noise; a barometer has far less of that than GPS. */
fun Workout.climb(): Int? {
    val heights = track.mapNotNull { it.alt }
    if (heights.size < 2) return null
    val threshold = if (barometer) 2.0 else 8.0
    var base = heights.first()
    var gained = 0.0
    heights.forEach {
        if (it - base >= threshold) {
            gained += it - base
            base = it
        } else if (it < base) {
            base = it
        }
    }
    return gained.toInt()
}

/** Seconds per kilometre over the last half minute, or null when standing still. */
fun Workout.paceNow(now: Long): Long? {
    val last = track.lastOrNull()?.takeIf { now - it.at < 12_000 } ?: return null
    val since = maxOf(last.at - 30_000, pauses.lastOrNull()?.to ?: 0)
    val recent = track.takeLast(60).filter { it.at >= since }
    val metres = recent.zipWithNext(::metresBetween).sum()
    if (metres < 20) return null
    return ((last.at - recent.first().at) / metres).toLong()
}

/** Drops places that are too vague, impossible to reach that fast, or no real movement. */
fun acceptable(last: Point?, new: Point, accuracy: Float, fastest: Double = 12.5): Boolean {
    if (accuracy > 25) return false
    if (last == null) return true
    val seconds = (new.at - last.at) / 1000.0
    val metres = metresBetween(last, new)
    return seconds > 0 && metres >= maxOf(5.0, accuracy / 2.0) && metres / seconds < fastest
}

/** Pauses after eight seconds without speed, from the moment that began, and goes on when moving again. */
class AutoPause {
    private var stillSince: Long? = null
    private var moving = 0
    private var paused = false
    val isPaused get() = paused

    /** The moment to pause from, or -1 to go on, or null for no change. */
    fun feed(at: Long, speed: Float): Long? {
        if (paused) {
            moving = if (speed > 1f) moving + 1 else 0
            if (moving < 2) return null
            reset()
            return -1
        }
        if (speed >= 0.5f) {
            stillSince = null
            return null
        }
        val since = stillSince ?: at.also { stillSince = it }
        if (at - since < 8_000) return null
        paused = true
        return since
    }

    fun reset() {
        stillSince = null
        moving = 0
        paused = false
    }
}
