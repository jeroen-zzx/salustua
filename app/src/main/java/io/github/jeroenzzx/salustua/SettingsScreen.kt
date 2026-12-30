package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

/** The parts of the settings that are not about a sport. */
private enum class General(val title: Int) {
    PROFILE(R.string.profile), SHARING(R.string.health_title), BACKGROUND(R.string.background), PRIVACY(R.string.privacy_title), MEDIA(R.string.media_title), LOOK(R.string.look_title), BACKUP(R.string.moving), LOG(R.string.log), EXPLAIN(R.string.explanation)
}

/** Unfolded, something is always open on the right. */
private fun orFirst(part: String?) = part ?: RECORDED.first().name

/** The way deeper into the settings, for the left side of the unfolded screen. */
@Composable
fun ColumnScope.SettingsMenu(part: String?, onPart: (String) -> Unit) = Column(
    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
) {
    Text(stringResource(R.string.settings), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.headlineMedium)
    PartRows(orFirst(part), onPart)
}

@Composable
private fun PartRows(chosen: String?, onPart: (String) -> Unit) {
    Text(stringResource(R.string.per_sport), Modifier.padding(vertical = 8.dp), Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    RECORDED.forEach { sport -> ChoiceRow(stringResource(sport.title), chosen == sport.name, sport.icon) { onPart(sport.name) } }
    Text(stringResource(R.string.whole_app), Modifier.padding(vertical = 8.dp), Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    General.entries.forEach { ChoiceRow(stringResource(it.title), chosen == it.name) { onPart(it.name) } }
}

/** One [part], or on the cover screen the list of them when none is open. */
@Composable
fun SettingsScreen(part: String?, onPart: (String?) -> Unit) {
    val wide = isWide()
    if (part == null && !wide) {
        Page(stringResource(R.string.settings)) { Panel { Column { PartRows(null, onPart) } } }
        return
    }
    val open = orFirst(part)
    val sport = RECORDED.find { it.name == open }
    val general = General.entries.find { it.name == open } ?: General.LOG
    Page(stringResource(sport?.title ?: general.title)) {
        if (sport != null) SportSettings(sport) else when (general) {
            General.PROFILE -> ProfileSettings()
            General.SHARING -> Sharing()
            General.BACKGROUND -> BackgroundSettings()
            General.PRIVACY -> Panel {
                val settings = LocalContext.current.app.settings
                LockRow()
                Hairline()
                var online by remember { mutableStateOf(settings.online) }
                ToggleRow(stringResource(R.string.online), online, stringResource(R.string.online_note)) {
                    settings.online = it
                    online = it
                }
            }
            General.MEDIA -> MediaSettings()
            General.LOOK -> LookSettings()
            General.BACKUP -> {
                ByItself()
                Moving()
            }
            General.LOG -> Log()
            General.EXPLAIN -> Explanation()
        }
        if (!wide) SecondaryButton(stringResource(R.string.back), { onPart(null) })
    }
}

@Composable
private fun Sharing() = Panel {
    val settings = LocalContext.current.app.settings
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

@Composable
private fun Log() = Panel {
    val context = LocalContext.current
    Text(stringResource(R.string.share_note), color = Fold.Quiet)
    SecondaryButton(
        stringResource(R.string.share_log),
        { Recorder.lastLog(context)?.let { context.share(it, "text/plain") } },
    )
    Text("Salustua ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
}

/** Backups without having to think of them. */
@Composable
private fun ByItself() = Panel(stringResource(R.string.auto_backup)) {
    val app = LocalContext.current.app
    var folder by remember { mutableStateOf(app.settings.backupFolder) }
    var result by remember { mutableStateOf(app.settings.backupResult) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { chosen ->
        if (chosen == null) return@rememberLauncherForActivityResult
        app.backup.choose(chosen)
        folder = chosen
        result = null
        app.scope.launch {
            // Coming back from choosing a folder starts one as well. Whichever is first does it.
            app.backup.run()
            result = app.settings.backupResult
        }
    }
    Text(stringResource(R.string.auto_backup_note, AutoBackup.KEPT), color = Fold.Quiet)
    if (folder != null) {
        Text(
            when (val last = result) {
                null -> stringResource(R.string.busy)
                AutoBackup.FAILED -> stringResource(R.string.auto_backup_failed)
                else -> stringResource(R.string.auto_backup_last, last)
            },
            color = if (result == AutoBackup.FAILED) MaterialTheme.colorScheme.error else Fold.Sand,
        )
    }
    SecondaryButton(stringResource(if (folder == null) R.string.choose_folder else R.string.other_folder), { choose.launch(null) })
    if (folder != null) {
        QuietButton(stringResource(R.string.auto_backup_off), {
            app.backup.choose(null)
            folder = null
        })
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
            found.firstNotNullOfOrNull { it.settings }?.let(app.settings::import)
            resources.getString(R.string.imported, new.size, workouts.size - new.size, found.sumOf { it.unreadable })
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        run {
            val workouts = app.workouts.all.value
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                writeBackup(it, workouts, app.settings.profile.value, app.settings.export())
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
        result?.let { Text(it, Modifier.announced()) }
    }
}

private fun android.content.Context.nameOf(uri: Uri): String =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty()
