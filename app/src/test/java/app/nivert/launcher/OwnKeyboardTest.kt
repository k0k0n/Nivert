package app.nivert.launcher

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Cudza klawiatura nie ściska okna, a własna robi sobie miejsce i oddaje je dopiero po zjechaniu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OwnKeyboardTest {
    /** Zmiany stanu po poprzednich testach, na których zatwierdzenie czeka reguła Compose. */
    @get:Rule(order = 0) val leftovers = object : ExternalResource() {
        override fun before() = Snapshot.sendApplyNotifications()
    }
    @get:Rule(order = 1) val rule = createEmptyComposeRule()

    private var keyboard by mutableIntStateOf(0)
    private val ime = object : WindowInsets {
        override fun getBottom(density: Density) = keyboard
        override fun getTop(density: Density) = 0
        override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
    }

    private var height = 0

    private fun frames() = repeat(4) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun heightAt(px: Int): Int { keyboard = px; frames(); return height }

    @Test fun onlyOwnKeyboardTakesSpace() {
        rule.mainClock.autoAdvance = false
        val field = FocusRequester()
        val elsewhere = FocusRequester()
        keyboard = 200
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get().setContent {
            Box(Modifier.size(10.dp).focusRequester(elsewhere).focusable())
            Box(Modifier.fillMaxSize().ownKeyboardPadding(ime)) {
                Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }) {
                    Box(Modifier.size(10.dp).focusRequester(field).focusable())
                }
            }
        }
        frames()
        elsewhere.requestFocus()
        val full = heightAt(0)
        assertTrue(full > 200)
        assertEquals("klawiatura wyszukiwarki", full, heightAt(200))
        assertEquals("zjechała", full, heightAt(0))
        assertEquals("system zgłasza ją jeszcze raz", full, heightAt(200))
        assertEquals("i znowu znika", full, heightAt(0))

        field.requestFocus()
        assertEquals("własne pole", full - 200, heightAt(200))
        elsewhere.requestFocus()
        assertEquals("bez skoku po wyjściu z pola", full - 200, heightAt(200))
        assertEquals("zjeżdża razem z klawiaturą", full - 90, heightAt(90))
        assertEquals("koniec", full, heightAt(0))
        assertEquals("cudza po własnej", full, heightAt(200))
    }
}
