package io.github.jeroenzzx.salustua

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cbrt
import kotlin.math.roundToInt

/** [BIKE] is the exercise bike and [CYCLING] a real one. [OTHER] only comes from imported files. */
enum class Sport(val gps: Boolean = false, val phases: Boolean = false, val racket: Boolean = false) {
    BIKE(phases = true),
    ROWING(phases = true),
    RUNNING(gps = true, phases = true),
    WALKING(gps = true),
    CYCLING(gps = true, phases = true),
    OTHER,
    TENNIS(racket = true),
    PADEL(racket = true),
    STRENGTH,
}

/** A value at a moment, in milliseconds since 1970. */
data class Reading(val at: Long, val value: Int)

data class Pause(val from: Long, val to: Long)

/** What was entered after rowing, with the calibration of that moment and what follows from both. */
data class Rowing(val level: Int, val strokes: Int, val forceKg: Double, val strokeMetres: Double, val watts: Int, val metres: Int)

data class Workout(
    val sport: Sport,
    val start: Long,
    val end: Long,
    val pauses: List<Pause> = emptyList(),
    val heartRate: List<Reading> = emptyList(),
    val cadence: List<Reading> = emptyList(),
    val rowing: Rowing? = null,
    val kcal: Int? = null,
    val weightKg: Double? = null,
    val inHealth: Boolean = false,
    val track: List<Point> = emptyList(),
    /** Whether the heights come from air pressure. */
    val barometer: Boolean = false,
    val weather: Weather? = null,
    /** Distance as an imported file gave it, for lack of a route. */
    val givenMetres: Int? = null,
    val imported: Boolean = false,
    /** In tenths of a km/h. */
    val speed: List<Reading> = emptyList(),
    /** In watts, as a sensor claims. A sensor on the crank makes it up from the cadence. */
    val power: List<Reading> = emptyList(),
    /** Percentage of oxygen in the blood. */
    val oxygen: List<Reading> = emptyList(),
    val steps: Int? = null,
    val marks: List<Mark> = emptyList(),
    /** Who won each rally, see [score]. */
    val rallies: String = "",
    /** How hard it was, from 1, easy, to 4, all out. As answered afterwards. */
    val felt: Int? = null,
    val sets: List<LiftSet> = emptyList(),
    /** Name of the plan or routine it followed. */
    val plan: String? = null,
    /** What the owner wrote with it. */
    val note: String = "",
    /** Push-ups and the like that were to be done. */
    val drills: List<Drill> = emptyList(),
    /** The moments of the strokes that the phone counted. How many there were is up to [rowing], which can be corrected. */
    val strokes: List<Long> = emptyList(),
) {
    val id get() = start
    val seconds get() = ((end - start - pauses.sumOf { it.to - it.from }) / 1000).coerceAtLeast(0)
    val metres: Int? by lazy { rowing?.metres ?: Course(this).takeIf { it.known }?.total?.roundToInt() ?: givenMetres }

    /** The highest heart rate that was held for half a minute, so a hiccup of the sensor does not count. */
    val peak: Int? by lazy { heldFor(heartRate, 30_000) }
    val lessons: List<Lesson> by lazy { findLessons() }

    /** Worked out from what a machine without a real meter gives, so not something to share unasked. */
    val distanceIsGuess get() = rowing != null || sport == Sport.BIKE && !imported
}

fun List<Reading>.average(): Int? = if (isEmpty()) null else (sumOf { it.value.toLong() } / size.toDouble()).roundToInt()

/** The value that a [share] of the readings stays below. */
fun List<Reading>.level(share: Double): Int? =
    if (isEmpty()) null else map { it.value }.sorted()[(size * share).toInt().coerceAtMost(size - 1)]

fun List<Reading>.median(): Int? = level(0.5)

enum class Sex { MALE, FEMALE, UNSAID }

data class Profile(
    val weightKg: Double? = null,
    val heightCm: Int? = null,
    val birthYear: Int? = null,
    val sex: Sex = Sex.UNSAID,
    val strokeMetres: Double = 1.2,
    /** Pull on the handle per level, in kilos, as a luggage scale shows it. Only the levels that were measured. */
    val forceKg: Map<Int, Double> = emptyMap(),
    /** Metres an exercise bike would have gone per turn of the pedals. Null takes the speed of the sensor. */
    val metresPerTurn: Double? = null,
    val maxHeartRate: Int? = null,
) {
    fun force(level: Int) = forceKg[level] ?: guessedForce(level)

    companion object {
        const val LEVELS = 10

        /** What the owner's sensor reckons with too. */
        const val METRES_PER_TURN = 4.3

        /** A guess, so rowing gives a figure before anything is measured. */
        fun guessedForce(level: Int) = 8.0 + 2 * level
    }
}

private const val JOULES_PER_KCAL = 4184.0

/** Work per stroke gives power. Concept2's formula, watts = 2.8 / pace³, turns that into distance. */
fun row(level: Int, strokes: Int, seconds: Long, profile: Profile): Rowing {
    val force = profile.force(level)
    val watts = if (seconds > 0) force * 9.81 * profile.strokeMetres * strokes / seconds else 0.0
    val metres = seconds * cbrt(watts / 2.8)
    return Rowing(level, strokes, force, profile.strokeMetres, watts.roundToInt(), metres.roundToInt())
}

/**
 * Calories by heart rate, after Keytel et al. (2005). Without it by rowing power at 25% efficiency, or for running
 * one kcal per kilo per kilometre.
 * Null when neither can be worked out. Never less than what a body burns at rest, 1 kcal per kilo per hour.
 */
fun calories(workout: Workout, profile: Profile): Int? {
    val weight = profile.weightKg ?: return null
    val minutes = workout.seconds / 60.0
    val rest = weight / 60
    val beats = workout.heartRate.average()
    val perMinute = if (beats != null && profile.birthYear != null) {
        val year = Instant.ofEpochMilli(workout.start).atZone(ZoneId.systemDefault()).year
        val age = year - profile.birthYear
        val male = (-55.0969 + 0.6309 * beats + 0.1988 * weight + 0.2017 * age) / 4.184
        val female = (-20.4022 + 0.4472 * beats - 0.1263 * weight + 0.074 * age) / 4.184
        when (profile.sex) {
            Sex.MALE -> male
            Sex.FEMALE -> female
            Sex.UNSAID -> (male + female) / 2
        }
    } else {
        val watts = workout.rowing?.watts
        val metres = workout.metres
        when {
            watts != null -> rest + watts * 60 / 0.25 / JOULES_PER_KCAL
            workout.sport == Sport.RUNNING && metres != null && minutes > 0 -> weight * metres / 1000 / minutes
            else -> return null
        }
    }
    return (maxOf(perMinute, rest) * minutes).roundToInt()
}

/** With rowing worked out again when [entry] is given, and calories always. */
fun Workout.calculated(profile: Profile, entry: Pair<Int, Int>? = null): Workout {
    val rowed = copy(rowing = entry?.let { (level, strokes) -> row(level, strokes, seconds, profile) } ?: rowing)
    return rowed.copy(kcal = calories(rowed, profile) ?: kcal, weightKg = profile.weightKg)
}

private fun List<Reading>.toJson(start: Long) = JSONArray().also { json ->
    forEach { json.put(it.at - start).put(it.value) }
}

private fun JSONObject.readings(name: String, start: Long): List<Reading> {
    val json = optJSONArray(name) ?: return emptyList()
    return (0 until json.length() - 1 step 2).map { Reading(start + json.getLong(it), json.getInt(it + 1)) }
}

fun Workout.toJson(): String = JSONObject().apply {
    put("version", 1)
    put("sport", sport.name)
    put("start", start)
    put("end", end)
    put("pauses", JSONArray().also { json -> pauses.forEach { json.put(it.from - start).put(it.to - start) } })
    put("heartRate", heartRate.toJson(start))
    put("cadence", cadence.toJson(start))
    rowing?.let {
        put(
            "rowing",
            JSONObject().put("level", it.level).put("strokes", it.strokes).put("forceKg", it.forceKg)
                .put("strokeMetres", it.strokeMetres).put("watts", it.watts).put("metres", it.metres),
        )
    }
    kcal?.let { put("kcal", it) }
    weightKg?.let { put("weightKg", it) }
    put("inHealth", inHealth)
    if (track.isNotEmpty()) {
        put("barometer", barometer)
        put("track", JSONArray().also { json ->
            track.forEach { json.put(it.at - start).put(it.lat).put(it.lon).put(it.alt ?: JSONObject.NULL) }
        })
    }
    weather?.let { put("weather", JSONArray().put(it.celsius).put(it.humidity).put(it.windKmh)) }
    givenMetres?.let { put("givenMetres", it) }
    if (imported) put("imported", true)
    if (speed.isNotEmpty()) put("speed", speed.toJson(start))
    if (power.isNotEmpty()) put("power", power.toJson(start))
    if (oxygen.isNotEmpty()) put("oxygen", oxygen.toJson(start))
    steps?.let { put("steps", it) }
    if (marks.isNotEmpty()) {
        put("marks", JSONArray().also { json -> marks.forEach { json.put(it.at - start).put(it.effort?.name.orEmpty()) } })
    }
    marks.filter { it.guessed }.takeIf { it.isNotEmpty() }?.let { guessed ->
        put("guessed", JSONArray().also { json -> guessed.forEach { json.put(it.at - start) } })
    }
    if (rallies.isNotEmpty()) put("rallies", rallies)
    felt?.let { put("felt", it) }
    plan?.let { put("plan", it) }
    if (note.isNotEmpty()) put("note", note)
    if (drills.isNotEmpty()) put("drills", drills.toJson(start))
    if (strokes.isNotEmpty()) put("strokes", JSONArray(strokes.map { it - start }))
    if (sets.isNotEmpty()) {
        put("sets", JSONArray().also { json ->
            sets.forEach { json.put(it.at - start).put(it.exercise).put(it.reps).put(it.kg) }
        })
        val warmups = sets.indices.filter { sets[it].warmup }
        if (warmups.isNotEmpty()) put("warmups", JSONArray(warmups))
    }
}.toString()

fun workoutFromJson(text: String): Workout {
    val json = JSONObject(text)
    val start = json.getLong("start")
    val pauses = json.optJSONArray("pauses") ?: JSONArray()
    val warmups = json.optJSONArray("warmups")?.let { all -> (0 until all.length()).map(all::getInt) }.orEmpty()
    val guessed = json.optJSONArray("guessed")?.let { all -> (0 until all.length()).map { start + all.getLong(it) } }.orEmpty()
    return Workout(
        sport = Sport.valueOf(json.getString("sport")),
        start = start,
        end = json.getLong("end"),
        pauses = (0 until pauses.length() - 1 step 2).map {
            Pause(start + pauses.getLong(it), start + pauses.getLong(it + 1))
        },
        heartRate = json.readings("heartRate", start),
        cadence = json.readings("cadence", start),
        rowing = json.optJSONObject("rowing")?.let {
            Rowing(
                it.getInt("level"), it.getInt("strokes"), it.getDouble("forceKg"),
                it.getDouble("strokeMetres"), it.getInt("watts"), it.getInt("metres"),
            )
        },
        kcal = if (json.has("kcal")) json.getInt("kcal") else null,
        weightKg = if (json.has("weightKg")) json.getDouble("weightKg") else null,
        inHealth = json.optBoolean("inHealth"),
        track = json.optJSONArray("track")?.let { track ->
            (0 until track.length() - 3 step 4).map {
                Point(
                    start + track.getLong(it), track.getDouble(it + 1), track.getDouble(it + 2),
                    if (track.isNull(it + 3)) null else track.getDouble(it + 3),
                )
            }
        }.orEmpty(),
        barometer = json.optBoolean("barometer"),
        weather = json.optJSONArray("weather")?.let { Weather(it.getDouble(0), it.getInt(1), it.getDouble(2)) },
        givenMetres = if (json.has("givenMetres")) json.getInt("givenMetres") else null,
        imported = json.optBoolean("imported"),
        speed = json.readings("speed", start),
        power = json.readings("power", start),
        oxygen = json.readings("oxygen", start),
        steps = if (json.has("steps")) json.getInt("steps") else null,
        marks = json.optJSONArray("marks")?.let { marks ->
            (0 until marks.length() - 1 step 2).map {
                val at = start + marks.getLong(it)
                Mark(at, marks.getString(it + 1).takeIf { name -> name.isNotEmpty() }?.let(Effort::valueOf), at in guessed)
            }
        }.orEmpty(),
        rallies = json.optString("rallies"),
        felt = if (json.has("felt")) json.getInt("felt").coerceIn(1, 4) else null,
        plan = if (json.has("plan")) json.getString("plan") else null,
        note = json.optString("note"),
        drills = drillsFrom(json.optJSONArray("drills"), start),
        strokes = json.optJSONArray("strokes")?.let { all -> (0 until all.length()).map { start + all.getLong(it) } }.orEmpty(),
        sets = json.optJSONArray("sets")?.let { sets ->
            (0 until sets.length() - 3 step 4).map {
                LiftSet(start + sets.getLong(it), sets.getString(it + 1), sets.getInt(it + 2), sets.getDouble(it + 3), it / 4 in warmups)
            }
        }.orEmpty(),
    )
}

/**
 * The workout as a TCX file, which Strava takes at strava.com/upload/select. Segments become laps.
 * Without [guesses] an estimated distance stays out.
 */
fun Workout.toTcx(guesses: Boolean): String = buildString {
    fun time(at: Long) = Instant.ofEpochMilli(at).toString()
    val told = !distanceIsGuess || guesses
    val sportName = when (sport) {
        Sport.BIKE, Sport.CYCLING -> "Biking"
        Sport.RUNNING -> "Running"
        else -> "Other"
    }
    append("""<?xml version="1.0" encoding="UTF-8"?>""")
    append("""<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"><Activities>""")
    append("""<Activity Sport="$sportName"><Id>${time(start)}</Id>""")
    val beats = heartRate.associate { it.at / 1000 to it.value }
    val turns = cadence.associate { it.at / 1000 to it.value }
    val covered = covered()
    val places = track.withIndex().associateBy { it.value.at / 1000 }
    val moments = (beats.keys + turns.keys + places.keys + start / 1000 + end / 1000).sorted()
    val laps = parts().ifEmpty { listOf(Part(null, start, end, seconds, metres, null)) }
    laps.forEachIndexed { index, lap ->
        val last = index == laps.lastIndex
        append("""<Lap StartTime="${time(lap.from)}"><TotalTimeSeconds>${lap.seconds}</TotalTimeSeconds>""")
        append("<DistanceMeters>${if (told) lap.metres ?: 0 else 0}</DistanceMeters>")
        append("<Calories>${(kcal ?: 0) * lap.seconds / seconds.coerceAtLeast(1)}</Calories>")
        append("<Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod><Track>")
        moments.filter { it >= lap.from / 1000 && (last || it < lap.to / 1000) }.forEach { second ->
            append("<Trackpoint><Time>${time(second * 1000)}</Time>")
            places[second]?.let { (at, place) ->
                append("<Position><LatitudeDegrees>${place.lat}</LatitudeDegrees>")
                append("<LongitudeDegrees>${place.lon}</LongitudeDegrees></Position>")
                place.alt?.let { append("<AltitudeMeters>%.1f</AltitudeMeters>".format(Locale.ROOT, it)) }
                append("<DistanceMeters>%.1f</DistanceMeters>".format(Locale.ROOT, covered[at]))
            }
            beats[second]?.let { append("<HeartRateBpm><Value>$it</Value></HeartRateBpm>") }
            turns[second]?.let { append("<Cadence>${it.coerceAtMost(254)}</Cadence>") }
            append("</Trackpoint>")
        }
        append("</Track></Lap>")
    }
    append("</Activity></Activities></TrainingCenterDatabase>")
}
