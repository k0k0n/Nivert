package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class StepCounterMathTest {
    private val day = "2026-12-20"

    @Test
    fun firstReadingStartsAtZero() {
        val s = StepCounterMath.next(null, day, totalSinceBoot = 5_000)
        assertEquals(0, s.stepsToday)
    }

    @Test
    fun countsStepsSinceBaseline() {
        val s0 = StepCounterMath.next(null, day, 5_000)
        val s1 = StepCounterMath.next(s0, day, 6_200)
        assertEquals(1_200, s1.stepsToday)
    }

    @Test
    fun rebootKeepsTodaysSteps() {
        val before = StepCounterMath.next(StepCounterMath.next(null, day, 5_000), day, 8_000) // 3000 kroków
        val afterReboot = StepCounterMath.next(before, day, totalSinceBoot = 40)
        assertEquals(3_040, afterReboot.stepsToday)
        val later = StepCounterMath.next(afterReboot, day, 140)
        assertEquals(3_140, later.stepsToday)
    }

    @Test
    fun secondRebootSameDayStillKeepsSteps() {
        var s = StepCounterMath.next(null, day, 1_000)
        s = StepCounterMath.next(s, day, 2_000) // 1000
        s = StepCounterMath.next(s, day, 100) // restart → 1100
        s = StepCounterMath.next(s, day, 10) // kolejny restart → 1110
        assertEquals(1_110, s.stepsToday)
    }

    @Test
    fun newDayResetsCounter() {
        val yesterday = StepCounterMath.next(StepCounterMath.next(null, "2026-12-19", 1_000), "2026-12-19", 9_000)
        val today = StepCounterMath.next(yesterday, day, 9_050)
        assertEquals(0, today.stepsToday)
        assertEquals(50, StepCounterMath.next(today, day, 9_100).stepsToday)
    }
}
