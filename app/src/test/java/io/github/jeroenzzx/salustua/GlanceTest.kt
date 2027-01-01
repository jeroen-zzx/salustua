package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What goes on the lock screen. All values are made up. */
class GlanceTest {
    private fun lifted(vararg sets: LiftSet) = Live(Workout(Sport.STRENGTH, 0, 0, sets = sets.toList()))

    @Test
    fun countsDownToTheEndOfTheRest() {
        val live = lifted(LiftSet(10_000, "Squat", 8, 60.0))
        assertEquals(100_000L, live.restUntil(20_000, 90))
        assertNull(live.restUntil(100_000, 90))
    }

    @Test
    fun noRestWithoutAReason() {
        assertNull(lifted().restUntil(20_000, 90))
        assertNull(lifted(LiftSet(10_000, "Squat", 8, 40.0, warmup = true)).restUntil(20_000, 90))
        assertNull(lifted(LiftSet(10_000, "Squat", 8, 60.0)).restUntil(20_000, 0))
        assertNull(lifted(LiftSet(10_000, "Squat", 8, 60.0)).copy(pausedAt = 15_000).restUntil(20_000, 90))
    }

    @Test
    fun followsTheMetersOfTheCoverScreen() {
        assertEquals(listOf(Meter.DISTANCE, Meter.PACE, Meter.HEART, Meter.AVERAGE_PACE), usualTiles(Sport.RUNNING, false).forGlance())
    }
}
