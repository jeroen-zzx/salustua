package io.github.jeroenzzx.salustua

import org.json.JSONArray
import org.json.JSONObject

/** One thing to do for a number of [seconds] or [metres], or with neither until the segment key is pressed. */
data class Step(val effort: Effort, val seconds: Int? = null, val metres: Int? = null)

/** Steps to do one after the other, a number of [times]. */
data class Block(val steps: List<Step>, val times: Int = 1)

/** What to do in a workout, made beforehand. */
data class Plan(val name: String, val sport: Sport, val blocks: List<Block>) {
    data class Turn(val step: Step, val round: Int, val rounds: Int)

    /** Every step in the order it is done. */
    val turns: List<Turn> by lazy {
        blocks.flatMap { block -> (1..block.times).flatMap { round -> block.steps.map { Turn(it, round, block.times) } } }
    }

    /** Of the steps that go by time. */
    val seconds get() = turns.sumOf { it.step.seconds ?: 0 }

    /** Of the steps that go by distance. */
    val metres get() = turns.sumOf { it.step.metres ?: 0 }
    val hasOpenSteps get() = turns.any { it.step.seconds == null && it.step.metres == null }

    companion object {
        /** Warming up, hard and easy in turn, and cooling down. Minutes for the first and last, seconds for the others. */
        fun intervals(
            name: String, sport: Sport, warmup: Int = 5, work: Int = 60, rest: Int = 90, rounds: Int = 6, cooldown: Int = 5,
        ) = Plan(
            name, sport,
            listOfNotNull(
                Block(listOf(Step(Effort.WARMUP, warmup * 60))).takeIf { warmup > 0 },
                Block(listOfNotNull(Step(Effort.FAST, work), Step(Effort.EASY, rest).takeIf { rest > 0 }), rounds),
                Block(listOf(Step(Effort.COOLDOWN, cooldown * 60))).takeIf { cooldown > 0 },
            ),
        )

        /** The interval timer as versions before 0.8 kept it for each sport, or null when there was none. */
        fun fromOldTimer(name: String, sport: Sport, text: String?): Plan? {
            val parts = text?.split(';')?.map { it.toIntOrNull() ?: return null }?.takeIf { it.size == 5 } ?: return null
            return intervals(
                name, sport, parts[0].coerceIn(0, 60), parts[1].coerceIn(5, 3600), parts[2].coerceIn(0, 3600),
                parts[3].coerceIn(1, 99), parts[4].coerceIn(0, 60),
            )
        }
    }
}

fun List<Plan>.asText(): String = JSONArray().also { all ->
    forEach { plan ->
        val blocks = JSONArray()
        plan.blocks.forEach { block ->
            val steps = JSONArray()
            block.steps.forEach {
                steps.put(JSONObject().put("effort", it.effort.name).putOpt("seconds", it.seconds).putOpt("metres", it.metres))
            }
            blocks.put(JSONObject().put("times", block.times).put("steps", steps))
        }
        all.put(JSONObject().put("name", plan.name).put("sport", plan.sport.name).put("blocks", blocks))
    }
}.toString()

fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }

/** An empty list for something unreadable. */
fun plansFrom(text: String?): List<Plan> = try {
    JSONArray(text ?: "[]").objects { plan ->
        Plan(
            plan.getString("name"), Sport.valueOf(plan.getString("sport")),
            plan.getJSONArray("blocks").objects { block ->
                Block(
                    block.getJSONArray("steps").objects {
                        Step(
                            Effort.valueOf(it.getString("effort")),
                            if (it.has("seconds")) it.getInt("seconds").coerceIn(1, 36_000) else null,
                            if (it.has("metres")) it.getInt("metres").coerceIn(1, 1_000_000) else null,
                        )
                    },
                    block.getInt("times").coerceIn(1, 99),
                )
            },
        )
    }.filter { it.turns.isNotEmpty() }
} catch (_: Exception) {
    emptyList()
}

/**
 * A [plan] being done. Its step [at] began when the workout had moved for [from] milliseconds and [metres], so it waits
 * during a pause.
 */
data class PlanRun(val plan: Plan, val from: Long, val metres: Int = 0, val at: Int = 0) {
    /** What to do now, or null when all of it is done. */
    val turn: Plan.Turn? get() = plan.turns.getOrNull(at)
    val next: Plan.Turn? get() = plan.turns.getOrNull(at + 1)

    fun secondsLeft(moved: Long): Int? =
        turn?.step?.seconds?.let { (it - ((moved - from) / 1000).toInt()).coerceAtLeast(0) }

    fun metresLeft(covered: Int): Int? = turn?.step?.metres?.let { (it - (covered - metres)).coerceAtLeast(0) }

    /** Whether the step is over by itself. */
    fun over(moved: Long, covered: Int) = secondsLeft(moved) == 0 || metresLeft(covered) == 0

    /** The next step begins where this one should have ended, so being late does not add up. */
    fun forward(moved: Long, covered: Int, byHand: Boolean = false): PlanRun {
        val step = turn?.step
        return copy(
            at = at + 1,
            from = if (byHand || step?.seconds == null) moved else from + step.seconds * 1000L,
            metres = if (byHand || step?.metres == null) covered else metres + step.metres,
        )
    }
}

fun Live.begun(plan: Plan, now: Long): Live = copy(
    plan = PlanRun(plan, moved(now), workout.metres ?: 0),
    workout = workout.copy(plan = plan.name).segmented(now, plan.turns.first().step.effort, guessed = true),
)

private fun Live.stepped(now: Long, byHand: Boolean): Live {
    val run = plan?.forward(moved(now), workout.metres ?: 0, byHand) ?: return this
    // What comes after the plan is a segment without a name.
    return copy(plan = run, workout = workout.segmented(now, run.turn?.step?.effort, guessed = run.turn != null))
}

/** With the step of the plan that belongs to this moment. */
fun Live.keptUp(now: Long): Live {
    val run = plan ?: return this
    return if (run.turn != null && run.over(moved(now), workout.metres ?: 0)) stepped(now, false).keptUp(now) else this
}

/** A new segment, which during a plan is its next step. */
fun Live.nextSegment(now: Long): Live =
    if (plan?.turn != null) stepped(now, true) else copy(workout = workout.segmented(now))
