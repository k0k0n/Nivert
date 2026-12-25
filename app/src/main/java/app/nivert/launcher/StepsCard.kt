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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import kotlin.math.abs

// Otwarte kroki: dzisiaj, ostatnie siedem dni i cel.

private const val GOAL_STEP = 500
private val GOALS = 1_000..50_000

@Composable
internal fun ColumnScope.StepsCard(goal: Int, onGoal: (Int) -> Unit, onAskAccess: () -> Unit, onClose: () -> Unit) {
    val steps by StepCounterHub.snapshot.collectAsStateWithLifecycle()
    val history by StepCounterHub.history.collectAsStateWithLifecycle()
    val today by TodayDateHub.currentDate.collectAsState()
    val context = LocalContext.current
    val region = remember { Region.locale(context) }
    val week = remember(history, today, steps.stepsToday) { StepHistory.week(history, today, steps.stepsToday) }
    var picked by remember { mutableStateOf<Int?>(null) }
    fun number(n: Int) = "%,d".format(region, n)

    val shown = week.days[picked ?: week.days.lastIndex]
    val name = if (shown.day == today) str(R.string.today)
    else shown.day.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEE, d MMM"), AppText.locale))

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "${str(R.string.steps_2)} · $name",
            color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        CloseCircle(onClose)
    }
    if (!steps.hasSensor || !steps.hasPermission) {
        Spacer(Modifier.height(12.dp))
        Text(str(if (steps.hasSensor) R.string.steps_need_access else R.string.no_step_sensor), color = LiquidColors.ink(alpha = 0.86f), fontSize = 14.sp, lineHeight = 19.sp)
        if (steps.hasSensor) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.allow_short), onClick = onAskAccess) }
        }
        return
    }

    val count = shown.steps
    Text(if (count == null) "–" else number(count), color = LiquidColors.Ink, fontSize = 60.sp, fontWeight = FontWeight.ExtraLight, maxLines = 1)
    Text(
        text = if (count == null) str(R.string.no_steps_from_that_day) else {
            val walked = StepCounterSnapshot(stepsToday = count)
            "${count * 100L / goal.coerceAtLeast(1)}% ${str(R.string.of_goal)} · ${Region.distance(walked.distanceKm, region, 1)} · ${walked.kcal} kcal"
        },
        color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
    Spacer(Modifier.height(14.dp))
    WeekChart(week, goal, goalLabel = number(goal)) { picked = it }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardFact(str(R.string.average_a_day), number(week.average))
        CardFact(str(R.string.n7_days_total), number(week.total))
        CardFact(str(R.string.distance), Region.distance(StepCounterSnapshot(stepsToday = week.total).distanceKm, region, 1))
        CardFact(str(R.string.goal_reached), "${week.reached(goal)}×")
    }
    if (week.days.any { it.steps == null }) {
        Spacer(Modifier.height(10.dp))
        Text(str(R.string.next_days_will_join), color = LiquidColors.ink(alpha = 0.72f), fontSize = 12.sp, lineHeight = 16.sp)
    }
    Spacer(Modifier.height(14.dp))
    GoalRow(goal, number(goal), onGoal)
}

@Composable
private fun GoalRow(goal: Int, label: String, onGoal: (Int) -> Unit) {
    val haptics = rememberLiquidHaptics()
    fun move(by: Int) {
        val next = (goal + by).coerceIn(GOALS)
        if (next == goal) return
        haptics.tick()
        onGoal(next)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .padding(start = 14.dp, end = 7.dp, top = 7.dp, bottom = 7.dp)
    ) {
        Text(str(R.string.daily_goal), color = LiquidColors.Ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
        StepButton("−", str(R.string.lower_goal)) { move(-GOAL_STEP) }
        Text(label, color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp))
        StepButton("+", str(R.string.raise_goal)) { move(GOAL_STEP) }
    }
}

@Composable
internal fun StepButton(sign: String, spoken: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(LiquidColors.ink(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken }
    ) { Text(sign, color = LiquidColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
}

/** Który z [count] słupków leży pod palcem. */
internal fun barUnder(x: Float, width: Float, count: Int): Int = (x / width.coerceAtLeast(1f) * count).toInt().coerceIn(0, count - 1)

/** Każdy dzień to szklana rurka. Przerywana linia to cel. */
@Composable
private fun WeekChart(week: StepWeek, goal: Int, goalLabel: String, onPick: (Int?) -> Unit) {
    val haptics = rememberLiquidHaptics()
    val latestPick by rememberUpdatedState(onPick)
    var finger by remember { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val ink = LiquidColors.Ink
    val faint = LiquidColors.ink(alpha = 0.70f)
    val tube = LiquidColors.ink(alpha = 0.10f)
    val fill = LiquidColors.Success
    val small = TextStyle(color = faint, fontSize = 11.sp)
    val strong = TextStyle(color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val glass = remember { Path() }
    val names = remember { MonthGrid.names(DayOfWeek.MONDAY) }
    val spoken = str(R.string.steps_week_chart, week.days.joinToString { "${names[it.day.dayOfWeek.value - 1]} ${it.steps ?: "–"}" })
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .semantics { contentDescription = spoken }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var moved = Offset.Zero
                    var sideways = false
                    fun show(x: Float) {
                        val now = barUnder(x, size.width - GOAL_ROOM.toPx(), 7)
                        if (now != finger) {
                            finger = now
                            latestPick(now)
                            haptics.tick()
                        }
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
                    latestPick(null)
                }
            }
    ) {
        val floor = size.height - 20.dp.toPx()
        val step = (size.width - GOAL_ROOM.toPx()) / 7f
        val wide = minOf(step * 0.62f, 28.dp.toPx())
        val round = CornerRadius(wide / 2f)
        val most = maxOf(goal * 1.12f, week.days.maxOf { it.steps ?: 0 } * 1.04f)
        val goalAt = floor - goal / most * floor
        week.days.forEachIndexed { i, d ->
            val left = step * i + (step - wide) / 2f
            val dim = finger != null && finger != i
            drawRoundRect(tube, Offset(left, 0f), Size(wide, floor), round)
            val tall = (d.steps ?: 0) / most * floor
            // Rurka przycina słupek, więc także niski ma prawdziwą wysokość.
            glass.rewind()
            glass.addRoundRect(RoundRect(left, 0f, left + wide, floor, round))
            clipPath(glass) {
                drawRect(fill, Offset(left, floor - tall), Size(wide, tall), alpha = if (dim) 0.35f else if ((d.steps ?: 0) >= goal) 1f else 0.62f)
            }
            val t = measurer.measure(names[d.day.dayOfWeek.value - 1], if (if (finger == null) i == 6 else i == finger) strong else small)
            drawText(t, topLeft = Offset(left + (wide - t.size.width) / 2f, floor + 4.dp.toPx()))
        }
        drawLine(faint, Offset(0f, goalAt), Offset(step * 7f, goalAt), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        val label = measurer.measure(goalLabel, small, maxLines = 1)
        drawText(label, topLeft = Offset(size.width - label.size.width, goalAt - label.size.height / 2f))
    }
}

/** Miejsce na liczbę przy linii celu, żeby nie wchodziła na słupki. */
private val GOAL_ROOM = 42.dp
