package io.github.jeroenzzx.salustua

import kotlin.math.roundToInt

/** What the notification says about a workout, so mostly what is on the lock screen. */
class Glance(
    val title: String,
    /** Each with a name for when there is room for that. */
    val facts: List<Fact>,
    /** When the rest between two sets is over, to count down to. */
    val restUntil: Long? = null,
) {
    class Fact(val name: String, val text: String)
}

/** The ones of the cover screen, but not what the notification shows already in another way. */
fun List<Tile>.forGlance(): List<Meter> = map { it.meter }.filter { it !in setOf(Meter.TIME, Meter.CLOCK, Meter.PHASE) }

/** When the rest after the last set is over, or null when there is none going on. */
fun Live.restUntil(now: Long, usual: Int): Long? {
    val last = workout.sets.lastOrNull()?.takeIf { !it.warmup } ?: return null
    return (last.at + rest(usual) * 1000L).takeIf { it > now && pausedAt == null }
}

fun SalustuaApp.glance(live: Live, now: Long): Glance {
    val workout = live.workout
    val soFar = live.until(now)
    val sport = workout.sport
    val rest = live.restUntil(now, settings.restSeconds)
    val facts = (listOfNotNull(next(live)) + settings.meters(sport, wide = false).forGlance().mapNotNull { fact(it, live, soFar, now) }).take(4)
    val run = live.plan
    val turn = run?.turn
    val count = Counter.count.value?.takeIf { it.step == CountStep.COUNTING }
    val head = when {
        live.pausedAt != null -> getString(R.string.paused).replaceFirstChar(Char::uppercase) + " · " + durationText(soFar.seconds)
        count != null -> "${count.exercise} · ${count.reps}"
        turn != null -> getString(turn.step.effort.title) +
            (run.secondsLeft(live.moved(now))?.let { durationText(it.toLong()) } ?: run.metresLeft(workout.metres ?: 0)?.let(::far))
                ?.let { " · " + getString(R.string.to_go, it) }.orEmpty()
        rest != null -> getString(R.string.rest)
        sport.racket && workout.rallies.isNotEmpty() -> score(workout.rallies, sport == Sport.PADEL && settings.goldenPoint).let {
            listOf("${it.points.first} – ${it.points.second}", "${it.games.first}-${it.games.second}", setsText(it)).filter(String::isNotEmpty).joinToString(" · ")
        }
        else -> null
    }
    // Without anything more urgent the first two meters are the largest.
    return if (head != null) Glance(head, facts, rest)
    else Glance(facts.take(2).joinToString(" · ") { it.text }.ifEmpty { getString(sport.title) }, facts.drop(2))
}

/** What to lift next, when that is known. */
private fun SalustuaApp.next(live: Live): Glance.Fact? {
    val done = live.workout.sets
    val drill = live.drill
    val text = if (drill != null) {
        val sets = live.workout.setsOf(drill)
        val reps = if (drill.kind == null) drill.sets.sum() - sets.sumOf { it.reps } else drill.sets.getOrElse(sets.size) { 0 }
        if (drill.ready(sets)) return null
        getString(drill.move.title) + if (reps > 0) " " + getString(R.string.reps_text, reps) else ""
    } else {
        val goal = live.routine?.next(done)?.goal ?: return null
        goal.exercise + " " + if (goal.kg > 0) getString(R.string.set_text, goal.reps, kilosText(goal.kg)) else getString(R.string.reps_text, goal.reps)
    }
    return Glance.Fact(getString(R.string.next_step), text)
}

private fun SalustuaApp.far(metres: Int) =
    if (metres < 1000) getString(R.string.metres, metres) else getString(R.string.kilometres, metres / 1000.0)

/** Null for what is not known now, since there is no room for dashes. */
private fun SalustuaApp.fact(meter: Meter, live: Live, soFar: Workout, now: Long): Glance.Fact? {
    val workout = live.workout
    val profile = settings.profile.value
    val rowed = soFar.rowed(live.level, profile)
    val metres = rowed.metres
    val beats = workout.heartRate.fresh(now)
    fun Any.with(unit: String) = "$this $unit"
    // What its unit does not explain gets its name.
    fun named(value: Any?, unit: String = "") = value?.let { "${getString(meter.title)} $it $unit".trim() }
    val kmh = getString(R.string.speed_unit)
    val text = when (meter) {
        Meter.DISTANCE -> metres?.let { getString(R.string.kilometres, it / 1000.0) }
        Meter.SPEED -> workout.speed.fresh(now)?.let { "%.1f".format(it / 10.0).with(kmh) }
        Meter.AVERAGE_SPEED -> if (metres == null || soFar.seconds < 5) null else named("%.1f".format(metres * 3.6 / soFar.seconds), kmh)
        Meter.PACE -> if (live.pausedAt != null) null else workout.paceNow(now)?.let { paceText(it) + " /km" }
        Meter.AVERAGE_PACE -> metres?.takeIf { it >= 50 }?.let { named(paceText(soFar.seconds * 1000 / it), "/km") }
        Meter.HEART -> beats?.let { getString(R.string.bpm, it) }
        Meter.AVERAGE_HEART -> named(workout.heartRate.average(), "bpm")
        Meter.MAX_HEART -> named(workout.heartRate.maxOfOrNull { it.value }, "bpm")
        Meter.ZONE -> beats?.let { limits.value[workout.sport]?.zone(it) }.let(::named)
        Meter.CADENCE -> workout.cadence.fresh(now)?.with("rpm")
        Meter.TURNS -> named(workout.turns())
        Meter.POWER ->
            if (workout.sport == Sport.ROWING) workout.strokes.strokeRate(now)?.takeIf { live.level > 0 }?.let { row(live.level, it, 60, profile).watts.with("W") }
            else workout.power.fresh(now)?.with("W")
        Meter.KCAL -> calories(rowed, profile)?.with("kcal")
        Meter.OXYGEN -> (workout.oxygen.lastOrNull() ?: live.earlierOxygen)?.let { named(it.value, "%") }
        Meter.STEPS -> named(workout.steps)
        Meter.ALTITUDE -> workout.track.lastOrNull()?.alt?.let { named((it + live.offset).roundToInt(), "m") }
        Meter.CLIMB -> named(workout.climb(), "m")
        Meter.STROKE_RATE -> named(workout.strokes.strokeRate(now))
        Meter.STROKES -> named(workout.strokes.size.takeIf { it > 0 })
        Meter.TIME, Meter.CLOCK, Meter.PHASE -> null
    } ?: return null
    return Glance.Fact(getString(meter.title), text)
}
