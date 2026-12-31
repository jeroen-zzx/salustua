package io.github.jeroenzzx.salustua

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** The exercises that the phone can count by itself. */
enum class Move(val title: Int, private vararg val names: String) {
    PUSHUP(R.string.pushups, "pushup", "pressup", "opdrukken"),
    SITUP(R.string.situps, "situp"),
    PULLUP(R.string.pullups, "pullup", "optrekken");

    companion object {
        /** Which one an exercise with this [name] is, however it was typed. */
        fun of(name: String): Move? {
            val plain = name.lowercase().filter { it.isLetter() }.removeSuffix("s")
            return entries.find { plain in it.names }
        }
    }
}

/** What a day of a challenge asks. */
enum class DayKind(val rest: Int) { TEST(0), REST(0), EASY(60), NORMAL(90), FULL(120) }

/**
 * What to do of a [move] within a workout, from the moment [at] on. Without a [kind] it is a number of the owner's choice,
 * in as many sets as it takes. Otherwise [sets] says how many each time, on [day] of a [challenge].
 */
data class Drill(
    val at: Long, val move: Move, val sets: List<Int>, val kind: DayKind? = null, val challenge: Long? = null, val day: Int = 0,
)

/** The sets that were done for a [drill]. */
fun Workout.setsOf(drill: Drill): List<LiftSet> {
    val until = drills.firstOrNull { it.move == drill.move && it.at > drill.at }?.at ?: Long.MAX_VALUE
    return sets.filter { !it.warmup && it.at in drill.at..<until && Move.of(it.exercise) == drill.move }
}

fun Drill.ready(done: List<LiftSet>) = if (kind == null) done.sumOf { it.reps } >= sets.sum() else done.size >= sets.size

fun List<Drill>.toJson(start: Long) = JSONArray().also { all ->
    forEach {
        all.put(
            JSONObject().put("at", it.at - start).put("move", it.move.name).put("sets", JSONArray(it.sets)).put("day", it.day)
                .putOpt("kind", it.kind?.name).putOpt("challenge", it.challenge),
        )
    }
}

/** Leaves out what this version does not know. */
fun drillsFrom(json: JSONArray?, start: Long): List<Drill> = json?.objects { it }.orEmpty().mapNotNull { drill ->
    val sets = drill.optJSONArray("sets") ?: return@mapNotNull null
    Drill(
        start + drill.optLong("at"),
        Move.entries.find { it.name == drill.optString("move") } ?: return@mapNotNull null,
        (0 until sets.length()).map { sets.optInt(it).coerceIn(0, 9_999) },
        DayKind.entries.find { it.name == drill.optString("kind") },
        if (drill.has("challenge")) drill.optLong("challenge") else null, drill.optInt("day"),
    )
}

/** Days from [day] on that were done before [at] are to be done again. */
data class Repeat(val day: Int, val at: Long)

/**
 * Thirty, sixty or ninety days of one [move], known by the moment it began. What was done is not kept here but found in
 * the workouts, so whatever is corrected or deleted there counts at once.
 */
data class Challenge(val id: Long, val move: Move, val length: Int, val repeats: List<Repeat> = emptyList()) {
    companion object {
        val LENGTHS = listOf(30, 60, 90)
        private val WEEK = listOf(DayKind.NORMAL, DayKind.REST, DayKind.EASY, DayKind.REST, DayKind.FULL, DayKind.REST, DayKind.REST)
        private val LIGHT = listOf(DayKind.NORMAL, DayKind.REST, DayKind.EASY, DayKind.REST, DayKind.REST, DayKind.REST, DayKind.TEST)

        /**
         * Three days of training a week with a day in between, as usual for this: one in the middle, an easy one and one all
         * out. Every fourth week is lighter and ends with a new test, which the days after it go by.
         */
        fun days(length: Int): List<DayKind> = (0 until length / 30).flatMap { month ->
            listOf(if (month == 0) DayKind.TEST else DayKind.REST, DayKind.REST) + WEEK + WEEK + WEEK + LIGHT
        }
    }
}

/** What was done on a day of a challenge. */
data class DayDone(val workout: Workout, val sets: List<LiftSet>, val asked: List<Int>) {
    val reps get() = sets.sumOf { it.reps }
}

/** Where someone is in a [challenge], going by all [workouts]. */
class Standing(val challenge: Challenge, workouts: List<Workout>) {
    val days = Challenge.days(challenge.length)

    val done: Map<Int, DayDone> = workouts.sortedBy { it.start }.flatMap { workout ->
        workout.drills.filter { drill ->
            drill.challenge == challenge.id && drill.kind != null && drill.day in days.indices &&
                challenge.repeats.none { drill.day >= it.day && drill.at < it.at }
        }.mapNotNull { drill ->
            // Who stops before halfway gets the same day once more.
            workout.setsOf(drill).takeIf { it.isNotEmpty() && it.size * 2 >= drill.sets.size }?.let { drill.day to DayDone(workout, it, drill.sets) }
        }
    }.toMap()

    /** The result of every test, by day. */
    val tests: Map<Int, Int> = done.filter { days[it.key] == DayKind.TEST }.mapValues { (_, day) -> day.sets.maxOf { it.reps } }.toSortedMap()

    /** The day to do now, or null when all of it is done. */
    val next: Int? = days.indices.firstOrNull { days[it] != DayKind.REST && it !in done }

    /** When [next] is due. Whoever skips a day finds it waiting, and all that follows moves along. */
    fun due(today: LocalDate): LocalDate? {
        val next = next ?: return null
        val before = (next - 1 downTo 0).firstOrNull { it in done } ?: return today
        return maxOf(today, done.getValue(before).workout.day().plusDays((next - before).toLong()))
    }

    fun daysToGo(today: LocalDate): Int? = due(today)?.let { ChronoUnit.DAYS.between(today, it).toInt() }

    /** How many in each set on [day], from the last test before it. Empty when there was none yet. */
    fun sets(day: Int): List<Int> {
        if (days[day] == DayKind.REST) return emptyList()
        if (days[day] == DayKind.TEST) return listOf(0)
        val (tested, most) = tests.entries.lastOrNull { it.key < day } ?: return emptyList()
        val week = (day - tested - if (tested == 0) 2 else 3).coerceAtLeast(0) / 7
        val light = (day % 30 - 2) / 7 == 3
        return share(days[day], if (light) most * 0.7 else most * (1 + GROWTH * week))
    }

    fun drill(day: Int, at: Long) = Drill(at, challenge.move, sets(day), days[day], challenge.id, day)

    /** The first day of the week that [day] is in, to do that week again. Null in the first days and after a test. */
    fun weekStart(day: Int): Int? = (day % 30 - 2).takeIf { it >= 0 }?.let { day - it % 7 }

    companion object {
        /** More in every next week, within the two to ten percent that sports medicine advises. */
        const val GROWTH = 0.06

        /** The sets as parts of the most someone can do. On the day all out, the last set goes on for as long as it can. */
        private fun parts(kind: DayKind) = when (kind) {
            DayKind.EASY -> listOf(0.4, 0.4, 0.4, 0.4, 0.4)
            DayKind.NORMAL -> listOf(0.6, 0.7, 0.5, 0.5, 0.5)
            DayKind.FULL -> listOf(0.7, 0.8, 0.6, 0.6, 0.6)
            else -> emptyList()
        }

        /** Divided so that the total is right, since with a handful of pull-ups rounding every set would undo the growth. */
        fun share(kind: DayKind, most: Double): List<Int> {
            val exact = parts(kind).map { it * most }
            val sets = exact.map { it.toInt() }.toMutableList()
            var left = exact.sum().roundToInt().coerceAtLeast(1) - sets.sum()
            exact.indices.sortedByDescending { exact[it] - exact[it].toInt() }.forEach { if (left > 0) { sets[it]++; left-- } }
            return sets.filter { it > 0 }
        }
    }
}

@JvmName("challengesAsText")
fun List<Challenge>.asText(): String = JSONArray().also { all ->
    forEach { one ->
        val repeats = JSONArray().also { json -> one.repeats.forEach { json.put(it.day).put(it.at) } }
        all.put(JSONObject().put("id", one.id).put("move", one.move.name).put("length", one.length).put("repeats", repeats))
    }
}.toString()

/** An empty list for something unreadable. */
fun challengesFrom(text: String?): List<Challenge> = try {
    JSONArray(text ?: "[]").objects { it }.mapNotNull { one ->
        val repeats = one.optJSONArray("repeats") ?: JSONArray()
        Challenge(
            one.getLong("id"), Move.entries.find { it.name == one.getString("move") } ?: return@mapNotNull null,
            one.getInt("length").takeIf { it in Challenge.LENGTHS } ?: return@mapNotNull null,
            (0 until repeats.length() - 1 step 2).map { Repeat(repeats.getInt(it), repeats.getLong(it + 1)) },
        )
    }.distinctBy { it.move }
} catch (_: Exception) {
    emptyList()
}

/**
 * Counts sit-ups with the phone flat against the chest. Then the screen faces up or down when lying, and forward or
 * backward when sitting, whichever way round the phone is held.
 */
class SitUps {
    private var lying = false

    /** True when someone came up. The three values say which way is up, as the gravity sensor gives it. */
    fun feed(x: Float, y: Float, z: Float): Boolean {
        val length = sqrt(x * x + y * y + z * z)
        if (length < 1) return false
        val angle = Math.toDegrees(acos((abs(z) / length).coerceIn(0f, 1f)).toDouble())
        if (angle < LYING) lying = true
        if (angle < SITTING || !lying) return false
        lying = false
        return true
    }

    private companion object {
        const val LYING = 30
        const val SITTING = 50
    }
}

/**
 * Counts pull-ups with the phone in a pocket, from how the body rises and comes down again. Steps and shaking go up and
 * down too, but not that far.
 */
class PullUps {
    private var before = 0L
    private var speed = 0.0
    private var drift = 0.0
    private var risen = 0.0
    private var up = false
    private var counted = Long.MIN_VALUE / 2

    /** [up] is the acceleration upwards without gravity, in m/s². True when someone went up and starts to come down. */
    fun feed(at: Long, up: Double): Boolean {
        val seconds = (at - before) / 1000.0
        val first = before == 0L
        before = at
        if (first || seconds !in 0.0..0.5) return false
        // The sensor is never quite at zero, and adding that up would soon look like moving.
        drift += (up - drift) * seconds / 6
        speed += (up - drift) * seconds
        speed -= speed * seconds / FORGETS
        if (speed > SLOW) risen += speed * seconds else if (speed < 0 && !this.up) risen = 0.0
        if (risen > FAR) this.up = true
        if (!this.up || speed > -SLOW) return false
        this.up = false
        risen = 0.0
        if (at - counted < 900) return false
        counted = at
        return true
    }

    private companion object {
        const val FORGETS = 1.5
        const val SLOW = 0.08
        const val FAR = 0.2
    }
}

/** What landing on the ground gives, and hanging on a bar never does, in m/s². */
const val LANDING = 16.0
