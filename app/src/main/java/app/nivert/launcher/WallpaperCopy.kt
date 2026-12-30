package app.nivert.launcher

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.max

/**
 * Kopia tapety dla brzegu szkła. Android nie daje launcherowi obrazu tapety, więc zdjęcie wybiera się w Nivert:
 * ustawiamy je jako tapetę i zachowujemy pomniejszone. Numer tapety w nazwie pliku mówi, czy na pulpicie wciąż
 * jest to samo zdjęcie. Katalog bez kopii zapasowej: zdjęcie nie wychodzi z telefonu.
 */
internal object WallpaperCopy {
    private const val TAG = "Nivert/Tapeta"

    /** Brzeg i tak jest wygięty i pod szkłem, a połowa rozmiaru to cztery razy mniej pamięci. */
    private const val SHRINK = 2

    private val _photo = MutableStateFlow<Bitmap?>(null)
    val photo: StateFlow<Bitmap?> = _photo.asStateFlow()
    private val lock = Mutex()

    private val _checked = MutableStateFlow(false)

    /** Czy wiadomo już na pewno, że zdjęcie jest albo go nie ma. */
    val checked: StateFlow<Boolean> = _checked.asStateFlow()

    /** Zdjęcie wczytuje się w tle, a kolor napisów musi być znany od pierwszej klatki. */
    fun saved(context: Context): Boolean = dir(context).listFiles()?.any { idOf(it.name) != null } == true

    private val _tone = MutableStateFlow<PhotoTone?>(null)

    /** Jasność zdjęcia. Zapisana, bo podpisy ikon potrzebują jej, zanim zdjęcie się wczyta. */
    val tone: StateFlow<PhotoTone?> = _tone.asStateFlow()

    fun loadTone(context: Context) {
        if (_tone.value == null) _tone.value = PhotoTone.decode(prefs(context).getString(KEY_TONE, null))
    }

    private fun measure(context: Context, photo: Bitmap) {
        val tone = PhotoTone.of(photo)
        _tone.value = tone
        prefs(context).edit().putString(KEY_TONE, tone.encode()).apply()
    }

    private const val KEY_TONE = "jasnosc"
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nivert_tapeta", Context.MODE_PRIVATE)

    private fun dir(context: Context) = File(context.applicationContext.noBackupFilesDir, "tapeta")

    fun fileName(id: Int): String = "$id.jpg"

    fun idOf(name: String): Int? = name.removeSuffix(".jpg").toIntOrNull()

    fun canSet(context: Context): Boolean =
        WallpaperManager.getInstance(context).let { it.isWallpaperSupported && it.isSetWallpaperAllowed }

    /** Ustawia tapetę i kopię. Zwraca false, gdy telefon na to nie pozwolił albo zdjęcia nie da się odczytać. */
    suspend fun set(context: Context, uri: Uri, width: Int, height: Int): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val manager = WallpaperManager.getInstance(context)
                if (!canSet(context) || width <= 0 || height <= 0) return@withLock false
                val full = decode(context, uri, width, height)
                // Na pulpicie leży już ruchoma tapeta Niverta: zwykły obraz by ją wyrzucił, także z ekranu blokady.
                val id = if (LockWallpaper.onHome(context)) nextId(context) else {
                    val returned = manager.setBitmap(full, null, true, WallpaperManager.FLAG_SYSTEM)
                    manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM).takeIf { it > 0 } ?: returned
                }
                if (id <= 0) return@withLock false
                val small = Bitmap.createScaledBitmap(full, width / SHRINK, height / SHRINK, true)
                val folder = dir(context).apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                full.compress(folder, id)
                if (small !== full) full.recycle()
                File(folder, fileName(id)).outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                measure(context, small)
                _photo.value = small
                _checked.value = true
                DepthWallpaper.photoChanged()
                true
            } catch (e: Exception) {
                Log.w(TAG, "Nie udało się ustawić tapety", e)
                false
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Zdjęcie jest za duże", e)
                false
            }
        }
    }

    private const val FULL = "_pelna.jpg"

    /** Numer tapety na pulpicie. Ruchoma tapeta Niverta pokazuje to samo zdjęcie [saved], choć system nadał jej własny numer. */
    private fun currentId(context: Context, saved: Int): Int =
        if (LockWallpaper.onHome(context)) saved else WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM)

    private fun nextId(context: Context): Int = (dir(context).listFiles()?.maxOfOrNull { idOf(it.name) ?: 0 } ?: 0) + 1

    /** Zdjęcie w pełnym rozmiarze, do tapety z głębią. */
    private fun Bitmap.compress(folder: File, id: Int) {
        File(folder, "$id$FULL").outputStream().use { compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    /** Pełne zdjęcie, o ile dalej jest tapetą. Null także wtedy, gdy ustawiła je wersja, która zachowywała tylko małe. */
    suspend fun fullPhoto(context: Context): File? = lock.withLock {
        val file = dir(context).listFiles()?.firstOrNull { it.name.endsWith(FULL) } ?: return@withLock null
        val id = try {
            currentId(context, file.name.removeSuffix(FULL).toIntOrNull() ?: 0)
        } catch (e: Exception) {
            Log.w(TAG, "Nie da się sprawdzić tapety", e)
            0
        }
        file.takeIf { id > 0 && it.name == "$id$FULL" }
    }

    /** Wczytuje kopię, jeśli na pulpicie wciąż jest tapeta z Nivert. Zmieniona poza Nivert kasuje kopię. */
    suspend fun refresh(context: Context, enabled: Boolean) {
        if (!enabled) {
            _photo.value = null
            return
        }
        withContext(Dispatchers.IO) {
            lock.withLock {
                val file = dir(context).listFiles()?.firstOrNull { idOf(it.name) != null }
                if (file == null) {
                    _photo.value = null
                    _checked.value = true
                    return@withLock
                }
                val id = try {
                    currentId(context, idOf(file.name) ?: 0)
                } catch (e: Exception) {
                    Log.w(TAG, "Nie da się sprawdzić tapety", e)
                    0
                }
                when {
                    id <= 0 -> _photo.value = null
                    id != idOf(file.name) -> {
                        dir(context).listFiles()?.forEach { it.delete() }
                        _photo.value = null
                    }
                    _photo.value == null -> _photo.value = BitmapFactory.decodeFile(file.path)?.also { measure(context, it) }
                }
                _checked.value = true
            }
        }
    }

    /** Zdjęcie w rozmiarze ekranu, przycięte do środka. ImageDecoder sam obraca zdjęcia z aparatu. */
    private fun decode(context: Context, uri: Uri, width: Int, height: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val fit = WallpaperFit.cover(info.size.width, info.size.height, width, height)
            decoder.setTargetSize(fit.width, fit.height)
            decoder.crop = android.graphics.Rect(fit.left, fit.top, fit.left + width, fit.top + height)
        }

    /**
     * Android trzyma tapetę na pulpicie lekko powiększoną (oddala ją dopiero pod panelem powiadomień).
     * Bez tego kopia rozjeżdżałaby się z nią przy brzegach ekranu.
     */
    val systemZoom: Float by lazy {
        try {
            val res = Resources.getSystem()
            val id = res.getIdentifier("config_wallpaperMaxScale", "dimen", "android")
            WallpaperFit.zoom(if (id == 0) 1f else res.getFloat(id))
        } catch (e: Exception) {
            Log.w(TAG, "Brak informacji o powiększeniu tapety", e)
            1f
        }
    }
}

/** Jak jasne jest zdjęcie pod ikonami ([body]) i pod paskiem stanu ([top]), od 0 do 1. */
internal data class PhotoTone(val body: Float, val top: Float) {
    /** Czy podpisy ikon mają być ciemne. Na średnio jasnym zdjęciu biały tekst z cieniem czyta się lepiej. */
    val lightBody: Boolean get() = body > LIGHT
    val lightTop: Boolean get() = top > LIGHT

    fun encode(): String = "$body;$top"

    companion object {
        const val LIGHT = 0.62f
        private const val COLS = 24
        private const val ROWS = 60

        /** Pasek stanu zajmuje mniej więcej tyle wierszy siatki. */
        private const val TOP_ROWS = 3

        fun of(photo: Bitmap): PhotoTone {
            val small = Bitmap.createScaledBitmap(photo, COLS, ROWS, true)
            val pixels = IntArray(COLS * ROWS)
            small.getPixels(pixels, 0, COLS, 0, 0, COLS, ROWS)
            if (small !== photo) small.recycle()
            return of(pixels, COLS)
        }

        fun of(pixels: IntArray, cols: Int): PhotoTone {
            fun mean(range: IntRange): Float =
                range.sumOf { luma(pixels[it]).toDouble() }.toFloat() / (range.last - range.first + 1)
            val top = (TOP_ROWS * cols).coerceAtMost(pixels.size)
            return PhotoTone(body = mean(pixels.indices), top = mean(0 until top))
        }

        private fun luma(argb: Int): Float =
            (0.2126f * (argb shr 16 and 0xFF) + 0.7152f * (argb shr 8 and 0xFF) + 0.0722f * (argb and 0xFF)) / 255f

        fun decode(text: String?): PhotoTone? {
            val parts = text?.split(';')?.mapNotNull { it.toFloatOrNull()?.takeIf { v -> v in 0f..1f } }
            return if (parts?.size == 2) PhotoTone(parts[0], parts[1]) else null
        }
    }
}

internal object WallpaperFit {
    class Cover(val width: Int, val height: Int, val left: Int, val top: Int)

    /** Najmniejszy rozmiar zdjęcia, który zakryje cały ekran, i wycięcie ze środka. */
    fun cover(photoWidth: Int, photoHeight: Int, width: Int, height: Int): Cover {
        val scale = max(width.toDouble() / photoWidth, height.toDouble() / photoHeight)
        val w = max(width, ceil(photoWidth * scale - 0.001).toInt())
        val h = max(height, ceil(photoHeight * scale - 0.001).toInt())
        return Cover(w, h, (w - width) / 2, (h - height) / 2)
    }

    /** Dziwna wartość od producenta nie może rozciągnąć obrazu. */
    fun zoom(value: Float): Float = if (value in 1f..1.3f) value else 1f

    /** Kopia pasuje tylko do ekranu o tych samych proporcjach (składany telefon, podzielony ekran). */
    fun matches(photoWidth: Int, photoHeight: Int, width: Float, height: Float): Boolean =
        photoWidth > 0 && photoHeight > 0 && width > 0f && height > 0f &&
            kotlin.math.abs(photoWidth * height / (photoHeight * width) - 1f) < 0.02f

    /** Brzeg wraca dopiero, gdy pulpit stoi na swoim miejscu, bo tylko wtedy pokrywa się z tapetą. */
    fun strength(homeScale: Float, blur: Float, editing: Float): Float {
        val still = 1f - kotlin.math.abs(homeScale - 1f) / 0.012f
        return minOf(still, 1f - blur * 4f, 1f - editing).coerceIn(0f, 1f)
    }
}
