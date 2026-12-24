package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperFitTest {
    @Test
    fun photoAlwaysCoversTheWholeScreen() {
        val screen = 1280 to 2856
        listOf(4000 to 3000, 3000 to 4000, 1280 to 2856, 640 to 480, 1000 to 9000, 1279 to 2857).forEach { (w, h) ->
            val fit = WallpaperFit.cover(w, h, screen.first, screen.second)
            assertTrue("$w x $h", fit.width >= screen.first && fit.height >= screen.second)
            assertTrue("wycięcie mieści się w zdjęciu", fit.left >= 0 && fit.left + screen.first <= fit.width)
            assertTrue("wycięcie mieści się w zdjęciu", fit.top >= 0 && fit.top + screen.second <= fit.height)
            assertTrue("bez zbędnego powiększania", fit.width <= screen.first + 1 || fit.height <= screen.second + 1)
        }
    }

    @Test
    fun photoDecidesAboutLabelsAndStatusBarSeparately() {
        val cols = 24
        fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        fun photo(top: Int, body: Int) = PhotoTone.of(IntArray(cols * 60) { gray(if (it < cols * 3) top else body) }, cols)
        val dark = photo(top = 66, body = 92)
        assertFalse("ciemne zdjęcie: białe podpisy", dark.lightBody)
        assertFalse(dark.lightTop)
        val sky = photo(top = 220, body = 110)
        assertFalse("białe podpisy na ciemnym dole", sky.lightBody)
        assertTrue("ciemna godzina na jasnym niebie", sky.lightTop)
        assertTrue(photo(top = 230, body = 230).lightBody)
        assertEquals(sky, PhotoTone.decode(sky.encode()))
        listOf(null, "", "a;b", "0.5", "3;0.1").forEach { assertNull(it, PhotoTone.decode(it)) }
    }

    @Test
    fun strangeSystemZoomIsIgnored() {
        assertEquals(1.1f, WallpaperFit.zoom(1.1f), 0f)
        assertEquals(1f, WallpaperFit.zoom(0f), 0f)
        assertEquals(1f, WallpaperFit.zoom(4f), 0f)
        assertEquals(1f, WallpaperFit.zoom(Float.NaN), 0f)
    }

    @Test
    fun copyIsUsedOnlyOnTheSameScreenShape() {
        assertTrue(WallpaperFit.matches(640, 1428, 1280f, 2856f))
        assertTrue("zaokrąglenie połowy piksela", WallpaperFit.matches(540, 1170, 1080f, 2341f))
        assertFalse("rozłożony ekran", WallpaperFit.matches(640, 1428, 2000f, 2200f))
        assertFalse(WallpaperFit.matches(640, 1428, 0f, 0f))
    }

    /** Brzeg nie może mrugnąć nad pulpitem, który się cofa, rozmywa albo dopiero wraca. */
    @Test
    fun rimIsGoneWheneverHomeMoves() {
        assertEquals(1f, WallpaperFit.strength(1f, 0f, 0f), 0f)
        assertEquals("okno nad pulpitem", 0f, WallpaperFit.strength(0.965f, 0f, 0f), 0f)
        assertEquals("powrót z aplikacji", 0f, WallpaperFit.strength(1.05f, 0f, 0f), 0f)
        assertEquals("rozmycie", 0f, WallpaperFit.strength(1f, 0.3f, 0f), 0f)
        assertEquals("edycja", 0f, WallpaperFit.strength(1f, 0f, 1f), 0f)
        val fading = (0..20).map { WallpaperFit.strength(1f, it / 80f, 0f) }
        fading.zipWithNext { a, b -> assertTrue("gaśnie płynnie", a >= b && a - b < 0.06f) }
    }

    @Test
    fun wallpaperNumberSurvivesInTheFileName() {
        assertEquals(37, WallpaperCopy.idOf(WallpaperCopy.fileName(37)))
        assertNull(WallpaperCopy.idOf("inne.png"))
    }

    @Test
    fun wallpaperInGlassIsOffUntilTurnedOn() {
        assertFalse(LauncherSettings().wallpaperLensEnabled)
    }
}
