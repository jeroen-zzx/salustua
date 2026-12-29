@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.jeroenzzx.salustua

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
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

/** The FOLD SYSTEM: version 2: smoked frosted glass, muted champagne bronze and flat matte black. With Materials.kt it stands on its own. */
object Fold {
    val Obsidian = Color(0xFF0A0A0C)
    val Charcoal = Color(0xFF16171B)
    val Glass = Color(0xFF1E2025)

    /** The metal, for at most a tenth of a screen. [Champagne] is where it catches light, [Espresso] where it does not. */
    val Bronze = Color(0xFFA87D4B)
    val Champagne = Color(0xFFC9A87C)
    val Espresso = Color(0xFF5E462E)
    val Sand = Color(0xFFE2DFD9)
    val Smoke = Color(0xFF4A4C52)
    val Rim = Color(0x21F4E6D8)
    val Lit = Color(0x14F4E6D8)

    /** Smoke is too dark to read on glass, so text that matters less is thinned sand. */
    val Quiet = Color(0xFFA9A7A3)
    /** Sand is just too dark on the light end of the bronze plate. */
    val OnPlate = Color(0xFFF6F1E9)
    val Radius = 5.dp
    val Corner = RoundedCornerShape(Radius)
}

private val Colours = darkColorScheme(
    primary = Fold.Champagne, onPrimary = Fold.Obsidian,
    primaryContainer = Fold.Espresso, onPrimaryContainer = Fold.Sand,
    secondary = Fold.Champagne, onSecondary = Fold.Obsidian,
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
    labelLarge = type(15, true), labelMedium = type(13), labelSmall = type(12),
)

@Composable
fun FoldTheme(content: @Composable () -> Unit) = MaterialTheme(
    Colours, Shapes(Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner), Type,
) {
    CompositionLocalProvider(LocalLight provides rememberLight()) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().glass().padding(18.dp), Arrangement.spacedBy(12.dp),
) {
    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
    content()
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = Fold.Rim)

/** Level 1, the one thing to do: at most one on a screen. A plate that runs from espresso to bronze. */
@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) = Box(
    modifier.heightIn(min = 54.dp).then(if (enabled) Modifier.plate() else Modifier.slot(Fold.Radius))
        .clip(Fold.Corner).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp),
    Alignment.Center,
) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
        color = if (enabled) Fold.OnPlate else Fold.Quiet,
    )
}

/** Level 2: dark glass with a thin lit rim. Bronze only shows around it when it has the focus. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val touch = remember { MutableInteractionSource() }
    val focused by touch.collectIsFocusedAsState()
    Box(
        modifier.heightIn(min = 52.dp).glass().background(Fold.Lit, Fold.Corner)
            .then(if (focused) Modifier.border(1.dp, Fold.Bronze, Fold.Corner) else Modifier).clip(Fold.Corner)
            .clickable(touch, LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = Fold.Sand) }
}

/** Level 3: nothing but the words. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = TextButton(
    onClick, modifier.heightIn(min = 48.dp), shape = Fold.Corner, contentPadding = PaddingValues(horizontal = 4.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = Fold.Sand),
) { Text(text) }

/** A slot in the glass with a turned pin. Switched on, the pin slides over and leaves bronze behind it. */
@Composable
private fun Toggle(on: Boolean) {
    val shift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 500f), label = "toggle")
    Box(Modifier.size(54.dp, 28.dp).slot(14.dp) { shift.coerceIn(0f, 1f) }) {
        Box(
            Modifier.offset { IntOffset((2.dp + 26.dp * shift).roundToPx(), 2.dp.roundToPx()) }.size(24.dp)
                .turned { shift.coerceIn(0f, 1f) },
        )
    }
}

@Composable
fun ToggleRow(title: String, on: Boolean, note: String? = null, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
    }
    Toggle(on)
}

/** One of several, marked with a bronze dot. */
@Composable
fun ChoiceRow(title: String, chosen: Boolean, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(Fold.Corner).background(if (chosen) Fold.Lit else Color.Transparent)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp).padding(start = 8.dp, end = 4.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(6.dp).background(if (chosen) Fold.Champagne else Color.Transparent, CircleShape))
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), if (chosen) Fold.Champagne else Fold.Sand)
    Text(title, color = if (chosen) Fold.Champagne else Fold.Sand)
}

/** A tap target with a name for whoever cannot see it. */
fun Modifier.tapped(about: String, onClick: () -> Unit) =
    clickable(onClickLabel = about, role = Role.Button, onClick = onClick).semantics { contentDescription = about }

/** One of a loose group: dark glass, with a bronze rim when [chosen]. */
@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 46.dp).glass(bronzeRim = chosen).background(Fold.Lit, Fold.Corner).clip(Fold.Corner)
        .selectable(chosen, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (chosen) Fold.Champagne else Fold.Sand) }

/** A thin groove filled with bronze as far as [part], from 0 to 1. */
@Composable
fun Gauge(part: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(6.dp).slot(3.dp)) {
    if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceAtMost(1f)).height(6.dp).bronze(corner = 3.dp))
}

/** A thin rail with a compact milled pin. */
@Composable
fun Rail(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val length = range.last - range.first
    val state = remember(range) { SliderState(value = (value - range.first) / length.toFloat(), steps = length - 1) }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onChange(range.first + (it * length).roundToInt())
        },
        modifier = Modifier.semantics { contentDescription = label },
        thumb = { Box(Modifier.size(22.dp).turned()) },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).slot(2.dp)) {
                Box(Modifier.fillMaxWidth(state.value.coerceIn(0.001f, 1f)).height(4.dp).bronze(corner = 2.dp))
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
    val Bars = lines("M3 3v18h18", "M8 17v-3", "M13 17V5", "M18 17V9")
    val Person = lines("M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2", "M8 7a4 4 0 1 0 8 0a4 4 0 1 0-8 0")
    val Sliders = lines("M21 5h-7M10 5H3M21 12h-9M8 12H3M21 19h-5M12 19H3M14 2v6M8 9v6M16 16v6")
}

data class Tab(val title: Int, val icon: ImageVector)

/** Real frosting: what scrolls past below shows through, blurred. */
private val DockGlass = HazeBlurStyle {
    blurRadius(28.dp)
    noiseFactor(0.08f)
    backgroundColor(Fold.Obsidian)
}

@Composable
private fun Dock(tabs: List<Tab>, chosen: Int, behind: HazeState, modifier: Modifier, onTab: (Int) -> Unit) = Row(
    modifier.clip(Fold.Corner).hazeBlur(HazeInput.Sources(behind), DockGlass).glass(clear = 0.8f, bronzeRim = true)
        .padding(horizontal = 6.dp),
) {
    tabs.forEachIndexed { index, tab ->
        Column(
            Modifier.selectable(index == chosen, role = Role.Tab) { onTab(index) }.size(54.dp, 54.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Icon(tab.icon, stringResource(tab.title), Modifier.size(22.dp), if (index == chosen) Fold.Champagne else Fold.Sand)
            Box(Modifier.padding(top = 6.dp).size(22.dp, 2.dp).background(if (index == chosen) Fold.Champagne else Color.Transparent))
        }
    }
}

/** The upright bar that holds everything, fixed with a screw at both ends. */
@Composable
private fun Anchor() = Box(Modifier.width(16.dp).fillMaxHeight().bronze(upright = true)) {
    listOf(Alignment.TopCenter, Alignment.BottomCenter).forEach { end ->
        Box(
            Modifier.align(end).padding(vertical = 10.dp).size(11.dp).turned().drawBehind {
                rotate(38f) {
                    drawLine(Color(0xCC1E150C), Offset(size.width * 0.2f, center.y), Offset(size.width * 0.8f, center.y), 1.6.dp.toPx())
                }
            },
        )
    }
}

/**
 * Bronze anchor, navigation and [content]. Unfolded there is a menu on the left with the dock under it, on the cover
 * screen one column with the dock floating at the bottom. Without [tabs] only the anchor stays.
 */
@Composable
fun Shell(tabs: List<Tab>, chosen: Int, onTab: (Int) -> Unit, content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Fold.Obsidian)) {
        val behind = rememberHazeState()
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Anchor()
                Row(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
                    if (tabs.isNotEmpty()) {
                        Column(Modifier.width(300.dp).fillMaxHeight().glass(0.dp)) {
                            Text(
                                stringResource(R.string.app_name), Modifier.padding(20.dp, 28.dp),
                                style = MaterialTheme.typography.headlineMedium,
                            )
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                                tabs.forEachIndexed { index, tab ->
                                    ChoiceRow(stringResource(tab.title), index == chosen, tab.icon) { onTab(index) }
                                }
                            }
                            Dock(
                                tabs, chosen, behind,
                                Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(bottom = 16.dp),
                                onTab,
                            )
                        }
                    }
                    Box(Modifier.weight(1f)) { content() }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
                Box(Modifier.fillMaxWidth().height(9.dp).bronze())
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxSize().hazeSource(behind)) { content() }
                    if (tabs.isNotEmpty()) {
                        Dock(
                            tabs, chosen, behind,
                            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp), onTab,
                        )
                    }
                }
            }
        }
    }

/** The title on a strip of glass under the bronze, for the cover screen. */
@Composable
fun Strip(title: String) =
    Row(Modifier.fillMaxWidth().glass(0.dp).padding(20.dp, 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Box(Modifier.size(6.dp).background(Fold.Champagne, CircleShape))
    }

/**
 * One scrolling column, no wider than reads well, with room under it for the dock. On the cover screen the title is on
 * a strip of glass under the bronze. What is in [bottom] stays in sight below the column.
 */
@Composable
fun Page(
    title: String, widest: Dp = 640.dp, bottom: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val wide = isWide()
    if (!wide) Strip(title)
    Column(
        Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .then(if (bottom == null) Modifier.navigationBarsPadding().padding(bottom = 80.dp) else Modifier)
            .padding(start = 16.dp, end = 16.dp, top = if (wide) 28.dp else 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = widest).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            if (wide) Text(title, style = MaterialTheme.typography.headlineMedium)
            content()
        }
    }
    if (bottom != null) {
        Row(
            Modifier.fillMaxWidth().glass(0.dp).navigationBarsPadding().padding(16.dp, 12.dp),
            Arrangement.spacedBy(12.dp), content = bottom,
        )
    }
}
