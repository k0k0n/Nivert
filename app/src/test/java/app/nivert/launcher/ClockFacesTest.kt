package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pl")
class ClockFacesTest {
    private fun say(hour: Int, minute: Int) = ClockWords.of(hour * 60 + minute).joinToString(" ")

    @Test fun timeIsSaidLikePeopleSayIt() {
        assertEquals("Siódma", say(7, 0))
        assertEquals("Siódma", say(6, 58))
        assertEquals("Pięć po siódmej", say(19, 5))
        assertEquals("Kwadrans po dwunastej", say(12, 16))
        assertEquals("Za pięć wpół do ósmej", say(7, 25))
        assertEquals("Wpół do ósmej", say(19, 31))
        assertEquals("Pięć po wpół do pierwszej", say(12, 35))
        assertEquals("Za kwadrans siódma", say(18, 47))
        assertEquals("Za dziesięć siódma", say(18, 48))
        assertEquals("Za pięć dwunasta", say(23, 55))
        assertEquals("Północ", say(23, 59))
        assertEquals("Północ", say(0, 2))
        assertEquals("Południe", say(11, 58))
    }

    @Test @Config(qualifiers = "en") fun timeInEnglish() {
        assertEquals("Seven o’clock", say(7, 0))
        assertEquals("Quarter to seven", say(18, 45))
        assertEquals("Half past twelve", say(12, 30))
        assertEquals("Twenty-five to one", say(12, 35))
        assertEquals("Midnight", say(0, 0))
    }

    @Test fun everyMinuteHasAtMostTwoLines() {
        for (m in 0 until 1440) ClockWords.of(m).let { assertTrue("$m: $it", it.size in 1..2 && it.all(String::isNotBlank) && it.none { l -> '%' in l || '|' in l }) }
    }

    private val now = 1_800_000_030_000L
    private fun event(id: Long, title: String, from: Int, to: Int, allDay: Boolean = false) = CalendarEventItem(id, title, "", true, allDay, now + from * 60_000L, now + to * 60_000L)
    private fun marks(vararg events: CalendarEventItem, alarm: Int? = null, minute: Int = 23 * 60) =
        ClockTape.marks(now, minute, events.toList(), SunTimes(464, 932), alarm?.let { now + it * 60_000L }, "Wschód", "Zachód", "Budzik")

    @Test fun marksCrossMidnight() {
        val all = marks(event(1, "Kino", 90, 200), event(2, "Święto", -600, 800, allDay = true), alarm = 480)
        assertEquals(listOf(90), all.filter { it.kind == TapeKind.EVENT }.map { it.away })
        assertEquals(480, all.single { it.kind == TapeKind.ALARM }.away)
        assertEquals("jutrzejszy wschód", 464 + 60, all.first { it.kind == TapeKind.SUNRISE && it.away > 0 }.away)
    }

    @Test fun lineBelowSpeaksOfWhatComesNext() {
        assertEquals("trwa", "Praca", ClockTape.next(marks(event(1, "Praca", -30, 60), event(2, "Kino", 90, 200)))!!.title)
        assertEquals("Kino", ClockTape.next(marks(event(1, "Praca", -90, 0), event(2, "Kino", 90, 200)))!!.title)
        assertEquals("za dwa dni to za daleko", "Wschód", ClockTape.next(marks(event(1, "Lot", 3_000, 3_100)))!!.title)
        assertNull(ClockTape.next(emptyList()))
    }

    @Test fun chosenFaceIsSaved() {
        for (face in ClockFace.entries) {
            val state = LauncherState(emptyList(), emptyList(), 1, settings = LauncherSettings(clockFace = face))
            assertEquals(face, LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(state))!!.settings.clockFace)
        }
    }
}
