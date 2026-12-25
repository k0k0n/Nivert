package app.nivert.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Otwarty kalendarz: miesiące w bok, pod nimi wydarzenia dotkniętego dnia.

private const val MONTHS_EACH_WAY = 240

/** Miesiące obok siebie policzone od [today]. Środkowa strona to bieżący. */
internal fun monthOn(page: Int, today: YearMonth): YearMonth = today.plusMonths((page - MONTHS_EACH_WAY).toLong())

@Composable
internal fun ColumnScope.CalendarCard(hasAccess: Boolean, isGrown: Boolean, onAskAccess: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberLiquidHaptics()
    val today by TodayDateHub.currentDate.collectAsState()
    val start = remember { YearMonth.from(today) }
    val weekStart = remember { Region.firstDay(Region.locale(context)) }
    val pager = rememberPagerState(MONTHS_EACH_WAY) { MONTHS_EACH_WAY * 2 + 1 }
    val month = monthOn(pager.currentPage, start)
    var day by remember { mutableStateOf(today) }
    var events by remember { mutableStateOf<Map<LocalDate, List<CalendarEntry>>>(emptyMap()) }

    // Po powrocie z aplikacji kalendarza czytamy jeszcze raz, bo mogło tam przybyć wydarzenie.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visit++
        onPauseOrDispose {}
    }
    LaunchedEffect(visit, hasAccess, pager.settledPage) {
        if (visit == 0) return@LaunchedEffect
        val around = monthOn(pager.settledPage, start)
        val from = around.minusMonths(1).atDay(1)
        val to = around.plusMonths(1).atEndOfMonth()
        val read = CalendarHub.between(context, from, to)
        events = events.filterKeys { it !in from..to } + read
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            val shown = monthOn(page, start)
            if (YearMonth.from(day) != shown) day = if (shown == YearMonth.from(today)) today else shown.atDay(1)
        }
    }
    fun goTo(page: Int) {
        scope.launch { if (kotlin.math.abs(page - pager.currentPage) > 2) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = tween(320)) }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = month.atDay(1).format(DateTimeFormatter.ofPattern(AppText.datePattern("LLLL yyyy"), AppText.locale)).replaceFirstChar { it.uppercase() },
            color = LiquidColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        MonthArrow("‹", str(R.string.previous_month)) { goTo(pager.currentPage - 1) }
        MonthArrow("›", str(R.string.next_month)) { goTo(pager.currentPage + 1) }
        CloseCircle(onClose)
    }
    Spacer(Modifier.height(12.dp))
    MonthNames(weekStart)
    Spacer(Modifier.height(4.dp))
    HorizontalPager(
        state = pager,
        // Sąsiednie miesiące powstają dopiero wtedy, gdy karta już stoi, żeby nie opóźniały jej ruchu.
        beyondViewportPageCount = if (isGrown) 1 else 0,
        key = { it },
        modifier = Modifier.fillMaxWidth().height(DAY_TALL * 6)
    ) { page ->
        MonthDays(monthOn(page, start), weekStart, today, day, events, Modifier.fillMaxSize()) {
            haptics.segment()
            day = it
        }
    }
    Spacer(Modifier.height(6.dp))
    // Miejsce na dwa wydarzenia czeka zawsze, żeby siatka nie skakała przy wybieraniu dni.
    Box(Modifier.fillMaxWidth().heightIn(min = 128.dp)) {
        AnimatedContent(
            targetState = day to events[day].orEmpty(),
            transitionSpec = { fadeIn(tween(150, delayMillis = 60)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) { _, _ -> tween(200) } },
            modifier = Modifier.fillMaxWidth(),
            label = "calendarDay"
        ) { (shown, list) ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = shown.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMMM"), AppText.locale)).replaceFirstChar { it.uppercase() },
                    color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 72.dp)
                )
                when {
                    !hasAccess -> Text(
                        text = str(R.string.tap_to_connect_your_calendar),
                        color = LiquidColors.Ink, fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.ink(alpha = 0.10f))
                            .clickable(role = Role.Button, onClick = onAskAccess)
                            .padding(horizontal = 14.dp, vertical = 13.dp)
                    )
                    list.isEmpty() -> Text(str(R.string.nothing_planned), color = LiquidColors.ink(alpha = 0.72f), fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                    else -> for (event in list) EventRow(event, shown) { CalendarHub.openEvent(context, event) }
                }
            }
        }
        val isAway = day != today || month != YearMonth.from(today)
        val back by animateFloatAsState(if (isAway) 1f else 0f, tween(160), label = "backToToday")
        Text(
            text = str(R.string.today),
            color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = (-7).dp)
                .alpha(back)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.13f))
                .clickable(enabled = isAway, role = Role.Button) {
                    haptics.tap()
                    day = today
                    goTo(MONTHS_EACH_WAY + (YearMonth.from(today).let { (it.year - start.year) * 12 + it.monthValue - start.monthValue }))
                }
                .padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardButton(str(R.string.add_event)) { CalendarHub.addEvent(context, day) }
        CardButton(str(R.string.open_calendar)) { CalendarHub.openDay(context, day) }
    }
}

private val DAY_TALL = 40.dp

@Composable
internal fun MonthNames(weekStart: DayOfWeek, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        for (name in MonthGrid.names(weekStart)) Text(
            name, color = LiquidColors.ink(alpha = 0.66f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun MonthArrow(sign: String, spoken: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(LiquidColors.ink(alpha = 0.13f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken }
    ) { Text(sign, color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.offset(y = (-1).dp)) }
}

/** Dni przed [from] są przygaszone i nie da się ich wybrać. */
@Composable
internal fun MonthDays(
    month: YearMonth,
    weekStart: DayOfWeek,
    today: LocalDate,
    chosen: LocalDate?,
    events: Map<LocalDate, List<CalendarEntry>>,
    modifier: Modifier,
    tall: Dp = DAY_TALL,
    from: LocalDate? = null,
    onDay: (LocalDate) -> Unit
) {
    val offset = MonthGrid.offset(month, weekStart)
    val spoken = remember { DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMMM"), AppText.locale) }
    Column(modifier) {
        for (row in 0 until (offset + month.lengthOfMonth() + 6) / 7) Row(Modifier.fillMaxWidth().height(tall)) {
            for (column in 0 until 7) {
                val number = row * 7 + column - offset + 1
                if (number !in 1..month.lengthOfMonth()) {
                    Spacer(Modifier.weight(1f))
                    continue
                }
                val day = month.atDay(number)
                val isChosen = day == chosen
                val isOpen = from == null || day >= from
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = null, enabled = isOpen, role = Role.Button) { onDay(day) }
                        .semantics {
                            contentDescription = day.format(spoken)
                            selected = isChosen
                        }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .background(if (isChosen) LiquidColors.Accent else if (day == today) LiquidColors.ink(alpha = 0.18f) else Color.Transparent, CircleShape)
                    ) {
                        Text(
                            text = number.toString(),
                            color = if (isChosen) LiquidColors.OnAccent else LiquidColors.ink(alpha = if (isOpen) 1f else 0.34f),
                            fontSize = 14.sp,
                            fontWeight = if (isChosen || day == today) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 2.dp)) {
                        for (color in events[day].orEmpty().map { it.color }.distinct().take(3)) Box(Modifier.size(5.dp).background(seenOnCard(color), CircleShape))
                    }
                }
            }
        }
    }
}

/** Kolor z kalendarza bywa za ciemny na ciemnym szkle albo za jasny na jasnym. */
private fun seenOnCard(argb: Int): Color {
    val color = Color(argb).copy(alpha = 1f)
    return when {
        ActiveTheme.isLight && color.luminance() > 0.45f -> lerp(color, Color.Black, 0.35f)
        !ActiveTheme.isLight && color.luminance() < 0.18f -> lerp(color, Color.White, 0.45f)
        else -> color
    }
}

@Composable
private fun EventRow(event: CalendarEntry, day: LocalDate, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Box(Modifier.size(width = 4.dp, height = 30.dp).background(seenOnCard(event.color), CircleShape))
        Column(Modifier.weight(1f)) {
            Text(event.title, color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = listOf(CalendarDays.hours(event, day, ZoneId.systemDefault()), event.place).filter { it.isNotEmpty() }.joinToString(" • "),
                color = LiquidColors.ink(alpha = 0.76f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}
