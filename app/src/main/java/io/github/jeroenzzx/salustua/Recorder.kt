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

enum class LinkState { CONNECTING, CONNECTED, LOST, UNKNOWN }

/** A workout being recorded, or one that ended and still has to be saved. */
data class Live(
    val workout: Workout,
    val running: Boolean = true,
    val pausedAt: Long? = null,
    val links: Map<String, LinkState> = emptyMap(),
) {
    /** As it would be when it ended at this moment. */
    fun until(now: Long) = if (!running) {
        workout
    } else {
        workout.copy(end = now, pauses = workout.pauses + listOfNotNull(pausedAt?.let { Pause(it, now) }))
    }
}

/** The workout of this moment, shared by the service that records it and the screen that shows it. */
object Recorder {
    private val state = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = state

    /** What the service connects to when it starts. */
    var chosen: List<BluetoothDevice> = emptyList()

    private var logFile: File? = null

    private fun draft(context: Context) = File(context.filesDir, "draft.json")

    fun lastLog(context: Context) = File(context.filesDir, "logs").listFiles()?.maxByOrNull { it.name }

    fun begin(context: Context, sport: Sport) {
        val folder = File(context.filesDir, "logs").apply { mkdirs() }
        folder.listFiles()?.sortedByDescending { it.name }?.drop(9)?.forEach { it.delete() }
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        logFile = File(folder, "salustua-$name.txt")
        val now = System.currentTimeMillis()
        state.value = Live(Workout(sport, now, now))
        log("Salustua ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, $sport")
        saveDraft(context)
    }

    fun pause() = state.update { if (it?.running == true && it.pausedAt == null) it.copy(pausedAt = now()) else it }

    fun resume() = state.update { live ->
        val from = live?.pausedAt ?: return@update live
        live.copy(pausedAt = null, workout = live.workout.copy(pauses = live.workout.pauses + Pause(from, now())))
    }

    fun end(context: Context) {
        val live = state.value?.takeIf { it.running } ?: return
        val workout = live.until(now())
        state.value = Live(workout, running = false)
        saveDraft(context)
        log("End: ${workout.heartRate.size} heart rates, ${workout.cadence.size} cadences in ${workout.seconds} s")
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
            draft(context).writeSafely(live.until(now()).toJson())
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

    fun heartRate(value: Int) = add { it.copy(heartRate = it.heartRate + Reading(now(), value)) }

    fun cadence(value: Int) = add { it.copy(cadence = it.cadence + Reading(now(), value)) }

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
