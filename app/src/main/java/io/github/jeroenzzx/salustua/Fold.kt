@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.jeroenzzx.salustua

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** The FOLD SYSTEM: smoked glass, brushed copper and flat matte black. Nothing here knows about sports. */
object Fold {
    val Obsidian = Color(0xFF0A0A0C)
    val Charcoal = Color(0xFF16171B)
    val Glass = Color(0xFF1E2025)
    val Copper = Color(0xFFC86326)
    val Amber = Color(0xFFD97736)
    val Sand = Color(0xFFE2DFD9)
    val Smoke = Color(0xFF4A4C52)
    val Rim = Color(0x26F4E6D8)

    /** Smoke is too dark to read on glass, so text that matters less is thinned sand. */
    val Quiet = Color(0xFFA9A7A3)
    val Corner = RoundedCornerShape(5.dp)
}

private val Colours = darkColorScheme(
    primary = Fold.Amber, onPrimary = Fold.Obsidian,
    primaryContainer = Fold.Copper, onPrimaryContainer = Fold.Obsidian,
    secondary = Fold.Amber, onSecondary = Fold.Obsidian,
    secondaryContainer = Fold.Glass, onSecondaryContainer = Fold.Sand,
    background = Fold.Obsidian, onBackground = Fold.Sand,
    surface = Fold.Obsidian, onSurface = Fold.Sand,
    surfaceVariant = Fold.Charcoal, onSurfaceVariant = Fold.Quiet,
    surfaceContainer = Fold.Glass, surfaceContainerHigh = Fold.Glass, surfaceContainerHighest = Fold.Glass,
    outline = Fold.Smoke, outlineVariant = Fold.Rim,
    error = Color(0xFFE58A7B), onError = Fold.Obsidian,
)

private fun type(size: Int, medium: Boolean = false) = TextStyle(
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
) { Surface(Modifier.fillMaxSize(), content = content) }

/** Copper with the fine lines of a brush, running along the length. */
private fun Modifier.brushed(upright: Boolean) = drawWithCache {
    val tones = listOf(Color(0xFF9A4A1B), Fold.Amber, Fold.Copper, Color(0xFFE59A62), Fold.Copper, Color(0xFF9A4A1B))
    val metal = if (upright) Brush.verticalGradient(tones) else Brush.horizontalGradient(tones)
    val across = if (upright) size.width else size.height
    onDrawBehind {
        drawRect(metal)
        var at = 0.5f
        var line = 0
        while (at < across) {
            val tint = if (line++ % 2 == 0) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.09f)
            if (upright) drawLine(tint, Offset(at, 0f), Offset(at, size.height))
            else drawLine(tint, Offset(0f, at), Offset(size.width, at))
            at += 2.5f
        }
    }
}

/** A flat black background makes blur invisible, so glass is a see-through tone with a lit rim. */
private fun Modifier.glass(rim: Color = Fold.Rim) =
    background(Fold.Glass.copy(alpha = 0.92f), Fold.Corner).border(1.dp, rim, Fold.Corner)

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().glass().padding(18.dp), Arrangement.spacedBy(12.dp),
) {
    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
    content()
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = Fold.Rim)

/** The one thing to do on a screen. */
@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) = Button(
    onClick, modifier.heightIn(min = 52.dp), enabled, Fold.Corner,
    ButtonDefaults.buttonColors(
        containerColor = Fold.Copper, contentColor = Fold.Obsidian,
        disabledContainerColor = Fold.Charcoal, disabledContentColor = Fold.Quiet,
    ),
) { Text(text) }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Button(
    onClick, modifier.heightIn(min = 52.dp), true, Fold.Corner,
    ButtonDefaults.buttonColors(containerColor = Fold.Glass, contentColor = Fold.Sand),
    border = BorderStroke(1.dp, Fold.Rim),
) { Text(text) }

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = TextButton(
    onClick, modifier.heightIn(min = 48.dp), shape = Fold.Corner, contentPadding = PaddingValues(horizontal = 4.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = Fold.Amber),
) { Text(text) }

/** A shallow slot in the glass, from which a milled copper element slides. */
@Composable
private fun Slot(on: Boolean) {
    val shift by animateFloatAsState(if (on) 1f else 0f, label = "toggle")
    Box(
        Modifier.size(46.dp, 24.dp).drawWithCache {
            val radius = CornerRadius(5.dp.toPx())
            val pin = Size(20.dp.toPx(), size.height - 6.dp.toPx())
            onDrawBehind {
                drawRoundRect(Fold.Obsidian, cornerRadius = radius)
                drawRoundRect(Fold.Copper.copy(alpha = 0.55f * shift), cornerRadius = radius)
                val left = 3.dp.toPx() + shift * (size.width - pin.width - 6.dp.toPx())
                val top = 3.dp.toPx()
                drawRoundRect(if (shift > 0.5f) Fold.Amber else Fold.Smoke, Offset(left, top), pin, CornerRadius(3.dp.toPx()))
                for (line in 1..4) {
                    val x = left + pin.width * line / 5
                    drawLine(Color.Black.copy(alpha = 0.3f), Offset(x, top + 4.dp.toPx()), Offset(x, top + pin.height - 4.dp.toPx()), 1.dp.toPx())
                }
            }
        }.border(1.dp, Fold.Rim, Fold.Corner),
    )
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
    Slot(on)
}

/** One of several, marked with a copper dot. */
@Composable
fun ChoiceRow(title: String, chosen: Boolean, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(6.dp).background(if (chosen) Fold.Amber else Fold.Smoke, Fold.Corner))
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), if (chosen) Fold.Amber else Fold.Sand)
    Text(title, color = if (chosen) Fold.Amber else Fold.Sand)
}

/** A thin copper rail with a milled pin. */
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
        thumb = { Box(Modifier.size(14.dp, 28.dp).brushed(upright = true).border(1.dp, Fold.Rim, Fold.Corner)) },
        track = {
            val part = state.value
            Box(
                Modifier.fillMaxWidth().height(28.dp).drawWithCache {
                    onDrawBehind {
                        drawLine(Fold.Smoke, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
                        drawLine(Fold.Copper, Offset(0f, center.y), Offset(size.width * part, center.y), 3.dp.toPx())
                    }
                },
            )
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
    val Route = lines(
        "M3 19a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15",
        "M15 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
    )
    val Bars = lines("M3 3v18h18", "M8 17v-3", "M13 17V5", "M18 17V9")
    val Person = lines("M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2", "M8 7a4 4 0 1 0 8 0a4 4 0 1 0-8 0")
    val Sliders = lines("M21 5h-7M10 5H3M21 12h-9M8 12H3M21 19h-5M12 19H3M14 2v6M8 9v6M16 16v6")
}

data class Tab(val title: Int, val icon: ImageVector)

@Composable
private fun Dock(tabs: List<Tab>, chosen: Int, modifier: Modifier, onTab: (Int) -> Unit) = Row(
    modifier.glass(Fold.Copper.copy(alpha = 0.7f)).padding(horizontal = 6.dp),
) {
    tabs.forEachIndexed { index, tab ->
        Column(
            Modifier.selectable(index == chosen, role = Role.Tab) { onTab(index) }.size(56.dp, 52.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Icon(tab.icon, stringResource(tab.title), Modifier.size(22.dp), if (index == chosen) Fold.Amber else Fold.Sand)
            Box(Modifier.padding(top = 6.dp).size(22.dp, 2.dp).background(if (index == chosen) Fold.Amber else Color.Transparent))
        }
    }
}

/**
 * Copper anchor, navigation and [content]. Unfolded there is a menu on the left with the dock under it, on the cover
 * screen one column with the dock floating at the bottom. Without [tabs] only the anchor stays.
 */
@Composable
fun Shell(tabs: List<Tab>, chosen: Int, onTab: (Int) -> Unit, content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Fold.Obsidian)) {
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(10.dp).fillMaxHeight().brushed(upright = true))
                Row(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
                    if (tabs.isNotEmpty()) {
                        Column(Modifier.width(264.dp).fillMaxHeight().background(Fold.Charcoal)) {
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
                                tabs, chosen,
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
                Box(Modifier.fillMaxWidth().height(7.dp).brushed(upright = false))
                Box(Modifier.weight(1f)) {
                    content()
                    if (tabs.isNotEmpty()) {
                        Dock(
                            tabs, chosen,
                            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp), onTab,
                        )
                    }
                }
            }
        }
    }

/** One scrolling column, no wider than reads well, with room under it for the dock. */
@Composable
fun Page(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 96.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        content()
    }
}
