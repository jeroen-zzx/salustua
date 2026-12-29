package io.github.jeroenzzx.salustua

import android.view.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightTest {
    private val window = Size(1000f, 2000f)

    @Test
    fun `the lamp follows the phone in both directions`() {
        val rest = lampOver(window, Offset(0f, 0.6f))
        assertTrue(lampOver(window, Offset(0.3f, 0.6f)).x > rest.x)
        assertTrue(lampOver(window, Offset(-0.3f, 0.6f)).x < rest.x)
        assertTrue(lampOver(window, Offset(0f, 0.9f)).y < rest.y)
        assertTrue(lampOver(window, Offset(0f, 0.1f)).y > rest.y)
    }

    @Test
    fun `up stays up when the picture turns`() {
        // Held upright in each position, the top of the picture always points up.
        assertEquals(Offset(0f, 1f), onScreen(0f, 1f, Surface.ROTATION_0))
        assertEquals(1f, onScreen(-1f, 0f, Surface.ROTATION_90).y)
        assertEquals(1f, onScreen(0f, -1f, Surface.ROTATION_180).y)
        assertEquals(1f, onScreen(1f, 0f, Surface.ROTATION_270).y)
    }
}
