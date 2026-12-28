package io.github.jeroenzzx.salustua

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

data class Reading(val at: Long, val value: Int)

data class Stats(val count: Int, val average: Int, val longestGapSeconds: Int)

/** The gap also counts from the start of the measurement, and up to its end. */
fun stats(readings: List<Reading>, start: Long, end: Long): Stats? {
    if (readings.isEmpty()) return null
    val moments = listOf(start) + readings.map { it.at } + end
    return Stats(
        count = readings.size,
        average = readings.sumOf { it.value } / readings.size,
        longestGapSeconds = (moments.zipWithNext { a, b -> b - a }.max() / 1000).toInt(),
    )
}

enum class LinkState { CONNECTING, CONNECTED, LOST, UNKNOWN }

data class Measurement(
    val start: Long,
    val end: Long? = null,
    val heartRate: List<Reading> = emptyList(),
    val cadence: List<Reading> = emptyList(),
    val power: List<Reading> = emptyList(),
    val speed: List<Reading> = emptyList(),
    val links: Map<String, LinkState> = emptyMap(),
) {
    val running get() = end == null
}

/** The measurement of this moment, shared by the service that makes it and the screen that shows it. */
object Recorder {
    private val state = MutableStateFlow<Measurement?>(null)
    val measurement: StateFlow<Measurement?> = state

    /** What the service connects to when it starts. */
    var chosen: List<BluetoothDevice> = emptyList()

    var logFile: File? = null
        private set

    fun begin(context: Context) {
        val folder = File(context.filesDir, "logs").apply { mkdirs() }
        folder.listFiles()?.sortedByDescending { it.name }?.drop(9)?.forEach { it.delete() }
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        logFile = File(folder, "salustua-$name.txt")
        state.value = Measurement(System.currentTimeMillis())
        log("Salustua ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
    }

    fun end() {
        if (state.value?.running != true) return
        state.update { it?.copy(end = System.currentTimeMillis()) }
        val done = state.value ?: return
        val end = done.end ?: return
        log("Heart rate: ${stats(done.heartRate, done.start, end)}")
        log("Cadence: ${stats(done.cadence, done.start, end)}")
        log("Power: ${stats(done.power, done.start, end)}")
        log("Speed: ${stats(done.speed, done.start, end)}")
        log("End")
    }

    fun heartRate(value: Int) = add { it.copy(heartRate = it.heartRate + Reading(System.currentTimeMillis(), value)) }

    fun cadence(value: Int) = add { it.copy(cadence = it.cadence + Reading(System.currentTimeMillis(), value)) }

    fun bike(data: ExerciseBike.Data) {
        val now = System.currentTimeMillis()
        add {
            it.copy(
                cadence = it.cadence + listOfNotNull(data.cadence?.let { value -> Reading(now, value) }),
                power = it.power + listOfNotNull(data.power?.let { value -> Reading(now, value) }),
                speed = it.speed + listOfNotNull(data.speed?.let { value -> Reading(now, value.roundToInt()) }),
            )
        }
    }

    fun link(name: String, link: LinkState) {
        log("$name: $link")
        add { it.copy(links = it.links + (name to link)) }
    }

    private fun add(change: (Measurement) -> Measurement) =
        state.update { if (it?.running == true) change(it) else it }

    @Synchronized
    fun log(line: String) {
        logFile?.appendText("${Instant.now()} $line\n")
    }
}
