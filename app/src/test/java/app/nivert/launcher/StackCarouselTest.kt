package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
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
    fun cardUnderneathAlwaysHasGlass() {
        assertEquals("poza ramką", 0f, StackCarousel.glass(-1f), 0f)
        for (step in -9..10) assertEquals("$step", 1f, StackCarousel.glass(step / 10f), 0f)
        assertEquals("trzecia zakryta", 0f, StackCarousel.glass(2f), 0f)
    }

    @Test
    fun waterWaitsUntilTheFrontCardMoves() {
        assertEquals(1f, StackCarousel.light(0f), 0f)
        assertEquals("przednia w połowie wyjazdu", 1f, StackCarousel.light(-0.5f), 0f)
        assertTrue("tylna dopiero się odsłania", StackCarousel.light(0.95f) in 0.1f..0.5f)
        assertEquals("na samym brzegu nie ma światła", 0f, StackCarousel.light(1f), 0f)
    }

    @Test
    fun coverIsFoundFromTheCardUnderneath() {
        for (scale in listOf(1f, 0.8f)) for (offset in listOf(1f, 0.4f)) {
            fun shown(o: Float) = StackCarousel.cardRect(o, size, peek).let { Rect(it.left * scale + 40f, it.top * scale + 90f, it.right * scale + 40f, it.bottom * scale + 90f) }
            val found = StackCarousel.coverOnScreen(shown(offset), offset, peek, scale)
            val real = shown(offset - 1f)
            listOf(real.left to found.left, real.top to found.top, real.right to found.right, real.bottom to found.bottom).forEach { (a, b) -> assertEquals(a, b, 0.05f) }
        }
    }
}
