package app.nivert.launcher

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

// Ramka zdjęć. Domyślnie nowe zdjęcie rozlewa się kroplą od miejsca dotknięcia, a jej krawędź załamuje obraz jak szkło.
// Pozostałe efekty są w [PhotoChange].

/** Jedna zmiana: zdjęcie, skąd rusza i jak daleko już jest (0..1). */
private class Drop(val photo: ImageBitmap, val from: Offset?, start: Float, val kind: PhotoChange = PhotoChange.DROP) {
    val grow = Animatable(start)
    var pen: Any? = null
}

internal object PhotoDrops {
    const val GROW_MS = 850

    /** Rusza od razu i zwalnia przy brzegach. Na końcu krawędź jest już poza kartą. */
    fun radius(t: Float, at: Offset, size: Size, band: Float): Float {
        val far = hypot(maxOf(at.x, size.width - at.x), maxOf(at.y, size.height - at.y))
        return (1f - (1f - t.coerceIn(0f, 1f)).pow(2.2f)) * (far + band)
    }

    /** Skala i przesunięcie zdjęcia, które wypełnia kartę bez zniekształceń. */
    fun crop(photo: Size, card: Size): Rect {
        val scale = maxOf(card.width / photo.width, card.height / photo.height)
        val w = photo.width * scale
        val h = photo.height * scale
        return Rect(Offset((card.width - w) / 2f, (card.height - h) / 2f), Size(w, h))
    }
}

/**
 * [from]: miejsce ostatniego dotknięcia albo null, gdy zdjęcie zmieniło się samo (wtedy kropla rośnie od środka).
 * Zdjęcia, które są dla [isSame] takie same, zamieniają się bez efektu.
 */
@Composable
internal fun PhotoDrop(photo: ImageBitmap, description: String, from: () -> Offset?, modifier: Modifier = Modifier, change: PhotoChange = PhotoChange.DROP, isSame: (ImageBitmap, ImageBitmap) -> Boolean = { _, _ -> false }) {
    val drops = remember { mutableStateListOf(Drop(photo, null, 1f)) }
    val scope = rememberCoroutineScope()
    val glass = LocalLiquidLens.current && lensSupported()
    val shaders = lensSupported() && !LocalLightLook.current
    val last = remember { arrayOfNulls<PhotoChange>(1) }
    val turning = remember { arrayOfNulls<Job>(1) }
    val wanted = remember { arrayOf(photo) }
    LaunchedEffect(photo) {
        wanted[0] = photo
        if (drops.last().photo === photo) return@LaunchedEffect
        if (isSame(drops.last().photo, photo)) {
            // Ten sam obraz w nowym pliku: podmienia się po cichu.
            if (drops.last().grow.value >= 1f) drops[drops.lastIndex] = Drop(photo, null, 1f)
            return@LaunchedEffect
        }
        val kind = change.pick(last[0])
        last[0] = kind
        val drop = Drop(photo, from(), 0f, kind)
        if (kind != PhotoChange.DROP || drops.any { it.kind != PhotoChange.DROP && it.grow.value < 1f }) {
            // Te efekty zajmują całą kartę, więc kolejne stuknięcie najpierw szybko kończy to, co trwa.
            turning[0]?.cancel()
            turning[0] = scope.launch {
                drops.last().grow.let { if (it.value < 1f) it.animateTo(1f, tween(HURRY_MS)) }
                while (drops.size > 1) drops.removeAt(0)
                if (wanted[0] !== photo) return@launch
                drops += drop
                drop.grow.animateTo(1f, tween(kind.millis, easing = LinearEasing))
                while (drops.first() !== drop) drops.removeAt(0)
            }
            return@LaunchedEffect
        }
        drops += drop
        // Osobno od efektu: kolejne stuknięcie dokłada następną kroplę, a ta rośnie dalej.
        scope.launch {
            drop.grow.animateTo(1f, tween(PhotoDrops.GROW_MS, easing = LinearEasing))
            if (drop in drops) while (drops.first() !== drop) drops.removeAt(0)
        }
    }
    Canvas(modifier.semantics { contentDescription = description; role = Role.Image }) {
        drops.forEachIndexed { i, drop ->
            val t = drop.grow.value
            if (t >= 1f) return@forEachIndexed photo(drop.photo)
            if (drop.kind != PhotoChange.DROP) {
                val old = drops.getOrNull(i - 1)?.photo ?: return@forEachIndexed photo(drop.photo)
                val own = if (shaders) drop.pen ?: drop.kind.shader?.let(::lensShader)?.also { drop.pen = it } else null
                if (Build.VERSION.SDK_INT >= 33 && own is RuntimeShader) photoChange(own, old, drop.photo, drop.from ?: center, t)
                else plainPhotoChange(drop.kind, old, drop.photo, drop.from ?: center, t)
                return@forEachIndexed
            }
            val pen = if (glass) drop.pen ?: lensShader(PHOTO_DROP_SHADER)?.also { drop.pen = it } else null
            val under = drops.getOrNull(i - 1)
            if (Build.VERSION.SDK_INT >= 33 && pen is RuntimeShader && under != null) {
                refractingDrop(pen, drop, under.photo, calm = under.grow.value >= 1f, t = t)
            } else plainDrop(drop, t)
        }
    }
}

private const val HURRY_MS = 140

internal fun DrawScope.photo(image: ImageBitmap, alpha: Float = 1f) {
    val r = PhotoDrops.crop(Size(image.width.toFloat(), image.height.toFloat()), size)
    drawImage(
        image,
        dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
        dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
        alpha = alpha
    )
}

/** Bez shaderów: to samo koło z jasnym brzegiem, tylko bez załamania. */
private fun DrawScope.plainDrop(drop: Drop, t: Float) {
    val at = drop.from ?: center
    val r = PhotoDrops.radius(t, at, size, 0f)
    if (r < 1f) return
    clipPath(Path().apply { addOval(Rect(at, r)) }) { photo(drop.photo) }
    drawCircle(Color.White.copy(alpha = 0.55f * (1f - t * t * t)), r, at, style = Stroke(1.5.dp.toPx()))
}

@RequiresApi(33)
internal fun fitted(image: ImageBitmap, card: Size): BitmapShader {
    val r = PhotoDrops.crop(Size(image.width.toFloat(), image.height.toFloat()), card)
    return BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
        setLocalMatrix(Matrix().apply { setScale(r.width / image.width, r.height / image.height); postTranslate(r.left, r.top) })
    }
}

/** [calm]: pod spodem leży gotowe zdjęcie, więc może się po nim rozejść fala. Na innej kropli byłoby widać szew. */
@RequiresApi(33)
private fun DrawScope.refractingDrop(shader: RuntimeShader, drop: Drop, under: ImageBitmap, calm: Boolean, t: Float) {
    val band = 34.dp.toPx()
    val at = drop.from ?: center
    shader.setInputShader("next", fitted(drop.photo, size))
    shader.setInputShader("under", fitted(under, size))
    shader.setFloatUniform("at", at.x, at.y)
    shader.setFloatUniform("reach", PhotoDrops.radius(t, at, size, band))
    shader.setFloatUniform("band", band)
    shader.setFloatUniform("fade", 1f - t * t * t)
    shader.setFloatUniform("ripple", if (calm) 1f else 0f)
    shader.setFloatUniform("dp", density)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }
    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
}

internal const val PHOTO_DROP_SHADER = """
uniform shader next;
uniform shader under;
uniform float2 at;
uniform float reach;
uniform float band;
uniform float fade;
uniform float ripple;
uniform float dp;

half4 main(float2 p) {
    float2 v = p - at;
    float d = length(v) + 0.001;
    float2 u = v / d;
    float s = d - reach;
    float q = s / band;

    // W kropli: przy brzegu obraz się zagina jak w grubym szkle.
    float lens = (q > -1.0 && q < 0.0) ? (1.0 + q) * (1.0 + q) : 0.0;
    half4 inside = next.eval(p - u * lens * band * 0.85 * fade);

    // Poza kroplą: gasnąca fala na poprzednim zdjęciu i cień tuż przy krawędzi.
    float wave = (q > 0.0 && q < 1.8) ? sin(q * 6.9) * exp(-q * 1.8) * fade : 0.0;
    half4 old = under.eval(p + u * wave * band * 0.32) * ripple;
    float a = s / (6.5 * dp) - 0.9;
    half shade = half(exp(-a * a) * 0.32 * fade);
    half4 outside = half4(old.rgb * (1.0 - shade), max(old.a, shade));

    half cover = half(smoothstep(0.8 * dp, -0.8 * dp, s));
    half4 c = mix(outside, inside, cover);

    // Światło pada z lewej od góry, więc tam brzeg jest najjaśniejszy.
    float b = (s + 1.6 * dp) / (1.7 * dp);
    float lit = 0.30 + 0.62 * clamp(-dot(u, float2(0.6, 0.8)), 0.0, 1.0);
    half light = half(exp(-b * b) * lit * fade) * c.a;
    return half4(min(c.rgb + light, half3(c.a)), c.a);
}
"""
