package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

// Pogoda na szkle: krople deszczu, w których odwraca się tapeta, śnieg, mgła, cienie chmur, błyski burzy, szron przy krawędzi i ciepłe światło słońca.
// Rysuje się tylko to, co leży na szkle, a reszta karty zostaje przezroczysta.

/** Co leży na szkle, każde od 0 do 1. */
internal data class GlassWeather(val rain: Float = 0f, val snow: Float = 0f, val frost: Float = 0f, val sun: Float = 0f, val fog: Float = 0f, val cloud: Float = 0f, val storm: Float = 0f) {
    val isEmpty: Boolean get() = rain <= 0f && snow <= 0f && frost <= 0f && sun <= 0f && fog <= 0f && cloud <= 0f && storm <= 0f
    /** Szron i słońce stoją w miejscu, reszta potrzebuje klatek. */
    val moves: Boolean get() = rain > 0f || snow > 0f || fog > 0f || cloud > 0f || storm > 0f

    companion object {
        val Dry = GlassWeather()

        fun now(w: WeatherData?): GlassWeather = if (w == null) Dry else of(w.weatherCode, w.tempC, w.isDay)

        fun of(code: Int, tempC: Double, isDay: Boolean): GlassWeather = GlassWeather(
            rain = when (code) {
                51, 56 -> 0.30f
                53 -> 0.40f
                55, 57, 61, 66, 80 -> 0.55f
                63, 81 -> 0.80f
                65, 67, 82, 95, 96, 99 -> 1f
                else -> 0f
            },
            snow = when (code) {
                71, 77, 85 -> 0.5f
                73 -> 0.75f
                75, 86 -> 1f
                else -> 0f
            },
            // Szron zaczyna się przy zerze i dochodzi do pełni przy ośmiu stopniach mrozu.
            frost = if (tempC > 0.0) 0f else (0.35 + 0.65 * (-tempC / 8.0)).coerceAtMost(1.0).toFloat(),
            sun = if (!isDay) 0f else when (code) { 0 -> 1f; 1 -> 0.75f; 2 -> 0.45f; else -> 0f },
            fog = when (code) { 45 -> 0.85f; 48 -> 1f; else -> 0f },
            cloud = when (code) { 2 -> 0.45f; 3 -> 1f; 95, 96, 99 -> 0.8f; else -> 0f },
            storm = when (code) { 95 -> 0.8f; 96, 99 -> 1f; else -> 0f }
        )
    }
}

/** Czas kropel. Na pulpicie płynie chwilę i łagodnie staje, bo ruch bez końca zużywałby baterię. */
internal object GlassClock {
    const val RUN_S = 14f
    const val STOP_S = 4f

    /** Prędkość po [seconds] od pokazania karty. */
    fun speed(seconds: Float, endless: Boolean): Float =
        if (endless) 1f else ((RUN_S - seconds) / STOP_S).coerceIn(0f, 1f)

    private const val STORM_S = 6f

    /**
     * Błysk burzy od 0 do 1: raz na [STORM_S] dwa miękkie rozjaśnienia, nigdy szybkie miganie. Druga połowa jest zawsze ciemna,
     * bo właśnie tam czas staje na pulpicie i widżet zostałby rozjaśniony.
     */
    fun flash(time: Float): Float {
        val at = time - kotlin.math.floor(time / STORM_S) * STORM_S - (0.4f + 1.2f * luck(time))
        fun pulse(from: Float, power: Float): Float {
            val t = at - from
            return if (t <= 0f) 0f else power * (t / 0.10f).coerceAtMost(1f) * kotlin.math.exp(-((t - 0.10f).coerceAtLeast(0f)) * 5f)
        }
        val light = maxOf(pulse(0f, 0.65f), pulse(0.55f, 1f))
        return if (light < 0.02f) 0f else light
    }

    /** Każdy błysk w innym miejscu, od 0 do 1. */
    fun luck(time: Float): Float = ((kotlin.math.floor(time / STORM_S) * 0.618034f) % 1f)
}

/** [root] = miejsce karty na ekranie i rozmiar ekranu, żeby w kropli było to, co naprawdę jest za szkłem. */
@Stable
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class WeatherPen(private val photo: Bitmap?, private val shader: RuntimeShader) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        // Shader bez podpiętego obrazu nie rysuje się wcale, więc bez tapety dostaje jeden pusty piksel.
        val image = BitmapShader(photo ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        image.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader("photo", image)
    }

    fun draw(scope: DrawScope, card: Rect, corner: Float, root: Offset, screen: Size, zoomIn: Float, time: Float, sky: GlassWeather, strength: Float, wipe: FloatArray? = null) = with(scope) {
        if (sky.isEmpty || strength <= 0.01f || card.width < 8f || card.height < 8f) return@with
        val fits = photo != null && WallpaperFit.matches(photo.width, photo.height, screen.width, screen.height)
        shader.setFloatUniform("card", card.center.x, card.center.y, card.width / 2f, card.height / 2f)
        shader.setFloatUniform("corner", minOf(corner, card.width / 2f, card.height / 2f))
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("origin", root.x, root.y)
        shader.setFloatUniform("mid", screen.width / 2f, screen.height / 2f, (photo?.width ?: 1) / 2f, (photo?.height ?: 1) / 2f)
        shader.setFloatUniform("zoom", (photo?.width ?: 1) / (screen.width.coerceAtLeast(1f) * WallpaperCopy.systemZoom))
        shader.setFloatUniform("magnify", 1f / zoomIn)
        shader.setFloatUniform("seen", if (fits) 1f else 0f)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("sky", sky.rain, sky.snow, sky.frost, sky.sun)
        shader.setFloatUniform("fog", sky.fog)
        shader.setFloatUniform("wipe", wipe ?: NoWipe)
        shader.setFloatUniform("wiped", if (wipe != null) 1f else 0f)
        shader.setFloatUniform("storm", sky.cloud, sky.storm * GlassClock.flash(time), GlassClock.luck(time))
        paint.shader = shader
        paint.alpha = (strength * 255f).toInt().coerceIn(0, 255)
        drawIntoCanvas { it.nativeCanvas.drawRect(card.left, card.top, card.right, card.bottom, paint) }
    }
}

private val NoWipe = FloatArray(GlassTouch.SPOTS * 3)

/** Null bez Płynnego szkła, przy oszczędzaniu baterii i na telefonach bez shaderów. */
@Composable
internal fun rememberWeatherPen(photo: Bitmap?): WeatherPen? {
    if (!LocalLiquidLens.current || !lensSupported()) return null
    return remember(photo) { lensShader(WEATHER_SHADER)?.let { WeatherPen(photo, it) } }
}

/** Sekundy, które minęły na szkle. [endless] tylko dla otwartej karty. */
@Composable
internal fun rememberGlassTime(moving: Boolean, endless: Boolean): State<Float> {
    val time = remember { mutableFloatStateOf(START_S) }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val resting = LocalScreenResting.current
    LaunchedEffect(moving, endless, owner, seen) {
        if (moving) owner.whileSeen(seen) {
            var shown = 0f
            var last = withFrameNanos { it }
            while (true) {
                // Nikt już nie dotyka ekranu: połowa klatek, bo szkło zajmuje nawet cały ekran.
                if (!endless && resting()) delay(ScreenRest.SLOW_WAIT_MS)
                val now = withFrameNanos { it }
                // Krople są wolne, więc 60 klatek wystarcza także na ekranie 120 Hz.
                if (now - last < FRAME_NS) continue
                val step = ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                shown += step
                val speed = GlassClock.speed(shown, endless)
                if (speed <= 0f) break
                time.floatValue += step * speed
            }
        }
    }
    return time
}

/** Szkło nie zaczyna suche: od pierwszej klatki krople są w różnym wieku. */
private const val START_S = 40f
private const val FRAME_NS = 15_000_000L

/** Pogoda zmienia się łagodnie, także gdy palec jedzie po wykresie z suchej godziny do deszczowej. */
@Composable
internal fun rememberGlassWeather(target: GlassWeather, ms: Int = 450): () -> GlassWeather {
    val rain by animateFloatAsState(target.rain, tween(ms), label = "rain")
    val snow by animateFloatAsState(target.snow, tween(ms), label = "snow")
    val frost by animateFloatAsState(target.frost, tween(ms), label = "frost")
    val sun by animateFloatAsState(target.sun, tween(ms), label = "sun")
    val fog by animateFloatAsState(target.fog, tween(ms), label = "fog")
    val cloud by animateFloatAsState(target.cloud, tween(ms), label = "cloud")
    val storm by animateFloatAsState(target.storm, tween(ms), label = "storm")
    return remember { { GlassWeather(rain, snow, frost, sun, fog, cloud, storm) } }
}

/** Pogoda na karcie widżetu, pod napisami. */
@Composable
internal fun Modifier.weatherOnGlass(weather: WeatherData?, corner: Dp, moving: Boolean, touch: WeatherTouch? = null): Modifier {
    val target = weather?.let { GlassWeather.of(it.weatherCode, it.tempC, it.isDay) } ?: GlassWeather.Dry
    if (target.isEmpty) return this
    val rims = LocalWallpaperRims.current
    val pen = rememberWeatherPen(rims?.takeIf { it.clear }?.pagePen?.photo) ?: return this
    val time by rememberGlassTime(moving = moving && target.moves, endless = false)
    val place = remember { CardOnScreen() }
    DisposableEffect(rims, place, corner) {
        val own = place to corner
        rims?.withWeather?.add(own)
        onDispose { rims?.withWeather?.remove(own) }
    }
    return onGloballyPositioned { place.moved(it) }.drawBehind {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
        val at = place.read() ?: return@drawBehind
        // Odczyt klatki każe narysować ślad od nowa także wtedy, gdy krople już stoją.
        val wipe = touch?.takeIf { it.frame >= 0 && it.glass.spotsInto(it.spots) }?.spots
        pen.draw(this, Rect(Offset.Zero, size), corner.toPx(), at.origin, at.screen, CARD_ZOOM, time, target, 1f, wipe)
    }.graphicsLayer() // Napisy osobno, żeby spływające krople ich nie rysowały.
}

internal const val WEATHER_SHADER = LENS_MATH + """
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
uniform float4 sky;
uniform float fog;
uniform float3 wipe[48];
uniform float wiped;
uniform float3 storm;

float3 chance(float2 p) {
    float3 q = fract(float3(p.x, p.y, p.x) * float3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.xxy + q.yzz) * q.zyx);
}

float soft(float2 p) {
    float2 i = floor(p);
    float2 f = p - i;
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(chance(i).x, chance(i + float2(1.0, 0.0)).x, f.x), mix(chance(i + float2(0.0, 1.0)).x, chance(i + float2(1.0, 1.0)).x, f.x), f.y);
}

// Kropla: xy = miejsce w kropli od -1 do 1, z = promień, w = ile jej widać.
float4 drop(float2 p, float2 c, float r) {
    float2 q = (p - c) / max(r, 0.01);
    return float4(q, r, 1.0 - smoothstep(1.0 - 1.6 / max(r, 1.7), 1.0, length(q)));
}

// Drobne krople, które osiadają w miejscu, rosną i znikają.
float4 beads(float2 p, float cell, float seed, float amount) {
    float2 id = floor(p / cell);
    float3 n = chance(id + seed);
    float3 k = chance(id + seed + 71.0);
    float age = fract(k.x + time * (0.012 + 0.014 * k.y));
    float r = cell * (0.07 + 0.15 * k.z * k.z) * smoothstep(0.0, 0.05, age) * (1.0 - smoothstep(0.88, 1.0, age));
    float4 d = drop(p, (id + 0.25 + 0.5 * n.xy) * cell, r);
    d.w *= step(n.z, amount);
    return d;
}

// Krople, które spływają i zostawiają za sobą ślad z małych kropelek.
float4 running(float2 p, float seed, float amount) {
    float wide = 38.0 * dp;
    float tall = 250.0 * dp;
    float lane = floor(p.x / wide);
    float3 n = chance(float2(lane, seed));
    float y = p.y - time * dp * (16.0 + 20.0 * n.x) - n.y * tall;
    float row = floor(y / tall);
    float3 k = chance(float2(lane, row + seed));
    if (k.z > amount) return float4(0.0);
    // Kropla raz przystaje, raz rusza szybciej.
    float at = 0.70 + 0.16 * sin(time * (0.5 + 0.5 * k.x) + 6.28 * k.y);
    float sway = 2.2 * dp * sin(p.y / (23.0 * dp) + 6.28 * k.x);
    float2 c = float2((lane + 0.30 + 0.40 * k.x) * wide + sway, (row + at) * tall);
    float r = dp * (4.8 + 3.8 * k.y);
    float2 s = float2(p.x, c.y + (y - c.y) * (y < c.y ? 0.72 : 0.95));
    float4 d = drop(s, c, r);
    float behind = c.y - y;
    if (d.w <= 0.0 && behind > r) {
        float gap = 9.0 * dp;
        float spot = floor(p.y / gap);
        float3 t = chance(float2(spot, lane + seed));
        float left = 1.0 - behind / (tall * 0.42);
        d = drop(p, float2(c.x + (t.x - 0.5) * 2.6 * dp, (spot + 0.5) * gap), dp * (0.7 + 1.3 * t.y) * clamp(left, 0.0, 1.0));
        d.w *= step(0.02, left) * step(t.z, 0.72);
    }
    return d;
}

float flakes(float2 p, float cell, float seed, float speed, float amount) {
    float2 q = float2(p.x + sin(p.y / (70.0 * dp) + time * 0.35 + seed) * 7.0 * dp, p.y - time * speed * dp);
    float2 id = floor(q / cell);
    float3 n = chance(id + seed);
    float r = dp * (1.6 + 2.6 * n.z);
    float d = length(q - (id + 0.2 + 0.6 * n.xy) * cell);
    return (1.0 - smoothstep(r * 0.35, r, d)) * step(fract(n.z * 7.3), amount);
}

half4 main(float2 p) {
    float d = edge(p, card, corner);
    if (d >= 0.0) return half4(0.0);
    float2 local = p - (card.xy - card.zw);
    // Od spodu: chmury, błysk, światło, mgła, szron, śnieg, krople. [ink] ma już wliczoną przezroczystość.
    float4 ink = float4(0.0);

    if (storm.x > 0.0) {
        // Cienie dużych chmur, które przesuwają się po szkle. Tylko przyciemniają, więc napisy zostają czytelne.
        float2 u = local / dp;
        float2 bend = 34.0 * float2(soft(u / 110.0 + time * 0.03), soft(u / 96.0 + 50.0));
        float big = soft((float2(u.x - time * 9.0, u.y * 1.5) + bend) / 120.0 + 5.0);
        float small = soft((float2(u.x * 0.95 + u.y * 0.30 - time * 12.0, u.y * 1.7 - u.x * 0.25) + bend) / 58.0 + 33.0);
        float a = storm.x * 0.74 * smoothstep(0.30, 0.78, 0.68 * big + 0.32 * small);
        ink = float4(float3(0.05, 0.08, 0.13) * a, a);
    }

    if (storm.y > 0.0) {
        float2 g = (local - float2((0.15 + 0.70 * storm.z) * 2.0 * card.z, -0.10 * card.w)) / (float2(190.0, 130.0) * dp);
        float a = storm.y * (0.18 + 0.70 * exp(-1.6 * dot(g, g)));
        ink = float4(float3(0.86, 0.91, 1.0) * a, a) + ink * (1.0 - a);
    }

    if (sky.w > 0.0) {
        float2 g = (p - float2(card.x + card.z * 0.86, card.y - card.w * 0.92)) / (300.0 * dp);
        float a = 0.66 * sky.w * exp(-1.9 * dot(g, g));
        ink = float4(float3(1.0, 0.86, 0.60) * a, a) + ink * (1.0 - a);
    }

    if (fog > 0.0) {
        // Dwie warstwy pasm płyną obok siebie z różną prędkością, u dołu gęściej.
        float2 u = local / dp;
        float2 bend = 30.0 * float2(soft(u / 90.0 + time * 0.04), soft(u / 80.0 + 40.0 - time * 0.03));
        float a1 = soft((float2(u.x - time * 6.0, u.y * 2.6) + bend) / 150.0);
        float a2 = soft((float2(u.x * 0.94 + u.y * 0.34 + time * 4.0, u.y * 3.0 - u.x * 0.22) + 1.6 * bend) / 84.0 + 21.0);
        float a3 = soft((float2(u.x * 0.97 - u.y * 0.24 - time * 2.5, u.y * 2.2 + u.x * 0.18) + bend) / 40.0 + 63.0);
        float low = smoothstep(-0.1, 1.1, local.y / (2.0 * card.w));
        float bank = smoothstep(0.12, 0.92, 0.50 * a1 + 0.36 * a2 + 0.14 * a3 + 0.14 * low);
        float a = fog * (0.18 + 0.66 * bank * (0.62 + 0.38 * low));
        if (wiped > 0.0) {
            // Ślad palca: brzeg lekko poszarpany, bo para nie schodzi równo.
            float ragged = 9.0 * dp * (soft(local / (11.0 * dp)) - 0.5);
            float gone = 0.0;
            for (int i = 0; i < 48; i++) {
                float3 w = wipe[i];
                gone = max(gone, w.z * (1.0 - smoothstep(14.0 * dp, 30.0 * dp, length(local - w.xy) + ragged)));
            }
            a *= 1.0 - 0.94 * gone;
        }
        ink = float4(float3(0.80, 0.84, 0.89) * a, a) + ink * (1.0 - a);
    }

    if (sky.z > 0.0) {
        float in_ = -d / dp;
        float wave = soft(local / (26.0 * dp));
        float deep = (15.0 + 36.0 * wave) * sky.z;
        if (in_ < deep * 1.25) {
            // Igiełki: szum ściśnięty w dwóch skośnych kierunkach.
            // Lekko pofalowany, bo proste igły układały się w kratkę.
            float2 u = local / dp + 7.0 * float2(soft(local / (15.0 * dp)), soft(local / (15.0 * dp) + 31.0));
            float a1 = 1.0 - abs(2.0 * soft(float2(u.x * 0.86 + u.y * 0.50, (u.y * 0.86 - u.x * 0.50) * 0.20) * 0.42) - 1.0);
            float a2 = 1.0 - abs(2.0 * soft(float2(u.x * 0.50 - u.y * 0.86, (u.y * 0.50 + u.x * 0.86) * 0.20) * 0.42 + 9.0) - 1.0);
            float needles = pow(0.6 * max(a1, a2) + 0.4 * a1 * a2, 3.0);
            float near = 1.0 - smoothstep(0.0, deep, in_);
            float a = near * (0.38 + 0.60 * needles * smoothstep(0.0, 0.35, near)) * sky.z;
            ink = float4(float3(0.95, 0.98, 1.0) * a, a) + ink * (1.0 - a);
        }
    }

    if (sky.y > 0.0) {
        float a = max(flakes(local, 40.0 * dp, 3.0, 17.0, sky.y), 0.85 * flakes(local, 27.0 * dp, 17.0, 11.0, sky.y));
        a = max(a, 0.6 * flakes(local + 13.0 * dp, 19.0 * dp, 41.0, 7.0, sky.y * 0.7));
        ink = float4(a) + ink * (1.0 - a);
    }

    if (sky.x > 0.0) {
        float4 b = running(local, 5.0, 0.40 + 0.60 * sky.x);
        if (b.w <= 0.0) b = beads(local, 22.0 * dp, 11.0, 0.40 + 0.55 * sky.x);
        if (b.w <= 0.0) b = beads(local + 7.0 * dp, 11.0 * dp, 29.0, 0.30 + 0.50 * sky.x);
        if (b.w > 0.0) {
            float far = length(b.xy);
            // W kropli świat jest odwrócony i zmniejszony: przeciwny brzeg pokazuje to, co leży obok niej.
            float2 look = p + origin - b.xy * b.z * (1.0 + 3.4 * far);
            float2 c = card.xy + origin;
            float3 through = float3(photo.eval((c + (look - c) * magnify - mid.xy) * zoom + mid.zw).rgb);
            float rim = smoothstep(0.55, 1.0, far);
            float spark = 1.0 - smoothstep(0.10, 0.34, length(b.xy - float2(-0.34, -0.42)));
            float glow = max(dot(b.xy, float2(0.35, 0.94)), 0.0);
            float3 wet = through * (1.08 + 0.42 * glow - 0.42 * rim * (1.0 - glow)) + 0.10 * glow;
            wet = mix(wet, float3(1.0), 0.80 * spark);
            // Bez kopii tapety widać tylko światło i cień kropli.
            float white = clamp(0.72 * spark + 0.22 * glow * far, 0.0, 1.0);
            float dark = 0.26 * rim * (1.0 - glow);
            float4 plain = float4(float3(white), white + dark * (1.0 - white));
            float4 full = mix(plain, float4(clamp(wet, float3(0.0), float3(1.0)), 1.0), seen) * b.w;
            ink = full + ink * (1.0 - full.a);
        }
    }
    return half4(ink) * half(clamp(-d, 0.0, 1.0));
}
"""
