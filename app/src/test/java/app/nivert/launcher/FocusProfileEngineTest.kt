package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusProfileEngineTest {
    private fun profile(id: String, start: Int, end: Int, enabled: Boolean = true) =
        FocusProfile(id = id, name = id, scheduleEnabled = enabled, startHour = start, endHour = end)

    @Test
    fun scheduleMatchesDaytimeRange() {
        val profiles = listOf(profile("work", 8, 16))
        assertEquals("work", FocusProfileEngine.resolveScheduledProfileId(profiles, 9))
        assertNull(FocusProfileEngine.resolveScheduledProfileId(profiles, 16))
    }

    @Test
    fun scheduleWrapsAroundMidnight() {
        val profiles = listOf(profile("night", 22, 6))
        assertEquals("night", FocusProfileEngine.resolveScheduledProfileId(profiles, 23))
        assertEquals("night", FocusProfileEngine.resolveScheduledProfileId(profiles, 3))
        assertNull(FocusProfileEngine.resolveScheduledProfileId(profiles, 12))
    }

    @Test
    fun disabledProfilesAreIgnored() {
        val profiles = listOf(profile("work", 0, 23, enabled = false))
        assertNull(FocusProfileEngine.resolveScheduledProfileId(profiles, 10))
    }

    @Test
    fun visiblePagesFallBackSafely() {
        val p = profile("x", 0, 0).copy(visiblePages = listOf(5, 7))
        assertEquals(listOf(0), FocusProfileEngine.resolveVisiblePages(3, p, isEditMode = false))
        assertEquals(listOf(0, 1, 2), FocusProfileEngine.resolveVisiblePages(3, p, isEditMode = true))
    }

    @Test
    fun profilesFollowTheirPages() {
        fun shown(state: LauncherState) = state.focusProfiles.map { it.visiblePages }
        val state = LauncherState(
            items = emptyList(),
            dockPackages = emptyList(),
            pageCount = 3,
            focusProfiles = listOf(
                profile("wszystkie", 0, 0),
                profile("dwie", 0, 0).copy(visiblePages = listOf(0, 2)),
                profile("srodek", 0, 0).copy(visiblePages = listOf(1))
            )
        )
        assertEquals(listOf(listOf(), listOf(0, 1), listOf(0)), shown(TileGridEngine.deletePageToLibrary(state, 1)))
        assertEquals(listOf(listOf(), listOf(0, 1), listOf(2)), shown(TileGridEngine.swapHomePages(state, 1, 2)))
        assertEquals(listOf(listOf(), listOf(0), listOf(0)), shown(TileGridEngine.keepOnlyFirstPage(state)))
    }
}
