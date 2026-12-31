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

class CardLightTest {
    private fun light(corner: Float = 26f, place: () -> Float) = CardLight(corner, { Glow.edge(place(), 0f, it) }, { 1f }, { 1f })

    @Test
    fun lightGoesWithTheTrack() {
        assertEquals(0f, light { 0f }.edge(361f), 0f)
        assertEquals(180.5f, light { 0.5f }.edge(361f), 0.01f)
        assertEquals("nie wychodzi za kartę", 361f, light { 1.3f }.edge(361f), 0f)
    }

    @Test
    fun fingerMovesTheEdgeByTheSameDistance() {
        val from = 0.35f
        val to = from + Glow.seek(60f, 0f, 361f)
        assertEquals(60f, light { to }.edge(361f) - light { from }.edge(361f), 0.01f)
    }

    @Test
    fun lightComesOutFromBehindTheCover() {
        assertEquals(230f, Glow.edge(0f, 230f, 361f), 0f)
        assertEquals(361f, Glow.edge(1f, 230f, 361f), 0f)
        val to = 0.2f + Glow.seek(50f, 230f, 361f)
        assertEquals(50f, Glow.edge(to, 230f, 361f) - Glow.edge(0.2f, 230f, 361f), 0.01f)
    }

    @Test
    fun edgeFadesAtTheSides() {
        assertEquals(0f, Glow.atSides(0f, 361f), 0f)
        assertEquals(1f, Glow.atSides(180f, 361f), 0f)
        assertEquals(0f, Glow.atSides(361f, 361f), 0f)
    }

    @Test
    fun knobStaysInsideRoundedCorners() {
        for (i in 0..100) {
            val at = light { i / 100f }.knob(227f, 110f)
            // Cała gałka mieści się w szkle, także w rogu o promieniu 26.
            val dx = (26f - minOf(at.x, 227f - at.x)).coerceAtLeast(0f)
            val dy = (26f - (110f - at.y)).coerceAtLeast(0f)
            assertTrue("$i: $at", dx * dx + dy * dy <= 21.6f * 21.6f)
        }
        assertEquals(113.5f, light { 0.5f }.knob(227f, 110f).x, 0.01f)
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
            assertTrue(Glow.tint(c, darkInk = false).luminance() < 0.30f)
            assertTrue(Glow.tint(c, darkInk = true).luminance() > 0.35f)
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
    fun timerLightGoesOut() {
        val five = TimerState(totalSeconds = 300, remainingSeconds = 300)
        val full5 = TimerLevel.of(5f)
        assertEquals(full5, TimerLevel.of(five, 300_000, 0), 0f)
        assertEquals("w połowie czasu zostaje połowa światła", full5 / 2f, TimerLevel.of(five, 150_000, 0), 0.001f)
        assertEquals("godzina to cała karta", 1f, TimerLevel.of(TimerState(totalSeconds = 3600, remainingSeconds = 3600), 3_600_000, 0), 0f)
        assertEquals("pomodoro zaczyna od całej", 1f, TimerLevel.of(TimerState(TimerMode.POMODORO, 1500, 1500), 1_500_000, 0), 0f)
        assertEquals(0f, TimerLevel.of(five, -40, 0), 0f)
        assertEquals("po końcu gaśnie", 0f, TimerLevel.of(five.copy(isFinished = true), 300_000, 0), 0f)
    }

    @Test
    fun stopwatchFillsTheCardEveryMinute() {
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
