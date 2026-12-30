package app.nivert.launcher

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.service.wallpaper.WallpaperService
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import app.nivert.launcher.LockWallpaper.Companion.drawDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/** Zdjęcie z głębią na ekranie blokady. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class LockWallpaperTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun systemFindsTheWallpaper() {
        val found = context.packageManager.queryIntentServices(Intent(WallpaperService.SERVICE_INTERFACE).setPackage(context.packageName), PackageManager.GET_META_DATA)
        val service = found.single().serviceInfo
        assertEquals(LockWallpaper::class.java.name, service.name)
        assertEquals("tylko system może ją uruchomić", "android.permission.BIND_WALLPAPER", service.permission)
        assertNotNull(service.loadXmlMetaData(context.packageManager, WallpaperService.SERVICE_META_DATA))
        assertNotNull(Robolectric.buildService(LockWallpaper::class.java).create().get().onCreateEngine())
        assertFalse("nikt jej jeszcze nie ustawił", LockWallpaper.onLock(context))
    }

    /** Warstwy zakrywają cały ekran przy każdym przechyle, a postać jest nad tłem. */
    @Test
    fun photoFillsTheScreenWhenThePhoneLeans() {
        val back = Bitmap.createBitmap(90, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val front = Bitmap.createBitmap(90, 200, Bitmap.Config.ARGB_8888).apply { for (y in 90 until 110) for (x in 35 until 55) setPixel(x, y, Color.RED) }
        val photo = DepthPhoto(1, back, front, back, front, FloatArray(DepthLayers.FIELD_W * DepthLayers.FIELD_H) { it % 5 / 4f }, null)
        val tilt = mutableStateOf(TiltState())
        for (size in listOf(Size(180f, 400f), Size(240f, 400f), Size(160f, 400f))) for (x in listOf(-1f, 0f, 1f)) {
            tilt.value = TiltState(x, x)
            val screen = Bitmap.createBitmap(size.width.toInt(), size.height.toInt(), Bitmap.Config.ARGB_8888)
            Canvas(screen).drawDepth(photo, DepthMotion(tilt) { 1f }, size, Density(1f), Matrix())
            for (px in listOf(1, screen.width - 2)) for (py in listOf(1, screen.height - 2)) assertEquals("$size $x róg $px $py", Color.BLUE, screen.getPixel(px, py))
            assertEquals(Color.RED, screen.getPixel(screen.width / 2, screen.height / 2))
        }
    }

    @Test
    fun leanReturnsToTheMiddleInTheHand() {
        val lean = PhoneLean()
        fun turned(angle: Float) = floatArrayOf(0f, sin(angle / 2f), 0f, kotlin.math.cos(angle / 2f))
        assertNull("pierwszy odczyt mówi tylko, jak telefon leży w dłoni", lean.read(turned(0f)))
        val first = lean.read(turned(0.3f))!!
        assertTrue(first.x > 0.5f)
        var later = first
        repeat(120) { later = lean.read(turned(0.3f))!! }
        assertEquals("ta pozycja staje się nowym środkiem", 0f, later.x, 0.05f)
        lean.reset()
        assertNull(lean.read(turned(0.3f)))
    }

    @Test
    fun chosenModeIsRemembered() {
        DepthWallpaper.choose(context, WallpaperDepth.FULL)
        val at = DepthWallpaper.changes.value
        assertEquals(WallpaperDepth.FULL, DepthWallpaper.chosen(context))
        DepthWallpaper.choose(context, WallpaperDepth.FULL)
        assertEquals("ten sam tryb nic nie wczytuje", at, DepthWallpaper.changes.value)
        DepthWallpaper.choose(context, WallpaperDepth.STILL)
        assertEquals(at + 1, DepthWallpaper.changes.value)
    }
}
