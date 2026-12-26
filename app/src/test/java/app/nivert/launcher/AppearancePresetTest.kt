package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pl")
class AppearancePresetTest {
    private val presets = builtInAppearancePresets()

    @Test fun everyPresetShowsAsChosenAfterItIsApplied() {
        presets.forEach { assertEquals(it.title, currentPresetName(LauncherSettings().applyPreset(it), emptyList())) }
    }

    /** Suwak przezroczystości zna jedną liczbę, więc styl nie może nieść kryjomej, innej mgły. */
    @Test fun presetsAgreeWithTheTransparencySlider() {
        val set = presets.map { LauncherSettings().applyPreset(it) }
        set.forEach { assertEquals(it.withGlassClarity(it.glassClarity).glassFrost, it.glassFrost, 0.002f) }
        assertEquals(listOf(90, 55, 25, 70), set.map { Math.round((1f - it.glassClarity) * 100) })
        assertEquals(listOf(true, true, false, true), set.map { it.liquidLensEnabled })
    }

    @Test fun movingTheSliderLeavesThePreset() {
        val moved = LauncherSettings().applyPreset(presets[0]).withGlassClarity(0.5f)
        assertEquals(str(R.string.custom), currentPresetName(moved, emptyList()))
    }

    @Test fun savedLookKeepsTheLensAndOldOnesDoNotTouchIt() {
        val own = LauncherSettings(liquidLensEnabled = false).toAppearancePreset("a", "Mój")
        assertEquals(false, LauncherSettings().applyPreset(own).liquidLensEnabled)
        val back = LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(LauncherState(items = emptyList(), dockPackages = emptyList(), pageCount = 1, customPresets = listOf(own))))!!
        assertEquals(false, back.customPresets.single().liquidLensEnabled)
        val old = LauncherStateCodec.decodeOrNull("""{"pageCount":1,"customPresets":[{"id":"b","name":"Stary"}]}""")!!
        assertNull(old.customPresets.single().liquidLensEnabled)
        assertEquals(false, LauncherSettings(liquidLensEnabled = false).applyPreset(old.customPresets.single()).liquidLensEnabled)
    }

    /** Tryb ze starym stylem po aktualizacji nadal oddaje wygląd sprzed trybu. */
    @Test fun modeWearingAnOldLookStillGivesTheOwnOneBack() {
        val night = presets[2]
        val profile = defaultFocusProfiles().first().copy(id = "n", presetId = night.id)
        val normal = defaultFocusProfiles().first().copy(id = "d", presetId = null)
        val own = LauncherSettings().toAppearancePreset("own", "own")
        val state = LauncherState(
            items = emptyList(), dockPackages = emptyList(), pageCount = 1,
            settings = LauncherSettings().applyPreset(formerBuiltInPreset(night)!!),
            focusProfiles = listOf(normal, profile), activeProfileId = "n", ownLook = own
        )
        val after = FocusProfileEngine.applyProfileToState(state, "d")
        assertEquals(LauncherSettings().glassDarkness, after.settings.glassDarkness, 0.001f)
    }
}
