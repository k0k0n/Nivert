package app.nivert.launcher

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Jasność tapety systemowej liczona prawdziwym kodem Androida. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pl")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperBrightnessTest {
    private fun gray(level: (Float) -> Float): WallpaperColors {
        val side = 112
        val pixels = IntArray(side * side) { i ->
            val v = (level(i / (side * side - 1f)) * 255).toInt().coerceIn(0, 255)
            Color.rgb(v, v, v)
        }
        return WallpaperColors.fromBitmap(Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888))
    }

    private fun isLight(colors: WallpaperColors) = wallpaperColorsToPalette(colors, adaptiveEnabled = true).isLightWallpaper

    @Test
    fun darkBlackAndWhitePhotoKeepsWhiteLabels() {
        // Większość kadru ciemna, a kilka jasnych plam wystarcza, żeby system podał jasny kolor główny.
        val photo = gray { it * it * it }
        assertTrue("zdjęcie ma mylić głównym kolorem", photo.primaryColor.luminance() > 0.66f)
        assertFalse(isLight(photo))
    }

    @Test
    fun brightPhotoGetsDarkLabels() = assertTrue(isLight(gray { 0.90f + it * 0.1f }))

    @Test
    fun liveWallpaperWithoutMeasurementFallsBackToItsMainColor() {
        assertTrue(isLight(WallpaperColors(Color.valueOf(Color.WHITE), null, null)))
        assertFalse(isLight(WallpaperColors(Color.valueOf(Color.BLACK), null, null)))
    }
}
