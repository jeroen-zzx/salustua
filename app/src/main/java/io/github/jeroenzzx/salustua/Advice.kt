package io.github.jeroenzzx.salustua

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Reason { SHORT_NIGHT, LESS_THAN_USUAL, SHORT_NIGHTS, RESTING_HEART, RESTING_HEART_HIGH, HARD_JUST_NOW, MUCH_LOAD }

/** Whether going all out is wise today: [FULL] is fine, [MIDDLE] is better kept in the middle and [EASY] kept easy. */
enum class Go { FULL, MIDDLE, EASY }

data class Advice(val go: Go, val slept: Int, val usual: Int, val reasons: List<Reason>)

private const val USUAL_NIGHT = 450

private fun Workout.wasHard(limits: Limits?) =
    (felt ?: 0) >= 3 && seconds >= 10 * 60 || limits != null && zones(limits).last() >= 10 * 60

/** Goes by last night first of all, so without it there is no advice. [days] are in order, with today last. */
fun advice(days: List<Day>, workouts: List<Workout>, limits: Map<Sport, Limits>, today: LocalDate): Advice? {
    val slept = days.find { it.date == today }?.sleepMinutes ?: return null
    val before = days.filter { it.date < today }
    val nights = before.mapNotNull { it.sleepMinutes }
    val usual = if (nights.size >= 5) nights.average().toInt() else USUAL_NIGHT
    val lastThree = days.takeLast(3).mapNotNull { it.sleepMinutes }
    val resting = days.last().restingHeartRate
    val restingBefore = before.mapNotNull { it.restingHeartRate }.takeIf { it.size >= 5 }?.average()
    val more = if (resting == null || restingBefore == null) 0.0 else resting - restingBefore
    val balance = balance(workouts, today, limits)

    val reasons = buildList {
        if (slept < 300) add(Reason.SHORT_NIGHT)
        else if (slept < 360 || slept < usual * 0.8) add(Reason.LESS_THAN_USUAL)
        if (lastThree.size == 3 && lastThree.average() < minOf(usual, USUAL_NIGHT) * 0.85) add(Reason.SHORT_NIGHTS)
        if (more >= 8) add(Reason.RESTING_HEART_HIGH) else if (more >= 4) add(Reason.RESTING_HEART)
        if (workouts.any { ChronoUnit.DAYS.between(it.day(), today) in 0..1 && it.wasHard(limits[it.sport]) }) add(Reason.HARD_JUST_NOW)
        if (balance != null && balance.usual > 0 && balance.week > balance.usual * 1.5) add(Reason.MUCH_LOAD)
    }
    // A very short night or a clearly raised heart rate is enough by itself.
    val weight = reasons.sumOf { if (it == Reason.SHORT_NIGHT || it == Reason.RESTING_HEART_HIGH) 2L else 1L }
    return Advice(if (weight == 0L) Go.FULL else if (weight == 1L) Go.MIDDLE else Go.EASY, slept, usual, reasons)
}

/** One night as an app stored it. */
data class Slept(val app: String, val date: LocalDate, val minutes: Int)

/** Minutes of sleep by the day of waking up. Two apps that both saw the same night don't make it twice as long. */
fun sleepPerDay(nights: List<Slept>): Map<LocalDate, Int> = nights.groupBy { it.date }.mapValues { (_, sameDay) ->
    sameDay.groupBy { it.app }.maxOf { (_, own) -> own.sumOf { it.minutes } }
}
