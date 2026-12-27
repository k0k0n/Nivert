package app.nivert.launcher

import android.app.Application
import android.graphics.Insets
import android.os.CancellationSignal
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.WindowInsetsController
import androidx.compose.runtime.BroadcastFrameClock
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * System zgłasza koniec ruchu klawiatury od razu, a zdejmuje ją dopiero pod koniec klatki. Prośba o schowanie
 * wysłana pomiędzy kasuje ten ruch: klawiatura wraca cała na jedną klatkę i chowa się drugi raz.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyboardHandoverTest {
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Unconfined + clock)
    private var frame = 0
    private var shown = 0
    private val events = mutableListOf<Pair<Int, String>>()

    @After fun stop() = scope.cancel()

    private fun <T> fake(type: Class<T>, answer: (String, Array<Any?>) -> Any?): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type), InvocationHandler { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args[0]
                else -> answer(method.name, args ?: emptyArray())
            }
        })
    )!!

    private fun insets(bottom: Int) = Insets.of(0, 0, 0, bottom)

    /** Ruch klawiatury oddany nam przez system. */
    private fun animation(listener: WindowInsetsAnimationControlListener): WindowInsetsAnimationController {
        var finished = false
        lateinit var self: WindowInsetsAnimationController
        self = fake(WindowInsetsAnimationController::class.java) { name, args ->
            when (name) {
                "getShownStateInsets" -> insets(HEIGHT)
                "getHiddenStateInsets" -> insets(0)
                "getCurrentInsets" -> insets(shown)
                "isFinished" -> finished
                "isCancelled" -> false
                "isReady" -> !finished
                "setInsetsAndAlpha" -> { shown = (args[0] as Insets).bottom; null }
                "finish" -> {
                    finished = true
                    if (args[0] == false) shown = 0
                    events += frame to "koniec:${args[0]}"
                    listener.onFinished(self)
                    null
                }
                else -> null
            }
        }
        return self
    }

    private val controller = fake(WindowInsetsController::class.java) { name, args ->
        when (name) {
            "controlWindowInsetsAnimation" -> {
                val listener = args.last() as WindowInsetsAnimationControlListener
                assertTrue(args.any { it is CancellationSignal })
                listener.onReady(animation(listener), WindowInsets.Type.ime())
            }
            "hide" -> events += frame to "schowaj"
            "show" -> { shown = HEIGHT; events += frame to "pokaż" }
        }
        null
    }

    private val view = object : View(ApplicationProvider.getApplicationContext<Application>()) {
        override fun getWindowInsetsController() = controller
        override fun getRootWindowInsets(): WindowInsets =
            WindowInsets.Builder().setInsets(WindowInsets.Type.ime(), insets(shown)).build()
    }

    private fun frames(count: Int) = repeat(count) {
        frame++
        clock.sendFrame(frame * 11_000_000L)
    }

    private fun opened() = SearchPull(scope, view).apply {
        settle(open = true)
        frames(120)
        shown = HEIGHT
        events.clear()
        settle(open = false)
    }

    @Test fun closingDoesNotInterruptItsOwnEnd() {
        opened()
        frames(120)
        val end = events.first { it.second == "koniec:false" }.first
        val hides = events.filter { it.second == "schowaj" }.map { it.first }
        assertTrue("schowanie dopiero po klatce końca $end: $hides", hides.isNotEmpty() && hides.all { it > end })
    }

    /** Stuknięcie w „Szukaj” tuż po zamknięciu: klawiatura musi wrócić. */
    @Test fun reopeningRightAfterTheEndBringsTheKeyboardBack() {
        val pull = opened()
        while (events.none { it.second == "koniec:false" }) frames(1)
        pull.settle(open = true)
        frames(120)
        assertEquals("pokaż", events.last { it.second != "schowaj" }.second)
        assertEquals(HEIGHT, shown)
    }

    private companion object { const val HEIGHT = 900 }
}
