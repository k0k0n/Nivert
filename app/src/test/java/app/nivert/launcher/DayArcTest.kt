package app.nivert.launcher

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayArcTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 6, 21)
    private val winter = SunTimes(7 * 60 + 43, 15 * 60 + 27)
    private val summer = SunTimes(4 * 60 + 14, 21 * 60 + 1)

    @Test
    fun lineCrossesTheHorizonExactlyAtSunriseAndSunset() {
        for (sun in listOf(winter, summer, SunTimes(360, 1080))) {
            val arc = DayArc(sun)
            assertEquals(0f, arc.height(sun.rise.toFloat()), 0.001f)
            assertEquals(0f, arc.height(sun.set.toFloat()), 0.001f)
            assertTrue(arc.height(sun.rise + 30f) > 0f && arc.height(sun.rise - 30f) < 0f)
            assertTrue(arc.height(sun.set - 30f) > 0f && arc.height(sun.set + 30f) < 0f)
        }
    }

    @Test
    fun lineAlwaysFillsTheWholeHeightWithoutJumps() {
        for (arc in listOf(DayArc(winter), DayArc(summer), DayArc(null), DayArc(null, alwaysDay = true), DayArc(null, alwaysDay = false))) {
            val all = (0..DAY_MINUTES).map { arc.height(it.toFloat()) }
            assertTrue(all.max() <= arc.above + 0.001f && all.min() >= arc.above - 1.001f)
            assertTrue(all.zipWithNext().all { (a, b) -> abs(a - b) < 0.012f })
        }
        assertTrue(DayArc(summer).above > DayArc(winter).above)
        assertTrue((0..DAY_MINUTES).all { DayArc(null, alwaysDay = true).height(it.toFloat()) >= -0.001f })
        assertTrue((0..DAY_MINUTES).all { DayArc(null, alwaysDay = false).height(it.toFloat()) <= 0.001f })
    }

    @Test
    fun nightComesGraduallyAroundSunset() {
        val arc = DayArc(winter)
        assertEquals(0f, arc.night(12 * 60f), 0f)
        assertEquals(1f, arc.night(22 * 60f), 0f)
        assertEquals(0.5f, arc.night(winter.set.toFloat()), 0.01f)
    }

    @Test
    fun fingerAndTimeAgree() {
        val place = ArcPlace(DayArc(winter), wide = 340f, high = 180f)
        for (m in listOf(0f, 333f, 720f, 1200f)) assertEquals(m, place.minute(place.x(m)), 0.01f)
        assertEquals(0f, place.minute(-50f), 0f)
        assertEquals(DAY_MINUTES - 1f, place.minute(900f), 0f)
        assertTrue((0 until DAY_MINUTES).all { place.y(it.toFloat()) in ArcPlace.HEAD - 0.1f..180f })
    }

    private fun event(title: String, from: String, to: String, allDay: Boolean = false): CalendarEventItem {
        fun ms(at: String) = java.time.LocalDateTime.parse(at).atZone(warsaw).toInstant().toEpochMilli()
        return CalendarEventItem(1L, title, "", isToday = true, isAllDay = allDay, startMs = ms(from), endMs = ms(to))
    }

    @Test
    fun onlyTodaysPartOfEachEventIsOnTheArc() {
        val events = listOf(
            event("Kino", "2026-06-21T20:00", "2026-06-21T22:15"),
            event("Nocna zmiana", "2026-06-20T22:00", "2026-06-21T06:00"),
            event("Podróż", "2026-06-21T23:00", "2026-06-22T07:00"),
            event("Wczoraj", "2026-06-20T10:00", "2026-06-20T11:00"),
            event("Do północy", "2026-06-20T20:00", "2026-06-21T00:00"),
            event("Jutro", "2026-06-22T10:00", "2026-06-22T11:00"),
            event("Urodziny", "2026-06-21T02:00", "2026-06-22T02:00", allDay = true)
        )
        assertEquals(
            listOf(ArcEvent("Nocna zmiana", 0, 360), ArcEvent("Kino", 1200, 1335), ArcEvent("Podróż", 1380, 1440)),
            DayPlan.onArc(events, today, warsaw)
        )
    }

    @Test
    fun nextEventIsTheRunningOneAndThenTheClosest() {
        val work = ArcEvent("Praca", 480, 960)
        val call = ArcEvent("Telefon", 600, 630)
        val gym = ArcEvent("Trening", 1080, 1140)
        val day = listOf(work, call, gym)
        assertEquals(ArcNext(work, running = false, left = 30), DayPlan.next(day, 450))
        assertEquals(ArcNext(call, running = true, left = 20), DayPlan.next(day, 610))
        assertEquals(ArcNext(work, running = true, left = 330), DayPlan.next(day, 630))
        assertEquals(ArcNext(gym, running = false, left = 120), DayPlan.next(day, 960))
        assertNull(DayPlan.next(day, 1140))
    }

    @Test
    fun shortEventsAreEasyToHitWithAFinger() {
        val pill = ArcEvent("Lek", 600, 600)
        val long = ArcEvent("Kurs", 700, 800)
        assertEquals(pill, DayPlan.under(listOf(pill, long), 610))
        assertNull(DayPlan.under(listOf(pill, long), 620))
        assertEquals(long, DayPlan.under(listOf(pill, long), 799))
        assertNull(DayPlan.under(listOf(pill, long), 805))
        assertEquals(615, DayPlan.snapped(613.4f))
        assertEquals(DAY_MINUTES - 1, DayPlan.snapped(DAY_MINUTES.toFloat()))
    }

    @Test
    fun rainHasOneDropPerTwoHours() {
        assertEquals(listOf(8, 10, 15), DayPlan.rain { if (it in 8..11 || it == 15) 70 else 20 })
        assertEquals(emptyList<Int>(), DayPlan.rain { null })
    }

    private fun weather(offsetHours: Int, since: LocalDate = today, sun: SunTimes? = summer, light: (Int) -> Boolean = { it in 5..20 }) = WeatherData(
        "Miasto", 20.0, 10.0, 25.0, 1, 5, 50, emptyList(),
        hours = (0 until 120).map { HourPoint(it / 24, it % 24, it.toDouble(), 1, 0, 5, light(it % 24)) },
        sun = sun, firstDay = since, offsetS = offsetHours * 3600
    )

    @Test
    fun forecastFollowsThePhoneClockAlsoForACityInAnotherZone() {
        val phone = ZoneOffset.ofHours(2)
        assertEquals(14, weather(2).at(today, 14 * 60, phone)?.hour)
        assertEquals(15, weather(2).at(today, 14 * 60 + 40, phone)?.hour)
        // W Tokio jest siedem godzin później: 20:00 w telefonie to tam trzecia następnego dnia.
        weather(9).at(today, 20 * 60, phone).let { assertEquals(1 to 3, it?.day to it?.hour) }
        // Prognoza pobrana wczoraj nadal wie, która godzina jest dzisiaj.
        weather(2, since = today.minusDays(1)).at(today, 8 * 60, phone).let { assertEquals(1 to 8, it?.day to it?.hour) }
        assertNull(weather(2, since = today.minusDays(9)).at(today, 8 * 60, phone))
        assertEquals(0f, weather(9).dayArc(today, phone).height(summer.rise - 7 * 60f), 0.001f)
    }

    @Test
    fun polarDayAndNightHaveNoSunrise() {
        val phone = ZoneOffset.ofHours(2)
        assertTrue(weather(2, sun = null, light = { true }).dayArc(today, phone).height(0f) >= 0f)
        assertTrue(weather(2, sun = null, light = { false }).dayArc(today, phone).height(720f) <= 0f)
        assertEquals(summer, sunTimes("2026-06-21T04:14", "2026-06-21T21:01"))
        assertNull(sunTimes("2026-06-21T00:00", "2026-06-22T00:00"))
        assertNull(sunTimes("2026-12-21T00:00", "2026-12-21T00:00"))
        assertNull(sunTimes(null, "x"))
        // Na północy słońce potrafi zajść dopiero po północy.
        assertEquals(SunTimes(120, 1450), sunTimes("2026-06-21T02:00", "2026-06-22T00:10"))
    }
}
