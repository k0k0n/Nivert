package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollFadeTest {
    @Test
    fun fadesFromNothingToFull() {
        assertEquals(0f, fadeAlpha(0f), 0.001f)
        assertEquals(0.5f, fadeAlpha(0.5f), 0.001f)
        assertEquals(1f, fadeAlpha(1f), 0.001f)
        assertEquals(1f, fadeAlpha(3f), 0.001f)
    }

    @Test
    fun hasNoVisibleStep() {
        val steps = (0..20).map { fadeAlpha(it / 20f) }
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a && b - a < 0.08f })
        assertTrue("przy krawędzi startuje łagodnie", steps[1] < 0.02f)
    }
}
