package io.github.jeroenzzx.salustua

import org.json.JSONArray
import org.json.JSONObject

/** One set of an exercise. [kg] is 0 for one with just the body. A [warmup] counts for nothing but itself. */
data class LiftSet(val at: Long, val exercise: String, val reps: Int, val kg: Double, val warmup: Boolean = false)

/**
 * An exercise in a routine. [rest] in seconds after a set, or null for the usual. With [linked] it makes a superset with
 * the one after it: a set of each in turn, and rest only after the last of them.
 */
data class Goal(
    val exercise: String, val sets: Int, val reps: Int, val kg: Double, val rest: Int? = null, val linked: Boolean = false,
)

/** Exercises for one day of training. Days with the same [program] follow each other. */
data class Routine(val name: String, val goals: List<Goal>, val program: String = "") {
    /** One set of [goal], number [set]. [rests] when there is rest after it. */
    data class Turn(val goal: Goal, val set: Int, val rests: Boolean)

    /** The exercises, with those of a superset together. */
    val groups: List<List<Goal>> by lazy {
        val groups = mutableListOf<MutableList<Goal>>()
        goals.forEachIndexed { index, goal ->
            if (index > 0 && goals[index - 1].linked) groups.last() += goal else groups += mutableListOf(goal)
        }
        groups
    }

    /** Every set in the order it is done. */
    val turns: List<Turn> by lazy {
        groups.flatMap { group ->
            (1..group.maxOf { it.sets }).flatMap { set ->
                val round = group.filter { it.sets >= set }
                round.mapIndexed { index, goal -> Turn(goal, set, index == round.lastIndex) }
            }
        }
    }

    /** The turns that are left. A set of something else than planned leaves the plan as it is. */
    fun left(done: List<LiftSet>): List<Turn> {
        val counts = done.filter { !it.warmup }.groupingBy { it.exercise }.eachCount().toMutableMap()
        return turns.filter { turn ->
            val count = counts[turn.goal.exercise] ?: 0
            if (count > 0) counts[turn.goal.exercise] = count - 1
            count == 0
        }
    }

    /** Seconds of rest after the last set that was [done], with [usual] for an exercise that does not say. */
    fun restAfter(done: List<LiftSet>, usual: Int): Int {
        val last = done.lastOrNull()?.takeIf { !it.warmup } ?: return 0
        if (left(done).isEmpty()) return 0
        val turn = turns.filter { it.goal.exercise == last.exercise }.getOrNull(done.count { !it.warmup && it.exercise == last.exercise } - 1)
        return if (turn?.rests == false) 0 else turn?.goal?.rest ?: usual
    }
}

/** What comes next in the routine, or null when all of it is done. */
fun Routine.next(done: List<LiftSet>): Routine.Turn? = left(done).firstOrNull()

/** The day to do after the one called [last]: the next of its program, starting over after the last one. */
fun List<Routine>.after(last: String?): Routine? {
    val before = find { it.name == last } ?: return firstOrNull()
    if (before.program.isEmpty()) return before
    val days = filter { it.program == before.program }
    return days[(days.indexOf(before) + 1) % days.size]
}

/** The sets of [exercise] in the last workout that had it, from workouts with the newest first. */
fun List<Workout>.lastSets(exercise: String): List<LiftSet> =
    firstNotNullOfOrNull { workout -> workout.sets.filter { it.exercise == exercise && !it.warmup }.ifEmpty { null } }.orEmpty()

/** The most someone could lift once, after Epley. Beyond twelve times that says little. */
fun LiftSet.oneTime(): Double? = if (kg > 0 && reps in 1..12) (if (reps == 1) kg else kg * (1 + reps / 30.0)) else null

fun Workout.lifted(): Double = sets.sumOf { if (it.warmup) 0.0 else it.reps * it.kg }

@JvmName("routinesAsText")
fun List<Routine>.asText(): String = JSONArray().also { all ->
    forEach { routine ->
        val goals = JSONArray()
        routine.goals.forEach {
            goals.put(
                JSONObject().put("exercise", it.exercise).put("sets", it.sets).put("reps", it.reps).put("kg", it.kg)
                    .putOpt("rest", it.rest).put("linked", it.linked),
            )
        }
        all.put(JSONObject().put("name", routine.name).put("program", routine.program).put("goals", goals))
    }
}.toString()

/** An empty list for something unreadable. */
fun routinesFrom(text: String?): List<Routine> = try {
    JSONArray(text ?: "[]").objects { routine ->
        Routine(
            routine.getString("name"),
            routine.getJSONArray("goals").objects {
                Goal(
                    it.getString("exercise"), it.getInt("sets").coerceIn(1, 20), it.getInt("reps").coerceIn(1, 999),
                    it.getDouble("kg").coerceIn(0.0, 999.0),
                    if (it.has("rest")) it.getInt("rest").coerceIn(0, 3600) else null, it.optBoolean("linked"),
                )
            },
            routine.optString("program"),
        )
    }.filter { it.goals.isNotEmpty() }
} catch (_: Exception) {
    emptyList()
}
