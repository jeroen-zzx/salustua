package io.github.jeroenzzx.salustua

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cbrt
import kotlin.math.roundToInt

/** The first three can be recorded here, the others only come from imported files. */
enum class Sport { BIKE, ROWING, RUNNING, WALKING, CYCLING, OTHER }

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
) {
    val id get() = start
    val seconds get() = ((end - start - pauses.sumOf { it.to - it.from }) / 1000).coerceAtLeast(0)
    val metres: Int? by lazy { rowing?.metres ?: covered().lastOrNull()?.roundToInt() ?: givenMetres }
}

fun List<Reading>.average(): Int? = if (isEmpty()) null else (sumOf { it.value.toLong() } / size.toDouble()).roundToInt()

enum class Sex { MALE, FEMALE, UNSAID }

data class Profile(
    val weightKg: Double? = null,
    val heightCm: Int? = null,
    val birthYear: Int? = null,
    val sex: Sex = Sex.UNSAID,
    val strokeMetres: Double = 1.2,
    /** Pull on the handle per level, in kilos, as a luggage scale shows it. Only the levels that were measured. */
    val forceKg: Map<Int, Double> = emptyMap(),
) {
    fun force(level: Int) = forceKg[level] ?: guessedForce(level)

    companion object {
        const val LEVELS = 10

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
}.toString()

fun workoutFromJson(text: String): Workout {
    val json = JSONObject(text)
    val start = json.getLong("start")
    val pauses = json.optJSONArray("pauses") ?: JSONArray()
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
    )
}

/** The workout as a TCX file, which Strava takes at strava.com/upload/select. */
fun Workout.toTcx(withDistance: Boolean): String = buildString {
    fun time(at: Long) = Instant.ofEpochMilli(at).toString()
    val metres = if (rowing == null || withDistance) metres ?: 0 else 0
    val sportName = when (sport) {
        Sport.BIKE, Sport.CYCLING -> "Biking"
        Sport.RUNNING -> "Running"
        else -> "Other"
    }
    append("""<?xml version="1.0" encoding="UTF-8"?>""")
    append("""<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"><Activities>""")
    append("""<Activity Sport="$sportName"><Id>${time(start)}</Id>""")
    append("""<Lap StartTime="${time(start)}"><TotalTimeSeconds>$seconds</TotalTimeSeconds>""")
    append("<DistanceMeters>$metres</DistanceMeters><Calories>${kcal ?: 0}</Calories>")
    append("<Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod><Track>")
    val beats = heartRate.associate { it.at / 1000 to it.value }
    val turns = cadence.associate { it.at / 1000 to it.value }
    val covered = covered()
    val places = track.withIndex().associateBy { it.value.at / 1000 }
    (beats.keys + turns.keys + places.keys + start / 1000 + end / 1000).sorted().forEach { second ->
        append("<Trackpoint><Time>${time(second * 1000)}</Time>")
        places[second]?.let { (index, place) ->
            append("<Position><LatitudeDegrees>${place.lat}</LatitudeDegrees>")
            append("<LongitudeDegrees>${place.lon}</LongitudeDegrees></Position>")
            place.alt?.let { append("<AltitudeMeters>%.1f</AltitudeMeters>".format(Locale.ROOT, it)) }
            append("<DistanceMeters>%.1f</DistanceMeters>".format(Locale.ROOT, covered[index]))
        }
        beats[second]?.let { append("<HeartRateBpm><Value>$it</Value></HeartRateBpm>") }
        turns[second]?.let { append("<Cadence>${it.coerceAtMost(254)}</Cadence>") }
        append("</Trackpoint>")
    }
    append("</Track></Lap></Activity></Activities></TrainingCenterDatabase>")
}
