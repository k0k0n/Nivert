package app.nivert.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

// Termin zadania ustawiany w samej karcie: dzień, a zaraz pod nim godzina na dwóch kółkach.

internal const val MINUTE_STEP = 5
private const val MORNING = 9 * 60

internal object DueRules {
    /** Godzina na start: dzisiaj najbliższa pełna, a w inny dzień rano. */
    fun firstMinute(day: LocalDate, now: LocalDateTime): Int {
        if (day != now.toLocalDate()) return MORNING
        val passed = now.hour * 60 + now.minute
        val full = (now.hour + 1) * 60
        return if (full < DAY_MINUTES) full else ((passed / MINUTE_STEP + 1) * MINUTE_STEP).coerceAtMost(DAY_MINUTES - MINUTE_STEP)
    }

    /** Nowy dzień zostawia ustawioną godzinę, chyba że dzisiaj już minęła. Wyłączone przypomnienie zostaje wyłączone. */
    fun onDay(due: TaskDue?, day: LocalDate, now: LocalDateTime): TaskDue {
        if (due != null && due.minute == null) return TaskDue(day)
        val kept = TaskDue(day, due?.minute ?: firstMinute(day, now))
        return if (kept.isLate(now)) TaskDue(day, firstMinute(day, now)) else kept
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DueEditor(due: TaskDue?, now: LocalDateTime, canNotify: Boolean, onDue: (TaskDue?) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val today = now.toLocalDate()
    val quick = listOf(today to str(R.string.today), today.plusDays(1) to str(R.string.tomorrow), today.plusDays(7) to str(R.string.in_a_week))
    var showsMonth by remember { mutableStateOf(false) }
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(showsMonth, due != null) {
        delay(OPEN_MS + 30L)
        whole.bringIntoView()
    }
    fun pick(day: LocalDate) {
        focus.clearFocus()
        showsMonth = false
        onDue(DueRules.onDay(due, day, now))
    }

    Column(modifier.bringIntoViewRequester(whole)) {
        ChipRow {
            CardChip(str(R.string.no_deadline), due == null && !showsMonth) {
                showsMonth = false
                onDue(null)
            }
            for ((day, name) in quick) CardChip(name, due?.day == day && !showsMonth) { pick(day) }
            val other = due?.day?.takeIf { day -> quick.none { it.first == day } }
            CardChip(if (other == null) str(R.string.other_day) else TaskRules.words(TaskDue(other), today), other != null || showsMonth) {
                focus.clearFocus()
                showsMonth = !showsMonth
            }
        }
        // Miesiąc i godzina zajmują to samo miejsce, więc nic nie leży na niczym i karta nie robi się za wysoka.
        AnimatedContent(
            targetState = if (showsMonth) Part.MONTH else if (due != null) Part.TIME else Part.NONE,
            transitionSpec = { fadeIn(tween(170, delayMillis = 80)) togetherWith fadeOut(tween(80)) using SizeTransform { _, _ -> tween(OPEN_MS) } },
            modifier = Modifier.fillMaxWidth(),
            label = "duePart"
        ) { part ->
            when (part) {
                Part.NONE -> Spacer(Modifier.fillMaxWidth())
                Part.MONTH -> MonthPick(due?.day ?: today, chosen = due?.day, today = today, onDay = ::pick, modifier = Modifier.padding(top = 12.dp))
                Part.TIME -> {
                    val set = due ?: remember { TaskDue(today) }
                    TimePick(set, now, onDue, Modifier.padding(top = 12.dp))
                }
            }
        }
        val isBlocked = due?.minute != null && !canNotify && !showsMonth
        AnimatedVisibility(isBlocked, enter = expandVertically(tween(200)) + fadeIn(tween(160)), exit = shrinkVertically(tween(180)) + fadeOut(tween(100))) {
            Text(
                text = str(R.string.reminder_blocked),
                color = LiquidColors.Ink, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiquidColors.Danger.copy(alpha = 0.24f))
                    .clickable(role = Role.Button) { SystemActions.openNotificationSettings(context) }
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            )
        }
    }
}

private enum class Part { NONE, MONTH, TIME }

private const val OPEN_MS = 220

@Composable
private fun MonthPick(start: LocalDate, chosen: LocalDate?, today: LocalDate, onDay: (LocalDate) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val weekStart = remember { Region.firstDay(Region.locale(context)) }
    var month by remember { mutableStateOf(YearMonth.from(maxOf(start, today))) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = month.atDay(1).format(DateTimeFormatter.ofPattern(AppText.datePattern("LLLL yyyy"), AppText.locale)).replaceFirstChar { it.uppercase() },
                color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f)
            )
            // Termin w przeszłości nie ma sensu, więc wstecz idzie się tylko do bieżącego miesiąca.
            Box(Modifier.graphicsLayer { alpha = if (month > YearMonth.from(today)) 1f else 0.35f }) {
                MonthArrow("‹", str(R.string.previous_month)) { if (month > YearMonth.from(today)) month = month.minusMonths(1) }
            }
            MonthArrow("›", str(R.string.next_month)) { month = month.plusMonths(1) }
        }
        MonthNames(weekStart, Modifier.padding(top = 9.dp, bottom = 2.dp))
        // Zawsze sześć tygodni wysokości, żeby karta nie skakała przy zmianie miesiąca.
        AnimatedContent(month, transitionSpec = { fadeIn(tween(140, delayMillis = 50)) togetherWith fadeOut(tween(70)) }, label = "dueMonth") { shown ->
            MonthDays(shown, weekStart, today, chosen, emptyMap(), Modifier.fillMaxWidth().height(PICK_DAY * 6), PICK_DAY, from = today, onDay = onDay)
        }
    }
}

private val PICK_DAY = 36.dp

/** Godzina i minuty od razu do ustawienia. Ruszenie kółkiem samo włącza przypomnienie. */
@Composable
private fun TimePick(due: TaskDue, now: LocalDateTime, onDue: (TaskDue?) -> Unit, modifier: Modifier) {
    val latest by rememberUpdatedState(due)
    var last by remember { mutableIntStateOf(due.minute ?: DueRules.firstMinute(due.day, now)) }
    if (due.minute != null) last = due.minute
    val isOn = due.minute != null
    val is24 = remember { AppText.timePattern() == "HH:mm" }
    val seen by animateFloatAsState(if (isOn) 1f else 0.45f, tween(160), label = "timeOn")
    fun set(minute: Int) = onDue(latest.copy(minute = minute))

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(str(R.string.remind_at), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            GlassSwitch(checked = isOn, onCheckedChange = { on ->
                onDue(if (on) DueRules.onDay(TaskDue(due.day, last), due.day, now) else due.copy(minute = null))
            })
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().graphicsLayer { alpha = seen }) {
            Box(Modifier.width(196.dp).height(WHEEL_ROW).background(LiquidColors.ink(alpha = 0.16f), RoundedCornerShape(12.dp)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Wheel(24, last / 60, str(R.string.hour_wheel), { if (is24) "%02d".format(it) else clockText(it * 60) }) { set(it * 60 + last % 60) }
                Text(":", color = LiquidColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(16.dp).offset(y = (-1).dp))
                Wheel(60 / MINUTE_STEP, last % 60 / MINUTE_STEP, str(R.string.minute_wheel), { "%02d".format(it * MINUTE_STEP) }) { set(last / 60 * 60 + it * MINUTE_STEP) }
            }
        }
        AnimatedVisibility(isOn && due.isLate(now), enter = expandVertically(tween(200)) + fadeIn(tween(160)), exit = shrinkVertically(tween(180)) + fadeOut(tween(100))) {
            Text(
                str(R.string.time_already_passed), color = LiquidColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
        }
    }
}

private val WHEEL_ROW = 38.dp
private const val WHEEL_TURNS = 400

/** Kółko bez końca. Środkowy wiersz jest wybrany, a dotknięcie sąsiedniego przewija do niego. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Wheel(count: Int, value: Int, name: String, label: (Int) -> String, onValue: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = rememberLiquidHaptics()
    // Pierwszy widoczny wiersz stoi nad wybranym.
    val list = rememberLazyListState(count * WHEEL_TURNS / 2 + value - 1)
    val middle by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { (it.offset + it.size / 2 - center).absoluteValue }?.index ?: (list.firstVisibleItemIndex + 1)
        }
    }
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValue)
    LaunchedEffect(list) { snapshotFlow { middle }.drop(1).collect { if (list.isScrollInProgress) haptics.tick() } }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.drop(1).collect { moves -> if (!moves && middle.mod(count) != current) change(middle.mod(count)) }
    }
    LaunchedEffect(value) {
        if (list.isScrollInProgress || middle.mod(count) == value) return@LaunchedEffect
        // Najkrótszą drogą, bo z 23 do 0 jest jeden krok, a nie dwadzieścia trzy.
        val step = (value - middle).mod(count).let { if (it > count / 2) it - count else it }
        list.animateScrollToItem(middle + step - 1)
    }
    LazyColumn(
        state = list,
        flingBehavior = rememberSnapFlingBehavior(list),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .height(WHEEL_ROW * 3)
            // Osobny element dla czytnika ekranu, bo cała karta zlewa się w jeden.
            .semantics(mergeDescendants = true) {}
            .clearAndSetSemantics {
                contentDescription = name
                stateDescription = label(value)
                customActions = listOf(
                    CustomAccessibilityAction(str(R.string.earlier)) { change((current - 1).mod(count)); true },
                    CustomAccessibilityAction(str(R.string.later)) { change((current + 1).mod(count)); true }
                )
            }
    ) {
        items(count * WHEEL_TURNS, key = { it }) { index ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(WHEEL_ROW)
                    .clickable(remember { MutableInteractionSource() }, indication = null) { scope.launch { list.animateScrollToItem(index - 1) } }
                    .graphicsLayer {
                        val info = list.layoutInfo
                        val row = info.visibleItemsInfo.find { it.index == index }
                        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                        val away = if (row == null) 1f else ((row.offset + row.size / 2f - center).absoluteValue / row.size).coerceIn(0f, 1.5f)
                        alpha = (1f - away * 0.58f).coerceIn(0f, 1f)
                        scaleX = 1f - away * 0.2f
                        scaleY = scaleX
                    }
            ) { Text(label(index.mod(count)), color = LiquidColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}
