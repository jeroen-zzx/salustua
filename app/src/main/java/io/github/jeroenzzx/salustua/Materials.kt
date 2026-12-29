package io.github.jeroenzzx.salustua

import android.content.Context
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.abs

/*
 * Copper and frosted glass, drawn by small programs on the graphics chip. Pictures would look the same everywhere;
 * these follow the shape they are on, and the reflections move along when the phone is tilted.
 */

/** Which way the light falls, from -1 to 1 in both directions, after how the phone is held. */
val LocalLight = staticCompositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

/** Listens only while the screen is in use, and passes on nothing but real movement, so a still phone draws nothing. */
@Composable
fun rememberLight(): State<Offset> {
    val context = LocalContext.current
    val light = remember { mutableStateOf(Offset.Zero) }
    LifecycleResumeEffect(Unit) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        var smooth = light.value
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = Offset(event.values[0], event.values[1]) / SensorManager.GRAVITY_EARTH
                smooth += (now - smooth) * 0.15f
                if (abs(smooth.x - light.value.x) + abs(smooth.y - light.value.y) > 0.02f) light.value = smooth
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
        }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    return light
}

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
half3 copper(float shine) {
    float3 deep = float3(0.40, 0.185, 0.085);
    float3 body = float3(0.77, 0.415, 0.215);
    float3 lit = float3(0.925, 0.635, 0.435);
    float3 white = float3(1.0, 0.86, 0.74);
    float3 c = mix(deep, body, smoothstep(0.0, 0.45, shine));
    c = mix(c, lit, smoothstep(0.42, 0.8, shine));
    return half3(mix(c, white, smoothstep(0.82, 1.1, shine)));
}
"""

/** Flat metal, brushed along its length, with a milled edge. */
private const val BRUSHED = NOISE + """
uniform float2 size;
uniform float2 light;
uniform float upright;
uniform float density;
half4 main(float2 xy) {
    float2 at = (upright > 0.5 ? xy.yx : xy) / density;
    float2 full = (upright > 0.5 ? size.yx : size) / density;
    // Hairlines: running on for a long way along the metal, a fraction of a point wide across it.
    float scratch = noise(float2(at.x * 0.010, at.y * 5.0)) * 0.45
        + noise(float2(at.x * 0.028 + 40.0, at.y * 9.0)) * 0.35
        + noise(float2(at.x * 0.004 + 90.0, at.y * 1.6)) * 0.20;
    float tilt = upright > 0.5 ? light.y : light.x;
    float along = at.x / max(full.x, 1.0);
    // One wide reflection, softly rolling off to both sides, and a fainter one at the far end.
    float window = exp(-pow((along - 0.36 - tilt * 0.35) / 0.26, 2.0));
    float far = exp(-pow((along - 1.02 - tilt * 0.35) / 0.16, 2.0));
    float shine = 0.34 + 0.34 * window + 0.16 * far + (scratch - 0.5) * (0.16 + 0.14 * window);
    float across = at.y;
    shine += 0.26 * (1.0 - smoothstep(0.0, 1.2, across));
    shine -= 0.30 * smoothstep(full.y - 1.5, full.y, across);
    return half4(copper(shine), 1.0);
}
"""

/** The face of a pin turned on a lathe: rings, with the light fanning out from the middle. */
private const val TURNED = NOISE + """
uniform float2 size;
uniform float2 light;
uniform float density;
uniform float warm;
half4 main(float2 xy) {
    float2 p = (xy - size * 0.5) / (size.x * 0.5);
    float r = length(p);
    float angle = atan(p.y, p.x) + 0.7 - light.x * 1.6 + light.y * 0.5;
    float fan = pow(abs(cos(angle)), 5.0) * 0.55 + pow(abs(cos(angle + 1.15)), 24.0) * 0.30;
    float rings = noise(float2(r * size.x / density * 1.5, 3.0)) - 0.5;
    float shine = 0.30 + fan * smoothstep(0.0, 0.35, r) + 0.18 * (1.0 - smoothstep(0.0, 0.4, r)) + rings * 0.28;
    // A rounded edge that catches light above and loses it below.
    float edge = smoothstep(0.80, 0.90, r);
    shine = mix(shine, 0.45 - p.y * 0.55, edge);
    float3 metal = float3(copper(shine));
    float grey = dot(metal, float3(0.3, 0.6, 0.1));
    metal = mix(float3(grey) * float3(0.52, 0.54, 0.58), metal, warm);
    float cover = 1.0 - smoothstep(1.0 - 1.6 / size.x * 2.0, 1.0, r);
    return half4(half3(metal) * half(cover), half(cover));
}
"""

/** Smoked glass: light from above on the left, a trace of copper below on the right, and the grain of frosting. */
private const val FROSTED = NOISE + """
uniform float2 size;
uniform float2 light;
uniform float density;
uniform float clear;
half4 main(float2 xy) {
    float2 uv = xy / size;
    float reach = min(size.x, 420.0 * density);
    float glow = 1.0 - smoothstep(0.0, 1.0, length((xy - float2(size.x * (0.22 + light.x * 0.25), -0.10 * reach)) / float2(reach * 1.1, reach * 0.75)));
    float ember = 1.0 - smoothstep(0.0, 1.0, length((xy - float2(size.x, size.y)) / float2(reach * 0.65, reach * 0.45)));
    float3 c = float3(0.104, 0.110, 0.128);
    c += float3(0.082, 0.086, 0.094) * glow;
    c += float3(0.060, 0.028, 0.010) * ember;
    c -= 0.016 * uv.y;
    // A window reflected at a slant: crisp on one side, fading out on the other.
    float slant = (xy.x + xy.y * 0.55) / reach - 0.62 - light.x * 0.5;
    c += float3(0.030, 0.031, 0.034) * smoothstep(0.0, 0.012, slant) * (1.0 - smoothstep(0.0, 0.42, slant)) * (1.0 - 0.6 * uv.y);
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

    fun aim(size: Size, light: Offset, density: Float) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("light", light.x, light.y)
        shader.setFloatUniform("density", density)
    }
}

/** Brushed copper as the background, cut to [corner]. */
fun Modifier.copper(upright: Boolean = false, corner: Dp = 0.dp): Modifier = composed {
    val light = LocalLight.current
    drawWithCache {
        val shade = Shade(BRUSHED)
        shade.shader.setFloatUniform("upright", if (upright) 1f else 0f)
        onDrawBehind {
            shade.aim(size, light.value, density)
            drawRoundRect(shade.brush, cornerRadius = CornerRadius(corner.toPx()))
        }
    }
}

/** A turned pin, copper when [warm] is 1 and dull steel when it is 0. */
fun Modifier.turned(warm: () -> Float = { 1f }): Modifier = composed {
    val light = LocalLight.current
    drawWithCache {
        val shade = Shade(TURNED)
        onDrawBehind {
            // The shadow it throws into the slot.
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                    center + Offset(0f, 2.dp.toPx()), size.width * 0.66f,
                ),
                size.width * 0.66f, center + Offset(0f, 2.dp.toPx()),
            )
            shade.aim(size, light.value, density)
            shade.shader.setFloatUniform("warm", warm())
            drawRect(shade.brush)
        }
    }
}

/** A sheet of frosted glass with a lit rim. [clear] below one lets what is behind it through. */
fun Modifier.glass(corner: Dp = 6.dp, clear: Float = 1f, copperRim: Boolean = false): Modifier = composed {
    val light = LocalLight.current
    drawWithCache {
        val shade = Shade(FROSTED)
        shade.shader.setFloatUniform("clear", clear)
        val radius = CornerRadius(corner.toPx())
        val line = 1.dp.toPx()
        val inner = Size(size.width - line, size.height - line)
        val rim = Brush.linearGradient(
            if (copperRim) {
                listOf(Color(0xCCE59A62), Color(0x99C86326), Color(0x66C86326), Color(0xCCD97736))
            } else {
                listOf(Color(0x5CF4E6D8), Color(0x24F4E6D8), Color(0x14F4E6D8), Color(0x59D97736))
            },
            Offset.Zero, Offset(size.width, size.height),
        )
        // Where the light grazes the upper edge.
        val gleam = Brush.horizontalGradient(
            0f to Color.Transparent, 0.25f to Color(0x66FFF1E4), 0.55f to Color(0x33E59A62), 0.8f to Color.Transparent,
        )
        onDrawBehind {
            shade.aim(size, light.value, density)
            drawRoundRect(shade.brush, cornerRadius = radius)
            drawRoundRect(rim, Offset(line / 2, line / 2), inner, radius, style = Stroke(line))
            drawLine(gleam, Offset(radius.x, line / 2), Offset(size.width - radius.x, line / 2), line)
        }
    }
}

/** A slot milled into the glass: dark, shaded at the top and lit at the lower lip. */
fun Modifier.slot(corner: Dp, copper: () -> Float = { 0f }): Modifier = composed {
    val light = LocalLight.current
    drawWithCache {
        val shade = Shade(BRUSHED)
        shade.shader.setFloatUniform("upright", 0f)
        val radius = CornerRadius(corner.toPx())
        val line = 1.dp.toPx()
        val depth = Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.75f), 0.35f to Color.Black.copy(alpha = 0.25f), 1f to Color.Transparent,
        )
        val lip = Brush.verticalGradient(listOf(Color(0x99000000), Color(0x40F4E6D8)))
        onDrawBehind {
            drawRoundRect(Color(0xFF0E0F12), cornerRadius = radius)
            val part = copper()
            if (part > 0f) {
                shade.aim(size, light.value, density)
                drawRoundRect(shade.brush, cornerRadius = radius, alpha = part * 0.85f)
            }
            drawRoundRect(depth, cornerRadius = radius)
            drawRoundRect(
                lip, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), radius, style = Stroke(line),
            )
        }
    }
}
