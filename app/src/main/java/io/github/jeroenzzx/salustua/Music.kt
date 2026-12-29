package io.github.jeroenzzx.salustua

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * Android shows what other apps play only to an app that may see notifications. This does nothing with those, and the
 * manifest asks Android not to pass any on in the first place.
 */
class MusicAccess : NotificationListenerService()

/** What plays, as far as the app that plays it tells. Times in milliseconds, [length] 0 when there is no end. */
class Song(
    val title: String, val by: String, val art: Bitmap?, private val at: Long, private val since: Long,
    private val speed: Float, val length: Long, val seeks: Boolean,
) {
    /** [clock] as in [SystemClock.elapsedRealtime]. */
    fun position(clock: Long) = (at + ((clock - since) * speed).toLong()).coerceIn(0, length.coerceAtLeast(0))
}

/** [song] is null without access, or when no app has anything ready. */
class Sound(val playing: Boolean, val song: Song? = null)

/** The keys for whatever app plays music or video. Without access they work like those on a headset. */
class Music(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    val access = ComponentName(context, MusicAccess::class.java)

    val allowed get() = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(access)

    private fun players(): List<MediaController> = try {
        if (allowed) sessions.getActiveSessions(access) else emptyList()
    } catch (_: SecurityException) {
        emptyList() // Taken away just now.
    }

    private fun List<MediaController>.current() = find { it.playbackState?.isActive == true } ?: firstOrNull()

    private fun audible() = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    /** Keeps up with what plays for as long as someone looks. */
    val sound: Flow<Sound> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        var all = emptyList<MediaController>()
        fun tell() {
            val current = all.current()
            trySend(if (current == null) Sound(audible()) else Sound(current.playbackState?.isActive == true, current.song()))
        }
        val changes = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = tell()
            override fun onMetadataChanged(metadata: MediaMetadata?) = tell()
        }
        fun follow(new: List<MediaController>) {
            all.forEach { it.unregisterCallback(changes) }
            all = new
            all.forEach { it.registerCallback(changes, handler) }
            tell()
        }
        val others = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
        val heard = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = tell()
        }
        try {
            if (allowed) sessions.addOnActiveSessionsChangedListener(others, access, handler)
        } catch (_: SecurityException) {
        }
        audio.registerAudioPlaybackCallback(heard, handler)
        follow(players())
        awaitClose {
            sessions.removeOnActiveSessionsChangedListener(others)
            audio.unregisterAudioPlaybackCallback(heard)
            all.forEach { it.unregisterCallback(changes) }
        }
    }.conflate()

    private fun MediaController.song(): Song? {
        val about = metadata ?: return null
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { about.getString(it)?.takeIf(String::isNotBlank) }.orEmpty()
        val state = playbackState
        return Song(
            text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            about.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: about.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: about.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            state?.position ?: 0, state?.lastPositionUpdateTime ?: 0,
            if (state?.state == PlaybackState.STATE_PLAYING) state.playbackSpeed else 0f,
            about.getLong(MediaMetadata.METADATA_KEY_DURATION),
            (state?.actions ?: 0) and PlaybackState.ACTION_SEEK_TO != 0L,
        )
    }

    private fun press(key: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private fun tell(key: Int, order: MediaController.TransportControls.() -> Unit) {
        val current = players().current()
        if (current == null) press(key) else current.transportControls.order()
    }

    fun play() = tell(KeyEvent.KEYCODE_MEDIA_PLAY) { play() }

    /** False when there was nothing to pause. */
    fun pause(): Boolean {
        if (!audible()) return false
        tell(KeyEvent.KEYCODE_MEDIA_PAUSE) { pause() }
        return true
    }

    fun next() = tell(KeyEvent.KEYCODE_MEDIA_NEXT) { skipToNext() }

    fun previous() = tell(KeyEvent.KEYCODE_MEDIA_PREVIOUS) { skipToPrevious() }

    fun seek(to: Long) {
        players().current()?.transportControls?.seekTo(to)
    }
}

/** A link to a playlist or album. Only the web and Spotify's own kind, so a typed text never opens anything else. */
fun musicLink(text: String?): String? = text?.trim()?.takeIf {
    Regex("(https://[^/\\s]+\\.[^/\\s]+/\\S+|spotify:[a-zA-Z0-9:]+)").matches(it)
}

fun musicUri(text: String?): Uri? = musicLink(text)?.let(Uri::parse)
