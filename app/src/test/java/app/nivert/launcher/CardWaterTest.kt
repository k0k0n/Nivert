package app.nivert.launcher

import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.math.abs

class CardWaterTest {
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
        repeat(300) { assertTrue(water.step(1 / 60f, flow = 0.62f, place = 0.3f)) }
        assertEquals(0.62f, water.swell, 0.02f)
        var frames = 0
        while (water.step(1 / 60f, flow = 0f, place = 0.3f)) frames++
        assertTrue("uspokaja się w $frames klatek", frames in 60..360)
        val still = water.time
        water.step(1 / 60f, flow = 0f, place = 0.3f)
        assertEquals(still, water.time, 0.001f)
        // Ruszenie wodą na pauzie znów robi fale.
        assertTrue(water.step(1 / 60f, flow = 0f, place = 0.6f))
    }

    @Test
    fun dropStaysInsideRoundedCorners() {
        for (y in 9..218) {
            val side = Waves.side(y.toFloat(), 227f, 26f)
            assertTrue(side in 10f..37f)
        }
        assertEquals(10f, Waves.side(110f, 227f, 26f), 0f)
    }

    /** Podczas przesuwania stron karta zgłasza ten sam obiekt z nowym miejscem. Krople jechały wtedy ze starym kawałkiem tapety. */
    @Test
    fun movedCardIsDrawnAgain() {
        val at = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(LayoutCoordinates::class.java)) { _, m, _ ->
            if (m.name == "isAttached") false else null
        } as LayoutCoordinates
        val card = CardOnScreen()
        var draws = 0
        val drawing = derivedStateOf { card.read(); ++draws }
        card.moved(at)
        assertEquals(1, drawing.value)
        assertEquals("stoi, więc bez rysowania", 1, drawing.value)
        card.moved(at)
        assertEquals(2, drawing.value)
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
    fun timerGlassEmptiesToTheLastDrop() {
        assertTrue("pusta, pod dolnym brzegiem", Waves.level(0f, 227f, dry = true) > 227f + 8f)
        assertEquals(Waves.level(1f, 227f), Waves.level(1f, 227f, dry = true), 0.01f)
        val five = TimerState(totalSeconds = 300, remainingSeconds = 300)
        val poured = TimerLevel.of(5f)
        assertEquals(poured, TimerLevel.of(five, 300_000, 0), 0f)
        assertEquals("w połowie czasu zostaje połowa wody", poured / 2f, TimerLevel.of(five, 150_000, 0), 0.001f)
        assertEquals("godzina to pełna szklanka", 1f, TimerLevel.of(TimerState(totalSeconds = 3600, remainingSeconds = 3600), 3_600_000, 0), 0f)
        assertEquals("pomodoro zaczyna od pełnej", 1f, TimerLevel.of(TimerState(TimerMode.POMODORO, 1500, 1500), 1_500_000, 0), 0f)
        assertEquals(0f, TimerLevel.of(five, -40, 0), 0f)
        assertEquals("po końcu pusta", 0f, TimerLevel.of(five.copy(isFinished = true), 300_000, 0), 0f)
    }

    @Test
    fun stopwatchFillsTheGlassEveryMinute() {
        val watch = TimerState(mode = TimerMode.STOPWATCH, totalSeconds = 60)
        assertEquals(0f, TimerLevel.of(watch, 0, 0), 0f)
        assertEquals(0.5f, TimerLevel.of(watch, 0, 30_000), 0.001f)
        assertEquals(0.25f, TimerLevel.of(watch, 0, 75_000), 0.001f)
    }

    @Test
    fun timeTexts() {
        assertEquals("0:05", MusicTime.text(5_400))
        assertEquals("3:45", MusicTime.text(225_000))
        assertEquals("1:02:03", MusicTime.text(3_723_000))
    }
}
