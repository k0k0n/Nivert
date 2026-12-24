package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSuggestionsTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day

    private fun ev(pkg: String, daysAgo: Int, minute: Int, dow: Int = 2, headphones: Boolean = false, prev: String? = null) =
        LaunchEvent(pkg, now - daysAgo * day, minute, dow, headphones = headphones, previousPackage = prev)

    private fun ctx(minute: Int, dow: Int = 2, headphones: Boolean = false) =
        SuggestionContext(nowMs = now, minuteOfDay = minute, dayOfWeek = dow, headphones = headphones)

    private val all = setOf("mail", "music", "maps", "news", "bank")

    @Test
    fun timeOfDayWins() {
        val events = (1..10).flatMap { d -> listOf(ev("mail", d, 8 * 60), ev("news", d, 21 * 60)) }
        val morning = SmartSuggestions.rank(events, ctx(8 * 60 + 15), all, limit = 1)
        val evening = SmartSuggestions.rank(events, ctx(21 * 60), all, limit = 1)
        assertEquals("mail", morning.first().packageName)
        assertEquals(SuggestionReason.TIME_OF_DAY, morning.first().reason)
        assertEquals("news", evening.first().packageName)
    }

    @Test
    fun headphonesBoostMusic() {
        val events = (1..10).flatMap { d ->
            listOf(ev("music", d, 12 * 60, headphones = true), ev("mail", d, 12 * 60), ev("mail", d, 12 * 60 + 5))
        }
        val withPhones = SmartSuggestions.rank(events, ctx(12 * 60, headphones = true), all, limit = 1)
        val without = SmartSuggestions.rank(events, ctx(12 * 60), all, limit = 1)
        assertEquals("music", withPhones.first().packageName)
        assertEquals(SuggestionReason.HEADPHONES, withPhones.first().reason)
        assertEquals("mail", without.first().packageName)
    }

    @Test
    fun sequenceAfterRecentApp() {
        val history = (1..10).flatMap { d ->
            listOf(ev("bank", d, 10 * 60, prev = "mail"), ev("news", d, 10 * 60), ev("news", d, 10 * 60 + 1))
        }
        val justOpenedMail = history + LaunchEvent("mail", now - 60_000L, 10 * 60, 2)
        val ranked = SmartSuggestions.rank(justOpenedMail, ctx(10 * 60), all - "mail", limit = 1)
        assertEquals("bank", ranked.first().packageName)
        assertEquals(SuggestionReason.AFTER_APP, ranked.first().reason)
    }

    @Test
    fun excludedAndUnknownAreSkipped() {
        val events = (1..10).map { ev("bank", it, 9 * 60) } + (1..3).map { ev("uninstalled", it, 9 * 60) }
        val ranked = SmartSuggestions.rank(events, ctx(9 * 60), all, excluded = setOf("bank"), limit = 4)
        assertTrue(ranked.none { it.packageName == "bank" || it.packageName == "uninstalled" })
    }

    @Test
    fun coldStartFallsBackToUsageCounts() {
        val ranked = SmartSuggestions.rank(
            events = listOf(ev("maps", 1, 9 * 60)),
            context = ctx(9 * 60),
            candidates = all,
            fallbackUsage = mapOf("mail" to 40, "news" to 10, "bank" to 0),
            limit = 3
        )
        // Przy małej historii: połowa z modelu, reszta z liczników użycia.
        assertEquals(listOf("maps", "mail", "news"), ranked.map { it.packageName })
    }

    @Test
    fun oldEventsDecay() {
        val events = (1..10).map { ev("mail", 90 + it % 5, 9 * 60) } + (1..4).map { ev("news", it, 9 * 60) }
        assertEquals("news", SmartSuggestions.rank(events, ctx(9 * 60), all, limit = 1).first().packageName)
    }

    @Test
    fun recordLinksPreviousAndTrims() {
        var events = emptyList<LaunchEvent>()
        events = SmartSuggestions.record(events, LaunchEvent("mail", 1_000L, 0, 1))
        events = SmartSuggestions.record(events, LaunchEvent("bank", 61_000L, 1, 1))
        events = SmartSuggestions.record(events, LaunchEvent("news", 61_000L + SmartSuggestions.SEQUENCE_WINDOW_MS + 1, 20, 1))
        assertNull(events[0].previousPackage)
        assertEquals("mail", events[1].previousPackage)
        assertNull(events[2].previousPackage)
        val trimmed = (1..10).fold(emptyList<LaunchEvent>()) { acc, i ->
            SmartSuggestions.record(acc, LaunchEvent("p$i", i * day, 0, 1), maxEvents = 4)
        }
        assertEquals(listOf("p7", "p8", "p9", "p10"), trimmed.map { it.packageName })
    }

    @Test
    fun encodeDecodeRoundTripAndGarbage() {
        val events = listOf(
            LaunchEvent("a.b", 123L, 600, 3, headphones = true, charging = false, previousPackage = "x.y"),
            LaunchEvent("c.d", 456L, 1439, 7, headphones = false, charging = true)
        )
        assertEquals(events, SmartSuggestions.decode(SmartSuggestions.encode(events)))
        assertEquals(emptyList<LaunchEvent>(), SmartSuggestions.decode("garbage\n1\t9999\t3\t0\tpkg\n"))
        assertTrue(SmartSuggestions.decode(null).isEmpty())
    }

    @Test
    fun circularDistanceWrapsMidnight() {
        assertEquals(0.5, SmartSuggestions.circularHourDistance(23 * 60 + 45, 15), 1e-9)
        assertEquals(12.0, SmartSuggestions.circularHourDistance(0, 12 * 60), 1e-9)
    }
}
