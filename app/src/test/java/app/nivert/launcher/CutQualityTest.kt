package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CutQualityTest {
    private val w = CutQuality.W
    private val h = 850

    /** Koło pośrodku. [soft] to szerokość miękkiego brzegu w punktach. */
    private fun ball(soft: Float) = FloatArray(w * h) { ((120f - hypot(it % w - 196f, it / w - 425f)) / soft + 0.5f).coerceIn(0f, 1f) }
    private fun photo(mask: FloatArray, inside: Float, outside: Float) = Array(3) { FloatArray(w * h) { i -> if (mask[i] > 0.5f) inside else outside } }
    private fun CutQuality.isCrisp(top: Float = 0.3f) = map.isCrisp(0.05f, top, 0.95f, top + 0.4f, 1f)

    @Test fun clearFigureMayStandOnAnyBackground() {
        val mask = ball(4f)
        val cut = CutQuality.of(mask, photo(mask, 0.8f, 0.2f), h)
        assertEquals(0f, cut.lost, 0.001f)
        assertTrue(cut.keep.all { it > 0.99f })
        assertTrue(cut.isCrisp())
    }

    /** Tapeta z samych splotów: sieć zgadywała, a na niebie zegara leżała ciemna mgła. */
    @Test fun fogIsNotAFigure() {
        val mask = ball(160f)
        val cut = CutQuality.of(mask, photo(mask, 0.8f, 0.2f), h)
        assertTrue("${cut.lost}", cut.lost > CutQuality.TOO_VAGUE)
        assertFalse(cut.isCrisp())
    }

    @Test fun figureOfTheSameColourAsTheBackgroundStaysBehindTheSky() {
        val mask = ball(4f)
        val cut = CutQuality.of(mask, photo(mask, 0.32f, 0.28f), h)
        assertEquals(0f, cut.lost, 0.001f)
        assertFalse("brzeg jest, ale nic nie znaczy", cut.isCrisp())
    }

    @Test fun scrapsAreRemovedAndOnlyTheirPlaceIsRough() {
        val mask = ball(4f)
        for (y in 60..75) for (x in 40..60) mask[y * w + x] = 1f
        val cut = CutQuality.of(mask, photo(mask, 0.8f, 0.2f), h)
        assertTrue("strzęp znika", cut.keep[67 * w + 50] < 0.01f)
        assertTrue("koło zostaje", cut.keep[425 * w + 196] > 0.99f)
        assertFalse("przy strzępie", cut.map.isCrisp(0.05f, 0.02f, 0.95f, 0.2f, 1f))
        assertTrue("przy kole", cut.isCrisp())
    }
}
