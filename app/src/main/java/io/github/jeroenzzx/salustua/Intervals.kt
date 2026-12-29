package io.github.jeroenzzx.salustua

/** Hard and easy in turn. [warmup] and [cooldown] in minutes, [work] and [rest] in seconds. */
data class Plan(
    val warmup: Int = 5, val work: Int = 60, val rest: Int = 90, val rounds: Int = 6, val cooldown: Int = 5,
) {
    /** From second [from] to [to]. [round] is 0 outside the rounds. */
    data class Step(val effort: Effort, val from: Int, val to: Int, val round: Int = 0)

    val steps: List<Step> = buildList {
        var at = 0
        fun add(effort: Effort, seconds: Int, round: Int = 0) {
            if (seconds > 0) add(Step(effort, at, at + seconds, round))
            at += seconds
        }
        add(Effort.WARMUP, warmup * 60)
        for (round in 1..rounds) {
            add(Effort.FAST, work, round)
            if (round < rounds) add(Effort.EASY, rest, round)
        }
        add(Effort.COOLDOWN, cooldown * 60)
    }
    val seconds get() = steps.last().to

    fun asText() = "$warmup;$work;$rest;$rounds;$cooldown"

    companion object {
        /** Whatever is missing or makes no sense gets the usual. */
        fun from(text: String?): Plan {
            val parts = text.orEmpty().split(';').map { it.toIntOrNull() }
            val usual = Plan()
            fun number(at: Int, range: IntRange, usual: Int) = parts.getOrNull(at)?.coerceIn(range) ?: usual
            return Plan(
                number(0, 0..60, usual.warmup), number(1, 5..3600, usual.work), number(2, 0..3600, usual.rest),
                number(3, 1..99, usual.rounds), number(4, 0..60, usual.cooldown),
            )
        }
    }
}

/** A [plan] that started when the workout had moved for [from] milliseconds, so it waits during a pause. */
data class IntervalTimer(val plan: Plan, val from: Long) {
    fun step(moved: Long): Plan.Step? = ((moved - from) / 1000).let { at -> plan.steps.find { at < it.to } }

    fun secondsLeft(moved: Long): Int = step(moved)?.let { it.to - ((moved - from) / 1000).toInt() } ?: 0
}
