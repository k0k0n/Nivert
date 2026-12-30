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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

// Karta jak szklanka z wodą: w muzyce się napełnia, w minutniku opróżnia.

/** Kształt wody. Odległości w dp, czas w sekundach. Te same fale liczy shader [WATER_SHADER]. */
internal object Waves {
    /**
     * Wysokość fali od około -0,35 do 0,55 w miejscu [x]. Prawdziwa fala nie jest sinusoidą: ma ostry grzbiet i szeroką dolinę,
     * a krótsze fale jadą po dłuższych, wolniej od nich i w różne strony. [far] to odległość w głąb szklanki.
     */
    fun height(x: Float, time: Float, far: Float): Float {
        var at = x
        var a = 1f
        var k = 0.030f
        var w = 1.15f
        var way = 1f
        var sum = 0f
        var all = 0f
        for (i in 0 until 4) {
            val turn = at * k * way + time * w + far * (1.1f + 0.8f * i) + 2.1f * i
            val e = exp(sin(turn) - 1f)
            sum += a * e
            all += a
            at -= e * cos(turn) * way * a * 4f
            a *= 0.36f
            k *= 1.9f
            w *= 1.35f
            way = -way
        }
        return sum / all - 0.466f
    }

    /** Wysokość fal w dp: [swell] od spokojnej wody (0) do grającej muzyki (1). */
    fun tall(swell: Float): Float = 2.5f + 36f * swell

    /** Poziom wody od góry karty. Przy zerze na dnie coś jeszcze zostaje, chyba że szklanka ma się opróżnić ([dry]). */
    fun level(fraction: Float, cardHeight: Float, dry: Boolean = false): Float {
        val lowest = cardHeight - if (dry) DRY else EMPTY
        return lowest - fraction.coerceIn(0f, 1f) * (lowest - FULL)
    }

    /** O ile palec przesunięty w górę o [up] dp zmienia miejsce w utworze. */
    fun seek(up: Float, cardHeight: Float, dry: Boolean = false): Float = up / (cardHeight - (if (dry) DRY else EMPTY) - FULL).coerceAtLeast(1f)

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
    val saving = LocalLightLook.current
    val latest by rememberUpdatedState(place)
    val seen = LocalPageSeen.current
    val resting = LocalScreenResting.current
    LaunchedEffect(flow, held, active, saving, owner, seen) {
        if (!active) return@LaunchedEffect
        if (saving) {
            motion.swell = flow
            return@LaunchedEffect
        }
        owner.whileSeen(seen) {
            var last = withFrameNanos { it }
            while (true) {
                if (resting()) delay(ScreenRest.SLOW_WAIT_MS)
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
    fun wave(far: Float, up: Float, high: Float) {
        path.reset()
        path.moveTo(0f, size.height)
        var x = 0f
        while (true) {
            path.lineTo(x * density, (level - up - high * Waves.height(x * (1f - 0.08f * far) + 9f * far, motion.time, far)) * density)
            if (x >= wide) break
            x = (x + 3f).coerceAtMost(wide)
        }
        path.lineTo(size.width, size.height)
        path.close()
    }
    wave(1f, 7f + 0.10f * tall, tall * 0.62f)
    drawPath(path, color.copy(alpha = body * 0.55f))
    wave(0f, 0f, tall)
    drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = body * 0.75f), color.copy(alpha = body)), startY = level * density, endY = size.height))
}

/** Ile wody widać na karcie. W stosie schowana karta wystaje samym dnem, więc bez tego byłby tam pas gołego koloru. */
internal val LocalWaterStrength = staticCompositionLocalOf<() -> Float> { { 1f } }

/** Woda w jednej karcie. */
@Stable
internal class CardWater(val motion: WaterMotion, val corner: Float, private val levelAt: (high: Float) -> Float) {
    /** Tafla w dp od góry karty o wysokości [high]. */
    fun level(high: Float): Float = levelAt(high)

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
    return remember(motion, corner, dry) { CardWater(motion, corner.value) { Waves.level(latest(), it, dry) } }
}

/** Woda o poziomie, który sam się nie zmienia. Porusza ją [touch]: miejsce czegoś, co po niej płynie. */
@Composable
internal fun rememberStillWater(corner: Dp, active: Boolean, held: Boolean, touch: () -> Float, levelAt: (high: Float) -> Float): CardWater {
    val motion = rememberWaterMotion(touch, flow = 0f, held, active)
    val latest by rememberUpdatedState(levelAt)
    return remember(motion, corner) { CardWater(motion, corner.value) { latest(it) } }
}

/** Poziom dochodzi spokojnie do miejsca, które samo się w tym czasie przesuwa. */
internal suspend fun glideTo(from: Float, goal: () -> Float, set: (Float) -> Unit) =
    animate(0f, 1f, animationSpec = tween(900)) { p, _ -> set(from + (goal() - from) * p) }

/**
 * Woda pod napisami karty. [over] rysuje coś jeszcze na tafli.
 * [night] i [dark] przechodzą w inny kolor bez składania karty od nowa: 0 to [color], 1 to [night].
 */
@Composable
internal fun Modifier.cardWater(water: CardWater, color: Color, night: Color = color, dark: () -> Float = { 0f }, over: DrawScope.() -> Unit = {}): Modifier {
    val darkInk = ActiveTheme.isLight
    val day = remember(color, darkInk) { Waves.tint(color, darkInk) }
    val late = remember(night, darkInk) { Waves.tint(night, darkInk) }
    val pen = if (ActiveTheme.isFlat) null else rememberWaterPen(LocalWallpaperRims.current?.takeIf { it.clear }?.pagePen?.photo)
    val path = remember { Path() }
    val place = remember { CardOnScreen() }
    val strength = LocalWaterStrength.current
    val veil = remember { androidx.compose.ui.graphics.Paint() }
    return this
        .onGloballyPositioned { place.moved(it) }
        .drawBehind {
            val seen = strength()
            if (seen <= 0f) return@drawBehind
            if (seen < 1f) {
                veil.alpha = seen
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), veil)
            }
            val level = water.level(size.height / density)
            val at = place.read()
            val tint = if (night == color) day else lerp(day, late, dark())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && pen != null && at != null) {
                pen.draw(this, water.corner * density, at.origin, at.screen, CARD_ZOOM, level, water.motion, tint, darkInk)
            } else {
                flatWater(path, level, water.motion, tint, if (darkInk) 0.62f else 0.55f)
            }
            over()
            if (seen < 1f) drawContext.canvas.restore()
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
    float k = 0.030;
    float w = 1.15;
    float way = 1.0;
    float h = 0.0;
    float s = 0.0;
    float all = 0.0;
    for (int i = 0; i < 4; i++) {
        float turn = at * k * way + t * w + far * (1.1 + 0.8 * float(i)) + 2.1 * float(i);
        float e = exp(sin(turn) - 1.0);
        float slope = e * cos(turn) * way;
        h += a * e;
        s += a * k * slope;
        all += a;
        at -= slope * a * 4.0;
        a *= 0.36;
        k *= 1.9;
        w *= 1.35;
        way = -way;
    }
    return float2(h / all - 0.466, s / all);
}

// Miękkie plamy bez krawędzi i bez powtórzeń, od 0 do 1.
float soft(float2 u) {
    float v = sin(u.x + 1.3 * sin(u.y * 0.7)) + sin(u.y * 1.3 + 1.1 * sin(u.x * 0.8 + 2.0)) + sin((u.x + u.y) * 0.73 + 1.7);
    return 0.5 + v / 6.0;
}

float3 paper(float2 look) {
    float2 c = card.xy + origin;
    return float3(photo.eval((c + (look - c) * magnify - mid.xy) * zoom + mid.zw).rgb);
}

half4 main(float2 p) {
    float d = edge(p, card, corner);
    if (d >= 0.0) return half4(0.0);
    float2 q = p / dp;
    float wide = 2.0 * card.z / dp;
    float side = min(q.x, wide - q.x);
    // Woda lekko wspina się po szkle.
    float climb = 2.4 * exp(-side / 4.0);
    float2 near = waves(q.x, time, 0.0);
    float front = level - tall * near.x - climb;
    // Im wyższe fale, tym bardziej widać taflę z góry.
    float back = level - 7.0 - 0.10 * tall - 0.62 * tall * waves(q.x * 0.92 + 9.0, time, 1.0).x - climb;
    float top = min(front, back);
    if (q.y < top - 1.0) return half4(0.0);
    float calm = clamp(tall / 16.0, 0.0, 1.0);
    float3 bright = mix(tint, float3(1.0), 0.55);
    float body = clamp((q.y - front) * dp + 0.5, 0.0, 1.0);
    float4 above = float4(0.0);
    float4 below = float4(0.0);
    if (body < 1.0) {
        // Tafla: im dalej od oka, tym bardziej odbija to, co nad nią, a bliżej widać przez nią kolor wody.
        float far = clamp((front - q.y) / max(front - back, 1.0), 0.0, 1.0);
        float2 r = float2(q.x, far * 26.0);
        float dent = (soft(float2(r.x * 0.13 + time * 0.7, r.y * 0.50 - time * 0.5)) + 0.6 * soft(float2(r.x * 0.31 - time * 0.9, r.y * 0.9 + time * 0.6)) - 0.8) * calm;
        float s = mix(near.y, waves(q.x * 0.92 + 9.0, time, 1.0).y, far) * tall + dent * 0.75;
        float3 mirror = paper(p + origin - float2(s * 9.0, 1.4 * (q.y - top) + 18.0) * dp);
        mirror = mix(mirror, float3(1.0), 0.22 + 0.10 * light);
        float glare = 0.28 + 0.52 * far * far;
        float3 deepTint = tint * mix(0.80, 1.0, light);
        float3 c = mix(mix(deepTint, bright, 0.22), mix(bright, mirror, seen), glare);
        // Słońce stoi z lewej u góry, więc łapią je tylko zbocza pochylone w jego stronę.
        float sun = smoothstep(0.05, 0.80, s);
        c = mix(c, float3(1.0), 0.80 * sun * sun);
        c *= 1.0 - 0.22 * exp(-(front - q.y) / 1.6);
        float a = mix(0.80, 0.55, far) + 0.2 * sun;
        above = float4(clamp(c, float3(0.0), float3(1.0)), 1.0) * min(a, 0.96) * smoothstep(0.0, 1.4, q.y - top + 0.35);
    }
    if (body > 0.0) {
        float deep = max(q.y - front, 0.0);
        float down = 1.0 - exp(-deep / 90.0);
        // Tapeta pod wodą kołysze się szeroko i spokojnie. Tuż pod taflą wygina ją sama fala.
        float2 bend = float2(
            soft(float2(q.x * 0.050 + time * 0.35, deep * 0.060 - time * 0.42)) - 0.5,
            soft(float2(q.x * 0.043 - time * 0.30 + 4.0, deep * 0.055 + time * 0.36)) - 0.5) * (7.0 + 0.55 * tall);
        bend.x -= near.y * tall * 16.0 * exp(-deep / 20.0);
        bend.y += 9.0 * exp(-deep / 7.0);
        float3 through = paper(p + origin + bend * dp);
        // Światło wchodzi przez fale i rozchodzi się w głąb szerokimi, miękkimi smugami.
        float lean = q.x - deep * 0.42;
        float beam = soft(float2(lean * 0.055 + time * 0.22, time * 0.31 + deep * 0.006)) * soft(float2(lean * 0.115 - time * 0.27, 3.0 + time * 0.2));
        beam = smoothstep(0.08, 0.78, beam) * exp(-deep / 58.0) * smoothstep(0.0, 16.0, deep);
        // Grzbiet fali skupia światło pod sobą, a dolina je rozprasza.
        float focus = clamp(0.5 + 1.5 * waves(q.x - deep * 0.30, time, 0.0).x, 0.0, 1.0) * exp(-deep / 34.0);
        float glow = exp(-deep / 30.0);
        float thick = mix(0.34, 0.66, down);
        // Woda zabiera ze światła wszystko poza swoim kolorem, więc tapeta pod nią zostaje wyraźna.
        float3 soaked = through * mix(float3(0.52) + 0.58 * tint, float3(0.45) + 0.55 * tint, light);
        float3 wet = mix(soaked, tint, thick);
        wet *= mix(1.12, mix(0.52, 0.80, light), down);
        float shine = 0.17 * glow + 0.30 * focus * (0.3 + 0.7 * calm) + 0.24 * beam * (0.4 + 0.6 * calm);
        wet += (bright - wet) * shine;
        // Przy ściankach szklanki warstwa wody jest grubsza.
        wet *= 1.0 - 0.14 * exp(-side / 9.0);
        // Pod samą taflą wąski cień, a na niej odblask, ale tylko na zboczach zwróconych do słońca.
        wet *= 1.0 - 0.20 * exp(-(deep - 3.2) * (deep - 3.2) / 6.0);
        float glint = smoothstep(-0.10, 0.50, near.y * tall) * exp(-deep * deep / 1.7);
        wet = mix(wet, mix(bright, float3(1.0), 0.7), 0.14 * exp(-deep / 1.3) + 0.70 * glint);
        float a = max(thick, 0.8 * glint);
        below = mix(float4(mix(tint * mix(1.0, 0.8, down), bright, max(shine, glint)) * a, a), float4(clamp(wet, float3(0.0), float3(1.0)), 1.0), seen);
    }
    return half4(mix(above, below, body)) * half(clamp((q.y - top) * dp + 0.5, 0.0, 1.0) * clamp(-d, 0.0, 1.0));
}
"""
