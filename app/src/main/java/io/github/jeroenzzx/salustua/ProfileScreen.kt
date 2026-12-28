package io.github.jeroenzzx.salustua

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Year

/** Runs [action] with the given Health Connect permissions, asking for them first when needed. */
@Composable
private fun rememberHealthAction(permissions: Set<String>, action: suspend () -> Unit): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val health = context.app.health

    fun tell(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun run() = scope.launch {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tell(resources.getString(R.string.health_failed, e.message))
        }
    }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (it.containsAll(permissions)) run() else tell(resources.getString(R.string.health_denied))
    }
    return {
        scope.launch {
            when {
                !health.available -> tell(resources.getString(R.string.health_missing))
                health.allowed(permissions) -> run()
                else -> ask.launch(permissions)
            }
        }
    }
}

@Composable
fun HealthButton(done: Boolean, permissions: Set<String>, save: suspend () -> Unit) {
    val go = rememberHealthAction(permissions, save)
    OutlinedButton(go) { Text(stringResource(if (done) R.string.in_health else R.string.to_health)) }
}

@Composable
fun ProfileScreen(onBack: () -> Unit) = Page {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = context.app.settings
    val before = remember { settings.profile.value }
    var weight by remember { mutableStateOf(before.weightKg.text()) }
    var height by remember { mutableStateOf(before.heightCm?.toString().orEmpty()) }
    var year by remember { mutableStateOf(before.birthYear?.toString().orEmpty()) }
    var sex by remember { mutableStateOf(before.sex) }
    var stroke by remember { mutableStateOf(before.strokeMetres.text()) }
    val forces = remember {
        mutableStateListOf(*Array(Profile.LEVELS) { before.forceKg[it + 1].text() })
    }
    var wrong by remember { mutableStateOf(false) }

    TextButton(onBack) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.profile), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.profile_note))
    NumberField(stringResource(R.string.weight), weight) { weight = it }
    NumberField(stringResource(R.string.height), height) { height = it }
    val fetch = rememberHealthAction(HealthStore.BODY) {
        val (kilos, centimetres) = context.app.health.body()
        kilos?.let { weight = it.text() }
        centimetres?.let { height = it.toString() }
        val text = if (kilos == null && centimetres == null) R.string.body_missing else R.string.body_found
        Toast.makeText(context, resources.getString(text), Toast.LENGTH_LONG).show()
    }
    OutlinedButton(fetch) { Text(stringResource(R.string.fetch_body)) }
    NumberField(stringResource(R.string.birth_year), year) { year = it }
    Text(stringResource(R.string.sex))
    Sex.entries.forEach { option ->
        Row(
            Modifier.fillMaxWidth().selectable(sex == option, role = Role.RadioButton) { sex = option }
                .padding(vertical = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            RadioButton(sex == option, onClick = null)
            Text(
                stringResource(
                    when (option) {
                        Sex.MALE -> R.string.male
                        Sex.FEMALE -> R.string.female
                        Sex.UNSAID -> R.string.unsaid
                    },
                ),
            )
        }
    }

    Text(stringResource(R.string.calibration), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.calibration_note))
    NumberField(stringResource(R.string.stroke_length), stroke) { stroke = it }
    forces.forEachIndexed { index, force ->
        val guess = Profile.guessedForce(index + 1).text()
        NumberField(stringResource(R.string.force, index + 1, guess), force) { forces[index] = it }
    }

    if (wrong) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
    Button({
        // An empty field is fine, a field with something unreadable is not.
        fun read(text: String, range: ClosedRange<Double>): Double? {
            if (text.isBlank()) return null
            return text.number()?.takeIf { it in range } ?: throw NumberFormatException(text)
        }
        try {
            settings.save(
                Profile(
                    weightKg = read(weight, 20.0..400.0),
                    heightCm = read(height, 80.0..260.0)?.toInt(),
                    birthYear = read(year, 1900.0..Year.now().value.toDouble())?.toInt(),
                    sex = sex,
                    strokeMetres = read(stroke, 0.3..2.5) ?: Profile().strokeMetres,
                    forceKg = forces.mapIndexedNotNull { index, text ->
                        read(text, 0.5..200.0)?.let { index + 1 to it }
                    }.toMap(),
                ),
            )
            onBack()
        } catch (_: NumberFormatException) {
            wrong = true
        }
    }) { Text(stringResource(R.string.save)) }

    Text(stringResource(R.string.health_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.health_note))
    var automatic by remember { mutableStateOf(settings.autoHealthSince != null) }
    val turnOn = rememberHealthAction(HealthStore.WRITE) {
        settings.autoHealthSince = System.currentTimeMillis()
        automatic = true
    }
    Choice(R.string.auto_health, automatic) {
        if (it) {
            turnOn()
        } else {
            settings.autoHealthSince = null
            automatic = false
        }
    }
    var distance by remember { mutableStateOf(settings.shareRowingDistance) }
    Choice(R.string.share_distance, distance) {
        settings.shareRowingDistance = it
        distance = it
    }

    Text(stringResource(R.string.log), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.share_note))
    OutlinedButton({ Recorder.lastLog(context)?.let { context.share(it, "text/plain") } }) {
        Text(stringResource(R.string.share_log))
    }
    Text("Salustua ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
}

private fun Double?.text() = this?.toString()?.removeSuffix(".0").orEmpty()

@Composable
private fun Choice(title: Int, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Text(stringResource(title)) }
    Switch(on, onCheckedChange = null)
}
