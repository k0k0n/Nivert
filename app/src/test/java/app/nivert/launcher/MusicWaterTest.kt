package app.nivert.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MusicWaterTest {
    @Test
    fun waterRisesWithTheTrack() {
        val levels = (0..100).map { Waves.level(it / 100f, 227f) }
        levels.zipWithNext { a, b -> assertTrue(b < a) }
        assertTrue("na dnie od razu trochę wody", levels.first() in 205f..222f)
        assertTrue("na końcu pełna", levels.last() in 4f..14f)
    }

    @Test
    fun fingerMovesTheLevelByTheSameDistance() {
        val from = 0.35f
        val to = from + Waves.seek(60f, 227f)
        assertEquals(60f, Waves.level(from, 227f) - Waves.level(to, 227f), 0.01f)
    }

    @Test
    fun wavesAreUnevenAndNeverTear() {
        for (t in 0..40) {
            val h = (0..700).map { Waves.height(it / 2f, t * 0.7f, 0f) }
            assertTrue(h.all { it in -0.40f..0.60f })
            h.zipWithNext { a, b -> assertTrue("skok ${abs(b - a)}", abs(b - a) < 0.06f) }
            assertTrue("widać fale", h.max() - h.min() > 0.25f)
        }
    }

    @Test
    fun waterCalmsDownAndStopsDrawing() {
        val water = WaterMotion()
        repeat(300) { assertTrue(water.step(1 / 60f, playing = true, place = 0.3f)) }
        assertEquals(WaterMotion.PLAYING, water.swell, 0.02f)
        var frames = 0
        while (water.step(1 / 60f, playing = false, place = 0.3f)) frames++
        assertTrue("uspokaja się w $frames klatek", frames in 60..360)
        val still = water.time
        water.step(1 / 60f, playing = false, place = 0.3f)
        assertEquals(still, water.time, 0.001f)
        // Ruszenie wodą na pauzie znów robi fale.
        assertTrue(water.step(1 / 60f, playing = false, place = 0.6f))
    }

    @Test
    fun dropStaysInsideRoundedCorners() {
        for (y in 9..218) {
            val side = Waves.side(y.toFloat(), 227f, 26f)
            assertTrue(side in 10f..37f)
        }
        assertEquals(10f, Waves.side(110f, 227f, 26f), 0f)
    }

    @Test
    fun coverColourKeepsTextReadable() {
        for (c in listOf(Color.White, Color.Gray, Color.Black, Color(0xFFFF9B57), Color.Yellow, Color(0xFF23407A))) {
            assertTrue(Waves.tint(c, darkInk = false).luminance() < 0.30f)
            assertTrue(Waves.tint(c, darkInk = true).luminance() > 0.35f)
        }
    }

    @Test
    fun scrubbingShowsThePlaceUnderTheFinger() {
        val place = MusicPlace().apply { fraction = 0.2f }
        assertFalse(place.isHeld)
        place.scrub = 1.2f
        assertEquals(1f, place.shown)
        assertTrue(place.isHeld)
    }

    @Test
    fun timeTexts() {
        assertEquals("0:05", MusicTime.text(5_400))
        assertEquals("3:45", MusicTime.text(225_000))
        assertEquals("1:02:03", MusicTime.text(3_723_000))
    }
}
