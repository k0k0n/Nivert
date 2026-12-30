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
        val layers = DepthWallpaper.split(photo, net)!!
        val back = layers.back
        val front = layers.front
        assertTrue("środek kuli jest z przodu", Color.alpha(front.getPixel(150, 380)) > 240)
        assertTrue("tło nie jest z przodu", Color.alpha(front.getPixel(20, 40)) < 15)
        val painted = back.getPixel(150, 300)
        assertTrue("po kuli zostaje tło, a jest ${Integer.toHexString(painted)}", Color.blue(painted) > 150 && Color.red(painted) < 130)
        assertEquals("reszta zdjęcia bez zmian", photo.getPixel(20, 40), back.getPixel(20, 40))
    }

    /** Postać rozrywała się w pół: tułów jechał w jedną stronę, a pominięte nogi i ziemia pod nimi w drugą. */
    @Test
    fun groundAndUnsurePartsMoveWithTheSubject() {
        val w = 100; val h = 200
        // Tułów pewny, noga pod nim słabo widoczna, a po prawej u góry samo tło.
        val mask = FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            when { x in 35..60 && y in 40..120 -> 1f; x in 40..52 && y in 121..160 -> 0.2f; else -> 0f }
        }
        val field = DepthLayers.field(mask, w, h)
        fun at(x: Float, y: Float) = DepthLayers.at(field, DepthLayers.FIELD_W, DepthLayers.FIELD_H, x, y)
        assertTrue("noga trzyma się tułowia: ${at(0.46f, 0.7f)}", at(0.46f, 0.7f) > 0.95f)
        assertTrue("ziemia przy stopach też: ${at(0.9f, 0.85f)}", at(0.9f, 0.85f) > 0.95f)
        assertTrue("niebo jedzie osobno: ${at(0.95f, 0.05f)}", at(0.95f, 0.05f) < 0.05f)
        // Sąsiednie miejsca siatki nie mogą się rwać.
        for (y in 0 until DepthLayers.FIELD_H - 1) for (x in 0 until DepthLayers.FIELD_W - 1) {
            val i = y * DepthLayers.FIELD_W + x
            assertTrue(kotlin.math.abs(field[i] - field[i + 1]) < 0.7f && kotlin.math.abs(field[i] - field[i + DepthLayers.FIELD_W]) < 0.7f)
        }
    }

    /** Na ciemnym, wysokim zdjęciu sieć widziała tylko jasną głowę. Dolny kadr pokazuje całą postać, o ile jej nie ucina. */
    @Test
    fun betterViewOfTheSubjectWins() {
        val n = 40
        val headOnly = FloatArray(n * n) { if (it / n in 15..18 && it % n in 18..22) 1f else if (it / n in 19..25 && it % n in 12..24) 0.3f else 0f }
        val wholeBody = FloatArray(n * n) { if (it / n in 8..34 && it % n in 12..24) 1f else 0f }
        val cutBody = FloatArray(n * n) { if (it / n < 34 && it % n in 12..24) 1f else 0f }
        val first = DepthLayers.score(headOnly, n, n, cutTop = false)
        assertTrue(DepthLayers.score(wholeBody, n, n, cutTop = true) > first + 0.02f)
        assertTrue("ucięta postać przegrywa", DepthLayers.score(cutBody, n, n, cutTop = true) < 0f)
        val placed = DepthLayers.lowerInWhole(FloatArray(n * n) { 1f }, n, n)
        assertEquals("nad kadrem nic nie ma", 0f, placed[0], 0f)
        assertEquals(1f, placed.last(), 0.001f)
        assertEquals("jasnych zdjęć nie zmienia", 1f, DepthLayers.lift(0.5f), 0f)
        assertEquals(0.5f, DepthLayers.lift(0.05f), 0f)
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
        assertFalse("niepewna maska maże zdjęcie", DepthLayers.hasSubject(FloatArray(100) { if (it < 10) 1f else if (it < 40) 0.3f else 0f }))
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
