package app.nivert.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.SystemClock
import android.util.Log
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.abs

/** Które zdjęcie pokazuje ramka i od kiedy. Przeżywa odejście strony z ekranu i wyjście z launchera. */
class PhotoTurn(private var since: Long) {
    private var file: String? = null

    /** Zdjęcie przewinięte na całym ekranie, czeka na ramkę. */
    var asked by mutableStateOf<String?>(null)

    /** Zdjęcie jest na całym ekranie, więc ramka pod nim nie zmienia się sama. */
    var isOpen by mutableStateOf(false)

    fun show(name: String) {
        if (file == name) return
        changed(name, SystemClock.elapsedRealtime())
        asked = name
    }

    fun indexIn(files: List<String>): Int = files.indexOf(file).coerceAtLeast(0)

    fun changed(name: String, now: Long) {
        file = name
        since = now
    }

    /** Ile jeszcze czekać. Po powrocie na pulpit chwilę dłużej, żeby zmianę było widać. */
    fun untilNext(now: Long, every: Long): Long = (since + every - now).coerceIn(SETTLE_MS, every)

    companion object {
        const val SETTLE_MS = 1_200L
        private val turns = HashMap<String, PhotoTurn>()

        /** Główny wątek. [widget]: rozmiar ramki, bo każda zmienia zdjęcia osobno. */
        fun of(widget: String, now: Long): PhotoTurn = turns.getOrPut(widget) { PhotoTurn(now) }
    }
}

/** Co ile zmienia się zdjęcie: cztery gotowe czasy i dłuższa lista pod „Własny”. */
object PhotoPace {
    const val DEFAULT = 45
    val PRESETS = listOf(15, 30, 45, 60)
    val STEPS = listOf(5, 10, 15, 20, 25, 30, 40, 45, 50, 60, 90, 120, 180, 300, 600, 900, 1_800, 3_600)

    /** Miejsce na suwaku; czas spoza listy trafia na najbliższy. */
    fun step(seconds: Int): Int = STEPS.indices.minBy { abs(STEPS[it] - seconds) }

    fun text(seconds: Int): String = when {
        seconds <= 60 -> "$seconds s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }
}

object PhotoWidgetHub {
    private val bitmapCache = object : LruCache<String, ImageBitmap>(10) {}

    /** W ramce widać mniejszą wersję, a zapisana wystarcza na cały ekran. */
    private const val SAVED_SIDE = 1_600
    private const val SHOWN_SIDE = 960
    private const val LARGE_SIDE = 2_400
    private const val THUMB_SIDE = 220
    private const val PREVIEW_SIDE = 720

    private fun photosDir(context: Context): File =
        File(context.applicationContext.filesDir, "photo_widget").apply { mkdirs() }

    suspend fun savePhotosFromUris(
        context: Context,
        uris: List<Uri>
    ): List<String> = withContext(Dispatchers.IO) {
        val saved = mutableListOf<String>()
        val cr = context.applicationContext.contentResolver
        val dir = photosDir(context)

        for (uri in uris) {
            try {
                val finalBmp = decode(ImageDecoder.createSource(cr, uri), SAVED_SIDE) ?: continue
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

    /** Nazwa pliku z albumu albo adres zdjęcia z folderu [PhotoFolder]. */
    private fun source(context: Context, name: String): ImageDecoder.Source? =
        if (name.startsWith("content://")) ImageDecoder.createSource(context.contentResolver, Uri.parse(name))
        else File(photosDir(context), name).takeIf { it.exists() }?.let { ImageDecoder.createSource(it) }

    /** Zmniejsza od razu przy czytaniu i obraca tak, jak zapisał to aparat. */
    private fun decode(source: ImageDecoder.Source, side: Int): Bitmap? = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        val most = maxOf(info.size.width, info.size.height)
        if (most > side) {
            d.setTargetSize((info.size.width * side / most).coerceAtLeast(1), (info.size.height * side / most).coerceAtLeast(1))
        }
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    /** Miniatura do listy w Ustawieniach. */
    suspend fun loadThumb(context: Context, name: String): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            source(context, name)?.let { decode(it, THUMB_SIDE) }?.asImageBitmap()
        } catch (e: IOException) {
            Log.w("Nivert/Photos", "loadThumb: błąd pominięty", e)
            null
        }
    }

    /** Zdjęcie do podglądu efektów: mniejsze niż w ramce, ale ostre na pół szerokości ekranu. */
    suspend fun loadPreview(context: Context, name: String): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            source(context, name)?.let { decode(it, PREVIEW_SIDE) }?.asImageBitmap()
        } catch (e: IOException) {
            Log.w("Nivert/Photos", "loadPreview: błąd pominięty", e)
            null
        } catch (e: SecurityException) {
            Log.w("Nivert/Photos", "loadPreview: brak dostępu do folderu", e)
            null
        }
    }

    /** Kopia zapasowa mieści tylko część dużego albumu, więc po jej wczytaniu zostają zdjęcia, które naprawdę są. */
    fun existing(context: Context, names: List<String>): List<String> {
        val dir = photosDir(context)
        return names.filter { File(dir, it).exists() }
    }

    suspend fun loadPhoto(context: Context, fileName: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (fileName.isBlank()) return@withContext null
        synchronized(bitmapCache) {
            bitmapCache.get(fileName)?.let { return@withContext it }
        }
        try {
            val bmp = decode(source(context, fileName) ?: return@withContext null, SHOWN_SIDE) ?: return@withContext null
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

    /** Na cały ekran. Bez pamięci podręcznej, bo zajmuje kilkanaście megabajtów. */
    suspend fun loadLarge(context: Context, name: String): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            source(context, name)?.let { decode(it, LARGE_SIDE) }?.asImageBitmap()
        } catch (e: Exception) {
            Log.w("Nivert/Photos", "loadLarge: błąd pominięty", e)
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
