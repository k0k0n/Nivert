package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryLayoutTest {

    private val auto = listOf("cat_suggestions", "cat_recent", "cat_Social", "cat_Gry", "cat_Inne")

    @Test
    fun emptyOrderKeepsAutomaticOrder() {
        assertEquals(auto, LibraryLayout.arrange(auto, { it }, emptyList(), emptySet(), includeHidden = false))
    }

    @Test
    fun savedOrderGoesFirstAndUnknownStayAtEndInAutoOrder() {
        val arranged = LibraryLayout.arrange(auto, { it }, listOf("cat_Gry", "cat_suggestions"), emptySet(), false)
        assertEquals(listOf("cat_Gry", "cat_suggestions", "cat_recent", "cat_Social", "cat_Inne"), arranged)
    }

    @Test
    fun hiddenAreSkippedOutsideEditModeOnly() {
        val hidden = setOf("cat_recent")
        assertEquals(4, LibraryLayout.arrange(auto, { it }, emptyList(), hidden, false).size)
        assertEquals(auto, LibraryLayout.arrange(auto, { it }, emptyList(), hidden, true))
    }

    @Test
    fun orderEntryForRemovedCategoryIsIgnored() {
        val arranged = LibraryLayout.arrange(auto, { it }, listOf("cat_Usunieta", "cat_Inne"), emptySet(), false)
        assertEquals("cat_Inne", arranged.first())
        assertEquals(auto.size, arranged.size)
    }

    @Test
    fun moveUpDownAndClampAtEdges() {
        assertEquals(listOf("cat_recent", "cat_suggestions", "cat_Social", "cat_Gry", "cat_Inne"), LibraryLayout.move(auto, "cat_recent", -1))
        assertEquals(listOf("cat_suggestions", "cat_recent", "cat_Gry", "cat_Social", "cat_Inne"), LibraryLayout.move(auto, "cat_Social", 1))
        assertEquals(auto, LibraryLayout.move(auto, "cat_suggestions", -1))
        assertEquals(auto, LibraryLayout.move(auto, "cat_Inne", 1))
        assertEquals(auto, LibraryLayout.move(auto, "cat_Brak", 1))
    }

    @Test
    fun toggleHiddenAddsAndRemoves() {
        val once = LibraryLayout.toggleHidden(emptySet(), "cat_recent")
        assertEquals(setOf("cat_recent"), once)
        assertEquals(emptySet<String>(), LibraryLayout.toggleHidden(once, "cat_recent"))
    }

    @Test
    fun categoryChoicesAreDistinctSortedAndBlankBecomesInne() {
        assertEquals(listOf("Gry", "Inne", "social"), LibraryLayout.categoryChoices(listOf("social", "Gry", "", "Gry", "Inne")))
    }

    @Test
    fun draggedCardLandsOnTargetAndHiddenOnesStay() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), LibraryLayout.moveTo(ids, "a", 2))
        assertEquals(listOf("d", "a", "b", "c"), LibraryLayout.moveTo(ids, "d", 0))
        assertEquals(ids, LibraryLayout.moveTo(ids, "brak", 1))
        // „b” jest ukryta, a „d” przeciągnięto na początek.
        assertEquals(listOf("d", "b", "a", "c"), LibraryLayout.mergeVisible(ids, listOf("d", "a", "c")))
    }
}
