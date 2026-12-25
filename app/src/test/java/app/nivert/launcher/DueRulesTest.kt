package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DueRulesTest {
    private val day = LocalDate.of(2027, 1, 5)
    private fun at(hour: Int, minute: Int): LocalDateTime = day.atTime(hour, minute)

    @Test fun startsAtTheNextFullHourTodayAndInTheMorningLater() {
        assertEquals(11 * 60, DueRules.firstMinute(day, at(10, 5)))
        assertEquals(9 * 60, DueRules.firstMinute(day.plusDays(1), at(10, 5)))
        assertEquals(23 * 60 + 35, DueRules.firstMinute(day, at(23, 30)))
        assertEquals(23 * 60 + 55, DueRules.firstMinute(day, at(23, 58)))
    }

    @Test fun newDayKeepsTheTimeUnlessItHasPassed() {
        val evening = TaskDue(day.plusDays(1), 18 * 60)
        assertEquals(TaskDue(day, 18 * 60), DueRules.onDay(evening, day, at(10, 5)))
        assertEquals(TaskDue(day, 20 * 60), DueRules.onDay(evening, day, at(19, 5)))
        assertEquals(TaskDue(day), DueRules.onDay(TaskDue(day.plusDays(1)), day, at(10, 5)))
    }
}
