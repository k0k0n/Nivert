package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
            assertEquals("powrót z aplikacji", 1f, entrance(motion, false).reveal(0.5f, 0f, 2f), 0f)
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
