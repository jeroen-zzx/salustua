package io.github.jeroenzzx.salustua

import kotlin.math.roundToInt

/** What can be said along the way. */
enum class Said(val title: Int) {
    DISTANCE(R.string.said_distance), SPLIT(R.string.said_split), PACE(R.string.average_pace), SPEED(R.string.average_speed),
    TIME(R.string.said_time), HEART(R.string.heart_rate)
}

/** What makes sense for a sport. Rowing only knows its distance afterwards. */
fun saidFor(sport: Sport) = when {
    sport == Sport.CYCLING -> Said.entries - Said.PACE
    sport.gps -> Said.entries
    sport == Sport.BIKE -> listOf(Said.DISTANCE, Said.SPEED, Said.TIME, Said.HEART)
    sport == Sport.ROWING -> listOf(Said.TIME, Said.HEART)
    else -> emptyList()
}

/** Every so many [metres], or else every so many [minutes]. */
data class Every(val metres: Int = 0, val minutes: Int = 0)

fun everyFor(sport: Sport): List<Every> {
    val times = listOf(Every(minutes = 1), Every(minutes = 5), Every(minutes = 10))
    return if (sport.gps) listOf(500, 1000, 2000, 5000).map { Every(it) } + times else times
}

data class Talk(val every: Every, val said: Set<Said>) {
    fun asText() = "${every.metres};${every.minutes};${said.joinToString(",")}"

    companion object {
        /** Without a choice, what was said before there was one. */
        fun from(text: String?, sport: Sport): Talk {
            val usual = when {
                sport == Sport.CYCLING -> Talk(Every(5000), setOf(Said.DISTANCE, Said.SPEED))
                sport.gps -> Talk(Every(1000), setOf(Said.DISTANCE, Said.SPLIT))
                else -> Talk(Every(minutes = 5), setOf(Said.TIME, Said.HEART))
            }
            val parts = text?.split(';') ?: return usual
            val every = Every(parts[0].toIntOrNull() ?: 0, parts.getOrNull(1)?.toIntOrNull() ?: 0)
            val names = parts.getOrNull(2).orEmpty().split(',')
            return Talk(every.takeIf { it in everyFor(sport) } ?: usual.every, saidFor(sport).filterTo(LinkedHashSet()) { it.name in names })
        }
    }
}

/** Knows when it is time to say something again. */
class Turns {
    private var every: Every? = null
    private var said = 0

    /** How many times [every] fits in what is behind, when that is one more than before. */
    fun due(every: Every, metres: Int, seconds: Long): Int? {
        val count = if (every.metres > 0) metres / every.metres else if (every.minutes > 0) (seconds / (every.minutes * 60)).toInt() else 0
        if (every != this.every) {
            // Chosen along the way: go on from here.
            val first = this.every == null
            this.every = every
            said = if (first) 0 else count
        }
        if (count <= said) return null
        said = count
        return count
    }
}

/** Seconds over the last [metres] before [until], in whole kilometres when it can be told, or else null. */
fun Workout.lastStretch(until: Int, metres: Int): Long? {
    if (track.size < 2) return null
    val covered = covered()

    /** Seconds after the start at which [far] was reached. */
    fun reached(far: Double): Double? {
        if (far <= 0) return 0.0
        val i = covered.indexOfFirst { it >= far }.takeIf { it > 0 } ?: return null
        val part = (far - covered[i - 1]) / (covered[i] - covered[i - 1])
        val before = movingUntil(track[i - 1].at)
        return (before + part * (movingUntil(track[i].at) - before)) / 1000
    }
    val end = reached(until.toDouble()) ?: return null
    return (end - (reached((until - metres).toDouble()) ?: return null)).toLong()
}

/** The heart rate to stay between, for whoever trains by that. 0 is no limit on that side. */
data class Guard(val on: Boolean = false, val low: Int = 0, val high: Int = 0) {
    fun asText() = "$on;$low;$high"

    /** 1 is over it, -1 under it. */
    fun side(beats: Int) = if (high in 1..<beats) 1 else if (beats < low) -1 else 0

    companion object {
        fun from(text: String?): Guard {
            val parts = text.orEmpty().split(';')
            fun beats(at: Int) = parts.getOrNull(at)?.toIntOrNull()?.takeIf { it in 40..230 } ?: 0
            return Guard(parts[0] == "true", beats(1), beats(2))
        }
    }
}

enum class Warning { TOO_HIGH, TOO_LOW, FINE }

/**
 * Warns when the heart rate stays outside a [Guard] for ten seconds, again every minute, and once when it is fine again.
 * The heart needs a few minutes to get going, so too low does not count before that.
 */
class HeartWatch {
    private var side = 0
    private var since = 0L
    private var warnedAt: Long? = null
    private var guard = Guard()

    fun reset() {
        side = 0
        since = 0
        warnedAt = null
    }

    fun feed(at: Long, beats: Int, moved: Long, guard: Guard): Warning? {
        if (guard != this.guard) {
            this.guard = guard
            reset()
        }
        var now = guard.side(beats)
        if (now < 0 && moved < WARMING_UP) now = 0
        if (now != side || since == 0L) {
            side = now
            since = at
        }
        if (at - since < 10_000) return null
        val warned = warnedAt
        if (side == 0) {
            warnedAt = null
            return if (warned != null) Warning.FINE else null
        }
        if (warned != null && at - warned < 60_000) return null
        warnedAt = at
        return if (side > 0) Warning.TOO_HIGH else Warning.TOO_LOW
    }

    companion object {
        const val WARMING_UP = 180_000L
    }
}

/** Round values from under [low] to over [high], at most five steps, for beside a chart. At least [least] between the ends. */
fun scale(low: Int, high: Int, least: Int = 1): List<Int> {
    val range = maxOf(high - low, least)
    var step = 1
    while (true) {
        for (base in listOf(1, 2, 5)) {
            val by = base * step
            val from = Math.floorDiv(low, by) * by
            val to = -Math.floorDiv(-maxOf(high, low + range), by) * by
            if ((to - from) / by <= 5) return (from..to step by).toList()
        }
        step *= 10
    }
}

fun tenths(value: Int): String = "%.1f".format(value / 10.0)

/** Metres per second as a pace: seconds for a kilometre. */
fun pace(metres: Int, seconds: Long): Int? = if (metres < 50) null else (seconds * 1000.0 / metres).roundToInt()
