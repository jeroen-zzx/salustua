package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkTest {
    @Test
    fun `every so many metres or minutes once`() {
        val turns = Turns()
        val every = Every(1000)
        assertNull(turns.due(every, 999, 300))
        assertEquals(1, turns.due(every, 1001, 301))
        assertNull(turns.due(every, 1002, 302))
        // GPS was gone for a while: only the last one.
        assertEquals(4, turns.due(every, 4100, 900))
        // Another choice along the way does not start with everything that would have been said.
        assertNull(turns.due(Every(minutes = 5), 4200, 910))
        assertEquals(4, turns.due(Every(minutes = 5), 5000, 1200))
    }

    @Test
    fun `settings come back, and without any it is as before`() {
        assertEquals(Talk(Every(1000), setOf(Said.DISTANCE, Said.SPLIT)), Talk.from(null, Sport.RUNNING))
        assertEquals(Talk(Every(5000), setOf(Said.DISTANCE, Said.SPEED)), Talk.from(null, Sport.CYCLING))
        val own = Talk(Every(minutes = 5), setOf(Said.TIME, Said.HEART))
        assertEquals(own, Talk.from(own.asText(), Sport.RUNNING))
        assertEquals(emptySet<Said>(), Talk.from("1000;0;", Sport.RUNNING).said)
        assertEquals(Talk.from(null, Sport.RUNNING).every, Talk.from("nonsense", Sport.RUNNING).every)
        val guard = Guard(true, 130, 150)
        assertEquals(guard, Guard.from(guard.asText()))
        assertEquals(Guard(), Guard.from(null))
        assertEquals(Guard(true, 0, 0), Guard.from("true;9999;x"))
    }

    @Test
    fun `time of the last stretch`() {
        // 3 metres per second, a point every 3 seconds.
        val track = List(801) { Point(it * 3_000L, 52.0 + it * 9 / 111_195.08, 5.0) }
        val run = Workout(Sport.RUNNING, 0, track.last().at, track = track)
        assertEquals(333.0, run.lastStretch(1000, 1000)!!.toDouble(), 1.0)
        assertEquals(166.0, run.lastStretch(1500, 500)!!.toDouble(), 1.0)
        assertEquals(1666.0, run.lastStretch(5000, 5000)!!.toDouble(), 1.0)
        assertNull(run.lastStretch(9000, 1000))
        assertEquals(333, pace(3000, 1000))
        assertNull(pace(10, 100))
    }

    private val guard = Guard(true, 130, 150)
    private val going = HeartWatch.WARMING_UP

    /** What is said, with the second it is said at. */
    private fun HeartWatch.over(seconds: IntRange, moved: Long = going, beats: (Int) -> Int) =
        seconds.mapNotNull { second -> feed(1_000_000 + second * 1000L, beats(second), moved, guard)?.let { second to it } }

    @Test
    fun `warns after ten seconds, every minute, and when it is fine again`() {
        val said = HeartWatch().over(0..200) { if (it in 20..100) 160 else 140 }
        assertEquals(listOf(30 to Warning.TOO_HIGH, 90 to Warning.TOO_HIGH, 111 to Warning.FINE), said)
    }

    @Test
    fun `a short peak says nothing, and the limits themselves are fine`() {
        assertEquals(emptyList<Any>(), HeartWatch().over(0..100) { if (it % 10 < 8) 160 else 150 })
        assertEquals(emptyList<Any>(), HeartWatch().over(0..100) { if (it < 50) 130 else 150 })
    }

    @Test
    fun `too low only counts once warmed up, too high always`() {
        assertEquals(emptyList<Any>(), HeartWatch().over(0..60, moved = 60_000) { 100 })
        assertEquals(listOf(10 to Warning.TOO_LOW), HeartWatch().over(0..60) { 100 })
        assertEquals(listOf(10 to Warning.TOO_HIGH), HeartWatch().over(0..60, moved = 60_000) { 170 })
    }

    @Test
    fun `one side can be open`() {
        assertEquals(0, Guard(true, 0, 150).side(60))
        assertEquals(1, Guard(true, 0, 150).side(151))
        assertEquals(0, Guard(true, 130, 0).side(200))
        assertEquals(-1, Guard(true, 130, 0).side(129))
    }

    @Test
    fun `round values beside a chart`() {
        assertEquals(listOf(100, 120, 140, 160, 180), scale(112, 168))
        assertEquals(listOf(0, 50, 100, 150), scale(0, 150))
        assertEquals(listOf(-10, -5, 0, 5, 10), scale(-7, 6))
        // A flat line still gets some room.
        assertEquals(listOf(12, 14, 16, 18, 20, 22), scale(12, 12, 10))
        for (low in -50..300 step 7) for (range in 0..900 step 13) {
            val marks = scale(low, low + range, 10)
            assert(marks.first() <= low && marks.last() >= low + range && marks.size in 2..6) { "$low $range $marks" }
        }
    }
}
