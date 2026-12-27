package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GuideTest {
    @Test
    fun photoStepOnlyWhereGlassWorks() {
        assertEquals(GuideStep.entries, GuideRules.steps(glassPhoto = true))
        assertFalse(GuideStep.PHOTO in GuideRules.steps(glassPhoto = false))
        assertEquals(GuideStep.WEATHER, GuideRules.next(GuideStep.THEME, glassPhoto = false))
        assertEquals(GuideStep.THEME, GuideRules.previous(GuideStep.WEATHER, glassPhoto = false))
        // Motyw zmieniony w trakcie: ze znikniętego kroku dalej i wstecz też się da.
        assertEquals(GuideStep.WEATHER, GuideRules.next(GuideStep.PHOTO, glassPhoto = false))
        assertEquals(GuideStep.THEME, GuideRules.previous(GuideStep.PHOTO, glassPhoto = false))
    }

    @Test
    fun welcomeAndDoneHaveNoNumber() {
        assertNull(GuideRules.number(GuideStep.WELCOME, glassPhoto = true))
        assertNull(GuideRules.number(GuideStep.DONE, glassPhoto = true))
        assertEquals(1 to 7, GuideRules.number(GuideStep.HOME, glassPhoto = true))
        assertEquals(7 to 7, GuideRules.number(GuideStep.WIDGETS, glassPhoto = true))
        assertEquals(6 to 6, GuideRules.number(GuideStep.WIDGETS, glassPhoto = false))
    }

    @Test
    fun endsStayEnds() {
        assertNull(GuideRules.previous(GuideStep.WELCOME, glassPhoto = true))
        assertNull(GuideRules.next(GuideStep.DONE, glassPhoto = true))
    }
}
