package app.nivert.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.findRootCoordinates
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
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

// Tapeta z głębią: Nivert rysuje zdjęcie sam, nad tapetą systemu i pod ikonami. Tylko tak szkło kart może jechać razem z nim,
// a postać z przodu może zasłonić zegar.

/** Warstwy na ekran i ich pomniejszone wersje do szkła kart. [front] = null, gdy na zdjęciu nie ma wyraźnej postaci. */
internal class DepthPhoto(
    val id: Int, val back: Bitmap, val front: Bitmap?,
    val smallBack: Bitmap, val smallFront: Bitmap?,
    /** Które miejsca tła jadą razem z postacią, zob. [DepthLayers.field]. */
    val field: FloatArray?,
    /** Maska w siatce [COVER_W]×[COVER_H], do sprawdzania, co postać zasłania. */
    val cover: FloatArray?,
    /** Jak czysto postać jest wycięta. Null tylko przy zdjęciach podstawionych w testach. */
    val cut: CutMap? = null
) {
    /** Czy ciemny napis zginąłby na postaci. */
    val isSubjectDark: Boolean by lazy {
        val tiny = Bitmap.createScaledBitmap(smallFront ?: return@lazy false, COVER_W, COVER_H, true)
        var sum = 0f
        var count = 0f
        for (y in 0 until COVER_H) for (x in 0 until COVER_W) {
            val p = tiny.getPixel(x, y)
            val a = (p ushr 24) / 255f
            sum += a * (0.30f * (p shr 16 and 0xFF) + 0.59f * (p shr 8 and 0xFF) + 0.11f * (p and 0xFF)) / 255f
            count += a
        }
        count > 0f && sum / count < 0.45f
    }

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
    private const val BACK = "_tlo4.jpg"
    private const val FRONT = "_przod4.webp"
    private const val FIELD = "_pole4"
    private const val NOTHING = "_brak4"
    /** Warstwy z wcześniejszych wersji, wycinane bez [CutQuality]. */
    private val OLD = listOf("_tlo3.jpg", "_przod3.webp", "_pole3", "_brak3")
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
        val (field, cut) = if (frontFile == null) null to null else readField(File(file.parentFile, "$id$FIELD"))
        return DepthPhoto(id, open(backFile), frontFile?.let(::open), small(backFile), smallFront, field, smallFront?.let(::coverOf), cut)
    }

    private fun readField(from: File): Pair<FloatArray, CutMap> = from.inputStream().buffered().use { file ->
        java.io.DataInputStream(file).run {
            FloatArray(DepthLayers.FIELD_W * DepthLayers.FIELD_H) { readFloat() } to CutMap().also { cut -> cut.all.forEach { part -> for (i in part.indices) part[i] = readFloat() } }
        }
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
        OLD.forEach { File(dir, "$id$it").delete() }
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
        java.io.DataOutputStream(File(dir, "$id$FIELD").outputStream().buffered()).use { out -> layers.field.forEach(out::writeFloat); layers.cut.all.forEach { it.forEach(out::writeFloat) } }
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

    internal class Split(val back: Bitmap, val front: Bitmap, val field: FloatArray, val cut: CutMap)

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

        val ch = CutQuality.W * h / w
        val cut = CutQuality.of(DepthLayers.scale(alpha, mw, mh, CutQuality.W, ch), planes(CutQuality.W, ch), ch)
        if (cut.lost > CutQuality.TOO_VAGUE) return null
        for (i in alpha.indices) alpha[i] *= DepthLayers.at(cut.keep, CutQuality.W, ch, (i % mw + 0.5f) / mw, (i / mw + 0.5f) / mh)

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
        return Split(back, front, field, cut.map)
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

    /** Zasłona, pod którą jest teraz tapeta. */
    var veil by mutableStateOf<SceneryVeil?>(null)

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

/**
 * Gdzie stoi strona pulpitu i jak jest teraz pochylona efektem 3D. Compose liczy położenia bez perspektywy,
 * a telefon rysuje z nią, więc bez tego postać na karcie rozjeżdżałaby się o kilka pikseli z tą na tapecie.
 */
internal class PageLean {
    /** Strona przed pochyleniem i po nim. */
    val outside = LayoutAnchor()
    val inside = LayoutAnchor()
    private val lean = Matrix()
    private val step = Matrix()
    private val spot = androidx.compose.ui.graphics.Matrix()

    /** Te same wartości, które dostaje warstwa strony. Rachunek jest ten sam, którym obraca ją telefon. */
    fun set(turn: Offset, shift: Offset, scale: Float, camera: Float, size: Size) {
        val x = Math.toRadians(turn.x.toDouble())
        val y = Math.toRadians(turn.y.toDouble())
        // System podaje odległość kamery w calach po 72 piksele.
        val away = camera * 72f
        lean.setValues(
            floatArrayOf(
                cos(y).toFloat(), 0f, 0f,
                (sin(y) * sin(x)).toFloat(), cos(x).toFloat(), 0f,
                (sin(y) * cos(x)).toFloat() / away, -sin(x).toFloat() / away, 1f
            )
        )
        lean.preScale(scale, scale)
        lean.preTranslate(-size.width / 2f, -size.height / 2f)
        lean.postTranslate(size.width / 2f + shift.x, size.height / 2f + shift.y)
    }

    /** Droga z pola [from] na ekran. */
    fun toScreen(from: LayoutAnchor, out: Matrix): Boolean {
        val own = from.now ?: return false
        val page = inside.now ?: return false
        val frame = outside.now ?: return false
        page.transformFrom(own, spot)
        out.setFrom(spot)
        out.postConcat(lean)
        frame.findRootCoordinates().transformFrom(frame, spot)
        step.setFrom(spot)
        out.postConcat(step)
        return true
    }

    /** Pole [part] tam, gdzie stoi na prostej stronie, bez przechyłu telefonu. */
    fun resting(part: LayoutAnchor): Rect? {
        val own = part.now ?: return null
        val page = inside.now ?: return null
        val frame = outside.now ?: return null
        val at = page.localBoundingBoxOf(own, clipBounds = false)
        return Rect(frame.localToRoot(at.topLeft), frame.localToRoot(at.bottomRight))
    }

    private fun Matrix.setFrom(m: androidx.compose.ui.graphics.Matrix) =
        setValues(floatArrayOf(m[0, 0], m[1, 0], m[3, 0], m[0, 1], m[1, 1], m[3, 1], m[0, 3], m[1, 3], m[3, 3]))
}

/** Postać do narysowania nad zegarem. Null poza stronami pulpitu i bez Efektu 3D. */
@Stable
internal class DepthFront(
    val motion: DepthMotion,
    val page: PageLean,
    /** 0, dopóki kafelki dopiero wstają w sposób, którego nie da się tu odtworzyć. */
    val seen: () -> Float,
    /** Kafelki stoją na swoich miejscach. */
    val still: () -> Boolean,
    val screen: () -> Size,
    /** Cyfry zegara, który może się schować za postacią, i cała jego karta. */
    val digits: LayoutAnchor = LayoutAnchor(),
    val card: LayoutAnchor = LayoutAnchor(),
    /** Miejsce karty, gdy nic się nie rusza: w stosie jego ramka, a poza nim sama karta. */
    private val frame: LayoutAnchor = card,
    private val order: () -> Float = { 0f },
    /** Duże cyfry prostego zegara można czytać także w połowie zasłonięte. W pozostałych liczy się najbardziej zasłonięty kawałek. */
    private val isPlain: Boolean = true,
    /** Karta ma własne, nieprzezroczyste tło. Widać na nim każdą niedokładność wycięcia, więc postać musi być wycięta czysto. */
    private val isOpaque: Boolean = false
) {
    /** Zmienia się z miejscem i rozmiarem cyfr. Bez tego obraz zostawałby taki, jaki był przed ich ruchem. */
    var digitsAt by mutableStateOf(Rect.Zero)

    private var before: Boolean? = null
    private var isCrisp = false
    private var decidedFor: DepthPhoto? = null

    /** Osobny dla każdej karty: w krótkim stosie ten sam zegar bywa przez chwilę złożony dwa razy. */
    fun forCard(digits: LayoutAnchor, card: LayoutAnchor, frame: LayoutAnchor?, isPlain: Boolean = true, isOpaque: Boolean = false, order: () -> Float) =
        DepthFront(motion, page, seen, still, screen, digits, card, frame ?: card, order, isPlain, isOpaque)

    /** Efekt 3D działa. Szkło zegara nic wtedy nie załamuje: wygięta kopia postaci kłóciłaby się z tą prawdziwą. */
    val isStraight: Boolean get() = motion.photo?.front != null && !(isOpaque && !isAllowed())

    /** Jak mocno postać przechodzi przed zegarem. Karta przesuwa się za nią, więc w ruchu nic się nie zmienia. */
    fun over(): Float = if (isBefore() && isAllowed()) seen() else 0f

    /** Jak mocno postać stoi przed szkłem karty. Zawsze, także gdy cyfry są na niej: inaczej przecinał ją brzeg karty i stosu. */
    fun out(): Float = if (isAllowed()) seen() else 0f

    /** To samo wokół karty. W stosie leży tam następna karta, więc tylko gdy zegar jest na wierzchu i stoi. */
    fun around(): Float = out() * stillPage(order())

    private fun isAllowed(): Boolean {
        if (!isOpaque) return true
        isBefore()
        return isCrisp
    }

    /**
     * Czy postać stoi przed cyframi, czy za nimi. Zawsze jedno albo drugie, rozstrzygane dla miejsca w spoczynku:
     * liczone w ruchu zmieniało zdanie od przechyłu telefonu i przez cyfry prześwitywał duch.
     */
    fun isBefore(): Boolean {
        val photo = motion.photo
        val cover = photo?.cover ?: return false
        digitsAt
        val isNew = before == null || decidedFor !== photo
        if (isNew || still()) {
            val inCard = digits.now?.let { card.now?.localBoundingBoxOf(it, clipBounds = false) }
            val at = page.resting(frame)?.topLeft?.let { inCard?.translate(it) }
            val size = screen()
            if (at != null && size.minDimension >= 1f) {
                val zoom = WallpaperCopy.systemZoom * DepthMotion.FULL_ZOOM
                fun covered(left: Float, right: Float, top: Float = at.top, bottom: Float = at.bottom) =
                    DepthLayers.covered(cover, DepthPhoto.COVER_W, DepthPhoto.COVER_H, left / size.width, top / size.height, right / size.width, bottom / size.height, zoom)
                if (isOpaque) page.resting(frame)?.let {
                    // Postać na całą kartę zasłoniłaby całe niebo.
                    isCrisp = covered(it.left, it.right, it.top, it.bottom) < MOST_OF_CARD &&
                        photo.cut?.isCrisp(it.left / size.width, it.top / size.height, it.right / size.width, it.bottom / size.height, zoom) != false
                }
                // Liczy się najgorsza ćwiartka: zasłonięta godzina albo kawałek słowa nic już nie mówi.
                val part = at.width / PARTS
                val covered = if (isPlain) covered(at.left, at.right) else (0 until PARTS).maxOf { covered(at.left + it * part, at.left + (it + 1) * part) }
                before = DepthLayers.beforeClock(covered, before.takeIf { !isNew })
                decidedFor = photo
            }
        }
        return before == true && decidedFor === photo
    }

    private companion object {
        const val MOST_OF_CARD = 0.75f
        const val PARTS = 4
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

/** Sama postać w swoim miejscu na ekranie. */
internal fun DrawScope.plainSubject(motion: DepthMotion, matrix: Matrix, alpha: Float) {
    val picture = motion.photo?.front ?: return
    if (WallpaperFit.matches(picture.width, picture.height, size.width, size.height)) layer(picture, size, motion.front(size, this), matrix, alpha)
}

/** Cyfry zegara na pulpicie: to, co na zdjęciu jest z przodu, przechodzi także przed nimi. Data i reszta karty zostają na wierzchu. */
internal fun Modifier.behindSubject(front: DepthFront?, isLeaving: Boolean = false): Modifier {
    if (front == null) return this
    val own = LayoutAnchor()
    val pen = SubjectPen()
    // O tym, czy cyfry się schowają, decydują te, które zostają, a nie te, które właśnie znikają.
    val main = if (isLeaving) Modifier else front.digits.modifier.onGloballyPositioned { front.digits.place?.let { at -> front.digitsAt = at } }
    // Karta przycina wszystko do swojego kształtu, więc tu granic nie trzeba.
    return then(own.modifier).then(main).drawWithContent {
        drawContent()
        with(pen) { subject(front, own, front.over()) }
    }
}

/** Postać przed szkłem karty, ale pod jej treścią. */
internal fun Modifier.subjectInCard(front: DepthFront?): Modifier {
    if (front == null) return this
    val own = LayoutAnchor()
    val pen = SubjectPen()
    return then(own.modifier).drawBehind { with(pen) { subject(front, own, front.out()) } }
}

/** Ciemny napis w jasnym wyglądzie: tam, gdzie leży na ciemnej postaci, robi się biały. [hides] = ten napis sam chowa się czasem za postacią. */
internal fun Modifier.lightOnSubject(front: DepthFront?, hides: Boolean = false): Modifier {
    if (front == null) return this
    val own = LayoutAnchor()
    val pen = SubjectPen()
    val white = androidx.compose.ui.graphics.Paint().apply { colorFilter = ColorFilter.tint(Color.White) }
    return then(own.modifier).drawWithContent {
        drawContent()
        val seen = front.out() * if (hides) 1f - front.over() else 1f
        if (front.motion.photo?.isSubjectDark != true || seen <= 0.01f) return@drawWithContent
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), white)
            drawContent()
            with(pen) { subject(front, own, seen, cut = true) }
            canvas.restore()
        }
    }
}

/**
 * Obrys karty z zegarem, a w stosie także wystający brzeg następnej karty. Sam zegar rysuje postać tylko w swojej karcie,
 * więc bez tego byłaby ucięta na stosie, a wygładzone krawędzie kart świeciłyby na niej jako kreski.
 */
internal fun Modifier.subjectAround(corner: Dp, front: () -> DepthFront?): Modifier {
    val own = LayoutAnchor()
    val pen = SubjectPen()
    val card = Path()
    return then(own.modifier).drawWithContent {
        drawContent()
        val now = front() ?: return@drawWithContent
        val inside = now.card.now?.let { own.now?.localBoundingBoxOf(it, clipBounds = false) } ?: return@drawWithContent
        val spare = 3.dp.toPx()
        card.rewind()
        card.addRoundRect(RoundRect(inside.deflate(spare), CornerRadius((corner.toPx() - spare).coerceAtLeast(0f))))
        with(pen) { subject(now, own, now.around(), Rect(-spare, -spare, size.width + spare, size.height + spare), card) }
    }
}

/** Rysuje postać dokładnie tam, gdzie jest na tapecie, choć pole, na którym rysuje, jest przesunięte i pochylone. */
private class SubjectPen {
    private val matrix = Matrix()
    private val way = Matrix()
    private val back = Matrix()
    private val layerOnly = androidx.compose.ui.graphics.Paint()

    /** Tylko w [part] i poza [without], w układzie pola [own]. [cut] = zamiast rysować, zostawia z obrazu to, co leży na postaci. */
    fun DrawScope.subject(front: DepthFront, own: LayoutAnchor, alpha: Float, part: Rect? = null, without: Path? = null, cut: Boolean = false) {
        val picture = front.motion.photo?.front ?: return
        val screen = front.screen()
        val place = front.motion.front(screen, this)
        if (alpha <= 0.01f || screen.minDimension < 1f || !WallpaperFit.matches(picture.width, picture.height, screen.width, screen.height)) return
        if (!front.page.toScreen(own, way) || !way.invert(back)) return
        drawIntoCanvas { canvas ->
            canvas.save()
            if (part != null) canvas.clipRect(part)
            if (without != null) canvas.clipPath(without, ClipOp.Difference)
            canvas.nativeCanvas.concat(back)
            // Pod zasłoną, np. po drodze na stronę Dzisiaj, postać gaśnie tak samo jak reszta tapety.
            val veil = front.motion.veil?.takeIf { !cut && it.isDrawn }
            if (veil != null) canvas.saveLayer(Rect(Offset.Zero, screen), layerOnly)
            layerPaint.blendMode = if (cut) BlendMode.DST_IN else null
            layer(picture, screen, place, matrix, alpha)
            layerPaint.blendMode = null
            if (veil != null) {
                veil.draw(this, screen, androidx.compose.ui.graphics.BlendMode.SrcAtop)
                canvas.restore()
            }
            canvas.restore()
        }
    }
}

/** Czy karta albo strona stoi na swoim miejscu. */
internal fun stillPage(offset: Float): Float = (1f - abs(offset) * 7f).coerceIn(0f, 1f)
