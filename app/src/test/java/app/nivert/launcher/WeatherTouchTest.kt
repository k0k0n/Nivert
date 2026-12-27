package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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

    /** Kształt śniegu powstaje raz na zmianę, a nie przy każdym rysowaniu. */
    @Test
    fun czapaLiczySieTylkoPoZmianie() {
        val touch = WeatherTouch(1f)
        val shape = touch.shape
        assertTrue(shape.update(touch, 320f, 24f, 1f))
        val full = shape.path.getBounds()
        assertTrue("śnieg leży nad krawędzią: $full", full.top < 0f && full.width > 250f)
        touch.glass.brush(Offset(160f, 0f), width = 320f, reach = 400f)
        shape.update(touch, 320f, 24f, 1f)
        assertEquals("ta sama klatka", full, shape.path.getBounds())
        touch.tick(0.01f)
        shape.update(touch, 320f, 24f, 1f)
        assertTrue("strącony śnieg znika", shape.path.getBounds().top > full.top)
        assertFalse("za wąska karta", shape.update(touch, 10f, 24f, 1f))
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
