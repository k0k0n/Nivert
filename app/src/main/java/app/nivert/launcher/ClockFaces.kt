package app.nivert.launcher

import android.app.AlarmManager
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

// Style szerokiego zegara: prosty jest w HomeWidgets.kt, oś czasu i zegar słowami tutaj, a niebo w ClockSky.kt.

enum class ClockFace(@StringRes private val labelRes: Int, @StringRes private val aboutRes: Int) {
    PLAIN(R.string.clock_plain, R.string.clock_plain_about),
    TAPE(R.string.clock_tape, R.string.clock_tape_about),
    WORDS(R.string.clock_words, R.string.clock_words_about),
    SKY(R.string.clock_sky, R.string.clock_sky_about);

    val label: String get() = str(labelRes)
    val about: String get() = str(aboutRes)
}

/** Godzina tak, jak się ją mówi, z dokładnością do pięciu minut. */
internal object ClockWords {
    /** Która z dwunastu piątek minut: 0 to pełna godzina, 11 to „za pięć”. */
    fun five(minuteOfDay: Int): Int = (minuteOfDay % 60 + 2) / 5 % 12

    /** Godzina, o której mowa jako o tej, która już wybiła. Dwie minuty przed pełną liczy się następna. */
    fun hour(minuteOfDay: Int): Int = (minuteOfDay + 2) / 60 % 24

    /** Jedna albo dwie linijki. */
    fun of(minuteOfDay: Int): List<String> {
        val five = five(minuteOfDay)
        val hour = hour(minuteOfDay)
        if (five == 0 && hour == 0) return listOf(str(R.string.clock_midnight))
        if (five == 0 && hour == 12) return listOf(str(R.string.clock_noon))
        val names = AppText.resources.getStringArray(R.array.clock_hours)
        val after = AppText.resources.getStringArray(R.array.clock_hours_after)
        val next = (hour + 1) % 12
        return AppText.resources.getStringArray(R.array.clock_phrases)[five]
            .format(names[hour % 12], after[hour % 12], names[next], after[next])
            .split('|')
            .mapIndexed { i, line -> if (i == 0) line.replaceFirstChar { it.uppercase(AppText.locale) } else line }
    }

    @StringRes
    fun greeting(minuteOfDay: Int): Int = when (minuteOfDay / 60) {
        in 5..11 -> R.string.hello_morning
        in 12..17 -> R.string.hello_afternoon
        in 18..21 -> R.string.hello_evening
        else -> R.string.hello_night
    }
}

internal enum class TapeKind { EVENT, SUNRISE, SUNSET, ALARM }

/** Coś na osi, [away] minut od teraz. Ujemne już się zaczęło. */
internal data class TapeMark(val away: Int, val title: String, val kind: TapeKind, val endsIn: Int = away)

internal object ClockTape {
    /** Tyle minut widać z każdej strony lupy. */
    const val REACH = 115
    private const val DAY = 24 * 60

    fun marks(nowMs: Long, nowMinute: Int, events: List<CalendarEventItem>, sun: SunTimes?, alarmMs: Long?, sunrise: String, sunset: String, alarm: String): List<TapeMark> {
        fun away(ms: Long) = (Math.floorDiv(ms, 60_000L) - Math.floorDiv(nowMs, 60_000L)).coerceIn(-9_999L, 9_999L).toInt()
        val all = mutableListOf<TapeMark>()
        events.filter { !it.isAllDay && it.startMs > 0L }.forEach { all += TapeMark(away(it.startMs), it.title, TapeKind.EVENT, away(maxOf(it.startMs, it.endMs))) }
        if (alarmMs != null) all += TapeMark(away(alarmMs), alarm, TapeKind.ALARM)
        if (sun != null) for (day in -1..1) {
            all += TapeMark(sun.rise + day * DAY - nowMinute, sunrise, TapeKind.SUNRISE)
            all += TapeMark(sun.set + day * DAY - nowMinute, sunset, TapeKind.SUNSET)
        }
        return all.sortedBy { it.away }
    }

    /** O czym napisać pod osią: wydarzenie z najbliższej doby, a bez niego wschód albo zachód. */
    fun next(marks: List<TapeMark>): TapeMark? =
        marks.lastOrNull { it.kind == TapeKind.EVENT && it.away <= 0 && it.endsIn > 0 }
            ?: marks.firstOrNull { it.kind == TapeKind.EVENT && it.away in 1..DAY }
            ?: marks.firstOrNull { it.away > 0 && (it.kind == TapeKind.SUNRISE || it.kind == TapeKind.SUNSET) }
}

/** To, co zegar pokazuje obok godziny. */
internal class ClockNews(val now: ZonedDateTime, val weather: WeatherData?, val events: List<CalendarEventItem>, val alarmMs: Long?) {
    val minute: Int get() = now.hour * 60 + now.minute
    val time: String get() = now.format(DateTimeFormatter.ofPattern(AppText.timePattern(short = true), AppText.locale))
    val sky: String? get() = weather?.let { "${Degrees.text(it.tempC)} ${WeatherHub.weatherInfo(it.weatherCode).second}" }
    val alarm: String? get() = alarmMs?.takeIf { it - now.toInstant().toEpochMilli() in 0..24 * 3_600_000L }
        ?.let { java.time.Instant.ofEpochMilli(it).atZone(now.zone).format(DateTimeFormatter.ofPattern(AppText.timePattern(), AppText.locale)) }

    fun date(pattern: String): String = now.format(DateTimeFormatter.ofPattern(AppText.datePattern(pattern), AppText.locale)).replaceFirstChar { it.uppercase(AppText.locale) }
}

@Composable
internal fun rememberClockNews(hasCalendarAccess: Boolean): ClockNews {
    val now = rememberMinute()
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val events by CalendarHub.events.collectAsStateWithLifecycle()
    val context = LocalContext.current
    return remember(now, weather, events, hasCalendarAccess) {
        ClockNews(now, weather, if (hasCalendarAccess) events else emptyList(), context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime)
    }
}

private val TOP = 15.sp
private fun clockInk(size: androidx.compose.ui.unit.TextUnit, weight: FontWeight = FontWeight.Medium, alpha: Float = 1f) =
    TextStyle(color = LiquidColors.ink(alpha = alpha), fontSize = size, fontWeight = weight, shadow = GlassStyle.labelShadow)

/** Napis, który zostaje na wierzchu także wtedy, gdy pod nim stoi postać z tapety. */
@Composable
private fun rememberOnSubject(front: DepthFront?): Modifier {
    val isLight = ActiveTheme.isLight
    return remember(front, isLight) { if (isLight) Modifier.lightOnSubject(front) else Modifier }
}

/** Godzina słowami, a dokładna w rogu. */
@Composable
internal fun WordsClock(news: ClockNews, modifier: Modifier = Modifier, front: DepthFront? = null) {
    val words = remember(news) { ClockWords.of(news.minute) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isLow = maxHeight < with(LocalDensity.current) { 110.sp.toDp() }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = rememberOnSubject(front)) {
                Text(str(ClockWords.greeting(news.minute)), style = clockInk(TOP, alpha = 0.90f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(news.time, style = clockInk(18.sp, FontWeight.SemiBold), maxLines = 1)
            }
            AnimatedContent(
                targetState = words,
                transitionSpec = {
                    (fadeIn(tween(420, delayMillis = 180)) + slideInHorizontally(tween(520, delayMillis = 180, easing = FastOutSlowInEasing)) { it / 10 }) togetherWith fadeOut(tween(200))
                },
                label = "clockWords",
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { lines -> FittingWords(lines, front, isLeaving = lines != words) }
            if (!isLow) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = rememberOnSubject(front)) {
                Text(news.date("EEEE, d MMM"), style = clockInk(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                news.alarm?.let { IconFact(LiquidIconKind.BELL, it, LiquidColors.ink(alpha = 0.90f), 13.sp) }
                news.sky?.let { Text(it, style = clockInk(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) }
            }
        }
    }
}

/** Tak duże litery, jakie zmieszczą obie linijki. Pierwsza jest gruba, druga cienka. */
@Composable
private fun FittingWords(lines: List<String>, front: DepthFront?, isLeaving: Boolean) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val size = remember(lines, maxWidth, maxHeight, density) { wordsSize(lines, measurer, density, constraints) }
        val isLight = ActiveTheme.isLight
        val behind = remember(front, isLeaving, isLight) { (if (isLight) Modifier.lightOnSubject(front, hides = true) else Modifier).behindSubject(front, isLeaving) }
        Column(behind) {
            lines.forEachIndexed { i, line ->
                Text(
                    text = line,
                    style = clockInk(size.sp, if (i == 0) FontWeight.Medium else FontWeight.Light).copy(lineHeight = (size * 1.12f).sp, letterSpacing = (-0.5).sp),
                    maxLines = 1, softWrap = false
                )
            }
        }
    }
}

private fun wordsSize(lines: List<String>, measurer: TextMeasurer, density: Density, room: Constraints): Float {
    val probe = 40f
    val widest = lines.maxOf { measurer.measure(it, TextStyle(fontSize = probe.sp, fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false).size.width }.coerceAtLeast(1)
    val byWidth = probe * room.maxWidth / widest * 0.98f
    val byHeight = with(density) { room.maxHeight.toDp().toSp().value } / (lines.size * 1.16f)
    return minOf(byWidth, byHeight, if (lines.size == 1) 66f else 54f).coerceAtLeast(16f)
}

/** Dzień jak skala starego radia: przesuwa się pod szklaną lupą, w której jest teraz. */
@Composable
internal fun TapeClock(news: ClockNews, modifier: Modifier = Modifier, front: DepthFront? = null) {
    val marks = remember(news) {
        ClockTape.marks(
            news.now.toInstant().toEpochMilli(), news.minute, news.events,
            news.weather?.sun?.let { SunTimes(it.rise - news.weather.ahead(news.now.offset), it.set - news.weather.ahead(news.now.offset)) }, news.alarmMs,
            str(R.string.sunrise), str(R.string.sunset), str(R.string.alarm_mark)
        )
    }
    val next = remember(marks) { ClockTape.next(marks) }
    // Nowa minuta: skala stoi jeszcze w starym miejscu i dojeżdża do nowego.
    val shift = remember { Animatable(0f) }
    val shown = remember { longArrayOf(news.now.toEpochSecond() / 60L) }
    LaunchedEffect(news.now) {
        val minute = news.now.toEpochSecond() / 60L
        val moved = minute - shown[0]
        shown[0] = minute
        if (moved in 1..5) {
            shift.snapTo(-moved.toFloat())
            shift.animateTo(0f, tween(900, easing = FastOutSlowInEasing))
        } else shift.snapTo(0f)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val isLow = maxHeight < with(density) { 72.sp.toDp() } + 84.dp
        val digits = if (isLow) 32.sp else 44.sp
        val lensTall = with(density) { digits.toDp() } * 1.18f + if (isLow) 10.dp else 16.dp
        val lensWide = with(density) { digits.toDp() } * 2.62f + 40.dp
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = rememberOnSubject(front)) {
                Text(news.date("EEEE, d MMMM"), style = clockInk(TOP), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                news.sky?.let { Text(it, style = clockInk(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) }
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f).fillMaxWidth()) {
                TapeScale(news.minute, marks, { shift.value }, lensWide, lensTall, rememberOnSubject(front))
                TapeLens(news, { shift.value }, digits, Modifier.size(lensWide, lensTall))
            }
            if (!isLow && next != null) Text(
                text = "${next.title} • ${if (next.away <= 0) str(R.string.until_time, clockText(news.minute + next.endsIn)) else str(R.string.in_time, lengthText(next.away))}",
                style = clockInk(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = rememberOnSubject(front).fillMaxWidth()
            )
        }
    }
}

@Composable
private fun tapeColor(kind: TapeKind): Color = when (kind) {
    TapeKind.EVENT -> LiquidColors.Accent
    TapeKind.ALARM -> LiquidColors.Ink
    else -> LiquidColors.adapt(Color(0xFFFFC27A), LiquidColors.LightWarning)
}

@Composable
private fun TapeScale(minute: Int, marks: List<TapeMark>, shift: () -> Float, lensWide: androidx.compose.ui.unit.Dp, lensTall: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val ink = LiquidColors.Ink
    val hourStyle = clockInk(14.sp, FontWeight.Medium, 0.92f)
    val markStyle = clockInk(12.sp, FontWeight.SemiBold)
    val colors = TapeKind.entries.associateWith { tapeColor(it) }
    val near = marks.filter { abs(it.away) <= ClockTape.REACH + 5 }
    val hole = remember { Path() }
    val spoken = near.filter { it.away >= 0 }.joinToString { "${it.title} ${clockText(minute + it.away)}" }
    Canvas(modifier.fillMaxSize().semantics { contentDescription = spoken }) {
        val middle = size.width / 2f
        val line = size.height / 2f
        val step = middle / ClockTape.REACH
        val late = shift()
        val half = lensTall.toPx() / 2f
        fun x(away: Float) = middle + (away - late) * step
        fun seen(at: Float) = ((1f - abs(at - middle) / middle) * 3.2f).coerceIn(0f, 1f)
        // Sama przezroczystość napisu nie gasi jego cienia i przy bokach karty zostawały smugi.
        fun shadow(alpha: Float) = GlassStyle.labelShadow?.let { it.copy(color = it.color.copy(alpha = it.color.alpha * alpha)) }
        hole.rewind()
        val lens = Rect(middle - lensWide.toPx() / 2f, line - half, middle + lensWide.toPx() / 2f, line + half)
        hole.addRoundRect(RoundRect(lens, CornerRadius(half)))
        clipPath(hole, ClipOp.Difference) {
            for (away in -ClockTape.REACH - 10..ClockTape.REACH + 10) {
                val at = (minute + away).mod(DAY_MINUTES)
                if (at % 5 != 0) continue
                val isHour = at % 60 == 0
                val tall = (if (isHour) 15.dp else if (at % 15 == 0) 10.dp else 5.5.dp).toPx()
                drawLine(ink, Offset(x(away.toFloat()), line - tall), Offset(x(away.toFloat()), line + tall), (if (isHour) 2.2.dp else 1.4.dp).toPx(), StrokeCap.Round, alpha = (if (isHour) 0.95f else if (at % 15 == 0) 0.62f else 0.36f) * seen(x(away.toFloat())))
            }
        }
        for (away in -ClockTape.REACH - 10..ClockTape.REACH + 10) {
            val at = (minute + away).mod(DAY_MINUTES)
            if (at % 60 != 0) continue
            val label = measurer.measure(clockText(at), hourStyle, maxLines = 1, softWrap = false)
            drawText(label, topLeft = Offset(x(away.toFloat()) - label.size.width / 2f, line + half + 3.dp.toPx()), alpha = seen(x(away.toFloat())), shadow = shadow(seen(x(away.toFloat()))))
        }
        // Wydarzenia mają pierwszeństwo, a napis, na który nie ma miejsca, zostaje samą kropką.
        val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
        for (mark in near.sortedBy { it.kind.ordinal }) {
            val at = x(mark.away.toFloat())
            val alpha = seen(at)
            if (alpha <= 0f) continue
            val color = colors.getValue(mark.kind)
            val dot = line - half - 7.dp.toPx()
            clipPath(hole, ClipOp.Difference) { drawLine(color, Offset(at, dot), Offset(at, line), 1.5.dp.toPx(), alpha = alpha) }
            drawCircle(color, 4.dp.toPx(), Offset(at, dot), alpha = alpha)
            val name = measurer.measure(mark.title, markStyle, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = 120.dp.roundToPx()))
            val left = (at - name.size.width / 2f).coerceIn(0f, (size.width - name.size.width).coerceAtLeast(0f))
            val room = left..left + name.size.width + 8.dp.toPx()
            val top = dot - 6.dp.toPx() - name.size.height
            if (top < -4.dp.toPx() || taken.any { it.start <= room.endInclusive && room.start <= it.endInclusive }) continue
            taken += room
            drawText(name, topLeft = Offset(left, top), alpha = alpha, shadow = shadow(alpha))
        }
    }
}

@Composable
private fun TapeLens(news: ClockNews, shift: () -> Float, digits: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    val ink = LiquidColors.Ink
    val needle = LiquidColors.Danger
    val point = remember { Path() }
    // W stosie lupa znika razem z odjeżdżającą kartą, zamiast świecić przez następną.
    val seen = LocalLightStrength.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .wallpaperRim(100.dp, layer = 1, water = true, strength = seen)
            .clip(CircleShape)
            .background(LiquidColors.ink(alpha = if (ActiveTheme.isFlat) 0.12f else 0.10f))
            .border(1.3.dp, LiquidColors.inkLine(alpha = 0.75f), CircleShape)
    ) {
        // W lupie minuty są większe i dalej od siebie.
        Canvas(Modifier.fillMaxSize()) {
            val gap = size.width / 26f
            for (i in -14..14) {
                val at = size.width / 2f + (i - shift()) * gap
                val seen = ((1f - abs(at - size.width / 2f) / (size.width / 2f)) * 2.6f - 0.5f).coerceIn(0f, 1f)
                val tall = (if ((news.minute + i).mod(5) == 0) 9.dp else 5.dp).toPx()
                drawLine(ink, Offset(at, size.height), Offset(at, size.height - tall), 1.3.dp.toPx(), alpha = 0.55f * seen)
            }
            point.rewind()
            point.moveTo(size.width / 2f - 4.5.dp.toPx(), size.height)
            point.lineTo(size.width / 2f + 4.5.dp.toPx(), size.height)
            point.lineTo(size.width / 2f, size.height - 9.dp.toPx())
            point.close()
            drawPath(point, needle)
        }
        RollingTime(news.time, clockInk(digits), Modifier.padding(bottom = 4.dp))
    }
}

/** Zmienia się tylko ta cyfra, która jest inna, i przetacza się jak w liczniku. */
@Composable
internal fun RollingTime(time: String, style: TextStyle, modifier: Modifier) {
    Row(modifier.clipToBounds().semantics(mergeDescendants = true) {}) {
        time.forEachIndexed { i, digit ->
            key(time.length - i) {
                AnimatedContent(
                    targetState = digit,
                    transitionSpec = {
                        (slideInVertically(tween(520, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(300))) togetherWith
                            (slideOutVertically(tween(520, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(300)))
                    },
                    label = "clockDigit"
                ) { Text(it.toString(), style = style.copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** Wybór stylu z prawdziwymi podglądami. Ten sam w edycji widżetu i w Ustawieniach. */
@Composable
internal fun ClockFacePicker(chosen: ClockFace, isSouth: Boolean, hasCalendarAccess: Boolean, onChoose: (ClockFace) -> Unit, modifier: Modifier = Modifier) {
    val news = rememberClockNews(hasCalendarAccess)
    val haptics = rememberLiquidHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        for (face in ClockFace.entries) {
            val isChosen = face == chosen
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(LiquidColors.ink(alpha = if (isChosen) 0.20f else 0.08f))
                    .border(if (isChosen) 1.6.dp else 0.8.dp, if (isChosen) LiquidColors.Accent else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(20.dp))
                    .clickable(role = Role.RadioButton) { if (!isChosen) { haptics.tick(); onChoose(face) } }
                    .semantics { selected = isChosen }
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                val density = LocalDensity.current
                val sky = if (face == ClockFace.SKY) Modifier.clip(RoundedCornerShape(14.dp)).clockSky(news, isSouth).padding(horizontal = 10.dp, vertical = 7.dp) else Modifier
                Box(Modifier.fillMaxWidth().height(if (face == ClockFace.SKY) 124.dp else 112.dp).then(sky)) {
                    CompositionLocalProvider(LocalDensity provides Density(density.density * PREVIEW, density.fontScale), LocalWallpaperRims provides null) {
                        when (face) {
                            ClockFace.PLAIN -> ClockWideWidget(depthFront = null, liveDataMap = emptyMap(), isEditMode = true, onLongClick = {})
                            ClockFace.TAPE -> TapeClock(news)
                            ClockFace.WORDS -> WordsClock(news)
                            ClockFace.SKY -> SkyClock(news)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(face.label, color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(face.about, color = LiquidColors.ink(alpha = 0.72f), fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    if (isChosen) LiquidIcon(LiquidIconKind.CHECK, size = 18.dp, tint = LiquidColors.Accent, strokeWidthDp = 2.4.dp, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

private const val PREVIEW = 0.68f
