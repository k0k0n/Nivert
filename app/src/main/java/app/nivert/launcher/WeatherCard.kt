package app.nivert.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt

/** Pogoda w otwartej karcie. [onSky] mówi szkłu, co ma na nim leżeć. */
@Composable
internal fun ColumnScope.WeatherCard(settings: LauncherSettings, onSky: (GlassWeather) -> Unit, onClose: () -> Unit, onRefresh: () -> Unit, onOpenApp: () -> Unit) {
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val loading by WeatherHub.isLoading.collectAsStateWithLifecycle()
    var day by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<HourPoint?>(null) }

    val sky = weather?.let { w ->
        val at = picked
        val later = w.daily.getOrNull(day)
        when {
            at != null -> GlassWeather.of(at.weatherCode, at.tempC, at.isDay)
            day > 0 && later != null -> GlassWeather.of(later.weatherCode, later.maxC, isDay = true)
            else -> GlassWeather.now(w)
        }
    } ?: GlassWeather.Dry
    SideEffect { onSky(sky) }

    val w = weather
    if (w == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (loading) str(R.string.loading_weather, cityTitle(settings.weatherCity)) else str(R.string.weather_not_loaded),
                color = LiquidColors.WeatherInk, fontSize = 15.sp, modifier = Modifier.weight(1f)
            )
            CloseCircle(onClose)
        }
    } else {
        WeatherHeader(w, day, picked, onClose)
        val hours = remember(w, day) { w.hoursOf(day) }
        if (hours.size >= 2) {
            Spacer(Modifier.height(14.dp))
            HourChart(hours, onPick = { picked = it })
        }
        Spacer(Modifier.height(12.dp))
        DayList(w, day) { day = it; picked = null }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CardFact(str(R.string.sunrise), w.sunrise.ifBlank { "–" }, LiquidColors::weatherInk)
            CardFact(str(R.string.sunset), w.sunset.ifBlank { "–" }, LiquidColors::weatherInk)
            CardFact(str(R.string.wind), Degrees.wind(w.windKmh), LiquidColors::weatherInk)
            CardFact(str(R.string.humidity), "${w.humidity}%", LiquidColors::weatherInk)
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardButton(if (loading) str(R.string.loading) else str(R.string.refresh), LiquidColors::weatherInk, onRefresh)
        CardButton(str(R.string.weather_app), LiquidColors::weatherInk, onOpenApp)
    }
}

@Composable
private fun WeatherHeader(w: WeatherData, day: Int, picked: HourPoint?, onClose: () -> Unit) {
    val later = w.daily.getOrNull(day)?.takeIf { day > 0 }
    val code = picked?.weatherCode ?: later?.weatherCode ?: w.weatherCode
    val temp = picked?.tempC ?: later?.maxC ?: w.tempC
    val today = w.daily.getOrNull(day)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (later == null) w.cityName else "${w.cityName} · ${later.dayLabel}",
            color = LiquidColors.WeatherInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        CloseCircle(onClose)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(Degrees.text(temp), color = LiquidColors.WeatherInk, fontSize = 64.sp, fontWeight = FontWeight.ExtraLight, modifier = Modifier.weight(1f))
        LiquidWeatherVectorIcon(weatherCode = code, size = 52.dp, tint = LiquidColors.WeatherInk, animated = false)
    }
    Text(WeatherHub.weatherInfo(code).second, color = LiquidColors.WeatherInk, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Text(
        text = when {
            picked != null -> "${if (picked.day == 0) "" else "${w.daily.getOrNull(picked.day)?.dayLabel.orEmpty()} "}${picked.label} · ${str(R.string.rain_chance, picked.rainChance)} · ${Degrees.wind(picked.windKmh)}"
            later != null -> "↑${Degrees.text(later.maxC)} ↓${Degrees.text(later.minC)} · ${str(R.string.rain_chance, later.rainChance)}"
            else -> "↑${Degrees.text(today?.maxC ?: w.maxC)} ↓${Degrees.text(today?.minC ?: w.minC)} · ${str(R.string.feels_like, Degrees.text(w.feelsC))}"
        },
        color = LiquidColors.weatherInk(alpha = 0.80f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

/** Która godzina leży pod palcem. */
internal fun hourUnder(x: Float, width: Float, pad: Float, count: Int): Int =
    if (count < 2) 0 else (((x - pad) / (width - pad * 2f).coerceAtLeast(1f)) * (count - 1)).roundToInt().coerceIn(0, count - 1)

/** Nachylenia krzywej w kolejnych punktach. Linia płynie, ale nigdy nie wychodzi ponad najcieplejszą godzinę. */
internal fun smoothSlopes(ys: List<Float>): List<Float> = ys.indices.map { i ->
    val before = if (i > 0) ys[i] - ys[i - 1] else 0f
    val after = if (i < ys.lastIndex) ys[i + 1] - ys[i] else 0f
    when {
        i == 0 -> after
        i == ys.lastIndex -> before
        before * after <= 0f -> 0f
        else -> 2f * before * after / (before + after)
    }
}

@Composable
private fun HourChart(hours: List<HourPoint>, onPick: (HourPoint?) -> Unit) {
    val haptics = rememberLiquidHaptics()
    val latestPick by rememberUpdatedState(onPick)
    var finger by remember(hours) { mutableStateOf<Int?>(null) }
    LaunchedEffect(hours) { snapshotFlow { finger }.collect { latestPick(it?.let(hours::getOrNull)) } }
    val measurer = rememberTextMeasurer()
    val ink = LiquidColors.WeatherInk
    val faint = LiquidColors.weatherInk(alpha = 0.66f)
    val small = TextStyle(color = faint, fontSize = 11.sp)
    val strong = TextStyle(color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val water = if (ActiveTheme.classic != null || !ActiveTheme.isLight) Color(0xFF8BDCFF) else LiquidColors.Accent
    val spoken = str(R.string.hourly_chart, Degrees.text(hours.minOf { it.tempC }), Degrees.text(hours.maxOf { it.tempC }), hours.maxOf { it.rainChance })
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .semantics { contentDescription = spoken }
            .pointerInput(hours) {
                val pad = PLOT_PAD.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var moved = Offset.Zero
                    var sideways = false
                    fun show(x: Float) {
                        val now = hourUnder(x, size.width.toFloat(), pad, hours.size)
                        if (now != finger) { finger = now; haptics.tick() }
                    }
                    show(down.position.x)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        moved += change.positionChange()
                        if (!sideways) {
                            // Ruch w dół zamyka kartę albo przewija, więc wykres go oddaje.
                            if (change.isConsumed || abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x)) break
                            sideways = abs(moved.x) > viewConfiguration.touchSlop
                        }
                        if (sideways) change.consume()
                        show(change.position.x)
                    }
                    finger = null
                }
            }
    ) {
        val pad = PLOT_PAD.toPx()
        val labels = 18.dp.toPx()
        val floor = size.height - labels
        val rainTall = 34.dp.toPx()
        val top = 20.dp.toPx()
        val low = hours.minOf { it.tempC }.toFloat()
        val high = hours.maxOf { it.tempC }.toFloat()
        val span = (high - low).coerceAtLeast(4f)
        val step = (size.width - pad * 2f) / (hours.size - 1)
        fun x(i: Int) = pad + i * step
        fun y(t: Double) = (floor - rainTall) - (t.toFloat() - low) / span * (floor - rainTall - top)

        val barWide = step * 0.56f
        hours.forEachIndexed { i, h ->
            val tall = rainTall * 0.86f * h.rainChance / 100f
            if (tall > 1f) drawRoundRect(water, Offset(x(i) - barWide / 2f, floor - tall), Size(barWide, tall), CornerRadius(barWide / 2f), alpha = if (finger == null || finger == i) 0.80f else 0.40f)
        }
        val line = Path().apply {
            val ys = hours.map { y(it.tempC) }
            val slope = smoothSlopes(ys)
            moveTo(x(0), ys[0])
            for (i in 1..ys.lastIndex) {
                cubicTo(x(i - 1) + step / 3f, ys[i - 1] + slope[i - 1] / 3f, x(i) - step / 3f, ys[i] - slope[i] / 3f, x(i), ys[i])
            }
        }
        drawPath(line, ink, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
        fun words(text: String, style: TextStyle, cx: Float, top: Float) {
            val t = measurer.measure(text, style)
            drawText(t, topLeft = Offset((cx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), top))
        }
        for (i in hours.indices step 6) words(hours[i].label, small, x(i), floor + 3.dp.toPx())
        val at = finger
        if (at == null || at !in hours.indices) {
            for (i in setOf(hours.indices.minBy { hours[it].tempC }, hours.indices.maxBy { hours[it].tempC })) {
                drawCircle(ink, 3.dp.toPx(), Offset(x(i), y(hours[i].tempC)))
                words(Degrees.text(hours[i].tempC), strong, x(i), y(hours[i].tempC) - 19.dp.toPx())
            }
        } else {
            drawLine(faint, Offset(x(at), 0f), Offset(x(at), floor), 1.dp.toPx())
            drawCircle(ink, 5.5.dp.toPx(), Offset(x(at), y(hours[at].tempC)))
        }
    }
}

private val PLOT_PAD = 12.dp

@Composable
private fun DayList(w: WeatherData, day: Int, onDay: (Int) -> Unit) {
    if (w.daily.isEmpty()) return
    val haptics = rememberLiquidHaptics()
    val low = w.daily.minOf { it.minC }
    val span = (w.daily.maxOf { it.maxC } - low).coerceAtLeast(1.0)
    val hasHours = w.hours.isNotEmpty()
    Column {
        w.daily.forEachIndexed { i, d ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (i == day && hasHours) LiquidColors.weatherInk(alpha = 0.12f) else Color.Transparent)
                    .clickable(enabled = hasHours, role = Role.Button) { haptics.segment(); onDay(i) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 10.dp)
            ) {
                Text(d.dayLabel, color = LiquidColors.WeatherInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.width(56.dp))
                LiquidWeatherVectorIcon(weatherCode = d.weatherCode, size = 20.dp, tint = LiquidColors.WeatherInk, animated = false)
                Text(if (d.rainChance > 0) "${d.rainChance}%" else "", color = LiquidColors.weatherInk(alpha = 0.80f), fontSize = 12.sp, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(42.dp))
                Text(Degrees.text(d.minC), color = LiquidColors.weatherInk(alpha = 0.74f), fontSize = 14.sp, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(42.dp))
                Box(
                    Modifier
                        .padding(horizontal = 10.dp)
                        .weight(1f)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.weatherInk(alpha = 0.18f))
                        .drawBehind {
                            val a = ((d.minC - low) / span).toFloat() * size.width
                            val b = ((d.maxC - low) / span).toFloat() * size.width
                            drawRoundRect(RANGE, Offset(a, 0f), Size((b - a).coerceAtLeast(size.height), size.height), CornerRadius(size.height / 2f))
                        }
                )
                Text(Degrees.text(d.maxC), color = LiquidColors.WeatherInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(34.dp))
            }
        }
    }
}

private val RANGE = Brush.horizontalGradient(listOf(Color(0xFF7CCBFF), Color(0xFFFFCB6B)))
