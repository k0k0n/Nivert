package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandDropTest {
    private val frame = 0.016f
    private val dimens = IslandDimens(
        dp = 1f, screenWidth = 384f, pillWidth = 158f, pillHeight = 32f, cardWidth = 364f, cardHeight = 146f
    )

    /** Puszcza ruch do zatrzymania i zwraca czas w sekundach. */
    private fun IslandDrop.settle(
        visible: Boolean = true,
        expanded: Boolean = false,
        bubble: Boolean = false,
        fromBubble: Boolean = false,
        onFrame: () -> Unit = {}
    ): Float {
        var frames = 0
        do {
            val moving = step(frame, visible, expanded, bubble, fromBubble)
            layout(dimens)
            onFrame()
            frames++
            assertTrue("ruch się nie kończy", frames < 400)
        } while (moving)
        return frames * frame
    }

    @Test
    fun appearsAsPillAndHidesCompletely() {
        val drop = IslandDrop()
        assertTrue(drop.hidden)
        drop.settle()
        assertEquals(158f, drop.pill.width, 0.1f)
        assertEquals(32f, drop.pill.height, 0.1f)
        assertEquals(192f, drop.pill.centerX, 0.1f)
        drop.settle(visible = false)
        assertTrue(drop.hidden)
    }

    @Test
    fun pillGrowsIntoCardWithoutNarrowing() {
        val drop = IslandDrop()
        drop.settle()
        var width = drop.pill.width
        drop.settle(expanded = true) {
            // Bez zwężania w kroplę: do pełnej karty szerokość tylko rośnie (na końcu lekko się odbija).
            if (width < 350f) assertTrue(drop.pill.width >= width)
            width = drop.pill.width
            assertTrue(width <= 384f)
        }
        assertEquals(364f, drop.pill.width, 0.1f)
        assertEquals(146f, drop.pill.height, 0.1f)
        drop.settle()
        assertFalse(drop.cardVisible)
        assertEquals(158f, drop.pill.width, 0.1f)
    }

    /** Jeden ciągły ruch: karta raz się rozpędza i raz hamuje, bez drugiego szarpnięcia w połowie. */
    @Test
    fun cardMovesInOneSweepBothWays() {
        val drop = IslandDrop()
        drop.settle()
        listOf(true, false).forEach { expanded ->
            var width = drop.pill.width
            val speeds = mutableListOf<Float>()
            repeat(45) {
                drop.step(frame, true, expanded, false, false)
                drop.layout(dimens)
                speeds += kotlin.math.abs(drop.pill.width - width)
                width = drop.pill.width
            }
            val peak = speeds.indexOf(speeds.max())
            assertTrue("rusza od razu", peak in 2..14)
            val main = speeds.drop(peak).takeWhile { it > speeds.max() * 0.1f }
            main.zipWithNext { a, b -> assertTrue("drugie przyspieszenie, rozwijanie=$expanded", b <= a + 0.05f) }
            assertTrue("bez skoku na starcie", speeds.first() < speeds.max() * 0.5f)
            drop.settle(expanded = expanded)
        }
    }

    @Test
    fun bubbleSlidesOutOpensAndReturnsToItsPlace() {
        val drop = IslandDrop()
        drop.settle(bubble = true) {
            // Zawsze koło, które startuje spod prawego końca pigułki.
            assertEquals(drop.bubbleBlob.width, drop.bubbleBlob.height, 0f)
            if (drop.bubbleBlob.isVisible) assertTrue(drop.bubbleBlob.centerX >= drop.pill.centerX + drop.pill.width / 2f - 16f)
        }
        val place = drop.bubbleBlob.centerX
        assertEquals(6f, place - 16f - (drop.pill.centerX + 79f), 0.1f)

        drop.settle(expanded = true, bubble = true, fromBubble = true)
        assertTrue(drop.fromBubble)
        assertEquals(364f, drop.bubbleBlob.width, 0.1f)
        assertEquals("pigułka zniknęła pod kartą", 0f, drop.pillAlpha, 0f)

        drop.settle(bubble = true, fromBubble = true)
        assertEquals(place, drop.bubbleBlob.centerX, 0.1f)
        assertEquals(158f, drop.pill.width, 0.1f)
    }

    @Test
    fun bubbleThatEndsUnderOpenCardClosesIntoPill() {
        val drop = IslandDrop()
        drop.settle(bubble = true)
        drop.settle(expanded = true, bubble = true, fromBubble = true)
        drop.settle(expanded = true)
        assertFalse(drop.fromBubble)
        assertEquals(364f, drop.pill.width, 0.1f)
        drop.settle()
        assertEquals(158f, drop.pill.width, 0.1f)
        assertEquals(192f, drop.pill.centerX, 0.1f)
    }

    @Test
    fun interruptedOpeningReturnsToPill() {
        val drop = IslandDrop()
        drop.settle()
        repeat(20) { drop.step(frame, true, true, false, false) }
        drop.settle()
        assertFalse(drop.cardVisible)
        assertEquals(158f, drop.pill.width, 0.1f)
    }

    @Test
    fun pillGoesIntoTallStatusBarButNeverOverCamera() {
        // Telefon ze zrzutu: pasek 61 dp, ikony kończą się na 38 dp.
        assertEquals(50f, IslandPlacement.pillTop(61f, null), 0.01f)
        assertEquals(50f, IslandPlacement.pillTop(61f, 42f), 0.01f)
        assertEquals(58f, IslandPlacement.pillTop(61f, 50f), 0.01f)
        // Prostokąt aż do końca paska nie opisuje samego aparatu.
        assertEquals(50f, IslandPlacement.pillTop(61f, 61f), 0.01f)
        // Niski pasek i wcięcie: tak jak dotąd, tuż pod paskiem.
        assertEquals(28f, IslandPlacement.pillTop(24f, null), 0.01f)
        assertEquals(36f, IslandPlacement.pillTop(32f, 32f), 0.01f)
    }

    @Test
    fun cardOpensQuicklyAndIsNeverEmpty() {
        val drop = IslandDrop()
        drop.settle()
        var time = 0f
        while (drop.pill.width < 350f) {
            drop.step(frame, true, true, false, false)
            drop.layout(dimens)
            time += frame
            assertTrue("pusta wyspa po $time s", maxOf(drop.compactAlpha, drop.cardAlpha) > 0.3f)
        }
        assertTrue("rozwija się w $time s", time in 0.15f..0.30f)
        drop.settle(expanded = true)
        time = 0f
        while (drop.pill.width > 172f) {
            drop.step(frame, true, false, false, false)
            drop.layout(dimens)
            time += frame
        }
        assertTrue("zwija się w $time s", time in 0.12f..0.30f)
    }
}
