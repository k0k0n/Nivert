package app.nivert.launcher

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.random.Random

/** Jak w ramce zmienia się zdjęcie. Kropla żyje w [PhotoDrop], bo jako jedyna nakłada kilka zmian na siebie. */
enum class PhotoChange(@StringRes private val labelRes: Int, internal val millis: Int) {
    DROP(R.string.photo_change_drop, PhotoDrops.GROW_MS),
    LIGHT(R.string.photo_change_light, 950),
    RIBS(R.string.photo_change_ribs, 1_100),
    FLY(R.string.photo_change_fly, 900),
    PAGE(R.string.photo_change_page, 1_050),
    RANDOM(R.string.photo_change_random, 0);

    val label: String get() = str(labelRes)

    /** Efekt na tę zmianę: losowy nigdy nie powtarza poprzedniego [last]. */
    internal fun pick(last: PhotoChange?, random: Random = Random): PhotoChange =
        if (this != RANDOM) this else (entries - RANDOM - setOfNotNull(last)).random(random)

    internal val shader: String? get() = when (this) {
        LIGHT -> PHOTO_LIGHT_SHADER
        RIBS -> PHOTO_RIBS_SHADER
        FLY -> PHOTO_FLY_SHADER
        PAGE -> PHOTO_PAGE_SHADER
        else -> null
    }
}

/** Jedna klatka zmiany na całej karcie. [at] to miejsce dotknięcia, a [t] idzie równo od 0 do 1. */
@RequiresApi(33)
internal fun DrawScope.photoChange(shader: RuntimeShader, old: ImageBitmap, next: ImageBitmap, at: Offset, t: Float) {
    shader.setInputShader("before", fitted(old, size))
    shader.setInputShader("after", fitted(next, size))
    shader.setFloatUniform("card", size.width, size.height)
    shader.setFloatUniform("at", at.x, at.y)
    shader.setFloatUniform("t", t)
    shader.setFloatUniform("dp", density)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }
    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
}

/** Prostsza wersja dla Androida 12 i starszych oraz przy oszczędzaniu baterii. Stare zdjęcie jest już narysowane. */
internal fun DrawScope.plainPhotoChange(kind: PhotoChange, old: ImageBitmap, next: ImageBitmap, at: Offset, t: Float) {
    val e = t * t * (3f - 2f * t)
    when (kind) {
        PhotoChange.LIGHT -> {
            val lean = size.height * 0.30f
            val fromLeft = at.x < size.width / 2f
            val x = if (fromLeft) -lean + (size.width + lean) * e else size.width + lean - (size.width + lean) * e
            val side = if (fromLeft) -lean else size.width + lean
            clipPath(Path().apply { moveTo(side, 0f); lineTo(x + if (fromLeft) 0f else -lean, 0f); lineTo(x + if (fromLeft) lean else 0f, size.height); lineTo(side, size.height); close() }) { photo(next) }
            drawLine(Color.White, Offset(x + if (fromLeft) 0f else -lean, 0f), Offset(x + if (fromLeft) lean else 0f, size.height), 3.dp.toPx(), alpha = 0.9f * (1f - t * t * t * t))
        }
        PhotoChange.RIBS -> {
            val count = ceil(size.width / 20.dp.toPx()).toInt().coerceAtLeast(1)
            val wide = size.width / count
            val far = maxOf(at.x, size.width - at.x).coerceAtLeast(1f)
            for (i in 0 until count) {
                val own = ((t - kotlin.math.abs((i + 0.5f) * wide - at.x) / far * 0.42f) / 0.58f).coerceIn(0f, 1f)
                if (own > 0f) clipRect(left = i * wide, right = i * wide + wide * own) { photo(next) }
            }
        }
        PhotoChange.FLY -> {
            scale(1f + 0.9f * e, pivot = at) { photo(old) }
            scale(1.25f - 0.25f * e, pivot = at) { photo(next, alpha = ((t - 0.25f) / 0.5f).coerceIn(0f, 1f)) }
        }
        else -> {
            val x = size.width * (1f - e)
            clipRect(left = x) {
                photo(next)
                val deep = 26.dp.toPx()
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f * (1f - t)), Color.Transparent), startX = x, endX = x + deep), topLeft = Offset(x, 0f), size = Size(deep, size.height))
            }
        }
    }
}

private const val PHOTO_CHANGE_MATH = """
uniform shader before;
uniform shader after;
uniform float2 card;
uniform float2 at;
uniform float t;
uniform float dp;

float calm(float x) { x = clamp(x, 0.0, 1.0); return x * x * (3.0 - 2.0 * x); }
float quick(float x) { return 1.0 - pow(1.0 - clamp(x, 0.0, 1.0), 2.2); }
float3 oldAt(float2 p) { return float3(before.eval(p).rgb); }
float3 newAt(float2 p) { return float3(after.eval(p).rgb); }
half4 solid(float3 c) { return half4(half3(clamp(c, float3(0.0), float3(1.0))), 1.0); }
"""

/** Skośna smuga światła. Przed nią stare zdjęcie już się rozjaśnia, a za nią nowe jeszcze stygnie. */
internal const val PHOTO_LIGHT_SHADER = PHOTO_CHANGE_MATH + """
half4 main(float2 p) {
    float2 way = normalize(float2(at.x < card.x * 0.5 ? 1.0 : -1.0, -0.30));
    float low = min(0.0, way.x * card.x) + min(0.0, way.y * card.y);
    float high = max(0.0, way.x * card.x) + max(0.0, way.y * card.y);
    float warm = 70.0 * dp;
    float s = dot(p, way) - mix(low - 26.0 * dp, high + warm, mix(calm(t), quick(t), 0.35));
    float fade = 1.0 - t * t * t * t;
    float3 sun = float3(1.0, 0.93, 0.80);
    float3 c;
    if (s < 0.0) {
        float tail = exp(s / warm);
        c = newAt(p - way * 16.0 * dp * exp(s / (20.0 * dp)) * fade);
        c = c * (1.0 + 1.5 * tail * fade) + sun * 0.34 * tail * tail * fade;
    } else {
        c = oldAt(p + way * 9.0 * dp * exp(-s / (16.0 * dp)));
        c = c * (1.0 - 0.25 * calm(t)) + sun * 0.42 * exp(-s / (20.0 * dp));
    }
    float b = s / (1.5 * dp);
    c += float3(1.0, 0.98, 0.94) * (exp(-b * b) * 0.95 + 0.30 * exp(-abs(s) / (15.0 * dp)));
    return solid(c);
}
"""

/** Pionowe szklane żebra. Każde zagina obraz, a w środku ruchu podmienia go na nowy. */
internal const val PHOTO_RIBS_SHADER = PHOTO_CHANGE_MATH + """
half4 main(float2 p) {
    float rib = card.x / max(floor(card.x / (20.0 * dp) + 0.5), 1.0);
    float u = fract(p.x / rib) * 2.0 - 1.0;
    float middle = (floor(p.x / rib) + 0.5) * rib;
    float late = abs(middle - at.x) / max(max(at.x, card.x - at.x), 1.0);
    float q = clamp((t - late * 0.42) / 0.58, 0.0, 1.0);
    if (q <= 0.0) return solid(oldAt(p));
    float bump = pow(max(sin(3.14159 * q), 0.0), 0.8);
    float2 m = p + float2((u * u * u * 2.1 + u * 1.1) * rib * bump, 0.0);
    float2 split = float2(bump * rib * 0.10 * abs(u), 0.0);
    float turn = smoothstep(0.30, 0.70, q + u * 0.14);
    float3 o = float3(oldAt(m + split).r, oldAt(m).g, oldAt(m - split).b);
    float3 n = float3(newAt(m + split).r, newAt(m).g, newAt(m - split).b);
    float3 c = mix(o, n, turn);
    float l = (u + 0.62) / 0.16;
    float r = (u - 0.95) / 0.20;
    return solid(c * (1.0 - 0.34 * bump * exp(-r * r) - 0.16 * bump * u * u) + float3(0.5) * bump * exp(-l * l));
}
"""

/** Wlot w miejsce dotknięcia: stare zdjęcie ucieka na boki, a nowe przychodzi z głębi. */
internal const val PHOTO_FLY_SHADER = PHOTO_CHANGE_MATH + """
half4 main(float2 p) {
    float e = calm(t);
    float rush = max(sin(3.14159 * t), 0.0);
    float oldZoom = 1.0 + 1.25 * e * e;
    float newZoom = mix(0.62, 1.0, quick(t));
    float grain = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5) - 0.5;
    float3 o = float3(0.0);
    float3 n = float3(0.0);
    for (int i = 0; i < 12; i++) {
        float z = 1.0 + ((float(i) + 0.5 + grain) / 12.0 - 0.5) * 0.30 * rush;
        o += oldAt(at + (p - at) / (oldZoom * z));
        n += newAt(at + (p - at) / (newZoom * z));
    }
    float d = distance(p, at) / max(length(max(at, card - at)), 1.0);
    float turn = calm((t * 1.9 - 0.38 - d * 0.55) / 0.45);
    return solid(mix(o, n, turn) / 12.0 * (1.0 + 0.35 * rush * exp(-d * d * 7.0) * (1.0 - 0.4 * turn)));
}
"""

/** Kartka odwijana od prawej na walcu. Widać jej spód z przebijającym zdjęciem i cień na nowym. */
internal const val PHOTO_PAGE_SHADER = PHOTO_CHANGE_MATH + """
float onPage(float2 v) { return v.x >= 0.0 && v.x <= card.x && v.y >= 0.0 && v.y <= card.y ? 1.0 : 0.0; }
float3 back(float2 v) { return mix(float3(0.95, 0.94, 0.92), oldAt(v), 0.30); }

half4 main(float2 p) {
    float a = 0.20 * (1.0 - calm(t));
    float2 way = float2(cos(a), sin(a));
    float r = mix(30.0, 46.0, t) * dp;
    float x = dot(p, way) - mix(dot(card, way) + 2.0 * dp, -3.14159 * r - 10.0 * dp, mix(calm(t), t, 0.25));
    if (x <= 0.0) {
        float2 over = p + way * (3.14159 * r - 2.0 * x);
        if (onPage(over) > 0.5) return solid(back(over) * (0.90 + 0.10 * exp(x / (40.0 * dp))));
        float3 c = oldAt(p);
        if (onPage(over - way * 14.0 * dp) > 0.5) c *= 0.72;
        return solid(c);
    }
    if (x < r) {
        float k = x / r;
        float turn = asin(k);
        float2 over = p + way * (r * (3.14159 - turn) - x);
        if (onPage(over) > 0.5) return solid(back(over) * (1.0 - 0.55 * k * k * k));
        float2 rise = p + way * (r * turn - x);
        float shine = (k - 0.45) / 0.18;
        if (onPage(rise) > 0.5) return solid(oldAt(rise) * (1.0 - 0.45 * k * k) + float3(0.22 * exp(-shine * shine)));
    }
    return solid(newAt(p) * (1.0 - 0.55 * exp(-max(x - 0.9 * r, 0.0) / (26.0 * dp)) * (1.0 - 0.5 * t)));
}
"""
