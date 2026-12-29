package io.github.jeroenzzx.salustua

import android.view.Surface
import androidx.compose.ui.geometry.Offset
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightTest {
    /** Rows are east, north and up; columns the right side, the top and the face of the phone. */
    private val flat = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private val uprightLookingSouth = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f)

    private fun from(east: Float, north: Float, up: Float) = Sky(east, north, up, 1f, 1f, 1f)

    @Test
    fun `the light comes from the side of the sun`() {
        assertEquals(1f, seenBy(flat, from(1f, 0f, 0f), Surface.ROTATION_0).x)
        assertEquals(1f, seenBy(flat, from(0f, 1f, 0f), Surface.ROTATION_0).y)
        // Whoever looks south has the east on the left.
        assertEquals(-1f, seenBy(uprightLookingSouth, from(1f, 0f, 0f), Surface.ROTATION_0).x)
        assertEquals(1f, seenBy(uprightLookingSouth, from(0f, 0f, 1f), Surface.ROTATION_0).y)
    }

    @Test
    fun `up stays up when the picture turns`() {
        // Held upright in each position, the top of the picture always points up.
        assertEquals(Offset(0f, 1f), onScreen(0f, 1f, Surface.ROTATION_0))
        assertEquals(1f, onScreen(-1f, 0f, Surface.ROTATION_90).y)
        assertEquals(1f, onScreen(0f, -1f, Surface.ROTATION_180).y)
        assertEquals(1f, onScreen(1f, 0f, Surface.ROTATION_270).y)
    }

    @Test
    fun `the sun is where an almanac puts it`() {
        // Compared with the Astral library: Utrecht in winter and early on a summer morning, and Sydney in the afternoon.
        listOf(
            Triple(1_782_014_400_000, 52.0 to 5.0, 56.16 to 4.06),
            Triple(1_798_542_300_000, 52.0 to 5.0, 171.23 to 14.35),
            Triple(1_767_247_200_000, -34.0 to 151.0, 265.16 to 36.76),
        ).forEach { (moment, place, expected) ->
            val sun = sunAt(moment, place.first, place.second)
            assertEquals(expected.first, sun.compass, 0.1)
            assertEquals(expected.second, sun.height, 0.1)
        }
    }

    @Test
    fun `a time zone is place enough`() {
        assertEquals(52.0 to 5.0, placeOf(TimeZone.getTimeZone("Europe/Amsterdam")))
        assertEquals(40.0 to -4.0, placeOf(TimeZone.getTimeZone("Europe/Madrid")))
        assertEquals(-35.0 to -58.0, placeOf(TimeZone.getTimeZone("America/Argentina/Buenos_Aires")))
        assertEquals(45.0 to 30.0, placeOf(TimeZone.getTimeZone("GMT+02:00")))
    }

    @Test
    fun `light never comes from below, not even at night`() {
        val zone = TimeZone.getTimeZone("Europe/Amsterdam")
        repeat(48) { half ->
            val sky = Sky.at(1_798_502_400_000 + half * 1_800_000L, zone)
            assertTrue(sky.up > 0.49f)
            assertEquals(1f, sqrt(sky.east * sky.east + sky.north * sky.north + sky.up * sky.up), 0.001f)
        }
    }

    @Test
    fun `the reflection runs along whichever way you look`() {
        // Held half upright and tilted by ten degrees. This once came to nothing when looking south-east.
        for (heading in 0 until 360 step 15) {
            val eye = Eye()
            eye.seenBy(held(heading, 50, 0), Surface.ROTATION_0)
            assertEquals(0.17f, eye.seenBy(held(heading, 60, 0), Surface.ROTATION_0).y, 0.01f)
            eye.seenBy(held(heading, 50, 0), Surface.ROTATION_0)
            assertEquals(-0.17f, eye.seenBy(held(heading, 50, 10), Surface.ROTATION_0).x, 0.01f)
        }
    }

    @Test
    fun `the eye comes along when you turn around`() {
        val eye = Eye()
        for (heading in 0..360 step 5) {
            val seen = eye.seenBy(held(heading, 50, 0), Surface.ROTATION_0)
            assertTrue(sqrt(seen.x * seen.x + seen.y * seen.y) < 0.58f)
        }
    }

    /** The matrix Android gives for a phone with its top to [heading], raised by [pitch] and with the right side down by [roll]. */
    private fun held(heading: Int, pitch: Int, roll: Int): FloatArray {
        val (h, p, r) = listOf(heading, pitch, roll).map { Math.toRadians(it.toDouble()) }
        val side = doubleArrayOf(cos(h), -sin(h), 0.0)
        val face = doubleArrayOf(-sin(h) * sin(p), -cos(h) * sin(p), cos(p))
        val top = doubleArrayOf(sin(h) * cos(p), cos(h) * cos(p), sin(p))
        return FloatArray(9) {
            val row = it / 3
            when (it % 3) {
                0 -> side[row] * cos(r) - face[row] * sin(r)
                1 -> top[row]
                else -> face[row] * cos(r) + side[row] * sin(r)
            }.toFloat()
        }
    }
}
