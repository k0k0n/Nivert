package app.nivert.launcher

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Czy szkło ma wyginać to, co pod nim przejeżdża. Shadery w `RenderEffect` są od Androida 13, a przy oszczędzaniu
 * baterii i w motywach bez szkła zostaje zwykłe wygaszanie krawędzi ([scrollFade]).
 */
internal val LocalLiquidLens = staticCompositionLocalOf { false }

/** Pasek wyszukiwania na stronach Dzisiaj i Biblioteka. Tak wysoki, żeby poza wygiętym brzegiem był też spokojny środek. */
internal val PAGE_PILL = 56.dp

/** Nagłówek stron Dzisiaj i Biblioteka: 6 dp nad paskiem, sam pasek i odstęp pod nim. */
internal val PAGE_HEADER = 6.dp + PAGE_PILL + 14.dp

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal fun lensSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal fun LauncherSettings.wantsLens(powerSaving: Boolean, sdk: Int = Build.VERSION.SDK_INT): Boolean =
    themeStyle == ThemeStyle.GLASS && liquidLensEnabled && !isLight(powerSaving) && sdk >= Build.VERSION_CODES.TIRAMISU

/**
 * Sprawdzane raz, zanim lista schowa się pod paskiem: gdy telefon odrzuci shader, cały układ zostaje przy
 * zwykłym szkle. Inaczej widżety leżałyby pod napisem „Szukaj” bez żadnego efektu.
 */
internal val lensWorks: Boolean by lazy {
    lensSupported() && lensShader(LENS_SHADER) != null && DropLens.shared != null
}

/** Wygląd soczewki w jednym miejscu, żeby pasek, Biblioteka i krople były z tego samego szkła. */
internal object LensLook {
    /** O ile krawędź paska nad listą przesuwa obraz. Wartości wybrane na makiecie: pełna soczewka, bez tęczy i rozmycia. */
    val BEND = 58.dp
    /** Jak szeroki jest wygięty brzeg. Głębiej jest spokojny środek. */
    val DEPTH = 24.dp
    val DROP_BEND = 9.dp
    const val DROP_RAINBOW = 0.09f
    const val DROP_ZOOM = 0.14f
}

/** Szkła leżące nad jedną przewijaną listą. Położenie liczone jest względem listy, więc zmiana strony go nie rusza. */
@Stable
internal class LensSurface {
    /**
     * [corner] = null to pigułka: rogi zaokrąglone do końca. [label] to połowa szerokości napisu na środku w pikselach:
     * tylko pod nim obraz cichnie, a obok widać listę. 0 = cichnie całe szkło.
     */
    data class Glass(val rect: Rect, val corner: Dp?, val label: Float = 0f)

    private class Place(val at: LayoutCoordinates, val corner: Dp?)

    private var layer: LayoutCoordinates? = null
    private val places = LinkedHashMap<String, Place>()
    private val labels = HashMap<String, LayoutCoordinates>()

    /** Od góry ekranu. Nad pierwszym szkłem lista znika. */
    var glasses by mutableStateOf(emptyList<Glass>())
        private set

    val layerModifier: Modifier = Modifier.onGloballyPositioned { layer = it; refresh() }

    /** Na jakiej długości lista znika przy dole ekranu. */
    var bottomFade by mutableStateOf(0.dp)

    /** Gdzie na ekranie widać brzeg kart z tej listy: pod ostatnim szkłem i nad wygaszonym dołem. */
    fun rimZone(density: Density): RimZone? = with(density) {
        val base = layer?.takeIf { it.isAttached } ?: return null
        val top = base.localToRoot(Offset(0f, glasses.maxOfOrNull { it.rect.bottom } ?: 0f)).y
        val bottom = base.localToRoot(Offset(0f, base.size.height.toFloat())).y
        RimZone(top, 12.dp.toPx(), bottom, bottomFade.toPx().coerceAtLeast(1f))
    }

    fun glass(key: String, corner: Dp? = null): Modifier =
        Modifier.onGloballyPositioned { places[key] = Place(it, corner); refresh() }

    /** Napis na środku szkła [key]. Prawy koniec wystarczy, bo z lewej jest tyle samo miejsca. */
    fun label(key: String): Modifier = Modifier.onGloballyPositioned { labels[key] = it; refresh() }

    /** Szkło, które zniknęło. Pozostałe mogą się przy tym nie ruszyć, więc samo położenie by tego nie wykryło. */
    fun remove(key: String) {
        places.remove(key)
        refresh()
    }

    private fun refresh() {
        val base = layer?.takeIf { it.isAttached } ?: return
        places.values.removeAll { !it.at.isAttached }
        labels.values.removeAll { !it.isAttached }
        val now = places
            .map { (key, place) ->
                val rect = base.localBoundingBoxOf(place.at, clipBounds = false)
                val end = labels[key]?.let { base.localBoundingBoxOf(it, clipBounds = false).right }
                Glass(rect, place.corner, if (end == null) 0f else (end - rect.center.x).coerceAtLeast(0f))
            }
            .sortedBy { it.rect.top }
            .take(MAX_GLASSES)
        if (now != glasses) glasses = now
    }

    companion object {
        /** W Bibliotece w jednym rzędzie stoją trzy: pasek, ołówek i zębatka. Shader ma tyle samo miejsc. */
        const val MAX_GLASSES = 3
    }
}

@Composable
internal fun rememberLensSurface(): LensSurface = remember { LensSurface() }

/**
 * Lista przejeżdżająca pod szkłem: w obrębie [LensSurface.glasses] obraz jest wygięty, a u góry i u dołu ekranu znika.
 * [glass] = false (np. tryb edycji) chowa listę pod nagłówkiem o wysokości [header], jak zwykłe [scrollFade].
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.underGlass(
    surface: LensSurface,
    header: Dp,
    bottom: Dp,
    glass: Boolean,
    hiddenAbove: () -> Float,
    hiddenBelow: () -> Float
): Modifier {
    val density = LocalDensity.current
    val shader = remember { lensShader(LENS_SHADER) } ?: return this
    val fadePx = with(density) { PAGE_FADE.toPx() }
    val above by remember(surface, fadePx) { derivedStateOf { (hiddenAbove() / fadePx).coerceIn(0f, 1f) } }
    val below by remember(surface, fadePx) { derivedStateOf { (hiddenBelow() / fadePx).coerceIn(0f, 1f) } }
    val lightInk = ActiveTheme.hasDarkInkGlass
    val band = rememberGraphicsLayer()
    // W tle system kasuje zawartość warstwy, więc po każdym powrocie trzeba ją nagrać od nowa. Bez tego pas jest pusty.
    val returns = remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { returns.intValue++ }
    SideEffect { surface.bottomFade = bottom }
    return this
        .then(surface.layerModifier)
        .graphicsLayer { clip = true }
        .drawWithContent {
            returns.intValue
            // Dopóki nic nie wystaje, efektu nie ma wcale i lista rysuje się tak tanio jak bez szkła.
            if (above <= 0f && below <= 0f) {
                drawContent()
                return@drawWithContent
            }
            // Shader liczy się tylko w pasie szkła, a wygaszanie tylko przy dole. Dla całego ekranu większość pracy szła
            // na punkty, w których nic się nie zmienia. Środek listy rysuje się wprost.
            val glasses = if (glass) surface.glasses else emptyList()
            val bandEnd = when {
                above <= 0f && glasses.isEmpty() -> 0f
                glasses.isEmpty() -> (header + PAGE_FADE).toPx()
                else -> glasses.maxOf { it.rect.bottom } + BAND_MARGIN.toPx()
            }.let { ceil(it).coerceIn(0f, size.height) }
            val tailStart = if (below > 0f) floor(size.height - bottom.toPx()).coerceIn(bandEnd, size.height) else size.height

            if (tailStart > bandEnd) clipRect(top = bandEnd, bottom = tailStart) { this@drawWithContent.drawContent() }
            if (tailStart < size.height) {
                val tail = Rect(0f, tailStart, size.width, size.height)
                drawContext.canvas.withSaveLayer(tail, Paint()) {
                    clipRect(top = tailStart) {
                        this@drawWithContent.drawContent()
                        drawRect(
                            fadeBrush(below, from = size.height, to = size.height - bottom.toPx()),
                            topLeft = tail.topLeft,
                            size = tail.size,
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
            }
            if (bandEnd > 0f) {
                fun corner(i: Int): Float {
                    val g = glasses.getOrNull(i) ?: return 0f
                    return minOf(g.corner?.toPx() ?: Float.MAX_VALUE, g.rect.width / 2f, g.rect.height / 2f)
                }
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("dp", this.density)
                repeat(LensSurface.MAX_GLASSES) { i ->
                    val r = glasses.getOrNull(i)?.rect
                    shader.setFloatUniform("g$i", r?.center?.x ?: 0f, r?.center?.y ?: 0f, (r?.width ?: 0f) / 2f, (r?.height ?: 0f) / 2f)
                }
                shader.setFloatUniform("corners", corner(0), corner(1), corner(2))
                fun label(i: Int) = glasses.getOrNull(i)?.label ?: 0f
                shader.setFloatUniform("labels", label(0), label(1), label(2))
                shader.setFloatUniform("glass", if (glass) 1f else 0f)
                shader.setFloatUniform("above", above)
                shader.setFloatUniform("header", header.toPx(), PAGE_FADE.toPx())
                shader.setFloatUniform("below", bottom.toPx(), below)
                shader.setFloatUniform("look", LensLook.BEND.toPx(), LensLook.DEPTH.toPx())
                shader.setFloatUniform("light", if (lightInk) 1f else 0f)
                band.clip = true
                band.renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                band.record(size = IntSize(ceil(size.width).toInt(), bandEnd.toInt())) { this@drawWithContent.drawContent() }
                drawLayer(band)
            }
        }
}

/** Pas efektu kończy się kawałek pod ostatnim szkłem, bo tyle sięga jego cień. */
private val BAND_MARGIN = 28.dp

/** Jedno wejście dla stron: soczewka, a gdy jej nie ma, zwykłe wygaszanie pod nagłówkiem. */
@Composable
internal fun Modifier.pageEdges(state: ScrollState, surface: LensSurface, header: Dp, glass: Boolean = true): Modifier =
    if (LocalLiquidLens.current && lensSupported()) {
        underGlass(surface, header, pageBottomFade(), glass, { state.value.toFloat() }, { (state.maxValue - state.value).toFloat() })
    } else {
        scrollFade(state, PAGE_FADE, pageBottomFade())
    }

@Composable
internal fun Modifier.pageEdges(state: LazyGridState, surface: LensSurface, header: Dp): Modifier =
    if (LocalLiquidLens.current && lensSupported()) {
        underGlass(surface, header, pageBottomFade(), true, { state.hiddenAbove() }, { state.hiddenBelow() })
    } else {
        scrollFade(state, PAGE_FADE, pageBottomFade())
    }

@Composable
internal fun Modifier.pageEdges(state: LazyListState, surface: LensSurface, header: Dp): Modifier =
    if (LocalLiquidLens.current && lensSupported()) {
        underGlass(surface, header, pageBottomFade(), true, { state.hiddenAbove() }, { state.hiddenBelow() })
    } else {
        scrollFade(state, PAGE_FADE, pageBottomFade())
    }

/** Efekt kropli na napisach pod nią. Null, gdy kropla stoi albo telefon nie ma shaderów. */
internal class DropLens private constructor(private val shader: RuntimeShader) {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(
        drop: Rect,
        press: Float,
        density: Density,
        corner: Float = minOf(drop.width, drop.height) / 2f,
        bend: Dp = LensLook.DROP_BEND,
        zoom: Float = LensLook.DROP_ZOOM,
        /** Jak daleko od brzegu sięga wygięcie. Domyślnie tyle, ile promień rogu. */
        depth: Dp = Dp.Unspecified,
        /** Rozjaśnienie samego brzegu: pod przyciemnioną kartą wygięcie inaczej by zginęło. */
        glow: Float = 0f,
        /** Efekt nałożony wcześniej, np. rozmycie pulpitu. Szkło wygina wtedy już rozmyty obraz. */
        under: androidx.compose.ui.graphics.RenderEffect? = null
    ): androidx.compose.ui.graphics.RenderEffect = with(density) {
        shader.setFloatUniform("dp", this.density)
        shader.setFloatUniform("drop", drop.center.x, drop.center.y, drop.width / 2f, drop.height / 2f)
        shader.setFloatUniform("look", bend.toPx() * press, LensLook.DROP_RAINBOW * press, 1f + zoom * press, glow * press)
        val round = corner.coerceAtLeast(1f)
        shader.setFloatUniform("rim", round, if (depth == Dp.Unspecified) round * 0.95f else depth.toPx())
        val glass = RenderEffect.createRuntimeShaderEffect(shader, "content")
        (if (under == null) glass else RenderEffect.createChainEffect(glass, under.asAndroidRenderEffect())).asComposeRenderEffect()
    }

    companion object {
        /** Jeden na aplikację: gotowy efekt kopiuje ustawienia shadera, a w Ustawieniach takich gałek są dziesiątki. */
        val shared: DropLens? by lazy { if (lensSupported()) lensShader(DROP_SHADER)?.let { DropLens(it) } else null }
    }
}

/** Sterownik, który nie przyjmie shadera, nie może wywrócić pulpitu: wtedy po prostu nie ma soczewki. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun lensShader(source: String): RuntimeShader? = try {
    RuntimeShader(source)
} catch (e: RuntimeException) {
    Log.w("Nivert/Szklo", "Shader soczewki odrzucony, zostaje zwykłe szkło", e)
    null
}

internal const val LENS_MATH = """
float edge(float2 p, float4 b, float r) {
    float2 q = abs(p - b.xy) - b.zw + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
float2 outward(float2 p, float4 b, float r) {
    float2 q = p - b.xy;
    float2 s = float2(q.x < 0.0 ? -1.0 : 1.0, q.y < 0.0 ? -1.0 : 1.0);
    float2 c = abs(q) - b.zw + r;
    if (c.x > 0.0 && c.y >= 0.0) return s * c / max(length(c), 0.001);
    return c.x > c.y ? float2(s.x, 0.0) : float2(0.0, s.y);
}
"""

internal const val LENS_SHADER = LENS_MATH + """
uniform shader content;
uniform float2 size;
uniform float dp;
uniform float4 g0;
uniform float4 g1;
uniform float4 g2;
uniform float3 corners;
uniform float3 labels;
uniform float glass;
uniform float above;
uniform float2 header;
uniform float2 below;
uniform float2 look;
uniform float light;

half4 through(float2 p, float4 g, float r, float d, float word) {
    // Czyste grube szkło: środek stoi spokojnie, a im bliżej brzegu, tym mocniej obraz ucieka w głąb, jak pod kroplą.
    // Brzeg jest ostry i bez rozszczepiania kolorów. Rozmywa się tylko środek paska, tam gdzie leży napis albo znak.
    float t = clamp(1.0 + d / min(look.y, r), 0.0, 1.0);
    // Pigułka z napisem jest niska: pełne wygięcie z obu brzegów zostawiało z listy tylko wąski pasek pośrodku.
    float bend = look.x * (word > 0.0 ? 0.5 : 1.0);
    float2 from = p - outward(p, g, r) * bend * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
    half4 c = content.eval(from);
    // Kolory zostają żywe. Cichnie tylko obraz pod samym napisem albo znakiem, a na karcie, gdzie leżą przyciski, cały środek.
    float card = smoothstep(28.5 * dp, 32.0 * dp, g.w);
    // Obok napisu szkło jest przejrzyste jak w pasku trybów, żeby było widać, co pod nim przejeżdża.
    float aside = word > 0.0 ? smoothstep(word, word + 30.0 * dp, abs(p.x - g.x)) : 0.0;
    float calm = (1.0 - card) * (1.0 - smoothstep(0.35, 0.95, t)) * (1.0 - aside);
    if (calm > 0.0) {
        float2 turn = float2(1.0, 0.0);
        for (int i = 1; i < 14; i++) {
            turn = float2(-0.737 * turn.x - 0.676 * turn.y, 0.676 * turn.x - 0.737 * turn.y);
            c += content.eval(from + turn * sqrt(float(i) / 13.0) * 11.0 * dp * calm);
        }
        c /= 14.0;
    }
    // Pod napisem treść blednie, a nie czernieje: ciemna plama wokół słowa wyglądałaby jak brud na szkle.
    c *= half(1.0 - 0.74 * calm);
    float quiet = mix(0.08, 0.10 + 0.42 * (1.0 - t), card);
    c.rgb = half3(mix(float3(c.rgb), float3(c.a * light), quiet));
    return c;
}

half4 main(float2 p) {
    float tail = below.y * (1.0 - smoothstep(0.0, below.x, size.y - p.y));
    float keep = 1.0 - tail;
    if (glass < 0.5) {
        float top = smoothstep(header.x, header.x + header.y, p.y);
        return content.eval(p) * half(keep * mix(p.y < header.x ? 0.0 : 1.0, top, above));
    }
    float d0 = g0.z > 0.0 ? edge(p, g0, corners.x) : 1e5;
    float d1 = g1.z > 0.0 ? edge(p, g1, corners.y) : 1e5;
    float d2 = g2.z > 0.0 ? edge(p, g2, corners.z) : 1e5;
    if (d0 < 0.0) return through(p, g0, corners.x, d0, labels.x);
    if (d1 < 0.0) return through(p, g1, corners.y, d1, labels.y);
    if (d2 < 0.0) return through(p, g2, corners.z, d2, labels.z);
    float d = min(d0, min(d1, d2));
    // Lista wjeżdża pod szkło i już nad nim nie wychodzi: skrawek treści między paskiem a zegarem wyglądał jak błąd.
    keep *= smoothstep(g0.y - 4.0 * dp, g0.y + g0.w, p.y);
    half4 c = content.eval(p) * half(keep);
    float shade = above * 0.20 * exp(-d / (6.0 * dp)) * smoothstep(-8.0 * dp, 12.0 * dp, p.y - g0.y) * (1.0 - 0.6 * light);
    return half4(c.rgb * half(1.0 - shade), c.a + half(shade) * (1.0 - c.a));
}
"""

internal const val DROP_SHADER = LENS_MATH + """
uniform shader content;
uniform float dp;
uniform float4 drop;
uniform float2 rim;
uniform float4 look;

half4 main(float2 p) {
    float d = edge(p, drop, rim.x);
    if (d >= 0.0) return content.eval(p);
    float t = clamp(1.0 + d / rim.y, 0.0, 1.0);
    float2 n = outward(p, drop, rim.x) * look.x * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
    float2 m = drop.xy + (p - drop.xy) / look.z;
    half4 r = content.eval(m - n * (1.0 - look.y));
    half4 g = content.eval(m - n);
    half4 b = content.eval(m - n * (1.0 + look.y));
    float a = max(g.a, max(r.a, b.a));
    return half4(min(half3(r.r, g.g, b.b) * half(1.0 + look.w * t * t * min(1.0, -0.5 * d)), half3(half(a))), half(a));
}
"""
