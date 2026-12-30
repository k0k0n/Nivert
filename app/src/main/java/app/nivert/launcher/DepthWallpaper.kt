package app.nivert.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.pow

// Tapeta z głębią: Nivert rysuje zdjęcie sam, nad tapetą systemu i pod ikonami. Tylko tak szkło kart może jechać razem z nim,
// a postać z przodu może zasłonić zegar.

/** Warstwy na ekran i ich pomniejszone wersje do szkła kart. [front] = null, gdy na zdjęciu nie ma wyraźnej postaci. */
internal class DepthPhoto(
    val id: Int, val back: Bitmap, val front: Bitmap?,
    val smallBack: Bitmap, val smallFront: Bitmap?,
    /** Które miejsca tła jadą razem z postacią, zob. [DepthLayers.field]. */
    val field: FloatArray?,
    /** Maska w siatce [COVER_W]×[COVER_H], do sprawdzania, co postać zasłania. */
    val cover: FloatArray?
) {
    companion object {
        const val COVER_W = 45
        const val COVER_H = 96
    }
}

internal object DepthWallpaper {
    sealed interface Status {
        data object Off : Status
        /** Nie ma pełnego zdjęcia: tapety nie ustawił Nivert albo zrobiła to starsza wersja. */
        data object NeedsPhoto : Status
        data object Preparing : Status
        class Ready(val photo: DepthPhoto) : Status
    }

    private const val TAG = "Nivert/Glebia"
    private const val BACK = "_tlo3.jpg"
    private const val FRONT = "_przod3.webp"
    private const val FIELD = "_pole3"
    private const val NOTHING = "_brak3"
    private const val SMALL = 2
    private val lock = Mutex()
    private val _status = MutableStateFlow<Status>(Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _changes = MutableStateFlow(0)

    /** Rośnie, gdy ekran blokady ma wczytać warstwy od nowa: inne zdjęcie albo inny tryb. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("nivert_glebia", Context.MODE_PRIVATE)

    /** Ekran blokady działa także bez launchera, więc tryb musi być zapisany osobno. */
    fun choose(context: Context, mode: WallpaperDepth) {
        if (prefs(context).getString("tryb", null) == mode.name) return
        prefs(context).edit().putString("tryb", mode.name).apply()
        _changes.value++
    }

    fun chosen(context: Context): WallpaperDepth =
        WallpaperDepth.entries.find { it.name == prefs(context).getString("tryb", null) } ?: WallpaperDepth.STILL

    /** Warstwy dla ekranu blokady: te same co na pulpicie, a gdy pulpit ich nie trzyma, prosto z dysku. */
    suspend fun forLock(context: Context): DepthPhoto? = withContext(Dispatchers.IO) {
        val file = WallpaperCopy.fullPhoto(context) ?: return@withContext null
        val id = file.name.substringBefore('_').toInt()
        val full = chosen(context) == WallpaperDepth.FULL
        val ready = (_status.value as? Status.Ready)?.photo
        try {
            if (ready?.id == id && (ready.front != null || !full)) ready else read(file, id, full)
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Ekran blokady bez zdjęcia", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Za mało pamięci na ekran blokady", e)
            null
        }
    }

    /** Woła się przy każdym powrocie na pulpit. Gotowe warstwy są na dysku, a postać wycinana jest raz na zdjęcie. */
    suspend fun load(context: Context, mode: WallpaperDepth) {
        if (mode == WallpaperDepth.STILL || !lensSupported()) {
            _status.value = Status.Off
            return
        }
        withContext(Dispatchers.Default) {
            lock.withLock {
                val file = WallpaperCopy.fullPhoto(context)
                if (file == null) {
                    _status.value = Status.NeedsPhoto
                    return@withLock
                }
                val id = file.name.substringBefore('_').toInt()
                val full = mode == WallpaperDepth.FULL
                val now = (_status.value as? Status.Ready)?.photo
                if (now?.id == id && (now.front != null) == (full && !File(file.parentFile, "$id$NOTHING").exists())) return@withLock
                try {
                    if (full && !File(file.parentFile, "$id$BACK").exists() && !File(file.parentFile, "$id$NOTHING").exists()) {
                        _status.value = Status.Preparing
                        split(context, file, id)
                        _changes.value++
                    }
                    _status.value = Status.Ready(read(file, id, full))
                } catch (e: CancellationException) {
                    if (_status.value == Status.Preparing) _status.value = Status.Off
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Nie udało się przygotować tapety", e)
                    _status.value = Status.NeedsPhoto
                } catch (e: OutOfMemoryError) {
                    Log.w(TAG, "Za mało pamięci na warstwy tapety", e)
                    _status.value = Status.Off
                }
            }
        }
    }

    private fun read(file: File, id: Int, full: Boolean): DepthPhoto {
        fun open(from: File) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(from)) // Od razu w pamięci karty graficznej.
        fun small(from: File) = BitmapFactory.decodeFile(from.path, BitmapFactory.Options().apply { inSampleSize = SMALL })
        val backFile = File(file.parentFile, "$id$BACK").takeIf { full && it.exists() } ?: file
        val frontFile = File(file.parentFile, "$id$FRONT").takeIf { full && it.exists() }
        val smallFront = frontFile?.let(::small)
        return DepthPhoto(id, open(backFile), frontFile?.let(::open), small(backFile), smallFront, if (frontFile == null) null else readField(File(file.parentFile, "$id$FIELD")), smallFront?.let(::coverOf))
    }

    private fun readField(from: File): FloatArray = from.inputStream().buffered().use { file ->
        java.io.DataInputStream(file).run { FloatArray(DepthLayers.FIELD_W * DepthLayers.FIELD_H) { readFloat() } }
    }

    private fun coverOf(front: Bitmap): FloatArray {
        val tiny = Bitmap.createScaledBitmap(front, DepthPhoto.COVER_W, DepthPhoto.COVER_H, true)
        val pixels = IntArray(tiny.width * tiny.height)
        tiny.getPixels(pixels, 0, tiny.width, 0, 0, tiny.width, tiny.height)
        return FloatArray(pixels.size) { (pixels[it] ushr 24) / 255f }
    }

    fun photoChanged() {
        _changes.value++
    }

    /** Dzieli zdjęcie na postać i tło z domalowanym miejscem po niej. Trwa kilka sekund. */
    private suspend fun split(context: Context, file: File, id: Int) {
        val dir = file.parentFile
        val photo = BitmapFactory.decodeFile(file.path) ?: error("Zdjęcie się nie wczytało")
        val scope = currentCoroutineContext()
        val net = context.resources.openRawResource(R.raw.pierwszy_plan).use(PhotoCutout::read)
        val layers = split(photo, net) { !scope.isActive }
        if (!scope.isActive) throw CancellationException()
        if (layers == null) {
            File(dir, "$id$NOTHING").createNewFile()
            return
        }
        @Suppress("DEPRECATION")
        val webp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        File(dir, "$id$FRONT").outputStream().use { layers.front.compress(webp, 92, it) }
        java.io.DataOutputStream(File(dir, "$id$FIELD").outputStream().buffered()).use { out -> layers.field.forEach(out::writeFloat) }
        // Tło na końcu: jest znakiem, że obie warstwy są zapisane w całości.
        val part = File(dir, "$id$BACK.czesc")
        part.outputStream().use { layers.back.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        part.renameTo(File(dir, "$id$BACK"))
    }

    /**
     * Sieć widzi kwadrat, więc wysoka tapeta jest dla niej mocno ściśnięta. Gdy na całym zdjęciu postać wychodzi słabo,
     * dostaje jeszcze same dolne dwie trzecie, gdzie postać zwykle stoi, i wygrywa lepsza maska.
     */
    private fun findSubject(photo: Bitmap, net: PhotoCutout, stopped: () -> Boolean): FloatArray? {
        val n = PhotoCutout.SIZE
        fun look(top: Int): FloatArray? {
            val part = if (top == 0) photo else Bitmap.createBitmap(photo, 0, top, photo.width, photo.height - top)
            val small = Bitmap.createScaledBitmap(part, n, n, true)
            val p = IntArray(n * n)
            small.getPixels(p, 0, n, 0, 0, n, n)
            val light = p.sumOf { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) } / (765f * n * n)
            val curve = DepthLayers.lift(light)
            val lifted = FloatArray(256) { (it / 255f).pow(curve) }
            return net.mask(FloatArray(3 * n * n) { lifted[p[it % (n * n)] shr 16 - 8 * (it / (n * n)) and 0xFF] }, stopped)
        }
        val whole = look(0) ?: return null
        val asWhole = DepthLayers.scale(whole, n, n, DepthLayers.MASK_W, DepthLayers.MASK_H)
        val first = DepthLayers.score(whole, n, n, cutTop = false)
        if (first > CLEAR) return asWhole
        val lower = look((photo.height * DepthLayers.LOWER).toInt()) ?: return null
        return if (DepthLayers.score(lower, n, n, cutTop = true) > first + 0.02f) DepthLayers.lowerInWhole(lower, n, n) else asWhole
    }

    /** Tak wyraźnej postaci nie trzeba szukać drugi raz. */
    private const val CLEAR = 0.25f

    internal class Split(val back: Bitmap, val front: Bitmap, val field: FloatArray)

    /** Null, gdy na zdjęciu nie ma czego wyciąć. */
    internal fun split(photo: Bitmap, net: PhotoCutout, stopped: () -> Boolean = { false }): Split? {
        fun planes(w: Int, h: Int): Array<FloatArray> {
            val small = Bitmap.createScaledBitmap(photo, w, h, true)
            val p = IntArray(w * h)
            small.getPixels(p, 0, w, 0, 0, w, h)
            if (small !== photo) small.recycle()
            return Array(3) { c -> FloatArray(w * h) { (p[it] shr 16 - 8 * c and 0xFF) / 255f } }
        }
        val mask = findSubject(photo, net, stopped) ?: return null
        if (!DepthLayers.hasSubject(mask)) return null

        val w = photo.width; val h = photo.height
        val mw = w / 2; val mh = h / 2
        val rgb = planes(mw, mh)
        val luma = FloatArray(mw * mh) { 0.30f * rgb[0][it] + 0.59f * rgb[1][it] + 0.11f * rgb[2][it] }
        val alpha = DepthLayers.refine(DepthLayers.scale(mask, DepthLayers.MASK_W, DepthLayers.MASK_H, mw, mh), luma, mw, mh)

        val fw = w / 6; val fh = h / 6
        val small = planes(fw, fh)
        val hole = DepthLayers.grow(DepthLayers.scale(alpha, mw, mh, fw, fh), fw, fh, r = fw / 45)
        DepthLayers.fill(small, hole, fw, fh)
        val soft = DepthLayers.box(FloatArray(fw * fh) { if (hole[it]) 1f else 0f }, fw, fh, 1)

        // Gdzie całe otoczenie jedzie razem z postacią, nic się nie odsłania, więc zostaje tam ostre zdjęcie.
        // Przy zewnętrznej krawędzi tło już się rozjeżdża i bez domalowania widać by było ducha postaci.
        val field = DepthLayers.field(mask, DepthLayers.MASK_W, DepthLayers.MASK_H)
        val together = FloatArray(fw * fh) {
            if (DepthLayers.at(field, DepthLayers.FIELD_W, DepthLayers.FIELD_H, (it % fw + 0.5f) / fw, (it / fw + 0.5f) / fh) > 0.94f) 1f else 0f
        }
        val around = DepthLayers.box(together, fw, fh, fw / 13)
        val kept = DepthLayers.box(FloatArray(fw * fh) { if (around[it] > 0.99f) 1f else 0f }, fw, fh, 2)
        for (i in soft.indices) soft[i] *= 1f - kept[i]

        val back = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val front = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = IntArray(w)
        val over = IntArray(w)
        for (y in 0 until h) {
            photo.getPixels(row, 0, w, 0, y, w, 1)
            val fy = (y + 0.5f) / h
            for (x in 0 until w) {
                val fx = (x + 0.5f) / w
                val color = row[x]
                over[x] = (DepthLayers.at(alpha, mw, mh, fx, fy) * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24 or (color and 0xFFFFFF)
                val painted = DepthLayers.at(soft, fw, fh, fx, fy)
                if (painted > 0f) {
                    var mixed = 0xFF
                    for (c in 0 until 3) {
                        val was = (color shr 16 - 8 * c and 0xFF).toFloat()
                        val now = DepthLayers.at(small[c], fw, fh, fx, fy) * 255f
                        mixed = mixed shl 8 or (was + (now - was) * painted + 0.5f).toInt().coerceIn(0, 255)
                    }
                    row[x] = mixed
                }
            }
            back.setPixels(row, 0, w, 0, y, w, 1)
            front.setPixels(over, 0, w, 0, y, w, 1)
        }
        return Split(back, front, field)
    }
}

/** Gdzie teraz jest jedna warstwa zdjęcia względem miejsca, w którym rysuje ją system. */
internal class PhotoPlace(val zoom: Float, val x: Float, val y: Float) {
    companion object { val Still = PhotoPlace(1f, 0f, 0f) }
}

/** Ruch warstw na tę klatkę. Czytać tylko przy rysowaniu. */
@Stable
internal class DepthMotion(private val tilt: State<TiltState>, private val seen: () -> Float) {
    var photo by mutableStateOf<DepthPhoto?>(null)

    /** Zapas zdjęcia za brzegiem ekranu. Rośnie po wejściu na pulpit, więc zdjęcie nie przeskakuje względem tapety systemu. */
    private fun zoom() = 1f + ROOM * seen().coerceIn(0f, 1f)

    fun back(size: Size, density: Density): PhotoPlace = place(size, density, -BACK_DP)
    fun front(size: Size, density: Density): PhotoPlace = place(size, density, FRONT_DP)

    private fun place(size: Size, density: Density, reach: Float): PhotoPlace = with(density) {
        val zoom = zoom()
        val room = (zoom - 1f) / 2f
        val shown = (zoom - 1f) / ROOM
        val x = (tilt.value.x * reach.dp.toPx() * shown).coerceIn(-size.width * room, size.width * room)
        val y = (tilt.value.y * reach.dp.toPx() * shown).coerceIn(-size.height * room, size.height * room)
        PhotoPlace(zoom, x, y)
    }

    companion object {
        private const val ROOM = 0.09f
        const val FULL_ZOOM = 1f + ROOM
        private const val BACK_DP = 14f
        private const val FRONT_DP = 7f
    }
}

/** Postać do narysowania nad zegarem. Null poza stronami pulpitu i bez Efektu 3D. */
@Stable
internal class DepthFront(
    val motion: DepthMotion,
    val seen: () -> Float,
    val screen: () -> Size,
    /** Cyfry zegara, który może się schować za postacią, i cała jego karta. */
    val digits: LayoutAnchor = LayoutAnchor(),
    val card: LayoutAnchor = LayoutAnchor()
) {
    /** Zmienia się z miejscem i rozmiarem cyfr. Bez tego obraz zostawałby taki, jaki był przed ich ruchem. */
    var digitsAt by mutableStateOf(Rect.Zero)

    /** Osobny dla każdej karty: w krótkim stosie ten sam zegar bywa przez chwilę złożony dwa razy. */
    fun forCard(digits: LayoutAnchor, card: LayoutAnchor, cardSeen: () -> Float) = DepthFront(motion, { seen() * cardSeen() }, screen, digits, card)

    /** Jak mocno postać przechodzi przed zegarem: 0, gdy zasłoniłaby za dużo cyfr albo strona się rusza. */
    fun over(): Float {
        val cover = motion.photo?.cover ?: return 0f
        digitsAt
        val at = digits.place ?: return 0f
        val size = screen()
        if (size.minDimension < 1f) return 0f
        val covered = DepthLayers.covered(cover, DepthPhoto.COVER_W, DepthPhoto.COVER_H, at.left / size.width, at.top / size.height, at.right / size.width, at.bottom / size.height, zoom = WallpaperCopy.systemZoom * DepthMotion.FULL_ZOOM)
        return seen() * DepthLayers.overClock(covered)
    }
}

/** Tapeta z głębią dla stron pulpitu. */
internal val LocalDepthMotion = staticCompositionLocalOf<DepthMotion?> { null }

internal val LocalDepthFront = staticCompositionLocalOf<DepthFront?> { null }

private val layerPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

private fun DrawScope.layer(photo: Bitmap, screen: Size, place: PhotoPlace, matrix: Matrix, alpha: Float = 1f) =
    drawIntoCanvas { it.nativeCanvas.photoLayer(photo, screen, place, matrix, alpha) }

/** Rysuje warstwę tak, jak system rysuje tapetę: powiększoną od środka ekranu [screen]. */
internal fun android.graphics.Canvas.photoLayer(photo: Bitmap, screen: Size, place: PhotoPlace, matrix: Matrix, alpha: Float = 1f) {
    val scale = screen.width * WallpaperCopy.systemZoom / photo.width * place.zoom
    matrix.setScale(scale, scale)
    matrix.postTranslate(screen.width / 2f + place.x - photo.width / 2f * scale, screen.height / 2f + place.y - photo.height / 2f * scale)
    layerPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
    drawBitmap(photo, matrix, layerPaint)
}

/** Warstwy pod całym pulpitem. Szkło kart rysuje się zaraz po nich, więc od razu dostaje to samo przesunięcie. */
private const val CELLS_X = DepthLayers.FIELD_W - 1
private const val CELLS_Y = DepthLayers.FIELD_H - 1

/** Miejsce tła w punkcie [x], [y] zdjęcia (ułamki): między ruchem samego tła a ruchem postaci. */
internal fun DepthPhoto.placeAt(x: Float, y: Float, back: PhotoPlace, front: PhotoPlace): PhotoPlace {
    val with = field?.let { DepthLayers.at(it, DepthLayers.FIELD_W, DepthLayers.FIELD_H, x, y) } ?: return back
    return PhotoPlace(back.zoom, back.x + (front.x - back.x) * with, back.y + (front.y - back.y) * with)
}

/** Tło rozpięte na siatce: tam, gdzie styka się z postacią, nagina się za nią, zamiast się od niej odrywać. */
internal class BentPhoto {
    private val matrix = Matrix()
    private val points = FloatArray((CELLS_X + 1) * (CELLS_Y + 1) * 2)

    fun draw(canvas: android.graphics.Canvas, photo: DepthPhoto, screen: Size, back: PhotoPlace, front: PhotoPlace) {
        val field = photo.field ?: return canvas.photoLayer(photo.back, screen, back, matrix)
        val scale = WallpaperCopy.systemZoom * back.zoom
        val high = screen.width * photo.back.height / photo.back.width
        for (i in field.indices) {
            val u = (i % (CELLS_X + 1)) / CELLS_X.toFloat()
            val v = (i / (CELLS_X + 1)) / CELLS_Y.toFloat()
            points[2 * i] = screen.width / 2f + (u - 0.5f) * screen.width * scale + back.x + (front.x - back.x) * field[i]
            points[2 * i + 1] = screen.height / 2f + (v - 0.5f) * high * scale + back.y + (front.y - back.y) * field[i]
        }
        layerPaint.alpha = 255
        canvas.drawBitmapMesh(photo.back, CELLS_X, CELLS_Y, points, 0, null, 0, layerPaint)
    }
}

internal fun Modifier.depthWallpaper(motion: DepthMotion, backGlass: () -> List<RimPen?>, frontGlass: () -> Pair<RimPen, RimPen>?): Modifier {
    val matrix = Matrix()
    val bent = BentPhoto()
    return drawBehind {
        val photo = motion.photo?.takeIf { WallpaperFit.matches(it.back.width, it.back.height, size.width, size.height) }
        val back = if (photo == null) PhotoPlace.Still else motion.back(size, this)
        val front = if (photo == null) PhotoPlace.Still else motion.front(size, this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val screen = size
            backGlass().forEach { it?.place = { card -> photo?.placeAt(card.center.x / screen.width, card.center.y / screen.height, back, front) ?: back } }
            frontGlass()?.run { first.place = { front }; second.place = { front } }
        }
        if (photo == null) return@drawBehind
        drawIntoCanvas { bent.draw(it.nativeCanvas, photo, size, back, front) }
        photo.front?.let { layer(it, size, front, matrix) }
    }
}

/** Cyfry zegara na pulpicie: to, co na zdjęciu jest z przodu, przechodzi także przed nimi. Data i reszta karty zostają na wierzchu. */
internal fun Modifier.behindSubject(front: DepthFront?): Modifier {
    if (front?.motion?.photo?.cover == null) return this
    val matrix = Matrix()
    return then(front.digits.modifier).onGloballyPositioned { front.digits.place?.let { at -> front.digitsAt = at } }.drawWithContent {
        drawContent()
        val card = front.card.place ?: return@drawWithContent
        subject(front, front.digits, matrix) { card }
    }
}

/** Karta takiego zegara. W stosie postać przechodzi też przez wystający brzeg [lip] następnej karty, więc nie jest ucięta. [raised] = o ile wysokości karta jest jeszcze nad swoim miejscem. */
internal fun Modifier.subjectOverLip(front: DepthFront?, lip: Dp, raised: () -> Float): Modifier {
    if (front?.motion?.photo?.cover == null) return this
    if (lip <= 0.dp) return then(front.card.modifier)
    val matrix = Matrix()
    return then(front.card.modifier).drawWithContent {
        drawContent()
        subject(front, front.card, matrix) { own -> Rect(own.left, own.bottom, own.right, own.bottom + (lip.toPx() / size.height + raised().coerceAtLeast(0f)) * own.height) }
    }
}

/** Postać dokładnie tam, gdzie jest na tapecie, przycięta do [part] ekranu. [own] to miejsce rysującego pola. */
private inline fun DrawScope.subject(front: DepthFront, own: LayoutAnchor, matrix: Matrix, part: (Rect) -> Rect) {
    val picture = front.motion.photo?.front ?: return
    val screen = front.screen()
    val alpha = front.over()
    val at = own.place ?: return
    if (alpha <= 0.01f || at.width < 1f || at.height < 1f || screen.minDimension < 1f || !WallpaperFit.matches(picture.width, picture.height, screen.width, screen.height)) return
    val clip = part(at)
    val scale = size.width / at.width
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-at.left, -at.top)
        canvas.clipRect(clip)
        layer(picture, screen, front.motion.front(screen, this), matrix, alpha)
        canvas.restore()
    }
}

/** Czy strona stoi na środku. W ruchu postać chowa się za zegar, zanim karta odjedzie. */
internal fun stillPage(offset: Float): Float = (1f - abs(offset) * 7f).coerceIn(0f, 1f)
