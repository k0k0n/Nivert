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
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi")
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

    /** Stare zdjęcie jest na karcie aż do przyjścia kropli, a po niej zostaje samo nowe. Bez pustej klatki. */
    @Test fun oldPhotoStaysUntilTheDropCoversIt() {
        for (glass in listOf(false, true)) {
            rule.mainClock.autoAdvance = false
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            var photo by mutableStateOf(plain(Color.RED))
            activity.setContent {
                CompositionLocalProvider(LocalLiquidLens provides glass) { PhotoDrop(photo, "", { Offset(20f, 20f) }, Modifier.size(300.dp, 150.dp)) }
            }
            fun frames(n: Int) = repeat(n) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                Snapshot.sendApplyNotifications()
                rule.mainClock.advanceTimeByFrame()
            }
            val view = activity.window.decorView
            fun draw(): Bitmap {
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
}
