package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTouchTest {
    private val out = FloatArray(GlassTouch.SPOTS * 3)

    private fun count() = (0 until GlassTouch.SPOTS).count { out[it * 3 + 2] > 0f }

    @Test
    fun sladJestCiaglyAleNieRosnieBezKonca() {
        val touch = GlassTouch()
        assertFalse(touch.spotsInto(out))
        touch.wipe(Offset(0f, 0f), Offset(100f, 0f), step = 10f)
        assertTrue(touch.spotsInto(out))
        assertEquals(10, count())
        assertEquals(100f, out[9 * 3], 0.01f)
        touch.wipe(Offset(0f, 0f), Offset(10_000f, 0f), step = 10f)
        touch.spotsInto(out)
        assertEquals(GlassTouch.SPOTS, count())
    }

    @Test
    fun mglaWraca() {
        val touch = GlassTouch()
        touch.wipe(Offset(0f, 0f), Offset(1f, 0f), step = 10f)
        touch.step(GlassTouch.KEEP_S)
        touch.spotsInto(out)
        assertEquals(1f, out[2], 0.01f)
        touch.step(GlassTouch.FADE_S / 2)
        touch.spotsInto(out)
        assertEquals(0.5f, out[2], 0.01f)
        assertFalse(touch.step(GlassTouch.FADE_S))
        assertFalse(touch.spotsInto(out))
    }

    @Test
    fun sniegSpadaTylkoPrzyPalcuIOdrasta() {
        val touch = GlassTouch()
        touch.brush(Offset(50f, 200f), width = 320f, reach = 30f)
        assertTrue("Palec niżej nie strąca", touch.cap.all { it == 1f })
        touch.brush(Offset(50f, 10f), width = 320f, reach = 30f)
        assertEquals(0f, touch.levelAt(50f / 320f), 0.01f)
        assertEquals(1f, touch.levelAt(0.9f), 0.01f)
        assertTrue(touch.clumps.isNotEmpty())
        assertTrue(touch.step(GlassTouch.FALL_S))
        assertTrue(touch.clumps.isEmpty())
        assertFalse(touch.step(GlassTouch.GROW_S))
        assertTrue(touch.cap.all { it == 1f })
    }
}
