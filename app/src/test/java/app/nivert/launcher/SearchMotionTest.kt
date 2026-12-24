package app.nivert.launcher

import app.nivert.launcher.SearchMotion.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMotionTest {
    private val frame = 1f / 120f

    /** Kolejne położenia karty, gdy palec jest w chwili t w goal(t). */
    private fun run(from: State, dt: Float = frame, goal: (Float) -> Float): List<State> {
        val path = mutableListOf(from)
        var t = 0f
        while (t < 3f) {
            t += dt
            path += SearchMotion.step(path.last(), goal(t), dt)
            if (SearchMotion.arrived(path.last(), goal(t)) && goal(t) == goal(3f)) break
        }
        return path
    }

    @Test
    fun fastFlickStillTakesVisibleTime() {
        // Machnięcie z nagrania: palec przeszedł całą drogę w ok. 60 ms.
        val path = run(State(0f, 0f)) { (it / 0.06f).coerceAtMost(1f) }
        val nearlyOpen = path.indexOfFirst { it.progress > 0.95f } * frame
        assertTrue("otwarcie w $nearlyOpen s", nearlyOpen in 0.18f..0.3f)
        assertTrue(path.zipWithNext().all { (a, b) -> b.progress - a.progress <= SearchMotion.MAX_SPEED * frame + 1e-4f })
        assertTrue("cofa się albo odbija", path.all { it.progress <= 1.001f } && path.zipWithNext().all { (a, b) -> b.progress >= a.progress - 1e-4f })
    }

    @Test
    fun slowPullStaysWithTheFinger() {
        val path = run(State(0f, 0f)) { (it / 1.5f).coerceAtMost(1f) }
        val at = (0.75f / frame).toInt()
        assertEquals(0.5f, path[at].progress, 0.05f)
    }

    @Test
    fun droppedFrameDoesNotJump() {
        val start = State(0.1f, 2f)
        val long = SearchMotion.step(start, 1f, 0.25f)
        assertTrue(long.progress - start.progress <= SearchMotion.MAX_SPEED * SearchMotion.MAX_STEP + 1e-4f)
    }

    @Test
    fun closingAlsoTakesVisibleTimeAndSettles() {
        val path = run(State(1f, 0f)) { 0f }
        val gone = path.indexOfFirst { it.progress < 0.05f } * frame
        assertTrue("zamknięcie w $gone s", gone in 0.16f..0.28f)
        assertTrue(SearchMotion.arrived(path.last(), 0f))
        assertTrue(path.all { it.progress >= -0.001f })
    }

    @Test
    fun keyboardGoesDownWithTheCard() {
        assertEquals(1f, SearchMotion.keyboard(1f, 0f, 900f), 0f)
        // Palec zsunął kartę o 300 px, więc klawiatura też zeszła o 300 z 900.
        assertEquals(900f - 300f, SearchMotion.keyboard(1f, 300f, 900f) * 900f, 0.5f)
        assertEquals(0f, SearchMotion.keyboard(1f, 1200f, 900f), 0f)
        assertEquals("bez klawiatury liczy się sama karta", 0.4f, SearchMotion.keyboard(0.4f, 300f, 0f), 0f)
        assertEquals(0f, SearchMotion.keyboard(0f, 100f, 900f), 0f)
    }

    @Test
    fun pageFlingIsLimitedBothWays() {
        assertEquals(6300f, PageMotion.fling(15000f, 6300f), 0f)
        assertEquals(-6300f, PageMotion.fling(-15000f, 6300f), 0f)
        assertEquals(900f, PageMotion.fling(900f, 6300f), 0f)
    }
}
