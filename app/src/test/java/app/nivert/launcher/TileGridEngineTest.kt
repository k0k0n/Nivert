package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileGridEngineTest {
    private val cols = 4

    private fun app(id: String, page: Int, col: Int, row: Int) =
        HomeItem(id = id, page = page, col = col, row = row, packageName = "pkg.$id", label = id)

    private fun block(id: String, page: Int, col: Int, row: Int, w: Int, h: Int) =
        app(id, page, col, row).copy(customColSpan = w, customRowSpan = h)

    private fun state(items: List<HomeItem>, pages: Int = 1) =
        LauncherState(items = items, dockPackages = emptyList(), pageCount = pages)

    /** Żadne dwa elementy na tej samej stronie nie mogą na siebie nachodzić. */
    private fun assertNoOverlaps(s: LauncherState) {
        s.items.groupBy { it.page }.forEach { (_, pageItems) ->
            pageItems.forEachIndexed { i, a ->
                pageItems.drop(i + 1).forEach { b ->
                    val overlap = a.col < b.col + b.colSpan && b.col < a.col + a.colSpan &&
                        a.row < b.row + b.rowSpan && b.row < a.row + a.rowSpan
                    assertFalse("${a.id} nachodzi na ${b.id}", overlap)
                }
            }
        }
    }

    @Test
    fun canPlace_rejectsOutOfBoundsAndOverlap() {
        val items = listOf(app("a", 0, 0, 0))
        assertFalse(TileGridEngine.canPlace(items, 0, 0, 1, 1, cols))
        assertTrue(TileGridEngine.canPlace(items, 1, 0, 1, 1, cols))
        assertFalse(TileGridEngine.canPlace(emptyList(), 3, 0, 2, 1, cols))
        assertFalse(TileGridEngine.canPlace(emptyList(), 0, TileGridEngine.GRID_ROWS - 1, 1, 2, cols))
        assertFalse(TileGridEngine.canPlace(emptyList(), -1, 0, 1, 1, cols))
    }

    @Test
    fun findFreePosition_returnsFirstGapInReadingOrder() {
        val items = listOf(app("a", 0, 0, 0), app("b", 0, 1, 0))
        assertEquals(2 to 0, TileGridEngine.findFreePositionOnPage(items, 1, 1, cols))
    }

    @Test
    fun findFreePosition_returnsNullWhenPageIsFull() {
        val full = (0 until TileGridEngine.GRID_ROWS).flatMap { r ->
            (0 until cols).map { c -> app("i${r}_$c", 0, c, r) }
        }
        assertNull(TileGridEngine.findFreePositionOnPage(full, 1, 1, cols))
    }

    @Test
    fun findFreeSlot_wrapsToNewPageWhenAllPagesAreFull() {
        val full = (0 until TileGridEngine.GRID_ROWS).flatMap { r ->
            (0 until cols).map { c -> app("i${r}_$c", 0, c, r) }
        }
        assertEquals(Triple(1, 0, 0), TileGridEngine.findFreeSlotAcrossPages(full, 0, 1, 1, 1, cols))
    }

    @Test
    fun addItem_growsPageCountWhenNeeded() {
        val full = (0 until TileGridEngine.GRID_ROWS).flatMap { r ->
            (0 until cols).map { c -> app("i${r}_$c", 0, c, r) }
        }
        val result = TileGridEngine.addItem(state(full), app("new", 0, 0, 0), preferredPage = 0)
        val added = result.items.single { it.id == "new" }
        assertEquals(1, added.page)
        assertEquals(2, result.pageCount)
    }

    @Test
    fun emptyPagesGoAndTheRestMovesUp() {
        val start = state(listOf(app("a", 1, 0, 0), app("b", 4, 2, 3)), pages = 6)
        assertEquals("pierwsza zostaje", listOf(2, 3, 5), TileGridEngine.emptyPages(start))
        val after = TileGridEngine.dropEmptyPages(start, listOf(2, 3, 5))
        assertEquals(3, after.pageCount)
        assertEquals(listOf(1, 2), after.items.map { it.page })
        assertEquals(listOf(0 to 0, 2 to 3), after.items.map { it.col to it.row })
        assertEquals("strona z ikoną zostaje", start, TileGridEngine.dropEmptyPages(start, listOf(1, 4)))
        assertEquals(1, TileGridEngine.dropEmptyPages(state(emptyList(), pages = 3), listOf(1, 2)).pageCount)
    }

    @Test
    fun pagesKeepTheirNamesWhenOthersGo() {
        val names = PageNames()
        val before = (0..5).map { names[it] }
        names.drop(listOf(1, 3), pageCount = 5)
        assertEquals(listOf(0, 2, 4, 5).map { before[it] }, (0..3).map { names[it] })
        val fifth = names[4]
        names.drop(listOf(0), pageCount = 3)
        assertEquals(listOf(2, 4, 5).map { before[it] } + fifth, (0..3).map { names[it] })
        assertEquals(20, (0 until 20).map { names[it] }.toSet().size)
    }

    @Test
    fun moveItemOnPage_pushesDisplacedItemsWithoutOverlap() {
        val s = state(
            listOf(
                block("widget", 0, 0, 0, 2, 2),
                app("a", 0, 2, 0),
                app("b", 0, 3, 0),
                app("c", 0, 2, 1)
            )
        )
        val moved = TileGridEngine.moveItemOnPage(s, "widget", targetCol = 2, targetRow = 0)
        val widget = moved.items.single { it.id == "widget" }
        assertEquals(2, widget.col)
        assertEquals(0, widget.row)
        assertEquals(s.items.size, moved.items.size)
        assertNoOverlaps(moved)
    }

    @Test
    fun moveItemOnPage_clampsTargetInsideGrid() {
        val s = state(listOf(block("w", 0, 0, 0, 2, 2)))
        val moved = TileGridEngine.moveItemOnPage(s, "w", targetCol = 10, targetRow = 10)
        val w = moved.items.single()
        assertEquals(cols - 2, w.col)
        assertEquals(TileGridEngine.GRID_ROWS - 2, w.row)
    }

    @Test
    fun reflowForGridCols_keepsAllItemsAndAvoidsOverlap() {
        val s = state(
            (0 until 5).map { c -> app("a$c", 0, c % 4, c / 4) } + block("w", 0, 0, 2, 4, 2)
        )
        val reflowed = TileGridEngine.reflowForGridCols(s, newCols = 5)
        assertEquals(5, reflowed.settings.gridCols)
        assertEquals(s.items.map { it.id }.toSet(), reflowed.items.map { it.id }.toSet())
        assertNoOverlaps(reflowed)
    }

    @Test
    fun recordAppLaunch_incrementsCounter() {
        var s = state(emptyList())
        s = TileGridEngine.recordAppLaunch(s, "pkg.x")
        s = TileGridEngine.recordAppLaunch(s, "pkg.x")
        assertEquals(2, s.usageCounts["pkg.x"])
    }

    @Test
    fun hideApp_removesFromHomeAndDockAndShowAppRestoresToLibrary() {
        val start = state(listOf(app("a", 0, 0, 0), app("b", 0, 1, 0))).copy(dockPackages = listOf("pkg.a", "pkg.x"))
        val hidden = TileGridEngine.hideApp(start, "pkg.a", emptyMap())
        assertTrue("pkg.a" in hidden.hiddenAppPackages)
        assertTrue(hidden.items.none { it.packageName == "pkg.a" })
        assertFalse("pkg.a" in hidden.dockPackages)
        assertFalse("pkg.a" in hidden.hiddenLockedPackages)

        val shown = TileGridEngine.showApp(hidden, "pkg.a")
        assertFalse("pkg.a" in shown.hiddenAppPackages)
    }

    @Test
    fun hideAndLock_movesPlainHiddenAppToLockedFolder() {
        val hidden = TileGridEngine.hideApp(state(listOf(app("a", 0, 0, 0))), "pkg.a", emptyMap())
        val locked = TileGridEngine.hideAndLockApp(hidden, "pkg.a", emptyMap())
        assertFalse("pkg.a" in locked.hiddenAppPackages)
        assertTrue("pkg.a" in locked.hiddenLockedPackages)
    }

    @Test
    fun restoreAllHiddenAppsToHome_skipsHiddenAndLockedApps() {
        val start = state(emptyList()).copy(
            hiddenFromHomePackages = setOf("pkg.removed", "pkg.hidden", "pkg.locked"),
            hiddenAppPackages = setOf("pkg.hidden"),
            hiddenLockedPackages = setOf("pkg.locked")
        )
        // Bez AppInfo w mapie nic nie trafia na pulpit — sprawdzamy, co zostaje schowane.
        val restored = TileGridEngine.restoreAllHiddenAppsToHome(start, emptyMap())
        assertEquals(setOf("pkg.hidden", "pkg.locked"), restored.hiddenFromHomePackages)
        assertEquals(setOf("pkg.hidden"), restored.hiddenAppPackages)
    }

    /** Zgłoszone z filmem: stos powiększony do 5×2 po cichu odmawiał dodania kalendarza. */
    @Test
    fun enlargedStackStillTakesWidgets() {
        val stack = HomeItem(
            id = "stos", page = 0, col = 0, row = 0,
            widgetType = WidgetType.WEATHER_WIDE, widgetStack = listOf(WidgetType.WEATHER_WIDE, WidgetType.MUSIC_WIDE),
            customColSpan = 5, customRowSpan = 2
        )
        val added = TileGridEngine.addWidgetToStack(state(listOf(stack)), "stos", WidgetType.CALENDAR_WIDE).items.single()
        assertEquals(listOf(WidgetType.WEATHER_WIDE, WidgetType.MUSIC_WIDE, WidgetType.CALENDAR_WIDE), added.effectiveWidgets)
        assertEquals(5 to 2, added.colSpan to added.rowSpan)
        // Wszystko, co okno edycji proponuje, musi dać się dodać.
        for (type in WidgetType.entries) if (type !in stack.effectiveWidgets) {
            val now = TileGridEngine.addWidgetToStack(state(listOf(stack)), "stos", type).items.single()
            assertEquals(type.name, stack.stacksWith(type), type in now.effectiveWidgets)
        }
        // Przeciągnięcie zwykłego 4×2 na powiększony stos też łączy.
        val calendar = HomeItem(id = "kal", page = 0, col = 0, row = 3, widgetType = WidgetType.CALENDAR_WIDE)
        val merged = TileGridEngine.mergeIntoWidgetStack(state(listOf(stack, calendar)), "kal", "stos").items.single()
        assertEquals(3, merged.effectiveWidgets.size)
        assertEquals(5 to 2, merged.colSpan to merged.rowSpan)
        // Mały widżet dalej nie pasuje do szerokiego.
        assertFalse(stack.stacksWith(WidgetType.CALENDAR_SMALL))
    }
}
