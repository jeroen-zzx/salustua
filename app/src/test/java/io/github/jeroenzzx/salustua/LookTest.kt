package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Test

class LookTest {
    @Test
    fun `what was set comes back`() {
        val look = Look(0.4f, 1.2f, 0f, -0.3f, 0.5f, 2f, Line.STRIP, inPowerSave = true)
        assertEquals(look, Look.from(look.asText()))
    }

    @Test
    fun `nonsense gives the norm and never too much`() {
        assertEquals(Look(), Look.from(null))
        assertEquals(Look(), Look.from("a;NaN;;x"))
        assertEquals(Look(bronze = 1.6f, glass = 0f), Look.from("99;-5"))
    }

    @Test
    fun `the look of another app comes over, but not its choice about power`() {
        val theirs = Look(bronze = 0.4f, line = Line.STRIP, inPowerSave = true)
        assertEquals(theirs.copy(inPowerSave = false), Look().dressedAs(theirs.asText()))
        assertEquals(Look(inPowerSave = true), Look(bronze = 0f, inPowerSave = true).dressedAs("nonsense"))
    }
}
