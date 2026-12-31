package io.github.jeroenzzx.salustua

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The shortest time in milliseconds over any stretch of [metres] on the route, without pauses. */
fun Workout.fastest(metres: Int): Long? {
    val covered = covered()
    if (covered.isEmpty() || covered.last() < metres) return null
    val moved = LongArray(track.size) { movingUntil(track[it].at) }
    var best = Long.MAX_VALUE
    var from = 0
    for (to in track.indices) {
        while (from + 1 < to && covered[to] - covered[from + 1] >= metres) from++
        val length = covered[to] - covered[from]
        if (length >= metres) best = minOf(best, ((moved[to] - moved[from]) * metres / length).toLong())
    }
    // Faster than anyone goes, so a jump of the GPS.
    val possible = metres * 1000L / (if (sport == Sport.CYCLING) 25 else 11)
    return best.takeIf { it in possible until Long.MAX_VALUE }
}

enum class Feat { TIME_OVER, LONGEST, LASTED, SPEED, WATTS, LIFTED, REPS }

/** The best of a kind and the [workout] it comes from. [metres] and [exercise] tell which kind of that kind. */
data class Best(val feat: Feat, val value: Double, val workout: Workout, val metres: Int = 0, val exercise: String = "")

private val Sport.stretches
    get() = when (this) {
        Sport.RUNNING, Sport.WALKING -> listOf(1_000, 5_000, 10_000, 21_097, 42_195)
        Sport.CYCLING -> listOf(5_000, 10_000, 20_000, 40_000, 100_000)
        else -> emptyList()
    }

/** The records of one sport. Takes a while with many routes. */
fun bests(workouts: List<Workout>, sport: Sport): List<Best> {
    val mine = workouts.filter { it.sport == sport }
    fun most(feat: Feat, value: (Workout) -> Double?) =
        mine.mapNotNull { workout -> value(workout)?.takeIf { it > 0 }?.let { Best(feat, it, workout) } }.maxByOrNull { it.value }
    return sport.stretches.mapNotNull { metres ->
        mine.mapNotNull { workout -> workout.fastest(metres)?.let { Best(Feat.TIME_OVER, it / 1000.0, workout, metres) } }.minByOrNull { it.value }
    } + listOfNotNull(
        most(Feat.LONGEST) { it.metres?.toDouble() },
        most(Feat.LASTED) { it.seconds.toDouble() },
        // Short ones would win too easily.
        if (sport == Sport.BIKE || sport == Sport.CYCLING) {
            most(Feat.SPEED) { workout -> workout.metres?.takeIf { workout.seconds >= 1_200 }?.let { it * 3.6 / workout.seconds } }
        } else {
            null
        },
        most(Feat.WATTS) { workout -> workout.rowing?.watts?.toDouble()?.takeIf { workout.seconds >= 300 } },
    ) + mine.flatMap { workout -> workout.sets.filter { !it.warmup }.map { workout to it } }.groupBy { it.second.exercise }.mapNotNull { (exercise, all) ->
        all.mapNotNull { (workout, set) -> set.oneTime()?.let { Best(Feat.LIFTED, it, workout, exercise = exercise) } }.maxByOrNull { it.value }
    }.sortedBy { it.exercise } + mine.flatMap { workout -> workout.sets.filter { !it.warmup && it.kg == 0.0 }.map { workout to it } }
        // The same exercise may have gone by another name.
        .groupBy { Move.of(it.second.exercise)?.name ?: it.second.exercise }.values
        .map { all -> all.maxBy { it.second.reps }.let { (workout, set) -> Best(Feat.REPS, set.reps.toDouble(), workout, exercise = set.exercise) } }
        .sortedBy { it.exercise }
}

/**
 * How much further one gets per heartbeat than in the four weeks before, in percents. Null without three workouts on
 * both sides.
 */
fun furtherPerBeat(workouts: List<Workout>, sport: Sport, today: LocalDate): Int? {
    fun average(ago: LongRange) = workouts.filter { it.sport == sport && ChronoUnit.DAYS.between(it.day(), today) in ago }
        .mapNotNull { workout ->
            val beats = workout.heartRate.average() ?: return@mapNotNull null
            workout.metres?.takeIf { it > 500 && workout.seconds > 300 }?.let { it / (beats * workout.seconds / 60.0) }
        }.takeIf { it.size >= 3 }?.average()

    val now = average(0L..27L) ?: return null
    val before = average(28L..55L) ?: return null
    return ((now / before - 1) * 100).toInt()
}
