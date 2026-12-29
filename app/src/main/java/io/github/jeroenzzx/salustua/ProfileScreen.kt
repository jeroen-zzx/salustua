package io.github.jeroenzzx.salustua

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.PermissionController
import java.time.Year
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Runs [action] with the given Health Connect permissions, asking for them first when needed. */
@Composable
fun rememberHealthAction(permissions: Set<String>, action: suspend () -> Unit): () -> Unit {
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
    SecondaryButton(stringResource(if (done) R.string.in_health else R.string.to_health), go)
}

@Composable
fun ProfileScreen() = Page(stringResource(R.string.profile)) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = context.app.settings
    val before = remember { settings.profile.value }
    // Saveable, so folding the phone halfway does not lose what was typed.
    var weight by rememberSaveable { mutableStateOf(before.weightKg.text()) }
    var height by rememberSaveable { mutableStateOf(before.heightCm?.toString().orEmpty()) }
    var year by rememberSaveable { mutableStateOf(before.birthYear?.toString().orEmpty()) }
    var sex by rememberSaveable { mutableStateOf(before.sex) }
    var stroke by rememberSaveable { mutableStateOf(before.strokeMetres.text()) }
    var forces by rememberSaveable { mutableStateOf(List(Profile.LEVELS) { before.forceKg[it + 1].text() }) }
    var perTurn by rememberSaveable { mutableStateOf(before.metresPerTurn.text()) }
    var maxHeart by rememberSaveable { mutableStateOf(before.maxHeartRate?.toString().orEmpty()) }
    var wrong by remember { mutableStateOf(false) }

    Panel(stringResource(R.string.body)) {
        Text(stringResource(R.string.profile_note), color = Fold.Quiet)
        NumberField(stringResource(R.string.weight), weight) { weight = it }
        NumberField(stringResource(R.string.height), height) { height = it }
        val fetch = rememberHealthAction(HealthStore.BODY) {
            val (kilos, centimetres) = context.app.health.body()
            kilos?.let { weight = it.text() }
            centimetres?.let { height = it.toString() }
            val text = if (kilos == null && centimetres == null) R.string.body_missing else R.string.body_found
            Toast.makeText(context, resources.getString(text), Toast.LENGTH_LONG).show()
        }
        SecondaryButton(stringResource(R.string.fetch_body), fetch)
        NumberField(stringResource(R.string.birth_year), year) { year = it }
        NumberField(stringResource(R.string.max_heart_field), maxHeart) { maxHeart = it }
        Hairline()
        Text(stringResource(R.string.sex), color = Fold.Quiet)
        ChoiceRow(stringResource(R.string.male), sex == Sex.MALE) { sex = Sex.MALE }
        ChoiceRow(stringResource(R.string.female), sex == Sex.FEMALE) { sex = Sex.FEMALE }
        ChoiceRow(stringResource(R.string.unsaid), sex == Sex.UNSAID) { sex = Sex.UNSAID }
    }
    Panel(stringResource(R.string.bike)) {
        Text(stringResource(R.string.per_turn_note), color = Fold.Quiet)
        NumberField(stringResource(R.string.per_turn), perTurn) { perTurn = it }
    }
    Panel(stringResource(R.string.calibration)) {
        Text(stringResource(R.string.calibration_note), color = Fold.Quiet)
        NumberField(stringResource(R.string.stroke_length), stroke) { stroke = it }
        forces.forEachIndexed { index, force ->
            val guess = Profile.guessedForce(index + 1).text()
            NumberField(stringResource(R.string.force, index + 1, guess), force) { text ->
                forces = forces.toMutableList().also { it[index] = text }
            }
        }
    }

    if (wrong) Panel { Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error) }
    PrimaryButton(stringResource(R.string.save), {
        // An empty field is fine, a field with something unreadable is not.
        fun read(text: String, range: ClosedRange<Double>): Double? {
            if (text.isBlank()) return null
            return text.number()?.takeIf { it in range } ?: throw NumberFormatException(text)
        }
        wrong = try {
            settings.save(
                Profile(
                    weightKg = read(weight, 20.0..400.0),
                    heightCm = read(height, 80.0..260.0)?.toInt(),
                    birthYear = read(year, 1900.0..Year.now().value.toDouble())?.toInt(),
                    sex = sex,
                    metresPerTurn = read(perTurn, 0.5..15.0),
                    maxHeartRate = read(maxHeart, 100.0..230.0)?.toInt(),
                    strokeMetres = read(stroke, 0.3..2.5) ?: Profile().strokeMetres,
                    forceKg = forces.mapIndexedNotNull { index, text ->
                        read(text, 0.5..200.0)?.let { index + 1 to it }
                    }.toMap(),
                ),
            )
            Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT).show()
            false
        } catch (_: NumberFormatException) {
            true
        }
    }, Modifier.fillMaxWidth())
}

private fun Double?.text() = this?.toString()?.removeSuffix(".0").orEmpty()
