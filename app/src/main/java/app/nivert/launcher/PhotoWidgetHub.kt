package app.nivert.launcher

import android.util.Log
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object PhotoWidgetHub {
    private val bitmapCache = object : LruCache<String, ImageBitmap>(10) {}

    private fun photosDir(context: Context): File =
        File(context.applicationContext.filesDir, "photo_widget").apply { mkdirs() }

    suspend fun savePhotosFromUris(
        context: Context,
        uris: List<Uri>
    ): List<String> = withContext(Dispatchers.IO) {
        val saved = mutableListOf<String>()
        val cr = context.applicationContext.contentResolver
        val dir = photosDir(context)

        for (uri in uris.take(12)) {
            try {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
                val rawW = boundsOpts.outWidth
                val rawH = boundsOpts.outHeight
                if (rawW <= 0 || rawH <= 0) continue

                var sample = 1
                while ((rawW / sample) > 1080 || (rawH / sample) > 1080) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = cr.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: continue

                val maxSide = maxOf(decoded.width, decoded.height).coerceAtLeast(1)
                val finalBmp = if (maxSide > 960) {
                    val scale = 960f / maxSide.toFloat()
                    val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                    val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(decoded, w, h, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

                val fileName = "photo_${UUID.randomUUID().toString().take(10)}.jpg"
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { fos ->
                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                    fos.flush()
                }
                finalBmp.recycle()
                saved.add(fileName)
            } catch (e: Exception) {
                Log.w("Nivert/Photos", "savePhotosFromUris: błąd pominięty", e)
            }
        }
        saved
    }

    suspend fun loadPhoto(context: Context, fileName: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (fileName.isBlank()) return@withContext null
        synchronized(bitmapCache) {
            bitmapCache.get(fileName)?.let { return@withContext it }
        }
        try {
            val file = File(photosDir(context), fileName)
            if (!file.exists()) return@withContext null
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
            val img = bmp.asImageBitmap()
            synchronized(bitmapCache) {
                bitmapCache.put(fileName, img)
            }
            img
        } catch (e: Exception) {
            Log.w("Nivert/Photos", "loadPhoto: błąd pominięty", e)
            null
        }
    }

    fun deletePhotos(context: Context, fileNames: List<String>) {
        val dir = photosDir(context)
        for (name in fileNames) {
            synchronized(bitmapCache) { bitmapCache.remove(name) }
            try {
                val f = File(dir, name)
                if (f.exists()) f.delete()
            } catch (e: Exception) {
                Log.w("Nivert/Photos", "deletePhotos: błąd pominięty", e)
            }
        }
    }
}
