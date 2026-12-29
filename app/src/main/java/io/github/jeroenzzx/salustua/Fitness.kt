package io.github.jeroenzzx.salustua

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

const val ZONES = 5

/** The highest heart rate to reckon with: as entered, or else 220 minus age. Null without either. */
fun Profile.highestHeartRate(year: Int): Int? = maxHeartRate ?: birthYear?.let { 220 - (year - it) }

/** From 1, below 60% of the highest heart rate, to 5, above 90%. */
fun zone(heartRate: Int, highest: Int): Int = when {
    heartRate < 0.6 * highest -> 1
    heartRate < 0.7 * highest -> 2
    heartRate < 0.8 * highest -> 3
    heartRate < 0.9 * highest -> 4
    else -> 5
}

/** Seconds spent in each zone. A reading counts until the next one, but no longer than ten seconds. */
fun Workout.zones(highest: Int): LongArray {
    val millis = LongArray(ZONES)
    heartRate.forEachIndexed { index, reading ->
        val next = heartRate.getOrNull(index + 1)?.at ?: end
        millis[zone(reading.value, highest) - 1] += (next - reading.at).coerceIn(0, 10_000)
    }
    return LongArray(ZONES) { millis[it] / 1000 }
}

/**
 * How much a workout asked, after Edwards: minutes times zone. What was not measured counts as zone 2, so a workout
 * without heart rate still weighs something.
 */
fun Workout.load(highest: Int?): Int {
    val zones = if (highest == null) LongArray(ZONES) else zones(highest)
    val rest = (seconds - zones.sum()).coerceAtLeast(0)
    return ((zones.withIndex().sumOf { (index, value) -> (index + 1) * value } + 2 * rest) / 60.0).roundToInt()
}

private fun Workout.day() = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()

data class Week(val monday: LocalDate, val workouts: Int, val minutes: Int, val load: Int)

/** The last [count] weeks, from Monday, this one last. */
fun weeks(workouts: List<Workout>, today: LocalDate, count: Int, highest: Int?): List<Week> {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val perWeek = workouts.groupBy { it.day().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    return (count - 1 downTo 0).map { back ->
        val week = monday.minusWeeks(back.toLong())
        val done = perWeek[week].orEmpty()
        Week(week, done.size, (done.sumOf { it.seconds } / 60).toInt(), done.sumOf { it.load(highest) })
    }
}

/** Load of the last seven days, next to what was usual per week in the four weeks before that. */
data class Balance(val week: Int, val usual: Int)

/** Null until there is something from before this week to compare with. */
fun balance(workouts: List<Workout>, today: LocalDate, highest: Int?): Balance? {
    val loads = workouts.map { ChronoUnit.DAYS.between(it.day(), today) to it }
        .filter { it.first in 0..34 }.map { it.first to it.second.load(highest) }
    val before = loads.filter { it.first >= 7 }
    if (before.isEmpty()) return null
    return Balance(loads.filter { it.first < 7 }.sumOf { it.second }, before.sumOf { it.second } / 4)
}
