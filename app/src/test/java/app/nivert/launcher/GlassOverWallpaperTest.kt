package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Okno zjeżdża za palcem, a tapeta w jego szkle stoi. Raz przyklejała się do karty pogody i do kart w Ustawieniach. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi")
class GlassOverWallpaperTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test
    fun wallpaperStaysWhileTheWindowMoves() {
        rule.mainClock.autoAdvance = false
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val place = CardOnScreen()
        var moves: () -> Unit = {}
        // Punkt karty (100, 100) zapisany w pikselach ekranu, tak jak liczy go szkło.
        var glass = Offset.Zero
        var real = Offset.Zero
        activity.setContent {
            SwipeDownToDismissContainer(isVisible = true, onDismiss = {}, small = true) {
                moves = LocalGlassMoves.current
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { place.moved(it); real = it.localToRoot(Offset(100f, 100f)) }
                        .drawBehind {
                            moves()
                            place.read()?.let { glass = (Offset(100f, 100f) + it.origin) * it.scale }
                        }
                )
            }
        }
        fun frames(n: Int) = repeat(n) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
        }
        fun draw() {
            val view = activity.window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
        }
        frames(5); draw()
        val still = glass
        assertEquals(real, still)

        val root = rule.onAllNodes(isRoot()).onFirst()
        root.performTouchInput { down(Offset(300f, 300f)) }
        for (i in 1..20) { root.performTouchInput { moveTo(Offset(300f, 300f + i * 20f)) }; frames(1) }
        draw()
        assertTrue("okno zjechało: $glass", glass.y > still.y + 250f)
        assertEquals("szkło wie, gdzie naprawdę jest", real.x, glass.x, 0.5f)
        assertEquals("szkło wie, gdzie naprawdę jest", real.y, glass.y, 0.5f)

        val read = mutableSetOf<Any>()
        Snapshot.observe(readObserver = { read += it }) { moves() }
        assertTrue("ruch okna rysuje szkło od nowa", read.isNotEmpty())
        root.performTouchInput { up() }
    }
}
