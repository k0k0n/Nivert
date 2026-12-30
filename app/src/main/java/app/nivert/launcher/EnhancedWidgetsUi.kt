package app.nivert.launcher

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AtAGlanceSlimWidget(
    weather: WeatherData?,
    events: List<CalendarEventItem>,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onRefreshWeather: () -> Unit,
    onOpenCard: (CardKind) -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(isLiveActive, owner) {
        if (isLiveActive) owner.whileOnTop {
            while (true) {
                today = LocalDate.now()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }
    val dateLabel = remember(today) {
        val pl = AppText.locale
        today.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMM"), pl))
            .replaceFirstChar { it.uppercase() }
    }
    val nextEvent = events.firstOrNull()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (nextEvent != null || weather != null) onOpenCard(CardKind.CALENDAR)
                            else onRefreshWeather()
                        },
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = dateLabel,
                style = TextStyle(
                    color = LiquidColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    shadow = GlassStyle.labelShadow
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            MarqueeText(
                text = when {
                    nextEvent != null -> "${nextEvent.timeLabel} • ${nextEvent.title}"
                    weather != null -> "${weather.cityName} • ${WeatherHub.weatherInfo(weather.weatherCode).second}"
                    else -> str(R.string.tap_to_refresh_the_weather)
                },
                style = TextStyle(
                    color = LiquidColors.ink(alpha = 0.80f),
                    fontSize = 11.5.sp,
                    shadow = GlassStyle.labelShadow
                )
            )
        }
        if (weather != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LiquidColors.ink(alpha = 0.14f))
                    .border(0.75.dp, LiquidColors.inkLine(alpha = 0.30f), RoundedCornerShape(50))
                    .clickable(enabled = !isEditMode) {
                        onOpenCard(CardKind.WEATHER)
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                LiquidWeatherVectorIcon(weatherCode = weather.weatherCode, size = 18.dp, tint = LiquidColors.Ink, animated = isLiveActive)
                Text(
                    text = Degrees.text(weather.tempC),
                    color = LiquidColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WeatherLargeWidget(
    weather: WeatherData?,
    isLoading: Boolean,
    cityFallback: String,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    BoxWithConstraints { // Na niskiej karcie procenty przy godzinach wypchnęłyby ostatni dzień.
    val isLow = maxHeight < with(LocalDensity.current) { 110.sp.toDp() } + 150.dp
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onOpen() },
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        if (weather == null) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Text(
                    text = if (isLoading) str(R.string.loading_weather, cityFallback) else str(R.string.tap_to_refresh_the_weather),
                    color = LiquidColors.weatherInk(alpha = 0.78f),
                    fontSize = 13.sp,
                    modifier = if (isEditMode) Modifier else Modifier.silentClick(onRefresh)
                )
            }
        } else {
            val (_, desc) = WeatherHub.weatherInfo(weather.weatherCode)

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = weather.cityName,
                        style = WidgetTitleStyle.copy(color = LiquidColors.weatherInk(alpha = 0.84f))
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = Degrees.text(weather.tempC),
                            style = TextStyle(
                                color = LiquidColors.WeatherInk,
                                fontSize = 40.sp,
                                fontWeight = FontWeight.ExtraLight,
                                shadow = GlassStyle.labelShadow
                            )
                        )
                        Column(modifier = Modifier.padding(bottom = 6.dp)) {
                            Text(text = desc, color = LiquidColors.weatherInk(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(text = "↑${Degrees.text(weather.maxC)}  ↓${Degrees.text(weather.minC)}", color = LiquidColors.weatherInk(alpha = 0.68f), fontSize = 11.sp)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    LiquidWeatherVectorIcon(weatherCode = weather.weatherCode, size = 34.dp, tint = LiquidColors.WeatherInk, animated = isLiveActive)
                    if (!isEditMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .silentClick(onRefresh)
                        ) {
                            LiquidIcon(LiquidIconKind.REFRESH, size = 11.dp, tint = LiquidColors.weatherInk(alpha = 0.68f))
                            Text(str(R.string.refresh), color = LiquidColors.weatherInk(alpha = 0.68f), fontSize = 10.sp)
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LiquidColors.weatherInk(alpha = 0.09f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                IconFact(LiquidIconKind.WIND, "${Degrees.wind(weather.windKmh)}", LiquidColors.weatherInk(alpha = 0.90f), 11.sp)
                IconFact(LiquidIconKind.DROP, "${weather.humidity}%", LiquidColors.weatherInk(alpha = 0.90f), 11.sp)
                if (weather.sunrise.isNotBlank()) {
                    IconFact(LiquidIconKind.SUNRISE, "${weather.sunrise}", LiquidColors.weatherInk(alpha = 0.90f), 11.sp)
                }
                if (weather.sunset.isNotBlank()) {
                    IconFact(LiquidIconKind.SUNSET, "${weather.sunset}", LiquidColors.weatherInk(alpha = 0.90f), 11.sp)
                }
            }

            val curvePts = weather.hourly.take(6)
            val rainy = !isLow && curvePts.any { it.rainChance >= RAIN_WORTH_SAYING }
            if (curvePts.size >= 2) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(42.dp)) {
                        val minT = curvePts.minOf { it.tempC }.toFloat()
                        val maxT = curvePts.maxOf { it.tempC }.toFloat()
                        val span = (maxT - minT).coerceAtLeast(3f)
                        val padX = 14.dp.toPx()
                        val padY = 8.dp.toPx()
                        val usableW = (size.width - padX * 2).coerceAtLeast(1f)
                        val usableH = (size.height - padY * 2).coerceAtLeast(1f)
                        val stepX = usableW / (curvePts.size - 1)

                        val points = curvePts.mapIndexed { idx, h ->
                            val x = padX + idx * stepX
                            val norm = (h.tempC.toFloat() - minT) / span
                            val y = size.height - padY - norm * usableH
                            Offset(x, y)
                        }
                        val path = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 0 until points.lastIndex) {
                                val p0 = points[i]
                                val p1 = points[i + 1]
                                val midX = (p0.x + p1.x) / 2f
                                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                            }
                        }
                        drawPath(
                            path = path,
                            brush = Brush.horizontalGradient(if (ActiveTheme.isLight && ActiveTheme.classic == null) {
                                    listOf(LiquidColors.Accent, LiquidColors.Warning)
                                } else {
                                    listOf(Color(0xFF8BE2FF), Color(0xFFFFD88A))
                                }),
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                        )
                        points.forEach { pt ->
                            drawCircle(LiquidColors.WeatherInk, radius = 3.dp.toPx(), center = pt)
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                    ) {
                        curvePts.forEach { h ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(Degrees.text(h.tempC), color = LiquidColors.WeatherInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                if (rainy) RainPercent(h.rainChance, 9.sp)
                                Text(if (':' in h.hourLabel) h.hourLabel.take(2) + "h" else h.hourLabel, color = LiquidColors.weatherInk(alpha = 0.58f), fontSize = 9.sp)
                            }
                        }
                    }
                }
            }

            if (weather.daily.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                    weather.daily.take(5).forEach { day ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = day.dayLabel,
                                color = LiquidColors.weatherInk(alpha = 0.90f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.width(44.dp)
                            )
                            // Procent stoi obok ikony, a miejsce po lewej trzyma ją na środku.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(36.dp))
                                LiquidWeatherVectorIcon(weatherCode = day.weatherCode, size = 16.dp, tint = LiquidColors.WeatherInk, animated = false)
                                Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.width(36.dp)) {
                                    if (day.rainChance >= RAIN_WORTH_SAYING) RainPercent(day.rainChance, 10.5.sp)
                                }
                            }
                            Text(
                                text = "${Degrees.text(day.minC)} / ${Degrees.text(day.maxC)}",
                                color = LiquidColors.WeatherInk,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(66.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalendarMonthLargeWidget(
    events: List<CalendarEventItem>,
    hasCalendarAccess: Boolean,
    isEditMode: Boolean,
    onRequestPermission: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val today by TodayDateHub.currentDate.collectAsState()
    val ym = remember(today) { YearMonth.from(today) }
    val plLocale = remember { AppText.locale }
    val monthTitle = remember(today) {
        today.format(DateTimeFormatter.ofPattern(AppText.datePattern("LLLL yyyy"), plLocale))
            .replaceFirstChar { it.uppercase() }
    }
    val weekStart = remember { Region.firstDay(Region.locale(context)) }
    val firstDowOffset = MonthGrid.offset(ym, weekStart)
    val daysInMonth = ym.lengthOfMonth()
    val eventDays by CalendarHub.eventDays.collectAsState()

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (hasCalendarAccess) onOpen()
                            else onRequestPermission()
                        },
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = monthTitle,
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (hasCalendarAccess) str(R.string.upcoming, events.size) else str(R.string.enable_calendar),
                color = LiquidColors.AccentLight,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Dni tygodnia trzymają się liczb, gdy ktoś rozciągnie kartę w górę.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MonthGrid.names(weekStart).forEach { wd ->
                    Text(
                        text = wd,
                        color = LiquidColors.ink(alpha = 0.78f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val totalCells = ((firstDowOffset + daysInMonth + 6) / 7) * 7
            val rowsCount = (totalCells / 7).coerceIn(4, 6)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                for (r in 0 until rowsCount) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until 7) {
                            val dayNum = r * 7 + c - firstDowOffset + 1
                            val inMonth = dayNum in 1..daysInMonth
                            val isToday = inMonth && dayNum == today.dayOfMonth
                            val hasEv = inMonth && ym.atDay(dayNum) in eventDays
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isToday) LiquidColors.Accent else Color.Transparent)
                                ) {
                                    if (inMonth) {
                                        Text(
                                            text = dayNum.toString(),
                                            color = if (isToday) LiquidColors.OnAccent else LiquidColors.ink(alpha = 0.90f),
                                            fontSize = 10.5.sp,
                                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(3.5.dp)
                                        .clip(CircleShape)
                                        .background(if (hasEv) Color(0xFFFFB86B) else Color.Transparent)
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LiquidColors.ink(alpha = 0.08f))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            if (events.isEmpty()) {
                Text(
                    text = if (hasCalendarAccess) str(R.string.no_upcoming_events) else str(R.string.tap_to_connect_your_calendar),
                    color = LiquidColors.ink(alpha = 0.65f),
                    fontSize = 10.5.sp,
                    maxLines = 1
                )
            } else {
                events.take(2).forEach { ev ->
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MarqueeText(
                            text = "• ${ev.title}",
                            color = LiquidColors.Ink,
                            fontSize = 10.5.sp,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        Text(
                            text = ev.timeLabel,
                            color = LiquidColors.ink(alpha = 0.68f),
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TimerWideWidget(
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val timer by TimerHub.state.collectAsState()

    val displaySec = if (timer.mode == TimerMode.STOPWATCH) timer.elapsedSeconds else timer.remainingSeconds
    val timeFormatted = TimerHub.clock(displaySec)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(if (isEditMode) Modifier else Modifier.silentClick { TimerHub.toggleStartPause(context) })
        ) {
            FittingDigits(timeFormatted, most = 54.sp, weight = FontWeight.Light)
            // Start i pauza są na przycisku obok, więc tutaj stoi tylko to, czego tam nie widać.
            val label = when {
                timer.isFinished -> str(R.string.done_2)
                timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> str(R.string.break_title)
                timer.mode == TimerMode.POMODORO -> str(R.string.work, timer.pomodoroSessions + 1)
                else -> null
            }
            if (label != null) Text(text = label, color = LiquidColors.ink(alpha = 0.85f), fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
        }

        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.weight(1f).fillMaxHeight()
        ) {
            if (ActiveTheme.isFlat) {
                TimerModeChips(current = timer.mode, isEditMode = isEditMode, drop = null)
            } else {
                GlassDropGroup(
                    count = TimerMode.entries.size,
                    selected = timer.mode.ordinal,
                    onSelect = { TimerHub.setMode(context, TimerMode.entries[it]) },
                    style = DropStyle(
                        fill = LiquidColors.ink(alpha = 0.24f),
                        rim = LiquidColors.inkLine(alpha = 0.85f),
                        corner = 10.dp
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isEditMode
                ) {
                    TimerModeChips(current = timer.mode, isEditMode = isEditMode, drop = this)
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LiquidColors.ink(alpha = if (timer.isRunning) 0.28f else 0.18f))
                    .border(0.9.dp, LiquidColors.inkLine(alpha = 0.62f), RoundedCornerShape(14.dp))
                    .clickable(enabled = !isEditMode) { TimerHub.toggleStartPause(context) }
                    .padding(vertical = 7.dp)
            ) {
                TimerSwitch(timer.isRunning, size = 12.5.sp)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when (timer.mode) {
                    TimerMode.TIMER -> {
                        TimerWideChip("−1m", !isEditMode, Modifier.weight(1f)) { TimerHub.addSeconds(context, -60) }
                        TimerWideChip("+1m", !isEditMode, Modifier.weight(1f)) { TimerHub.addSeconds(context, 60) }
                        TimerWideChip("+5m", !isEditMode, Modifier.weight(1f)) { TimerHub.addSeconds(context, 300) }
                        TimerWideChip("", !isEditMode, Modifier.weight(0.75f), LiquidIconKind.REFRESH) { TimerHub.reset(context) }
                    }
                    TimerMode.STOPWATCH -> {
                        TimerWideChip(str(R.string.reset_stopwatch), !isEditMode, Modifier.weight(1f)) { TimerHub.reset(context) }
                    }
                    TimerMode.POMODORO -> {
                        TimerWideChip(
                            if (timer.pomodoroIsBreak) str(R.string.work_25m) else str(R.string.break_5m),
                            !isEditMode,
                            Modifier.weight(1.3f)
                        ) { TimerHub.togglePomodoroPhase(context) }
                        TimerWideChip("", !isEditMode, Modifier.weight(0.6f), LiquidIconKind.REFRESH) { TimerHub.reset(context) }
                    }
                }
            }
        }
    }
}

/** Znak i słowo dla startu albo pauzy. Znaki z czcionki telefon zamieniał na kolorowe emoji. */
@Composable
internal fun TimerSwitch(isRunning: Boolean, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LiquidIcon(if (isRunning) LiquidIconKind.PAUSE else LiquidIconKind.PLAY, size = 11.dp, tint = LiquidColors.Ink)
        Text(
            text = if (isRunning) str(R.string.pause_2) else str(R.string.start_2),
            color = LiquidColors.Ink,
            fontSize = size,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TimerWideChip(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    icon: LiquidIconKind? = null,
    onClick: () -> Unit
) {
    val spoken = if (icon == null) label else str(R.string.reset_timer)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .semantics { contentDescription = spoken }
            .clip(RoundedCornerShape(10.dp))
            .background(LiquidColors.ink(alpha = 0.13f))
            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.32f), RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 5.dp, horizontal = 4.dp)
    ) {
        Text(
            text = label,
            color = LiquidColors.Ink,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (icon != null) LiquidIcon(icon, size = 13.dp, tint = LiquidColors.Ink)
    }
}

/** Minutnik, stoper i pomodoro. Z [drop] zaznaczenie rysuje kropla, bez niego same przyciski. */
@Composable
private fun TimerModeChips(current: TimerMode, isEditMode: Boolean, drop: GlassDropScope?) {
    val context = LocalContext.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        TimerMode.entries.forEachIndexed { index, mode ->
            val sel = drop == null && current == mode
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(mode.label.length + 3f) // Po równo ucinałoby „Minutnik” i „Stopwatch”.
                    .then(if (drop != null) with(drop) { Modifier.dropItem(index) } else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) LiquidColors.ink(alpha = 0.24f) else LiquidColors.ink(alpha = 0.08f))
                    .border(
                        width = if (sel) 1.dp else 0.6.dp,
                        color = if (sel) LiquidColors.inkLine(alpha = 0.75f) else LiquidColors.inkLine(alpha = 0.22f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable(enabled = !isEditMode) { TimerHub.setMode(context, mode) }
                    .padding(vertical = 5.dp)
            ) {
                Text(
                    text = mode.label,
                    color = LiquidColors.Ink,
                    fontSize = 9.5.sp,
                    fontWeight = if (drop != null) FontWeight.Medium else if (sel) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
