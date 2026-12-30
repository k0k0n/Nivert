package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.floor
import kotlin.math.roundToInt

// Tapeta pod szkłem kart: w środku lekko powiększona, na brzegu załamana. Rysuje ją jedna warstwa pod
// stronami pulpitu, w miejscu, gdzie akurat są karty: na pulpicie, Dzisiaj i w Bibliotece. Obraz jest przypięty do ekranu, więc przy przesuwaniu stron
// szkło jedzie po nieruchomej tapecie.
// Gdy nic się nie rusza, nic nie jest rysowane od nowa.

private val RIM_DEPTH = 32.dp
private val RIM_BEND = 42.dp
/** Ikona i folder: środek zasłania znak albo miniatury, więc załamanie liczy się tylko na widocznym brzegu. */
internal val ICON_RIM = 10.dp

/** Środek karty powiększa tapetę jak grube szkło, więc przy ruchu widać ją w całym widżecie, a nie tylko na brzegu. */
internal const val CARD_ZOOM = 1.24f
private const val RIM_RAINBOW = 0.05f
/** Jak szybko załamanie rośnie ku krawędzi. Pasek nad listą jest niski, więc jego środek musi zostać spokojny. */
private const val RIM_CURVE = 2.2f
private const val WATER_CURVE = 4f
private val WINDOW_DEPTH = 30.dp
private val WINDOW_BEND = 34.dp

/** Null = efekt wyłączony i karty niczego nie zgłaszają. */
internal val LocalWallpaperRims = staticCompositionLocalOf<WallpaperRims?> { null }

/** Przezroczystość strony, na której leży karta. Brzeg blednie razem z nią. */
internal val LocalRimFade = staticCompositionLocalOf<() -> Float> { { 1f } }

/** Kolejność rysowania. Karta niesiona palcem daje więcej od zera, żeby jej szkło było nad pozostałymi. */
internal val LocalRimLift = staticCompositionLocalOf<() -> Float> { { 0f } }

/** Obrót kafelka w stopniach wokół osi poziomej (x) i pionowej (y). Szkło obraca się razem z nim. */
internal val LocalRimTurn = staticCompositionLocalOf<() -> Offset> { { Offset.Zero } }

/** Odległość kamery przy obrocie, ta sama dla kafelka i dla jego szkła. */
internal const val TURN_CAMERA = 24f

/**
 * Karta w stosie: [order] układa przednią nad tylną, a [frame] przycina tę, która wyjeżdża górą.
 * Tylna wystaje o [peek] spod karty z rogami [coverCorner], która rzuca na nią cień.
 * [clock] jest wspólny dla całego stosu.
 */
@Stable
class RimStack(val frameCorner: Dp, val peek: Dp, val coverCorner: Dp, val clock: StackClock, val frame: () -> Rect?, val order: () -> Float)

/** Zegar na wierzchu stosu, przed którym przechodzi postać z tapety. Karta pod nim nie może wtedy załamywać jej drugi raz. */
@Stable
class StackClock internal constructor(internal val frame: LayoutAnchor) {
    internal var front by mutableStateOf<DepthFront?>(null)
}

/** Lista, z którą karta się przewija: brzeg znika pod jej nieruchomą górą i przy dole ekranu, tak jak sama karta. */
internal val LocalRimSurface = staticCompositionLocalOf<LensSurface?> { null }

/** Pas ekranu, w którym widać brzeg: od [top] w górę i od [bottom] w dół gaśnie na długości [topFade] i [bottomFade]. */
internal class RimZone(val top: Float, val topFade: Float, val bottom: Float, val bottomFade: Float) {
    companion object {
        val Everywhere = RimZone(-10f, 1f, 1e6f, 1f)
    }
}

private const val STACK_SHADOW = 0.50f
private const val STACK_LIGHT = 0.16f
private const val STACK_LINE = 0.38f
private const val STACK_SHADOW_STEPS = 5

@Stable
internal class WallpaperRims {
    internal class Card(
        val corner: Dp,
        val surface: LensSurface?,
        val depth: Dp,
        val stack: RimStack?,
        val layer: Int,
        val water: Boolean,
        val order: () -> Float,
        val turn: () -> Offset,
        /** Ile postaci z tapety widać w szkle tej karty. Zegar, przed którym przechodzi, nie może mieć jej drugi raz. */
        val subject: () -> Float,
        /** Szkło bez załamania: sam odcień i brzeg. Tak wygląda zegar, gdy tapeta ma Efekt 3D. */
        val isStraight: () -> Boolean,
        val strength: () -> Float
    ) {
        var place: LayoutCoordinates? = null
    }

    private val cards = ArrayList<Card>()
    private var changes by mutableIntStateOf(0)
    private val frame = Path()
    private val under = Path()
    private val cover = Path()
    private val bare = Path()
    private val turned = Matrix()

    /** Czy środek kart to kopia tapety. Wtedy mleczne warstwy na szkle robią się cieńsze. */
    var clear by mutableStateOf(false)

    /** Rysuje samą postać z tapety tam, gdzie teraz jest. */
    var plainSubject: (DrawScope.(Float) -> Unit)? = null

    /** Zdjęcia do brzegów kart z [GlassDrops]: na stronie obok pulpitu i w oknie, gdzie tapeta jest przygaszona. */
    var pagePen by mutableStateOf<RimPen?>(null)
    var windowPen by mutableStateOf<RimPen?>(null)

    /** Karty, które same mają na szkle pogodę. Pogoda na całym ekranie je omija. */
    val withWeather = mutableStateListOf<Pair<CardOnScreen, Dp>>()

    fun add(card: Card) {
        // Ikona zgłoszona przed dockiem, na którym stoi, i tak musi być nad nim.
        cards.add(cards.indexOfFirst { it.layer > card.layer }.takeIf { it >= 0 } ?: cards.size, card)
        changes++
    }

    fun remove(card: Card) {
        cards -= card
        changes++
    }

    /** Karta zmieniła miejsce poza zwykłym przesuwaniem stron. */
    fun moved() {
        changes++
    }

    /**
     * [strength] dotyczy załamanego brzegu, a [body] środka. Środek może zostać także wtedy, gdy pulpit się cofa:
     * jest powiększony, więc i tak nie pokrywa się z tapetą.
     */
    fun draw(
        scope: DrawScope, pen: RimPen, middle: RimPen?, strength: Float, body: Float,
        tone: ColorFilter? = null,
        shown: Rect? = null,
        front: Pair<RimPen, RimPen>? = null
    ) = with(scope) {
        changes
        if (maxOf(strength, body) <= 0.01f || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@with
        if (!WallpaperFit.matches(pen.photo.width, pen.photo.height, size.width, size.height)) return@with
        val screen = shown ?: Rect(Offset.Zero, size)
        for (card in if (cards.any { it.order() != 0f }) cards.sortedBy { it.order() } else cards) {
            val own = card.strength().coerceIn(0f, 1f)
            val at = card.place
            if (own <= 0.01f || at == null || !at.isAttached) continue
            val seen = Rect(at.localToRoot(Offset.Zero), at.localToRoot(Offset(at.size.width.toFloat(), at.size.height.toFloat())))
            if (seen.width < 8f || seen.height < 8f || !seen.overlaps(screen)) continue
            val turn = card.turn()
            val rect = if (turn == Offset.Zero) seen else seen.facing(turn)
            val zone = (if (card.surface == null) RimZone.Everywhere else card.surface.rimZone(this)) ?: continue
            if (rect.bottom <= zone.top || rect.top >= zone.bottom) continue
            // Niesiona karta ma inną skalę, więc jej rogi też.
            val corner = card.corner.toPx() * rect.width / at.size.width
            val window = card.stack?.frame?.invoke()?.takeIf { rect.top < it.top - 0.5f }
            val isStraight = card.isStraight()
            val glass = {
                if (middle != null && own * body > 0.01f) middle.under(this, rect, corner, own * body, zone, tone, isStraight)
                if (own * strength > 0.01f) {
                    // Kopia środka ma już gotowe kolory, więc brzeg bierze je z niej, zamiast liczyć w każdej klatce.
                    (middle ?: pen).draw(this, rect, corner, own * strength, zone, toned = if (middle == null) 0f else body, deep = card.depth.toPx(), water = card.water, tone = tone, isStraight = isStraight)
                }
                // Tapeta z głębią: postać jedzie inaczej niż tło, więc w szkle też jest osobną warstwą.
                val seenFront = if (front == null || isStraight) 0f else card.subject().coerceIn(0f, 1f)
                if (front != null && seenFront > 0.01f) {
                    val (edge, clear) = front
                    if (middle != null && own * body > 0.01f) clear.under(this, rect, corner, own * body * seenFront, zone, tone)
                    if (own * strength > 0.01f) {
                        (if (middle != null) clear else edge).draw(this, rect, corner, own * strength * seenFront, zone, toned = if (middle == null) 0f else body, deep = card.depth.toPx(), water = card.water, tone = tone)
                    }
                }
                val straight = own * maxOf(strength, body)
                if (isStraight && straight > 0.01f) plainSubject?.let { draw ->
                    bare.rewind()
                    bare.addRoundRect(RoundRect(rect, CornerRadius(corner)))
                    clipPath(bare) { draw(straight) }
                }
            }
            val canvas = drawContext.canvas.nativeCanvas
            canvas.save()
            if (turn != Offset.Zero) canvas.concat(turnedAround(rect.center, turn))
            val offset = card.stack?.order?.invoke()?.unaryMinus() ?: 0f
            if (card.stack != null && offset > 0.001f) {
                // Karta pod spodem: samo to, co wystaje, z cieniem przedniej. Bez niego brzeg ginął na tapecie.
                val scale = rect.width / at.size.width
                val front = StackCarousel.coverOnScreen(rect, offset, card.stack.peek.toPx(), scale / StackCarousel.scaleX(offset))
                val round = card.stack.coverCorner.toPx() * scale / StackCarousel.scaleX(offset)
                under.rewind()
                under.addRoundRect(RoundRect(rect, CornerRadius(corner)))
                cover.rewind()
                cover.addRoundRect(RoundRect(front.deflate(0.5.dp.toPx()), CornerRadius(round)))
                clipPath(under) {
                    clipPath(cover, ClipOp.Difference) {
                        glass()
                        // Trochę światła i cienka kreska na dole, żeby na ciemnej tapecie też było widać drugą kartę.
                        drawRect(Color.White, rect.topLeft, rect.size, alpha = STACK_LIGHT * own * strength * minOf(1f, offset))
                        val line = 1.dp.toPx()
                        drawRoundRect(
                            Color.White, rect.topLeft + Offset(line / 2f, line / 2f), Size(rect.width - line, rect.height - line), CornerRadius(corner - line / 2f),
                            style = Stroke(line), alpha = STACK_LINE * own * strength * minOf(1f, offset)
                        )
                        val dark = STACK_SHADOW * own * strength * minOf(1f, offset * 6f)
                        for (step in STACK_SHADOW_STEPS downTo 1) {
                            val grow = step * 0.8.dp.toPx()
                            drawRoundRect(Color.Black, front.topLeft - Offset(grow, grow), Size(front.width + 2 * grow, front.height + 2 * grow), CornerRadius(round + grow), alpha = dark / STACK_SHADOW_STEPS)
                        }
                    }
                }
            } else if (window == null) glass() else {
                val round = CornerRadius(card.stack.frameCorner.toPx())
                frame.rewind()
                frame.addRoundRect(RoundRect(window, topLeft = round, topRight = round))
                clipPath(frame) { glass() }
            }
            canvas.restore()
        }
    }

    /** Karta, jakby stała przodem. Układ podaje jej wymiary już zwężone obrotem. */
    private fun Rect.facing(turn: Offset): Rect {
        val half = Offset(width / cos(Math.toRadians(turn.y.toDouble())).toFloat() / 2f, height / cos(Math.toRadians(turn.x.toDouble())).toFloat() / 2f)
        return Rect(center - half, center + half)
    }

    /** To samo przekształcenie, które system nakłada na kafelek obracany wokół jednej osi. */
    private fun turnedAround(pivot: Offset, turn: Offset): Matrix {
        val x = Math.toRadians(turn.x.toDouble())
        val y = Math.toRadians(turn.y.toDouble())
        // System liczy odległość kamery w calach po 72 piksele.
        val away = TURN_CAMERA * 72f
        turned.setValues(floatArrayOf(cos(y).toFloat(), 0f, 0f, 0f, cos(x).toFloat(), 0f, sin(y).toFloat() / away, -sin(x).toFloat() / away, 1f))
        turned.preTranslate(-pivot.x, -pivot.y)
        turned.postTranslate(pivot.x, pivot.y)
        return turned
    }
}

/** Shader z jednym zdjęciem. Zakładany na obwódkę karty, a środek szkła to zwykły obraz, bo shader na całości kosztuje. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class RimPen(val photo: Bitmap, private val shader: RuntimeShader) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plainPhoto = BitmapShader(photo, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
    private val matrix = Matrix()

    /** Przesunięcie zdjęcia, gdy tapeta ma głębię. Ustawiane przed rysowaniem klatki. */
    var place: (Rect) -> PhotoPlace = { PhotoPlace.Still }

    init {
        val image = BitmapShader(photo, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        image.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader("photo", image)
        plainPhoto.filterMode = BitmapShader.FILTER_MODE_LINEAR
        plain.shader = plainPhoto
    }

    /** Środek karty bez wygięcia. Shader wchodzi tylko na pasek, w którym karta znika pod nieruchomą górą listy lub przy dole. */
    fun under(scope: DrawScope, card: Rect, corner: Float, strength: Float, zone: RimZone, tone: ColorFilter? = null, isStraight: Boolean = false) = with(scope) {
        val magnify = if (isStraight) 1f else CARD_ZOOM
        val radius = minOf(corner, card.width / 2f, card.height / 2f)
        val clearTop = zone.top + zone.topFade
        val clearBottom = zone.bottom - zone.bottomFade
        val scale = size.width * WallpaperCopy.systemZoom / photo.width
        matrix.setScale(scale, scale)
        matrix.postTranslate(center.x - photo.width / 2f * scale, center.y - photo.height / 2f * scale)
        val moved = place(card)
        matrix.postScale(moved.zoom, moved.zoom, center.x, center.y)
        matrix.postTranslate(moved.x, moved.y)
        matrix.postScale(magnify, magnify, card.center.x, card.center.y)
        plainPhoto.setLocalMatrix(matrix)
        plain.colorFilter = tone
        solid.colorFilter = tone
        plain.alpha = (strength * 255f).roundToInt().coerceIn(0, 255)
        drawIntoCanvas { canvas ->
            val target = canvas.nativeCanvas
            fun part(top: Float, bottom: Float, paint: Paint) {
                if (bottom <= top) return
                target.save()
                target.clipRect(card.left, top, card.right, bottom)
                target.drawRoundRect(card.left, card.top, card.right, card.bottom, radius, radius, paint)
                target.restore()
            }
            if (card.top >= clearTop && card.bottom <= clearBottom) {
                target.drawRoundRect(card.left, card.top, card.right, card.bottom, radius, radius, plain)
                return@drawIntoCanvas
            }
            // Równe piksele, żeby między częściami nie było szpary.
            val from = ceil(maxOf(card.top, clearTop))
            val to = floor(minOf(card.bottom, clearBottom))
            place(scope, card, radius, 1f, 0f, strength, zone, magnify)
            shader.setFloatUniform("whole", 1f)
            shader.setFloatUniform("gloss", 0f)
            solid.shader = shader
            if (from >= to) {
                part(card.top, card.bottom, solid)
            } else {
                if (card.top < clearTop) part(maxOf(card.top, zone.top), from, solid)
                part(if (card.top < clearTop) from else card.top, if (card.bottom > clearBottom) to else card.bottom, plain)
                if (card.bottom > clearBottom) part(to, minOf(card.bottom, zone.bottom), solid)
            }
        }
    }

    /** Cała powierzchnia okna, a nie sama obwódka. Na brzegu obraz jest wygięty mocniej niż w kartach. */
    fun fill(scope: DrawScope, card: Rect, corner: Float, strength: Float, magnify: Float = 1f) = with(scope) {
        val half = minOf(card.width, card.height) / 2f
        if (half <= 1f) return@with
        val depth = minOf(WINDOW_DEPTH.toPx(), half)
        val radius = minOf(corner, half)
        place(this, card, radius, depth, WINDOW_BEND.toPx() * depth / WINDOW_DEPTH.toPx(), strength, RimZone.Everywhere, magnify, rainbow = 0f)
        shader.setFloatUniform("whole", 1f)
        shader.setFloatUniform("gloss", 1f)
        solid.colorFilter = null
        solid.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(card.left, card.top, card.right, card.bottom, radius, radius, solid) }
    }

    private fun place(scope: DrawScope, card: Rect, radius: Float, depth: Float, bend: Float, strength: Float, zone: RimZone, magnify: Float, rainbow: Float = RIM_RAINBOW) = with(scope) {
        val moved = place(card)
        shader.setFloatUniform("magnify", 1f / magnify)
        shader.setFloatUniform("joined", 0f)
        shader.setFloatUniform("curve", RIM_CURVE)
        shader.setFloatUniform("card", card.center.x, card.center.y, card.width / 2f, card.height / 2f)
        shader.setFloatUniform("rim", radius, depth, bend, rainbow)
        shader.setFloatUniform("mid", center.x + moved.x, center.y + moved.y, photo.width / 2f, photo.height / 2f)
        shader.setFloatUniform("zoom", photo.width / (size.width * WallpaperCopy.systemZoom * moved.zoom))
        shader.setFloatUniform("power", strength)
        shader.setFloatUniform("zone", zone.top, zone.top + zone.topFade, zone.bottom - zone.bottomFade, zone.bottom)
    }

    /** [toned] = 1 daje brzegowi to samo powiększenie co środkowi. Inaczej w karcie widać ramkę. */
    fun draw(scope: DrawScope, card: Rect, corner: Float, strength: Float, zone: RimZone, toned: Float, deep: Float, water: Boolean, tone: ColorFilter? = null, isStraight: Boolean = false) = with(scope) {
        val half = minOf(card.width, card.height) / 2f
        val radius = minOf(corner, half)
        // Pasek wygina tapetę tak samo jak ikony, które pod nim przejeżdżają.
        val depth = if (water) minOf(LensLook.DEPTH.toPx(), deep, radius) else minOf(deep, half)
        // Węższy brzeg wygina słabiej, bo inaczej w małym przycisku widać tylko strzępy obrazu z daleka.
        val narrow = minOf(1f, deep / LensLook.DEPTH.toPx())
        val bend = if (isStraight) 0f else if (water) LensLook.BEND.toPx() * narrow else RIM_BEND.toPx() * depth / RIM_DEPTH.toPx()
        place(this, card, radius, depth, bend, strength, zone, if (isStraight) 1f else 1f + (CARD_ZOOM - 1f) * toned, rainbow = if (water || isStraight) 0f else RIM_RAINBOW)
        if (water) shader.setFloatUniform("curve", WATER_CURVE * narrow)
        shader.setFloatUniform("whole", 0f)
        shader.setFloatUniform("joined", toned)
        shader.setFloatUniform("gloss", 1f)
        paint.strokeWidth = depth
        paint.shader = shader
        paint.colorFilter = tone
        val inset = depth / 2f
        val round = (radius - inset).coerceAtLeast(0f)
        drawIntoCanvas {
            it.nativeCanvas.drawRoundRect(
                card.left + inset, card.top + inset, card.right - inset, card.bottom - inset, round, round, paint
            )
        }
    }
}

/** Null, gdy nie ma zdjęcia albo telefon nie ma shaderów. */
internal fun rimPenOf(photo: Bitmap?): RimPen? {
    if (photo == null || !lensSupported()) return null
    return lensShader(WALLPAPER_SHADER)?.let { RimPen(photo, it) }
}

/**
 * Zgłasza kartę do załamania tapety. [strength] gasi brzeg, np. gdy karta stosu właśnie odjeżdża.
 * Karta z wyższą [layer] leży na tych z niższą, np. ikona na docku. [water] to pasek nad listą: czysta kropla bez tęczy.
 */
@Composable
internal fun Modifier.wallpaperRim(
    corner: Dp,
    enabled: Boolean = true,
    depth: Dp = RIM_DEPTH,
    stack: RimStack? = null,
    layer: Int = 0,
    water: Boolean = false,
    rims: WallpaperRims? = LocalWallpaperRims.current,
    subject: () -> Float = { 1f },
    isStraight: () -> Boolean = { false },
    strength: () -> Float = { 1f }
): Modifier {
    if (rims == null || !enabled) return this
    val latestStrength by rememberUpdatedState(strength)
    val latestSubject by rememberUpdatedState(subject)
    val latestStraight by rememberUpdatedState(isStraight)
    val pageFade by rememberUpdatedState(LocalRimFade.current)
    val surface = LocalRimSurface.current
    val lift by rememberUpdatedState(LocalRimLift.current)
    val turn by rememberUpdatedState(LocalRimTurn.current)
    val card = remember(rims, corner, surface, depth, stack, layer, water) {
        WallpaperRims.Card(corner, surface, depth, stack, layer, water, { lift() + (stack?.order?.invoke() ?: 0f) }, { turn() }, { latestSubject() }, { latestStraight() }) { latestStrength() * pageFade() }
    }
    DisposableEffect(rims, card) {
        rims.add(card)
        onDispose { rims.remove(card) }
    }
    return onGloballyPositioned {
        card.place = it
        rims.moved()
    }
}

/**
 * Ustawienia dla karty ze szkłem. Na kopii zdjęcia odpada mgła, połysk 3D i biała krawędź: szkło widać po załamaniu.
 * To też mniej warstw do rysowania w każdej klatce ruchu, bo połysk 3D odświeżał całą kartę razem z żyroskopem.
 */
@Composable
internal fun cardGlass(settings: LauncherSettings): LauncherSettings {
    val clear = LocalWallpaperRims.current?.clear == true
    return remember(settings, clear) { if (clear) settings.copy(glassFrost = 0f, depth3DMode = Depth3DMode.OFF) else settings }
}

/** Warstwa z brzegami, zaraz nad tapetą i pod wszystkim, co stoi na pulpicie. */
internal fun Modifier.wallpaperRims(
    rims: WallpaperRims?,
    pen: RimPen?,
    middle: RimPen? = null,
    front: () -> Pair<RimPen, RimPen>? = { null },
    body: () -> Float = { 0f },
    strength: () -> Float
): Modifier = if (rims == null || pen == null) this else drawBehind { rims.draw(this, pen, middle, strength(), body(), front = front()) }

internal const val WALLPAPER_SHADER = LENS_MATH + """
uniform shader photo;
uniform float4 card;
uniform float4 rim;
uniform float4 mid;
uniform float zoom;
uniform float power;
uniform float4 zone;
uniform float whole;
uniform float gloss;
uniform float magnify;
uniform float joined;
uniform float curve;

half4 at(float2 p) {
    return photo.eval((card.xy + (p - card.xy) * magnify - mid.xy) * zoom + mid.zw);
}

half4 main(float2 p) {
    float d = edge(p, card, rim.x);
    float t = clamp(1.0 + d / rim.y, 0.0, 1.0);
    float2 o = outward(p, card, rim.x);
    float2 n = o * rim.z * pow(t, curve);
    half4 r = at(p - n * (1.0 - rim.w));
    half4 g = at(p - n);
    half4 b = at(p - n * (1.0 + rim.w));
    // Bez kopii w środku obraz przechodzi w głąb szkła w prawdziwą tapetę. Z kopią ([joined] = 1) łączy się z nią
    // sam, bo wygięcie zaczyna się od zera. Mieszanie dwóch przesuniętych obrazów dawałoby wtedy podwójne kontury.
    // Przy [whole] = 1 widać całą powierzchnię.
    float seen = mix(smoothstep(0.0, mix(0.75, 0.04, joined), t), 1.0, whole) * power;
    seen *= smoothstep(zone.x, zone.y, p.y) * (1.0 - smoothstep(zone.z, zone.w, p.y));
    // Obwódka karty o małym rogu jest rysowana jako prostokąt, więc jej rogi trzeba dociąć tutaj.
    seen *= clamp(1.0 - d, 0.0, 1.0);
    float3 c = float3(r.r, g.g, b.b);
    // Mokra krawędź: cienka kreska światła z lewej u góry i słabsza po drugiej stronie. Reszta brzegu tylko
    // lekko ciemnieje, jak w grubym szkle. Szersze światło robiło z krawędzi białą ramkę.
    if (gloss > 0.0) {
        float lit = dot(o, float2(-0.6, -0.8));
        float wet = smoothstep(0.945, 0.995, t) * (0.50 * max(lit, 0.0) + 0.26 * max(-lit, 0.0)) * gloss;
        float shade = 0.12 * gloss * smoothstep(0.30, 0.92, t);
        c = mix(c * (1.0 - shade), float3(g.a), wet);
    }
    // Warstwa z samą postacią jest wokół niej przezroczysta.
    return half4(half3(c), g.a) * half(seen);
}
"""
