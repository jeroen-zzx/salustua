package io.github.jeroenzzx.salustua

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/** Keeps measuring with the screen off. */
class MeasureService : Service() {
    private var links: List<SensorLink> = emptyList()
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Recorder.measurement.value?.running == true) return START_NOT_STICKY
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "salustua:measuring")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        Recorder.begin(this)
        links = Recorder.chosen.map { SensorLink(this, it) }
        links.forEach(SensorLink::open)
        if (intent?.getBooleanExtra(DEMO, false) == true && BuildConfig.DEBUG) demo()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        links.forEach(SensorLink::close)
        Recorder.end()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    /** Made-up packets, for the emulator, which has no Bluetooth sensors. */
    private fun demo() {
        val meter = CadenceMeter()
        var second = 0
        val tick = object : Runnable {
            override fun run() {
                second++
                Band.heartRate(Band.packet(0x1e, 110 + second % 20))?.let(Recorder::heartRate)
                val time = second * 1024 and 0xffff
                val turns = second * 4 / 3
                val packet = byteArrayOf(
                    2, turns.toByte(), (turns shr 8).toByte(), time.toByte(), (time shr 8).toByte(),
                )
                CyclingSensor.crank(packet)?.let { meter.update(it, System.currentTimeMillis()) }?.let(Recorder::cadence)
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
            .build()
    }

    companion object {
        private const val CHANNEL = "measuring"
        private const val DEMO = "demo"

        fun start(context: Context, demo: Boolean = false) {
            context.startForegroundService(Intent(context, MeasureService::class.java).putExtra(DEMO, demo))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MeasureService::class.java))
        }
    }
}
