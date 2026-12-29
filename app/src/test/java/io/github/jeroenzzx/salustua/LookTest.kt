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
}
