package io.github.jeroenzzx.salustua

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.annotation.Keep
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the bronze behind the glass looks like: a long curve, a lit edge, or a narrow strip. */
enum class Line(val title: Int) { ARC(R.string.look_arc), EDGE(R.string.look_edge), STRIP(R.string.look_strip) }

/**
 * How the bronze and the glass look, as set by the user. One is the norm of the design. The upper limits are where words
 * on the glass are still easy to read.
 */
data class Look(
    val bronze: Float = 1f,
    val glass: Float = 1f,
    val grain: Float = 1f,
    /** From -1, champagne, to 1, copper. */
    val warmth: Float = 0f,
    /** How far the shine runs when the phone tilts to the left or the right. */
    val sideways: Float = 1f,
    /** The same for tilting away and back. */
    val forward: Float = 1f,
    val line: Line = Line.ARC,
    /** Move along with the phone, also while it saves power. */
    val inPowerSave: Boolean = false,
) {
    fun asText() = listOf(bronze, glass, grain, warmth, sideways, forward, line.name, inPowerSave).joinToString(";")

    companion object {
        /** Reads what [asText] wrote. Whatever is missing or makes no sense gets the norm. */
        fun from(text: String?): Look {
            val parts = text.orEmpty().split(';')
            val norm = Look()
            fun number(at: Int, usual: Float, least: Float, most: Float) =
                parts.getOrNull(at)?.toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(least, most) ?: usual
            return Look(
                number(0, norm.bronze, 0f, 1.6f), number(1, norm.glass, 0f, 1.4f), number(2, norm.grain, 0f, 1.5f),
                number(3, norm.warmth, -1f, 1f), number(4, norm.sideways, 0f, 2f), number(5, norm.forward, 0f, 2f),
                Line.entries.find { it.name == parts.getOrNull(6) } ?: norm.line, parts.getOrNull(7) == "true",
            )
        }
    }
}

/**
 * Keeps the [look] on the phone. Everything that is drawn with it changes along at once, also when one of the other apps
 * sent it.
 */
class LookStore(private val prefs: SharedPreferences?, private val context: Context? = null) {
    var look by mutableStateOf(Look.from(prefs?.getString(NAME, null)))
        private set

    /** Whether the look is kept the same in the other apps. */
    var shared by mutableStateOf(prefs == null || isShared(prefs))
        private set

    /** Goes up when the look came from somewhere else than the sliders, which then have to start anew. */
    var fromOutside by mutableIntStateOf(0)
        private set

    private val later = if (context == null) null else Handler(Looper.getMainLooper())
    private val tell = Runnable { val now = look; thread { context?.showSiblings(now) } }

    /**
     * In a field, because the preferences themselves only hold on to it loosely. Kept, because nothing reads it: a release
     * would leave the field out, and then the look of another app only came in after a restart.
     */
    @field:Keep
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, _ ->
        val next = Look.from(changed.getString(NAME, null))
        if (next != look) {
            look = next
            fromOutside++
        }
    }

    init {
        prefs?.registerOnSharedPreferenceChangeListener(listener)
        // An app that is new on the phone starts out like the others.
        if (context != null && prefs != null && shared && !prefs.contains(NAME)) thread {
            val theirs = context.lookOfSiblings()
            if (theirs != null && !prefs.contains(NAME)) prefs.edit().putString(NAME, Look().dressedAs(theirs).asText()).apply()
        }
    }

    fun change(next: Look) {
        look = next
        prefs?.edit()?.putString(NAME, next.asText())?.apply()
        if (shared) tellSoon()
    }

    /** From now on the others look like this one, or each goes its own way. */
    fun share(on: Boolean) {
        shared = on
        prefs?.edit()?.putBoolean(SHARED, on)?.apply()
        if (on) tellSoon()
    }

    /** Not at every step of a slider. */
    private fun tellSoon() {
        later?.removeCallbacks(tell)
        later?.postDelayed(tell, 400)
    }

    companion object {
        const val NAME = "look"
        private const val SHARED = "shared"

        fun prefsOf(context: Context): SharedPreferences = context.getSharedPreferences("look", Context.MODE_PRIVATE)
        fun isShared(prefs: SharedPreferences) = prefs.getBoolean(SHARED, true)
    }
}

val LocalLooks = staticCompositionLocalOf { LookStore(null) }

@Composable
fun rememberLooks(): LookStore {
    val context = LocalContext.current.applicationContext
    return remember(context) { LookStore(LookStore.prefsOf(context), context) }
}

/** The part of the settings that is about how the app looks. The screen itself shows what each choice does. */
@Composable
fun LookSettings() = Panel(stringResource(R.string.look_title)) {
    val looks = LocalLooks.current
    val look = looks.look
    // A slider keeps its own place, so after a reset they start anew.
    var round by remember { mutableIntStateOf(0) }
    key(round, looks.fromOutside) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Tenths(R.string.look_bronze, look.bronze, 0..16) { looks.change(looks.look.copy(bronze = it)) }
            Tenths(R.string.look_glass, look.glass, 0..14) { looks.change(looks.look.copy(glass = it)) }
            Tenths(R.string.look_grain, look.grain, 0..15) { looks.change(looks.look.copy(grain = it)) }
            Rail(stringResource(R.string.look_colour), (look.warmth * 10).roundToInt(), -10..10, colourName(look.warmth)) {
                looks.change(looks.look.copy(warmth = it / 10f))
            }
            Tenths(R.string.look_sideways, look.sideways, 0..20) { looks.change(looks.look.copy(sideways = it)) }
            Tenths(R.string.look_forward, look.forward, 0..20) { looks.change(looks.look.copy(forward = it)) }
            Text(stringResource(R.string.look_line))
            val large = letters() >= 1.3f
            FlowRow(Modifier.fillMaxWidth(), if (large) Arrangement.spacedBy(24.dp) else Arrangement.Start) {
                Line.entries.forEach { line ->
                    Shape(stringResource(line.title), look.line == line, if (large) Modifier else Modifier.weight(1f)) { looks.change(looks.look.copy(line = line)) }
                }
            }
        }
    }
    Hairline()
    ToggleRow(stringResource(R.string.look_power), look.inPowerSave) { looks.change(looks.look.copy(inPowerSave = it)) }
    val others = remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(context) { others.value = context.siblings().isNotEmpty() }
    if (others.value) ToggleRow(stringResource(R.string.look_share), looks.shared, onChange = looks::share)
    LightNote()
    QuietButton(stringResource(R.string.look_reset), {
        looks.change(Look())
        round++
    })
}

@Composable
private fun Tenths(title: Int, value: Float, range: IntRange, onChange: (Float) -> Unit) {
    val tenths = (value * 10).roundToInt()
    Rail(stringResource(title), tenths, range, stringResource(R.string.look_percent, tenths * 10)) { onChange(it / 10f) }
}

@Composable
private fun colourName(warmth: Float): String {
    val percent = (abs(warmth) * 100).roundToInt()
    return when {
        percent == 0 -> stringResource(R.string.look_middle)
        warmth < 0 -> stringResource(R.string.look_champagne, percent)
        else -> stringResource(R.string.look_copper, percent)
    }
}

/** One of the shapes of the line, with the bronze mark under the one that is chosen. */
@Composable
private fun Shape(title: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.ring().clip(Fold.Corner).selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = if (chosen) Fold.Sand else Fold.Quiet)
    Box(Modifier.padding(top = 6.dp).size(22.dp, 2.dp).then(if (chosen) Modifier.bronze(corner = 1.dp) else Modifier))
}
