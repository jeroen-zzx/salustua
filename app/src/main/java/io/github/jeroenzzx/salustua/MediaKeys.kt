package io.github.jeroenzzx.salustua

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** Music of any app, without leaving the workout. */
@Composable
fun MusicKeys(sport: Sport) = Panel(stringResource(R.string.music)) {
    val context = LocalContext.current
    val music = context.app.music
    val sound by remember { music.sound }.collectAsStateWithLifecycle(Sound(false))
    val song = sound.song
    if (song != null && song.title.isNotEmpty()) Row(
        Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        val art = remember(song.art) { song.art?.asImageBitmap() }
        if (art != null) Image(art, null, Modifier.size(64.dp).clip(Fold.Corner), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (song.by.isNotEmpty()) Text(song.by, color = Fold.Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (song != null && song.length > 0) Along(song, music::seek)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        IconKey(Icons.Previous, stringResource(R.string.previous_song), Modifier.weight(1f)) { music.previous() }
        val playing = sound.playing
        IconKey(
            if (playing) Icons.Pause else Icons.Play,
            stringResource(if (playing) R.string.music_pause else R.string.music_play), Modifier.weight(1f),
        ) { if (playing) music.pause() else music.play() }
        IconKey(Icons.Next, stringResource(R.string.next_song), Modifier.weight(1f)) { music.next() }
    }
    val player = remember { context.chosenApps(Kind.MUSIC).firstOrNull() }
    val list = remember { musicUri(context.app.settings.musicLink(sport)) }
    if (player != null || list != null) Loose {
        if (list != null) QuietButton(stringResource(R.string.open_playlist), {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, list).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.app_not_opened, Toast.LENGTH_LONG).show()
            }
        })
        if (player != null) QuietButton(stringResource(R.string.open_app, player.name), { context.openApp(player.id) })
    }
}

/** How far the song is. A tap goes to that place, when the player allows it. */
@Composable
private fun Along(song: Song, onSeek: (Long) -> Unit) = Column {
    var at by remember(song) { mutableLongStateOf(song.position(SystemClock.elapsedRealtime())) }
    LaunchedEffect(song) {
        while (true) {
            at = song.position(SystemClock.elapsedRealtime())
            delay(500)
        }
    }
    val part = at / song.length.toFloat()
    val about = stringResource(R.string.place_in_song)
    Box(
        Modifier.fillMaxWidth().height(if (song.seeks) 48.dp else 12.dp).semantics {
            contentDescription = about
            progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
            if (song.seeks) setProgress { onSeek((it * song.length).toLong()); true }
        }.then(
            if (!song.seeks) Modifier else Modifier.pointerInput(song.length) {
                detectTapGestures { onSeek((it.x / size.width * song.length).toLong()) }
            },
        ),
        Alignment.Center,
    ) { Gauge(part) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(durationText(at / 1000), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
        Text(durationText(song.length / 1000), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    }
}

/** Something to watch on a machine that stays where it is. */
@Composable
fun VideoKeys(onOpen: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val wide = isWide()
    val apps = remember { activity.chosenApps(Kind.VIDEO) }
    Panel(stringResource(R.string.video)) {
        if (apps.isEmpty()) Text(stringResource(R.string.no_video_apps), color = Fold.Quiet)
        else Loose {
            apps.forEach {
                SecondaryButton(it.name, {
                    onOpen()
                    SmallWindow.beside(activity, it.id, wide)
                })
            }
        }
        QuietButton(stringResource(R.string.open_small), { SmallWindow.open(activity) })
    }
}

/** The settings for both. */
@Composable
fun MediaSettings() {
    val context = LocalContext.current
    val settings = context.app.settings
    Panel(stringResource(R.string.music)) {
        Flag(R.string.show_music, settings.musicKeys) { settings.musicKeys = it }
        Hairline()
        Flag(R.string.pause_music, settings.pauseMusic, R.string.pause_music_note) { settings.pauseMusic = it }
        Hairline()
        var allowed by remember { mutableStateOf(context.app.music.allowed) }
        // Given or taken away in the settings of the phone.
        LifecycleResumeEffect(Unit) {
            allowed = context.app.music.allowed
            onPauseOrDispose { }
        }
        Text(stringResource(R.string.song_access))
        Text(stringResource(if (allowed) R.string.song_access_given else R.string.song_access_note), color = Fold.Quiet)
        SecondaryButton(stringResource(if (allowed) R.string.song_access_change else R.string.song_access_give), { context.askForSongs() })
    }
    AppChoice(Kind.MUSIC, R.string.music_app)
    AppChoice(Kind.VIDEO, R.string.video_apps)
    Panel(stringResource(R.string.small_window)) {
        Text(stringResource(R.string.small_window_note), color = Fold.Quiet)
        Flag(R.string.small_window_leaving, settings.smallWindow) { settings.smallWindow = it }
    }
}

private fun Context.askForSongs() = try {
    startActivity(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, app.music.access.flattenToString()),
    )
} catch (_: ActivityNotFoundException) {
    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
}

/** One app for music, as many as wanted for video. */
@Composable
private fun AppChoice(kind: Kind, title: Int) = Panel(stringResource(title)) {
    val context = LocalContext.current
    val (apps, fitting) = remember { context.appsFor(kind) }
    var chosen by remember { mutableStateOf(context.chosenApps(kind).map { it.id }.let { if (kind == Kind.MUSIC) it.take(1) else it }) }
    var all by rememberSaveable { mutableStateOf(false) }
    val shown = if (all) apps else apps.filterIndexed { index, it -> index < fitting || it.id in chosen }
    if (shown.isEmpty()) Text(stringResource(R.string.no_fitting_apps), color = Fold.Quiet)
    Loose {
        shown.forEach { app ->
            Chip(app.name, app.id in chosen) {
                chosen = when {
                    app.id in chosen -> chosen - app.id
                    kind == Kind.MUSIC -> listOf(app.id)
                    else -> chosen + app.id
                }
                context.app.settings.apps(kind, chosen)
            }
        }
    }
    QuietButton(stringResource(if (all) R.string.fewer_apps else R.string.all_apps), { all = !all })
}

/** The playlist that goes with a sport. */
@Composable
fun PlaylistSettings(sport: Sport) = Panel(stringResource(R.string.playlist)) {
    val settings = LocalContext.current.app.settings
    var link by rememberSaveable { mutableStateOf(settings.musicLink(sport).orEmpty()) }
    Text(stringResource(R.string.playlist_note), color = Fold.Quiet)
    OutlinedTextField(link, {
        link = it.take(500)
        if (link.isBlank() || musicLink(link) != null) settings.musicLink(sport, musicLink(link))
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.playlist_link)) }, singleLine = true)
    if (link.isNotBlank() && musicLink(link) == null) Text(stringResource(R.string.playlist_wrong), color = MaterialTheme.colorScheme.error)
}
