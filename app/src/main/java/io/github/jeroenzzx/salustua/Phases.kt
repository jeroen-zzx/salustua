package io.github.jeroenzzx.salustua

import kotlin.math.roundToInt

/**
 * How hard it goes: [EASY] with a low heart rate, [STEADY] in the middle and [FAST] with a high one. [SPRINT] and
 * [RECOVERY] only come from older workouts.
 */
enum class Effort {
    WARMUP, EASY, STEADY, FAST, SPRINT, RECOVERY, COOLDOWN;

    companion object {
        val KEYS = listOf(WARMUP, EASY, STEADY, FAST, COOLDOWN)
    }
}

/**
 * The start of a segment. [effort] is null for one without a name, and [guessed] when it was not chosen by hand but came from
 * the heart rate or a plan.
 */
data class Mark(val at: Long, val effort: Effort?, val guessed: Boolean = false)

/** A segment: the stretch between two marks. [effort] is null for one without a name. */
data class Part(
    val effort: Effort?,
    val from: Long,
    val to: Long,
    val seconds: Long,
    val metres: Int?,
    val heartRate: Int?,
    val guessed: Boolean = false,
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
        marks.forEach { add(it.at to it) }
    }
    return edges.mapIndexedNotNull { index, (from, mark) ->
        val to = edges.getOrNull(index + 1)?.first ?: end
        val seconds = (movingUntil(to) - movingUntil(from)) / 1000
        if (seconds < 1) return@mapIndexedNotNull null
        Part(
            mark?.effort, from, to, seconds,
            if (course.known) (course.until(to) - course.until(from)).toInt() else null,
            heartRate.filter { it.at in from until to }.average(), mark?.guessed == true,
        )
    }
}

/**
 * A segment of this kind, unless this is what it was already. Tapping twice within three seconds counts as a correction, and
 * shortly after a segment without a name began, this names it. Choosing by hand what was [guessed] before confirms it.
 */
fun Workout.marked(at: Long, effort: Effort, guessed: Boolean = false): Workout {
    val last = marks.lastOrNull()
    if (last?.effort == effort) {
        return if (last.guessed && !guessed) copy(marks = marks.dropLast(1) + last.copy(guessed = false)) else this
    }
    if (last != null && last.effort == null && at - last.at < 15_000) {
        return copy(marks = marks.dropLast(1) + Mark(last.at, effort, guessed))
    }
    val kept = if (last != null && at - last.at < 3_000) marks.dropLast(1) else marks
    return copy(marks = if (kept.lastOrNull()?.effort == effort) kept else kept + Mark(at, effort, guessed))
}

/** A new segment, also when it is of the same kind. A key that bounces does not count twice. */
fun Workout.segmented(at: Long, effort: Effort? = null, guessed: Boolean = false): Workout {
    val bounced = marks.lastOrNull()?.let { at - it.at < 700 } == true
    return copy(marks = (if (bounced) marks.dropLast(1) else marks) + Mark(at, effort, guessed))
}

/** The same workout with [effort] for the part that starts at [from]. */
fun Workout.withEffort(from: Long, effort: Effort): Workout =
    copy(marks = (marks.filter { it.at != from } + Mark(from, effort)).sortedBy { it.at })

/** What the heart rate of the last forty seconds suggests, or null when that is what it is already or not clear. */
fun Workout.suggestion(at: Long, limits: Limits): Effort? {
    val recent = heartRate.takeLast(120).filter { it.at > at - 40_000 }
    if (recent.size < 5 || recent.last().at - recent.first().at < 25_000) return null
    val (effort, count) = recent.groupingBy { limits.effort(it.value) }.eachCount().maxBy { it.value }
    if (count < 0.8 * recent.size) return null
    val now = marks.lastOrNull()
    // Whoever keeps segments by hand is not to be interrupted.
    if (now != null && now.effort == null) return null
    return when (now?.effort) {
        effort, Effort.COOLDOWN -> null
        // Both are easy.
        Effort.WARMUP, Effort.RECOVERY -> effort.takeIf { it != Effort.EASY }
        Effort.SPRINT -> effort.takeIf { it != Effort.FAST }
        else -> effort
    }
}

/** Phases as the heart rate tells them afterwards, none shorter than a minute. */
fun Workout.suggestedMarks(limits: Limits): List<Mark> {
    val blocks = heartRate.groupBy { (it.at - start) / 30_000 }.toSortedMap()
        .map { (block, readings) -> start + block * 30_000 to limits.effort(readings.median()!!) }
    if (blocks.size < 4) return emptyList()
    val runs = mutableListOf<Mark>()
    blocks.forEachIndexed { index, (at, effort) ->
        val lasts = blocks.getOrNull(index + 1)?.second == effort
        if (runs.isEmpty()) runs += Mark(start, effort, true)
        else if (runs.last().effort != effort && lasts) runs += Mark(at, effort, true)
    }
    if (runs.size > 1 && runs.first().effort == Effort.EASY && runs[1].at - start <= 20 * 60_000) {
        runs[0] = runs[0].copy(effort = Effort.WARMUP)
    }
    if (runs.size > 1 && runs.last().effort == Effort.EASY) runs[runs.lastIndex] = runs.last().copy(effort = Effort.COOLDOWN)
    return runs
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
