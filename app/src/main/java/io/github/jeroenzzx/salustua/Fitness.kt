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

/**
 * What heart rates mean for one person in one sport: below [low] is easy, from [high] on is hard, and in between is
 * the middle. [lessons] is how many workouts moved them away from where they started.
 */
data class Limits(val low: Int, val high: Int, val highest: Int, val lessons: Int = 0) {
    /** Where zones 2 to 5 begin. The easy part and the middle are split in two. */
    val edges = listOf(low - (0.12 * highest).roundToInt(), low, (low + high + 1) / 2, high)

    fun zone(heartRate: Int) = 1 + edges.count { heartRate >= it }

    fun effort(heartRate: Int) = when {
        heartRate < low -> Effort.EASY
        heartRate < high -> Effort.STEADY
        else -> Effort.FAST
    }
}

/** Seconds spent in each zone. A reading counts until the next one, but no longer than ten seconds. */
fun Workout.zones(limits: Limits): LongArray {
    val millis = LongArray(ZONES)
    heartRate.forEachIndexed { index, reading ->
        val next = heartRate.getOrNull(index + 1)?.at ?: end
        millis[limits.zone(reading.value) - 1] += (next - reading.at).coerceIn(0, 10_000)
    }
    return LongArray(ZONES) { millis[it] / 1000 }
}

/**
 * How much a workout asked, after Edwards: minutes times zone. What was not measured counts as zone 2, so a workout
 * without heart rate still weighs something.
 */
fun Workout.load(limits: Limits?): Int {
    val zones = if (limits == null) LongArray(ZONES) else zones(limits)
    val rest = (seconds - zones.sum()).coerceAtLeast(0)
    return ((zones.withIndex().sumOf { (index, value) -> (index + 1) * value } + 2 * rest) / 60.0).roundToInt()
}

fun Workout.day(): LocalDate = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()

data class Week(val monday: LocalDate, val workouts: Int, val minutes: Int, val load: Int)

/** The last [count] weeks, from Monday, this one last. */
fun weeks(workouts: List<Workout>, today: LocalDate, count: Int, limits: Map<Sport, Limits>): List<Week> {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val perWeek = workouts.groupBy { it.day().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    return (count - 1 downTo 0).map { back ->
        val week = monday.minusWeeks(back.toLong())
        val done = perWeek[week].orEmpty()
        Week(week, done.size, (done.sumOf { it.seconds } / 60).toInt(), done.sumOf { it.load(limits[it.sport]) })
    }
}

/** Load of the last seven days, next to what was usual per week in the four weeks before that. */
data class Balance(val week: Int, val usual: Int)

/** Null until there is something from before this week to compare with. */
fun balance(workouts: List<Workout>, today: LocalDate, limits: Map<Sport, Limits>): Balance? {
    val loads = workouts.map { ChronoUnit.DAYS.between(it.day(), today) to it }
        .filter { it.first in 0..34 }.map { it.first to it.second.load(limits[it.second.sport]) }
    val before = loads.filter { it.first >= 7 }
    if (before.isEmpty()) return null
    return Balance(loads.filter { it.first < 7 }.sumOf { it.second }, before.sumOf { it.second } / 4)
}

/**
 * What training left behind on a day, after Banister: [fitness] as the average load per day with a memory of six weeks and
 * [fatigue] with one of a week.
 */
data class Form(val day: LocalDate, val fitness: Double, val fatigue: Double)

/** Every day from the first workout to [today]. */
fun forms(workouts: List<Workout>, today: LocalDate, limits: Map<Sport, Limits>): List<Form> {
    val loads = workouts.groupBy { it.day() }.mapValues { (_, done) -> done.sumOf { it.load(limits[it.sport]) } }
    val first = loads.keys.filter { it <= today }.minOrNull() ?: return emptyList()
    var fitness = 0.0
    var fatigue = 0.0
    return (0..ChronoUnit.DAYS.between(first, today)).map {
        val day = first.plusDays(it)
        val load = loads[day] ?: 0
        fitness += (load - fitness) / 42
        fatigue += (load - fatigue) / 7
        Form(day, fitness, fatigue)
    }
}
