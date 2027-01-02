package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSizesTest {
    private fun widget(type: WidgetType, col: Int = 0, row: Int = 0, id: String = type.name) = HomeItem(id, 0, col, row, widgetType = type)
    private fun app(id: String, col: Int, row: Int) = HomeItem(id, 0, col, row, packageName = "pkg.$id")
    private fun state(items: List<HomeItem>, cols: Int = 5, dock: List<String> = emptyList()) =
        LauncherState(items, dock, 1, settings = LauncherSettings(gridCols = cols))
    private fun HomeItem.box() = CellBox(col, row, colSpan, rowSpan)

    @Test
    fun everyWidgetFillsAWholePageAndAnythingBetween() {
        for (type in WidgetType.entries) for (cols in type.colSpan..5) for (rows in type.rowSpan..6) {
            val sized = widget(type).sized(cols, rows)
            assertNotNull("$type $cols×$rows", sized)
            assertEquals(cols to rows, sized!!.colSpan to sized.rowSpan)
        }
    }

    @Test
    fun cardChangesVarietyOnlyWhenABetterOneFits() {
        fun type(from: WidgetType, cols: Int, rows: Int) = widget(from).sized(cols, rows)?.primaryWidget
        assertEquals(WidgetType.WEATHER_SMALL, type(WidgetType.WEATHER_SMALL, 3, 2))
        assertEquals(WidgetType.WEATHER_WIDE, type(WidgetType.WEATHER_SMALL, 4, 2))
        assertEquals(WidgetType.WEATHER_WIDE, type(WidgetType.WEATHER_WIDE, 5, 3))
        assertEquals(WidgetType.WEATHER_LARGE, type(WidgetType.WEATHER_WIDE, 4, 4))
        assertEquals(WidgetType.WEATHER_WIDE, type(WidgetType.WEATHER_WIDE, 3, 2))
        assertEquals(WidgetType.WEATHER_SMALL, type(WidgetType.WEATHER_WIDE, 2, 2))
        assertNull(type(WidgetType.WEATHER_SMALL, 1, 2))
        assertNull(type(WidgetType.CALCULATOR_WIDE, 2, 2))
    }

    @Test
    fun textGrowsOnlyWhenBothSidesDo() {
        assertEquals(1f, widget(WidgetType.CLOCK_WIDE).contentScale(5), 0f)
        assertEquals(1f, widget(WidgetType.CLOCK_WIDE).sized(5, 2)!!.contentScale(5), 0f)
        assertEquals(1.25f, widget(WidgetType.CLOCK_WIDE).sized(5, 4)!!.contentScale(5), 0f)
        assertEquals(0.75f, widget(WidgetType.CLOCK_WIDE).sized(3, 2)!!.contentScale(5), 0f)
        assertEquals(2f, widget(WidgetType.BATTERY_SMALL).sized(5, 6)!!.contentScale(5), 0f)
        assertEquals(1f, widget(WidgetType.NOTES_WIDE).contentRoom(5), 0f)
        assertEquals(2f, widget(WidgetType.NOTES_WIDE).sized(4, 4)!!.contentRoom(5), 0f)
    }

    @Test
    fun neighboursStepAsideAndNothingLeavesThePage() {
        val page = listOf(widget(WidgetType.MUSIC_WIDE), app("a", 4, 0), app("b", 4, 1), app("c", 0, 5))
        val after = WidgetSizes.onPage(page, "MUSIC_WIDE", CellBox(0, 0, 5, 2), 5)!!
        assertEquals(page.map { it.id }, after.map { it.id })
        assertEquals(CellBox(0, 0, 5, 2), after[0].box())
        assertEquals(CellBox(0, 5, 1, 1), after[3].box())
        assertEquals(setOf(0 to 2, 1 to 2), after.slice(1..2).map { it.col to it.row }.toSet())

        val full = listOf(widget(WidgetType.MUSIC_WIDE)) + (0 until 5).flatMap { c -> (2 until 6).map { r -> app("$c$r", c, r) } } + app("x", 4, 0)
        assertNull(WidgetSizes.onPage(full, "MUSIC_WIDE", CellBox(0, 0, 5, 2), 5))
        assertNull(WidgetSizes.onPage(page, "MUSIC_WIDE", CellBox(1, 0, 5, 2), 5))
        assertNull(WidgetSizes.onPage(page, "MUSIC_WIDE", CellBox(0, 0, 4, 7), 5))
    }

    @Test
    fun edgeFollowsTheFingerAndCellsJumpUnderIt() {
        val page = listOf(widget(WidgetType.MUSIC_WIDE), app("c", 0, 5))
        val stretch = WidgetStretch()
        stretch.start(page[0], StretchEdge.RIGHT, 5)
        assertFalse(stretch.move(Offset(40f, 90f), page, 5, 100f, 100f))
        assertEquals(40f, stretch.over.right, 0.01f)
        assertEquals(0f, stretch.over.bottom, 0f)
        assertTrue(stretch.move(Offset(30f, 0f), page, 5, 100f, 100f))
        assertEquals(CellBox(0, 0, 5, 2), stretch.cells)
        assertEquals(-30f, stretch.over.right, 0.01f)
        // Dalej niż koniec siatki karta nie idzie, choćby palec poszedł.
        assertFalse(stretch.move(Offset(400f, 0f), page, 5, 100f, 100f))
        assertEquals(CellBox(0, 0, 5, 2), stretch.cells)
        assertTrue("guma: ${stretch.over.right}", stretch.over.right in 50f..86f)
        assertFalse(stretch.isCramped)
    }

    @Test
    fun fullPageSaysWhyTheCardDoesNotGrow() {
        val page = listOf(widget(WidgetType.MUSIC_WIDE)) + (0 until 5).flatMap { c -> (2 until 6).map { r -> app("$c$r", c, r) } } + app("x", 4, 0) + app("y", 4, 1)
        val stretch = WidgetStretch()
        stretch.start(page[0], StretchEdge.BOTTOM, 5)
        assertFalse(stretch.move(Offset(0f, 120f), page, 5, 100f, 100f))
        assertTrue(stretch.isCramped)
        assertFalse(stretch.move(Offset(0f, -100f), page, 5, 100f, 100f))
        assertFalse(stretch.isCramped)
    }

    @Test
    fun cornerKeepsWorkingInTheFreeDirection() {
        val page = listOf(widget(WidgetType.CONTROLS_SMALL, col = 3), app("c", 0, 5))
        val stretch = WidgetStretch()
        stretch.start(page[0], StretchEdge.CORNER, 5)
        assertTrue(stretch.move(Offset(120f, 120f), page, 5, 100f, 100f))
        assertEquals(CellBox(3, 0, 2, 3), stretch.cells)
        stretch.start(page[0], StretchEdge.LEFT, 5)
        assertTrue(stretch.move(Offset(-120f, 0f), page, 5, 100f, 100f))
        assertEquals(CellBox(2, 0, 3, 2), stretch.cells)
        assertEquals(-20f, stretch.over.left, 0.01f)
    }

    @Test
    fun gripStandsWhereThereIsRoom() {
        assertEquals(listOf(StretchEdge.RIGHT, StretchEdge.BOTTOM), stretchEdges(CellBox(0, 0, 4, 2), 5))
        assertEquals(listOf(StretchEdge.LEFT, StretchEdge.TOP), stretchEdges(CellBox(3, 4, 2, 2), 5))
        assertEquals(listOf(StretchEdge.RIGHT, StretchEdge.BOTTOM), stretchEdges(CellBox(0, 0, 5, 6), 5))
    }

    @Test
    fun fullWidthWidgetsStayFullWidthOnAWiderGrid() {
        val s = state(listOf(widget(WidgetType.CLOCK_WIDE), widget(WidgetType.BATTERY_SMALL, row = 2), app("a", 3, 5)), cols = 4)
        val five = TileGridEngine.reflowForGridCols(s, 5)
        assertEquals(CellBox(0, 0, 5, 2), five.items.single { it.id == "CLOCK_WIDE" }.box())
        assertEquals(CellBox(0, 2, 2, 2), five.items.single { it.id == "BATTERY_SMALL" }.box())
        val four = TileGridEngine.reflowForGridCols(five, 4)
        assertEquals(CellBox(0, 0, 4, 2), four.items.single { it.id == "CLOCK_WIDE" }.cells(4))
    }

    @Test
    fun dockHasAsManyPlacesAsTheGridHasColumns() {
        val apps = listOf("a", "b", "c", "d")
        val grown = TileGridEngine.pinAppToDock(state(emptyList(), 5, apps), "e", emptyMap())
        assertEquals(apps + "e", grown.dockPackages)
        // Po powrocie do czterech kolumn piąta ikona nie znika, tylko staje na pulpicie.
        val back = TileGridEngine.reflowForGridCols(grown, 4)
        assertEquals(apps, back.dockPackages)
        assertEquals(listOf("e"), back.items.map { it.packageName })
        val five = DockGeometry(width = 560f, slotCount = 5, slotWidth = 100f, spacing = 10f, mostSlots = 5, sidePad = 10f)
        assertEquals(60f, five.center(0), 0.01f)
        assertEquals(500f, five.center(4), 0.01f)
        assertEquals(DockTarget.Action.INSERT, five.targetForHomeItem(280f, apps, isApp = true).action)
    }

    @Test
    fun ownSizeSurvivesSavingAndTapOnTheSizeGoesBackToPlainOnes() {
        val s = state(listOf(widget(WidgetType.CLOCK_WIDE).sized(5, 3)!!))
        val back = LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(s))!!
        assertEquals(5 to 3, back.items.single().let { it.colSpan to it.rowSpan })
        val plain = TileGridEngine.cycleWidgetSizeOnHome(s, "CLOCK_WIDE").items.single()
        assertNull(plain.customColSpan)
    }
}
