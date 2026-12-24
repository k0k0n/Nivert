package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ikony, które w stylach „Ciemny” i „Szkło” były puste, urwane albo zostawały jasnym kwadratem. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pl")
class IconRenderingTest {
    private fun icon(name: String) = SampleIcons.all.getValue(name)
    private fun dark(name: String) = icon(name).let { IconRendering.dark(it, IconRendering.color(it, SIZE), SIZE) }
    private fun glass(name: String) = icon(name).let { IconRendering.glyph(it, IconRendering.color(it, SIZE), SIZE) }

    private fun Bitmap.share(test: (Int) -> Boolean): Float {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.count(test) / pixels.size.toFloat()
    }
    private fun light(px: Int) = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
    private fun corner(b: Bitmap) = b.getPixel(SIZE / 8, SIZE / 8)

    @Test fun darkMarksStayVisibleOnDarkTile() {
        for ((name, least) in listOf("usmiech" to 0.02f, "ciemne litery" to 0.06f, "bank" to 0.10f, "cienki napis" to 0.02f, "jubiler" to 0.02f)) {
            val tile = dark(name)
            val seen = tile.share { light(it) > 0.55f }
            assertTrue("$name: widać $seen", seen >= least)
            assertTrue("$name: kafelek jest ciemny", light(corner(tile)) < 0.25f)
        }
    }

    @Test fun brandColoursSurvive() {
        fun near(px: Int, r: Int, g: Int, b: Int) =
            maxOf(kotlin.math.abs(Color.red(px) - r), kotlin.math.abs(Color.green(px) - g), kotlin.math.abs(Color.blue(px) - b)) < 45
        assertTrue("czerwona kropka", dark("bank").share { near(it, 227, 0, 27) } > 0.01f)
        assertTrue("pomarańczowa kropka", dark("usmiech").share { near(it, 255, 153, 0) } > 0.002f)
        assertTrue("czerwona litera", dark("czerwona litera").share { near(it, 235, 10, 20) || near(it, 185, 10, 20) } > 0.10f)
        assertTrue("niebieski w przeglądarce", dark("przegladarka").share { near(it, 72, 145, 255) } > 0.01f)
    }

    @Test fun clockKeepsItsFace() {
        assertTrue("niebieska tarcza", dark("zegar").share { Color.blue(it) > 200 && Color.red(it) < 120 } > 0.15f)
        val (mark, isMono, _) = glass("zegar")
        assertTrue(isMono)
        assertTrue("tarcza na szkle", mark.share { Color.alpha(it) > 100 } > 0.20f)
    }

    @Test fun platesDoNotStickOutOfGlass() {
        for ((name, _) in SampleIcons.all) {
            val (mark, isMono, isMask) = glass(name)
            assertTrue("$name: znak na szkle", isMono && isMask)
            assertTrue("$name: bez kwadratu w rogu", Color.alpha(corner(mark)) < 60)
            val solid = mark.share { Color.alpha(it) > 100 }
            assertTrue("$name: znak ma $solid", solid in 0.01f..0.60f)
            assertEquals("$name: sama maska", 0f, mark.share { Color.alpha(it) > 0 && Color.red(it) < 250 }, 0f)
        }
    }

    @Test fun mainToneIsFullAndDetailsRemain() {
        for (name in listOf("usmiech", "ciemne litery", "bank", "czerwona litera", "bialy znak")) {
            val mark = glass(name).first
            val full = mark.share { Color.alpha(it) > 215 } / mark.share { Color.alpha(it) > 60 }
            assertTrue("$name: pełny znak $full", full > 0.70f)
        }
        // Napis na owalu i wskazówki na tarczy muszą różnić się od tła.
        for (name in listOf("granat na zoltym", "zegar")) {
            val mark = glass(name).first
            assertTrue(name, mark.share { Color.alpha(it) in 90..200 } > 0.01f && mark.share { Color.alpha(it) > 215 } > 0.01f)
        }
    }

    private companion object {
        const val SIZE = 192
    }
}
