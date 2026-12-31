package io.github.jeroenzzx.salustua

import java.time.LocalDate
import kotlin.math.roundToInt

/** How far to look back, in a number of [parts]. */
enum class Span(val title: Int, val parts: Int) {
    WEEK(R.string.span_week, 7), MONTH(R.string.span_month, 30), QUARTER(R.string.three_months, 13), HALF(R.string.six_months, 26),
    YEAR(R.string.one_year, 12), THREE_YEARS(R.string.three_years, 12);

    /** The first day of every part of the time until and including [today], and the day after the last. */
    fun edges(today: LocalDate): List<LocalDate> = (parts downTo 0).map { back ->
        val end = today.plusDays(1)
        when (this) {
            WEEK, MONTH -> end.minusDays(back.toLong())
            QUARTER, HALF -> end.minusWeeks(back.toLong())
            YEAR -> end.minusMonths(back.toLong())
            THREE_YEARS -> end.minusMonths(back * 3L)
        }
    }
}

/** What someone can follow over time. [adds] when a week is the sum of its days, and otherwise it is an average or the most. */
enum class Measure(val title: Int, val adds: Boolean) {
    REPS(R.string.measure_reps, true), BEST_SET(R.string.measure_best_set, false), STRONGEST(R.string.measure_strongest, false),
    LIFTED(R.string.measure_lifted, true), DISTANCE(R.string.distance, true), PACE(R.string.pace, false), SPEED(R.string.average_speed, false),
    WATTS(R.string.average_power, false), MINUTES(R.string.measure_minutes, true), WORKOUTS(R.string.measure_workouts, true),
    HEART(R.string.average_heart, false), LOAD(R.string.load, true), KCAL(R.string.calories, true), WEIGHT(R.string.measure_weight, false),
}

/** What it is about: everything, one [sport], or one [exercise] of the strength workouts. */
data class Subject(val sport: Sport? = null, val exercise: String? = null)

/** The same exercise under another name counts as the same. */
fun sameExercise(a: String, b: String) = a.equals(b, true) || Move.of(a)?.let { it == Move.of(b) } == true

fun Subject.measures(): List<Measure> = when {
    exercise != null -> if (Move.of(exercise) != null) listOf(Measure.REPS, Measure.BEST_SET)
    else listOf(Measure.STRONGEST, Measure.LIFTED, Measure.REPS, Measure.BEST_SET)
    sport == null -> listOf(Measure.MINUTES, Measure.WORKOUTS, Measure.LOAD, Measure.KCAL, Measure.WEIGHT)
    else -> listOfNotNull(
        Measure.LIFTED.takeIf { sport == Sport.STRENGTH },
        Measure.DISTANCE.takeIf { sport.gps || sport == Sport.BIKE || sport == Sport.ROWING },
        Measure.PACE.takeIf { sport.byPace },
        Measure.SPEED.takeIf { sport == Sport.BIKE || sport == Sport.CYCLING },
        Measure.WATTS.takeIf { sport == Sport.ROWING },
        Measure.MINUTES, Measure.WORKOUTS, Measure.HEART, Measure.LOAD, Measure.KCAL,
    )
}

private fun List<Double>.mean(): Int? = if (isEmpty()) null else average().roundToInt()

/**
 * The value of [measure] over [workouts], or null when there is nothing to tell. Metres, seconds for a kilometre, tenths of a
 * km/h and tenths of a kilo.
 */
fun Subject.value(measure: Measure, workouts: List<Workout>, limits: Map<Sport, Limits>): Int? {
    val mine = workouts.filter { sport == null || it.sport == sport }
    val sets = if (sport != null && sport != Sport.STRENGTH) emptyList()
    else mine.flatMap { it.sets }.filter { !it.warmup && (exercise == null || sameExercise(it.exercise, exercise)) }
    // A short one says little about how fast someone is.
    val far = mine.filter { (it.metres ?: 0) >= 500 && it.seconds >= 60 }
    fun rate(value: (Double, Double) -> Double) =
        if (far.isEmpty()) null else value(far.sumOf { it.metres!!.toDouble() }, far.sumOf { it.seconds.toDouble() }).roundToInt()
    return when (measure) {
        Measure.REPS -> sets.sumOf { it.reps }
        Measure.BEST_SET -> sets.maxOfOrNull { it.reps }
        Measure.STRONGEST -> sets.mapNotNull { it.oneTime() }.maxOrNull()?.let { (it * 10).roundToInt() }
        Measure.LIFTED -> sets.sumOf { it.reps * it.kg * 10 }.roundToInt()
        Measure.DISTANCE -> mine.sumOf { it.metres ?: 0 }
        Measure.PACE -> rate { metres, seconds -> seconds * 1000 / metres }
        Measure.SPEED -> rate { metres, seconds -> metres * 36 / seconds }
        Measure.WATTS -> mine.mapNotNull { it.rowing?.watts?.toDouble() }.mean()
        Measure.MINUTES -> (mine.sumOf { it.seconds } / 60).toInt()
        Measure.WORKOUTS -> mine.size
        Measure.HEART -> mine.mapNotNull { it.heartRate.average()?.toDouble() }.mean()
        Measure.LOAD -> mine.sumOf { it.load(limits[it.sport]) }
        Measure.KCAL -> mine.sumOf { it.kcal ?: 0 }
        Measure.WEIGHT -> mine.mapNotNull { workout -> workout.weightKg?.let { it * 10 } }.mean()
    }
}

/** A measure over a [span]: for every part of it, over [all] of it, and over as long a time [before] that. */
data class Trend(val edges: List<LocalDate>, val parts: List<Int?>, val all: Int?, val before: Int?)

fun Subject.trend(measure: Measure, span: Span, workouts: List<Workout>, limits: Map<Sport, Limits>, today: LocalDate): Trend {
    val edges = span.edges(today)
    val earlier = span.edges(edges.first().minusDays(1)).first()
    val days = workouts.map { it.day() to it }.filter { it.first >= earlier && it.first < edges.last() }
    fun over(from: LocalDate, to: LocalDate) = value(measure, days.filter { it.first >= from && it.first < to }.map { it.second }, limits)
    return Trend(edges, edges.zipWithNext(::over), over(edges.first(), edges.last()), over(earlier, edges.first()))
}

/** The exercises that were done, the most frequent first, each under the name it was last given. */
fun exercises(workouts: List<Workout>): List<String> = workouts.sortedByDescending { it.start }.flatMap { it.sets.asReversed() }
    .filter { !it.warmup }.groupBy { Move.of(it.exercise)?.name ?: it.exercise.lowercase() }.values
    .sortedByDescending { it.size }.map { it.first().exercise }
