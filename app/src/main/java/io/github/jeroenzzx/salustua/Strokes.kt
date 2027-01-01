package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import kotlin.math.acos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Counts strokes on a rowing machine by how a phone in a pocket tilts. With every stroke a thigh goes from upright to almost
 * flat and back, and a body leans forward and back. Which way the phone lies does not matter.
 *
 * Strokes look alike, and sitting down or taking out the phone does not. So nothing counts until there are [SURE] alike, and
 * then those count as well.
 */
class Strokes {
    private class Side(val at: Long, val swing: Double)

    /** Where the movement turned around last, when it left there, and the furthest it got from there since. */
    private var turn: FloatArray? = null
    private var leftAt = 0L
    private var far = FloatArray(3)
    private var farAt = 0L
    private var reach = 0.0

    /** Turning points that follow each other evenly. Two further on is the same side again. */
    private val run = mutableListOf<Side>()
    private var told = 0

    /** Which way is down for the phone at a moment in milliseconds. Gives the moments of strokes that were not counted yet. */
    fun feed(at: Long, x: Float, y: Float, z: Float): List<Long> {
        val length = sqrt(x * x + y * y + z * z)
        if (length < 1) return emptyList()
        val down = floatArrayOf(x / length, y / length, z / length)
        val from = turn
        if (from == null || at - maxOf(leftAt, farAt) > LONGEST) {
            begin(down, at)
            run.clear()
            told = 0
            return emptyList()
        }
        val away = angle(from, down)
        if (away < NEAR && reach < NEAR) leftAt = at
        if (away > reach) {
            reach = away
            far = down
            farAt = at
        } else if (reach >= SWING && angle(far, down) >= maxOf(NEAR, reach * 0.3)) {
            val side = Side(farAt, reach)
            val start = Side(leftAt, reach)
            begin(far, farAt)
            reach = angle(far, down)
            far = down
            farAt = at
            return turned(start, side)
        } else if (reach < SWING && at - leftAt > LONGEST) {
            begin(down, at)
        }
        return emptyList()
    }

    private fun begin(down: FloatArray, at: Long) {
        turn = down
        leftAt = at
        far = down
        farAt = at
        reach = 0.0
    }

    private fun turned(start: Side, side: Side): List<Long> {
        if (!goesOn(side)) {
            // The first half of a stroke that begins at rest. Half a movement before it drops out at the next turn.
            run.clear()
            told = 0
            run += start
            run += side
            return emptyList()
        }
        run += side
        val strokes = (run.size - 1) / 2
        if (strokes < SURE || strokes == told) return emptyList()
        val new = (told + 1..strokes).map { run[it * 2].at }
        told = strokes
        return new
    }

    private fun goesOn(side: Side): Boolean {
        if (run.isEmpty()) return false
        // The very first swing may have begun halfway.
        if (run.size == 2 && run[1].swing < 0.7 * side.swing) run.removeAt(0)
        if (side.at - run.last().at < SHORTEST / 4) return false
        val swings = run.drop(1).takeLast(6).map { it.swing }
        if (swings.isNotEmpty() && side.swing / swings.sorted()[swings.size / 2] !in 0.5..2.0) return false
        if (run.size < 2) return true
        val period = side.at - run[run.size - 2].at
        if (period !in SHORTEST..LONGEST) return false
        val periods = (maxOf(2, run.size - 6) until run.size).map { run[it].at - run[it - 2].at }
        return periods.isEmpty() || period / periods.sorted()[periods.size / 2].toDouble() in 0.6..1.7
    }

    private fun angle(a: FloatArray, b: FloatArray) =
        Math.toDegrees(acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).toDouble().coerceIn(-1.0, 1.0)))

    companion object {
        const val SURE = 3

        /** In degrees: the least that a stroke tilts the phone, and what counts as not having moved. */
        private const val SWING = 18.0
        private const val NEAR = 6.0

        /** In milliseconds, for 43 and 9 strokes a minute. A leg that walks is faster. */
        private const val SHORTEST = 1_400L
        private const val LONGEST = 6_500L
    }
}

/** Strokes per minute over the last few, or null when the last one was too long ago. */
fun List<Long>.strokeRate(now: Long): Int? {
    val last = takeLast(6).let { some -> some.drop(some.zipWithNext().indexOfLast { (a, b) -> b - a > STOPPED } + 1) }
    return if (last.size < 2 || now - last.last() > STOPPED) null else ((last.size - 1) * 60_000.0 / (last.last() - last.first())).roundToInt()
}

private const val STOPPED = 8_000L

/** Strokes per minute over the whole workout. */
fun Workout.strokeRates(): List<Reading> = strokes.indices.drop(1).mapNotNull { index ->
    strokes.subList(maxOf(0, index - 5), index + 1).strokeRate(strokes[index])?.let { Reading(strokes[index], it) }
}

/** With power and distance by the strokes counted so far, once the [level] is known. */
fun Workout.rowed(level: Int, profile: Profile) =
    if (sport != Sport.ROWING || rowing != null || level == 0 || strokes.isEmpty()) this else copy(rowing = row(level, strokes.size, seconds, profile))

/** What goes with [short], a part of this workout. Strokes that were typed in were all rowed before someone forgot to stop. */
fun Workout.rowingWithin(short: Workout): Pair<Int, Int>? = rowing?.let {
    it.level to if (strokes.isEmpty()) it.strokes else (it.strokes * short.strokes.size / strokes.size.toDouble()).roundToInt()
}

/** Follows the phone in a pocket during a workout, also with the screen off. */
class StrokeSensor(private val context: Context) : SensorEventListener {
    private val strokes = Strokes()
    private var calm: FloatArray? = null
    private var dark: PowerManager.WakeLock? = null

    @SuppressLint("WakelockTimeout") // Ends with the workout, which has a limit of its own.
    fun open() {
        val sensors = context.getSystemService(SensorManager::class.java)
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        Recorder.log("Strokes by ${sensor?.name}")
        if (sensor == null || !sensors.registerListener(this, sensor, 40_000)) return
        // In a pocket the screen goes off, as it does during a call, so nothing is touched by mistake.
        val power = context.getSystemService(PowerManager::class.java)
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            dark = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "salustua:strokes").apply { acquire() }
        }
    }

    fun close() {
        context.getSystemService(SensorManager::class.java).unregisterListener(this)
        dark?.takeIf { it.isHeld }?.release()
        dark = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = if (event.sensor.type == Sensor.TYPE_GRAVITY) event.values else {
            // Without a sensor of its own, gravity is what stays of the acceleration over half a second.
            val before = calm ?: event.values.copyOf()
            FloatArray(3) { before[it] + 0.1f * (event.values[it] - before[it]) }.also { calm = it }
        }
        val at = event.timestamp / 1_000_000
        val new = strokes.feed(at, value[0], value[1], value[2])
        // The sensor has a clock of its own.
        if (new.isNotEmpty()) Recorder.strokes(new.map { it + System.currentTimeMillis() - at })
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
