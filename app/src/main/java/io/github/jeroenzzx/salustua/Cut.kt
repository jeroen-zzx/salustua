package io.github.jeroenzzx.salustua

/** Only what happened between [from] and [to], for whoever forgot to stop. Calories have to be worked out again after it. */
fun Workout.cut(from: Long, to: Long): Workout {
    require(from in start..<to && to <= end)
    fun List<Reading>.inside() = filter { it.at in from..to }
    val kept = copy(
        start = from, end = to,
        pauses = pauses.map { Pause(maxOf(it.from, from), minOf(it.to, to)) }.filter { it.from < it.to },
        heartRate = heartRate.inside(), cadence = cadence.inside(), speed = speed.inside(), power = power.inside(), oxygen = oxygen.inside(),
        track = track.filter { it.at in from..to },
        // The segment that was going on at the new start goes on from there.
        marks = listOfNotNull(marks.lastOrNull { it.at <= from }?.copy(at = from)) + marks.filter { it.at > from && it.at < to },
        sets = sets.filter { it.at in from..to }, strokes = strokes.filter { it in from..to },
    )
    // Only a total is known of these, so they go by time.
    val share = if (seconds > 0) kept.seconds / seconds.toDouble() else 1.0
    return kept.copy(steps = steps?.let { (it * share).toInt() }, givenMetres = givenMetres?.let { (it * share).toInt() })
}
