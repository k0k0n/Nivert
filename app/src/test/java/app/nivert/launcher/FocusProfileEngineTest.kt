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

    private val work = FOCUS_PROFILE_WORK_ID
    private val normal = FOCUS_PROFILE_NORMAL_ID
    private fun home(settings: LauncherSettings = LauncherSettings()) =
        LauncherState(items = emptyList(), dockPackages = emptyList(), pageCount = 2, settings = settings)
    private fun LauncherState.mode(id: String) = FocusProfileEngine.applyProfileToState(this, id)

    /** „Normalny” nie oddawał wyglądu, więc po „Pracy” pulpit zostawał przebarwiony. */
    @Test
    fun normalModeBringsTheOwnLookBack() {
        val mine = LauncherSettings(iconStyle = IconStyle.GLASS, glassDarkness = 0.05f, iconScale = 1.1f, iconPackPackage = "app.paczka")
        val atWork = home(mine).mode(work)
        assertEquals(IconStyle.TINTED, atWork.settings.iconStyle)
        assertEquals(mine, atWork.mode(normal).settings)
        assertNull(atWork.mode(normal).ownLook)
        assertEquals("przez kilka trybów", mine, atWork.mode(FOCUS_PROFILE_NIGHT_ID).mode(work).mode(work).mode(normal).settings)
        val restarted = LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(atWork, includeNativeWidgetIds = true, includeCustomFiles = true))!!
        assertEquals("po ponownym uruchomieniu", mine, restarted.mode(normal).settings)
    }

    @Test
    fun lookChangedByHandInAModeStays() {
        val atWork = home().mode(work)
        val changed = atWork.copy(settings = atWork.settings.copy(iconShape = IconShapeOption.ROUND))
        assertEquals(changed.settings, changed.mode(normal).settings)
    }

    @Test
    fun editingTheActiveModeKeepsTheOwnLook() {
        val mine = LauncherSettings(iconStyle = IconStyle.GLASS)
        val atWork = home(mine).mode(work)
        val edited = atWork.copy(focusProfiles = atWork.focusProfiles.map { if (it.id == work) it.copy(presetId = "preset_dark_night") else it })
        val saved = FocusProfileEngine.applyProfileToState(edited, work, before = atWork.focusProfiles)
        assertEquals(IconStyle.DARK, saved.settings.iconStyle)
        assertEquals(mine, saved.mode(normal).settings)
    }

    @Test
    fun clockEndsWhatItStarted() {
        val day = home().copy(focusProfiles = defaultFocusProfiles().map { if (it.id == work) it.copy(scheduleEnabled = true) else it })
        assertEquals(work, FocusProfileEngine.clockChange(day, 8, seen = null))
        val started = day.mode(work).copy(clockProfileId = work)
        assertNull(FocusProfileEngine.clockChange(started, 12, seen = work))
        assertEquals("koniec godzin", normal, FocusProfileEngine.clockChange(started, 16, seen = work))
        assertNull("wybrany ręcznie zostaje", FocusProfileEngine.clockChange(day.mode(work), 16, seen = work))
        assertNull("ręczna zmiana w środku godzin", FocusProfileEngine.clockChange(started.mode(normal), 12, seen = work))
    }
}
