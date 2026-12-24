package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullRulesTest {
    @Test
    fun lightTouchDoesNotOpenSearch() {
        // Dawny próg na S23: 85 px, czyli ok. 28 dp.
        val touch = PullRules.searchProgress(28f)
        assertTrue(touch in 0f..0.1f)
        assertFalse(PullRules.opensSearch(touch, 2000f))
        assertEquals(0f, PullRules.searchProgress(10f), 0f)
    }

    @Test
    fun searchOpensFromHalfOrWithDecisiveFlick() {
        assertFalse(PullRules.opensSearch(0.45f, 0f))
        assertTrue(PullRules.opensSearch(0.5f, 0f))
        assertTrue(PullRules.opensSearch(0.25f, 900f))
        assertFalse("palec wraca w dół", PullRules.opensSearch(0.8f, -400f))
        assertEquals(1f, PullRules.searchProgress(400f), 0f)
    }

    @Test
    fun windowClosesOnlyFromHalfNoMatterHowFast() {
        val distance = PullRules.dismissDistance(780f, small = false)
        assertEquals(390f, distance, 0f)
        assertFalse(PullRules.dismisses(230f, distance, 5000f))
        assertTrue(PullRules.dismisses(400f, distance, 0f))
        assertFalse("palec wraca w górę", PullRules.dismisses(400f, distance, -400f))
        assertFalse("rozmiar jeszcze nieznany", PullRules.dismisses(50f, 0f, 0f))
    }

    @Test
    fun smallWindowNeedsShorterPull() {
        assertEquals(150f, PullRules.dismissDistance(780f, small = true), 0f)
        assertEquals(100f, PullRules.dismissDistance(200f, small = true), 0f)
    }

    @Test
    fun slantedSwipeStillCountsAsVertical() {
        assertTrue(PullRules.isVertical(0f, -20f))
        assertTrue("45 stopni", PullRules.isVertical(20f, -20f))
        assertTrue("50 stopni od pionu", PullRules.isVertical(-23.8f, 20f))
        assertFalse("30 stopni nad poziomem to strona", PullRules.isVertical(20f, -11.5f))
        assertFalse(PullRules.isVertical(20f, 0f))
    }

    @Test
    fun shortFlickWorksButTouchAndReturnDoNot() {
        assertEquals(1, PullRules.flick(25f, 900f))
        assertEquals(-1, PullRules.flick(-25f, -900f))
        assertEquals("muśnięcie", 0, PullRules.flick(10f, 2000f))
        assertEquals("powolny krótki ruch", 0, PullRules.flick(30f, 100f))
        assertEquals("palec wrócił", 0, PullRules.flick(30f, -900f))
        assertTrue(PullRules.opensSearch(PullRules.searchProgress(45f), 600f))
    }
}
