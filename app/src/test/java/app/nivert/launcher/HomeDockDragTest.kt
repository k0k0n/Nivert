package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDockDragTest {
    private fun app(id: String, col: Int, row: Int) =
        HomeItem(id = id, page = 0, col = col, row = row, packageName = "pkg.$id", label = id)

    private fun state(items: List<HomeItem>, dock: List<String>, folders: Map<String, DockFolder> = emptyMap()) =
        LauncherState(items = items, dockPackages = dock, pageCount = 1).copy(dockFolders = folders)

    /** Żadna aplikacja nie może zginąć ani się powielić. */
    private fun packages(s: LauncherState): List<String> =
        (s.items.flatMap { listOfNotNull(it.packageName) + it.folderPackages } + s.dockPackages.flatMap { slot ->
            slot.dockFolderIdOrNull()?.let { s.dockFolders.getValue(it).packages } ?: listOf(slot)
        }).sorted()

    @Test
    fun dockSlotMovesAndOthersKeepOrder() {
        val s = state(emptyList(), listOf("a", "b", "c", "d"))
        assertEquals(listOf("b", "c", "a", "d"), TileGridEngine.moveDockSlot(s, "a", 2).dockPackages)
        assertEquals(listOf("d", "a", "b", "c"), TileGridEngine.moveDockSlot(s, "d", 0).dockPackages)
        assertEquals(s, TileGridEngine.moveDockSlot(s, "x", 0))
    }

    @Test
    fun homeAppGoesIntoFreeDockPlace() {
        val s = state(listOf(app("x", 1, 1)), listOf("a", "b"))
        val moved = TileGridEngine.moveHomeItemToDock(s, "x", 1, emptyMap())
        assertEquals(listOf("a", "pkg.x", "b"), moved.dockPackages)
        assertTrue(moved.items.isEmpty())
    }

    @Test
    fun fullDockSwapsWithHomeApp() {
        val s = state(listOf(app("x", 3, 2)), listOf("a", "b", "c", "d"))
        val moved = TileGridEngine.moveHomeItemToDock(s, "x", 1, emptyMap())
        assertEquals(listOf("a", "pkg.x", "c", "d"), moved.dockPackages)
        val back = moved.items.single()
        assertEquals("b", back.packageName)
        assertEquals(3 to 2, back.col to back.row)
        assertEquals(packages(s), packages(moved))
    }

    @Test
    fun folderSurvivesTripToDockAndBack() {
        val folder = app("f", 0, 0).copy(packageName = null, label = "Praca", folderPackages = listOf("p1", "p2"), isCoverFolder = true)
        val s = state(listOf(folder), listOf("a", "b", "c", "d"))
        val docked = TileGridEngine.moveHomeItemToDock(s, "f", 0, emptyMap())
        val slot = docked.dockPackages.first()
        assertTrue(slot.isDockFolderSlot())
        val home = TileGridEngine.moveDockSlotToHome(docked, slot, 0, 2, 2, emptyMap())
        assertTrue(home.dockFolders.isEmpty())
        val restored = home.items.single { it.isFolder }
        assertEquals("Praca", restored.label)
        assertTrue(restored.isCoverFolder)
        assertEquals(packages(s), packages(home))
    }

    @Test
    fun dockAppGoesToFreeCellSwapsWithAppAndAvoidsWidget() {
        val widget = app("w", 0, 0).copy(packageName = null, widgetType = WidgetType.entries.first(), customColSpan = 2, customRowSpan = 2)
        val s = state(listOf(app("x", 3, 3), widget), listOf("a", "b"))

        val free = TileGridEngine.moveDockSlotToHome(s, "a", 0, 2, 5, emptyMap())
        assertEquals(listOf("b"), free.dockPackages)
        assertEquals(2 to 5, free.items.single { it.packageName == "a" }.let { it.col to it.row })

        val swapped = TileGridEngine.moveDockSlotToHome(s, "a", 0, 3, 3, emptyMap())
        assertEquals(listOf("pkg.x", "b"), swapped.dockPackages)
        assertEquals(3 to 3, swapped.items.single { it.packageName == "a" }.let { it.col to it.row })

        val beside = TileGridEngine.moveDockSlotToHome(s, "a", 0, 1, 1, emptyMap())
        val placed = beside.items.single { it.packageName == "a" }
        assertFalse(placed.col < 2 && placed.row < 2)
        assertEquals(packages(s), packages(beside))
    }

    @Test
    fun homeAppsSwapPlacesInsteadOfJumpingToFirstGap() {
        val s = state(listOf(app("x", 2, 2), app("y", 3, 4)), emptyList())
        val moved = TileGridEngine.moveItemOnPage(s, "x", 3, 4)
        assertEquals(2 to 2, moved.items.single { it.id == "y" }.let { it.col to it.row })
    }

    @Test
    fun geometryFindsPlaceUnderFinger() {
        val full = DockGeometry(width = 430f, slotCount = 4, slotWidth = 100f, spacing = 10f)
        assertEquals(50f, full.center(0), 0.01f)
        assertEquals(380f, full.center(3), 0.01f)
        val dock = listOf("a", "b", "c", "${DOCK_FOLDER_PREFIX}f")
        assertEquals(DockTarget(1, DockTarget.Action.SWAP), full.targetForHomeItem(165f, dock, isApp = true))
        assertEquals(DockTarget(3, DockTarget.Action.ADD_TO_FOLDER), full.targetForHomeItem(382f, dock, isApp = true))
        assertEquals(DockTarget(3, DockTarget.Action.SWAP), full.targetForHomeItem(382f, dock, isApp = false))

        // Dwie ikony i wolne miejsce, wyśrodkowane.
        val short = DockGeometry(width = 430f, slotCount = 3, slotWidth = 100f, spacing = 10f)
        assertEquals(215f, short.center(1), 0.01f)
        assertEquals(DockTarget(2, DockTarget.Action.INSERT), short.targetForHomeItem(900f, listOf("a", "b"), isApp = true))
    }

    @Test
    fun neighboursCloseTheGapWhileMoving() {
        assertEquals(listOf(0, -1, -1, 0), (0..3).map { DockGeometry.shiftWhileMoving(it, 0, 2) })
        assertEquals(listOf(0, 1, 1, 0), (0..3).map { DockGeometry.shiftWhileMoving(it, 3, 1) })
    }

    @Test
    fun trashRemovesOnlyTheDroppedItemAndUndoRestoresIt() {
        val s = state(listOf(app("x", 1, 1), app("y", 2, 1)), listOf("a", "b"))
        val removed = TileGridEngine.removeHomeItem(s, "x")
        assertEquals(listOf("y"), removed.items.map { it.id })
        assertEquals(setOf("pkg.x"), removed.hiddenFromHomePackages)

        val removal = HomeRemoval("x", before = s, after = removed, appWidgetId = null)
        val later = removed.copy(usageCounts = mapOf("pkg.y" to 3))
        assertTrue(removal.canUndo(later))
        assertEquals(s.copy(usageCounts = later.usageCounts), removal.undo(later))
        assertFalse(removal.canUndo(removed.copy(dockPackages = listOf("b", "a"))))
    }

    @Test
    fun trashTakesWholeFolderFromDock() {
        val slot = "${DOCK_FOLDER_PREFIX}f"
        val s = state(emptyList(), listOf("a", slot), mapOf("f" to DockFolder(id = "f", label = "Praca", packages = listOf("p1", "p2"))))
        val removed = TileGridEngine.removeDockSlot(s, slot)
        assertEquals(listOf("a"), removed.dockPackages)
        assertTrue(removed.dockFolders.isEmpty())
        assertEquals(setOf("p1", "p2"), removed.hiddenFromHomePackages)
    }

    @Test
    fun secondIconOfTheSameAppKeepsItVisible() {
        val s = state(listOf(app("x", 1, 1), app("x2", 2, 1).copy(packageName = "pkg.x")), emptyList())
        assertTrue(TileGridEngine.removeHomeItem(s, "x").hiddenFromHomePackages.isEmpty())
    }

    @Test
    fun trashAlsoCatchesFingerAboveThePill() {
        val pill = Rect(300f, 130f, 780f, 260f)
        assertTrue(hitsTrash(Offset(540f, 200f), pill, 30f))
        assertTrue("palec na pasku stanu", hitsTrash(Offset(540f, 10f), pill, 30f))
        assertFalse("pierwszy rząd ikon", hitsTrash(Offset(540f, 330f), pill, 30f))
        assertFalse("obok kosza", hitsTrash(Offset(120f, 200f), pill, 30f))
    }
}
