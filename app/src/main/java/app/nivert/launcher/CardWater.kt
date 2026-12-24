package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// Karta jak szklanka z wodą: w muzyce się napełnia, w minutniku opróżnia.

/**
 * Miejsce karty na ekranie dla tego, co pokazuje pod sobą tapetę. Czytane przy rysowaniu, więc podczas przesuwania stron
 * karta rysuje się od nowa. Bez tego krople i woda jechały z kawałkiem tapety z poprzedniego miejsca.
 */
@Stable
internal class CardOnScreen {
    private var at: LayoutCoordinates? = null
    private var moves by mutableIntStateOf(0)

    fun moved(to: LayoutCoordinates) {
        at = to
        moves++
    }

    /** Lewy górny róg karty i rozmiar ekranu. Null, gdy karty jeszcze nie ma. */
    fun read(): Pair<Offset, Size>? {
        moves
        val card = at?.takeIf { it.isAttached } ?: return null
        val screen = card.findRootCoordinates().size
        return card.localToRoot(Offset.Zero) to Size(screen.width.toFloat(), screen.height.toFloat())
    }
}

/** Kształt wody. Odległości w dp, czas w sekundach. Te same fale liczy shader [WATER_SHADER]. */
internal object Waves {
    /**
     * Wysokość fali od około -0,35 do 0,55 w miejscu [x]. Prawdziwa fala nie jest sinusoidą: ma ostry grzbiet i szeroką dolinę,
     * a krótsze fale jadą po dłuższych, wolniej od nich i w różne strony. [far] to odległość w głąb szklanki.
     */
    fun height(x: Float, time: Float, far: Float): Float {
        var at = x
        var a = 1f
        var k = 0.046f
        var w = 1.35f
        var way = 1f
        var sum = 0f
        var all = 0f
        for (i in 0 until 4) {
            val turn = at * k * way + time * w + far * (1.3f + 0.9f * i) + 2.1f * i
            val e = exp(sin(turn) - 1f)
            sum += a * e
            all += a
            at -= e * cos(turn) * way * a * 4f
            a *= 0.42f
            k *= 1.75f
            w *= 1.32f
            way = -way
        }
        return sum / all - 0.466f
    }

    /** Wysokość fal w dp: [swell] od spokojnej wody (0) do grającej muzyki (1). */
    fun tall(swell: Float): Float = 3f + 40f * swell

    /** Poziom wody od góry karty. Przy zerze na dnie coś jeszcze zostaje, chyba że szklanka ma się opróżnić ([dry]). */
    fun level(fraction: Float, cardHeight: Float, dry: Boolean = false): Float {
        val lowest = cardHeight - if (dry) DRY else EMPTY
        return lowest - fraction.coerceIn(0f, 1f) * (lowest - FULL)
    }

    /** O ile palec przesunięty w górę o [up] dp zmienia miejsce w utworze. */
    fun seek(up: Float, cardHeight: Float): Float = up / (cardHeight - EMPTY - FULL).coerceAtLeast(1f)

    /** Odsunięcie kropli od boku karty, żeby przy zaokrąglonych rogach też leżała w środku. */
    fun side(y: Float, cardHeight: Float, corner: Float): Float {
        val into = (corner - minOf(y, cardHeight - y)).coerceIn(0f, corner)
        return DROP_SIDE + corner - sqrt(corner * corner - into * into)
    }

    /** Kolor okładki przygaszony pod białe napisy albo rozjaśniony pod ciemne. */
    fun tint(cover: Color, darkInk: Boolean): Color {
        // Najpierw żywszy, bo samo przyciemnienie robiło z pomarańczowego brąz.
        val top = maxOf(cover.red, cover.green, cover.blue)
        fun vivid(v: Float) = (top - (top - v) * 1.35f).coerceIn(0f, 1f)
        var c = Color(vivid(cover.red), vivid(cover.green), vivid(cover.blue))
        repeat(16) {
            val l = c.luminance()
            if (darkInk && l < 0.42f) c = lerp(c, Color.White, 0.14f)
            if (!darkInk && l > 0.26f) c = lerp(c, Color.Black, 0.08f)
        }
        return c
    }

    private const val EMPTY = 12f
    private const val FULL = 9f
    private const val DRY = -14f
    private const val DROP_SIDE = 10f
}

/** Ruch wody: [time] stoi na spokojnej wodzie, a [swell] rośnie, gdy coś płynie albo gdy poziom się zmienił. */
@Stable
internal class WaterMotion {
    var time by mutableFloatStateOf(START_S)
    var swell by mutableFloatStateOf(0f)
    private var stir = 0f
    private var last = -1f

    /** Jedna klatka, w której woda faluje z siłą [flow]. Zwraca false, gdy woda się uspokoiła i nie trzeba jej dalej rysować. */
    fun step(seconds: Float, flow: Float, place: Float): Boolean {
        val moved = if (last < 0f) 0f else abs(place - last)
        last = place
        stir = (stir * exp(-seconds * 1.1f) + moved * 2.2f).coerceAtMost(0.6f)
        val goal = flow + stir
        swell += (goal - swell) * (1f - exp(-seconds * 1.6f))
        time += seconds * (swell / FULL_SPEED).coerceIn(0f, 1.25f)
        return flow > 0f || swell > 0.012f
    }

    companion object {
        /** Przy takich falach czas wody płynie normalnie. Niższe są też wolniejsze. */
        private const val FULL_SPEED = 0.62f
        private const val START_S = 20f
    }
}

private const val FRAME_NS = 15_000_000L

@Composable
private fun rememberWaterMotion(place: () -> Float, flow: Float, held: Boolean, active: Boolean): WaterMotion {
    val motion = remember { WaterMotion() }
    val owner = LocalLifecycleOwner.current
    val saving by rememberPowerSaveMode()
    val latest by rememberUpdatedState(place)
    val seen = LocalPageSeen.current
    LaunchedEffect(flow, held, active, saving, owner, seen) {
        if (!active) return@LaunchedEffect
        if (saving) {
            motion.swell = flow
            return@LaunchedEffect
        }
        owner.whileSeen(seen) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                // Fale są wolne, więc 60 klatek wystarcza także na ekranie 120 Hz.
                if (now - last < FRAME_NS) continue
                val go = motion.step(((now - last) / 1e9f).coerceAtMost(0.1f), flow, latest())
                last = now
                if (!go && !held) break
            }
        }
    }
    return motion
}

@Stable
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class WaterPen(private val photo: Bitmap?, private val shader: RuntimeShader) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        // Shader bez podpiętego obrazu nie rysuje się wcale, więc bez tapety dostaje jeden pusty piksel.
        val image = BitmapShader(photo ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        image.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader("photo", image)
    }

    fun draw(scope: DrawScope, corner: Float, root: Offset, screen: Size, zoomIn: Float, level: Float, motion: WaterMotion, tint: Color, darkInk: Boolean) = with(scope) {
        if (size.width < 8f || size.height < 8f) return@with
        val fits = photo != null && WallpaperFit.matches(photo.width, photo.height, screen.width, screen.height)
        shader.setFloatUniform("card", size.width / 2f, size.height / 2f, size.width / 2f, size.height / 2f)
        shader.setFloatUniform("corner", minOf(corner, size.width / 2f, size.height / 2f))
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("origin", root.x, root.y)
        shader.setFloatUniform("mid", screen.width / 2f, screen.height / 2f, (photo?.width ?: 1) / 2f, (photo?.height ?: 1) / 2f)
        shader.setFloatUniform("zoom", (photo?.width ?: 1) / (screen.width.coerceAtLeast(1f) * WallpaperCopy.systemZoom))
        shader.setFloatUniform("magnify", 1f / zoomIn)
        shader.setFloatUniform("seen", if (fits) 1f else 0f)
        shader.setFloatUniform("time", motion.time)
        shader.setFloatUniform("level", level)
        shader.setFloatUniform("tall", Waves.tall(motion.swell))
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
        shader.setFloatUniform("light", if (darkInk) 1f else 0f)
        paint.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }
}

/** Null bez Płynnego szkła, przy oszczędzaniu baterii i na telefonach bez shaderów. Wtedy wodę rysuje [flatWater]. */
@Composable
private fun rememberWaterPen(photo: Bitmap?): WaterPen? {
    if (!LocalLiquidLens.current || !lensSupported()) return null
    return remember(photo) { lensShader(WATER_SHADER)?.let { WaterPen(photo, it) } }
}

/** Ta sama woda bez shadera: dalsza i bliższa fala w kolorze motywu. */
private fun DrawScope.flatWater(path: Path, level: Float, motion: WaterMotion, color: Color, body: Float) {
    val tall = Waves.tall(motion.swell)
    val wide = size.width / density
    fun wave(far: Float, up: Float) {
        path.reset()
        path.moveTo(0f, size.height)
        var x = 0f
        while (true) {
            path.lineTo(x * density, (level - up - tall * Waves.height(x, motion.time, far)) * density)
            if (x >= wide) break
            x = (x + 3f).coerceAtMost(wide)
        }
        path.lineTo(size.width, size.height)
        path.close()
    }
    wave(1f, 7f)
    drawPath(path, color.copy(alpha = body * 0.55f))
    wave(0f, 0f)
    drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = body * 0.75f), color.copy(alpha = body)), startY = level * density, endY = size.height))
}

/** Woda w jednej karcie. */
@Stable
internal class CardWater(val motion: WaterMotion, val corner: Float, private val place: () -> Float, private val dry: Boolean) {
    fun level(high: Float): Float = Waves.level(place(), high, dry)

    /** Miejsce na tafli przy prawym brzegu karty o wymiarach w dp. */
    fun shore(wide: Float, high: Float): Offset {
        val level = level(high)
        val x = wide - Waves.side(level, high, corner)
        return Offset(x, level - Waves.tall(motion.swell) * Waves.height(x, motion.time, 0f))
    }
}

/**
 * [place] = jak pełna jest szklanka, czytane przy rysowaniu. [flow] = siła fal, 0 to woda, która się uspokaja i staje.
 * [dry] = przy zerze szklanka jest pusta. [held] = ktoś trzyma wodę palcem.
 */
@Composable
internal fun rememberCardWater(corner: Dp, flow: Float, active: Boolean, dry: Boolean = false, held: Boolean = false, place: () -> Float): CardWater {
    val motion = rememberWaterMotion(place, flow, held, active)
    val latest by rememberUpdatedState(place)
    return remember(motion, corner, dry) { CardWater(motion, corner.value, { latest() }, dry) }
}

/** Poziom dochodzi spokojnie do miejsca, które samo się w tym czasie przesuwa. */
internal suspend fun glideTo(from: Float, goal: () -> Float, set: (Float) -> Unit) =
    animate(0f, 1f, animationSpec = tween(900)) { p, _ -> set(from + (goal() - from) * p) }

/** Woda pod napisami karty. [over] rysuje coś jeszcze na tafli. */
@Composable
internal fun Modifier.cardWater(water: CardWater, color: Color, over: DrawScope.() -> Unit = {}): Modifier {
    val darkInk = ActiveTheme.isLight
    val tint = remember(color, darkInk) { Waves.tint(color, darkInk) }
    val pen = if (ActiveTheme.isFlat) null else rememberWaterPen(LocalWallpaperRims.current?.takeIf { it.clear }?.pagePen?.photo)
    val path = remember { Path() }
    val place = remember { CardOnScreen() }
    return this
        .onGloballyPositioned { place.moved(it) }
        .drawBehind {
            val level = water.level(size.height / density)
            val at = place.read()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && pen != null && at != null) {
                pen.draw(this, water.corner * density, at.first, at.second, CARD_ZOOM, level, water.motion, tint, darkInk)
            } else {
                flatWater(path, level, water.motion, tint, if (darkInk) 0.62f else 0.55f)
            }
            over()
        }
        // Napisy i przyciski mają własną warstwę, więc ruch wody ich nie rysuje.
        .graphicsLayer()
}

internal const val WATER_SHADER = LENS_MATH + """
uniform shader photo;
uniform float4 card;
uniform float corner;
uniform float dp;
uniform float2 origin;
uniform float4 mid;
uniform float zoom;
uniform float magnify;
uniform float seen;
uniform float time;
uniform float level;
uniform float tall;
uniform float3 tint;
uniform float light;

// x = wysokość, y = nachylenie. Ten sam wzór co Waves.height.
float2 waves(float x, float t, float far) {
    float at = x;
    float a = 1.0;
    float k = 0.046;
    float w = 1.35;
    float way = 1.0;
    float h = 0.0;
    float s = 0.0;
    float all = 0.0;
    for (int i = 0; i < 4; i++) {
        float turn = at * k * way + t * w + far * (1.3 + 0.9 * float(i)) + 2.1 * float(i);
        float e = exp(sin(turn) - 1.0);
        float slope = e * cos(turn) * way;
        h += a * e;
        s += a * k * slope;
        all += a;
        at -= slope * a * 4.0;
        a *= 0.42;
        k *= 1.75;
        w *= 1.32;
        way = -way;
    }
    return float2(h / all - 0.466, s / all);
}

half4 main(float2 p) {
    float d = edge(p, card, corner);
    if (d >= 0.0) return half4(0.0);
    float2 q = p / dp;
    float wide = 2.0 * card.z / dp;
    // Woda lekko wspina się po szkle.
    float climb = 2.2 * (exp(-q.x / 3.5) + exp(-(wide - q.x) / 3.5));
    float front = level - tall * waves(q.x, time, 0.0).x - climb;
    float back = level - 8.0 - 0.80 * tall * waves(q.x, time, 1.0).x - climb;
    float top = min(front, back);
    if (q.y < top - 1.0) return half4(0.0);
    float3 bright = mix(tint, float3(1.0), 0.55);
    float4 ink;
    if (q.y < front) {
        // Tafla widziana trochę z góry: od dalszego brzegu szklanki do bliższego.
        float far = clamp((front - q.y) / max(front - back, 0.5), 0.0, 1.0);
        float s = waves(q.x * (1.0 + 0.10 * far), time, far).y * tall;
        float shine = smoothstep(-0.15, 0.75, s);
        float line = exp(-(q.y - top) * (q.y - top) / 0.7);
        float a = 0.40 + 0.30 * shine + 0.35 * line;
        ink = float4(mix(mix(tint, bright, 0.35 + 0.65 * shine), float3(1.0), 0.55 * max(line, shine * shine)), 1.0) * min(a, 0.95);
    } else {
        float deep = q.y - front;
        float down = smoothstep(0.0, 170.0, deep);
        // Tapeta pod wodą faluje razem z nią, najmocniej tuż pod taflą.
        float2 bend = float2(waves(q.x + deep * 0.45, time * 0.8, 2.0).y, waves(q.x * 0.6 - deep * 0.9, time * 0.7, 3.3).y) * (6.0 + 0.5 * tall) * 1.7;
        bend.y += 7.0 * exp(-deep / 5.0);
        float2 look = p + origin + bend * dp;
        float2 c = card.xy + origin;
        float3 through = float3(photo.eval((c + (look - c) * magnify - mid.xy) * zoom + mid.zw).rgb);
        // Siatka światła, jaką słońce rzuca przez fale.
        float2 u = float2(q.x, deep * 1.25) / 17.0;
        u += 0.55 * float2(sin(u.y * 1.7 + time * 0.55), sin(u.x * 1.4 - time * 0.45));
        u += 0.35 * float2(sin(u.y * 2.9 - time * 0.40), sin(u.x * 3.1 + time * 0.50));
        float net = 1.0 - min(abs(sin(u.x)), abs(sin(u.y * 0.9 + 0.6 * u.x)));
        net = pow(net, 7.0) * exp(-deep / 95.0) * smoothstep(1.0, 9.0, deep) * (0.35 + 0.65 * clamp(tall / 25.0, 0.0, 1.0));
        float line = exp(-deep * deep / 1.4);
        float under = 0.20 * exp(-(deep - 2.0) * (deep - 2.0) / 7.0) * (1.0 - line);
        float thick = mix(0.40, 0.62, down);
        // Woda zabiera ze światła wszystko poza swoim kolorem, więc tapeta pod nią zostaje wyraźna.
        float3 soaked = through * mix(float3(0.55) + 0.55 * tint, float3(0.45) + 0.55 * tint, light);
        float3 wet = mix(soaked, tint, thick);
        wet += (bright - wet) * (0.42 * net);
        wet *= 1.10 - 0.30 * down;
        wet = mix(wet * (1.0 - under), mix(bright, float3(1.0), 0.6), 0.85 * line);
        float a = max(thick, 0.85 * line);
        ink = mix(float4(mix(tint, bright, max(0.45 * net, line)) * a, a), float4(clamp(wet, float3(0.0), float3(1.0)), 1.0), seen);
    }
    return half4(ink) * half(clamp((q.y - top) * dp + 0.5, 0.0, 1.0) * clamp(-d, 0.0, 1.0));
}
"""
