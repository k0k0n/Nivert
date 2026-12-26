package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetDataTest {
    private val hour = 3_600_000L

    @Test
    fun countryDecidesAboutCurrencyWeekAndMiles() {
        assertEquals("PLN", Region.currency(Locale("pl", "PL")))
        assertEquals("USD", Region.currency(Locale.US))
        assertEquals("INR", Region.currency(Locale("en", "IN")))
        assertEquals("EUR", Region.currency(Locale("en")))
        assertEquals(DayOfWeek.SUNDAY, Region.firstDay(Locale.US))
        assertEquals(DayOfWeek.MONDAY, Region.firstDay(Locale("pl", "PL")))
        assertTrue(Region.usesMiles(Locale.US))
        assertTrue(!Region.usesMiles(Locale("pl", "PL")))
    }

    @Test
    fun monthStartsUnderTheRightDay() {
        // 1 grudnia 2026 to wtorek.
        assertEquals(1, MonthGrid.offset(YearMonth.of(2026, 12), DayOfWeek.MONDAY))
        assertEquals(2, MonthGrid.offset(YearMonth.of(2026, 12), DayOfWeek.SUNDAY))
        // 1 listopada 2026 to niedziela.
        assertEquals(6, MonthGrid.offset(YearMonth.of(2026, 11), DayOfWeek.MONDAY))
        assertEquals(0, MonthGrid.offset(YearMonth.of(2026, 11), DayOfWeek.SUNDAY))
    }

    @Test
    fun readsBothRateTables() {
        val nbp = CurrencyHub.parse(RateSource.NBP, """[{"effectiveDate":"2026-12-23","rates":[{"code":"EUR","mid":4.25},{"code":"USD","mid":4.0}]}]""")!!
        assertEquals("2026-12-23", nbp.date)
        assertEquals(4.25, nbp.toPln.getValue("EUR"), 1e-9)
        val world = CurrencyHub.parse(RateSource.WORLD, """{"result":"success","time_last_update_unix":1798070400,"base_code":"PLN","rates":{"PLN":1,"USD":0.25,"JPY":40}}""")!!
        assertEquals("2026-12-24", world.date)
        assertEquals(4.0, world.toPln.getValue("USD"), 1e-9)
        assertNull(CurrencyHub.parse(RateSource.WORLD, """{"result":"error","error-type":"unsupported-code"}"""))
    }

    @Test
    fun quotesInHomeCurrency() {
        val rates = CurrencyRates(mapOf("PLN" to 1.0, "USD" to 4.0, "EUR" to 4.4, "JPY" to 0.025), "2026-12-23")
        assertEquals(CurrencyQuote("EUR", 1, 4.4 / 4.0), CurrencyHub.quote("EUR", "USD", rates))
        assertEquals(100, CurrencyHub.quote("JPY", "USD", rates)!!.per)
        assertEquals(0.625, CurrencyHub.quote("JPY", "USD", rates)!!.value, 1e-9)
        assertNull(CurrencyHub.quote("GBP", "USD", rates))
        assertNull("zgrubne liczby to nie kurs", CurrencyHub.quote("EUR", "USD", rates.copy(date = null)))
        assertEquals(listOf("EUR", "GBP", "JPY", "CHF", "CAD"), CurrencyHub.shownCodes("USD", 5))
        assertEquals(listOf("EUR", "USD", "CHF"), CurrencyHub.shownCodes("PLN", 3))
    }

    @Test
    fun searchConvertsToHomeCurrency() {
        val rates = mapOf("PLN" to 1.0, "USD" to 4.0, "EUR" to 4.4, "INR" to 0.05, "CUP" to 0.15)
        fun convert(query: String, home: String) = UnitCurrencyConverter.evaluate(query, rates, "2026-12-23", home)?.outputValue
        assertTrue(convert("10 eur", "USD")!!.endsWith("USD"))
        assertTrue(convert("10 usd", "USD")!!.endsWith("EUR"))
        assertTrue(convert("100 inr", "PLN")!!.endsWith("PLN"))
        assertTrue("szklanka to nie peso", convert("2 cup", "USD")!!.lowercase().endsWith("ml"))
    }

    @Test
    fun allDayEventStaysOnItsDay() {
        val start = Instant.parse("2026-12-24T00:00:00Z").toEpochMilli()
        val christmasEve = LocalDate.of(2026, 12, 24)
        for (zone in listOf("America/New_York", "Europe/Warsaw", "Pacific/Auckland")) {
            assertEquals(christmasEve to christmasEve, CalendarDays.span(start, start + 24 * hour, true, ZoneId.of(zone)))
        }
        val zone = ZoneId.of("Europe/Warsaw")
        val evening = Instant.parse("2026-12-24T21:00:00Z").toEpochMilli()
        assertEquals(christmasEve to christmasEve, CalendarDays.span(evening, evening + 2 * hour, false, zone))
        assertEquals(christmasEve to christmasEve.plusDays(1), CalendarDays.span(evening, evening + 3 * hour, false, zone))
    }

    @Test
    fun changingScreensInsideAnAppKeepsCounting() {
        val moves = listOf(
            ScreenMove("app", "A", 1_000, true),
            ScreenMove("app", "A", 5_000, false),
            ScreenMove("app", "B", 5_100, true),
            ScreenMove("app", "A", 5_400, false),
            ScreenMove("app", "B", 65_100, false)
        )
        assertEquals(64_000L, ScreenSessions.of(moves, 0, 100_000).sumOf { it.toMs - it.fromMs })
    }

    @Test
    fun appOpenedBeforeMidnightCountsFromMidnight() {
        val sessions = ScreenSessions.of(listOf(ScreenMove("app", "A", hour, false)), 0, 2 * hour)
        assertEquals(listOf(ScreenSession("app", 0, hour)), sessions)
    }

    @Test
    fun longSessionFillsEveryHourItTouches() {
        val hours = ScreenSessions.byHour(listOf(ScreenSession("film", hour / 2, 3 * hour)), 0)
        assertEquals(listOf(hour / 2, hour, hour, 0L), hours.take(4))
    }

    @Test
    fun musicPositionCountsFromThePlayersReport() {
        assertEquals(70_000L, MediaClock.position(10_000, 1_000, 1f, true, 61_000))
        assertEquals(130_000L, MediaClock.position(10_000, 1_000, 2f, true, 61_000))
        assertEquals(10_000L, MediaClock.position(10_000, 1_000, 1f, false, 61_000))
    }

    @Test
    fun timerAndClockTexts() {
        assertEquals("05:00", TimerHub.clock(300))
        assertEquals("2:05:03", TimerHub.clock(7_503))
        assertEquals(1, TimerAlarm.secondsLeft(10_001, 10_000))
        assertEquals(0, TimerAlarm.secondsLeft(9_000, 10_000))
        assertEquals(1L, LiveTicks.untilNextMinute(59_999))
        assertEquals("40.7128°N, 74.0060°W", LocationCompassHub.coordinates(40.7128, -74.0060))
    }

    @Test
    fun secondDotIsIgnored() {
        DesktopCalculatorState.input("C")
        for (key in listOf("1", ".", "5", ".", "2", "+", "0", ".", "5")) DesktopCalculatorState.input(key)
        assertEquals("1.52+0.5", DesktopCalculatorState.expression)
        assertEquals("2.02", DesktopCalculatorState.lastResult)
        DesktopCalculatorState.input("C")
    }

    @Test
    fun weatherOnGlassMatchesTheSky() {
        assertTrue(GlassWeather.of(65, 8.0, true).rain > 0f)
        assertEquals(0f, GlassWeather.of(65, 8.0, true).snow)
        assertTrue(GlassWeather.of(75, -7.0, true).let { it.snow > 0f && it.frost > 0f })
        assertTrue(GlassWeather.of(0, 24.0, true).sun > 0f)
        assertEquals(0f, GlassWeather.of(0, 24.0, false).sun)
        // Zgłoszone z telefonu: mgła miała napis i ikonę, ale na szkle nic.
        for (code in listOf(45, 48)) for (day in listOf(true, false)) assertTrue(GlassWeather.of(code, 6.0, day).let { it.fog > 0f && it.moves })
        // Każda pogoda w dzień coś zostawia na szkle.
        val all = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)
        assertEquals(emptyList<Int>(), all.filter { GlassWeather.of(it, 6.0, true).isEmpty })
        assertEquals(listOf(95, 96, 99), all.filter { GlassWeather.of(it, 6.0, true).storm > 0f })
    }

    @Test
    fun lightningIsRareAndNeverFreezesOnTheWidget() {
        val lights = (0 until 6000).map { GlassClock.flash(it / 100f) }
        assertTrue(lights.max() > 0.9f)
        // Najwyżej dwa rozjaśnienia na 6 sekund.
        val starts = lights.zipWithNext().count { (a, b) -> a < 0.3f && b >= 0.3f }
        assertTrue("$starts", starts in 10..20)
        // Na pulpicie czas staje po 12 s od startu w 40. sekundzie, a po każdym powrocie o następne 12.
        for (n in 1..40) for (off in listOf(-0.3f, 0f, 0.3f)) assertEquals(0f, GlassClock.flash(40f + 12f * n + off))
    }

    /** Zgłoszone z telefonu: 42 min w widżecie, a ponad godzina w ustawieniach baterii. */
    @Test
    fun screenTimeCountsEveryLitMinute() {
        val min = 60_000L
        val switches = listOf(ScreenSwitch(10 * min, false), ScreenSwitch(20 * min, true), ScreenSwitch(21 * min, true), ScreenSwitch(50 * min, false), ScreenSwitch(60 * min, true))
        val lit = ScreenSessions.lit(switches, 0, 75 * min)
        assertEquals(listOf(0L to 10L, 20L to 50L, 60L to 75L), lit.map { it.fromMs / min to it.toMs / min })
        // Aplikacja nie dostaje minut, w których ekran był zgaszony.
        val app = ScreenSessions.whileLit(listOf(ScreenSession("film", 5 * min, 30 * min)), lit)
        assertEquals(15 * min, app.sumOf { it.toMs - it.fromMs })
        assertTrue(ScreenSessions.lit(emptyList(), 0, min).isEmpty())
    }

    @Test
    fun dropsRestAtHomeButNotInTheOpenCard() {
        assertEquals(1f, GlassClock.speed(1f, endless = false))
        assertEquals(0f, GlassClock.speed(60f, endless = false))
        assertEquals(1f, GlassClock.speed(60f, endless = true))
    }

    @Test
    fun cardGrowsFromTheWidgetAndChartFollowsTheFinger() {
        val widget = Rect(10f, 20f, 110f, 70f)
        val full = Rect(0f, 0f, 300f, 600f)
        assertEquals(widget, growingRect(widget, full, 0f))
        assertEquals(full, growingRect(widget, full, 1f))
        assertEquals(0, hourUnder(-50f, 240f, 0f, 25))
        assertEquals(12, hourUnder(120f, 240f, 0f, 25))
        assertEquals(24, hourUnder(900f, 240f, 0f, 25))
        // Szczyt i dołek mają poziomą styczną, więc linia nie wychodzi poza dane.
        assertEquals(listOf(2f, 0f, -1f), smoothSlopes(listOf(0f, 2f, 1f)))
    }

    @Test
    fun `transmisja na zywo nie ma dlugosci`() {
        val godzina = 3_600_000L
        assertEquals(0L, MediaClock.duration(7170 * godzina + 30 * 60_000L + 14_000L))
        assertEquals(0L, MediaClock.duration(Long.MAX_VALUE))
        assertEquals(0L, MediaClock.duration(-1L))
        assertEquals(225_000L, MediaClock.duration(225_000L))
        assertEquals("długi audiobook", 60 * godzina, MediaClock.duration(60 * godzina))
    }
}
