package app.nivert.launcher

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StackCarouselTest {
    private val size = Size(300f, 150f)
    private val peek = 7f

    @Test
    fun atRestOnlyLipOfNextCardIsUncovered() {
        val next = StackCarousel.cardRect(1f, size, peek)
        val front = StackCarousel.cardRect(0f, size, peek)
        assertEquals(150f, front.bottom, 0.01f)
        assertEquals(157f, next.bottom, 0.01f)
        assertTrue(front.top <= next.top)
    }

    @Test
    fun nextCardIsUncoveredAsSoonAsFrontMoves() {
        val quarter = StackCarousel.coverRect(0.75f, size, peek)
        val half = StackCarousel.coverRect(0.5f, size, peek)
        assertTrue(quarter.bottom < size.height * 0.80f)
        assertTrue(half.bottom < size.height * 0.52f)
        assertTrue(StackCarousel.coverRect(0.001f, size, peek).bottom < 1f)
    }

    @Test
    fun nextCardStaysInPlaceWhileFrontLeaves() {
        for (step in 0..10) {
            val shift = StackCarousel.shiftY(step / 10f, size.height, peek)
            assertTrue(shift in 0f..peek)
        }
        assertEquals(-size.height, StackCarousel.shiftY(-1f, size.height, peek), 0.01f)
    }

    @Test
    fun glassStaysOnTheMovingCardAndSkipsHiddenOnes() {
        assertEquals(1f, StackCarousel.glass(0f), 0f)
        assertEquals("przednia w połowie wyjazdu", 1f, StackCarousel.glass(-0.5f), 0f)
        assertEquals("tylna już widoczna", 1f, StackCarousel.glass(0.5f), 0f)
        assertTrue("tylna dopiero się odsłania", StackCarousel.glass(0.95f) in 0.1f..0.5f)
        assertEquals("zakryta", 0f, StackCarousel.glass(1f), 0f)
        assertEquals("poza ramką", 0f, StackCarousel.glass(-1f), 0f)
    }
}
