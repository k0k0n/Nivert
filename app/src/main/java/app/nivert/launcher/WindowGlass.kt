package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlin.math.roundToInt

// Wspólne szkło okien: menu, foldery, wyszukiwarka, okienka i Ustawienia. Okno zgłasza swoje miejsce, a pulpit
// wygina się pod jego brzegiem. Gdy tapeta jest wybrana w Nivert, pod oknem widać jej rozmytą, nasyconą kopię.

/** Null = bez soczewki (starszy Android, oszczędzanie baterii, inne motywy). */
internal val LocalWindowPanes = staticCompositionLocalOf<WindowPanes?> { null }

@Stable
internal class WindowPanes {
    /** [owner] łączy karty jednego okna, np. nagłówek i listę menu. */
    internal class Pane(val owner: Any, val glass: () -> HomeGlass?)

    private val panes = mutableStateListOf<Pane>()

    /** Czy pod oknami jest kopia tapety. Wtedy szkło może być cieńsze. */
    var hasPhoto by mutableStateOf(false)

    fun add(pane: Pane) { panes += pane }
    fun remove(pane: Pane) { panes -= pane }

    /** Czy pod oknem [owner] stoi już inne okno. Jego napisy przebijałyby przez cienkie szkło. */
    fun isAbove(owner: Any): Boolean {
        val mine = panes.indexOfFirst { it.owner === owner }
        return panes.indices.any { panes[it].owner !== owner && (mine < 0 || it < mine) }
    }

    /** Szkła w tej chwili, przygaszone o [press]. Najpierw okna z samego spodu, bo to one leżą na pulpicie. */
    fun glasses(press: Float, vararg first: HomeGlass?): List<HomeGlass> = buildList {
        first.forEach { if (it != null) add(it) }
        if (press > 0.01f) for (pane in panes) {
            if (size == MAX) break
            val g = pane.glass() ?: continue
            if (g.press * press > 0.01f) add(HomeGlass(g.rect, g.corner, g.press * press, g.clear))
        }
    }.take(MAX)

    companion object {
        const val MAX = 3
    }
}

/** Zgłasza szkło, którego kształt liczy się sam, np. menu wypływające z ikony. */
@Composable
internal fun WindowPaneEffect(owner: Any, glass: () -> HomeGlass?) {
    val panes = LocalWindowPanes.current ?: return
    val latest by rememberUpdatedState(glass)
    DisposableEffect(panes, owner) {
        val pane = WindowPanes.Pane(owner) { latest() }
        panes.add(pane)
        onDispose { panes.remove(pane) }
    }
}

/**
 * Powierzchnia okna. [strength] gasi szkło pulpitu pod oknem, które jeszcze się nie rozwinęło.
 * [register] = false, gdy okno samo podaje swoje miejsce (wyszukiwarka).
 */
@Composable
internal fun Modifier.windowGlass(
    corner: Dp,
    settings: LauncherSettings,
    surface: Color,
    owner: Any? = null,
    register: Boolean = true,
    /** False dla okien pełnych tekstu: pulpit pod nimi jest rozmyty do końca, a brzeg wygina się słabiej. */
    clear: Boolean = true,
    /** Połysk efektu 3D w motywach bez szkła. */
    flatShine: Boolean = true,
    /** Gęste szkło dla napisu, który leży prosto na ostrych ikonach. */
    dense: Boolean = false,
    /** Widoczna część okna, które się dopiero rozwija. Null = całe. */
    within: () -> Rect? = { null },
    strength: () -> Float = { 1f }
): Modifier {
    val palette = LocalGlassPalette.current
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
    if (ActiveTheme.isFlat) {
        val tilt = LocalTiltState.current
        return clip(shape)
            .background(surface)
            .then(if (flatShine) Modifier.liquid3DGlassHighlight(settings.depth3DMode, tilt, settings.prismGlassEnabled) else Modifier)
            .border(1.25.dp, rim, shape)
    }
    val panes = LocalWindowPanes.current
    val me = remember(owner) { owner ?: Any() }
    val stacked by remember(panes, me, dense) { derivedStateOf { dense || panes?.isAbove(me) == true } }
    val pane = remember { GlassPane() }
    val cornerPx = with(LocalDensity.current) { corner.toPx() }
    if (register) WindowPaneEffect(me) { pane.glass(strength(), clear, within()) }
    // Czytany dopiero przy rysowaniu. Wcześniej ukryta wyszukiwarka składała się od nowa w każdej klatce otwierania menu.
    val body = animateColorAsState(
        // Okno spod spodu znika chwilę po otwarciu następnego, więc szkło cienieje płynnie.
        when {
            // Bez soczewki nikt nie przygasza pulpitu pod oknem, więc robi to samo szkło.
            panes == null && !dense -> surface.copy(alpha = (surface.alpha + NO_LENS_THICKER).coerceAtMost(1f))
            stacked -> surface.copy(alpha = maxOf(surface.alpha, STACKED_ALPHA))
            panes?.hasPhoto == true -> surface.copy(alpha = surface.alpha * if (palette.lightGlass != null) LIGHT_PHOTO_THINNER else PHOTO_THINNER)
            else -> surface
        },
        tween(200), label = "windowBody"
    )
    val light = palette.lightGlass != null
    // Nad kopią zdjęcia brzeg rysuje sam pulpit ([RimPen.fill]), więc biała krawędź tylko by go zasłaniała.
    val bare = panes?.hasPhoto == true && !stacked
    return then(if (register && panes != null) pane.card(cornerPx) else Modifier)
        .clip(shape)
        .drawBehind { drawRect(body.value) }
        .then(
            if (bare) Modifier
            else Modifier.background(if (light) LIGHT_SHEEN else DARK_SHEEN).glassEdge(shape, light).border(1.25.dp, rim, shape)
        )
}

private const val STACKED_ALPHA = 0.80f
private const val NO_LENS_THICKER = 0.10f
private const val PHOTO_THINNER = 0.72f
/** W jasnym Szkle kopia jest już rozjaśniona, więc biel na niej robiłaby tylko mgłę. */
private const val LIGHT_PHOTO_THINNER = 0.52f

/** Odblask światła padającego z lewej u góry. Ma być ledwo widoczny: mocniejszy robi z ciemnego szkła szarą płytę. */
private val DARK_SHEEN = Brush.linearGradient(
    0.00f to Color.White.copy(alpha = 0.09f),
    0.30f to Color.White.copy(alpha = 0.02f),
    0.72f to Color.Transparent,
    1.00f to Color.White.copy(alpha = 0.05f)
)
private val LIGHT_SHEEN = Brush.linearGradient(
    0.00f to Color.White.copy(alpha = 0.22f),
    0.40f to Color.White.copy(alpha = 0.03f),
    1.00f to Color.White.copy(alpha = 0.12f)
)

/** Grupa wierszy wewnątrz okna: tylko cień szkła na szkle, bez białej mgły. */
internal val DARK_GROUP = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.085f), Color.White.copy(alpha = 0.045f)))

/** Kopia tapety pod szkłem: mocno rozmyta, bo pod tekstem nie może być szczegółów, i żywsza od samej tapety. */
internal fun softPhoto(photo: Bitmap, light: Boolean): Bitmap {
    val w = (photo.width / SOFT_SHRINK).coerceAtLeast(1)
    val h = (photo.height / SOFT_SHRINK).coerceAtLeast(1)
    // W dwóch krokach, bo jedno mocne zmniejszenie gubi piksele i daje plamy.
    val half = Bitmap.createScaledBitmap(photo, w * 2, h * 2, true)
    val small = Bitmap.createScaledBitmap(half, w, h, true)
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    repeat(2) { SoftBlur.box(pixels, w, h, SOFT_RADIUS) }
    // Kolory gotowe z góry, więc przy rysowaniu nic nie kosztują.
    for (i in pixels.indices) pixels[i] = SoftBlur.tone(pixels[i], light)
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

/** Kopia do kart, bez rozmycia. [amount] = 0 to nietknięte zdjęcie, a 1 kolory takie jak pod oknami. */
internal fun clearPhoto(photo: Bitmap, light: Boolean, amount: Float): Bitmap {
    if (amount <= 0f) return photo
    val pixels = IntArray(photo.width * photo.height)
    photo.getPixels(pixels, 0, photo.width, 0, 0, photo.width, photo.height)
    for (i in pixels.indices) pixels[i] = SoftBlur.tone(pixels[i], light, amount)
    return Bitmap.createBitmap(pixels, photo.width, photo.height, Bitmap.Config.ARGB_8888)
}

private const val SOFT_SHRINK = 5
private const val SOFT_RADIUS = 3

/** Ile koloru dostaje szkło kart nad własnym zdjęciem. Przezroczystość 100% to samo zdjęcie i załamanie. */
internal object GlassTone {
    /** Cienka warstwa koloru na karcie. */
    fun film(settings: LauncherSettings): Float = 0.18f * settings.glassClarity

    /** Napisy w kolorze niepasującym do zdjęcia (motyw ustawiony na stałe) potrzebują tonowania przy każdym suwaku. */
    fun photo(settings: LauncherSettings, light: Boolean, lightWallpaper: Boolean): Float =
        settings.glassClarity.coerceAtLeast(if (light == lightWallpaper) 0f else MISMATCH)

    private const val MISMATCH = 0.7f
}

internal object SoftBlur {
    fun vivid(light: Boolean): Float = if (light) 1.35f else 1.5f

    /** O ile gasną najjaśniejsze miejsca. */
    fun dim(light: Boolean): Float = if (light) 0f else 0.45f

    /** Najciemniejsze miejsca pod ciemnym tekstem. Zdjęcie jaśnieje samo, zamiast ginąć pod białą mgłą. */
    fun floor(light: Boolean): Float = if (light) 0.27f else 0f

    fun lift(lum: Float, light: Boolean): Float =
        if (light) floor(true) + (TOP - floor(true)) * lum.pow(LIFT) else lum

    const val LIFT = 0.85f

    /** Najjaśniejsze miejsca zostają pod bielą, żeby niebo na zdjęciu nie zlewało się z kartą. */
    const val TOP = 0.88f

    /** Mocniejsze nasycenie, a do tego przygaszone jasne miejsca pod białym tekstem albo rozjaśnione ciemne pod ciemnym. */
    fun tone(color: Int, light: Boolean, amount: Float = 1f): Int {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val lum = 0.21f * r + 0.72f * g + 0.07f * b
        val base = lift(lum, light)
        val vivid = vivid(light)
        val dim = 1f - dim(light) * lum
        fun out(v: Float): Int {
            val full = (base + (v - lum) * vivid).coerceIn(0f, 1f) * dim
            return ((v + (full - v) * amount) * 255f).roundToInt()
        }
        return (0xFF shl 24) or (out(r) shl 16) or (out(g) shl 8) or out(b)
    }

    /** Średnia z kwadratu o boku 2·[radius]+1, najpierw w poziomie, potem w pionie. */
    fun box(pixels: IntArray, width: Int, height: Int, radius: Int) {
        val out = IntArray(pixels.size)
        pass(pixels, out, width, height, 1, width, radius)
        pass(out, pixels, height, width, width, 1, radius)
    }

    private fun pass(from: IntArray, to: IntArray, length: Int, lines: Int, step: Int, lineStep: Int, radius: Int) {
        val n = 2 * radius + 1
        for (line in 0 until lines) {
            val start = line * lineStep
            for (i in 0 until length) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val c = from[start + (i + k).coerceIn(0, length - 1) * step]
                    r += c shr 16 and 0xFF; g += c shr 8 and 0xFF; b += c and 0xFF
                }
                to[start + i * step] = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
    }
}

/** Rysuje kopię tapety pod oknami. Wołane po przyciemnieniu pulpitu: szkło ma być jaśniejsze niż tło obok. */
internal fun DrawScope.windowPhotos(pen: RimPen?, glasses: List<HomeGlass>) {
    if (pen == null || !lensSupported()) return
    if (!WallpaperFit.matches(pen.photo.width, pen.photo.height, size.width, size.height)) return
    glasses.forEach { pen.fill(this, it.rect, it.corner, it.press) }
}

/** Jeden na aplikację, jak [DropLens.shared]. */
internal object WindowLens {
    val shader: RuntimeShader? by lazy { if (lensSupported()) lensShader(WINDOW_SHADER) else null }
}

internal const val WINDOW_SHADER = LENS_MATH + """
uniform shader content;
uniform float dp;
uniform float light;
uniform float4 g0;
uniform float4 g1;
uniform float4 g2;
uniform float4 k0;
uniform float4 k1;
uniform float4 k2;

half4 through(float2 p, float4 g, float4 k, float d) {
    float depth = min(24.0 * dp, 0.95 * min(g.z, g.w));
    float t = clamp(1.0 + d / depth, 0.0, 1.0);
    float a;
    float3 c;
    if (t > 0.0) {
        float2 n = outward(p, g, k.x) * k.y * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
        half4 r = content.eval(p - n * 0.91);
        half4 m = content.eval(p - n);
        half4 b = content.eval(p - n * 1.09);
        a = max(m.a, max(r.a, b.a));
        c = float3(r.r, m.g, b.b);
    } else {
        // Środek okna jest płaski i zajmuje większość powierzchni, więc starcza jeden odczyt.
        half4 m = content.eval(p);
        a = m.a;
        c = float3(m.rgb);
    }
    // Kolory pod szkłem są żywsze, ale ciemniejsze (w jasnym motywie jaśniejsze), żeby nie zjadały tekstu.
    c = mix(float3(dot(c, float3(0.21, 0.72, 0.07))), c, 1.0 + 0.4 * k.w);
    c = mix(c * (1.0 - 0.20 * k.w * (1.0 - light)), float3(a), 0.24 * k.w * light);
    c *= 1.0 + k.z * t * t * min(1.0, -0.5 * d);
    return half4(half3(clamp(c, float3(0.0), float3(a))), half(a));
}

half4 main(float2 p) {
    float d0 = g0.z > 0.0 ? edge(p, g0, k0.x) : 1e5;
    if (d0 < 0.0) return through(p, g0, k0, d0);
    float d1 = g1.z > 0.0 ? edge(p, g1, k1.x) : 1e5;
    if (d1 < 0.0) return through(p, g1, k1, d1);
    float d2 = g2.z > 0.0 ? edge(p, g2, k2.x) : 1e5;
    if (d2 < 0.0) return through(p, g2, k2, d2);
    return content.eval(p);
}
"""
