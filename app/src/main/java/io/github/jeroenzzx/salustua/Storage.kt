package io.github.jeroenzzx.salustua

import android.net.Uri
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import org.json.JSONException
import org.json.JSONObject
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
    val backup by lazy { AutoBackup(this) }
    val music by lazy { Music(this) }

    /** What heart rates mean per sport, worked out again whenever a workout or setting changes. Empty without an age. */
    val limits: StateFlow<Map<Sport, Limits>> by lazy {
        combine(workouts.all, settings.profile, settings.hearts) { all, profile, hearts ->
            val now = System.currentTimeMillis()
            val highest = highest(profile, all, now) ?: return@combine emptyMap()
            Sport.entries.associateWith { limits(it, all, highest, hearts.getValue(it), now) }
        }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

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

class Settings(private val app: Context) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val profileState = MutableStateFlow(load())
    val profile: StateFlow<Profile> = profileState
    private val heartState = MutableStateFlow(loadHearts())
    val hearts: StateFlow<Map<Sport, Heart>> = heartState

    private fun loadHearts() = Sport.entries.associateWith { Heart.from(text("heart-${it.name}")) }

    fun save(sport: Sport, heart: Heart) {
        prefs.edit { putString("heart-${sport.name}", heart.asText()) }
        heartState.value = loadHearts()
    }

    private fun text(name: String): String? = prefs.getString(name, null)

    /** Until there are any, the interval timers of before that were changed. */
    var plans: List<Plan>
        get() = if (prefs.contains("plans")) plansFrom(text("plans")) else Sport.entries.mapNotNull {
            Plan.fromOldTimer(app.getString(R.string.usual_plan), it, text("plan-${it.name}"))
        }
        set(value) = prefs.edit { putString("plans", value.asText()) }

    /** At most one for each of the exercises that the phone can count. */
    var challenges: List<Challenge>
        get() = challengesFrom(text("challenges"))
        set(value) = prefs.edit { putString("challenges", value.asText()) }

    /** Say every push-up and the like that is counted. */
    var countAloud: Boolean
        get() = flag("countAloud", true)
        set(value) = prefs.edit { putBoolean("countAloud", value) }

    /** Count strokes on the rowing machine with the phone in a pocket. */
    var countStrokes: Boolean
        get() = flag("countStrokes", true)
        set(value) = prefs.edit { putBoolean("countStrokes", value) }

    /** What the rowing machine was set to last, or 0 when that was never said. */
    var rowingLevel: Int
        get() = prefs.getInt("rowingLevel", 0).coerceIn(0, Profile.LEVELS)
        set(value) = prefs.edit { putInt("rowingLevel", value) }

    /** Name of the plan or routine to start with: empty for none, or null when that was never chosen. */
    fun chosenPlan(sport: Sport): String? = text("chosen-${sport.name}")

    fun chosenPlan(sport: Sport, name: String?) = prefs.edit { putString("chosen-${sport.name}", name) }

    /** Whether the explanation at the first start was seen. Whoever set something before there was one needs none. */
    var welcomed: Boolean
        get() = prefs.all.isNotEmpty()
        set(value) = prefs.edit { putBoolean("welcomed", value) }

    /** Whether a band vibrates along with the phone. */
    var buzzBand: Boolean
        get() = flag("buzzBand", true)
        set(value) = prefs.edit { putBoolean("buzzBand", value) }

    var routines: List<Routine>
        get() = routinesFrom(text("routines"))
        set(value) = prefs.edit { putString("routines", value.asText()) }

    /** Seconds between two sets, or 0 for no reminder. */
    var restSeconds: Int
        get() = prefs.getInt("restSeconds", 90)
        set(value) = prefs.edit { putInt("restSeconds", value) }

    /** Where backups go by themselves, or null when they don't. */
    var backupFolder: Uri?
        get() = text("backupFolder")?.let(Uri::parse)
        set(value) = prefs.edit { putString("backupFolder", value?.toString()) }

    /** The day of the last backup, or [AutoBackup.FAILED]. */
    var backupResult: String?
        get() = text("backupResult")
        set(value) = prefs.edit { putString("backupResult", value) }

    /**
     * The settings that make sense on another phone too. Not the sensors, the lock, or what sends something out: those
     * are for whoever holds that phone to decide.
     */
    fun export(): String = JSONObject().also { json ->
        prefs.all.forEach { (name, value) -> if (MOVES.matches(name) && value != null) json.put(name, value) }
        looks.getString("look", null)?.let { json.put("look", it) }
    }.toString()

    /** Takes over what was not set here yet. */
    fun import(text: String) {
        val json = JSONObject(text)
        prefs.edit {
            json.keys().asSequence().filter { MOVES.matches(it) && !prefs.contains(it) }.forEach { name ->
                val number = name in setOf("goalMinutes", "goalWorkouts", "restSeconds", "rowingLevel")
                when (val value = json.get(name)) {
                    is Int -> if (number) putInt(name, value.coerceIn(0, 10_000))
                    is Boolean -> if (FLAGS.matches(name)) putBoolean(name, value)
                    is String -> if (!number && !FLAGS.matches(name)) putString(name, value)
                }
            }
        }
        if (!looks.contains("look")) json.optString("look").takeIf { it.isNotEmpty() }?.let { looks.edit { putString("look", it) } }
        heartState.value = loadHearts()
    }

    private val looks get() = app.getSharedPreferences("look", Context.MODE_PRIVATE)

    /** Workouts that end after this moment go to Health Connect by themselves; null when that is off. */
    var autoHealthSince: Long?
        get() = prefs.getLong("autoHealthSince", 0).takeIf { it > 0 }
        set(value) = prefs.edit { if (value == null) remove("autoHealthSince") else putLong("autoHealthSince", value) }

    var shareRowingDistance: Boolean
        get() = prefs.getBoolean("shareRowingDistance", false)
        set(value) = prefs.edit { putBoolean("shareRowingDistance", value) }

    private fun flag(name: String, default: Boolean) = prefs.getBoolean(name, default)

    /** Without a choice for this sport, the one from when there was a single one for all of them. */
    private fun flag(name: String, sport: Sport) = flag("$name-${sport.name}", flag(name, true))

    private fun set(name: String, sport: Sport, on: Boolean) = prefs.edit { putBoolean("$name-${sport.name}", on) }

    fun autoPause(sport: Sport) = flag("autoPause", sport)

    fun autoPause(sport: Sport, on: Boolean) = set("autoPause", sport, on)

    /** Whether something is said along the way. Inside, that started out as off. */
    fun speakSplits(sport: Sport) = flag("speakSplits-${sport.name}", sport.gps && flag("speakSplits", true))

    fun talk(sport: Sport) = Talk.from(text("talk-${sport.name}"), sport)

    fun talk(sport: Sport, talk: Talk) = prefs.edit { putString("talk-${sport.name}", talk.asText()) }

    fun guard(sport: Sport) = Guard.from(text("guard-${sport.name}"))

    fun guard(sport: Sport, guard: Guard) = prefs.edit { putString("guard-${sport.name}", guard.asText()) }

    fun paceGuard(sport: Sport) = PaceGuard.from(text("pace-${sport.name}"), sport)

    fun paceGuard(sport: Sport, guard: PaceGuard) = prefs.edit { putString("pace-${sport.name}", guard.asText()) }

    var barbell: Barbell
        get() = Barbell.from(text("barbell"))
        set(value) = prefs.edit { putString("barbell", value.asText()) }

    /** Whether an exercise goes with a barbell, or null when that was never said. */
    fun withBar(exercise: String): Boolean? = bars().let { if (it.has(exercise)) it.optBoolean(exercise) else null }

    fun withBar(exercise: String, on: Boolean) = prefs.edit { putString("bars", bars().put(exercise, on).toString()) }

    private fun bars() = try {
        JSONObject(text("bars") ?: "{}")
    } catch (_: JSONException) {
        JSONObject()
    }

    /** The map on the screen of a workout. */
    var liveMap: Boolean
        get() = flag("liveMap", true)
        set(value) = prefs.edit { putBoolean("liveMap", value) }

    /** That map above the meters instead of below them. */
    var mapFirst: Boolean
        get() = flag("mapFirst", false)
        set(value) = prefs.edit { putBoolean("mapFirst", value) }

    /** The question about using the battery was put off. */
    var batteryLater: Boolean
        get() = flag("batteryLater", false)
        set(value) = prefs.edit { putBoolean("batteryLater", value) }

    fun speakSplits(sport: Sport, on: Boolean) = set("speakSplits", sport, on)

    /** Say what comes next in a plan, or that the rest between sets is over. */
    fun speakTimer(sport: Sport) = flag("speakTimer", sport)

    fun speakTimer(sport: Sport, on: Boolean) = set("speakTimer", sport, on)

    /** Keys for music on the screen of a workout. */
    var musicKeys: Boolean
        get() = flag("musicKeys", true)
        set(value) = prefs.edit { putBoolean("musicKeys", value) }

    /** Music and video wait along when a workout is paused by hand. */
    var pauseMusic: Boolean
        get() = flag("pauseMusic", false)
        set(value) = prefs.edit { putBoolean("pauseMusic", value) }

    /** Go on in a small window when another app comes up during a workout. */
    var smallWindow: Boolean
        get() = flag("smallWindow", false)
        set(value) = prefs.edit { putBoolean("smallWindow", value) }

    /** The chosen apps, or null when nothing was ever chosen. */
    fun apps(kind: Kind): List<String>? = text("apps-${kind.name}")?.split(',')?.filter { it.isNotEmpty() }

    fun apps(kind: Kind, ids: List<String>) = prefs.edit { putString("apps-${kind.name}", ids.joinToString(",")) }

    fun musicLink(sport: Sport): String? = musicLink(text("music-${sport.name}"))

    fun musicLink(sport: Sport, link: String?) = prefs.edit { putString("music-${sport.name}", link) }

    /** Map and weather. Off until asked for, since it tells others roughly where a run was. */
    var online: Boolean
        get() = flag("online", false)
        set(value) = prefs.edit { putBoolean("online", value) }

    /** Ask for a fingerprint, face or the phone's own lock. */
    var lock: Boolean
        get() = flag("lock", false)
        set(value) = prefs.edit { putBoolean("lock", value) }

    /** Whether the lock screen may show how a workout goes. Whoever locks the app has to ask for it. */
    var lockInfo: Boolean
        get() = flag("lockInfo", !lock)
        set(value) = prefs.edit { putBoolean("lockInfo", value) }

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

    private companion object {
        val FLAGS = Regex("(shareRowingDistance|goldenPoint|buzzBand|musicKeys|pauseMusic|smallWindow|liveMap|mapFirst|countAloud|countStrokes|(autoPause|speakSplits|speakTimer)(-[A-Z]+)?)")
        val MOVES = Regex("(${FLAGS.pattern}|goalMinutes|goalWorkouts|restSeconds|rowingLevel|lastSport|routines|plans|barbell|bars|challenges|(heart|plan|music|apps|talk|guard|pace)-[A-Z]+|meters-[A-Z]+-(true|false))")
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
