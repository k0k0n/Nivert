package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// Karta muzyki jak szklanka: utwór płynie, a woda w kolorze okładki się podnosi.

/** Miejsce w utworze wspólne dla wody i napisów w karcie. */
@Stable
internal class MusicPlace {
    /** Czytane tylko przy rysowaniu, więc podnosząca się woda nie składa widżetu od nowa. */
    var fraction by mutableFloatStateOf(0f)

    /** Miejsce pod palcem. Null, gdy nikt nie przewija. */
    var scrub by mutableStateOf<Float?>(null)

    /** Zmienia się tylko przy złapaniu i puszczeniu. */
    val isHeld by derivedStateOf { scrub != null }

    val shown: Float get() = scrub?.coerceIn(0f, 1f) ?: fraction
}

internal object MusicTime {
    fun text(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, s / 3600, s / 60 % 60, s % 60)
        else "%d:%02d".format(java.util.Locale.US, s / 60, s % 60)
    }
}

private const val TICK_MS = 125L
private const val SAVING_TICK_MS = 1000L

@Composable
internal fun rememberMusicPlace(media: MediaPlaybackData, active: Boolean): MusicPlace {
    val place = remember { MusicPlace() }
    val owner = LocalLifecycleOwner.current
    val saving by rememberPowerSaveMode()
    fun now(): Float {
        if (media.durationMs <= 0L) return 0f
        val passed = if (media.isPlaying) ((SystemClock.elapsedRealtime() - media.positionUpdateElapsedMs) * media.speed).toLong().coerceAtLeast(0L) else 0L
        return ((media.positionMs + passed).toFloat() / media.durationMs).coerceIn(0f, 1f)
    }
    LaunchedEffect(media.positionMs, media.positionUpdateElapsedMs, media.durationMs, media.isPlaying, media.speed, active, saving, owner) {
        if (!active) {
            place.fraction = now()
            return@LaunchedEffect
        }
        owner.whileOnTop {
            // Nowy utwór albo przewinięcie: woda opada lub wzbiera spokojnie, zamiast przeskoczyć.
            val goal = now()
            if (abs(goal - place.fraction) > 0.01f) animate(place.fraction, goal, animationSpec = tween(900)) { v, _ -> place.fraction = v }
            place.fraction = now()
            while (media.isPlaying && media.durationMs > 0L) {
                delay(if (saving) SAVING_TICK_MS else TICK_MS)
                place.fraction = now()
            }
        }
    }
    return place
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

    /** Poziom wody od góry karty. Na początku utworu na dnie już coś jest, a na końcu szklanka jest pełna. */
    fun level(fraction: Float, cardHeight: Float): Float =
        cardHeight - EMPTY - fraction.coerceIn(0f, 1f) * (cardHeight - EMPTY - FULL)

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
    private const val DROP_SIDE = 10f
}

/** Ruch wody: [time] stoi, gdy muzyka stoi, a [swell] rośnie, gdy gra albo gdy ktoś poruszy wodą. */
@Stable
internal class WaterMotion {
    var time by mutableFloatStateOf(START_S)
    var swell by mutableFloatStateOf(0f)
    private var stir = 0f
    private var last = -1f

    /** Jedna klatka. Zwraca false, gdy woda się uspokoiła i nie trzeba jej dalej rysować. */
    fun step(seconds: Float, playing: Boolean, place: Float): Boolean {
        val moved = if (last < 0f) 0f else abs(place - last)
        last = place
        stir = (stir * exp(-seconds * 1.1f) + moved * 2.2f).coerceAtMost(0.6f)
        val goal = (if (playing) PLAYING else 0f) + stir
        swell += (goal - swell) * (1f - exp(-seconds * 1.6f))
        time += seconds * (swell / PLAYING).coerceIn(0f, 1.25f)
        return playing || swell > 0.012f
    }

    companion object {
        const val PLAYING = 0.62f
        private const val START_S = 20f
    }
}

private const val FRAME_NS = 15_000_000L

@Composable
private fun rememberWaterMotion(place: MusicPlace, playing: Boolean, active: Boolean): WaterMotion {
    val motion = remember { WaterMotion() }
    val owner = LocalLifecycleOwner.current
    val saving by rememberPowerSaveMode()
    // Przewinięcie zatrzymanego utworu też porusza wodą.
    val held = place.isHeld
    LaunchedEffect(playing, held, active, saving, owner) {
        if (!active) return@LaunchedEffect
        if (saving) {
            motion.swell = if (playing) WaterMotion.PLAYING else 0f
            return@LaunchedEffect
        }
        owner.whileOnTop {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                // Fale są wolne, więc 60 klatek wystarcza także na ekranie 120 Hz.
                if (now - last < FRAME_NS) continue
                val go = motion.step(((now - last) / 1e9f).coerceAtMost(0.1f), playing, place.shown)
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

private val GRAB = 30.dp

/** Woda w karcie muzyki. Kroplę pływającą przy prawym brzegu można złapać i przewinąć utwór w górę lub w dół. */
@Composable
internal fun Modifier.musicInWater(place: MusicPlace, media: MediaPlaybackData, corner: Dp, enabled: Boolean, active: Boolean): Modifier {
    if (media.durationMs <= 0L) return this
    val haptics = rememberLiquidHaptics()
    val latest by rememberUpdatedState(media)
    val darkInk = ActiveTheme.isLight
    val flat = ActiveTheme.isFlat
    val cover = ActiveTheme.tonal?.primary ?: media.ambientColor1?.let { Color(it) } ?: LiquidColors.AccentLight
    val tint = remember(cover, darkInk) { Waves.tint(cover, darkInk) }
    val motion = rememberWaterMotion(place, media.isPlaying, active)
    val pen = if (flat) null else rememberWaterPen(LocalWallpaperRims.current?.takeIf { it.clear }?.pagePen?.photo)
    val held by animateFloatAsState(if (place.isHeld) 1f else 0f, tween(180), label = "waterHeld")
    val path = remember { Path() }
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }

    /** Środek kropli w dp. */
    fun drop(wide: Float, high: Float): Offset {
        val level = Waves.level(place.shown, high)
        val x = wide - Waves.side(level, high, corner.value)
        return Offset(x, level - Waves.tall(motion.swell) * Waves.height(x, motion.time, 0f))
    }

    return this
        .onGloballyPositioned { at = it }
        .drawBehind {
            val high = size.height / density
            val level = Waves.level(place.shown, high)
            val card = at?.takeIf { it.isAttached }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && pen != null && card != null) {
                val screen = card.findRootCoordinates().size
                pen.draw(this, corner.toPx(), card.localToRoot(Offset.Zero), Size(screen.width.toFloat(), screen.height.toFloat()), CARD_ZOOM, level, motion, tint, darkInk)
            } else {
                flatWater(path, level, motion, tint, if (darkInk) 0.62f else 0.55f)
            }
            if (media.canSeek) {
                val c = drop(size.width / density, high) * density
                val r = (4.4f + 2.2f * held).dp.toPx()
                if (flat) {
                    drawCircle(cover, r, c)
                } else {
                    drawCircle(Color.White, r, c, alpha = 0.30f + 0.30f * held)
                    drawCircle(Color.White, r, c, alpha = 0.90f, style = Stroke(1.1.dp.toPx()))
                    drawCircle(Color.White, r * 0.30f, c - Offset(r * 0.30f, r * 0.34f))
                }
            }
        }
        // Napisy i przyciski mają własną warstwę, więc ruch wody ich nie rysuje.
        .graphicsLayer()
        .then(
            if (!enabled || !media.canSeek) Modifier else Modifier.pointerInput(corner) {
                awaitEachGesture {
                    // Wcześniej niż przyciski i gesty pulpitu, ale zwykłe stuknięcie i ruch w bok zostają dla nich.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val high = size.height / density
                    if ((down.position - drop(size.width / density, high) * density).getDistance() > GRAB.toPx()) return@awaitEachGesture
                    val start = place.shown
                    var grabbedAt: Float? = null
                    var finished = false
                    var now = start
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (grabbedAt == null) {
                                if (!change.pressed || change.isConsumed) break
                                val moved = change.position - down.position
                                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                                if (abs(moved.y) < abs(moved.x)) break
                                grabbedAt = change.position.y
                                haptics.tap()
                            }
                            now = (start + Waves.seek(((grabbedAt ?: 0f) - change.position.y) / density, high)).coerceIn(0f, 1f)
                            place.scrub = now
                            change.consume()
                            if (!change.pressed) { finished = true; break }
                        }
                    } finally {
                        if (finished) {
                            place.fraction = now
                            MediaHub.seekTo((now * latest.durationMs).toLong())
                        }
                        place.scrub = null
                    }
                }
            }
        )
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
