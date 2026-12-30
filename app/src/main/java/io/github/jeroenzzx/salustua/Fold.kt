@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.jeroenzzx.salustua

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.roundToInt

/**
 * The FOLD SYSTEM, version 3.3: bronze that catches the light, frosted glass that lets it through, and flat black. With
 * Materials.kt it stands on its own.
 */
object Fold {
    val Obsidian = Color(0xFF0A0A0C)
    val Charcoal = Color(0xFF16171B)
    val Glass = Color(0xFF1E2025)

    /** Flat stand-ins for the metal, for what is too small to be lit. The metal itself is drawn in Materials.kt. */
    val Bronze = Color(0xFFB5805F)
    val Champagne = Color(0xFFE3AE8E)
    val Espresso = Color(0xFF4F3226)
    val Sand = Color(0xFFE2DFD9)
    val Smoke = Color(0xFF4B4C52)
    val Rim = Color(0x17E2DFD9)
    val Lit = Color(0x14F4E6D8)

    /** Smoke is too dark to read on glass, so text that matters less is thinned sand. */
    val Quiet = Color(0xFFA9A7A3)
    val Radius = 5.dp
    val Corner = RoundedCornerShape(Radius)
}

private val Colours = darkColorScheme(
    primary = Fold.Sand, onPrimary = Fold.Obsidian,
    primaryContainer = Fold.Espresso, onPrimaryContainer = Fold.Sand,
    secondary = Fold.Sand, onSecondary = Fold.Obsidian,
    secondaryContainer = Fold.Glass, onSecondaryContainer = Fold.Sand,
    background = Fold.Obsidian, onBackground = Fold.Sand,
    surface = Fold.Obsidian, onSurface = Fold.Sand,
    surfaceVariant = Fold.Charcoal, onSurfaceVariant = Fold.Quiet,
    surfaceContainer = Fold.Glass, surfaceContainerHigh = Fold.Glass, surfaceContainerHighest = Fold.Glass,
    outline = Fold.Smoke, outlineVariant = Fold.Rim,
    error = Color(0xFFE58A7B), onError = Fold.Obsidian,
)

/** Outfit, a free face close to the Satoshi of the design, whose licence does not allow a public repository. */
@OptIn(ExperimentalTextApi::class)
private val Face = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium).map {
        Font(R.font.outfit, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private fun type(size: Int, medium: Boolean = false) = TextStyle(
    fontFamily = Face, fontFeatureSettings = "tnum",
    fontSize = size.sp, lineHeight = (size * 1.35f).sp,
    fontWeight = if (medium) FontWeight.Medium else FontWeight.Normal,
)

private val Type = Typography(
    displayLarge = type(56), headlineMedium = type(24, true), titleLarge = type(19, true),
    titleMedium = type(16, true), bodyLarge = type(16), bodyMedium = type(14), bodySmall = type(13),
    labelLarge = type(15, true), labelMedium = type(13), labelSmall = type(13),
)

@Composable
fun FoldTheme(content: @Composable () -> Unit) = MaterialTheme(
    Colours, Shapes(Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner), Type,
) {
    val looks = rememberLooks()
    CompositionLocalProvider(LocalLooks provides looks, LocalLight provides rememberLight(looks)) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().glass().padding(18.dp), Arrangement.spacedBy(12.dp),
) {
    if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    CompositionLocalProvider(LocalOnGlass provides true) { content() }
}

/** Whether this is on a sheet of glass already. */
private val LocalOnGlass = staticCompositionLocalOf { false }

/** The face of a button: a sheet of glass of its own, or a flat tone when it is on one, since glass never lies on glass. */
@Composable
private fun Modifier.face() =
    if (LocalOnGlass.current) background(Fold.Lit, Fold.Corner).border(1.dp, Fold.Rim, Fold.Corner) else glass()

/** Shows where a keyboard is: a line around it, [gap] away. */
fun Modifier.ring(gap: Dp = 3.dp) = composed {
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.isFocused }.drawWithContent {
        drawContent()
        if (focused) {
            val out = gap.toPx()
            drawRoundRect(
                Fold.Champagne, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                CornerRadius(Fold.Radius.toPx() + out), Stroke(1.5.dp.toPx()),
            )
        }
    }
}

/** Says why the light keeps still, if it does. */
@Composable
fun LightNote(modifier: Modifier = Modifier) {
    val why = LocalLight.current.because ?: return
    val text = when (why) {
        Still.SAVING_POWER -> R.string.light_power
        Still.ANIMATIONS_OFF -> R.string.light_animations
        Still.NO_SENSOR -> R.string.light_sensor
    }
    Text(stringResource(text), modifier, style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = Fold.Rim)

/** Level 1, the one thing to do: at most one on a screen. Dark bronze that catches light along its upper edge. */
@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) = Box(
    modifier.heightIn(min = 54.dp).ring().then(if (enabled) Modifier.plate() else Modifier.slot(Fold.Radius))
        .clip(Fold.Corner).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
    Alignment.Center,
) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
        color = if (enabled) Fold.Sand else Fold.Quiet,
    )
}

/** Level 2: glass, no bronze. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    modifier.heightIn(min = 52.dp).ring().face().clip(Fold.Corner).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 8.dp),
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = Fold.Sand) }

/** Level 2 with a picture instead of words. */
@Composable
fun IconKey(icon: ImageVector, about: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.height(56.dp).ring().face().clip(Fold.Corner).tapped(about, onClick), Alignment.Center,
) { Icon(icon, null, Modifier.size(24.dp), Fold.Sand) }

/** Level 3: nothing but the words. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = TextButton(
    onClick, modifier.heightIn(min = 48.dp).ring(), shape = Fold.Corner, contentPadding = PaddingValues(horizontal = 4.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = Fold.Sand),
) { Text(text) }

/** A slot in the glass with a satin pin. Switched on, the pin slides over and turns from graphite to bronze. */
@Composable
private fun Toggle(on: Boolean) {
    val shift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 500f), label = "toggle")
    Box(Modifier.size(54.dp, 28.dp).slot(14.dp) { shift.coerceIn(0f, 1f) }) {
        Box(
            Modifier.offset { IntOffset((2.dp + 26.dp * shift).roundToPx(), 2.dp.roundToPx()) }.size(24.dp)
                .pin(12.dp) { shift.coerceIn(0f, 1f) },
        )
    }
}

@Composable
fun ToggleRow(title: String, on: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().ring().toggleable(on, role = Role.Switch) {
            haptic.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onChange(it)
        }.heightIn(min = 48.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
        }
        Toggle(on)
    }
}

/** One of several, marked with a bronze line. */
@Composable
fun ChoiceRow(title: String, chosen: Boolean, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().ring().clip(Fold.Corner)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp).padding(start = 8.dp, end = 4.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(2.dp, 20.dp).then(if (chosen) Modifier.bronze(upright = true, corner = 1.dp) else Modifier))
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), if (chosen) Fold.Sand else Fold.Quiet)
    Text(title, color = if (chosen) Fold.Sand else Fold.Quiet)
}

/** Read out as one thing, such as a label with its value. */
fun Modifier.together() = semantics(mergeDescendants = true) {}

/** Read out by itself when it appears or changes. */
fun Modifier.announced() = semantics { liveRegion = LiveRegionMode.Polite }

/** How much larger than usual the letters are, for what has a height of its own. */
@Composable
fun letters() = with(LocalDensity.current) { 14.sp.toDp() / 14.dp }

/** A tap target with a name for whoever cannot see it. */
fun Modifier.tapped(about: String, onClick: () -> Unit) =
    clickable(onClickLabel = about, role = Role.Button, onClick = onClick).semantics { contentDescription = about }

/** One of a loose group, with a bronze line under it when [chosen]. */
@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).ring().face().clip(Fold.Corner)
        .selectable(chosen, role = Role.Button, onClick = onClick).padding(16.dp, 12.dp),
    Alignment.Center,
) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = if (chosen) Fold.Sand else Fold.Quiet)
    if (chosen) Box(Modifier.align(Alignment.BottomCenter).offset(y = 5.dp).size(22.dp, 2.dp).bronze(corner = 1.dp))
}

/** A thin groove filled with bronze as far as [part], from 0 to 1. */
@Composable
fun Gauge(part: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(6.dp).slot(3.dp)) {
    if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceAtMost(1f)).height(6.dp).bronze(corner = 3.dp))
}

/** A thin rail with a small upright pin, under its [label] and the value as [shown]. */
@Composable
fun Rail(label: String, value: Int, range: IntRange, shown: String = "$value", onChange: (Int) -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(shown, color = Fold.Quiet)
    }
    val length = range.last - range.first
    val state = remember(range) { SliderState(value = (value - range.first) / length.toFloat(), steps = length - 1) }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onChange(range.first + (it * length).roundToInt())
        },
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = shown
        },
        thumb = { Box(Modifier.size(8.dp, 22.dp).pin(4.dp, upright = true)) },
        track = {
            Box(Modifier.fillMaxWidth().height(2.dp).background(Fold.Smoke, CircleShape)) {
                Box(Modifier.fillMaxWidth(state.value.coerceIn(0.001f, 1f)).height(2.dp).bronze(corner = 1.dp))
            }
        },
    )
}

/** Line icons after Lucide (lucide.dev, ISC licence). */
object Icons {
    private fun lines(vararg paths: String) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).apply {
        paths.forEach {
            addPath(
                addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter,
            )
        }
    }.build()

    val Pulse = lines("M22 12h-4l-3 9L9 3l-3 9H2")
    val Bike = lines(
        "M2 17.5a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0", "M15 17.5a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0",
        "M12 17.5V14l-3-3 4-3 2 3h3", "M14 5a1 1 0 1 0 2 0a1 1 0 1 0-2 0",
    )
    val Waves = lines(
        "M2 6c.6.5 1.2 1 2.5 1C7 7 7 5 9.5 5c2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
        "M2 12c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
        "M2 18c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
    )
    val Steps = lines(
        "M4 16v-2.4C4 11.5 3 10.500 3 8c0-2.700 1.500-6 4.500-6C9.400 2 10 3.800 10 5.500c0 3.100-2 5.700-2 8.700V16a2 2 0 1 1-4 0z",
        "M20 20v-2.400c0-2.100 1-3.100 1-5.600 0-2.700-1.500-6-4.500-6C14.600 6 14 7.800 14 9.500c0 3.100 2 5.700 2 8.700V20a2 2 0 1 0 4 0z",
        "M16 17h4", "M4 13h4",
    )
    val Racket = lines("M8 9.500a6.500 6.500 0 1 0 13 0a6.500 6.500 0 1 0-13 0", "M9.800 14L3 21", "M12 4.500v10", "M17 4.500v10", "M9 7h11", "M9 12h11")
    val Dumbbell = lines("M7 6v12", "M4 8.500v7", "M17 6v12", "M20 8.500v7", "M7 12h10")
    val Heart = lines("M12 20C7 16 3 12.800 3 8.800A4.700 4.700 0 0 1 12 6.700A4.700 4.700 0 0 1 21 8.800C21 12.800 17 16 12 20z")
    val Bicycle = lines(
        "M2 16.500a3.500 3.500 0 1 0 7 0a3.500 3.500 0 1 0-7 0", "M15 16.500a3.500 3.500 0 1 0 7 0a3.500 3.500 0 1 0-7 0",
        "M5.500 16.500L9 9h6l3.500 7.500", "M9 9l3 7.500L15 9", "M7.500 7H10", "M14 6h2.500",
    )
    val Route = lines(
        "M3 19a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15",
        "M15 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
    )
    val Play = lines("M7 4l13 8-13 8z")
    val Pause = lines("M8 5v14", "M16 5v14")
    val Previous = lines("M19 5v14L8 12z", "M5 5v14")
    val Next = lines("M5 5v14l11-7z", "M19 5v14")
    val Bars = lines("M3 3v18h18", "M8 17v-3", "M13 17V5", "M18 17V9")
    val List = lines("M9 6h12", "M9 12h12", "M9 18h12", "M3 6h2", "M3 12h2", "M3 18h2")
    val Sliders = lines("M21 5h-7M10 5H3M21 12h-9M8 12H3M21 19h-5M12 19H3M14 2v6M8 9v6M16 16v6")
}

/** The menu beside a page on the unfolded screen, the same in all apps: five keys of 48 dp fit under it. */
private val SIDE = 264.dp

data class Tab(val title: Int, val icon: ImageVector)

/** Real frosting: what scrolls past below shows through, blurred. */
private val DockGlass = HazeBlurStyle {
    blurRadius(28.dp)
    noiseFactor(0.08f)
    backgroundColor(Fold.Obsidian)
}

@Composable
private fun Dock(tabs: List<Tab>, chosen: Int, behind: HazeState, modifier: Modifier, key: Dp = 54.dp, onTab: (Int) -> Unit) = Row(
    modifier.clip(Fold.Corner).hazeBlur(HazeInput.Sources(behind), DockGlass).glass(clear = 0.8f)
        .padding(horizontal = 5.dp),
) {
    tabs.forEachIndexed { index, tab ->
        Column(
            Modifier.ring((-4).dp).selectable(index == chosen, role = Role.Tab) { onTab(index) }.size(key, 54.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Icon(tab.icon, stringResource(tab.title), Modifier.size(20.dp), if (index == chosen) Fold.Sand else Fold.Quiet)
            Box(Modifier.padding(top = 6.dp).size(22.dp, 2.dp).then(if (index == chosen) Modifier.bronze(corner = 1.dp) else Modifier))
        }
    }
}

/**
 * Navigation and [content], over the bronze line. The dock always holds the pages of the app. [side] goes deeper into the
 * page that is open. Unfolded, a page with a [side] shows it on the left with the dock under it; on a page without one the
 * pages are written out there and the dock would say the same, so it stays away. On the cover screen there is one column
 * with the dock floating at the bottom. Without [tabs] there is only [content].
 */
@Composable
fun Shell(
    tabs: List<Tab>, chosen: Int, onTab: (Int) -> Unit, side: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize().background(Fold.Obsidian).backdrop()) {
    val behind = rememberHazeState()
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    if (maxWidth >= 600.dp) {
        Row(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
            if (tabs.isNotEmpty()) {
                Column(
                    Modifier.width(SIDE).fillMaxHeight().navigationBarsPadding().padding(start = 14.dp, top = 14.dp, bottom = 14.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    // Two sheets of glass beside each other, never one on the other.
                    Column(Modifier.weight(1f).fillMaxWidth().glass()) { if (side != null) side() else Menu(tabs, chosen, onTab) }
                    if (side != null) Dock(tabs, chosen, behind, Modifier.align(Alignment.CenterHorizontally), 48.dp, onTab)
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    } else {
        Box(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
            Box(Modifier.fillMaxSize().hazeSource(behind)) { content() }
            if (tabs.isNotEmpty()) {
                Dock(
                    tabs, chosen, behind,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp), onTab = onTab,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.Menu(tabs: List<Tab>, chosen: Int, onTab: (Int) -> Unit) {
    Text(stringResource(R.string.app_name), Modifier.padding(20.dp, 28.dp), style = MaterialTheme.typography.headlineMedium)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        tabs.forEachIndexed { index, tab -> ChoiceRow(stringResource(tab.title), index == chosen, tab.icon) { onTab(index) } }
    }
}

/** The title on a strip of glass, for the cover screen. */
@Composable
fun Strip(title: String) =
    Row(Modifier.fillMaxWidth().glass(0.dp).padding(20.dp, 14.dp)) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }

/**
 * One scrolling column, no wider than reads well, with room under it for the dock. On the cover screen the title is on
 * a strip of glass. What is in [bottom] stays in sight below the column.
 */
@Composable
fun Page(
    title: String, widest: Dp = 640.dp, bottom: (@Composable RowScope.() -> Unit)? = null,
    scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val wide = isWide()
    if (!wide) Strip(title)
    Column(
        Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(scroll)
            .then(if (bottom == null) Modifier.navigationBarsPadding().padding(bottom = 80.dp) else Modifier)
            .padding(start = 16.dp, end = 16.dp, top = if (wide) 28.dp else 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = widest).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            if (wide) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            content()
        }
    }
    if (bottom != null) {
        // On more lines when large letters would break the words.
        FlowRow(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 12.dp),
            Arrangement.spacedBy(12.dp), Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (wide || letters() < 1.3f) Int.MAX_VALUE else 2,
        ) { bottom() }
    }
}
