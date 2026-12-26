package app.nivert.launcher

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Przyciski, które nie mieszczą się w jednym rzędzie, mają stać symetrycznie. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-mdpi")
class EvenChipsTest {
    /** Pusta aktywność pod Compose: aplikacja nie ma jej w swoim manifeście. */
    @get:Rule(order = 0) val host = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }
    @get:Rule(order = 1) val rule = createComposeRule()

    @Test fun rowsDifferByAtMostOne() {
        assertEquals(listOf(2, 2), evenRows(4, 3))
        assertEquals(listOf(4), evenRows(4, 4))
        assertEquals(listOf(3, 2), evenRows(5, 3))
        assertEquals(listOf(3, 3), evenRows(6, 4))
        assertEquals(listOf(3, 2, 2), evenRows(7, 3))
        assertEquals(listOf(1, 1), evenRows(2, 0))
        assertEquals(emptyList<Int>(), evenRows(0, 3))
    }

    private fun places(widths: List<Int>): List<Rect> {
        val found = arrayOfNulls<Rect>(widths.size)
        rule.setContent {
            EvenChips(modifier = Modifier.width(320.dp)) {
                widths.forEachIndexed { i, w -> Box(Modifier.size(w.dp, 30.dp).onGloballyPositioned { found[i] = it.boundsInRoot() }) }
            }
        }
        rule.waitForIdle()
        return found.map { it!! }
    }

    @Test fun fourThatDoNotFitStandTwoAndTwo() {
        val r = places(listOf(110, 60, 100, 80))
        assertEquals(listOf(0f, 164f, 0f, 164f), r.map { it.left })
        assertEquals(listOf(0f, 0f, 38f, 38f), r.map { it.top })
        assertEquals(setOf(156f), r.map { it.width }.toSet())
    }

    @Test fun shorterRowStandsInTheMiddle() {
        val r = places(List(5) { 90 })
        assertEquals(320f - r[4].right, r[3].left, 1f)
        assertEquals(r[0].width, r[3].width)
    }
}
