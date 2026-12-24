package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFlowTest {
    @Test
    fun cardSlidesStraightDownFromAboveTheScreen() {
        assertTrue("schowana nie wystaje", SearchFlowRules.above(0f, 900f, 2f) + 900f < -100f)
        assertEquals(0f, SearchFlowRules.above(1f, 900f, 2f), 0f)
        (0..100).map { it / 100f }.zipWithNext { a, b ->
            assertTrue(SearchFlowRules.above(b, 900f, 2f) > SearchFlowRules.above(a, 900f, 2f))
        }
    }

    @Test
    fun searchIsPreparedOnlyWhenNothingMoves() {
        assertEquals(SearchFlowRules.Preparation.QUIET, SearchFlowRules.preparation(onScreen = false, busy = false))
        assertEquals("palec, przewijanie albo inne okno", SearchFlowRules.Preparation.WAIT, SearchFlowRules.preparation(onScreen = false, busy = true))
        assertEquals("po zamknięciu powstaje świeża kopia", SearchFlowRules.Preparation.IN_USE, SearchFlowRules.preparation(onScreen = true, busy = false))
    }

    @Test
    fun windowsStayReadableWhereSystemCannotBlur() {
        val glass = Color(0xFF0E131E).copy(alpha = 0.5f)
        assertEquals(0.94f, glass.readableWithoutBlur(30).alpha, 0.01f)
        assertEquals(glass, glass.readableWithoutBlur(31))
    }

    @Test
    fun shrunkHomeKeepsTheGlassInPlace() {
        val glass = Rect(36f, 100f, 750f, 900f)
        val home = Size(786f, 1702f)
        val r = SearchFlowRules.inHome(glass, home, 0.965f)
        fun back(v: Float, mid: Float) = mid + (v - mid) * 0.965f
        assertEquals(glass.left, back(r.left, 393f), 0.01f)
        assertEquals(glass.bottom, back(r.bottom, 851f), 0.01f)
        assertEquals(glass, SearchFlowRules.inHome(glass, home, 1f))
    }
}
