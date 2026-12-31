package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class CountStep { READY, WAITING, COUNTING, DONE }

/** A set that the phone counts. [goal] is how many it should be, or null for as many as possible. */
data class Count(
    val move: Move, val exercise: String, val goal: Int?, val kg: Double = 0.0, val step: CountStep = CountStep.READY,
    val reps: Int = 0, val startsAt: Long = 0, val lastAt: Long = 0,
)

/** Counts during a strength workout, also with the screen off. Everything happens on the main thread. */
@SuppressLint("StaticFieldLeak") // Only the application itself is kept.
object Counter : SensorEventListener {
    private val state = MutableStateFlow<Count?>(null)
    val count: StateFlow<Count?> = state

    private val handler = Handler(Looper.getMainLooper())
    private var app: SalustuaApp? = null
    private var voice: Voice? = null
    private var dark: PowerManager.WakeLock? = null
    private var situps = SitUps()
    private var pullups = PullUps()
    private var gravity: FloatArray? = null

    /** Quiet for this long means the set is over. */
    private const val OVER = 10_000L
    private const val NOTHING = 60_000L

    fun open(move: Move, exercise: String, goal: Int?, kg: Double = 0.0) {
        state.value = Count(move, exercise, goal?.takeIf { it > 0 }, kg)
    }

    /** Starts counting down, or goes on with a set that was stopped too soon. */
    fun begin(context: Context) {
        val now = state.value ?: return
        val app = context.app.also { app = it }
        val wait = if (now.move == Move.PULLUP) 10 else 5
        state.value = now.copy(step = CountStep.WAITING, startsAt = System.currentTimeMillis() + wait * 1_000)
        situps = SitUps()
        pullups = PullUps()
        gravity = null
        voice?.close()
        voice = Voice(app)
        voice?.say(app.resources.getQuantityString(R.plurals.count_begins, wait, wait))
        if (now.move != Move.PUSHUP) {
            val sensors = app.getSystemService(SensorManager::class.java)
            // Someone sits up slowly enough to go by the plain sensor, which does not lag behind.
            val types = if (now.move == Move.SITUP) listOf(Sensor.TYPE_ACCELEROMETER) else listOf(Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION)
            for (type in types) {
                val sensor = sensors.getDefaultSensor(type)
                if (sensor == null) Recorder.log("No sensor $type") else sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            // Against the chest or in a pocket the screen goes off, as it does during a call, so nothing is touched by mistake.
            val power = app.getSystemService(PowerManager::class.java)
            if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                dark = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "salustua:counting").apply { acquire(20 * 60_000L) }
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = state.value ?: return
            val at = System.currentTimeMillis()
            if (now.step == CountStep.WAITING && at >= now.startsAt) {
                state.value = now.copy(step = CountStep.COUNTING, lastAt = at)
                app?.let { voice?.say(it.getString(R.string.count_go), now = true) }
                voice?.buzz()
            } else if (now.step == CountStep.COUNTING && at - now.lastAt > if (now.reps > 0) OVER else NOTHING) {
                stop()
                return
            }
            handler.postDelayed(this, 200)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = state.value ?: return
        val (x, y, z) = event.values
        if (event.sensor.type == Sensor.TYPE_GRAVITY) {
            gravity = floatArrayOf(x, y, z)
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            // Over about a fifth of a second, so a jolt is not a sit-up.
            val before = gravity ?: event.values
            val calm = FloatArray(3) { before[it] + 0.1f * (event.values[it] - before[it]) }
            gravity = calm
            if (situps.feed(calm[0], calm[1], calm[2])) one()
        } else if (now.move == Move.PULLUP) {
            val down = gravity ?: return
            val length = sqrt(down[0] * down[0] + down[1] * down[1] + down[2] * down[2])
            if (length < 1) return
            val up = (x * down[0] + y * down[1] + z * down[2]) / length.toDouble()
            // Back on the ground: whatever follows is a phone that is taken out of a pocket.
            if (now.reps > 0 && sqrt(x * x + y * y + z * z) > LANDING && now.step == CountStep.COUNTING) return stop()
            if (pullups.feed(event.timestamp / 1_000_000, up)) one()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** A nose on the screen. */
    fun touched() {
        val now = state.value ?: return
        if (now.move == Move.PUSHUP && System.currentTimeMillis() - now.lastAt >= 500) one()
    }

    private fun one() {
        val now = state.value?.takeIf { it.step == CountStep.COUNTING } ?: return
        val reps = now.reps + 1
        state.value = now.copy(reps = reps, lastAt = System.currentTimeMillis())
        val app = app ?: return
        if (app.settings.countAloud) voice?.say(if (reps == now.goal) app.getString(R.string.count_reached, reps) else "$reps", now = true)
        if (reps == now.goal) voice?.buzz()
    }

    fun stop() {
        val now = state.value ?: return
        release()
        if (now.step == CountStep.COUNTING) app?.let {
            voice?.say(it.resources.getQuantityString(R.plurals.count_done, now.reps, now.reps), now = true)
        }
        state.value = now.copy(step = CountStep.DONE)
    }

    private fun release() {
        handler.removeCallbacks(tick)
        app?.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        dark?.takeIf { it.isHeld }?.release()
        dark = null
    }

    fun save(reps: Int) {
        val now = state.value ?: return
        if (reps > 0) Recorder.lifted(now.exercise, reps, now.kg)
        close()
    }

    fun close() {
        release()
        // It may still be telling how many there were.
        val old = voice
        voice = null
        handler.postDelayed({ old?.close() }, 3_000)
        state.value = null
    }

    /** The workout ends, so what was counted goes along with it. */
    fun finish() {
        val now = state.value ?: return
        save(if (now.step == CountStep.READY) 0 else now.reps)
    }
}
