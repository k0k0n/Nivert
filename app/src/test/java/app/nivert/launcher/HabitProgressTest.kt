package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HabitProgressTest {
    private val today = LocalDate.of(2026, 12, 21)
    private val yesterday = today.minusDays(1)
    private val water = HabitItem(id = "w", title = "Woda", target = 8, step = 1, unit = "szkl.")

    private fun HabitItem.tapTimes(n: Int, day: LocalDate = today): HabitItem =
        (1..n).fold(this) { h, _ -> HabitProgress.tap(h, day) }

    @Test
    fun tapAddsOneGlassAtATime() {
        val h = water.tapTimes(3)
        assertEquals(3, HabitProgress.progressToday(h, today))
        assertFalse(HabitProgress.isDoneToday(h, today))
        assertEquals("3/8 szkl.", HabitProgress.progressLabel(h, today))
        assertEquals(0, h.streak)
    }

    @Test
    fun reachingTargetCompletesAndStopsCounting() {
        val h = water.tapTimes(10)
        assertEquals(8, HabitProgress.progressToday(h, today))
        assertTrue(HabitProgress.isDoneToday(h, today))
        assertEquals(today.toString(), h.lastCompletedDate)
        assertEquals(1, h.streak)
    }

    @Test
    fun stepIsCappedAtTarget() {
        val reading = HabitItem(id = "r", title = "Czytanie", target = 20, step = 15, unit = "str.")
        val h = reading.tapTimes(2)
        assertEquals(20, HabitProgress.progressToday(h, today))
        assertTrue(HabitProgress.isDoneToday(h, today))
    }

    @Test
    fun progressResetsNextDay() {
        val h = water.tapTimes(5, yesterday)
        assertEquals(0, HabitProgress.progressToday(h, today))
        assertEquals(1, HabitProgress.progressToday(HabitProgress.tap(h, today), today))
    }

    @Test
    fun streakContinuesFromYesterday() {
        val doneYesterday = water.copy(streak = 4, lastCompletedDate = yesterday.toString())
        val h = doneYesterday.tapTimes(8)
        assertEquals(5, h.streak)
    }

    @Test
    fun decrementBelowTargetUndoesCompletionAndRedoKeepsStreak() {
        val doneYesterday = water.copy(streak = 4, lastCompletedDate = yesterday.toString())
        val done = doneYesterday.tapTimes(8)
        val undone = HabitProgress.decrement(done, today)
        assertEquals(7, HabitProgress.progressToday(undone, today))
        assertFalse(HabitProgress.isDoneToday(undone, today))
        assertEquals(4, undone.streak)
        // Ponowne dobicie do celu kontynuuje serię, a nie zaczyna od 1.
        assertEquals(5, HabitProgress.tap(undone, today).streak)
    }

    @Test
    fun decrementAtZeroDoesNothing() {
        assertEquals(water, HabitProgress.decrement(water, today))
    }

    @Test
    fun singleCheckHabitTogglesLikeBefore() {
        val h = HabitItem(id = "s", title = "Bez cukru", streak = 2, lastCompletedDate = yesterday.toString())
        val on = HabitProgress.tap(h, today)
        assertTrue(HabitProgress.isDoneToday(on, today))
        assertEquals(3, on.streak)
        assertEquals("", HabitProgress.progressLabel(on, today))
        val off = HabitProgress.tap(on, today)
        assertFalse(HabitProgress.isDoneToday(off, today))
        assertEquals(2, off.streak)
        assertEquals(3, HabitProgress.tap(off, today).streak)
    }

    @Test
    fun legacyCompletedTodayCountsAsFullProgress() {
        val legacy = water.copy(lastCompletedDate = today.toString(), streak = 1)
        assertEquals(8, HabitProgress.progressToday(legacy, today))
        assertTrue(HabitProgress.isDoneToday(legacy, today))
    }

    @Test
    fun visibleStreakExpiresAfterMissedDay() {
        val h = water.copy(streak = 7, lastCompletedDate = today.minusDays(2).toString())
        assertEquals(0, HabitProgress.visibleStreak(h, today))
        assertEquals(7, HabitProgress.visibleStreak(h.copy(lastCompletedDate = yesterday.toString()), today))
    }

    @Test
    fun sanitizeClampsValues() {
        val h = HabitProgress.sanitize(water.copy(target = 0, step = 50, progress = -3, unit = "  bardzo długa jednostka "))
        assertEquals(1, h.target)
        assertEquals(1, h.step)
        assertEquals(0, h.progress)
        assertEquals(HabitProgress.MAX_UNIT_LENGTH, h.unit.length)
    }
}
