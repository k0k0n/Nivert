package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterRulesTest {
    @Test
    fun startsCountHeadersAndApps() {
        assertEquals(listOf(0, 4, 6), LetterRules.starts(listOf(3, 1, 5)))
        assertEquals(emptyList<Int>(), LetterRules.starts(emptyList()))
    }

    @Test
    fun fingerOutsideRailStaysOnLastLetter() {
        assertEquals(0, LetterRules.letterAt(-40f, 10f, 5))
        assertEquals(2, LetterRules.letterAt(25f, 10f, 5))
        assertEquals(4, LetterRules.letterAt(900f, 10f, 5))
        assertEquals(0, LetterRules.letterAt(10f, 0f, 5))
    }

    @Test
    fun tightRailSkipsLabelsNotLetters() {
        assertEquals(1, LetterRules.labelStep(16f, 11f))
        assertEquals(2, LetterRules.labelStep(8f, 11f))
        assertEquals(16f, LetterRules.slot(1000f, 10, 16f), 0f)
        assertEquals(10f, LetterRules.slot(250f, 25, 16f), 0f)
    }

    @Test
    fun currentLetterFollowsList() {
        val starts = listOf(0, 4, 6)
        assertEquals(0, LetterRules.current(starts, 3))
        assertEquals(1, LetterRules.current(starts, 5))
        assertEquals(2, LetterRules.current(starts, 60))
    }

    @Test
    fun polishLettersKeepTheirPlace() {
        val groups = listOf("#", "Z", "Ł", "M", "L", "Ś", "S", "A", "Ż").associateWith { listOf(it) }
        assertEquals(listOf("A", "L", "Ł", "M", "S", "Ś", "Z", "Ż", "#"), LetterRules.sorted(groups).map { it.first })
    }

    @Test
    fun glassSeenFromScaledIcon() {
        val glass = Rect(100f, 0f, 300f, 50f)
        val size = Size(100f, 100f)
        assertEquals(Rect(80f, -30f, 280f, 20f), glassFromIcon(glass, Offset(10f, 20f), Offset(10f, 10f), 1f, size))
        // Ikona o środku w (150, 60) i skali 0,5: brzeg szkła 50 px od środka to 100 px w jej własnych punktach.
        assertEquals(Rect(-50f, -70f, 350f, 30f), glassFromIcon(glass, Offset(100f, 10f), Offset.Zero, 0.5f, size))
    }

    @Test
    fun trashTextReadableOverWhiteIcon() {
        val back = TRASH_GLASS_RED.compositeOver(Color.White)
        assertTrue(1.05f / (back.luminance() + 0.05f) >= 4.5f)
    }
}
