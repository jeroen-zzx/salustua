package io.github.jeroenzzx.salustua

import kotlin.math.roundToInt

/** How hard it goes, as marked by hand during a workout. */
enum class Effort { WARMUP, EASY, STEADY, FAST, SPRINT, RECOVERY }

data class Mark(val at: Long, val effort: Effort)

/** A stretch between two marks. [effort] is null for what came before the first one. */
data class Part(
    val effort: Effort?,
    val from: Long,
    val to: Long,
    val seconds: Long,
    val metres: Int?,
    val heartRate: Int?,
)

/** Metres covered over time, from the route or else from the speed of an exercise bike. */
class Course(workout: Workout) {
    private val times: LongArray
    private val metres: DoubleArray

    init {
        if (workout.track.size > 1) {
            times = LongArray(workout.track.size) { workout.track[it].at }
            metres = workout.covered()
        } else {
            val speed = workout.speed
            times = LongArray(speed.size) { speed[it].at }
            metres = DoubleArray(speed.size)
            for (i in 1 until speed.size) {
                // A silent sensor says nothing about the time in between, so that counts for five seconds at most.
                val seconds = minOf(speed[i].at - speed[i - 1].at, 5_000) / 1000.0
                val paused = workout.pauses.any { it.from < speed[i].at && it.to > speed[i - 1].at }
                metres[i] = metres[i - 1] + if (paused) 0.0 else speed[i - 1].value / 36.0 * seconds
            }
        }
    }

    val known get() = times.size > 1
    val total get() = metres.lastOrNull() ?: 0.0

    fun until(at: Long): Double {
        val found = times.binarySearch(at)
        if (found >= 0) return metres[found]
        val next = -found - 1
        if (next == 0) return 0.0
        if (next == times.size) return total
        val part = (at - times[next - 1]).toDouble() / (times[next] - times[next - 1])
        return metres[next - 1] + part * (metres[next] - metres[next - 1])
    }
}

fun Workout.parts(): List<Part> {
    if (marks.isEmpty()) return emptyList()
    val course = Course(this)
    val edges = buildList {
        if (marks.first().at > start) add(start to null)
        marks.forEach { add(it.at to it.effort) }
    }
    return edges.mapIndexedNotNull { index, (from, effort) ->
        val to = edges.getOrNull(index + 1)?.first ?: end
        val seconds = (movingUntil(to) - movingUntil(from)) / 1000
        if (seconds < 1) return@mapIndexedNotNull null
        Part(
            effort, from, to, seconds,
            if (course.known) (course.until(to) - course.until(from)).toInt() else null,
            heartRate.filter { it.at in from until to }.average(),
        )
    }
}

/** A mark, unless this is what it was already. Tapping twice within three seconds counts as a correction. */
fun Workout.marked(at: Long, effort: Effort): Workout {
    val last = marks.lastOrNull()
    if (last?.effort == effort) return this
    val kept = if (last != null && at - last.at < 3_000) marks.dropLast(1) else marks
    return copy(marks = if (kept.lastOrNull()?.effort == effort) kept else kept + Mark(at, effort))
}

/** Turns of the pedals, added up from the cadence. */
fun Workout.turns(): Int? {
    if (cadence.isEmpty()) return null
    var turns = 0.0
    for (i in 1 until cadence.size) {
        val seconds = minOf(cadence[i].at - cadence[i - 1].at, 5_000) / 1000.0
        if (pauses.none { it.from < cadence[i].at && it.to > cadence[i - 1].at }) turns += cadence[i - 1].value / 60.0 * seconds
    }
    return turns.roundToInt()
}
