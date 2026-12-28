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
import kotlin.math.hypot

// Kręgi na wodzie: brzeg kropli przy zmianie strony i fala po odblokowaniu. Ten sam ruch wygina tapetę pod pulpitem
// (kopia zdjęcia) i ikony na nim (RenderEffect), więc wygląda jak jedno szkło.

private const val WATER_GLASS = """
uniform shader content;
uniform float2 size;
uniform float4 ring;     // srodek x, y, promien, szerokosc
uniform float ringPower;
uniform float edged;     // 1 = brzeg kropli, 0 = kregi na wodzie
uniform float2 wave;     // jak bardzo faluje brzeg, faza
uniform float bend;
uniform float isPhoto;
uniform float3 photo;    // pol szerokosci, pol wysokosci, skala

half4 look(float2 p) {
    if (isPhoto > 0.5) return content.eval(photo.xy + (p - size * 0.5) * photo.z);
    return content.eval(p);
}

// Bez pow(): dla ujemnych liczb jego wynik zalezy od karty graficznej.
float bell(float x) {
    return exp(-x * x);
}

half4 main(float2 p) {
    float2 move = float2(0.0);
    float shine = 0.0;
    float dark = 0.0;
    float mask = 0.0;
    float rainbow = 0.0;
    if (ringPower > 0.0) {
        float2 v = p - ring.xy;
        float len = max(length(v), 1.0);
        float2 dir = v / len;
        if (wave.x > 0.0) {
            float angle = atan(v.y, v.x);
            len /= 1.0 + wave.x * (0.60 * sin(angle * 3.0 + wave.y) + 0.40 * sin(angle * 5.0 - wave.y * 1.7));
        }
        if (edged > 0.5) {
            // Kropla: obraz wygina się tylko w środku, przy samym brzegu. Na zewnątrz zostaje cień.
            float t = (len - ring.z) / ring.w;
            float light = 0.62 + 0.38 * dot(dir, normalize(float2(-0.5, -0.86)));
            if (t <= 0.0 && t > -1.0) {
                float k = (1.0 + t) * (1.0 + t);
                move -= dir * bend * k * ringPower;
                mask = max(mask, min(1.0, ringPower * 4.0) * smoothstep(0.0, 0.06, -t + 0.04));
                rainbow += 0.05 * k * ringPower;
                shine += ringPower * (0.10 * k * light + 0.16 * light * bell((t + 0.22) / 0.07));
            }
            shine += ringPower * 0.85 * light * bell((t + 0.02) / 0.026);
            if (t > 0.0 && t < 1.0) {
                dark += ringPower * 0.34 * (1.0 - t) * (1.0 - t);
                mask = max(mask, 1.0);
            }
        } else for (int i = 0; i < 2; i++) {
            float k = i == 0 ? 1.0 : 0.5;
            float t = (len - (ring.z - float(i) * ring.w * 1.9)) / ring.w;
            if (abs(t) < 1.0) {
                float c = cos(t * 1.5708);
                float on = ringPower * k * c * c;
                move -= dir * sin(t * 3.1416) * bend * ringPower * k * c;
                mask = max(mask, smoothstep(0.0, 0.25, c) * min(1.0, ringPower * 4.0));
                float light = 0.55 + 0.45 * dot(dir, normalize(float2(-0.5, -0.86)));
                shine += on * (0.05 + 0.55 * light * bell((t - 0.25) / 0.16));
                dark += on * 0.22 * bell((t + 0.35) / 0.25);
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

private val RING_WIDTH = 92.dp
private val RING_BEND = 27.dp
private val EDGE_WIDTH = 54.dp
private val EDGE_BEND = 20.dp

/** Kropla spada nad dockiem, tam gdzie zwykle odblokowuje się palcem. */
internal const val DROP_Y = 0.80f

internal fun dropReach(width: Float, height: Float): Float = hypot(width / 2f, height * DROP_Y) * 1.12f

private val ringShader: RuntimeShader? by lazy { if (lensSupported()) lensShader(WATER_GLASS) else null }

/** Ustawia shader na tę klatkę. Fałsz, gdy szkła teraz nie ma i nie ma czego rysować. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setNow(stage: StartStage, size: Size, density: Density): Boolean = with(density) {
    if (size.minDimension < 1f || !motionAllowed()) return false
    val width = RING_WIDTH.toPx()
    val drop = stage.homeEntrance.drop
    if (drop < 1f) {
        setFloatUniform("ring", size.width / 2f, size.height * DROP_Y, drop * dropReach(size.width, size.height) + width * 0.3f, width)
        setFloatUniform("ringPower", minOf(1f, drop * 12f) * (1f - drop * drop * 0.75f) * minOf(1f, (1f - drop) * 8f))
        setFloatUniform("wave", 0f, 0f)
        setFloatUniform("edged", 0f)
        setFloatUniform("bend", RING_BEND.toPx())
    } else {
        val spill = stage.pageDrop.now(size) ?: return false
        setFloatUniform("ring", spill.center.x, spill.center.y, spill.radius, EDGE_WIDTH.toPx())
        setFloatUniform("edged", 1f)
        setFloatUniform("bend", EDGE_BEND.toPx())
        setFloatUniform("ringPower", minOf(1f, spill.grown * 9f) * minOf(1f, (1f - spill.grown) * 5f))
        setFloatUniform("wave", spill.wave, spill.phase)
    }
    setFloatUniform("size", size.width, size.height)
    true
}

/** Tapeta pod szkłem. */
internal fun Modifier.waterOnWallpaper(stage: StartStage, photo: Bitmap?): Modifier {
    if (!lensSupported() || photo == null || stage.homeEntrance.motion != HomeMotion.DROP) return this
    return drawWithCache {
        val shader = lensShader(WATER_GLASS)
        val paint = Paint()
        shader?.setInputShader("content", BitmapShader(photo, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        onDrawBehind {
            if (shader == null || !WallpaperFit.matches(photo.width, photo.height, size.width, size.height)) return@onDrawBehind
            if (!shader.setNow(stage, size, this)) return@onDrawBehind
            shader.setFloatUniform("isPhoto", 1f)
            shader.setFloatUniform("photo", photo.width / 2f, photo.height / 2f, photo.width / (size.width * WallpaperCopy.systemZoom))
            paint.shader = shader
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        }
    }
}

/** Ikony pod szkłem. */
internal fun Modifier.waterOnContent(stage: StartStage): Modifier {
    if (!lensSupported() || stage.homeEntrance.motion != HomeMotion.DROP) return this
    val shader = ringShader ?: return this
    return graphicsLayer {
        renderEffect = if (!shader.setNow(stage, size, this)) null else {
            shader.setFloatUniform("isPhoto", 0f)
            shader.setFloatUniform("photo", 0f, 0f, 1f)
            RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}
