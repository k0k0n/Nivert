package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PullBackTest {
    private val limit = 200f

    @Test
    fun stronaIdzieZaPalcemCorazCiezej() {
        val first = PullBackRules.drag(0f, 40f, limit)
        val second = PullBackRules.drag(first, 40f, limit) - first
        assertEquals(20f, first, 0.01f)
        assertTrue(second > 0f && second < first)
        // W dół i w górę tak samo.
        assertEquals(-first, PullBackRules.drag(0f, -40f, limit), 0.01f)
    }

    @Test
    fun nigdyNieWychodziPozaGranice() {
        var at = 0f
        repeat(500) { at = PullBackRules.drag(at, 90f, limit) }
        assertTrue(at <= limit)
        assertEquals(limit, PullBackRules.drag(0f, 100_000f, limit), 0.01f)
    }

    @Test
    fun ruchZPowrotemNajpierwProstujeStrone() {
        assertEquals(-30f, PullBackRules.giveBack(30f, -50f), 0.01f)
        assertEquals(-10f, PullBackRules.giveBack(30f, -10f), 0.01f)
        assertEquals(15f, PullBackRules.giveBack(-15f, 40f), 0.01f)
        assertEquals(0f, PullBackRules.giveBack(30f, 10f), 0.01f)
        assertEquals(0f, PullBackRules.giveBack(0f, -10f), 0.01f)
    }
}
