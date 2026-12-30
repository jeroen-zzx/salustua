package io.github.jeroenzzx.salustua

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Everything that is about one sport. */
@Composable
fun SportSettings(sport: Sport) {
    val settings = LocalContext.current.app.settings
    HeartSettings(sport)
    if (sport.phases) Panel(stringResource(R.string.at_change)) { ChangeFlags(sport) }
    if (sport.gps) Panel(stringResource(R.string.outside)) {
        Flag(R.string.auto_pause, settings.autoPause(sport)) { settings.autoPause(sport, it) }
        Hairline()
        Flag(R.string.speak_splits, settings.speakSplits(sport)) { settings.speakSplits(sport, it) }
    }
    when (sport) {
        Sport.PADEL -> Panel(stringResource(R.string.score)) {
            Flag(R.string.golden_point, settings.goldenPoint) { settings.goldenPoint = it }
        }
        Sport.BIKE -> Panel(stringResource(R.string.speed)) {
            val profile by settings.profile.collectAsStateWithLifecycle()
            Text(stringResource(R.string.per_turn_note), color = Fold.Quiet)
            SavedNumber(stringResource(R.string.per_turn), profile.metresPerTurn, 0.5..15.0) {
                settings.save(settings.profile.value.copy(metresPerTurn = it))
            }
        }
        Sport.ROWING -> Panel(stringResource(R.string.calibration)) {
            val profile by settings.profile.collectAsStateWithLifecycle()
            Text(stringResource(R.string.calibration_note), color = Fold.Quiet)
            SavedNumber(stringResource(R.string.stroke_length), profile.strokeMetres, 0.3..2.5) {
                settings.save(settings.profile.value.copy(strokeMetres = it ?: Profile().strokeMetres))
            }
            for (level in 1..Profile.LEVELS) {
                val guess = kilosText(Profile.guessedForce(level))
                SavedNumber(stringResource(R.string.force, level, guess), profile.forceKg[level], 0.5..200.0) { force ->
                    val now = settings.profile.value
                    settings.save(now.copy(forceKg = if (force == null) now.forceKg - level else now.forceKg + (level to force)))
                }
            }
        }
        Sport.STRENGTH -> {
            Panel(stringResource(R.string.rest_between)) {
                var rest by remember { mutableIntStateOf(settings.restSeconds) }
                val shown = if (rest == 0) stringResource(R.string.off) else durationText(rest.toLong())
                Rail(stringResource(R.string.rest_reminder), rest / 15, 0..20, shown) {
                    rest = it * 15
                    settings.restSeconds = rest
                }
                ChangeFlags(sport)
            }
        }
        else -> Unit
    }
    PlaylistSettings(sport)
}

/** A switch that keeps its own place. */
@Composable
fun Flag(title: Int, first: Boolean, note: Int? = null, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(first) }
    ToggleRow(stringResource(title), on, note?.let { stringResource(it) }) {
        on = it
        onChange(it)
    }
}

/** A number that is kept as soon as it makes sense. Empty is fine too. */
@Composable
private fun SavedNumber(label: String, first: Double?, range: ClosedRange<Double>, onChange: (Double?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(first?.toString()?.removeSuffix(".0").orEmpty()) }
    val fits = text.isBlank() || text.number()?.let { it in range } == true
    NumberField(label, text) {
        text = it
        if (it.isBlank()) onChange(null) else it.number()?.takeIf { value -> value in range }?.let(onChange)
    }
    if (!fits) Text(stringResource(R.string.profile_wrong), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun HeartSettings(sport: Sport) = Panel(stringResource(R.string.heart_rate)) {
    val app = LocalContext.current.app
    val all by app.limits.collectAsStateWithLifecycle()
    val hearts by app.settings.hearts.collectAsStateWithLifecycle()
    val heart = hearts.getValue(sport)
    val limits = all[sport]
    if (limits == null) {
        Text(stringResource(R.string.limits_need_year), color = Fold.Quiet)
        return@Panel
    }
    Text(stringResource(R.string.limits_low, limits.low))
    Text(stringResource(R.string.limits_middle, limits.low, limits.high - 1))
    Text(stringResource(R.string.limits_high, limits.high, limits.highest))
    Text(
        when {
            !heart.learn -> stringResource(R.string.limits_fixed)
            limits.lessons == 0 -> stringResource(R.string.limits_usual)
            else -> pluralStringResource(R.plurals.limits_learned, limits.lessons, limits.lessons)
        },
        color = Fold.Quiet,
    )
    Hairline()
    ToggleRow(stringResource(R.string.limits_learn), heart.learn, stringResource(R.string.limits_learn_note)) {
        app.settings.save(sport, heart.copy(learn = it))
    }
    Hairline()
    var edit by rememberSaveable { mutableStateOf(false) }
    if (edit) {
        // Sliders keep their own place, so they start from what holds at this moment.
        var low by remember { mutableIntStateOf(limits.low) }
        var high by remember { mutableIntStateOf(limits.high) }
        val range = 80..limits.highest
        fun keep() = app.settings.save(sport, heart.copy(low = low, high = maxOf(high, low + 5), since = System.currentTimeMillis()))
        Text(stringResource(R.string.limits_own_note), color = Fold.Quiet)
        Rail(stringResource(R.string.limits_from_middle), low, range) {
            low = it
            keep()
        }
        Rail(stringResource(R.string.limits_from_high), high, range) {
            high = it
            keep()
        }
    }
    QuietButton(stringResource(if (edit) R.string.done_editing else R.string.limits_own), { edit = !edit })
    if (heart.low != null || heart.high != null) {
        QuietButton(stringResource(R.string.limits_reset), {
            edit = false
            app.settings.save(sport, Heart(learn = heart.learn))
        })
    }
}

/** How the start of a new step, or the end of the rest, makes itself known besides by vibrating. */
@Composable
private fun ChangeFlags(sport: Sport) {
    val settings = LocalContext.current.app.settings
    Flag(R.string.speak_timer, settings.speakTimer(sport)) { settings.speakTimer(sport, it) }
    Hairline()
    Flag(R.string.buzz_band, settings.buzzBand, R.string.buzz_band_note) { settings.buzzBand = it }
}
