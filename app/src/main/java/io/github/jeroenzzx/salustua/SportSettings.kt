package io.github.jeroenzzx.salustua

import androidx.compose.runtime.key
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
    if (sport != Sport.STRENGTH) GuardSettings(sport)
    if (sport.hasPace) PaceSettings(sport)
    if (sport.phases) Panel(stringResource(R.string.at_change)) { ChangeFlags(sport) }
    if (sport.gps) Panel(stringResource(R.string.outside)) {
        Flag(R.string.auto_pause, settings.autoPause(sport)) { settings.autoPause(sport, it) }
    }
    if (saidFor(sport).isNotEmpty()) TalkSettings(sport)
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
            BarbellSettings()
        }
        else -> Unit
    }
    PlaylistSettings(sport)
}

/** What is said along the way, and how often. */
@Composable
private fun TalkSettings(sport: Sport) = Panel(stringResource(R.string.along)) {
    val settings = LocalContext.current.app.settings
    var on by remember { mutableStateOf(settings.speakSplits(sport)) }
    var talk by remember { mutableStateOf(settings.talk(sport)) }
    fun change(new: Talk) {
        talk = new
        settings.talk(sport, new)
    }
    ToggleRow(stringResource(R.string.speak_along), on) {
        on = it
        settings.speakSplits(sport, it)
    }
    if (!on) return@Panel
    Text(stringResource(R.string.every), color = Fold.Quiet)
    Loose {
        everyFor(sport).forEach { every ->
            val text = if (every.metres >= 1000) "${every.metres / 1000} km" else if (every.metres > 0) distanceText(every.metres)
            else stringResource(R.string.minutes_short, every.minutes)
            Chip(text, talk.every == every) { change(talk.copy(every = every)) }
        }
    }
    Hairline()
    saidFor(sport).forEach { said ->
        // The last kilometre is only told at the end of one.
        if (said == Said.SPLIT && talk.every.metres == 0) return@forEach
        ToggleRow(stringResource(said.title), said in talk.said) {
            // Always in the same order, however they were chosen.
            change(talk.copy(said = Said.entries.filterTo(LinkedHashSet()) { other -> if (other == said) it else other in talk.said }))
        }
    }
}

/** Warnings for whoever trains by heart rate. */
@Composable
private fun GuardSettings(sport: Sport) = Panel(stringResource(R.string.guard)) {
    val app = LocalContext.current.app
    var guard by remember { mutableStateOf(app.settings.guard(sport)) }
    var round by remember { mutableIntStateOf(0) }
    val all by app.limits.collectAsStateWithLifecycle()
    fun change(new: Guard) {
        guard = new
        app.settings.guard(sport, new)
    }
    ToggleRow(stringResource(R.string.guard_on), guard.on, stringResource(R.string.guard_note)) {
        val limits = all[sport]
        val first = guard.low == 0 && guard.high == 0
        change(if (first) guard.copy(on = it, low = limits?.edges?.first() ?: 120, high = limits?.low ?: 150) else guard.copy(on = it))
        round++
    }
    if (!guard.on) return@Panel
    all[sport]?.let { limits ->
        val easy = Guard(true, limits.edges.first(), limits.low - 1)
        val middle = Guard(true, limits.low, limits.high - 1)
        val hard = Guard(true, limits.high, 0)
        Loose {
            listOf(R.string.effort_easy to easy, R.string.effort_steady to middle, R.string.effort_fast to hard).forEach { (title, choice) ->
                Chip(stringResource(title), guard == choice) {
                    change(choice)
                    round++
                }
            }
        }
    }
    // The ends of the sliders mean that there is no limit on that side.
    val none = stringResource(R.string.guard_none)
    key(round) {
        val range = GUARD_LOWEST - 1..GUARD_HIGHEST + 1
        Rail(stringResource(R.string.guard_low), guard.low.takeIf { it > 0 } ?: range.first, range, if (guard.low > 0) "${guard.low}" else none) {
            change(guard.copy(low = if (it == range.first) 0 else it.coerceAtMost((if (guard.high > 0) guard.high else GUARD_HIGHEST) - 5)))
        }
        Rail(stringResource(R.string.guard_high), guard.high.takeIf { it > 0 } ?: range.last, range, if (guard.high > 0) "${guard.high}" else none) {
            change(guard.copy(high = if (it == range.last) 0 else it.coerceAtLeast(maxOf(guard.low + 5, GUARD_LOWEST))))
        }
    }
}

/** Warnings for whoever wants to hold a pace. */
@Composable
private fun PaceSettings(sport: Sport) = Panel(stringResource(R.string.pace_guard)) {
    val app = LocalContext.current.app
    var guard by remember { mutableStateOf(app.settings.paceGuard(sport)) }
    fun change(new: PaceGuard) {
        guard = new
        app.settings.paceGuard(sport, new)
    }
    ToggleRow(stringResource(R.string.pace_on), guard.on, stringResource(R.string.pace_note)) {
        change(if (guard.target == 0) PaceGuard.usual(app.workouts.all.value, sport) else guard.copy(on = it))
    }
    if (!guard.on) return@Panel
    val targets = PaceGuard.targets(sport)
    val margins = PaceGuard.margins(sport)
    if (sport.byPace) {
        // From slow to fast, as with everything else on a slider.
        Rail(stringResource(R.string.pace_target), (targets.last - guard.target) / 5, 0..(targets.last - targets.first) / 5, stringResource(R.string.per_km, paceText(guard.target.toLong()))) {
            change(guard.copy(target = targets.last - it * 5))
        }
        Rail(stringResource(R.string.pace_margin), guard.margin / 5, margins.first / 5..margins.last / 5, stringResource(R.string.seconds_short, guard.margin)) {
            change(guard.copy(margin = it * 5))
        }
    } else {
        Rail(stringResource(R.string.pace_target), guard.target, targets, stringResource(R.string.kmh_whole, guard.target)) { change(guard.copy(target = it)) }
        Rail(stringResource(R.string.pace_margin), guard.margin, margins, stringResource(R.string.kmh_whole, guard.margin)) { change(guard.copy(margin = it)) }
    }
    Text(guard.text(sport), color = Fold.Quiet)
}

/** What there is to load a barbell with. */
@Composable
private fun BarbellSettings() = Panel(stringResource(R.string.barbell)) {
    val settings = LocalContext.current.app.settings
    var barbell by remember { mutableStateOf(settings.barbell) }
    fun change(new: Barbell) {
        barbell = new
        settings.barbell = new
    }
    Text(stringResource(R.string.bar_weight), color = Fold.Quiet)
    Loose { Barbell.BARS.forEach { Chip("${weightText(it)} kg", it == barbell.bar) { change(barbell.copy(bar = it)) } } }
    Text(stringResource(R.string.plates_there), color = Fold.Quiet)
    Loose {
        Barbell.PLATES.forEach { plate ->
            Chip(weightText(plate), plate in barbell.plates) {
                change(barbell.copy(plates = Barbell.PLATES.filter { if (it == plate) it !in barbell.plates else it in barbell.plates }))
            }
        }
    }
}

private const val GUARD_LOWEST = 80
private const val GUARD_HIGHEST = 210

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
