package app.nivert.launcher

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LauncherShownTest {
    @Test
    fun screenTimeIsReadAgainOnlyAfterAWhile() {
        assertFalse(ScreenTimeHub.isStale(60_000L, sameDay = true, ScreenTimeHub.GAP_MS))
        assertTrue(ScreenTimeHub.isStale(ScreenTimeHub.GAP_MS, sameDay = true, ScreenTimeHub.GAP_MS))
        assertTrue("nowy dzień", ScreenTimeHub.isStale(1_000L, sameDay = false, ScreenTimeHub.GAP_MS))
        assertTrue("otwarta karta", ScreenTimeHub.isStale(0L, sameDay = true, 0L))
    }

    @Test
    fun hiddenClockSleepsUntilTheHomeScreenOrItsOwnEnd() = runBlocking {
        LauncherShown.hide()
        LauncherShown.await(limitMs = 20L)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { LauncherShown.await() }
        assertTrue(waiting.isActive)
        LauncherShown.show()
        withTimeout(2_000L) { waiting.await() }
        LauncherShown.hide()
    }

    /** delay() działa także pod innymi aplikacjami, więc każda powtarzana praca musi sama pilnować, czy pulpit widać. */
    @Test
    fun repeatedWorkStopsWhenTheLauncherIsHidden() {
        val sources = java.io.File("src/main/java/app/nivert/launcher").listFiles().orEmpty().filter { it.extension == "kt" }
        assertTrue(sources.isNotEmpty())
        val unguarded = Regex("""LaunchedEffect\([^)]*\) \{\s*(?:if \([^\n]*\) return@LaunchedEffect\s*)?while \(true\) \{[^}]*\bdelay\(""")
        for (file in sources) assertFalse(file.name, unguarded.containsMatchIn(file.readText()))
    }
}
