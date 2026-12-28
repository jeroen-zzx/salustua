package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTest {
    private val start = 1_798_000_000_000

    /** Due north at 3 metres per second, a point every 3 seconds. */
    private fun north(points: Int, alt: (Int) -> Double? = { null }) = List(points) {
        Point(start + it * 3_000L, 52.0 + it * 9 / 111_195.08, 5.0, alt(it))
    }

    private fun run(track: List<Point>) = Workout(Sport.RUNNING, start, track.last().at, track = track)

    @Test
    fun `distance and splits`() {
        val run = run(north(251))
        assertEquals(2250.0, run.metres!!.toDouble(), 1.0)
        val splits = run.splits()
        assertEquals(listOf(1000, 1000), splits.take(2).map { it.metres })
        assertEquals(333.0, splits[0].seconds.toDouble(), 1.0)
        assertEquals(333.0, splits[1].seconds.toDouble(), 1.0)
        assertEquals(250.0, splits[2].metres.toDouble(), 1.0)
    }

    @Test
    fun `walking on during a pause counts for neither time nor distance`() {
        val track = north(251)
        val run = run(track).copy(pauses = listOf(Pause(track[10].at + 1, track[20].at - 1)))
            .let { it.copy(track = track.take(11) + track.drop(20)) }
        assertEquals(2160.0, run.metres!!.toDouble(), 1.0)
        assertEquals(720.0, run.seconds.toDouble(), 1.0)
        assertEquals(334.0, run.splits()[0].seconds.toDouble(), 2.0)
    }

    @Test
    fun `climb ignores noise`() {
        val noisy = run(north(100) { if (it % 2 == 0) 10.0 else 11.0 }).copy(barometer = true)
        assertEquals(0, noisy.climb())
        val hill = run(north(100) { if (it < 50) it.toDouble() else 100.0 - it }).copy(barometer = true)
        assertEquals(50.0, hill.climb()!!.toDouble(), 2.0)
        assertNull(run(north(5)).climb())
    }

    @Test
    fun `pace of this moment`() {
        val run = run(north(100))
        assertEquals(333.0, run.paceNow(run.end)!!.toDouble(), 2.0)
        assertNull(run.paceNow(run.end + 20_000))
    }

    @Test
    fun `vague, impossible and tiny moves are dropped`() {
        val (a, b) = north(2)
        assertTrue(acceptable(null, a, 10f))
        assertTrue(acceptable(a, b, 5f))
        assertFalse(acceptable(a, b, 40f))
        assertFalse(acceptable(a, b.copy(lat = 52.01), 5f))
        assertFalse(acceptable(a, a.copy(at = a.at + 1_000), 5f))
    }

    @Test
    fun `pauses from when it stood still and goes on when it moves`() {
        val pause = AutoPause()
        assertNull(pause.feed(0, 3f))
        for (second in 1..8L) assertNull(pause.feed(second * 1000, 0.1f))
        assertEquals(1_000L, pause.feed(9_000, 0f))
        assertNull(pause.feed(10_000, 2f))
        assertEquals(-1L, pause.feed(11_000, 2f))
        assertNull(pause.feed(12_000, 2f))
    }

    @Test
    fun `calories of a run without heart rate`() {
        val kcal = calories(run(north(1112)), Profile(weightKg = 80.0))
        assertEquals(800.0, kcal!!.toDouble(), 2.0)
    }
}
