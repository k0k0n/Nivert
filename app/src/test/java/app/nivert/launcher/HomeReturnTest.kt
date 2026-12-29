package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class HomeReturnTest {
    @Test
    fun appLandsOnItsVisibleIconBeforeItsFolder() {
        val icon = Rect(100f, 200f, 200f, 300f)
        val folder = Rect(300f, 200f, 400f, 300f)
        val otherPage = Rect(1180f, 200f, 1280f, 300f)
        val keys = listOf("folder", "strona", "ikona", "ukryta")
        try {
            AppReturnTargets.put(keys[0], listOf("a", "b")) { folder }
            AppReturnTargets.put(keys[1], listOf("a")) { otherPage }
            AppReturnTargets.put(keys[2], listOf("a")) { icon }
            AppReturnTargets.put(keys[3], listOf("c")) { null }
            assertEquals(icon, AppReturnTargets.find("a", 1080f, 2400f))
            assertEquals(folder, AppReturnTargets.find("b", 1080f, 2400f))
            assertNull(AppReturnTargets.find("c", 1080f, 2400f))
            assertNull(AppReturnTargets.find("brak", 1080f, 2400f))
        } finally {
            keys.forEach { AppReturnTargets.remove(it) }
        }
    }

    @Test
    fun entranceIsAFullFadeFromNothing() {
        val entrance = HomeEntrance()
        assertEquals(1f, entrance.alpha, 0f)
        entrance.onLeave()
        assertTrue(entrance.isPending)
        assertEquals(0f, entrance.alpha, 0f)
    }

    @Test
    fun unlockUncoversTilesOnlyInTheChosenSets() {
        fun entrance(motion: HomeMotion, asleep: Boolean) = HomeEntrance().apply { this.motion = motion; onLeave(asleep) }
        assertEquals(1f, entrance(HomeMotion.CALM, true).reveal(0.5f, 0f, 2f), 0f)
        for (motion in HomeMotion.entries - HomeMotion.CALM) {
            assertEquals("powrót z aplikacji", 0f, entrance(motion, false).reveal(0.5f, 0f, 2f), 0f)
            val slept = entrance(motion, true)
            assertEquals(0f, slept.reveal(0.5f, 0f, 2f), 0f)
            assertEquals(0f, slept.dock, 0f)
        }
        assertEquals(0f, entrance(HomeMotion.DROP, true).drop, 0f)
        assertEquals(1f, entrance(HomeMotion.CASCADE, true).drop, 0f)
    }

    @Test
    fun cascadeStartsAtTheEdgeThePageLeavesThrough() {
        for (x in listOf(0f, 0.3f, 1f)) {
            assertEquals(0f, TileMotion.cascade(0f, x), 0f)
            assertEquals(1f, TileMotion.cascade(1f, x), 0.001f)
            assertEquals(1f, TileMotion.cascade(-1f, x), 0.001f)
        }
        assertTrue(TileMotion.cascade(-0.4f, 0.1f) > TileMotion.cascade(-0.4f, 0.9f))
        assertTrue(TileMotion.cascade(0.4f, 0.1f) < TileMotion.cascade(0.4f, 0.9f))
    }

    @Test
    fun dominoRowsStartFromTheBottomAndMeetAtTheEnd() {
        assertTrue(TileMotion.row(-0.3f, 0.9f) < TileMotion.row(-0.3f, 0.1f))
        for (y in listOf(0f, 0.5f, 1f)) {
            assertEquals(-1f, TileMotion.row(-1f, y), 0.001f)
            assertEquals(0f, TileMotion.row(-0.0001f, y), 0.001f)
            // Obie strony w jednym rzędzie są zawsze o całą stronę od siebie, więc nic na siebie nie wjeżdża.
            for (step in 1..19) assertEquals(1f, TileMotion.row(1f - step / 20f, y) - TileMotion.row(-step / 20f, y), 0.001f)
        }
    }

    /** Dzisiaj i Biblioteka stoją w domino w miejscu, a ich rzędy jadą dokładnie obok rzędów pulpitu. */
    @Test
    fun dominoRowsOfTheSidePagesStayNextToTheHomeRows() {
        val entrance = HomeEntrance().apply { motion = HomeMotion.DOMINO }
        fun motion(at: Float, side: Boolean) = TileMotion(entrance, { 1000f }, { 2000f }, { at }, { 1000f }, { side })
        for (y in listOf(0f, 0.5f, 1f)) for (step in 1..19) {
            val at = step / 20f
            val side = motion(at, true)
            val home = motion(at - 1f, false)
            assertEquals(1000f, (at * 1000f + side.hold() + side.slide(y)) - ((at - 1f) * 1000f + home.slide(y)), 0.5f)
        }
        for (at in listOf(-1f, 0f, 1f)) assertEquals("w spoczynku nic nie jest przesunięte", 0f, motion(at, true).hold() + motion(at, true).slide(0.5f), 0f)
    }

    @Test
    fun todayCardsKnowTheirColumn() {
        fun card(cols: Int, rows: Int) = TodayWidgetEntry(id = "$cols$rows", builtInType = WidgetType.CLOCK_WIDE, colSpan = cols, rowSpan = rows)
        val small = card(2, 2); val wide = card(4, 2)
        assertEquals(listOf(0.5f, 0.25f, 0.75f, 0.25f, 0.5f), todaySlotX(listOf(wide, small, small, small, wide)))
    }

    @Test
    fun unlockWaitsUntilTheLockScreenIsGone() {
        fun framesFor(uncoveredAt: Int, asleep: Boolean): Int {
            var frames = 0
            val clock = object : MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(16_000_000L * frames++)
            }
            val entrance = HomeEntrance().apply { motion = HomeMotion.DOMINO; uncovered = { frames >= uncoveredAt }; onLeave(asleep) }
            runBlocking(clock) { entrance.play() }
            assertEquals(1f, entrance.reveal(0.5f, 0.1f, 2f), 0f)
            return frames
        }
        val open = framesFor(0, asleep = true)
        assertEquals(open + 30, framesFor(32, asleep = true), 2)
        // Pulpit nie może zostać pusty, nawet gdy system nigdy nie odda skupienia.
        assertTrue(framesFor(Int.MAX_VALUE, asleep = true) < 140)
        // Powrót z aplikacji jest szybszy i prawie nie czeka: wraca się wiele razy na godzinę.
        assertTrue(framesFor(0, asleep = false) in 24..34)
        assertTrue(framesFor(Int.MAX_VALUE, asleep = false) < 46)
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) = assertTrue("$expected, a jest $actual", kotlin.math.abs(expected - actual) <= within)

    @Test
    fun sleepIsRememberedUntilTheEntrance() {
        val entrance = HomeEntrance().apply { motion = HomeMotion.CASCADE; onLeave(asleep = true); onLeave(asleep = false) }
        assertEquals(0f, entrance.reveal(0.5f, 0.1f, 2f), 0.001f)
    }

    @Test
    fun waterCoversTheWholeScreenAtTheEnd() {
        val screen = androidx.compose.ui.geometry.Size(1080f, 2400f)
        for (fromRight in listOf(true, false)) for (touch in listOf(0.2f, 0.5f, 0.8f)) {
            val full = PageDrop.spill(1, if (fromRight) 0.01f else 0.99f, fromRight, touch, screen)
            for (x in listOf(0f, 1080f)) for (y in listOf(0f, 2400f)) assertTrue(kotlin.math.hypot(x - full.center.x, y - full.center.y) < full.radius)
            assertEquals(if (fromRight) 1 else 2, full.entering)
            val start = PageDrop.spill(1, if (fromRight) 0.99f else 0.01f, fromRight, touch, screen)
            assertTrue(start.radius < 40f)
        }
    }

    @Test
    fun dropFallsBackWithoutGlass() {
        assertEquals(HomeMotion.DROP, HomeMotion.DROP.playable(isLight = false, waterReady = true))
        assertEquals(HomeMotion.CASCADE, HomeMotion.DROP.playable(isLight = false, waterReady = false))
        assertEquals(HomeMotion.CALM, HomeMotion.CASCADE.playable(isLight = true, waterReady = true))
    }

    @Test
    fun longFrameSlowsTheEntranceInsteadOfSkippingIt() {
        assertTrue(HomeEntrance.advance(0f, 400f) < 0.1f)
        var progress = 0f
        var frames = 0
        while (progress < 1f) {
            progress = HomeEntrance.advance(progress, 8.33f)
            frames++
        }
        assertTrue(frames in 36..42)
    }
}
