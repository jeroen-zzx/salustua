package io.github.jeroenzzx.salustua

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.abs

/*
 * Bronze and frosted glass, drawn by small programs on the graphics chip. One lamp hangs in front of the screen and
 * shifts when the phone is tilted, both ways. Everything made of glass or metal is lit by that same lamp; the black
 * behind it and the text never are. Only the place of the lamp changes, no blur is worked out again.
 */

/** How the phone is held: how far its right side (x) and its top (y) point up, from -1 to 1. */
val LocalLight = staticCompositionLocalOf<State<Offset>> { mutableStateOf(AT_REST) }

/** Held in the hand, half upright. */
private val AT_REST = Offset(0f, 0.6f)

/** Thirty times a second is plenty. */
private const val PAUSE_NS = 33_000_000L

/**
 * Listens only while the screen is in use and the phone is not saving power, and passes on nothing but real movement,
 * so a still phone draws nothing.
 */
@Composable
fun rememberLight(): State<Offset> {
    val context = LocalContext.current
    val light = remember { mutableStateOf(AT_REST) }
    LifecycleResumeEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        var smooth = light.value
        var last = 0L
        val turn = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.timestamp - last < PAUSE_NS) return
                last = event.timestamp
                // The bottom row says which way is up. Unlike pitch and roll it does not jump when the phone is upright.
                SensorManager.getRotationMatrixFromVector(turn, event.values)
                val now = onScreen(turn[6], turn[7], context.display.rotation)
                smooth += (now - smooth) * 0.2f
                if (abs(smooth.x - light.value.x) + abs(smooth.y - light.value.y) > 0.01f) light.value = smooth
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun listen() {
            sensors.unregisterListener(listener)
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            if (sensor != null && !power.isPowerSaveMode) {
                sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        val saving = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = listen()
        }
        context.registerReceiver(
            saving, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED,
        )
        listen()
        onPauseOrDispose {
            sensors.unregisterListener(listener)
            context.unregisterReceiver(saving)
        }
    }
    return light
}

/** From the sides of the phone to the sides of the picture, which turns along when the phone is on its side. */
fun onScreen(x: Float, y: Float, rotation: Int) = when (rotation) {
    Surface.ROTATION_90 -> Offset(y, -x)
    Surface.ROTATION_180 -> Offset(-x, -y)
    Surface.ROTATION_270 -> Offset(-y, x)
    else -> Offset(x, y)
}

/** Where the lamp hangs over a window of this size: a reflection runs to the side that is up. */
fun lampOver(window: Size, held: Offset) =
    Offset(window.width * (0.42f + held.x * 0.7f), window.height * (0.28f - (held.y - AT_REST.y) * 0.7f))

private const val NOISE = """
float hash(float2 p) {
    p = fract(p * float2(0.1031, 0.1137));
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x);
}
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y);
}
half3 bronze(float shine) {
    float3 deep = float3(0.200, 0.148, 0.098);
    float3 espresso = float3(0.369, 0.275, 0.180);
    float3 body = float3(0.659, 0.490, 0.294);
    float3 lit = float3(0.788, 0.659, 0.486);
    float3 spark = float3(0.880, 0.785, 0.640);
    float3 c = mix(deep, espresso, smoothstep(0.0, 0.25, shine));
    c = mix(c, body, smoothstep(0.2, 0.55, shine));
    c = mix(c, lit, smoothstep(0.5, 0.82, shine));
    return half3(mix(c, spark, smoothstep(0.85, 1.15, shine)));
}
"""

/** Flat metal, brushed along its length, with a milled edge. */
private const val BRUSHED = NOISE + """
uniform float2 size;
uniform float2 lamp;
uniform float reach;
uniform float upright;
uniform float density;
half4 main(float2 xy) {
    float2 at = (upright > 0.5 ? xy.yx : xy) / density;
    float2 full = (upright > 0.5 ? size.yx : size) / density;
    float2 spot = (upright > 0.5 ? lamp.yx : lamp) / density;
    // Hairlines: running on for a long way along the metal, a fraction of a point wide across it.
    float scratch = noise(float2(at.x * 0.030, at.y * 7.0)) * 0.4
        + noise(float2(at.x * 0.090 + 40.0, at.y * 13.0)) * 0.6;
    // Brushed metal stretches a reflection across the brushing, so distance that way counts for less.
    float2 far = (at - spot) * float2(1.0, 0.45) / (reach / density * 0.30);
    float window = exp(-dot(far, far));
    float shine = 0.29 + 0.50 * window + (scratch - 0.5) * (0.09 + 0.08 * window);
    shine += 0.22 * (1.0 - smoothstep(0.0, 1.2, at.y));
    shine -= 0.26 * smoothstep(full.y - 1.5, full.y, at.y);
    return half4(bronze(shine), 1.0);
}
"""

/** The main button: from espresso to bronze, hardly brushed, so the words stay easy to read. */
private const val PLATE = NOISE + """
uniform float2 size;
uniform float2 lamp;
uniform float reach;
uniform float density;
half4 main(float2 xy) {
    float2 uv = xy / size;
    float2 at = xy / density;
    float3 c = mix(float3(0.369, 0.275, 0.180), float3(0.659, 0.490, 0.294), smoothstep(0.15, 1.1, uv.x * 0.9 + uv.y * 0.15));
    float2 far = (xy - lamp) / (reach * 0.55);
    c = mix(c, float3(0.788, 0.659, 0.486), 0.12 * exp(-dot(far, far)));
    c += (noise(float2(at.x * 0.06, at.y * 9.0)) - 0.5) * 0.022;
    c *= 1.04 - 0.12 * uv.y;
    return half4(half3(c), 1.0);
}
"""

/** The face of a pin turned on a lathe: rings, with the light fanning out from the middle. */
private const val TURNED = NOISE + """
uniform float2 size;
uniform float2 lamp;
uniform float reach;
uniform float density;
uniform float warm;
half4 main(float2 xy) {
    float2 p = (xy - size * 0.5) / (size.x * 0.5);
    float r = length(p);
    // The fan points at the lamp, wherever that is.
    float2 to = lamp - size * 0.5;
    float angle = atan(p.y, p.x) - atan(to.y, to.x + 0.01);
    float fan = pow(abs(cos(angle)), 5.0) * 0.46 + pow(abs(cos(angle + 1.15)), 24.0) * 0.22;
    float rings = noise(float2(r * size.x / density * 1.5, 3.0)) - 0.5;
    float shine = 0.34 + fan * smoothstep(0.0, 0.35, r) + 0.18 * (1.0 - smoothstep(0.0, 0.4, r)) + rings * 0.24;
    // A rounded edge that catches light above and loses it below.
    float edge = smoothstep(0.80, 0.90, r);
    shine = mix(shine, 0.48 - p.y * 0.45, edge);
    float3 metal = float3(bronze(shine));
    float grey = dot(metal, float3(0.3, 0.6, 0.1));
    metal = mix(float3(grey) * float3(0.52, 0.54, 0.58), metal, warm);
    float cover = 1.0 - smoothstep(1.0 - 1.6 / size.x * 2.0, 1.0, r);
    return half4(half3(metal) * half(cover), half(cover));
}
"""

/** Smoked glass: one soft pool of light under the lamp, and the grain of frosting. */
private const val FROSTED = NOISE + """
uniform float2 size;
uniform float2 lamp;
uniform float reach;
uniform float density;
uniform float clear;
half4 main(float2 xy) {
    float3 c = float3(0.108, 0.115, 0.133);
    // Frosting is a little lighter where it faces up.
    c += 0.022 * (1.0 - smoothstep(0.0, 150.0 * density, xy.y));
    float2 far = (xy - lamp) / (reach * 0.36);
    c = mix(c, float3(0.788, 0.659, 0.486), 0.08 * exp(-dot(far, far)));
    float grain = hash(floor(xy)) - 0.5;
    float cloud = noise(xy / density * 0.35) - 0.5;
    c += grain * 0.020 + cloud * 0.006;
    half a = half(clear);
    return half4(half3(c) * a, a);
}
"""

private class Shade(program: String) {
    val shader = RuntimeShader(program)
    val brush = ShaderBrush(shader)

    fun aim(size: Size, lamp: Lamp, density: Float) {
        val at = lamp.at
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("lamp", at.x, at.y)
        shader.setFloatUniform("reach", lamp.reach)
        shader.setFloatUniform("density", density)
    }
}

/** The one lamp, as seen from something that sits at [place] in the window. */
private class Lamp(private val light: State<Offset>, private val window: Size) {
    var place by mutableStateOf(Offset.Zero)
    val at get() = lampOver(window, light.value) - place
    val reach = maxOf(window.width, window.height, 1f)
}

/** Draws with the lamp, wherever on the screen this ends up. Only drawing is done again when it moves. */
private fun Modifier.lit(draw: CacheDrawScope.(Lamp) -> DrawResult): Modifier = composed {
    val light = LocalLight.current
    val window = LocalWindowInfo.current.containerSize
    val lamp = remember(light, window) { Lamp(light, window.toSize()) }
    onGloballyPositioned { lamp.place = it.positionInRoot() }.drawWithCache { draw(lamp) }
}

/** Brushed bronze as the background, cut to [corner]. */
fun Modifier.bronze(upright: Boolean = false, corner: Dp = 0.dp): Modifier = lit { lamp ->
    val shade = Shade(BRUSHED)
    shade.shader.setFloatUniform("upright", if (upright) 1f else 0f)
    onDrawBehind {
        shade.aim(size, lamp, density)
        drawRoundRect(shade.brush, cornerRadius = CornerRadius(corner.toPx()))
    }
}

/** The plate of the main button, with a fine lit upper edge. */
fun Modifier.plate(corner: Dp = Fold.Radius): Modifier = lit { lamp ->
    val shade = Shade(PLATE)
    val radius = CornerRadius(corner.toPx())
    val line = 1.dp.toPx()
    val edge = Brush.verticalGradient(
        0f to Fold.Champagne, 0.3f to Fold.Champagne.copy(alpha = 0.15f), 1f to Color.Black.copy(alpha = 0.35f),
    )
    onDrawBehind {
        shade.aim(size, lamp, density)
        drawRoundRect(shade.brush, cornerRadius = radius)
        drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), radius, style = Stroke(line))
    }
}

/** A turned pin, bronze when [warm] is 1 and dull steel when it is 0. */
fun Modifier.turned(warm: () -> Float = { 1f }): Modifier = lit { lamp ->
    val shade = Shade(TURNED)
    // The shadow it throws into the slot.
    val below = size.center + Offset(0f, 2.dp.toPx())
    val shadow = Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), below, size.width * 0.66f)
    onDrawBehind {
        drawCircle(shadow, size.width * 0.66f, below)
        shade.aim(size, lamp, density)
        shade.shader.setFloatUniform("warm", warm())
        drawRect(shade.brush)
    }
}

/** A sheet of frosted glass with a thin rim that lights up near the lamp. [clear] below one lets what is behind through. */
fun Modifier.glass(corner: Dp = Fold.Radius, clear: Float = 1f, bronzeRim: Boolean = false): Modifier = lit { lamp ->
    val shade = Shade(FROSTED)
    shade.shader.setFloatUniform("clear", clear)
    val radius = CornerRadius(corner.toPx())
    val line = 1.dp.toPx()
    val inner = Size(size.width - line, size.height - line)
    val rim = if (bronzeRim) {
        listOf(Fold.Champagne.copy(alpha = 0.9f), Fold.Bronze.copy(alpha = 0.55f))
    } else {
        listOf(Fold.Champagne.copy(alpha = 0.42f), Fold.Rim)
    }
    onDrawBehind {
        shade.aim(size, lamp, density)
        drawRoundRect(shade.brush, cornerRadius = radius)
        drawRoundRect(
            Brush.radialGradient(rim, lamp.at, lamp.reach * 0.4f),
            Offset(line / 2, line / 2), inner, radius, style = Stroke(line),
        )
    }
}

/** A shallow slot milled into the glass: dark, shaded at the top and lit at the lower lip. */
fun Modifier.slot(corner: Dp, bronze: () -> Float = { 0f }): Modifier = lit { lamp ->
    val shade = Shade(BRUSHED)
    shade.shader.setFloatUniform("upright", 0f)
    val radius = CornerRadius(corner.toPx())
    val line = 1.dp.toPx()
    val depth = Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.6f), 0.35f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent,
    )
    val lip = Brush.verticalGradient(listOf(Color(0x99000000), Color(0x33F4E6D8)))
    onDrawBehind {
        drawRoundRect(Color(0xFF0E0F12), cornerRadius = radius)
        val part = bronze()
        if (part > 0f) {
            shade.aim(size, lamp, density)
            drawRoundRect(shade.brush, cornerRadius = radius, alpha = part * 0.6f)
        }
        drawRoundRect(depth, cornerRadius = radius)
        drawRoundRect(
            lip, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), radius, style = Stroke(line),
        )
    }
}
