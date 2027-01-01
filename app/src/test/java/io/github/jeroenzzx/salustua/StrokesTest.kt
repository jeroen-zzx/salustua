package io.github.jeroenzzx.salustua

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Counting strokes, and which heart rate counts. All values are made up. */
class StrokesTest {
    private val step = 40L

    private fun move(from: Double, to: Double, seconds: Double) =
        List((seconds * 1000 / step).toInt()) { from + (to - from) * (1 - cos(PI * it / (seconds * 1000 / step))) / 2 }

    private fun still(tilt: Double, seconds: Double) = List((seconds * 1000 / step).toInt()) { tilt }

    /** A quick pull and a slower way back, as it should be: a thigh from upright to almost flat. */
    private fun rowing(strokes: Int, rate: Double, from: Double = 65.0, to: Double = 8.0) =
        List(strokes) { move(from, to, 60 / rate * 0.4) + move(to, from, 60 / rate * 0.6) }.flatten()

    /** The strokes in these [tilts] in degrees, with a phone that lies in the pocket turned by [turned], and a little noise. */
    private fun count(tilts: List<Double>, turned: Double = 0.0, noise: Double = 0.15): List<Long> {
        val random = Random(7)
        val strokes = Strokes()
        return tilts.flatMapIndexed { index, tilt ->
            val along = 9.81 * sin(Math.toRadians(tilt))
            val out = 9.81 * cos(Math.toRadians(tilt))
            val way = Math.toRadians(turned)
            fun off() = noise * random.nextGaussian()
            strokes.feed(5_000 + index * step, (along * sin(way) + off()).toFloat(), (along * cos(way) + off()).toFloat(), (out + off()).toFloat())
        }
    }

    @Test
    fun `strokes are counted at any pace and however the phone lies`() {
        for (rate in listOf(14.0, 18.0, 24.0, 30.0, 38.0)) for (turned in listOf(0.0, 90.0, 200.0)) {
            val found = count(still(65.0, 4.0) + rowing(60, rate) + still(65.0, 4.0), turned).size
            assertTrue("$found of 60 at $rate turned $turned", abs(found - 60) <= 1)
        }
    }

    @Test
    fun `a body that only leans is enough, and a phone that lies still counts nothing`() {
        val leaning = count(still(-20.0, 4.0) + rowing(40, 22.0, -20.0, 15.0) + still(-20.0, 4.0)).size
        assertTrue("$leaning of 40", abs(leaning - 40) <= 1)
        assertEquals(0, count(still(30.0, 300.0)).size)
        assertEquals(0, count(still(30.0, 300.0), noise = 0.6).size)
    }

    @Test
    fun `walking, sitting down and taking out the phone are no strokes`() {
        // A leg that walks, and one that taps along with the music.
        assertEquals(0, count(List(120) { move(-20.0, 25.0, 0.5) + move(25.0, -20.0, 0.5) }.flatten()).size)
        assertEquals(0, count(List(200) { move(60.0, 70.0, 0.25) + move(70.0, 60.0, 0.25) }.flatten()).size)
        assertEquals(0, count(still(0.0, 5.0) + move(0.0, 80.0, 1.5) + still(80.0, 20.0) + move(80.0, 10.0, 2.0) + still(10.0, 9.0) + move(10.0, 90.0, 0.8)).size)
        val rowed = still(65.0, 3.0) + rowing(30, 24.0)
        val after = count(rowed + still(65.0, 2.0) + move(65.0, 0.0, 0.5) + move(0.0, 120.0, 0.6) + move(120.0, 20.0, 0.4) + still(20.0, 5.0)).size
        assertTrue("$after of 30", abs(after - 30) <= 1)
    }

    @Test
    fun `a rest and another pace do not stop the counting`() {
        val found = count(
            still(65.0, 3.0) + rowing(20, 20.0) + still(65.0, 25.0) + rowing(20, 30.0) + rowing(20, 18.0) + still(8.0, 12.0) + rowing(20, 24.0),
        )
        assertTrue("${found.size} of 80", abs(found.size - 80) <= 3)
        assertTrue(found.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `the rate is that of the last strokes`() {
        val even = List(10) { 10_000L + it * 2_500 }
        assertEquals(24, even.strokeRate(33_000))
        assertNull(even.strokeRate(45_000))
        assertNull(listOf(1_000L).strokeRate(1_500))
        // The rest in between does not count.
        assertEquals(30, (even + listOf(92_500L, 94_500L, 96_500L)).strokeRate(97_000))
    }

    private val rowed = Workout(Sport.ROWING, 0, 600_000, strokes = List(200) { 60_000L + it * 2_500 })

    @Test
    fun `counted strokes are kept, and give power and distance once the level is known`() {
        assertEquals(rowed, workoutFromJson(rowed.toJson()))
        val profile = Profile(weightKg = 70.0)
        assertNull(rowed.rowed(0, profile).rowing)
        assertEquals(row(4, 200, 600, profile), rowed.rowed(4, profile).rowing)
        assertEquals(rowed.copy(sport = Sport.BIKE), rowed.copy(sport = Sport.BIKE).rowed(4, profile))
        assertEquals(24, rowed.strokeRates().average())
    }

    @Test
    fun `cutting leaves out the strokes that were cut, and what was typed stays`() {
        val profile = Profile()
        val corrected = rowed.calculated(profile, 4 to 220)
        assertEquals(220, corrected.rowing!!.strokes)
        val half = corrected.cut(0, 308_000)
        assertEquals(100, half.strokes.size)
        assertEquals(4 to 110, corrected.rowingWithin(half))
        val typed = Workout(Sport.ROWING, 0, 600_000).calculated(profile, 4 to 220)
        assertEquals(4 to 220, typed.rowingWithin(typed.cut(0, 300_000)))
    }

    @Test
    fun `a strap goes before a band, until it falls silent`() {
        val source = HeartSource()
        assertTrue(source.takes(false, 1_000))
        assertTrue(source.takes(true, 2_000))
        assertFalse(source.takes(false, 2_500))
        assertFalse(source.takes(false, 11_000))
        assertTrue(source.takes(false, 13_000))
    }

    @Test
    fun `a strap that touches no skin gives no heart rate`() {
        fun packet(vararg bytes: Int) = bytes.map { it.toByte() }.toByteArray()
        assertEquals(131, StandardHeartRate.heartRate(packet(0x06, 131)))
        assertEquals(131, StandardHeartRate.heartRate(packet(0x00, 131)))
        assertEquals(131, StandardHeartRate.heartRate(packet(0x10, 131, 0x20, 0x01)))
        assertEquals(300, StandardHeartRate.heartRate(packet(0x01, 0x2c, 0x01)))
        assertNull(StandardHeartRate.heartRate(packet(0x04, 131)))
    }
}
