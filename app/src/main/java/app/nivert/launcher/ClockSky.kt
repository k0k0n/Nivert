package app.nivert.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Zegar z niebem: za cyframi idzie słońce, a nocą księżyc w swojej prawdziwej fazie.

/** Niebo w jednej chwili. [place] to droga słońca albo księżyca od lewej (0) do prawej (1), [night] mówi, jak widać gwiazdy. */
internal data class SkyLook(val top: Color, val bottom: Color, val isSun: Boolean, val place: Float, val night: Float)

internal object ClockSky {
    private const val DAY = 24 * 60
    private val USUAL = SunTimes(6 * 60, 18 * 60)

    private val NIGHT = Color(12, 18, 52) to Color(34, 44, 104)
    private val DAWN = Color(30, 34, 88) to Color(98, 70, 130)
    private val RISE = Color(76, 82, 156) to Color(206, 98, 82)
    private val NOON = Color(32, 98, 196) to Color(58, 128, 204)
    private val SET = Color(74, 74, 150) to Color(208, 94, 58)
    private val DUSK = Color(38, 36, 96) to Color(118, 70, 134)

    fun at(minute: Int, times: SunTimes?): SkyLook {
        val sun = times?.takeIf { it.rise in 0 until DAY && it.set in it.rise + 30..DAY + 240 } ?: USUAL
        // Zimą dzień jest krótki, więc świt i zmierzch też muszą się w nim zmieścić.
        val soft = minOf(70, (sun.set - sun.rise) / 3)
        val steps = listOf(sun.rise - 90 to NIGHT, sun.rise - 45 to DAWN, sun.rise to RISE, sun.rise + soft to NOON, sun.set - soft to NOON, sun.set to SET, sun.set + 45 to DUSK, sun.set + 90 to NIGHT)
        // Pora liczona od wschodu, żeby noc po północy należała do poprzedniego wieczoru.
        val now = if (minute < sun.rise - 90) minute + DAY else minute
        val after = steps.indexOfFirst { it.first > now }
        val (top, bottom) = if (after <= 0) NIGHT else {
            val (from, a) = steps[after - 1]
            val (to, b) = steps[after]
            val t = (now - from).toFloat() / (to - from)
            lerp(a.first, b.first, t) to lerp(a.second, b.second, t)
        }
        val isSun = minute in sun.rise until sun.set
        val since = (minute - if (isSun) sun.rise else sun.set).mod(DAY)
        val long = if (isSun) sun.set - sun.rise else DAY - (sun.set - sun.rise)
        val edge = minOf(abs(minute - sun.rise), abs(minute - sun.set), DAY - abs(minute - sun.set))
        return SkyLook(top, bottom, isSun, since / long.toFloat(), if (isSun) 0f else (edge / 60f).coerceIn(0f, 1f))
    }

    /** Ile nieba zasłaniają chmury. */
    fun clouds(weatherCode: Int?): Float = when (weatherCode) {
        null, 0, 1 -> 0f
        2 -> 0.4f
        3, 45, 48 -> 0.85f
        else -> 1f
    }

    /** Wiek księżyca od 0 (nów) przez 0,5 (pełnia) do 1. Liczony od nowiu z 6 stycznia 2000. */
    fun moonAge(epochMs: Long): Float {
        val days = (epochMs - 947_182_440_000L) / 86_400_000.0
        return (days.mod(29.530588853) / 29.530588853).toFloat()
    }

    /** Gwiazdy stoją zawsze w tych samych miejscach. */
    fun star(i: Int): Offset {
        fun part(k: Float): Float { val v = sin(i * k + 3.7f) * 43_758.547f; return v - kotlin.math.floor(v) }
        return Offset(part(127.1f), part(311.7f) * 0.82f)
    }
}

private val SUN = Color(255, 205, 92)
private val MOON = Color(236, 240, 255)
private const val STARS = 44

/** Niebo pod treścią karty, od brzegu do brzegu. Przy zmianie minuty nocą spada gwiazda, a w dzień od słońca rozchodzi się blask. */
@Composable
internal fun Modifier.clockSky(news: ClockNews, isSouth: Boolean): Modifier {
    val sun = news.weather?.sun?.let { SunTimes(it.rise - news.weather.ahead(news.now.offset), it.set - news.weather.ahead(news.now.offset)) }
    val look = remember(news.minute, sun) { ClockSky.at(news.minute, sun) }
    val cloudy = ClockSky.clouds(news.weather?.weatherCode)
    val age = remember(news.now.toLocalDate()) { ClockSky.moonAge(news.now.toInstant().toEpochMilli()) }
    val strength = LocalLightStrength.current
    val flash = remember { Animatable(1f) }
    val shown = remember { longArrayOf(news.now.toEpochSecond() / 60L) }
    LaunchedEffect(news.now) {
        val minute = news.now.toEpochSecond() / 60L
        val isNext = minute != shown[0]
        shown[0] = minute
        if (isNext) {
            flash.snapTo(0f)
            flash.animateTo(1f, tween(1_300, easing = FastOutSlowInEasing))
        }
    }
    val moon = remember { Path() }
    return drawBehind {
        val seen = strength()
        if (seen <= 0f) return@drawBehind
        val dull = cloudy * 0.62f
        val top = lerp(look.top, lerp(Color(74, 86, 112), Color(20, 24, 44), look.night), dull)
        val bottom = lerp(look.bottom, lerp(Color(98, 110, 134), Color(38, 44, 70), look.night), dull)
        drawRect(Brush.verticalGradient(listOf(top, bottom)), alpha = 0.93f * seen)
        val clear = seen * (1f - cloudy * 0.75f)
        if (look.night > 0f) for (i in 0 until STARS) ClockSky.star(i).let {
            drawCircle(Color.White, (0.7f + i % 3 * 0.45f).dp.toPx(), Offset(it.x * size.width, it.y * size.height), alpha = look.night * clear * (0.35f + i * 37 % 10 / 16f))
        }
        val at = Offset(size.width * (0.07f + 0.86f * look.place), size.height * (0.94f - 0.76f * sin(PI.toFloat() * look.place)))
        val body = (if (look.isSun) 21.dp else 17.dp).toPx()
        val color = if (look.isSun) SUN else MOON
        val halo = body * 4.6f
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = if (look.isSun) 0.62f else 0.36f), color.copy(alpha = 0f)), at, halo), halo, at, alpha = clear)
        if (look.isSun) drawCircle(color, body, at, alpha = seen * (1f - cloudy * 0.55f)) else moonDisc(moon, at, body, if (isSouth) 1f - age else age, seen * (1f - cloudy * 0.5f))
        clouds(cloudy, look.night, seen)
        val t = flash.value
        if (t < 1f) if (look.night > 0.5f) meteor(t, clear) else if (look.isSun) drawCircle(color, body * (1f + 5f * t), at, alpha = 0.55f * (1f - t) * clear, style = Stroke((3f * (1f - t) + 0.6f).dp.toPx()))
    }
}

/** Oświetlona część tarczy: półkole i elipsa, która je dopełnia albo wycina. */
private fun DrawScope.moonDisc(path: Path, at: Offset, r: Float, age: Float, alpha: Float) {
    drawCircle(Color(150, 164, 214), r, at, alpha = 0.26f * alpha)
    val isGrowing = age <= 0.5f
    val bulge = cos(2f * PI.toFloat() * age) * r
    path.rewind()
    path.moveTo(at.x, at.y - r)
    val side = if (isGrowing) 1f else -1f
    path.arcTo(Rect(at, r), -90f, 180f * side, false)
    // Z dołu z powrotem na górę po granicy cienia.
    for (i in 1..24) {
        val a = PI.toFloat() * (0.5f - i / 24f)
        path.lineTo(at.x + cos(a) * bulge * side, at.y + sin(a) * r)
    }
    path.close()
    drawPath(path, MOON, alpha = alpha)
}

private fun DrawScope.clouds(cover: Float, night: Float, seen: Float) {
    if (cover <= 0f) return
    val color = lerp(Color.White, Color(150, 160, 196), night)
    fun cloud(x: Float, y: Float, big: Float, alpha: Float) {
        val u = size.height * 0.10f * big
        val c = Offset(size.width * x, size.height * y)
        val shape = Path().apply {
            addOval(Rect(c + Offset(-u * 1.5f, 0f), u * 0.82f))
            addOval(Rect(c + Offset(-u * 0.35f, -u * 0.62f), u * 1.18f))
            addOval(Rect(c + Offset(u * 1.05f, -u * 0.12f), u * 0.95f))
            addRoundRect(androidx.compose.ui.geometry.RoundRect(c.x - u * 2.3f, c.y, c.x + u * 2f, c.y + u * 0.84f, androidx.compose.ui.geometry.CornerRadius(u * 0.42f)))
        }
        // Jedna ścieżka, więc zachodzące koła nie robią ciemniejszych plam.
        drawPath(shape, color, alpha = alpha * seen)
    }
    cloud(0.24f, 0.30f, 1.25f, 0.20f * cover)
    cloud(0.83f, 0.42f, 1.0f, 0.17f * cover)
    if (cover > 0.6f) cloud(0.56f, 0.17f, 0.9f, 0.14f * cover)
}

private fun DrawScope.meteor(t: Float, alpha: Float) {
    val from = Offset(size.width * 0.92f, size.height * 0.04f)
    val way = Offset(-size.width * 0.62f, size.height * 0.46f)
    val head = from + way * t
    val tail = from + way * (t - 0.24f).coerceAtLeast(0f)
    val light = sin(PI.toFloat() * t.coerceIn(0f, 1f)) * alpha
    drawLine(Brush.linearGradient(listOf(Color.White.copy(alpha = 0f), Color.White), tail, head), tail, head, 2.2.dp.toPx(), StrokeCap.Round, alpha = light)
    drawCircle(Color.White, 2.4.dp.toPx(), head, alpha = light)
}

/** Niebo ma własne kolory, więc napisy są na nim białe w każdym motywie. */
private fun skyInk(size: TextUnit, weight: FontWeight = FontWeight.SemiBold) =
    TextStyle(color = Color.White, fontSize = size, fontWeight = weight, shadow = Shadow(Color.Black.copy(alpha = 0.50f), Offset(0f, 1.5f), 7f))

@Composable
internal fun SkyClock(news: ClockNews, modifier: Modifier = Modifier, front: DepthFront? = null) {
    val behind = remember(front) { Modifier.behindSubject(front) }
    val sun = news.weather?.sun
    val ahead = news.weather?.ahead(news.now.offset) ?: 0
    val event = remember(news) { ClockTape.next(ClockTape.marks(news.now.toInstant().toEpochMilli(), news.minute, news.events, null, null, "", "", "")) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val isLow = maxHeight < with(density) { 100.sp.toDp() }
        val digits = with(density) { minOf(maxWidth / 2.85f, (maxHeight - (if (isLow) 22.dp else 48.dp)) / 1.12f, 92.dp).toSp() }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(news.date("EEEE, d MMMM"), style = skyInk(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                news.sky?.let { Text(it, style = skyInk(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) }
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f).fillMaxWidth()) {
                RollingTime(news.time, skyInk(digits, FontWeight.Medium).copy(letterSpacing = (-1).sp), behind)
            }
            if (!isLow) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (sun != null) {
                    IconFact(LiquidIconKind.SUNRISE, clockText(sun.rise - ahead), Color.White, 13.sp, FontWeight.SemiBold, iconSize = 16.dp)
                    IconFact(LiquidIconKind.SUNSET, clockText(sun.set - ahead), Color.White, 13.sp, FontWeight.SemiBold, iconSize = 16.dp)
                }
                if (event != null) Text(
                    "${if (event.away <= 0) str(R.string.until_time, clockText(news.minute + event.endsIn)) else clockText(news.minute + event.away)} ${event.title}",
                    style = skyInk(13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f)
                ) else Spacer(Modifier.weight(1f))
                if (event == null) news.alarm?.let { IconFact(LiquidIconKind.BELL, it, Color.White, 13.sp, FontWeight.SemiBold) }
            }
        }
    }
}
