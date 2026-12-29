package io.github.jeroenzzx.salustua

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps measuring with the screen off. */
class MeasureService : Service() {
    private var links: List<SensorLink>? = null
    private var search: Job? = null
    private var run: RunSensors? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    private val keepDraft = object : Runnable {
        override fun run() {
            Recorder.saveDraft(this@MeasureService)
            handler.postDelayed(this, 30_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(), serviceTypes())
        if (Recorder.live.value != null) {
            // Every start has to be answered with a notification.
            if (links == null) stopSelf()
            return START_NOT_STICKY
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "salustua:measuring")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        val sport = Sport.valueOf(intent?.getStringExtra(SPORT) ?: Sport.BIKE.name)
        Recorder.begin(this, sport)
        links = Recorder.chosen.map { SensorLink(this, it) }
        links?.forEach(SensorLink::open)
        if (Recorder.missing.isNotEmpty()) lookFor(Recorder.missing)
        if (sport.gps && mayLocate()) run = RunSensors(this, sport).apply { open() }
        handler.postDelayed(keepDraft, 30_000)
        if (intent?.getBooleanExtra(DEMO, false) == true && BuildConfig.DEBUG) demo()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        search?.cancel()
        links?.forEach(SensorLink::close)
        run?.close()
        Recorder.end(this)
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    /** A bike sensor sleeps until the pedals turn, which is often after the start. So it may still join for a while. */
    private fun lookFor(missing: Set<String>) {
        if (!may(Manifest.permission.BLUETOOTH_SCAN) || !may(Manifest.permission.BLUETOOTH_CONNECT)) return
        val wanted = missing.toMutableSet()
        Recorder.lookingFor(wanted.size)
        search = app.scope.launch {
            try {
                withTimeoutOrNull(5 * 60_000L) {
                    searchSensors(this@MeasureService).first { found ->
                        found.filter { wanted.remove(it.device.address) }.forEach {
                            val link = SensorLink(this@MeasureService, it.device)
                            links = links.orEmpty() + link
                            link.open()
                        }
                        Recorder.lookingFor(wanted.size)
                        wanted.isEmpty()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Recorder.log("Search: $e")
            }
            Recorder.lookingFor(0)
        }
    }

    private fun may(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun mayLocate() = may(Manifest.permission.ACCESS_FINE_LOCATION)

    /** Android refuses a type without the permission that goes with it. */
    private fun serviceTypes(): Int {
        var types = 0
        if (may(Manifest.permission.BLUETOOTH_CONNECT)) types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (mayLocate()) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        return types
    }

    /** Made-up packets, for the emulator, which has no Bluetooth sensors. */
    private fun demo() {
        var second = 0
        val tick = object : Runnable {
            override fun run() {
                second++
                Band.heartRate(Band.packet(0x1e, 110 + second % 20))?.let(Recorder::heartRate)
                // 25 km/h, 80 turns per minute and 120 watts.
                val packet = byteArrayOf(0x44, 0, 0xc4.toByte(), 0x09, 160.toByte(), 0, 120, 0)
                ExerciseBike.data(packet)?.let { Recorder.pedals(it.cadence, it.speed, it.power) }
                if (second == 5) Recorder.oxygen(97)
                Recorder.steps(1_000 + second * 2)
                handler.postDelayed(this, 1_000)
            }
        }
        Recorder.link("Demo", LinkState.CONNECTED)
        handler.post(tick)
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pulse)
            .setContentTitle(getString(R.string.notification))
            .setContentIntent(open)
            .setOngoing(true)
            .setUsesChronometer(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "measuring"
        private const val DEMO = "demo"
        private const val SPORT = "sport"

        fun start(context: Context, sport: Sport, demo: Boolean = false) {
            context.startForegroundService(
                Intent(context, MeasureService::class.java).putExtra(SPORT, sport.name).putExtra(DEMO, demo),
            )
        }

        fun stop(context: Context) {
            Recorder.end(context)
            context.stopService(Intent(context, MeasureService::class.java))
        }
    }
}
