package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowGlassTest {
    private fun glass(left: Float, press: Float = 1f) = HomeGlass(Rect(left, 0f, left + 100f, 100f), 20f, press)

    @Test
    fun onlyTheUpperWindowCountsAsStacked() {
        val folder = Any()
        val menu = Any()
        val panes = WindowPanes()
        val bottom = WindowPanes.Pane(folder) { glass(0f) }
        panes.add(bottom)
        assertTrue("menu jeszcze się nie zgłosiło", panes.isAbove(menu))
        panes.add(WindowPanes.Pane(menu) { glass(1f) })
        panes.add(WindowPanes.Pane(menu) { glass(2f) })
        assertTrue(panes.isAbove(menu))
        assertFalse(panes.isAbove(folder))
        panes.remove(bottom)
        assertFalse("nagłówek i lista to jedno okno", panes.isAbove(menu))
    }

    @Test
    fun atMostThreeGlassesAndFadedOnesAreSkipped() {
        val panes = WindowPanes()
        panes.add(WindowPanes.Pane(Any()) { null })
        panes.add(WindowPanes.Pane(Any()) { glass(0f, press = 0.005f) })
        for (i in 1..4) panes.add(WindowPanes.Pane(Any()) { glass(i.toFloat()) })
        assertEquals(listOf(1f, 2f, 3f), panes.glasses(1f).map { it.rect.left })
        assertEquals(listOf(9f, 1f, 2f), panes.glasses(0.5f, glass(9f), null).map { it.rect.left })
        assertEquals(0.5f, panes.glasses(0.5f).first().press, 0.001f)
        assertTrue("zamknięte okna", panes.glasses(0f).isEmpty())
    }

    @Test
    fun softPhotoKeepsColourAndSpreadsDetails() {
        val flat = IntArray(48) { 0xFF336699.toInt() }
        SoftBlur.box(flat, 8, 6, 3)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
        val dot = IntArray(49) { 0xFF000000.toInt() }.also { it[24] = 0xFFFFFFFF.toInt() }
        SoftBlur.box(dot, 7, 7, 1)
        assertEquals("plamka rozlewa się na sąsiadów", dot[24], dot[16])
        assertEquals(0xFF000000.toInt(), dot[0])
    }

    @Test
    fun glassColoursAreVividButNeverTooBrightForWhiteText() {
        val grey = 0xFF808080.toInt()
        val lit = SoftBlur.tone(grey, light = true)
        assertTrue("szary jaśnieje bez zabarwienia", (lit and 0xFF) > 0x80 && (lit and 0xFF) == (lit shr 16 and 0xFF))
        val red = SoftBlur.tone(0xFF904040.toInt(), light = true)
        assertTrue("czerwony jest żywszy", (red shr 16 and 0xFF) - (red and 0xFF) > 0x90 - 0x40)
        val white = Color(SoftBlur.tone(0xFFFFFFFF.toInt(), light = false))
        val card = WallpaperGlassPalette(primaryTint = Color(0xFF808080)).widgetBackdropColor(LauncherSettings()).compositeOver(white)
        assertTrue("biała plama pod widżetem", 1.05f / (card.luminance() + 0.05f) >= 4.5f)
        assertEquals("czerń zostaje czernią", 0xFF000000.toInt(), SoftBlur.tone(0xFF000000.toInt(), light = false))
    }

    @Test
    fun whiteTextStaysReadableOverABrightPatch() {
        // Najgorszy przypadek: biała plama na ciemnej tapecie, bez kopii tapety i bez rozmycia pod spodem.
        val palette = WallpaperGlassPalette(primaryTint = Color(0xFF808080))
        for (darkness in listOf(0.04f, 0.24f, 0.56f)) {
            // W teście nie ma wersji Androida, więc okno wychodzi prawie kryjące. Liczy się krycie z rozmyciem.
            val window = palette.overlaySurfaceColor(LauncherSettings(glassDarkness = darkness)).let {
                it.copy(alpha = minOf(it.alpha, 0.27f + darkness * 0.42f))
            }
            var under = Color.Black.copy(alpha = 0.26f).compositeOver(Color.White)
            under = palette.overlayScrimColor().compositeOver(under)
            under = window.compositeOver(under)
            under = Color.White.copy(alpha = 0.02f).compositeOver(under)
            val contrast = 1.05f / (under.luminance() + 0.05f)
            assertTrue("przezroczystość $darkness: kontrast $contrast", contrast >= if (darkness < 0.2f) 3f else 4.5f)
        }
    }

    @Test
    fun clearestGlassIsTheUntouchedPhoto() {
        val clear = LauncherSettings().withGlassClarity(0f)
        for (light in listOf(true, false)) {
            assertEquals(0f, GlassTone.photo(clear, light, lightWallpaper = light), 0f)
            val palette = WallpaperGlassPalette(
                isLightWallpaper = light,
                lightGlass = if (light) LightGlassTokens.of(clear, true, Color.White) else null
            )
            assertEquals("żadnej warstwy na zdjęciu", 0f, palette.widgetBackdropColor(clear, copy = true).alpha, 0.001f)
            assertEquals(0xFF8A6A48.toInt(), SoftBlur.tone(0xFF8A6A48.toInt(), light, amount = 0f))
        }
        assertTrue("narzucony kolor napisów wymaga tonowania", GlassTone.photo(clear, light = true, lightWallpaper = false) > 0.5f)
        val card = clear.copy(glassFrost = 0f)
        assertTrue(card.isClearGlass)
        assertFalse("zapisany suwak nigdy nie wyłącza szkła bez zdjęcia", clear.isClearGlass)
        assertEquals(androidx.compose.ui.graphics.SolidColor(Color.Transparent), WallpaperGlassPalette().cardRimBrush(card))
    }

    @Test
    fun brightenedPhotoCarriesDarkTextWithoutMilk() {
        val palette = WallpaperGlassPalette(primaryTint = Color(0xFF8A6A48), lightGlass = LightGlassTokens.of(LauncherSettings(), false, Color(0xFF8A6A48)))
        val clear = LauncherSettings().withGlassClarity(0f)
        val glass = palette.widgetBackdropColor(clear, copy = true)
        assertTrue("prawie czyste szkło: ${glass.alpha}", glass.alpha <= 0.1f)
        assertTrue("najmleczniejsze też przepuszcza zdjęcie", palette.widgetBackdropColor(LauncherSettings().withGlassClarity(1f), copy = true).alpha <= 0.4f)
        // Brąz ze zdjęcia, na którym wcześniej potrzebne było ponad 60% bieli.
        val card = glass.compositeOver(Color(SoftBlur.tone(0xFF8A6A48.toInt(), light = true)))
        assertTrue("ciemny tekst", (card.luminance() + 0.05f) / (LightGlassTokens.Ink.luminance() + 0.05f) >= 4.5f)
    }

    @Test
    fun sliderSavesOnlyWhenTheFingerStopsOrLifts() {
        val saved = mutableListOf<Float>()
        val held = HeldValue { saved += it }
        held.drag(true)
        repeat(50) { held.move(it / 50f) }
        assertTrue("w ruchu nic się nie zapisuje", saved.isEmpty())
        assertEquals(0.98f, held.local!!, 0.001f)
        held.release()
        assertEquals("pod palcem suwak nie skacze do starej wartości", 0.98f, held.local!!, 0.001f)
        held.drag(false)
        assertEquals(listOf(0.98f), saved)
        held.flush()
        assertEquals("jeden zapis", 1, saved.size)
        held.release()
        assertEquals(null, held.local)
    }
}
