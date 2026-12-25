package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoTurnTest {
    private val EVERY = 45_000L

    @Test fun pacesReadNaturally() {
        assertEquals(listOf("5 s", "45 s", "60 s", "1 min 30 s", "5 min", "60 min"), listOf(5, 45, 60, 90, 300, 3_600).map(PhotoPace::text))
        for (s in PhotoPace.STEPS) assertEquals(s, PhotoPace.STEPS[PhotoPace.step(s)])
        assertEquals("krótki odstęp działa od razu", 5_000L, PhotoTurn(0L).untilNext(0L, 5_000L))
    }

    @Test fun timeUnderOtherAppsCounts() {
        val t = PhotoTurn(since = 1_000L)
        assertEquals(EVERY, t.untilNext(1_000L, EVERY))
        assertEquals(EVERY - 30_000L, t.untilNext(31_000L, EVERY))
        // Powrót po godzinie: zmiana zaraz, a nie po kolejnych 45 sekundach.
        assertEquals(PhotoTurn.SETTLE_MS, t.untilNext(3_600_000L, EVERY))
        t.changed("b", 3_601_200L)
        assertEquals(EVERY, t.untilNext(3_601_200L, EVERY))
    }

    @Test fun framePhotoSurvivesNewList() {
        val t = PhotoTurn(0L)
        assertEquals(0, t.indexIn(listOf("a", "b")))
        t.changed("b", 5L)
        assertEquals(1, t.indexIn(listOf("a", "b")))
        assertEquals("usunięte zdjęcie: od początku", 0, t.indexIn(listOf("a", "c")))
    }
}
