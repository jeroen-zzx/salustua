package io.github.jeroenzzx.salustua

import org.json.JSONArray
import org.json.JSONObject

/** One set of an exercise. [kg] is 0 for one with just the body. */
data class LiftSet(val at: Long, val exercise: String, val reps: Int, val kg: Double)

data class Goal(val exercise: String, val sets: Int, val reps: Int, val kg: Double)

/** Exercises to do one after the other. */
data class Routine(val name: String, val goals: List<Goal>)

/** What comes next in the routine, or null when all of it is done. */
fun Routine.next(done: List<LiftSet>): Goal? =
    goals.withIndex().find { (index, goal) ->
        // An exercise that is in there twice needs the sets of both.
        val before = goals.take(index).filter { it.exercise == goal.exercise }.sumOf { it.sets }
        done.count { it.exercise == goal.exercise } < before + goal.sets
    }?.value

/** The most someone could lift once, after Epley. Beyond twelve times that says little. */
fun LiftSet.oneTime(): Double? = if (kg > 0 && reps in 1..12) (if (reps == 1) kg else kg * (1 + reps / 30.0)) else null

fun Workout.lifted(): Double = sets.sumOf { it.reps * it.kg }

fun List<Routine>.asText(): String = JSONArray().also { all ->
    forEach { routine ->
        val goals = JSONArray()
        routine.goals.forEach {
            goals.put(JSONObject().put("exercise", it.exercise).put("sets", it.sets).put("reps", it.reps).put("kg", it.kg))
        }
        all.put(JSONObject().put("name", routine.name).put("goals", goals))
    }
}.toString()

/** An empty list for something unreadable. */
fun routinesFrom(text: String?): List<Routine> = try {
    val all = JSONArray(text ?: "[]")
    (0 until all.length()).map { all.getJSONObject(it) }.map { routine ->
        val goals = routine.getJSONArray("goals")
        Routine(
            routine.getString("name"),
            (0 until goals.length()).map { goals.getJSONObject(it) }.map {
                Goal(
                    it.getString("exercise"), it.getInt("sets").coerceIn(1, 20), it.getInt("reps").coerceIn(1, 999),
                    it.getDouble("kg").coerceIn(0.0, 999.0),
                )
            },
        )
    }
} catch (_: Exception) {
    emptyList()
}
