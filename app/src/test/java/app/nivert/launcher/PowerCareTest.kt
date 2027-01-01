package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerCareTest {
    @Test
    fun handTremorDoesNotWakeTiltButRealMoveDoes() {
        assertFalse(TiltRest.shouldWake(0.02f, -0.02f, 0f, 0f))
        assertTrue(TiltRest.shouldWake(0.10f, 0f, 0f, 0f))
        // Po ruchu efekt dochodzi do celu i zasypia, a samo drżenie wokół celu go nie budzi.
        assertTrue(TiltRest.isSettled(0.10f, 0f, 0.098f, 0f))
        assertFalse(TiltRest.shouldWake(0.12f, 0f, 0.098f, 0f))
    }

    @Test
    fun secondsTickOncePerSecond() {
        assertEquals(1000L, LiveTicks.untilNextSecond(0L))
        assertEquals(1L, LiveTicks.untilNextSecond(1999L))
        assertEquals(1000L, LiveTicks.untilNextSecond(2000L))
        assertEquals(1000L, LiveTicks.untilNextSecond(-5L))
    }

    @Test
    fun equalizerBarsStayInRangeAndMove() {
        val values = (0..200).map { LiveTicks.bar(it * 66f, 420f, 0.43f) }
        assertTrue(values.all { it in 0f..1f })
        assertTrue(values.max() - values.min() > 0.8f)
    }

    @Test
    fun lightMovesOnlyAsOftenAsItCanBeSeen() {
        assertEquals("krótki utwór", 125L, LiveTicks.lightStep(60_000f, 500L))
        assertEquals("zwykły utwór", 152L, LiveTicks.lightStep(214_000f, 500L))
        assertEquals("podcast, ale napis z czasem idzie co sekundę", 500L, LiveTicks.lightStep(3_600_000f, 500L))
        assertEquals("korektory mają wspólny czas", LiveTicks.equalizerAt(66L), LiveTicks.equalizerAt(66L + 5_712_000L), 0f)
    }
}
