package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartOverlayHostTest {
    /** Po jednym przykładzie każdego rodzaju — `when` wymusza aktualizację testu przy nowej nakładce. */
    private val samples: List<StartOverlay> = listOf(
        StartOverlay.HapticMenu(HapticMenuTarget.DockTarget("pkg.a")),
        StartOverlay.Search,
        StartOverlay.FocusProfileEditor("p1"),
        StartOverlay.HabitsEditor,
        StartOverlay.QuickContactsEditor,
        StartOverlay.ExportBackup,
        StartOverlay.ImportBackupPassword(byteArrayOf(1, 2, 3)),
        StartOverlay.Settings,
        StartOverlay.WidgetPicker,
        StartOverlay.WidgetCreator(CreatorTarget.New(NativeWidgetDestination.HOME)),
        StartOverlay.DockPicker,
        StartOverlay.WhatsNew(ReleaseChangelog("v1")),
        StartOverlay.CustomizeApp("pkg.b"),
        StartOverlay.HiddenVault,
        StartOverlay.PageOverview,
        StartOverlay.LibraryCategory(AppLibraryCategory("c", "Gry", emptyList())),
        StartOverlay.Folder("f1"),
        StartOverlay.EditItem("i1"),
        StartOverlay.EditTodayLook(WidgetType.PHOTO_SMALL),
        StartOverlay.Card(CardKind.WEATHER, null),
        StartOverlay.Photo(listOf("a"), "a", PhotoTurn(0L), null),
        StartOverlay.Guide
    ).onEach { coverAllKinds(it) }

    private fun coverAllKinds(o: StartOverlay): Unit = when (o) {
        is StartOverlay.HapticMenu, StartOverlay.Search, is StartOverlay.FocusProfileEditor,
        StartOverlay.HabitsEditor, StartOverlay.QuickContactsEditor, StartOverlay.ExportBackup,
        is StartOverlay.ImportBackupPassword, StartOverlay.Settings, StartOverlay.WidgetPicker,
        is StartOverlay.WidgetCreator,
        StartOverlay.DockPicker, is StartOverlay.WhatsNew,
        is StartOverlay.CustomizeApp, StartOverlay.HiddenVault, StartOverlay.PageOverview,
        is StartOverlay.LibraryCategory, is StartOverlay.Folder,
        is StartOverlay.EditItem, is StartOverlay.EditTodayLook, is StartOverlay.Card, is StartOverlay.Photo, StartOverlay.Guide -> Unit
    }

    @Test
    fun backPrioritiesAreUnique() {
        val priorities = samples.map { it.backPriority() }
        assertEquals(priorities.size, priorities.toSet().size)
    }

    @Test
    fun backClosesInPriorityOrderUntilEmpty() {
        val host = StartOverlayHost()
        samples.shuffled(java.util.Random(7)).forEach { host.open(it) }
        val closedOrder = generateSequence { host.closeTopmost() }.toList()
        assertEquals(samples.sortedBy { it.backPriority() }.map { it::class }, closedOrder.map { it::class })
        assertFalse(host.anyOpen)
        assertNull(host.closeTopmost())
    }

    @Test
    fun profileEditorClosesBeforeSettings() {
        val host = StartOverlayHost()
        host.open(StartOverlay.Settings)
        host.open(StartOverlay.FocusProfileEditor("p1"))
        assertTrue(host.closeTopmost() is StartOverlay.FocusProfileEditor)
        assertTrue(host.isOpen(StartOverlay.Settings::class))
    }

    /** Lista zmian otwiera się nad Ustawieniami, więc Wstecz zamyka najpierw ją. */
    @Test
    fun newsClosesBeforeSettings() {
        val host = StartOverlayHost()
        host.open(StartOverlay.Settings)
        host.open(StartOverlay.WhatsNew(ReleaseChangelog("v1")))
        assertTrue(host.closeTopmost() is StartOverlay.WhatsNew)
        assertTrue(host.isOpen(StartOverlay.Settings::class))
    }

    @Test
    fun openingSameKindReplacesIt() {
        val host = StartOverlayHost()
        host.open(StartOverlay.Folder("a"))
        host.open(StartOverlay.Folder("b"))
        assertEquals("b", host.get(StartOverlay.Folder::class)?.folderId)
        host.closeTopmost()
        assertFalse(host.anyOpen)
    }

    @Test
    fun closeAllClosesEditorsThatHomeUsedToMiss() {
        val host = StartOverlayHost()
        host.open(StartOverlay.HabitsEditor)
        host.open(StartOverlay.QuickContactsEditor)
        host.open(StartOverlay.FocusProfileEditor("p"))
        host.open(StartOverlay.ExportBackup)
        host.closeAll()
        assertFalse(host.anyOpen)
    }

    /** Po ustawieniu Nivert jako ekranu głównego wraca się przyciskiem Home, więc przewodnik ma wtedy zostać. */
    @Test
    fun homeLeavesTheGuideOpen() {
        val host = StartOverlayHost()
        host.open(StartOverlay.Guide)
        host.open(StartOverlay.Settings)
        host.closeAll()
        assertTrue(host.isOpen(StartOverlay.Guide::class))
        assertFalse(host.isOpen(StartOverlay.Settings::class))
    }

    @Test
    fun anyOpenExceptIgnoresListedKinds() {
        val host = StartOverlayHost()
        host.open(StartOverlay.Folder("f"))
        assertFalse(host.anyOpenExcept(StartOverlay.Folder::class, StartOverlay.EditItem::class))
        host.open(StartOverlay.Search)
        assertTrue(host.anyOpenExcept(StartOverlay.Folder::class, StartOverlay.EditItem::class))
    }

    @Test
    fun delegatesBehaveLikeTheOldVariables() {
        val host = StartOverlayHost()
        var showSearch by host.flag(StartOverlay.Search)
        var openFolderId by host.slot(StartOverlay.Folder::class, { it.folderId }, { StartOverlay.Folder(it) })
        var customized by host.slot(StartOverlay.CustomizeApp::class, { it.packageName }, { StartOverlay.CustomizeApp(it) })

        assertFalse(showSearch)
        showSearch = true
        assertTrue(host.isOpen(StartOverlay.Search::class))
        showSearch = false
        assertFalse(host.anyOpen)

        openFolderId = "f9"
        assertEquals("f9", openFolderId)
        openFolderId = null
        assertNull(host.get(StartOverlay.Folder::class))

        customized = "pkg.b"
        assertEquals("pkg.b", customized)
        customized = null
        assertFalse(host.anyOpen)
    }
}
