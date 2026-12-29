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
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Surface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.launch

/*
 * FOLD SYSTEM 3.3: bronze and frosted glass, drawn by small programs on the graphics chip.
 *
 * There is one light and it is the sun. Its place in the sky follows from the time and the time zone, so no app has to
 * ask where the phone is. The sensors say how the phone is held. What a mirror shows also depends on the eye that looks
 * into it, so the reflection follows from the sun and the eye together: it runs along as soon as the phone tilts, and it
 * leans to the side of the sun. The black behind it and the text are never lit.
 *
 * The programs at the end are the same, letter for letter, as those in the design lab. Change them there first.
 */

/** Why the light does not move along with the phone. */
enum class Still { SAVING_POWER, ANIMATIONS_OFF, NO_SENSOR }

/**
 * Where the light comes from: [sun] is right (x) and up (y) along the screen, -1 to 1. [glint] is where its reflection
 * went, measured the same way. [red], [green] and [blue] colour it.
 */
class Light(val sun: State<Offset>, val glint: State<Offset>, private val sky: State<Sky>, private val still: State<Still?>) {
    val because get() = still.value
    val red get() = sky.value.red
    val green get() = sky.value.green
    val blue get() = sky.value.blue
}

val LocalLight = staticCompositionLocalOf {
    Light(mutableStateOf(AT_REST), mutableStateOf(AT_REST * SUN_SHARE), mutableStateOf(Sky.NOON), mutableStateOf(null))
}

/** The light on a phone held half upright, under a high sun. */
private val AT_REST = Offset(0f, 0.6f)

/** How much of the reflection is set by the sun. The rest follows the hand. */
private const val SUN_SHARE = 0.25f

private const val THIRTY_TIMES_A_SECOND = 33_333
private const val EVERY_MINUTE = 60_000L

/** Less than a trembling hand. A phone that lies still draws nothing. */
private const val STILL = 0.004f

/**
 * Listens only while the screen is in use. When the phone saves power, or animations are switched off in the settings,
 * the light keeps still, and [Light.because] says why.
 */
@Composable
fun rememberLight(looks: LookStore): Light {
    val context = LocalContext.current
    var aim by remember { mutableStateOf(AT_REST) }
    var mirrored by remember { mutableStateOf(AT_REST * SUN_SHARE) }
    val sun = remember { Animatable(aim, Offset.VectorConverter) }
    val glint = remember { Animatable(mirrored, Offset.VectorConverter) }
    val still = remember { mutableStateOf<Still?>(null) }
    val sky = remember { mutableStateOf(Sky.now()) }
    // The sensor speaks thirty times a second, the spring fills in the frames between.
    LaunchedEffect(Unit) {
        snapshotFlow { aim to mirrored }.collect { (from, to) ->
            // Started apart, because a spring that is taken over keeps its speed and one that is cancelled does not.
            launch { sun.animateTo(from, spring(Spring.DampingRatioNoBouncy, stiffness = 60f)) }
            launch { glint.animateTo(to, spring(Spring.DampingRatioNoBouncy, stiffness = 120f)) }
        }
    }
    LifecycleResumeEffect(looks.look.inPowerSave) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val turn = FloatArray(9)
        val eye = Eye()
        var looked = 0L
        sky.value = Sky.now()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = System.currentTimeMillis()
                if (now - looked > EVERY_MINUTE) {
                    looked = now
                    sky.value = Sky.now()
                }
                SensorManager.getRotationMatrixFromVector(turn, event.values)
                val rotation = context.display.rotation
                val from = seenBy(turn, sky.value, rotation)
                val seen = eye.seenBy(turn, rotation)
                val to = Offset(seen.x * looks.look.sideways, seen.y * looks.look.forward) + from * SUN_SHARE
                if ((from - aim).getDistance() > STILL || (to - mirrored).getDistance() > STILL) {
                    aim = from
                    mirrored = to
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun listen() {
            sensors.unregisterListener(listener)
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val moving = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            still.value = when {
                sensor == null -> Still.NO_SENSOR
                power.isPowerSaveMode && !looks.look.inPowerSave -> Still.SAVING_POWER
                !moving -> Still.ANIMATIONS_OFF
                else -> null
            }
            if (sensor != null && still.value == null) {
                sensors.registerListener(listener, sensor, THIRTY_TIMES_A_SECOND)
            } else {
                aim = AT_REST
                mirrored = AT_REST * SUN_SHARE
            }
        }
        val saving = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = listen()
        }
        ContextCompat.registerReceiver(
            context, saving, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        listen()
        onPauseOrDispose {
            sensors.unregisterListener(listener)
            context.unregisterReceiver(saving)
        }
    }
    return remember { Light(sun.asState(), glint.asState(), sky, still) }
}

/** The light of [sky] along the sides of the screen. [turn] is the matrix Android makes of the rotation sensor. */
fun seenBy(turn: FloatArray, sky: Sky, rotation: Int): Offset = onScreen(
    turn[0] * sky.east + turn[3] * sky.north + turn[6] * sky.up,
    turn[1] * sky.east + turn[4] * sky.north + turn[7] * sky.up,
    rotation,
)

/**
 * The eye of whoever holds the phone. It looks straight at the screen and stays where it is when the phone tilts, which
 * is what makes a reflection run. Turned away further than [LEASH], for instance by walking around, it comes along.
 */
class Eye {
    /** East, north and up. */
    private var place: FloatArray? = null

    /** Where the eye is along the sides of the screen, for a phone held as in [turn]. */
    fun seenBy(turn: FloatArray, rotation: Int): Offset {
        val face = floatArrayOf(turn[2], turn[5], turn[8])
        val eye = place ?: face
        val ahead = eye[0] * face[0] + eye[1] * face[1] + eye[2] * face[2]
        val now = if (ahead >= cos(LEASH)) {
            eye
        } else {
            val aside = FloatArray(3) { eye[it] - face[it] * ahead }
            val length = sqrt(aside[0] * aside[0] + aside[1] * aside[1] + aside[2] * aside[2])
            // Turned exactly away there is no nearest side, so it starts anew.
            if (length < 0.001f) face else FloatArray(3) { face[it] * cos(LEASH) + aside[it] / length * sin(LEASH) }
        }
        place = now
        return onScreen(
            turn[0] * now[0] + turn[3] * now[1] + turn[6] * now[2],
            turn[1] * now[0] + turn[4] * now[1] + turn[7] * now[2],
            rotation,
        )
    }

    private companion object {
        /** Thirty-five degrees. */
        const val LEASH = 0.611f
    }
}

/** From the sides of the phone to the sides of the picture, which turns along when the phone is on its side. */
fun onScreen(x: Float, y: Float, rotation: Int) = when (rotation) {
    Surface.ROTATION_90 -> Offset(y, -x)
    Surface.ROTATION_180 -> Offset(-x, -y)
    Surface.ROTATION_270 -> Offset(-y, x)
    else -> Offset(x, y)
}

// The sky ------------------------------------------------------------------------------------------------------------

/** Where the light comes from in the world, as a direction of length one, and its colour. */
class Sky(val east: Float, val north: Float, val up: Float, val red: Float, val green: Float, val blue: Float) {
    companion object {
        val NOON = Sky(0f, 0f, 1f, 1f, 1f, 1f)

        fun now() = at(System.currentTimeMillis(), TimeZone.getDefault())

        fun at(millis: Long, zone: TimeZone): Sky {
            val (latitude, longitude) = placeOf(zone)
            val sun = sunAt(millis, latitude, longitude)
            val day = ease(-6.0, 2.0, sun.height)
            // The winter sun is so low that glass would hardly catch it, so the light never comes from below thirty
            // degrees. At night a soft lamp takes over, almost overhead.
            val height = Math.toRadians(70.0 + (max(sun.height, 30.0) - 70.0) * day)
            val side = Math.toRadians(sun.compass)
            // From gold when the sun is low to plain white.
            val white = ease(4.0, 24.0, sun.height)
            fun colour(night: Double, low: Double) = (night + (low + (1.0 - low) * white - night) * day).toFloat()
            return Sky(
                (cos(height) * sin(side)).toFloat(), (cos(height) * cos(side)).toFloat(), sin(height).toFloat(),
                colour(0.86, 1.12), colour(0.78, 0.96), colour(0.70, 0.82),
            )
        }
    }
}

private fun ease(from: Double, to: Double, value: Double): Double {
    val x = ((value - from) / (to - from)).coerceIn(0.0, 1.0)
    return x * x * (3 - 2 * x)
}

/** [compass] in degrees from the north by way of the east, [height] in degrees above the horizon. */
class Sun(val compass: Double, val height: Double)

/** The short formula of the Astronomical Almanac, good to a tenth of a degree. */
fun sunAt(millis: Long, latitude: Double, longitude: Double): Sun {
    val days = millis / 86_400_000.0 - 10_957.5 // since noon on 1 January 2000
    val anomaly = Math.toRadians(357.529 + 0.98560028 * days)
    val along = Math.toRadians(280.459 + 0.98564736 * days + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
    val slant = Math.toRadians(23.439 - 0.00000036 * days)
    val ascension = atan2(cos(slant) * sin(along), cos(along))
    val declination = asin(sin(slant) * sin(along))
    val hour = Math.toRadians((18.697374558 + 24.06570982441908 * days) * 15 % 360 + longitude) - ascension
    val here = Math.toRadians(latitude)
    val height = asin(sin(here) * sin(declination) + cos(here) * cos(declination) * cos(hour))
    val compass = atan2(-sin(hour), tan(declination) * cos(here) - sin(here) * cos(hour))
    return Sun((Math.toDegrees(compass) + 360) % 360, Math.toDegrees(height))
}

/**
 * Latitude and longitude of the city that names the time zone, in whole degrees. Near enough for a reflection, and it
 * needs no permission. A zone that is not in the list gets the middle of its hour.
 */
fun placeOf(zone: TimeZone): Pair<Double, Double> {
    val name = zone.id
    val start = ZONE_PLACES.indexOf("|" + name.substringBefore('/') + ":")
    if (start >= 0) {
        val end = ZONE_PLACES.indexOf('|', start + 1).let { if (it < 0) ZONE_PLACES.length else it }
        val city = name.substringAfter('/')
        ZONE_PLACES.substring(ZONE_PLACES.indexOf(':', start) + 1, end).split(',').forEach {
            val (one, latitude, longitude) = it.split(' ')
            if (one == city) return latitude.toDouble() to longitude.toDouble()
        }
    }
    return 45.0 to zone.rawOffset / 240_000.0
}

// The materials ------------------------------------------------------------------------------------------------------

/** Android draws with programs like these from version 13. Before that a plain [stand] takes their place. */
private class Shade(program: String, stand: Brush) {
    private val shader = if (Build.VERSION.SDK_INT >= 33) RuntimeShader(program) else null
    val brush = if (Build.VERSION.SDK_INT >= 33 && shader != null) ShaderBrush(shader) else stand

    fun set(name: String, value: Float) {
        if (Build.VERSION.SDK_INT >= 33) shader?.setFloatUniform(name, value)
    }

    fun set(name: String, x: Float, y: Float) {
        if (Build.VERSION.SDK_INT >= 33) shader?.setFloatUniform(name, x, y)
    }

    fun set(name: String, x: Float, y: Float, z: Float) {
        if (Build.VERSION.SDK_INT >= 33) shader?.setFloatUniform(name, x, y, z)
    }
}

/**
 * Paints with [program], lit by the one light, wherever on the screen this ends up. Only drawing is done again when the
 * light moves. [more] fills in what belongs to one material.
 */
private fun Modifier.lit(program: String, corner: Dp, stand: Brush, more: Shade.() -> Unit = {}): Modifier = composed {
    val light = LocalLight.current
    val looks = LocalLooks.current
    val window = LocalWindowInfo.current.containerSize
    var place by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { place = it.positionInRoot() }.drawWithCache {
        val shade = Shade(program, stand)
        val radius = minOf(corner.toPx(), size.minDimension / 2)
        shade.set("uSize", size.width, size.height)
        shade.set("uWindow", window.width.toFloat(), window.height.toFloat())
        shade.set("uDp", density)
        shade.set("uRadius", radius)
        shade.set("uWide", if (window.width.toDp() >= 600.dp) 1f else 0f)
        onDrawBehind {
            val look = looks.look
            shade.set("uLine", look.line.ordinal.toFloat())
            shade.set("uWarm", look.warmth)
            shade.set("uGain", look.bronze, look.glass, look.grain)
            val sun = light.sun.value
            val glint = light.glint.value
            shade.set("uSun", sun.x, sun.y)
            shade.set("uGlint", glint.x, glint.y)
            shade.set("uLamp", light.red, light.green, light.blue)
            shade.set("uOrigin", place.x, place.y)
            shade.more()
            // The program rounds the corners by itself, the stand-in needs help.
            if (Build.VERSION.SDK_INT >= 33) drawRect(shade.brush) else drawRoundRect(shade.brush, cornerRadius = CornerRadius(radius))
        }
    }
}

/** Flat black with the bronze line that runs behind the glass. Once, under everything else. */
fun Modifier.backdrop(): Modifier = lit(LIB + BACKDROP, 0.dp, SolidColor(Fold.Obsidian))

/** Bronze for something thin: a gauge, a rail, the mark next to what is chosen. */
fun Modifier.bronze(upright: Boolean = false, corner: Dp = 0.dp): Modifier =
    lit(LIB + BRONZE, corner, SolidColor(Fold.Bronze)) {
        set("uKind", 2f)
        set("uAxis", if (upright) 1f else 0f)
        set("uWarmth", 1f)
    }

/** The main button: dark bronze whose upper edge catches the light, so the words stay easy to read. */
fun Modifier.plate(corner: Dp = Fold.Radius): Modifier = lit(LIB + BRONZE, corner, SolidColor(Fold.Espresso)) {
    set("uKind", 1f)
    set("uAxis", 0f)
    set("uWarmth", 1f)
}

/** The satin pin of a toggle or a slider, bronze when [warm] is 1 and graphite when it is 0. */
fun Modifier.pin(corner: Dp, upright: Boolean = false, warm: () -> Float = { 1f }): Modifier =
    lit(LIB + BRONZE, corner, SolidColor(Fold.Bronze)) {
        set("uKind", 0f)
        set("uAxis", if (upright) 1f else 0f)
        set("uWarmth", warm())
    }

/**
 * A sheet of frosted glass. [clear] below one lets what is behind through, for a dock with real blur under it.
 * [bronzeRim] marks what is chosen.
 */
fun Modifier.glass(corner: Dp = Fold.Radius, clear: Float = 1f, bronzeRim: Boolean = false): Modifier =
    // Kept as a picture until something on it changes, so a photo moving beside it doesn't draw it again.
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .lit(LIB + GLASS, corner, SolidColor(Fold.Glass.copy(alpha = clear))) {
            set("uClear", clear)
            set("uRim", if (bronzeRim) 1f else 0f)
        }

/** A shallow slot in the glass: dark, a little darker at the top. [bronze] from 0 to 1 warms it when it is switched on. */
fun Modifier.slot(corner: Dp, bronze: () -> Float = { 0f }): Modifier = drawWithCache {
    val radius = CornerRadius(corner.toPx())
    val line = 1.dp.toPx()
    val inner = Size(size.width - line, size.height - line)
    val lip = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color(0x14E2DFD9)))
    onDrawBehind {
        drawRoundRect(Color.Black.copy(alpha = 0.42f), cornerRadius = radius)
        val part = bronze()
        if (part > 0f) drawRoundRect(Fold.Espresso, cornerRadius = radius, alpha = part * 0.35f)
        drawRoundRect(lip, Offset(line / 2, line / 2), inner, radius, style = Stroke(line))
    }
}

// The time zones ------------------------------------------------------------------------------------------------------

/** From zone.tab in the time zone database (public domain): area, then city, latitude and longitude. */
private const val ZONE_PLACES =
    "|Africa:Abidjan 5 -4,Accra 6 0,Addis_Ababa 9 39,Algiers 37 3,Asmara 15 39,Bamako 13 -8,Bangui 4 19,Banju" +
    "l 13 -17,Bissau 12 -16,Blantyre -16 35,Brazzaville -4 15,Bujumbura -3 29,Cairo 30 31,Casablanca 34 -8,Ce" +
    "uta 36 -5,Conakry 10 -14,Dakar 15 -17,Dar_es_Salaam -7 39,Djibouti 12 43,Douala 4 10,El_Aaiun 27 -13,Fre" +
    "etown 8 -13,Gaborone -25 26,Harare -18 31,Johannesburg -26 28,Juba 5 32,Kampala 0 32,Khartoum 16 33,Kiga" +
    "li -2 30,Kinshasa -4 15,Lagos 6 3,Libreville 0 9,Lome 6 1,Luanda -9 13,Lubumbashi -12 27,Lusaka -15 28,M" +
    "alabo 4 9,Maputo -26 33,Maseru -29 28,Mbabane -26 31,Mogadishu 2 45,Monrovia 6 -11,Nairobi -1 37,Ndjamen" +
    "a 12 15,Niamey 14 2,Nouakchott 18 -16,Ouagadougou 12 -2,Porto-Novo 6 3,Sao_Tome 0 7,Tripoli 33 13,Tunis " +
    "37 10,Windhoek -23 17|America:Adak 52 -177,Anchorage 61 -150,Anguilla 18 -63,Antigua 17 -62,Araguaina -7" +
    " -48,Argentina/Buenos_Aires -35 -58,Argentina/Catamarca -28 -66,Argentina/Cordoba -31 -64,Argentina/Juju" +
    "y -24 -65,Argentina/La_Rioja -29 -67,Argentina/Mendoza -33 -69,Argentina/Rio_Gallegos -52 -69,Argentina/" +
    "Salta -25 -65,Argentina/San_Juan -32 -69,Argentina/San_Luis -33 -66,Argentina/Tucuman -27 -65,Argentina/" +
    "Ushuaia -55 -68,Aruba 12 -70,Asuncion -25 -58,Atikokan 49 -92,Bahia -13 -39,Bahia_Banderas 21 -105,Barba" +
    "dos 13 -60,Belem -1 -48,Belize 18 -88,Blanc-Sablon 51 -57,Boa_Vista 3 -61,Bogota 5 -74,Boise 44 -116,Cam" +
    "bridge_Bay 69 -105,Campo_Grande -20 -55,Cancun 21 -87,Caracas 10 -67,Cayenne 5 -52,Cayman 19 -81,Chicago" +
    " 42 -88,Chihuahua 29 -106,Ciudad_Juarez 32 -106,Costa_Rica 10 -84,Coyhaique -46 -72,Creston 49 -117,Cuia" +
    "ba -16 -56,Curacao 12 -69,Danmarkshavn 77 -19,Dawson 64 -139,Dawson_Creek 56 -120,Denver 40 -105,Detroit" +
    " 42 -83,Dominica 15 -61,Edmonton 54 -113,Eirunepe -7 -70,El_Salvador 14 -89,Fort_Nelson 59 -123,Fortalez" +
    "a -4 -38,Glace_Bay 46 -60,Goose_Bay 53 -60,Grand_Turk 21 -71,Grenada 12 -62,Guadeloupe 16 -62,Guatemala " +
    "15 -91,Guayaquil -2 -80,Guyana 7 -58,Halifax 45 -64,Havana 23 -82,Hermosillo 29 -111,Indiana/Indianapoli" +
    "s 40 -86,Indiana/Knox 41 -87,Indiana/Marengo 38 -86,Indiana/Petersburg 38 -87,Indiana/Tell_City 38 -87,I" +
    "ndiana/Vevay 39 -85,Indiana/Vincennes 39 -88,Indiana/Winamac 41 -87,Inuvik 68 -134,Iqaluit 64 -68,Jamaic" +
    "a 18 -77,Juneau 58 -134,Kentucky/Louisville 38 -86,Kentucky/Monticello 37 -85,Kralendijk 12 -68,La_Paz -" +
    "16 -68,Lima -12 -77,Los_Angeles 34 -118,Lower_Princes 18 -63,Maceio -10 -36,Managua 12 -86,Manaus -3 -60" +
    ",Marigot 18 -63,Martinique 15 -61,Matamoros 26 -98,Mazatlan 23 -106,Menominee 45 -88,Merida 21 -90,Metla" +
    "katla 55 -132,Mexico_City 19 -99,Miquelon 47 -56,Moncton 46 -65,Monterrey 26 -100,Montevideo -35 -56,Mon" +
    "tserrat 17 -62,Nassau 25 -77,New_York 41 -74,Nome 64 -165,Noronha -4 -32,North_Dakota/Beulah 47 -102,Nor" +
    "th_Dakota/Center 47 -101,North_Dakota/New_Salem 47 -101,Nuuk 64 -52,Ojinaga 30 -104,Panama 9 -80,Paramar" +
    "ibo 6 -55,Phoenix 33 -112,Port-au-Prince 19 -72,Port_of_Spain 11 -62,Porto_Velho -9 -64,Puerto_Rico 18 -" +
    "66,Punta_Arenas -53 -71,Rankin_Inlet 63 -92,Recife -8 -35,Regina 50 -105,Resolute 75 -95,Rio_Branco -10 " +
    "-68,Santarem -2 -55,Santiago -33 -71,Santo_Domingo 18 -70,Sao_Paulo -24 -47,Scoresbysund 70 -22,Sitka 57" +
    " -135,St_Barthelemy 18 -63,St_Johns 48 -53,St_Kitts 17 -63,St_Lucia 14 -61,St_Thomas 18 -65,St_Vincent 1" +
    "3 -61,Swift_Current 50 -108,Tegucigalpa 14 -87,Thule 77 -69,Tijuana 33 -117,Toronto 44 -79,Tortola 18 -6" +
    "5,Vancouver 49 -123,Whitehorse 61 -135,Winnipeg 50 -97,Yakutat 60 -140|Antarctica:Casey -66 111,Davis -6" +
    "9 78,DumontDUrville -67 140,Macquarie -54 159,Mawson -68 63,McMurdo -78 167,Palmer -65 -64,Rothera -68 -" +
    "68,Syowa -69 40,Troll -72 3,Vostok -78 107|Arctic:Longyearbyen 78 16|Asia:Aden 13 45,Almaty 43 77,Amman " +
    "32 36,Anadyr 65 177,Aqtau 45 50,Aqtobe 50 57,Ashgabat 38 58,Atyrau 47 52,Baghdad 33 44,Bahrain 26 51,Bak" +
    "u 40 50,Bangkok 14 101,Barnaul 53 84,Beirut 34 36,Bishkek 43 75,Brunei 5 115,Chita 52 113,Colombo 7 80,D" +
    "amascus 34 36,Dhaka 24 90,Dili -9 126,Dubai 25 55,Dushanbe 39 69,Famagusta 35 34,Gaza 32 34,Hebron 32 35" +
    ",Ho_Chi_Minh 11 107,Hong_Kong 22 114,Hovd 48 92,Irkutsk 52 104,Jakarta -6 107,Jayapura -3 141,Jerusalem " +
    "32 35,Kabul 35 69,Kamchatka 53 159,Karachi 25 67,Kathmandu 28 85,Khandyga 63 136,Kolkata 23 88,Krasnoyar" +
    "sk 56 93,Kuala_Lumpur 3 102,Kuching 2 110,Kuwait 29 48,Macau 22 114,Magadan 60 151,Makassar -5 119,Manil" +
    "a 15 121,Muscat 24 59,Nicosia 35 33,Novokuznetsk 54 87,Novosibirsk 55 83,Omsk 55 73,Oral 51 51,Phnom_Pen" +
    "h 12 105,Pontianak 0 109,Pyongyang 39 126,Qatar 25 52,Qostanay 53 64,Qyzylorda 45 65,Riyadh 25 47,Sakhal" +
    "in 47 143,Samarkand 40 67,Seoul 38 127,Shanghai 31 121,Singapore 1 104,Srednekolymsk 67 154,Taipei 25 12" +
    "2,Tashkent 41 69,Tbilisi 42 45,Tehran 36 51,Thimphu 27 90,Tokyo 36 140,Tomsk 56 85,Ulaanbaatar 48 107,Ur" +
    "umqi 44 88,Ust-Nera 65 143,Vientiane 18 103,Vladivostok 43 132,Yakutsk 62 130,Yangon 17 96,Yekaterinburg" +
    " 57 61,Yerevan 40 44|Atlantic:Azores 38 -26,Bermuda 32 -65,Canary 28 -15,Cape_Verde 15 -24,Faroe 62 -7,M" +
    "adeira 33 -17,Reykjavik 64 -22,South_Georgia -54 -37,St_Helena -16 -6,Stanley -52 -58|Australia:Adelaide" +
    " -35 139,Brisbane -27 153,Broken_Hill -32 141,Darwin -12 131,Eucla -32 129,Hobart -43 147,Lindeman -20 1" +
    "49,Lord_Howe -32 159,Melbourne -38 145,Perth -32 116,Sydney -34 151|Europe:Amsterdam 52 5,Andorra 42 2,A" +
    "strakhan 46 48,Athens 38 24,Belgrade 45 20,Berlin 52 13,Bratislava 48 17,Brussels 51 4,Bucharest 44 26,B" +
    "udapest 48 19,Busingen 48 9,Chisinau 47 29,Copenhagen 56 13,Dublin 53 -6,Gibraltar 36 -5,Guernsey 49 -3," +
    "Helsinki 60 25,Isle_of_Man 54 -4,Istanbul 41 29,Jersey 49 -2,Kaliningrad 55 20,Kirov 59 50,Kyiv 50 31,Li" +
    "sbon 39 -9,Ljubljana 46 15,London 52 0,Luxembourg 50 6,Madrid 40 -4,Malta 36 15,Mariehamn 60 20,Minsk 54" +
    " 28,Monaco 44 7,Moscow 56 38,Oslo 60 11,Paris 49 2,Podgorica 42 19,Prague 50 14,Riga 57 24,Rome 42 12,Sa" +
    "mara 53 50,San_Marino 44 12,Sarajevo 44 18,Saratov 52 46,Simferopol 45 34,Skopje 42 21,Sofia 43 23,Stock" +
    "holm 59 18,Tallinn 59 25,Tirane 41 20,Ulyanovsk 54 48,Vaduz 47 10,Vatican 42 12,Vienna 48 16,Vilnius 55 " +
    "25,Volgograd 49 44,Warsaw 52 21,Zagreb 46 16,Zurich 47 9|Indian:Antananarivo -19 48,Chagos -7 72,Christm" +
    "as -10 106,Cocos -12 97,Comoro -12 43,Kerguelen -49 70,Mahe -5 55,Maldives 4 74,Mauritius -20 58,Mayotte" +
    " -13 45,Reunion -21 55|Pacific:Apia -14 -172,Auckland -37 175,Bougainville -6 156,Chatham -44 -177,Chuuk" +
    " 7 152,Easter -27 -109,Efate -18 168,Fakaofo -9 -171,Fiji -18 178,Funafuti -9 179,Galapagos -1 -90,Gambi" +
    "er -23 -135,Guadalcanal -10 160,Guam 13 145,Honolulu 21 -158,Kanton -3 -172,Kiritimati 2 -157,Kosrae 5 1" +
    "63,Kwajalein 9 167,Majuro 7 171,Marquesas -9 -140,Midway 28 -177,Nauru -1 167,Niue -19 -170,Norfolk -29 " +
    "168,Noumea -22 166,Pago_Pago -14 -171,Palau 7 134,Pitcairn -25 -130,Pohnpei 7 158,Port_Moresby -10 147,R" +
    "arotonga -21 -160,Saipan 15 146,Tahiti -18 -150,Tarawa 1 173,Tongatapu -21 -175,Wake 19 167,Wallis -13 -" +
    "176"

// The programs --------------------------------------------------------------------------------------------------------

private const val LIB = """
// FOLD SYSTEM 3.3 - gedeelde materiaalbibliotheek (AGSL / SkSL / GLSL via prelude)
uniform float2 uOrigin;  // linkerbovenhoek van dit component in het venster (px)
uniform float2 uSize;    // afmeting van dit component (px)
uniform float2 uWindow;  // afmeting van het venster (px)
uniform float2 uSun;     // richting van het licht op het scherm: x naar rechts, y omhoog, -1..1
uniform float2 uGlint;   // weerspiegeling: oog en zon samen, reageert direct op kantelen
uniform float3 uLamp;    // kleur en sterkte van het licht; middag = 1, 1, 1
uniform float  uDp;      // pixels per dp
uniform float  uRadius;  // hoekafronding (px)
uniform float  uWide;    // 1 = opengevouwen, 0 = coverscherm
uniform float  uLine;    // 0 = boog, 1 = lichtrand, 2 = lijst
uniform float  uWarm;    // -1 champagne .. 0 brons .. 1 koper
uniform float3 uGain;    // sterkte: brons, glas, korrel (1 = norm)

float hash(float2 p) {
  float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
  q += dot(q, q.yzx + 33.33);
  return fract((q.x + q.y) * q.z);
}

float lobe(float x, float w) { return exp(-(x * x) / (w * w)); }

float sdBox(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

// Brons is geen kleur maar een verloop: bijna zwart -> warm -> bijna wit.
float3 bronzeRamp(float t) {
  float v = clamp(t, 0.0, 1.0);
  float3 c = mix(float3(0.030, 0.022, 0.020), float3(0.141, 0.082, 0.059), smoothstep(0.00, 0.22, v));
  c = mix(c, float3(0.310, 0.196, 0.149), smoothstep(0.22, 0.42, v));
  c = mix(c, float3(0.494, 0.337, 0.259), smoothstep(0.42, 0.60, v));
  c = mix(c, float3(0.710, 0.502, 0.373), smoothstep(0.60, 0.78, v));
  c = mix(c, float3(0.890, 0.682, 0.557), smoothstep(0.78, 0.92, v));
  c = mix(c, float3(1.000, 0.902, 0.831), smoothstep(0.92, 1.00, v));
  return c * float3(1.0, 1.0 - 0.09 * uWarm, 1.0 - 0.24 * uWarm);
}

// Verschuiving van de lichtbaan. Een staand onderdeel volgt vooral voor en achter,
// een liggend onderdeel vooral links en rechts. Zo staat nooit alles tegelijk stil.
float swing(float upright) {
  return 2.0 * ((uGlint.y - 0.15) * mix(0.85, 1.0, upright) - uGlint.x * mix(1.0, 0.6, upright));
}

// De omgeving herhaalt zich, zonder naad.
float around(float u) { return u - 1.9 * floor(u / 1.9 + 0.5); }

// Wat het metaal weerspiegelt: een donkere omgeving met drie lichtvlakken, die zich
// herhaalt. Zo valt er in elke stand ergens licht op het brons.
float studio(float u) {
  return 0.08 + 0.92 * lobe(around(u), 0.24)
              + 0.42 * lobe(around(u - 0.62), 0.10)
              + 0.26 * lobe(around(u + 0.74), 0.30);
}

// Bronzen lijn in het venster. soft = 0 is scherp; groter = gezien door matglas.
float bronzeLine(float2 p, float soft) {
  float a = p.y / uWindow.y;
  float s = 0.5 - 0.5 * cos(3.14159 * clamp(a * 1.12 - 0.06, 0.0, 1.0));
  float ds = 0.5 * 3.14159 * 1.12 * sin(3.14159 * clamp(a * 1.12 - 0.06, 0.0, 1.0));
  float x0 = mix(-0.04, 0.235, uWide);
  float dx = mix(1.10, 0.330, uWide);
  if (uLine > 0.5) { x0 = 0.0; dx = 0.0; }
  float slope = dx * ds * uWindow.x / uWindow.y;
  float d = (p.x - (x0 + dx * s) * uWindow.x) / sqrt(1.0 + slope * slope);
  float u = (a - 0.40) * 1.45 + slope * 0.22 + swing(1.0);
  float e = studio(u) * uGain.x;
  float w = (uLine > 0.5 ? 1.6 : 1.0 + 1.5 * lobe(u, 0.45)) * uDp;
  float sw = w + soft;
  float core = lobe(d, sw) * (w / sw + 0.10 * step(1.0, soft)) * e;
  // satijnen vlak dat aan een kant van de lijn wegvalt in het zwart
  float side = 1.0 - smoothstep(-soft - uDp, soft + uDp, uLine > 0.5 ? -d : d);
  float sheet = side * exp(-abs(d) / ((uLine > 0.5 ? 34.0 : 74.0) * uDp)) * e * 0.36;
  // dunne metgezel
  float gap = (7.0 + 30.0 * s * (1.0 - s) * 4.0) * uDp;
  float w2 = 0.55 * uDp + soft;
  float thin = (uLine > 0.5 ? 0.0 : lobe(d - gap, w2) * (0.55 * uDp / w2)) * studio(u + 0.22) * uGain.x * 0.62;
  return core + sheet + thin;
}

// Korrel tegen banding in donkere verlopen (OLED).
float dither(float2 p) { return (hash(floor(p) + 7.0) - 0.5) / 160.0; }
"""

private const val BACKDROP = """
half4 main(float2 fragCoord) {
  float2 p = fragCoord + uOrigin;
  float t = bronzeLine(p, 0.0);
  float3 c = float3(0.039, 0.039, 0.047) + bronzeRamp(t) * uLamp * smoothstep(0.0, 0.30, t);
  // De lijst: een smalle strook langs de rand, links of op het coverscherm bovenaan.
  float2 at = uWide > 0.5 ? p : p.yx;
  float width = (uWide > 0.5 ? 9.0 : 7.0) * uDp;
  if (uLine > 1.5 && at.x < width) {
    float far = uWide > 0.5 ? uWindow.y : uWindow.x;
    float v = 0.14 + 0.74 * studio((at.y / far - 0.40) * 1.45 + swing(uWide)) * uGain.x;
    float lip = max(1.0 - at.x / uDp, 1.0 - (width - at.x) / uDp);
    c = bronzeRamp(v + 0.12 * max(lip, 0.0)) * uLamp;
  }
  return half4(half3(c + dither(p)), 1.0);
}
"""

private const val GLASS = """
uniform float uClear;   // dekking: 1 = paneel, lager = dock met echte vervaging erachter
uniform float uRim;     // 1 = gekozen: de rand krijgt een bronzen gloed

half4 main(float2 fragCoord) {
  float2 p = fragCoord + uOrigin;
  float2 h = uSize * 0.5;
  float sd = sdBox(fragCoord - h, h, uRadius);
  float mask = 1.0 - smoothstep(-0.6, 0.6, sd);

  // 1. Doorgelaten licht: het brons achter het glas, breed uitgesmeerd.
  // Nooit sterker dan de norm, ook niet als het brons feller staat: hier staat tekst op.
  float t = bronzeLine(p, 20.0 * uDp) / max(uGain.x, 1.0);
  float3 c = float3(0.074, 0.076, 0.085) + bronzeRamp(min(t * 1.15, 0.72)) * smoothstep(0.02, 0.60, t) * 0.62;

  // 2. Glans: breed, neutraal en traag. Glas kleurt zijn glans niet, metaal wel.
  float q = (p.x * 0.50 + p.y * 0.86) / max(uWindow.x, uWindow.y);
  float g = lobe(q - 0.36 - uSun.x * 0.18 + (uSun.y - 0.6) * 0.22 - uGlint.x * 0.45 + (uGlint.y - 0.15) * 0.50, 0.34);
  c += float3(0.78, 0.84, 0.92) * uLamp * g * 0.052 * uGain.y;

  // 3. Textuur: gezandstraalde korrel die alleen in het licht zichtbaar wordt.
  float2 cell = floor(p / max(0.55 * uDp, 1.0));
  float n = hash(cell) - 0.5;
  float facet = hash(cell + 91.0) * 6.28318;
  float glint = pow(max(cos(facet + uGlint.x * 15.0 - uGlint.y * 13.0), 0.0), 24.0);
  c += (n * (0.012 + 0.034 * g) + glint * g * 0.060) * uGain.z;

  // 4. Rand: licht op de kant die naar de lichtbron wijst, niet rondom gelijk.
  float2 lp = uWindow * float2(0.42 + uSun.x * 1.10, 0.06 - (uSun.y - 0.6) * 0.95);
  float2 e = fragCoord - h;
  float2 nrm = float2(sdBox(e + float2(1.0, 0.0), h, uRadius) - sdBox(e - float2(1.0, 0.0), h, uRadius),
                      sdBox(e + float2(0.0, 1.0), h, uRadius) - sdBox(e - float2(0.0, 1.0), h, uRadius));
  float2 tl = lp - p;
  float facing = max(dot(normalize(nrm + 0.0001), normalize(tl)), 0.0);
  float near = exp(-length(tl) / (0.62 * max(uWindow.x, uWindow.y)));
  float rim = 1.0 - smoothstep(0.35 * uDp, 1.15 * uDp, -sd);
  float bevel = 1.0 - smoothstep(0.0, 7.0 * uDp, -sd);
  float3 rimCol = mix(float3(0.86, 0.88, 0.92), bronzeRamp(0.88), max(smoothstep(0.05, 0.35, t), uRim)) * uLamp;
  c += rimCol * (rim * (0.045 + 0.30 * uRim + 0.52 * facing * near + 0.30 * smoothstep(0.05, 0.5, t)) + bevel * facing * near * 0.040) * uGain.y;

  float a = mask * uClear;
  return half4(half3(c + dither(p)) * a, a);
}
"""

private const val BRONZE = """
uniform float uKind;   // 0 = massief satijn, 1 = knop (donker brons), 2 = lijst
uniform float uAxis;   // borstelrichting: 0 = horizontaal, 1 = verticaal
uniform float uWarmth; // 1 = brons, 0 = grafiet

half4 main(float2 fragCoord) {
  float2 p = fragCoord + uOrigin;
  float2 h = uSize * 0.5;
  float2 e = fragCoord - h;
  float sd = sdBox(e, h, uRadius);
  float mask = 1.0 - smoothstep(-0.6, 0.6, sd);
  float2 nrm = float2(sdBox(e + float2(1.0, 0.0), h, uRadius) - sdBox(e - float2(1.0, 0.0), h, uRadius),
                      sdBox(e + float2(0.0, 1.0), h, uRadius) - sdBox(e - float2(0.0, 1.0), h, uRadius)) * 0.5;

  // Borstelstructuur: lange, fijne krassen die alleen de glans verschuiven.
  float2 b = uAxis > 0.5 ? p.yx : p;
  float row = floor(b.y / max(0.34 * uDp, 1.0));
  float k = b.x / (90.0 * uDp) + hash(float2(row, 3.0)) * 17.0;
  float brush = mix(hash(float2(row, floor(k))), hash(float2(row, floor(k) + 1.0)), smoothstep(0.0, 1.0, fract(k))) - 0.5;

  // Kleine onderdelen zijn gestraald, niet geborsteld: anders lijkt het houtnerf.
  float m = min(uSize.x, uSize.y);
  float big = smoothstep(26.0 * uDp, 46.0 * uDp, m);
  brush *= big;
  float edge = (1.0 - smoothstep(0.0, 2.4 * uDp, -sd)) * smoothstep(5.0 * uDp, 16.0 * uDp, m);
  float2 l = e / max(uSize.x, uSize.y);
  float along = (uAxis > 0.5 ? l.y * 1.3 : l.x * 1.30 + l.y * 0.35) * (uKind > 0.5 ? 1.0 : mix(0.62, 1.0, big));
  float u = along + (p.y / uWindow.y - 0.42) * 0.55 + swing(uAxis);
  u += dot(nrm, float2(0.30, 0.55)) * edge + brush * 0.034 * uGain.z;
  float s = studio(u) * uGain.x;

  float v = 0.42 + 0.44 * s + (1.0 - big) * 0.13;             // massief satijn; klein iets lichter
  if (uKind > 0.5) v = 0.23 + 0.12 * s + brush * 0.008;        // knop: donker, tekst leesbaar
  if (uKind > 1.5) v = 0.14 + 0.74 * s;                       // lijst: valt weg in het zwart
  float top = max(-nrm.y, 0.0);
  float rim = 1.0 - smoothstep(0.3 * uDp, 1.1 * uDp, -sd);
  v += rim * (uKind > 0.5 ? 0.10 + 0.55 * s : 0.05 + 0.16 * s) * (0.35 + 0.65 * top);
  v -= rim * max(nrm.y, 0.0) * 0.10;
  // Een schakelaar die uit staat heeft dezelfde pin, in grafiet.
  float3 steel = float3(0.40, 0.405, 0.43) * (0.74 + 0.42 * v);
  return half4(half3(mix(steel, bronzeRamp(v) * mix(float3(1.0), uLamp, 0.7), uWarmth) + dither(p)) * mask, mask);
}
"""
