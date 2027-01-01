package io.github.jeroenzzx.salustua

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

enum class PlaceState { SEARCHING, VAGUE, GOOD, OFF }

enum class LinkState { CONNECTING, CONNECTED, LOST, UNKNOWN }

/** A workout being recorded, or one that ended and still has to be saved. */
data class Live(
    val workout: Workout,
    val running: Boolean = true,
    val pausedAt: Long? = null,
    val autoPaused: Boolean = false,
    val place: PlaceState = PlaceState.SEARCHING,
    /** From the heights in the track to metres above the sea, and over how many readings that was averaged. */
    val offset: Double = 0.0,
    val offsets: Int = 0,
    val battery: Map<String, Int> = emptyMap(),
    /** Measured by the band before this workout or in between. */
    val earlierOxygen: Reading? = null,
    val oxygenBusy: Boolean = false,
    /** What the band counted since midnight at the last message. */
    val stepsToday: Int? = null,
    val links: Map<String, LinkState> = emptyMap(),
    /** How many of the chosen sensors were not found yet. */
    val lookingFor: Int = 0,
    val plan: PlanRun? = null,
    /** The exercises of a strength workout. */
    val routine: Routine? = null,
    /** Whether the last of the drills is what this is about now. */
    val drilling: Boolean = false,
    /** What the rowing machine is set to, or 0 when that is not known. */
    val level: Int = 0,
) {
    val drill get() = workout.drills.lastOrNull()?.takeIf { drilling }

    /** Seconds of rest after the last set, with [usual] for what does not say. */
    fun rest(usual: Int): Int {
        val drill = drill ?: return routine?.restAfter(workout.sets, usual) ?: usual
        val done = workout.setsOf(drill)
        return if (done.isEmpty() || drill.ready(done)) 0 else drill.kind?.rest ?: usual
    }

    /** As it would be when it ended at this moment. */
    fun until(now: Long) = if (!running) {
        workout
    } else {
        workout.copy(end = now, pauses = workout.pauses + listOfNotNull(pausedAt?.let { Pause(it, now) }))
    }

    /** Milliseconds from the start until [now], without the pauses. */
    fun moved(now: Long) = until(now).let { it.movingUntil(it.end) }

    /** Like [until], with the heights above the sea. */
    fun settled(now: Long) = until(now).let { workout ->
        if (!running || offsets == 0) workout
        else workout.copy(track = workout.track.map { it.copy(alt = it.alt?.plus(offset)) })
    }
}

/** The workout of this moment, shared by the service that records it and the screen that shows it. */
object Recorder {
    private val state = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = state

    /** What the service connects to when it starts. */
    var chosen: List<BluetoothDevice> = emptyList()

    /** Addresses of sensors that were chosen but not found when it started. */
    var missing: Set<String> = emptySet()

    /** Starts a measurement of oxygen, as long as a band is connected. */
    var measureOxygen: (() -> Unit)? = null

    /** What to follow from the start. */
    var planned: Plan? = null
    var routine: Routine? = null
    var drill: Drill? = null

    /** Makes a connected band vibrate a number of times. */
    var buzzBand: ((Int) -> Unit)? = null

    private var profile = Profile()
    private var source = HeartSource()
    private var logFile: File? = null

    private fun draft(context: Context) = File(context.filesDir, "draft.json")

    fun lastLog(context: Context) = File(context.filesDir, "logs").listFiles()?.maxByOrNull { it.name }

    fun begin(context: Context, sport: Sport) {
        val folder = File(context.filesDir, "logs").apply { mkdirs() }
        folder.listFiles()?.sortedByDescending { it.name }?.drop(9)?.forEach { it.delete() }
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        logFile = File(folder, "salustua-$name.txt")
        profile = context.app.settings.profile.value
        val now = System.currentTimeMillis()
        source = HeartSource()
        val live = Live(Workout(sport, now, now, plan = routine?.name), routine = routine, level = context.app.settings.rowingLevel)
        state.value = planned?.let { live.begun(it, now) } ?: live
        planned = null
        routine = null
        if (sport == Sport.STRENGTH) drill?.let(::drill)
        drill = null
        log("Salustua ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, $sport")
        saveDraft(context)
    }

    fun pause(from: Long = now(), auto: Boolean = false) = state.update {
        if (it?.running == true && it.pausedAt == null) it.copy(pausedAt = from, autoPaused = auto) else it
    }

    fun resume() = state.update { live ->
        val from = live?.pausedAt ?: return@update live
        live.copy(pausedAt = null, autoPaused = false, workout = live.workout.copy(pauses = live.workout.pauses + Pause(from, now())))
    }

    fun end(context: Context) {
        val live = state.value?.takeIf { it.running } ?: return
        val workout = live.settled(now())
        state.value = Live(workout, running = false)
        saveDraft(context)
        log("End: ${workout.heartRate.size} heart rates, ${workout.cadence.size} cadences, ${workout.strokes.size} strokes in ${workout.seconds} s")
    }

    /** After saving the workout, or throwing it away. */
    fun clear(context: Context) {
        draft(context).delete()
        state.value = null
    }

    /** Written now and then while recording, so a crash or an empty battery costs half a minute at most. */
    fun saveDraft(context: Context) {
        val live = state.value ?: return
        try {
            draft(context).writeSafely(live.settled(now()).toJson())
        } catch (e: Exception) {
            log("Draft not saved: $e")
        }
    }

    fun restore(context: Context) {
        val file = draft(context)
        if (state.value != null || !file.exists()) return
        try {
            state.value = Live(workoutFromJson(file.readText()), running = false)
        } catch (e: Exception) {
            Log.e("Salustua", "Draft is unreadable", e)
        }
    }

    fun heartRate(value: Int, strap: Boolean) {
        if (source.takes(strap, now())) add { it.copy(heartRate = it.heartRate + Reading(now(), value)) }
    }

    /** The first ones are told a little late, so some may be from before a pause. */
    fun strokes(at: List<Long>) = add { workout ->
        val from = workout.pauses.lastOrNull()?.to ?: workout.start
        workout.copy(strokes = workout.strokes + at.filter { it >= from })
    }

    fun level(level: Int) = state.update { it?.copy(level = level) }

    /** What a bike sensor says at one moment: turns per minute, km/h and watts. */
    fun pedals(cadence: Int?, speed: Double? = null, power: Int? = null) = add { workout ->
        val at = now()
        val perTurn = profile.metresPerTurn ?: Profile.METRES_PER_TURN.takeIf { speed == null }
        val kmh = if (perTurn != null) cadence?.let { it * perTurn * 0.06 } else speed
        workout.copy(
            cadence = if (cadence == null) workout.cadence else workout.cadence + Reading(at, cadence),
            // Outside GPS knows better.
            speed = if (kmh == null || workout.sport.gps) workout.speed
            else workout.speed + Reading(at, (kmh * 10).roundToInt()),
            power = if (power == null) workout.power else workout.power + Reading(at, power),
        )
    }

    fun groundSpeed(metresPerSecond: Float) =
        add { it.copy(speed = it.speed + Reading(now(), (metresPerSecond * 36).roundToInt())) }

    /** Also during a pause: that is when there is time to measure it. */
    fun oxygen(value: Int) = state.update {
        if (it?.running != true) return@update it
        it.copy(workout = it.workout.copy(oxygen = it.workout.oxygen + Reading(now(), value)))
    }

    fun earlierOxygen(reading: Reading) = state.update { it?.copy(earlierOxygen = reading) }

    fun oxygenBusy(busy: Boolean) = state.update { it?.copy(oxygenBusy = busy) }

    fun battery(name: String, level: Int) = state.update { it?.copy(battery = it.battery + (name to level)) }

    /** The band counts from midnight, so only the difference belongs to the workout. */
    fun steps(today: Int) = state.update { live ->
        if (live?.running != true) return@update live
        val new = (today - (live.stepsToday ?: today)).coerceAtLeast(0)
        val steps = (live.workout.steps ?: 0) + if (live.pausedAt == null) new else 0
        live.copy(stepsToday = today, workout = live.workout.copy(steps = steps))
    }

    fun mark(effort: Effort, guessed: Boolean = false) = state.update {
        if (it?.running == true) it.copy(workout = it.workout.marked(now(), effort, guessed)) else it
    }

    fun segment() = state.update { if (it?.running == true) it.nextSegment(now()) else it }

    /** Takes back the last segment that was begun by hand. */
    fun undoSegment() = state.update {
        if (it?.running == true && it.plan == null) it.copy(workout = it.workout.copy(marks = it.workout.marks.dropLast(1))) else it
    }

    /** Follows a [plan] from now on, or stops doing so without one. */
    fun plan(plan: Plan?) = state.update { live ->
        if (live?.running != true) live else if (plan == null) live.copy(plan = null) else live.begun(plan, now())
    }

    fun keepUp() = state.update { if (it?.running == true) it.keptUp(now()) else it }

    fun routine(routine: Routine?) = state.update {
        if (it?.running == true) it.copy(routine = routine, workout = it.workout.copy(plan = routine?.name)) else it
    }

    fun lifted(exercise: String, reps: Int, kg: Double, warmup: Boolean = false) = state.update {
        if (it?.running == true) it.copy(workout = it.workout.copy(sets = it.workout.sets + LiftSet(now(), exercise, reps, kg, warmup))) else it
    }

    /** Something to do of push-ups and the like from now on, or nothing any more. */
    fun drill(drill: Drill?) = state.update {
        if (it?.running != true) it else if (drill == null) it.copy(drilling = false)
        else it.copy(drilling = true, workout = it.workout.copy(drills = it.workout.drills + drill.copy(at = now())))
    }

    /** The sets as they are after a correction. */
    fun sets(sets: List<LiftSet>) = state.update { it?.copy(workout = it.workout.copy(sets = sets)) }

    fun undoSet() = state.update { it?.copy(workout = it.workout.copy(sets = it.workout.sets.dropLast(1))) }

    /** [winner] is 1 for us and 2 for them, or null to take the last point back. */
    fun rally(winner: Int?) = state.update {
        if (it?.running != true) return@update it
        val rallies = it.workout.rallies
        it.copy(workout = it.workout.copy(rallies = if (winner == null) rallies.dropLast(1) else rallies + winner))
    }

    fun point(point: Point, barometer: Boolean) =
        add { it.copy(track = it.track + point, barometer = barometer) }

    fun place(place: PlaceState) = state.update { if (it?.place == place) it else it?.copy(place = place) }

    fun altitudeOffset(offset: Double) = state.update {
        it?.copy(offset = (it.offset * it.offsets + offset) / (it.offsets + 1), offsets = it.offsets + 1)
    }

    fun lookingFor(count: Int) {
        log("Looking for $count more")
        state.update { it?.copy(lookingFor = count) }
    }

    fun weather(weather: Weather) = state.update { it?.copy(workout = it.workout.copy(weather = weather)) }

    fun link(name: String, link: LinkState) {
        log("$name: $link")
        state.update { it?.copy(links = it.links + (name to link)) }
    }

    private fun now() = System.currentTimeMillis()

    private fun add(change: (Workout) -> Workout) = state.update {
        if (it?.running == true && it.pausedAt == null) it.copy(workout = change(it.workout)) else it
    }

    @Synchronized
    fun log(line: String) {
        logFile?.appendText("${Instant.now()} $line\n")
    }
}
