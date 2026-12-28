package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.hypot

// Szklany walec między stronami i kręgi na wodzie po odblokowaniu. Ten sam ruch wygina tapetę pod pulpitem
// (kopia zdjęcia) i ikony na nim (RenderEffect), więc wygląda jak jedno szkło.

private const val WATER_GLASS = """
uniform shader content;
uniform float2 size;
uniform float4 rod;      // srodek x, pol szerokosci, sila, dol
uniform float4 ring;     // srodek x, y, promien, szerokosc
uniform float ringPower;
uniform float bend;
uniform float isPhoto;
uniform float3 photo;    // pol szerokosci, pol wysokosci, skala

half4 look(float2 p) {
    if (isPhoto > 0.5) return content.eval(photo.xy + (p - size * 0.5) * photo.z);
    return content.eval(p);
}

half4 main(float2 p) {
    float2 move = float2(0.0);
    float shine = 0.0;
    float dark = 0.0;
    float mask = 0.0;
    float rainbow = 0.0;
    if (rod.z > 0.0) {
        float n = (p.x - rod.x) / rod.y;
        float a = abs(n);
        if (a < 1.0) {
            float on = rod.z * smoothstep(rod.w, rod.w - rod.y * 1.2, p.y);
            float to = sign(n) * pow(a, 1.9);
            move.x += (to - n) * rod.y * on;
            mask = max(mask, on * smoothstep(1.0, 0.97, a));
            rainbow += 0.10 * a * a * on;
            shine += on * (0.55 * smoothstep(0.90, 0.985, a) * smoothstep(1.0, 0.985, a)
                + 0.13 * exp(-pow((n + 0.52) / 0.13, 2.0)) + 0.10 * exp(-pow((n - 0.62) / 0.07, 2.0)));
            dark += on * 0.16 * smoothstep(0.45, 1.0, a);
        }
    }
    if (ringPower > 0.0) {
        float2 v = p - ring.xy;
        float len = max(length(v), 1.0);
        float2 dir = v / len;
        for (int i = 0; i < 2; i++) {
            float k = i == 0 ? 1.0 : 0.5;
            float t = (len - (ring.z - float(i) * ring.w * 1.9)) / ring.w;
            if (abs(t) < 1.0) {
                float c = cos(t * 1.5708);
                float on = ringPower * k * c * c;
                move -= dir * sin(t * 3.1416) * bend * ringPower * k * c;
                mask = max(mask, smoothstep(0.0, 0.25, c) * min(1.0, ringPower * 4.0));
                float light = 0.55 + 0.45 * dot(dir, normalize(float2(-0.5, -0.86)));
                shine += on * (0.05 + 0.55 * light * exp(-pow((t - 0.25) / 0.16, 2.0)));
                dark += on * 0.22 * exp(-pow((t + 0.35) / 0.25, 2.0));
                rainbow += 0.06 * on;
            }
        }
    }
    if (isPhoto > 0.5 && mask <= 0.0) return half4(0.0);
    half4 c = look(p + move);
    if (rainbow > 0.0) {
        float2 side = move * rainbow * 1.6;
        c.r = look(p + move + side).r;
        c.b = look(p + move - side).b;
        c.a = max(c.a, max(c.r, c.b));
    }
    if (isPhoto > 0.5) return half4(c.rgb * (1.0 - dark), 1.0) * mask;
    shine = clamp(shine, 0.0, 0.9);
    return half4(half3(shine), shine) + c * (1.0 - shine);
}
"""

private val ROD_HALF = 62.dp
private val RING_WIDTH = 92.dp
private val RING_BEND = 27.dp

/** Kropla spada nad dockiem, tam gdzie zwykle odblokowuje się palcem. */
internal const val DROP_Y = 0.80f

internal fun dropReach(width: Float, height: Float): Float = hypot(width / 2f, height * DROP_Y) * 1.12f

/** Walec jedzie między stronami, a kręgi idą przez cały ekran. Osobno, bo leżą na innych warstwach. */
internal enum class WaterPart { ROD, RING }

/** Osobny shader na każdą warstwę, bo wszystkie rysują w tej samej klatce. */
private object WaterShaders {
    val rod: RuntimeShader? by lazy { if (lensSupported()) lensShader(WATER_GLASS) else null }
    val ring: RuntimeShader? by lazy { if (lensSupported()) lensShader(WATER_GLASS) else null }
}

/** Ustawia shader na tę klatkę. Fałsz, gdy szkła teraz nie ma i nie ma czego rysować. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setNow(stage: StartStage, part: WaterPart, size: Size, density: Density): Boolean = with(density) {
    if (size.minDimension < 1f || !motionAllowed()) return false
    if (part == WaterPart.ROD) {
        val at = stage.pagerState.currentPage + stage.pagerState.currentPageOffsetFraction
        val passed = at - floor(at)
        // Strony Dzisiaj i Biblioteka mają własny ruch i przyciemnienie, więc tam walec nie jeździ.
        if (at <= 1f || at >= stage.homePageCount || passed < 0.002f || passed > 0.998f) return false
        val half = ROD_HALF.toPx()
        setFloatUniform("rod", size.width * (1f - passed) + half * (1f - 2f * passed), half, 1f, size.height - 112.dp.toPx())
        setFloatUniform("ring", 0f, 0f, 0f, 1f)
        setFloatUniform("ringPower", 0f)
    } else {
        val drop = stage.homeEntrance.drop
        if (drop >= 1f) return false
        val width = RING_WIDTH.toPx()
        setFloatUniform("rod", 0f, 1f, 0f, 0f)
        setFloatUniform("ring", size.width / 2f, size.height * DROP_Y, drop * dropReach(size.width, size.height) + width * 0.3f, width)
        setFloatUniform("ringPower", minOf(1f, drop * 12f) * (1f - drop * drop * 0.75f) * minOf(1f, (1f - drop) * 8f))
    }
    setFloatUniform("size", size.width, size.height)
    setFloatUniform("bend", RING_BEND.toPx())
    true
}

/** Tapeta pod szkłem. */
internal fun Modifier.waterOnWallpaper(stage: StartStage, photo: Bitmap?, part: WaterPart): Modifier {
    if (!lensSupported() || photo == null || stage.homeEntrance.motion != HomeMotion.DROP) return this
    return drawWithCache {
        val shader = lensShader(WATER_GLASS)
        val paint = Paint()
        shader?.setInputShader("content", BitmapShader(photo, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        onDrawBehind {
            if (shader == null || !WallpaperFit.matches(photo.width, photo.height, size.width, size.height)) return@onDrawBehind
            if (!shader.setNow(stage, part, size, this)) return@onDrawBehind
            shader.setFloatUniform("isPhoto", 1f)
            shader.setFloatUniform("photo", photo.width / 2f, photo.height / 2f, photo.width / (size.width * WallpaperCopy.systemZoom))
            paint.shader = shader
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        }
    }
}

/** Ikony pod szkłem. */
internal fun Modifier.waterOnContent(stage: StartStage, part: WaterPart): Modifier {
    if (!lensSupported() || stage.homeEntrance.motion != HomeMotion.DROP) return this
    val shader = (if (part == WaterPart.ROD) WaterShaders.rod else WaterShaders.ring) ?: return this
    return graphicsLayer {
        renderEffect = if (!shader.setNow(stage, part, size, this)) null else {
            shader.setFloatUniform("isPhoto", 0f)
            shader.setFloatUniform("photo", 0f, 0f, 1f)
            RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}
