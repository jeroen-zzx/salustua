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
import kotlin.math.roundToInt
import kotlin.math.sin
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
    private var told: List<Any?> = emptyList()
    private var toldAt = 0L
    private val voice by lazy { Voice(this) }
    private var plan: PlanRun? = null
    private var restedAfter = 0L
    private var still = false
    private var musicWaits = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    private val keepDraft = object : Runnable {
        override fun run() {
            Recorder.saveDraft(this@MeasureService)
            handler.postDelayed(this, 30_000)
        }
    }

    /** The steps of a plan, and the rest between two sets. */
    private val keepTime = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 250)
            Recorder.keepUp()
            val live = Recorder.live.value?.takeIf { it.running } ?: return
            val now = System.currentTimeMillis()
            tell(live, now)
            holdMusic(live)
            val speaks = app.settings.speakTimer(live.workout.sport)
            if (live.plan != plan) {
                plan = live.plan
                live.plan?.let { run ->
                    val step = run.turn?.step
                    // Hard can be told from easy without looking.
                    buzz(if (step == null) 3 else if (step.effort == Effort.FAST) 2 else 1)
                    if (step == null) Recorder.plan(null)
                    if (speaks) voice.say(if (step == null) getString(R.string.timer_done) else spoken(step))
                }
            }
            val last = live.workout.sets.lastOrNull() ?: return
            val usual = app.settings.restSeconds
            val rest = live.routine?.restAfter(live.workout.sets, usual) ?: usual
            if (rest > 0 && last.at > restedAfter && now - last.at >= rest * 1000L) {
                restedAfter = last.at
                val other = live.routine?.next(live.workout.sets)?.goal?.exercise?.takeIf { it != last.exercise }
                buzz(if (other == null) 1 else 2)
                if (speaks) voice.say(getString(R.string.rest_over) + other?.let { ". $it" }.orEmpty())
            }
        }
    }

    /** On the phone, and a number of [times] on the band. */
    private fun buzz(times: Int) {
        voice.buzz()
        if (app.settings.buzzBand) Recorder.buzzBand?.invoke(times)
    }

    private fun spoken(step: Step): String = listOfNotNull(
        getString(step.effort.title),
        step.seconds?.let(::spoken) ?: step.metres?.let {
            if (it < 1000) getString(R.string.metres_spoken, it) else getString(R.string.kilometres_spoken, kilosText(it / 1000.0))
        },
    ).joinToString(", ")

    /** Not when a run pauses by itself: nobody wants silence at every traffic light. */
    private fun holdMusic(live: Live) {
        val now = live.pausedAt != null && !live.autoPaused
        if (now == still) return
        still = now
        if (now) {
            musicWaits = app.settings.pauseMusic && app.music.pause()
        } else if (musicWaits) {
            musicWaits = false
            app.music.play()
        }
    }

    private fun Live.freshHeartRate(now: Long) = workout.heartRate.lastOrNull()?.takeIf { now - it.at < 10_000 }?.value

    /** Brings the notification up to date: at once after a pause, and else every few seconds when something changed. */
    private fun tell(live: Live, now: Long) {
        val news = listOf(live.pausedAt, live.freshHeartRate(now), live.workout.marks.lastOrNull())
        if (news == told || news[0] == told.firstOrNull() && now - toldAt in 0..2_000) return
        told = news
        toldAt = now
        getSystemService(NotificationManager::class.java).notify(1, notification(live))
    }

    private fun spoken(seconds: Int): String = listOfNotNull(
        (seconds / 60).takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.minutes_spoken, it, it) },
        (seconds % 60).takeIf { it > 0 }?.let { getString(R.string.seconds_spoken, it) },
    ).joinToString(" ")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(Recorder.live.value), serviceTypes())
        if (intent?.action != null) {
            when (intent.action) {
                PAUSE -> if (Recorder.live.value?.pausedAt == null) Recorder.pause() else Recorder.resume()
                STOP -> stop(this)
                SEGMENT -> Recorder.segment()
            }
            // A button that was left over from a workout that is no longer there.
            if (links == null) stopSelf()
            return START_NOT_STICKY
        }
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
        if (sport.gps && mayLocate()) run = RunSensors(this, sport, voice).apply { open() }
        handler.postDelayed(keepDraft, 30_000)
        handler.post(keepTime)
        if (intent?.getBooleanExtra(DEMO, false) == true && BuildConfig.DEBUG) demo()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        search?.cancel()
        voice.close()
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
                Band.heartRate(Band.packet(0x1e, (128 + 14 * sin(second / 14.0) + 3 * sin(second / 3.0)).roundToInt()))?.let(Recorder::heartRate)
                // About 80 turns per minute, in halves as the standard has it, with 25 km/h and 120 watts.
                val turns = (164 + 10 * sin(second / 9.0)).roundToInt().toByte()
                val packet = byteArrayOf(0x44, 0, 0xc4.toByte(), 0x09, turns, 0, 120, 0)
                ExerciseBike.data(packet)?.let { Recorder.pedals(it.cadence, it.speed, it.power) }
                if (second == 5) Recorder.oxygen(97)
                Recorder.steps(1_000 + second * 2)
                handler.postDelayed(this, 1_000)
            }
        }
        Recorder.link("Demo", LinkState.CONNECTED)
        handler.post(tick)
    }

    private fun notification(live: Live?): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )

        fun button(action: String, title: Int) =
            Notification.Action.Builder(null, getString(title), order(this, action)).build()

        val now = System.currentTimeMillis()
        val paused = live?.pausedAt != null
        val moved = live?.moved(now) ?: 0
        val sport = live?.workout?.sport
        val details = listOfNotNull(
            if (paused) getString(R.string.paused) + " " + durationText(moved / 1000) else null,
            live?.freshHeartRate(now)?.let { getString(R.string.bpm, it) },
            live?.workout?.marks?.lastOrNull()?.effort?.let { getString(it.title) },
        ).joinToString(" · ")
        val segment = button(SEGMENT, if (live?.plan != null) R.string.next_step else R.string.new_segment)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pulse)
            .setContentTitle(getString(sport?.title ?: R.string.notification))
            .setContentText(details.ifEmpty { getString(R.string.notification) })
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Someone who locks the app does not want a heart rate on the lock screen either.
            .setVisibility(if (app.settings.lock) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .setShowWhen(!paused)
            .setWhen(now - moved)
            .setUsesChronometer(!paused)
            .addAction(button(PAUSE, if (paused) R.string.resume else R.string.pause))
            .addAction(button(STOP, R.string.stop))
            .apply { if (sport?.phases == true && !paused) addAction(segment) }
            .build()
    }

    companion object {
        private const val CHANNEL = "measuring"
        private const val DEMO = "demo"
        private const val SPORT = "sport"
        private const val PAUSE = "io.github.jeroenzzx.salustua.PAUSE"
        private const val SEGMENT = "io.github.jeroenzzx.salustua.SEGMENT"
        private const val STOP = "io.github.jeroenzzx.salustua.STOP"

        private fun order(context: Context, action: String) = PendingIntent.getService(
            context, 0, Intent(context, MeasureService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )

        /** Pauses, or goes on after a pause. */
        fun pauseIntent(context: Context) = order(context, PAUSE)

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
