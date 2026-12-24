package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
