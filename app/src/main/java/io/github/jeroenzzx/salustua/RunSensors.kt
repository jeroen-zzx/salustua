package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.altitude.AltitudeConverter
import android.media.AudioAttributes
import android.os.Looper
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Position, air pressure and the voice while running. Everything happens on the main thread. */
class RunSensors(private val context: Context, private val sport: Sport) : LocationListener, SensorEventListener {
    private val app = context.app
    private val locations = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val barometer: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val autoPause = AutoPause()
    private var pressure: Float? = null
    private var voice: TextToSpeech? = null
    private var spoken = 0
    private var fixes = 0
    private var offsets = 0
    private var weatherAsked = false
    private var closed = false

    /** A minute of news every kilometre would be too much on a bike. */
    private val spokenStep = if (sport == Sport.CYCLING) 5 else 1
    private val fastest = if (sport == Sport.CYCLING) 30.0 else 12.5

    @SuppressLint("MissingPermission") // The start button asks for it, and the service checks it.
    fun open() {
        Recorder.log("Barometer: ${barometer?.name}")
        barometer?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        if (LocationManager.GPS_PROVIDER in locations.allProviders) {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000, 0f, this, Looper.getMainLooper())
        } else {
            Recorder.log("No GPS")
        }
        if (app.settings.speakSplits) {
            voice = TextToSpeech(context) { status ->
                if (status != TextToSpeech.SUCCESS) return@TextToSpeech Recorder.log("No voice: $status")
                voice?.language = Locale.getDefault()
                voice?.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
            }
        }
    }

    fun close() {
        closed = true
        locations.removeUpdates(this)
        sensors.unregisterListener(this)
        voice?.shutdown()
        Recorder.log("Places received: $fixes")
    }

    override fun onSensorChanged(event: SensorEvent) {
        val new = event.values[0]
        // A gust of wind is not a hill.
        pressure = pressure?.let { it + 0.1f * (new - it) } ?: new
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onProviderDisabled(provider: String) = Recorder.place(PlaceState.OFF)

    override fun onProviderEnabled(provider: String) = Recorder.place(PlaceState.SEARCHING)

    override fun onLocationChanged(location: Location) {
        fixes++
        val live = Recorder.live.value?.takeIf { it.running } ?: return
        Recorder.place(if (location.accuracy <= 25) PlaceState.GOOD else PlaceState.VAGUE)
        val now = System.currentTimeMillis()

        if (live.pausedAt != null && !live.autoPaused) {
            autoPause.reset()
            return
        }
        if (app.settings.autoPause && location.hasSpeed() && live.workout.track.isNotEmpty()) {
            if (!live.autoPaused && live.pausedAt == null && autoPause.isPaused) autoPause.reset() // Resumed by hand.
            when (val change = autoPause.feed(now, location.speed)) {
                null -> Unit
                -1L -> Recorder.resume()
                else -> Recorder.pause(from = change, auto = true)
            }
        }
        if (Recorder.live.value?.pausedAt != null) return

        if (location.hasSpeed() && location.accuracy <= 25) Recorder.groundSpeed(location.speed)
        val height = pressure?.let { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, it).toDouble() }
        // The barometer knows differences well but not the level of the sea. GPS supplies that.
        if (location.hasAltitude() && location.accuracy <= 25 && offsets < 30) {
            offsets++
            seaLevel(location, height)
        }
        val alt = if (barometer != null) height else location.altitude.takeIf { location.hasAltitude() }
        val point = Point(now, location.latitude, location.longitude, alt)
        if (!acceptable(live.workout.track.lastOrNull(), point, location.accuracy, fastest)) return
        Recorder.point(point, barometer != null)
        weather(point)
        speak()
    }

    /** GPS measures from an ellipsoid, which lies some forty metres off sea level in the Netherlands. */
    private fun seaLevel(location: Location, height: Double?) {
        val copy = Location(location)
        app.scope.launch {
            try {
                withContext(Dispatchers.IO) { AltitudeConverter().addMslAltitudeToLocation(context, copy) }
            } catch (e: Exception) {
                Recorder.log("Sea level: $e")
                return@launch
            }
            if (closed || !copy.hasMslAltitude()) return@launch
            Recorder.altitudeOffset(copy.mslAltitudeMeters - (height ?: copy.altitude))
        }
    }

    private fun weather(point: Point) {
        if (weatherAsked || !app.settings.online) return
        weatherAsked = true
        app.scope.launch {
            try {
                Recorder.weather(withContext(Dispatchers.IO) { Online.weather(point) })
            } catch (e: Exception) {
                Recorder.log("Weather: $e")
            }
        }
    }

    private fun speak() {
        val workout = Recorder.live.value?.workout ?: return
        val kilometres = workout.covered().last().toInt() / 1000
        if (kilometres < spoken + spokenStep) return
        spoken = kilometres
        val seconds = workout.splits()[kilometres - 1].seconds.toInt()
        val average = workout.metres?.let { it * 3.6 / workout.copy(end = System.currentTimeMillis()).seconds.coerceAtLeast(1) }
        val text = if (sport == Sport.CYCLING) {
            context.getString(R.string.spoken_speed, kilometres, average)
        } else {
            context.getString(R.string.spoken_split, kilometres, seconds / 60, seconds % 60)
        }
        voice?.speak(text, TextToSpeech.QUEUE_ADD, null, "split")
    }
}
