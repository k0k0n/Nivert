package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourTest {
    private val start = TourView(apps = setOf("a"), widgets = setOf("w"), spots = mapOf("a" to Triple(0, 0, 0), "w" to Triple(0, 0, 1)))

    @Test
    fun onlyTheRealThingCounts() {
        fun done(step: TourStep, now: TourView) = TourRules.isDone(step, start, now)
        // Usunięcie ikony to nie dodanie, a nowy element to nie przesunięcie.
        assertFalse(done(TourStep.ADD_APP, start.copy(apps = emptySet())))
        assertTrue(done(TourStep.ADD_APP, start.copy(apps = setOf("a", "b"))))
        assertFalse(done(TourStep.MOVE, start.copy(spots = start.spots + ("b" to Triple(0, 3, 3)))))
        assertFalse(done(TourStep.MOVE, start.copy(spots = start.spots - "a")))
        assertTrue(done(TourStep.MOVE, start.copy(spots = start.spots + ("a" to Triple(0, 1, 0)))))
        assertTrue(done(TourStep.REMOVE, start.copy(apps = emptySet())))
        // Wszystko już jest na pulpicie: nie ma czego dodać, więc ćwiczenie nie może zatrzymać nauki.
        assertTrue(TourRules.isDone(TourStep.ADD_APP, start.copy(canAdd = false), start.copy(canAdd = false)))
    }

    @Test
    fun lostPersonIsLedBack() {
        fun move(step: TourStep, now: TourView) = TourRules.hint(step, now).move
        assertEquals(TourMove.LEFT, move(TourStep.ADD_APP, start))
        assertEquals(TourMove.RIGHT, move(TourStep.EDIT, start.copy(place = TourPlace.LIBRARY)))
        assertEquals(TourMove.LEFT, move(TourStep.SEARCH, start.copy(place = TourPlace.OTHER)))
        // Edycja zamknięta przed czasem: najpierw trzeba ją otworzyć.
        assertEquals(R.string.tour_edit_text, TourRules.hint(TourStep.WIDGET, start).text)
        assertEquals(R.string.tour_widget_text, TourRules.hint(TourStep.WIDGET, start.copy(editing = true)).text)
    }

    @Test
    fun endHasNoNumberAndNothingAfter() {
        assertEquals(1 to 9, TourRules.number(TourStep.REMOVE))
        assertEquals(9 to 9, TourRules.number(TourStep.SEARCH))
        assertNull(TourRules.number(TourStep.END))
        assertNull(TourRules.next(TourStep.END))
    }
}
