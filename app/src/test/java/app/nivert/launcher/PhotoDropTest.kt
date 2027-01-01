package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** Przejście między zdjęciami w ramce. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xhdpi")
class PhotoDropTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun plain(color: Int) = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.asImageBitmap()

    @Test fun shaderIsAccepted() = assertNotNull(lensShader(PHOTO_DROP_SHADER))

    @Test fun edgeLeavesTheCardAtTheEnd() {
        val card = Size(600f, 300f)
        for (at in listOf(Offset(300f, 150f), Offset(0f, 0f), Offset(590f, 290f))) {
            assertEquals(0f, PhotoDrops.radius(0f, at, card, 60f), 0.01f)
            assertTrue(PhotoDrops.radius(1f, at, card, 60f) >= (at - Offset(if (at.x < 300f) 600f else 0f, if (at.y < 150f) 300f else 0f)).getDistance() + 59f)
        }
    }

    @Test fun photoFillsTheCard() {
        val r = PhotoDrops.crop(Size(300f, 900f), Size(600f, 300f))
        assertEquals(600f, r.width, 0.01f)
        assertEquals(1800f, r.height, 0.01f)
        assertEquals(150f, r.center.y, 0.01f)
    }

    private fun frames(n: Int) = repeat(n) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun draw(view: android.view.View): Bitmap {
        val reader = ImageReader.newInstance(view.width, view.height, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_CPU_READ_OFTEN)
        val node = RenderNode("karta").apply { setPosition(0, 0, view.width, view.height) }
        view.draw(node.beginRecording())
        node.endRecording()
        HardwareRenderer().apply {
            setSurface(reader.surface)
            setContentRoot(node)
            createRenderRequest().syncAndDraw()
            destroy()
        }
        val image = reader.acquireLatestImage()
        val out = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        out.copyPixelsFromBuffer(image.planes[0].buffer)
        image.close()
        return out
    }

    /** Stare zdjęcie jest na karcie aż do przyjścia kropli, a po niej zostaje samo nowe. Bez pustej klatki. */
    @Test fun oldPhotoStaysUntilTheDropCoversIt() {
        for (glass in listOf(false, true)) {
            rule.mainClock.autoAdvance = false
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            var photo by mutableStateOf(plain(Color.RED))
            activity.setContent {
                CompositionLocalProvider(LocalLiquidLens provides glass) { PhotoDrop(photo, "", { Offset(20f, 20f) }, Modifier.size(300.dp, 150.dp)) }
            }
            fun draw() = draw(activity.window.decorView)
            frames(3)
            assertEquals(Color.RED, draw().getPixel(560, 280))
            photo = plain(Color.BLUE)
            frames(1)
            assertEquals("stare zostaje", Color.RED, draw().getPixel(560, 280))
            frames(10)
            val half = draw()
            assertEquals("środek kropli (szkło: $glass)", Color.BLUE, half.getPixel(24, 24))
            assertEquals("daleki róg", Color.RED, half.getPixel(596, 296))
            frames(60)
            assertEquals(Color.BLUE, draw().getPixel(596, 296))
        }
    }

    private val moves = PhotoChange.entries - PhotoChange.RANDOM - PhotoChange.DROP

    @Test fun everyChangeEndsWithTheNewPhoto() {
        for (light in listOf(false, true)) for (change in moves) {
            rule.mainClock.autoAdvance = false
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            var photo by mutableStateOf(plain(Color.RED))
            activity.setContent {
                CompositionLocalProvider(LocalLightLook provides light) { PhotoDrop(photo, "", { Offset(20f, 20f) }, Modifier.size(300.dp, 150.dp), change) }
            }
            fun corners() = draw(activity.window.decorView).let { all -> listOf(4 to 4, 596 to 4, 4 to 296, 596 to 296, 300 to 150).map { (x, y) -> all.getPixel(x, y) } }
            frames(3)
            assertTrue("$change na początku", corners().all { it == Color.RED })
            photo = plain(Color.BLUE)
            frames(1)
            for (i in 1..5) {
                frames(11)
                assertTrue("$change: pusta klatka $i", corners().all { Color.alpha(it) == 255 })
            }
            frames(30)
            assertTrue("$change na końcu (oszczędnie: $light)", corners().all { it == Color.BLUE })
        }
    }

    /** Szybkie stukanie: to, co trwa, kończy się szybciej, a na karcie zostaje ostatnie zdjęcie. */
    @Test fun quickTapsEndWithTheLastPhoto() {
        rule.mainClock.autoAdvance = false
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val red = plain(Color.RED)
        var photo by mutableStateOf(red)
        var change by mutableStateOf(PhotoChange.PAGE)
        activity.setContent { PhotoDrop(photo, "", { null }, Modifier.size(300.dp, 150.dp), change) }
        frames(3)
        for (next in listOf(plain(Color.BLUE), plain(Color.GREEN), red, plain(Color.YELLOW), red)) { photo = next; frames(4) }
        frames(100)
        assertEquals(Color.RED, draw(activity.window.decorView).getPixel(300, 150))
        photo = plain(Color.BLUE)
        frames(8)
        // Zmiana efektu w trakcie, także na kroplę.
        change = PhotoChange.DROP
        photo = plain(Color.GREEN)
        frames(100)
        assertEquals(Color.GREEN, draw(activity.window.decorView).getPixel(300, 150))
    }

    @Test fun randomNeverRepeatsItself() {
        var last: PhotoChange? = null
        val seen = (1..200).map { PhotoChange.RANDOM.pick(last).also { now -> assertTrue(now != last && now != PhotoChange.RANDOM); last = now } }.toSet()
        assertEquals((PhotoChange.entries - PhotoChange.RANDOM).toSet(), seen)
        for (change in PhotoChange.entries - PhotoChange.RANDOM) assertEquals("wybrany zostaje", change, change.pick(change))
    }

    @Test fun changeShadersAreAccepted() = moves.forEach { assertNotNull("$it", lensShader(it.shader!!)) }

    /** Odtwarzacz wysyła tę samą okładkę kilka razy. Efekt ma być tylko przy innej. */
    @Test fun sameCoverIsSwappedQuietly() {
        rule.mainClock.autoAdvance = false
        fun cover(side: Int, left: Int, right: Int) = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply {
            eraseColor(left); Canvas(this).drawRect(side / 2f, 0f, side.toFloat(), side.toFloat(), android.graphics.Paint().apply { color = right })
        }.asImageBitmap()
        assertTrue(CoverMatch.same(cover(220, Color.RED, Color.BLUE), cover(160, Color.RED, Color.BLUE)))
        assertFalse(CoverMatch.same(cover(220, Color.RED, Color.BLUE), cover(220, Color.BLUE, Color.RED)))
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        var photo by mutableStateOf(cover(220, Color.RED, Color.BLUE))
        var changes = 0
        activity.setContent { PhotoDrop(photo, "", { changes++; null }, Modifier.size(300.dp, 150.dp), PhotoChange.PAGE, CoverMatch::same) }
        frames(3)
        photo = cover(160, Color.RED, Color.BLUE)
        frames(20)
        assertEquals("ta sama okładka", 0, changes)
        assertEquals(Color.RED, draw(activity.window.decorView).getPixel(40, 150))
        photo = cover(220, Color.BLUE, Color.RED)
        frames(100)
        assertEquals("następny utwór", 1, changes)
        assertEquals(Color.BLUE, draw(activity.window.decorView).getPixel(40, 150))
    }
}
