package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMotionTest {
    @Test
    fun restingThumbIsCenteredOnValue() {
        val (from, to) = ThumbRules.edges(lead = 100f, tail = 100f, half = 11f, maxTail = 0f, width = 300f)
        assertEquals(89f, from, 0.001f)
        assertEquals(111f, to, 0.001f)
    }

    @Test
    fun tailFollowsButIsLimited() {
        val (from, to) = ThumbRules.edges(lead = 150f, tail = 20f, half = 15f, maxTail = 14f, width = 300f)
        assertEquals("ogon", 150f - 14f - 15f, from, 0.001f)
        assertEquals("przód pod palcem", 165f, to, 0.001f)
    }

    @Test
    fun grownThumbStaysOnTheRail() {
        val (l, _) = ThumbRules.edges(lead = 11f, tail = 11f, half = 17f, maxTail = 14f, width = 300f)
        val (_, r) = ThumbRules.edges(lead = 289f, tail = 289f, half = 17f, maxTail = 14f, width = 300f)
        assertEquals(0f, l, 0.001f)
        assertEquals(300f, r, 0.001f)
    }

    @Test
    fun switchFlipsPastTheMiddle() {
        assertFalse(ThumbRules.isOn(25f, off = 15.5f, on = 35.5f))
        assertTrue(ThumbRules.isOn(26f, off = 15.5f, on = 35.5f))
    }

    @Test
    fun menuGrowsFromTheIconToFullSize() {
        val icon = Rect(16f, 14f, 64f, 62f)
        val full = Size(296f, 500f)
        assertEquals(icon, MenuFlowRules.shape(0f, icon, full))
        assertEquals(Rect(0f, 0f, 296f, 500f), MenuFlowRules.shape(1f, icon, full))
        assertEquals("sprężyna nie wychodzi poza menu", Rect(0f, 0f, 296f, 500f), MenuFlowRules.shape(1.03f, icon, full))
        val half = MenuFlowRules.shape(0.4f, icon, full)
        assertTrue("najpierw na boki", half.width / full.width > half.height / full.height)
        assertEquals("lista jeszcze sklejona z nagłówkiem", 0f, MenuFlowRules.split(0.5f), 0f)
    }

    @Test
    fun iconIsFoundInsideItsSlot() {
        assertEquals("podpis pod ikoną", 46f, MenuFlowRules.iconIn(Rect(0f, 0f, 100f, 130f)).center.y, 0.001f)
        assertEquals("wiersz listy", 30f, MenuFlowRules.iconIn(Rect(0f, 0f, 400f, 60f)).center.x, 0.001f)
        assertEquals(50f, MenuFlowRules.iconIn(Rect(0f, 0f, 100f, 100f)).center.x, 0.001f)
    }

    @Test
    fun themeNamesChangeOnlyOnScreen() {
        assertEquals(listOf("Płynne szkło", "Paleta", "Klasyczny"), ThemeStyle.entries.map { it.label })
        assertEquals("zapis użytkownika", listOf("GLASS", "PALETTE", "CLASSIC"), ThemeStyle.entries.map { it.name })
    }
}
