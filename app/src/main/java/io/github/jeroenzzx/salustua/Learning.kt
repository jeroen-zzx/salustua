package io.github.jeroenzzx.salustua

import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the owner set for a sport. Without [low] and [high] the limits start from the highest heart rate. */
data class Heart(
    val low: Int? = null,
    val high: Int? = null,
    /** Let workouts move the limits. */
    val learn: Boolean = true,
    /** Workouts from before the limits were set by hand no longer count. */
    val since: Long = 0,
) {
    fun asText() = "${low ?: ""};${high ?: ""};$learn;$since"

    companion object {
        fun from(text: String?): Heart {
            val parts = text.orEmpty().split(';')
            fun beats(at: Int) = parts.getOrNull(at)?.toIntOrNull()?.takeIf { it in 60..230 }
            return Heart(beats(0), beats(1), parts.getOrNull(2) != "false", parts.getOrNull(3)?.toLongOrNull() ?: 0)
        }
    }
}

/**
 * What a stretch of a workout says about someone: it was [effort] at [beats] per minute. When it only [heldSteady], it
 * cannot have been hard, but that does not say how easy it was.
 */
data class Lesson(val effort: Effort, val beats: Int, val minutes: Double, val heldSteady: Boolean = false)

/** The highest value that [readings] never went below for [millis], without gaps of more than ten seconds. */
fun heldFor(readings: List<Reading>, millis: Long): Int? {
    var best: Int? = null
    var from = 0
    // Values that can still be the lowest of the stretch, from low to high.
    val low = ArrayDeque<Reading>()
    readings.forEachIndexed { index, reading ->
        if (index > 0 && reading.at - readings[index - 1].at > 10_000) {
            from = index
            low.clear()
        }
        while (low.isNotEmpty() && low.last().value >= reading.value) low.removeLast()
        low += reading
        while (from < index && reading.at - readings[from + 1].at >= millis) from++
        while (low.first().at < readings[from].at) low.removeFirst()
        if (reading.at - readings[from].at >= millis) best = maxOf(best ?: 0, low.first().value)
    }
    return best
}

/** Phases that were chosen by hand say most. Without those it is how the whole workout felt. */
fun Workout.findLessons(): List<Lesson> {
    val chosen = parts().filter { !it.guessed && it.seconds >= 60 }.mapNotNull { part ->
        val effort = when (part.effort) {
            Effort.EASY, Effort.STEADY, Effort.FAST -> part.effort
            Effort.SPRINT -> Effort.FAST
            else -> return@mapNotNull null
        }
        // The heart takes a while to follow.
        val beats = heartRate.filter { it.at >= part.from + 30_000 && it.at < part.to }.takeIf { it.size >= 5 }?.median()
        beats?.let { Lesson(effort, it, part.seconds / 60.0) }
    }
    if (chosen.isNotEmpty()) return chosen
    val settled = heartRate.filter { it.at >= start + 5 * 60_000 }
    if (seconds < 10 * 60 || settled.size < 20) return emptyList()
    val whole = felt?.let {
        val effort = listOf(Effort.EASY, Effort.STEADY, Effort.FAST, Effort.FAST)[it - 1]
        // Intervals are hard because of the hard parts, and when all of it was easy, so was the highest part.
        Lesson(effort, settled.level(if (effort == Effort.STEADY) 0.5 else 0.85)!!, seconds / 60.0)
    }
    return listOfNotNull(whole ?: steady(settled))
}

/**
 * Half an hour or more outside at an even pace, without the heart having to work harder for it in the second half. Someone
 * who tires sees the heart rate climb.
 */
private fun Workout.steady(settled: List<Reading>): Lesson? {
    if (track.size < 100 || seconds < 30 * 60 || pauses.sumOf { it.to - it.from } > 120_000) return null
    val course = Course(this)
    val from = settled.first().at
    val middle = from + (end - from) / 2
    val (before, after) = settled.partition { it.at < middle }
    if (before.size < 20 || after.size < 20) return null
    val first = course.until(middle) - course.until(from)
    val second = course.until(end) - course.until(middle)
    if (first < 500 || second / first !in 0.9..1.1) return null
    val drift = 1 - (second / after.average()!!) / (first / before.average()!!)
    return if (drift < 0.05) Lesson(Effort.STEADY, settled.median()!!, seconds / 60.0, heldSteady = true) else null
}

/** The highest heart rate, raised when two workouts of the last year went over it. One could be a mistake of the sensor. */
fun highest(profile: Profile, workouts: List<Workout>, now: Long): Int? {
    val year = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).year
    val known = profile.highestHeartRate(year) ?: return null
    val seen = workouts.filter { now - it.start < 365 * DAY }.mapNotNull { it.peak }.filter { it <= 225 }.sortedDescending()
    return maxOf(known, seen.getOrNull(1) ?: 0)
}

/**
 * The limits for a [sport]. They start at a share of the highest heart rate, or where they were set by hand, and move to
 * where the workouts say they are: half an hour that disagrees moves them some ten beats, and what is older counts less.
 */
fun limits(sport: Sport, workouts: List<Workout>, highest: Int, heart: Heart, now: Long): Limits {
    val low = heart.low ?: (0.75 * highest).roundToInt()
    val high = maxOf(heart.high ?: (0.88 * highest).roundToInt(), low + 1)
    if (!heart.learn) return Limits(low, high, highest)
    val taught = workouts.filter { it.sport == sport && it.start >= heart.since && now - it.start in 0..180 * DAY && it.lessons.isNotEmpty() }
    val lessons = taught.flatMap { workout ->
        val fades = 0.5.pow((now - workout.start) / DAY / 45.0)
        workout.lessons.map { it to it.minutes.coerceAtMost(30.0) * fades }
    }

    /** The limit that agrees best with the lessons without going further from [usual] than they are worth. */
    fun fit(usual: Int, used: List<Pair<Lesson, Double>>, isBelow: (Lesson) -> Boolean) =
        (60..highest).minBy { limit ->
            1.5 * (limit - usual) * (limit - usual) + used.sumOf { (lesson, weight) ->
                weight * maxOf(0, if (isBelow(lesson)) lesson.beats - limit + 1 else limit - lesson.beats)
            }
        }

    val newLow = fit(low, lessons.filter { !it.first.heldSteady }) { it.effort == Effort.EASY }
    val newHigh = fit(high, lessons) { it.effort != Effort.FAST }
    // Whoever takes it easy at a high heart rate has little room left above it, but always some.
    val top = maxOf(newHigh, newLow + 8).coerceAtMost(highest - 3)
    return Limits(newLow.coerceAtMost(top - 5), top, highest, taught.size)
}

const val DAY = 24 * 60 * 60 * 1000L
