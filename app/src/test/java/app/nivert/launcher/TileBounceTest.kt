package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reguły sprężystej edycji, bez ekranu. */
class TileBounceTest {
    private fun app(id: String, col: Int, row: Int, page: Int = 0) = HomeItem(id = id, page = page, col = col, row = row, packageName = "app.$id")
    private fun cell(state: LauncherState, id: String) = state.items.first { it.id == id }.let { Triple(it.page, it.col, it.row) }

    @Test fun gatheredIconsStandOneAfterAnother() {
        val state = LauncherState(listOf(app("a", 0, 0), app("b", 1, 0), app("c", 2, 0), app("d", 1, 3)), emptyList(), 1)
        val moved = TileGridEngine.moveTogether(state, listOf("a", "c", "b"), 3, 3)
        assertEquals(Triple(0, 3, 3), cell(moved, "a"))
        assertEquals(Triple(0, 0, 4), cell(moved, "c"))
        assertEquals(Triple(0, 1, 4), cell(moved, "b"))
        assertEquals("obcy stoi", Triple(0, 1, 3), cell(moved, "d"))
        assertEquals(state.items.size, moved.items.size)
    }

    /** W dolnym rogu nie ma już pól dalej, ale ikony nie mogą uciec na górę strony. */
    @Test fun gatheredIconsStayCloseInTheCorner() {
        val state = LauncherState(listOf(app("a", 0, 0), app("b", 1, 0), app("c", 2, 0), app("d", 3, 0)), emptyList(), 1)
        val moved = TileGridEngine.moveTogether(state, listOf("a", "b", "c", "d"), 2, 5)
        assertEquals(listOf(Triple(0, 2, 5), Triple(0, 3, 5), Triple(0, 1, 5), Triple(0, 0, 5)), listOf("a", "b", "c", "d").map { cell(moved, it) })
    }

    @Test fun gatheredIconsNeverOverlapOnAFullPage() {
        val full = (0 until TileGridEngine.GRID_ROWS).flatMap { r -> (0 until 4).map { c -> app("$c$r", c, r) } }
        val moved = TileGridEngine.moveTogether(LauncherState(full, emptyList(), 1), listOf("00", "10", "20"), 2, 5)
        assertEquals(full.size, moved.items.size)
        assertEquals("każda na swoim polu", full.size, moved.items.map { Triple(it.page, it.col, it.row) }.toSet().size)
    }

    @Test fun waveReachesFarIconsLaterAndPushFades() {
        assertEquals(0L, BounceRules.delayMs(0f))
        assertTrue(BounceRules.delayMs(300f) > BounceRules.delayMs(100f))
        assertTrue("nikt nie czeka pół sekundy", BounceRules.delayMs(5_000f) <= 260L)
        val near = BounceRules.push(Offset.Zero, Offset(60f, 0f))
        assertTrue(near.x > BounceRules.push(Offset.Zero, Offset(160f, 0f)).x)
        assertEquals(Offset.Zero, BounceRules.push(Offset.Zero, Offset(400f, 0f)))
        assertEquals(Offset.Zero, BounceRules.push(Offset.Zero, Offset.Zero))
    }

    @Test fun cardStretchesLikeRubber() {
        assertEquals(0.4f, WidgetStretch.rubber(0.4f), 0f)
        assertTrue(WidgetStretch.rubber(2f) in 0.5f..0.85f)
        assertEquals(-WidgetStretch.rubber(2f), WidgetStretch.rubber(-2f), 0.0001f)
    }

    @Test fun menuRowsArriveInOrderAndAllStandAtTheEnd() {
        assertTrue(MenuFlowRules.arrived(0.6f, 0f) > MenuFlowRules.arrived(0.6f, 0.5f))
        for (down in listOf(0f, 0.5f, 1f, 3f)) assertEquals(1f, MenuFlowRules.arrived(1f, down), 0.001f)
    }

    @Test fun iconsFollowTheThemeOnlyWhereItHasItsOwn() {
        val glass = LauncherSettings()
        assertEquals(IconStyle.entries.toList(), iconChoices(glass))
        val classic = glass.copy(themeStyle = ThemeStyle.CLASSIC)
        assertEquals(null, iconChoices(classic).first())
        assertTrue(!classic.withIcons(IconStyle.DARK).hasThemedIcons && classic.withIcons(null).hasThemedIcons)
    }
}
