package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidIslandRulesTest {
    private val own = "app.nivert.launcher"

    private fun facts(
        key: String = "k",
        pkg: String = "app",
        category: String? = null,
        ongoing: Boolean = true,
        fgs: Boolean = false,
        progress: Int = 0,
        max: Int = 0,
        indeterminate: Boolean = false,
        chrono: Boolean = false,
        countDown: Boolean = false,
        whenMs: Long = 0L,
        media: Boolean = false,
        summary: Boolean = false,
        title: String = "Tytuł",
        text: String = "Tekst",
        post: Long = 0L
    ) = NotificationFacts(
        key = key, packageName = pkg, category = category, ongoing = ongoing, foregroundService = fgs,
        groupSummary = summary, title = title, text = text, progress = progress, progressMax = max,
        progressIndeterminate = indeterminate, usesChronometer = chrono, chronometerCountDown = countDown,
        whenMs = whenMs, postTimeMs = post, isMediaStyle = media
    )

    @Test
    fun classifiesKinds() {
        assertEquals(IslandKind.CALL, LiquidIslandRules.classify(facts(category = "call", chrono = true, whenMs = 5L), own)?.kind)
        assertEquals(IslandKind.NAVIGATION, LiquidIslandRules.classify(facts(category = "navigation"), own)?.kind)
        assertEquals(IslandKind.TIMER, LiquidIslandRules.classify(facts(chrono = true, countDown = true, whenMs = 9L), own)?.kind)
        assertEquals(IslandKind.TIMER, LiquidIslandRules.classify(facts(category = "stopwatch", fgs = true, ongoing = false), own)?.kind)
        val download = LiquidIslandRules.classify(facts(progress = 25, max = 100), own)
        assertEquals(IslandKind.PROGRESS, download?.kind)
        assertEquals(0.25f, download?.progress ?: -1f, 1e-6f)
    }

    @Test
    fun ignoresNonActivities() {
        assertNull(LiquidIslandRules.classify(facts(ongoing = false, progress = 5, max = 10), own))
        assertNull(LiquidIslandRules.classify(facts(), own)) // trwające, ale bez postępu/licznika (np. VPN)
        assertNull(LiquidIslandRules.classify(facts(media = true, chrono = true), own))
        assertNull(LiquidIslandRules.classify(facts(category = "transport", progress = 1, max = 2), own))
        assertNull(LiquidIslandRules.classify(facts(summary = true, category = "call"), own))
        assertNull(LiquidIslandRules.classify(facts(pkg = own, category = "call"), own))
        assertNull(LiquidIslandRules.classify(facts(category = "alarm", chrono = true), own))
    }

    @Test
    fun titleFallsBackToText() {
        val a = LiquidIslandRules.classify(facts(category = "navigation", title = "", text = "Skręć w prawo"), own)!!
        assertEquals("Skręć w prawo", a.title)
        assertEquals("", a.subtitle)
    }

    @Test
    fun arrangeByPriorityThenRecencyOnePerAppKind() {
        val list = listOf(
            IslandActivity("m", "music", IslandKind.MEDIA, "Song", postTimeMs = 9),
            IslandActivity("d1", "store", IslandKind.PROGRESS, "A", postTimeMs = 1),
            IslandActivity("d2", "store", IslandKind.PROGRESS, "B", postTimeMs = 5),
            IslandActivity("c", "dialer", IslandKind.CALL, "Ania", postTimeMs = 0)
        )
        assertEquals(listOf("c", "d2", "m"), LiquidIslandRules.arrange(list).map { it.key })
    }

    @Test
    fun dismissedStaysHiddenUntilActivityEnds() {
        val song = IslandActivity("m", "music", IslandKind.MEDIA, "Utwór 1")
        val call = IslandActivity("c", "dialer", IslandKind.CALL, "Ania")
        val dismissed = setOf(LiquidIslandRules.dismissId(song), LiquidIslandRules.dismissId(call))
        // Następny utwór i nowy klucz powiadomienia nie przywracają odsuniętej aktywności.
        val next = listOf(song.copy(title = "Utwór 2"), call.copy(key = "c2"))
        assertTrue(LiquidIslandRules.withoutDismissed(next, dismissed).isEmpty())
        // Inny rodzaj z tej samej aplikacji dalej widać.
        val upload = song.copy(key = "p", kind = IslandKind.PROGRESS)
        assertEquals(listOf(upload), LiquidIslandRules.withoutDismissed(listOf(upload), dismissed))
        // Po zakończeniu: połączenie zapominamy od razu, muzykę dopiero po chwili.
        val soon = LiquidIslandRules.pruneDismissed(dismissed, emptySet(), keepMedia = true)
        assertEquals(setOf(LiquidIslandRules.dismissId(song)), soon)
        assertTrue(LiquidIslandRules.pruneDismissed(soon, emptySet(), keepMedia = false).isEmpty())
    }

    @Test
    fun mediaVisibility() {
        assertTrue(LiquidIslandRules.shouldShowMedia(true, "Song", true, 0L, 1_000L))
        assertTrue(LiquidIslandRules.shouldShowMedia(true, "Song", false, 1_000L, 1_000L + 60_000L))
        assertFalse(LiquidIslandRules.shouldShowMedia(true, "Song", false, 1_000L, 1_000L + LiquidIslandRules.MEDIA_PAUSED_GRACE_MS + 1))
        assertFalse(LiquidIslandRules.shouldShowMedia(true, "Song", false, 0L, 5_000L))
        assertFalse(LiquidIslandRules.shouldShowMedia(true, " ", true, 0L, 5_000L))
        assertFalse(LiquidIslandRules.shouldShowMedia(false, "Song", true, 0L, 5_000L))
    }

    @Test
    fun formatsChronometer() {
        assertEquals("0:00", LiquidIslandRules.formatDuration(-5_000L))
        assertEquals("4:05", LiquidIslandRules.formatDuration(245_000L))
        assertEquals("1:02:09", LiquidIslandRules.formatDuration(3_729_000L))
        val stopwatch = IslandActivity("s", "clock", IslandKind.TIMER, "Stoper", chronometerBaseMs = 10_000L)
        val timer = stopwatch.copy(countDown = true, chronometerBaseMs = 70_000L)
        assertEquals("0:30", LiquidIslandRules.chronometerText(stopwatch, 40_000L))
        assertEquals("1:00", LiquidIslandRules.chronometerText(timer, 10_000L))
        assertNull(LiquidIslandRules.chronometerText(stopwatch.copy(chronometerBaseMs = null), 0L))
    }
}

class IncomingRulesTest {
    private val own = "app.nivert.launcher"
    private val msg = IncomingFacts(packageName = "chat", importance = 4, title = "Ania", text = "Hej")

    @Test
    fun messageSurfacesAfterHeadsUp() {
        assertTrue(IncomingRules.showsHeadsUp(msg))
        assertTrue(IncomingRules.shouldSurface(msg, own))
        val from = IncomingRules.surfaceFrom(1_000L, headsUp = true)
        assertEquals(1_000L + IncomingRules.HEADS_UP_HOLD_MS, from)
        assertFalse(IncomingRules.isSurfaced(from, 2_000L, expanded = false))
        assertTrue(IncomingRules.isSurfaced(from, from + 1_000L, expanded = false))
        assertFalse(IncomingRules.isSurfaced(from, from + IncomingRules.VISIBLE_MS, expanded = false))
        assertTrue(IncomingRules.isSurfaced(from, from + 60_000L, expanded = true))
    }

    @Test
    fun defaultImportanceHasNoHeadsUpButSurfacesNow() {
        val quiet = msg.copy(importance = 3)
        assertFalse(IncomingRules.showsHeadsUp(quiet))
        assertTrue(IncomingRules.shouldSurface(quiet, own))
        assertEquals(500L, IncomingRules.surfaceFrom(500L, headsUp = false))
    }

    @Test
    fun silentOrFilteredOrUpdatesDoNotAlert() {
        assertFalse(IncomingRules.alerts(msg.copy(importance = 2)))
        assertFalse(IncomingRules.alerts(msg.copy(matchesInterruptionFilter = false)))
        assertFalse(IncomingRules.alerts(msg.copy(suspended = true)))
        assertFalse(IncomingRules.alerts(msg.copy(groupSummary = true)))
        assertFalse(IncomingRules.alerts(msg.copy(isUpdate = true, onlyAlertOnce = true)))
        assertTrue(IncomingRules.alerts(msg.copy(isUpdate = true)))
    }

    @Test
    fun ongoingCallsAndOwnAreNotSurfaced() {
        assertFalse(IncomingRules.shouldSurface(msg.copy(ongoing = true), own))
        assertFalse(IncomingRules.shouldSurface(msg.copy(clearable = false), own))
        assertFalse(IncomingRules.shouldSurface(msg.copy(category = "call"), own))
        assertFalse(IncomingRules.shouldSurface(msg.copy(packageName = own), own))
        assertFalse(IncomingRules.shouldSurface(msg.copy(title = "", text = " "), own))
        // Połączenie przychodzące nadal chowa wyspę na czas dymka.
        assertTrue(IncomingRules.showsHeadsUp(msg.copy(category = "call", ongoing = true)))
    }

    @Test
    fun playingMusicDoesNotNeedAClock() {
        fun needs(activities: List<IslandActivity> = emptyList(), lingers: Boolean = false, expanded: Boolean = false, waits: Boolean = false) =
            LiquidIslandRules.needsClock(activities, lingers, expanded, waits)
        val call = IslandActivity("k", "p", IslandKind.CALL, "Rozmowa", chronometerBaseMs = 1_000L)
        assertFalse("zwinięta wyspa z muzyką", needs())
        assertFalse("postęp bez licznika", needs(listOf(call.copy(chronometerBaseMs = null))))
        assertTrue("licznik rozmowy", needs(listOf(call)))
        assertTrue("wstrzymana muzyka ma zniknąć", needs(lingers = true))
        assertTrue("pasek na karcie", needs(expanded = true))
        assertTrue("wiadomość ma się schować", needs(waits = true))
    }
}
