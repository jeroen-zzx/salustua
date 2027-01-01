package io.github.jeroenzzx.salustua

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import kotlin.math.PI
import kotlin.math.cos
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
    private var strokes: StrokeSensor? = null
    private var told: List<Any?> = emptyList()
    private var toldAt = 0L
    private val voice by lazy { Voice(this) }
    private var plan: PlanRun? = null
    private var restedAfter = 0L
    private var still = false
    private var musicWaits = false
    private var lookedAt = 0L
    private val turns = Turns()
    private val heartWatch = HeartWatch()
    private val paceWatch = Watch()
    private val power by lazy { getSystemService(PowerManager::class.java) }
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
            if (now - lookedAt >= 1_000) {
                lookedAt = now
                along(live, now)
            }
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
            // Whoever started already needs no reminder.
            if (Counter.count.value != null) return
            val last = live.workout.sets.lastOrNull()?.takeIf { !it.warmup } ?: return
            val rest = live.rest(app.settings.restSeconds)
            if (rest > 0 && last.at > restedAfter && now - last.at >= rest * 1000L) {
                restedAfter = last.at
                val other = live.routine?.next(live.workout.sets)?.goal?.exercise?.takeIf { it != last.exercise }
                buzz(if (other == null) 1 else 2)
                if (speaks) voice.say(getString(R.string.rest_over) + other?.let { ". $it" }.orEmpty())
            }
        }
    }

    /** The news every so many kilometres or minutes, and a word when the heart rate or GPS needs one. */
    private fun along(live: Live, now: Long) {
        val sport = live.workout.sport
        val settings = app.settings
        if (live.pausedAt == null && run?.stoppedComing(now) == true) {
            buzz(3)
            if (settings.speakSplits(sport)) voice.say(getString(R.string.said_no_gps))
        }
        if (live.pausedAt != null) {
            heartWatch.reset()
            return paceWatch.reset()
        }
        val moved = live.moved(now)
        val beats = live.steadyHeartRate(now)
        val guard = settings.guard(sport)
        // A plan with hard and easy steps goes outside any limits, and says itself what to do.
        if (guard.on && live.plan == null && beats != null) when (heartWatch.feed(now, beats, moved, guard)) {
            Warning.TOO_HIGH -> warn(2, R.string.said_too_high, beats)
            Warning.TOO_LOW -> warn(1, R.string.said_too_low, beats)
            Warning.FINE -> voice.say(getString(R.string.said_fine, beats))
            null -> Unit
        } else {
            heartWatch.reset()
        }
        val pace = settings.paceGuard(sport)
        val speed = if (pace.on && live.plan == null && moved > PaceGuard.GETTING_GOING) live.workout.speedNow(now) else null
        if (speed == null) paceWatch.reset() else when (paceWatch.feed(now, pace.side(sport, speed), pace)) {
            Warning.TOO_HIGH -> warnPace(2, R.string.said_too_fast, sport, speed)
            Warning.TOO_LOW -> warnPace(1, R.string.said_too_slow, sport, speed)
            Warning.FINE -> voice.say(getString(R.string.said_pace_fine))
            null -> Unit
        }
        if (!settings.speakSplits(sport)) return
        val talk = settings.talk(sport)
        val soFar = live.until(now)
        val metres = if (talk.every.metres > 0 || talk.said.any { it !in INSIDE }) soFar.metres ?: 0 else 0
        val count = turns.due(talk.every, metres, moved / 1000) ?: return
        val news = talk.said.mapNotNull { news(it, soFar, metres, moved / 1000, talk.every.metres * count, talk.every.metres, beats) }
        // One by one, so that one that fails does not take the others along.
        news.forEach { voice.say(it) }
    }

    private fun warn(times: Int, text: Int, beats: Int) {
        buzz(times)
        voice.say(getString(text, beats))
    }

    private fun warnPace(times: Int, text: Int, sport: Sport, speed: Int) {
        buzz(times)
        voice.say(getString(text, if (sport.byPace) getString(R.string.pace_spoken, spoken(speed)) else getString(R.string.speed_spoken, speed / 10.0)))
    }

    /** [far] and [step] are the round distance that was just reached and how far that is from the one before, or 0. */
    private fun news(said: Said, workout: Workout, metres: Int, seconds: Long, far: Int, step: Int, beats: Int?): String? = when (said) {
        Said.DISTANCE -> getString(R.string.kilometres_spoken, if (far > 0) kilosText(far / 1000.0) else "%.1f".format(metres / 1000.0))
        Said.SPLIT -> if (step == 0) null else workout.lastStretch(far, step)?.let {
            if (step == 1000) getString(R.string.said_last_one, spoken(it.toInt()))
            else getString(R.string.said_last, if (step < 1000) getString(R.string.metres_spoken, step) else getString(R.string.kilometres_spoken, kilosText(step / 1000.0)), spoken(it.toInt()))
        }
        Said.PACE -> pace(metres, seconds)?.takeIf { it < 3600 }?.let { getString(R.string.said_pace, spoken(it)) }
        Said.SPEED -> if (metres < 50 || seconds == 0L) null else getString(R.string.said_speed, metres * 3.6 / seconds)
        Said.TIME -> getString(R.string.said_time_now, spoken(seconds.toInt()))
        Said.HEART -> beats?.let { getString(R.string.said_heart, it) }
        Said.STROKES -> workout.strokes.strokeRate(workout.end)?.let { getString(R.string.said_strokes, it) }
    }

    /** Over ten seconds, since a single beat says little. */
    private fun Live.steadyHeartRate(now: Long) = workout.heartRate.takeLast(30).filter { now - it.at < 10_000 }.average()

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

    /**
     * Brings the notification up to date: at once when something happened, and else every two seconds, or ten while the
     * screen is off and hardly anyone looks.
     */
    private fun tell(live: Live, now: Long) {
        val lit = power.isInteractive
        val workout = live.workout
        val rests = live.restUntil(now, app.settings.restSeconds) != null
        val news = listOf(live.pausedAt, workout.marks.lastOrNull(), live.plan?.at, workout.sets.size, workout.rallies, rests, lit, closed())
        if (news == told && now - toldAt < if (lit) 2_000 else 10_000) return
        told = news
        toldAt = now
        getSystemService(NotificationManager::class.java).notify(1, notification(live))
    }

    private fun spoken(seconds: Int): String = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.hours_spoken, it, it) },
        (seconds / 60 % 60).takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.minutes_spoken, it, it) },
        // Nobody waits for the seconds after an hour.
        (seconds % 60).takeIf { it > 0 && seconds < 3600 }?.let { getString(R.string.seconds_spoken, it) },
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
        if (sport.gps && mayLocate()) run = RunSensors(this, sport).apply { open() }
        val demo = intent?.getBooleanExtra(DEMO, false) == true && BuildConfig.DEBUG
        if (sport == Sport.ROWING && app.settings.countStrokes && !demo) strokes = StrokeSensor(this).apply { open() }
        handler.postDelayed(keepDraft, 30_000)
        handler.post(keepTime)
        if (demo) demo(sport)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        search?.cancel()
        voice.close()
        links?.forEach(SensorLink::close)
        run?.close()
        strokes?.close()
        Counter.finish()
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
    private fun demo(sport: Sport) {
        var second = 0
        val rower = Strokes()
        val tick = object : Runnable {
            override fun run() {
                second++
                Band.heartRate(Band.packet(0x1e, (128 + 14 * sin(second / 14.0) + 3 * sin(second / 3.0)).roundToInt()))?.let { Recorder.heartRate(it, strap = false) }
                // About 80 turns per minute, in halves as the standard has it, with 25 km/h and 120 watts.
                val turns = (164 + 10 * sin(second / 9.0)).roundToInt().toByte()
                val packet = byteArrayOf(0x44, 0, 0xc4.toByte(), 0x09, turns, 0, 120, 0)
                if (sport != Sport.ROWING) ExerciseBike.data(packet)?.let { Recorder.pedals(it.cadence, it.speed, it.power) }
                // A thigh that swings 24 times a minute.
                else for (part in 0 until 25) {
                    val tilt = 0.7 - 0.5 * cos(2 * PI * 0.4 * (second + part / 25.0))
                    val at = System.currentTimeMillis() - 1_000 + part * 40
                    Recorder.strokes(rower.feed(at, 0f, sin(tilt).toFloat() * 9.8f, cos(tilt).toFloat() * 9.8f))
                }
                if (second == 5) Recorder.oxygen(97)
                Recorder.steps(1_000 + second * 2)
                handler.postDelayed(this, 1_000)
            }
        }
        Recorder.link("Demo", LinkState.CONNECTED)
        handler.post(tick)
    }

    private fun notification(live: Live?): Notification {
        getSystemService(NotificationManager::class.java).run {
            // That one was silent by its importance, and then phones may leave it off the lock screen.
            deleteNotificationChannel("measuring")
            createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )

        fun button(action: String, title: Int) =
            Notification.Action.Builder(null, getString(title), order(this, action)).build()

        val now = System.currentTimeMillis()
        val paused = live?.pausedAt != null
        val moved = live?.moved(now) ?: 0
        val sport = live?.workout?.sport
        val title = getString(sport?.title ?: R.string.notification)
        val shared = app.settings.lockInfo
        val glance = live?.takeIf { shared || !closed() }?.let { app.glance(it, now) }
        val until = glance?.restUntil
        val segment = button(SEGMENT, if (live?.plan != null) R.string.next_step else R.string.new_segment)

        fun builder() = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pulse)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(!paused)
            .setWhen(until ?: (now - moved))
            .setUsesChronometer(!paused)
            .setChronometerCountDown(until != null)
            .addAction(button(PAUSE, if (paused) R.string.resume else R.string.pause))
            .addAction(button(STOP, R.string.stop))
            .apply { if (sport?.phases == true && !paused) addAction(segment) }

        val plain = builder().setContentTitle(title).setContentText(getString(if (paused) R.string.paused else R.string.notification))
        if (glance == null) return plain.build()
        return builder()
            .setContentTitle(glance.title)
            .setContentText(glance.facts.joinToString(" · ") { it.text }.ifEmpty { title })
            .setStyle(Notification.BigTextStyle().bigText(glance.facts.joinToString("\n") { "${it.name}: ${it.text.removePrefix(it.name).trim()}" }.ifEmpty { title }))
            .setSubText(title)
            .setVisibility(if (shared) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(plain.build())
            .apply {
                // A place of its own at the top of the lock screen and in the status bar, on phones that have that.
                // By its name, since Android only has a word for it from 36.1.
                if (Build.VERSION.SDK_INT >= 36) addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            }
            .build()
    }

    /** Whether the lock screen is on. */
    private fun closed() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    companion object {
        private const val CHANNEL = "workout"

        /** What can be said without knowing how far it went. */
        private val INSIDE = setOf(Said.TIME, Said.HEART, Said.STROKES)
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
            Counter.finish()
            Recorder.end(context)
            context.stopService(Intent(context, MeasureService::class.java))
        }
    }
}
