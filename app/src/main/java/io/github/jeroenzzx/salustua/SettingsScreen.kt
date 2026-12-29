package io.github.jeroenzzx.salustua

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsScreen() = Page(stringResource(R.string.settings)) {
    val context = LocalContext.current
    val app = context.app
    val settings = app.settings

    Panel(stringResource(R.string.health_title)) {
        Text(stringResource(R.string.health_note), color = Fold.Quiet)
        var automatic by remember { mutableStateOf(settings.autoHealthSince != null) }
        val turnOn = rememberHealthAction(HealthStore.ALL) {
            settings.autoHealthSince = System.currentTimeMillis()
            automatic = true
        }
        ToggleRow(stringResource(R.string.auto_health), automatic) {
            if (it) {
                turnOn()
            } else {
                settings.autoHealthSince = null
                automatic = false
            }
        }
        Hairline()
        var distance by remember { mutableStateOf(settings.shareRowingDistance) }
        ToggleRow(stringResource(R.string.share_distance), distance) {
            settings.shareRowingDistance = it
            distance = it
        }
    }

    Panel(stringResource(R.string.safety)) { LockRow() }

    Panel(stringResource(R.string.outside)) {
        var autoPause by remember { mutableStateOf(settings.autoPause) }
        ToggleRow(stringResource(R.string.auto_pause), autoPause) {
            settings.autoPause = it
            autoPause = it
        }
        Hairline()
        var speak by remember { mutableStateOf(settings.speakSplits) }
        ToggleRow(stringResource(R.string.speak_splits), speak) {
            settings.speakSplits = it
            speak = it
        }
        Hairline()
        var online by remember { mutableStateOf(settings.online) }
        ToggleRow(stringResource(R.string.online), online, stringResource(R.string.online_note)) {
            settings.online = it
            online = it
        }
    }

    Panel(stringResource(R.string.padel)) {
        var golden by remember { mutableStateOf(settings.goldenPoint) }
        ToggleRow(stringResource(R.string.golden_point), golden) {
            settings.goldenPoint = it
            golden = it
        }
    }

    LookSettings()

    Moving()

    Panel(stringResource(R.string.log)) {
        Text(stringResource(R.string.share_note), color = Fold.Quiet)
        SecondaryButton(
            stringResource(R.string.share_log),
            { Recorder.lastLog(context)?.let { context.share(it, "text/plain") } },
        )
        Text("Salustua ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
    }
}

/** Getting workouts in from other apps, and all of it out to a file and back. */
@Composable
private fun Moving() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.app
    var busy by remember { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }

    fun run(work: suspend () -> String) {
        busy = true
        result = null
        app.scope.launch {
            result = try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resources.getString(R.string.file_failed, e.message)
            }
            busy = false
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isEmpty()) return@rememberLauncherForActivityResult
        run {
            val found = files.map { uri ->
                checkNotNull(context.contentResolver.openInputStream(uri)).use { readImport(context.nameOf(uri), it) }
            }
            val workouts = found.flatMap { it.workouts }
            val new = newOnes(app.workouts.all.value, workouts)
            app.workouts.save(new)
            // A profile that was already filled in here wins from the one in a backup.
            found.firstNotNullOfOrNull { it.profile }
                ?.takeIf { app.settings.profile.value == Profile() }?.let { app.settings.save(it) }
            resources.getString(R.string.imported, new.size, workouts.size - new.size, found.sumOf { it.unreadable })
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        run {
            val workouts = app.workouts.all.value
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                writeBackup(it, workouts, app.settings.profile.value)
            }
            resources.getString(R.string.backed_up, workouts.size)
        }
    }

    Panel(stringResource(R.string.moving)) {
        Text(stringResource(R.string.import_note), color = Fold.Quiet)
        if (busy) {
            Text(stringResource(R.string.busy))
        } else {
            SecondaryButton(stringResource(R.string.import_files), { open.launch(arrayOf("*/*")) })
            Hairline()
            Text(stringResource(R.string.backup_note), color = Fold.Quiet)
            SecondaryButton(stringResource(R.string.backup), { create.launch("salustua-${LocalDate.now()}.zip") })
        }
        result?.let { Text(it) }
    }
}

private fun android.content.Context.nameOf(uri: Uri): String =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty()
