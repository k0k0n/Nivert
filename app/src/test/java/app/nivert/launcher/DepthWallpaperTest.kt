package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Tapeta z głębią: wycinanie postaci, domalowanie tła i ruch warstw. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class DepthWallpaperTest {
    private val net by lazy { File("src/main/res/raw/pierwszy_plan.bin").inputStream().use(PhotoCutout::read) }

    @Test
    fun smallNumbersAreReadExactly() {
        assertEquals(0f, PhotoCutout.half(0), 0f)
        assertEquals(1f, PhotoCutout.half(0x3C00), 0f)
        assertEquals(-2f, PhotoCutout.half(0xC000), 0f)
        assertEquals(0.333f, PhotoCutout.half(0x3555), 0.001f)
        assertEquals(5.96e-8f, PhotoCutout.half(1), 1e-9f)
    }

    /** Czerwona kula na niebieskim tle: kula ma być na wierzchu, a w tle po niej zostaje sam niebieski. */
    @Test
    fun objectIsCutOutAndTheBackgroundIsPainted() {
        val photo = Bitmap.createBitmap(300, 640, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.rgb(90, 140, 200))
            drawCircle(150f, 380f, 95f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 40, 30) })
        }
        val (back, front) = DepthWallpaper.split(photo, net)!!
        assertTrue("środek kuli jest z przodu", Color.alpha(front.getPixel(150, 380)) > 240)
        assertTrue("tło nie jest z przodu", Color.alpha(front.getPixel(20, 40)) < 15)
        val painted = back.getPixel(150, 380)
        assertTrue("po kuli zostaje tło, a jest ${Integer.toHexString(painted)}", Color.blue(painted) > 150 && Color.red(painted) < 130)
        assertEquals("reszta zdjęcia bez zmian", photo.getPixel(20, 40), back.getPixel(20, 40))
    }

    @Test
    fun workCanBeStopped() {
        assertNull(net.mask(FloatArray(3 * PhotoCutout.SIZE * PhotoCutout.SIZE)) { true })
        assertNotNull(net)
    }

    @Test
    fun landscapeHasNoSubject() {
        assertFalse(DepthLayers.hasSubject(FloatArray(100)))
        assertFalse(DepthLayers.hasSubject(FloatArray(100) { 1f }))
        assertTrue(DepthLayers.hasSubject(FloatArray(100) { if (it < 30) 1f else 0f }))
    }

    @Test
    fun timeStaysReadable() {
        val cover = FloatArray(10 * 10) { if (it % 10 < 5) 1f else 0f }
        assertEquals(1f, DepthLayers.covered(cover, 10, 10, 0f, 0f, 0.4f, 1f), 0f)
        assertEquals(0f, DepthLayers.covered(cover, 10, 10, 0.6f, 0f, 1f, 1f), 0f)
        assertEquals("kawałek zegara wolno zasłonić", 1f, DepthLayers.overClock(0.2f), 0f)
        assertEquals("całej godziny już nie", 0f, DepthLayers.overClock(0.5f), 0f)
        // Powiększone zdjęcie sięga dalej: to, co było tuż obok pola, już na nie wchodzi.
        val corner = FloatArray(100 * 100) { if (it % 100 < 10) 1f else 0f }
        assertTrue(DepthLayers.covered(corner, 100, 100, 0f, 0f, 0.1f, 1f, zoom = 1.2f) < DepthLayers.covered(corner, 100, 100, 0f, 0f, 0.1f, 1f))
    }

    /** Tło i postać jadą w przeciwne strony, ale nigdy tak daleko, żeby było widać brzeg zdjęcia. */
    @Test
    fun layersPartWithoutShowingTheEdge() {
        val size = Size(1080f, 2400f)
        val tilt = mutableStateOf(TiltState(0f, 0f))
        var seen = 1f
        val motion = DepthMotion(tilt) { seen }
        assertEquals(0f, motion.back(size, Density(2.75f)).x, 0f)
        for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) {
            tilt.value = TiltState(x, y)
            val back = motion.back(size, Density(2.75f))
            val front = motion.front(size, Density(2.75f))
            assertTrue(back.x * x < 0f && front.x * x > 0f)
            for (at in listOf(back, front)) {
                assertTrue(kotlin.math.abs(at.x) <= size.width * (at.zoom - 1f) / 2f + 0.01f)
                assertTrue(kotlin.math.abs(at.y) <= size.height * (at.zoom - 1f) / 2f + 0.01f)
            }
        }
        // Pod oknem i przy wyjściu z launchera zdjęcie leży dokładnie na tapecie systemu.
        seen = 0f
        motion.back(size, Density(2.75f)).let { assertEquals(1f, it.zoom, 0f); assertEquals(0f, it.x, 0f) }
    }
}
