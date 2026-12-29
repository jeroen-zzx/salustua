package io.github.jeroenzzx.salustua

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class SalustuaApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val settings by lazy { Settings(this) }
    val workouts by lazy { WorkoutStore(File(filesDir, "workouts")) }
    val health by lazy { HealthStore(this, workouts, settings) }

    override fun onCreate() {
        super.onCreate()
        Recorder.restore(this)
    }
}

val Context.app get() = applicationContext as SalustuaApp

fun File.writeSafely(text: String) {
    val file = AtomicFile(this)
    val stream = file.startWrite()
    try {
        stream.write(text.toByteArray())
        file.finishWrite(stream)
    } catch (e: Exception) {
        file.failWrite(stream)
        throw e
    }
}

/** One file per workout. */
class WorkoutStore(private val folder: File) {
    private val state = MutableStateFlow(load())
    val all: StateFlow<List<Workout>> = state

    private fun load() = folder.listFiles { file -> file.extension == "json" }.orEmpty().mapNotNull { file ->
        try {
            workoutFromJson(file.readText())
        } catch (e: Exception) {
            Log.e("Salustua", "Skipping ${file.name}", e) // The file stays, so a later version may still read it.
            null
        }
    }.sortedByDescending { it.start }

    private fun file(id: Long) = File(folder, "$id.json")

    fun save(workout: Workout) = save(listOf(workout))

    @Synchronized
    fun save(workouts: List<Workout>) {
        folder.mkdirs()
        workouts.forEach { file(it.id).writeSafely(it.toJson()) }
        val ids = workouts.mapTo(HashSet()) { it.id }
        state.value = (state.value.filter { it.id !in ids } + workouts).sortedByDescending { it.start }
    }

    @Synchronized
    fun delete(id: Long) {
        file(id).delete()
        state.value = state.value.filter { it.id != id }
    }
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val profileState = MutableStateFlow(load())
    val profile: StateFlow<Profile> = profileState

    /** Workouts that end after this moment go to Health Connect by themselves; null when that is off. */
    var autoHealthSince: Long?
        get() = prefs.getLong("autoHealthSince", 0).takeIf { it > 0 }
        set(value) = prefs.edit { if (value == null) remove("autoHealthSince") else putLong("autoHealthSince", value) }

    var shareRowingDistance: Boolean
        get() = prefs.getBoolean("shareRowingDistance", false)
        set(value) = prefs.edit { putBoolean("shareRowingDistance", value) }

    private fun flag(name: String, default: Boolean) = prefs.getBoolean(name, default)

    var autoPause: Boolean
        get() = flag("autoPause", true)
        set(value) = prefs.edit { putBoolean("autoPause", value) }

    var speakSplits: Boolean
        get() = flag("speakSplits", true)
        set(value) = prefs.edit { putBoolean("speakSplits", value) }

    /** Map and weather. Off until asked for, since it tells others roughly where a run was. */
    var online: Boolean
        get() = flag("online", false)
        set(value) = prefs.edit { putBoolean("online", value) }

    /** Ask for a fingerprint, face or the phone's own lock. */
    var lock: Boolean
        get() = flag("lock", false)
        set(value) = prefs.edit { putBoolean("lock", value) }

    /** In padel the point at deuce usually decides. */
    var goldenPoint: Boolean
        get() = flag("goldenPoint", true)
        set(value) = prefs.edit { putBoolean("goldenPoint", value) }

    /** Per week. */
    var goalMinutes: Int
        get() = prefs.getInt("goalMinutes", 150)
        set(value) = prefs.edit { putInt("goalMinutes", value) }

    var goalWorkouts: Int
        get() = prefs.getInt("goalWorkouts", 3)
        set(value) = prefs.edit { putInt("goalWorkouts", value) }

    /** The meters for a sport, separately for the cover screen and unfolded. */
    fun meters(sport: Sport, wide: Boolean) =
        prefs.getString("meters-${sport.name}-$wide", null)?.let(::tilesFrom) ?: usualTiles(sport, wide)

    fun saveMeters(sport: Sport, wide: Boolean, tiles: List<Tile>?) = prefs.edit {
        val name = "meters-${sport.name}-$wide"
        if (tiles == null) remove(name) else putString(name, tiles.asText())
    }

    var lastSport: Sport
        get() = Sport.entries.find { it.name == prefs.getString("lastSport", null) } ?: Sport.BIKE
        set(value) = prefs.edit { putString("lastSport", value.name) }

    /** Addresses of the sensors that were used last. */
    var sensors: Set<String>
        get() = prefs.getStringSet("sensors", null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("sensors", value) }

    fun save(profile: Profile) {
        prefs.edit {
            clearProfile()
            profile.weightKg?.let { putString("weightKg", it.toString()) }
            profile.heightCm?.let { putInt("heightCm", it) }
            profile.birthYear?.let { putInt("birthYear", it) }
            profile.metresPerTurn?.let { putString("metresPerTurn", it.toString()) }
            profile.maxHeartRate?.let { putInt("maxHeartRate", it) }
            putString("sex", profile.sex.name)
            putString("strokeMetres", profile.strokeMetres.toString())
            profile.forceKg.forEach { (level, force) -> putString("force$level", force.toString()) }
        }
        profileState.value = profile
    }

    private fun android.content.SharedPreferences.Editor.clearProfile() {
        (listOf("weightKg", "heightCm", "birthYear", "metresPerTurn", "maxHeartRate") + (1..Profile.LEVELS).map { "force$it" }).forEach(::remove)
    }

    private fun number(name: String) = prefs.getString(name, null)?.toDoubleOrNull()

    private fun load() = Profile(
        weightKg = number("weightKg"),
        heightCm = prefs.getInt("heightCm", 0).takeIf { it > 0 },
        birthYear = prefs.getInt("birthYear", 0).takeIf { it > 0 },
        sex = Sex.entries.find { it.name == prefs.getString("sex", null) } ?: Sex.UNSAID,
        strokeMetres = number("strokeMetres") ?: Profile().strokeMetres,
        metresPerTurn = number("metresPerTurn"),
        maxHeartRate = prefs.getInt("maxHeartRate", 0).takeIf { it > 0 },
        forceKg = (1..Profile.LEVELS).mapNotNull { level -> number("force$level")?.let { level to it } }.toMap(),
    )
}
