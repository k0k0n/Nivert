package app.nivert.launcher

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlinx.coroutines.delay

/** Co widać na osi i gdzie jest słońce: o tej porze, co teraz, albo tam, gdzie wskazał palec. */
@Stable
internal class DayArcState {
    var arc by mutableStateOf(DayArc(null))
    var sun by mutableStateOf<SunTimes?>(null)
    var events by mutableStateOf<List<ArcEvent>>(emptyList())
    var rain by mutableStateOf<List<Int>>(emptyList())
    var today: LocalDate by mutableStateOf(LocalDate.now())
    var now by mutableFloatStateOf(minuteNow())

    /** Miejsce słońca poza teraźniejszością. Wraca do null, gdy słońce wróci na swoje miejsce. */
    var away by mutableStateOf<Float?>(null)
    var goal by mutableStateOf<Float?>(null)
    var isHeld by mutableStateOf(false)
    var isLooking by mutableStateOf(false)
    var asked by mutableIntStateOf(0)

    /** O ile większe są napisy karty, gdy ktoś ją powiększył. Linia i słońce rosną razem z nimi. */
    var scale by mutableFloatStateOf(1f)

    val sunAt: Float get() = away ?: now

    fun lookAt(minute: Float) {
        goal = minute
        isLooking = true
        asked++
    }

    companion object {
        fun minuteNow(): Float = LocalTime.now().let { it.hour * 60f + it.minute }
    }
}

@Composable
internal fun rememberDayArcState(active: Boolean, scale: Float): DayArcState {
    val state = remember { DayArcState() }
    SideEffect { state.scale = scale }
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val events by CalendarHub.todayEvents.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    LaunchedEffect(owner, seen) {
        owner.whileSeen(seen) {
            while (true) {
                state.today = LocalDate.now()
                state.now = DayArcState.minuteNow()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }
    val today = state.today
    LaunchedEffect(weather, today) {
        val phone = ZonedDateTime.now().offset
        val w = weather
        state.arc = w?.dayArc(today, phone) ?: DayArc(null)
        state.sun = w?.sun?.let { SunTimes(it.rise - w.ahead(phone), it.set - w.ahead(phone)) }
        state.rain = if (w == null) emptyList() else DayPlan.rain { w.at(today, it * 60, phone)?.rainChance }
    }
    LaunchedEffect(events, today) { state.events = DayPlan.onArc(events, today, ZoneId.systemDefault()) }
    LaunchedEffect(state.asked, state.isHeld, active) {
        if (!active) {
            state.away = null
            state.isLooking = false
            return@LaunchedEffect
        }
        if (state.isHeld) return@LaunchedEffect
        state.goal?.let { goal ->
            animate(state.sunAt, goal, animationSpec = tween(GO_MS)) { at, _ -> state.away = at }
            state.goal = null
        }
        val from = state.away ?: return@LaunchedEffect
        delay(REST_MS)
        state.isLooking = false
        animate(0f, 1f, animationSpec = tween(BACK_MS)) { p, _ -> state.away = from + (state.now - from) * p }
        state.away = null
    }
    return state
}

private const val GO_MS = 450
private const val BACK_MS = 800
/** Tyle słońce zostaje w pokazanym miejscu, żeby po zabraniu palca dało się przeczytać napis. */
private const val REST_MS = 2_600L
private val GRAB = 30.dp
private const val CARD_PAD = 14f

/** Najwyżej taka część fal, bo to tylko ślad po słońcu na spokojnej wodzie. */
private const val STIR = 0.22f

private val NIGHT_BLUE = Color(0xFF3D4FC4)
private val SUN = Color(0xFFFFCB52)
private val MOON = Color(0xFFE3EBFF)

/** Linia i wydarzenia policzone raz dla rozmiaru karty. W czasie ruchu zmienia się tylko miejsce słońca. */
private class ArcPen(private val state: DayArcState, private val texts: TextMeasurer) {
    private var known: List<Any?> = emptyList()
    private var place = ArcPlace(state.arc, 1f, 1f)
    private val line = Path()
    private val marks = mutableListOf<Pair<ArcEvent, Path>>()

    /** [unit] to piksele na jeden dp karty, razem z jej powiększeniem. */
    fun fit(size: Size, unit: Float): ArcPlace {
        val asked = listOf(state.arc, state.events, size, unit)
        if (asked == known) return place
        known = asked
        place = ArcPlace(state.arc, size.width / unit, size.height / unit)
        trace(line, 0f, DAY_MINUTES.toFloat(), unit)
        marks.clear()
        state.events.mapTo(marks) { e -> e to Path().also { trace(it, e.from.toFloat(), e.to.toFloat(), unit) } }
        return place
    }

    private fun trace(path: Path, from: Float, to: Float, unit: Float) {
        path.reset()
        var at = from
        path.moveTo(place.x(at) * unit, place.y(at) * unit)
        do {
            at = (at + 8f).coerceAtMost(to)
            path.lineTo(place.x(at) * unit, place.y(at) * unit)
        } while (at < to)
    }

    fun draw(scope: DrawScope, held: Float) = with(scope) {
        val unit = density * state.scale
        val place = fit(size, unit)
        fun spot(minute: Float) = Offset(place.x(minute), place.y(minute)) * unit
        fun pen(wide: Float) = Stroke(wide * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val ink = LiquidColors.Ink
        val now = place.x(state.now) * unit
        clipRect(left = now) { drawPath(line, ink, alpha = 0.40f, style = pen(2.2f)) }
        clipRect(right = now) { drawPath(line, ink, alpha = 0.92f, style = pen(2.2f)) }

        val picked = if (state.isLooking) DayPlan.under(state.events, DayPlan.snapped(state.goal ?: state.sunAt)) else null
        for ((event, path) in marks) {
            val over = event.to <= state.now && event != picked
            drawPath(path, ink, alpha = if (over) 0.45f else 1f, style = pen(7f))
        }
        val drop = if (ink == Color.White) Color(0xFF9BE1FF) else LiquidColors.Accent
        for (hour in state.rain) {
            val at = hour * 60f + 30f
            if (at >= state.now) raindrop(spot(at) - Offset(0f, 11f * unit), 2.7f * unit, drop)
        }
        state.sun?.let { sunLabels(place, it, unit) }

        val shown = state.sunAt
        val night = state.arc.night(shown)
        if (state.away != null) drawCircle(ink, 3.6f * unit, spot(state.now))
        val disc = lerp(SUN, MOON, night)
        val r = 7.6f - 1.2f * night + 1.6f * held
        drawCircle(disc, (r + 3.6f + 2.4f * held) * unit, spot(shown), alpha = 0.30f)
        drawCircle(disc, r * unit, spot(shown))
    }

    private fun DrawScope.sunLabels(place: ArcPlace, sun: SunTimes, unit: Float) {
        val style = TextStyle(color = LiquidColors.ink(alpha = 0.80f), fontSize = (10.5f * state.scale).sp, fontWeight = FontWeight.Medium)
        val rise = texts.measure(clockText(sun.rise, short = true), style)
        val set = texts.measure(clockText(sun.set, short = true), style)
        val gap = 11f * unit
        val left = place.x(sun.rise.mod(DAY_MINUTES).toFloat()) * unit + gap
        val right = place.x(sun.set.mod(DAY_MINUTES).toFloat()) * unit - gap - set.size.width
        // Zimą na dalekiej północy dzień jest za krótki na dwie godziny obok siebie.
        if (left + rise.size.width + gap > right) return
        val top = (place.horizon + 4f) * unit
        drawText(rise, topLeft = Offset(left, top))
        drawText(set, topLeft = Offset(right, top))
    }

    private val dropPath = Path()

    private fun DrawScope.raindrop(at: Offset, r: Float, color: Color) {
        dropPath.reset()
        dropPath.moveTo(at.x, at.y - r * 1.9f)
        dropPath.cubicTo(at.x + r * 0.5f, at.y - r * 1.1f, at.x + r, at.y - r * 0.55f, at.x + r, at.y)
        dropPath.cubicTo(at.x + r, at.y + r * 1.33f, at.x - r, at.y + r * 1.33f, at.x - r, at.y)
        dropPath.cubicTo(at.x - r, at.y - r * 0.55f, at.x - r * 0.5f, at.y - r * 1.1f, at.x, at.y - r * 1.9f)
        drawPath(dropPath, color)
    }
}

/** Woda do wysokości horyzontu i linia dnia. Słońce można złapać i przesunąć albo stuknąć w miejsce na linii. */
@Composable
internal fun Modifier.dayOnWater(state: DayArcState, corner: Dp, enabled: Boolean): Modifier {
    val haptics = rememberLiquidHaptics()
    val texts = rememberTextMeasurer()
    val pen = remember(state, texts) { ArcPen(state, texts) }
    val held by animateFloatAsState(if (state.isHeld) 1f else 0f, tween(180), label = "sunHeld")
    val water = rememberStillWater(corner, enabled, held = state.away != null, touch = { state.sunAt / DAY_MINUTES * STIR }) { high ->
        ArcPlace(state.arc, 1f, high / state.scale).horizon * state.scale
    }
    val blue = ActiveTheme.tonal?.primary ?: WATER_BLUE
    val deep = ActiveTheme.tonal?.let { lerp(it.primary, Color.Black, 0.35f) } ?: NIGHT_BLUE
    return this
        .cardWater(water, blue, night = deep, dark = { state.arc.night(state.sunAt) }) { pen.draw(this, held) }
        .then(
            if (!enabled) Modifier else Modifier.pointerInput(state) {
                awaitEachGesture {
                    // Wcześniej niż gesty pulpitu, ale poza słońcem ruch w bok dalej przewija strony.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val unit = density * state.scale
                    val place = pen.fit(Size(size.width.toFloat(), size.height.toFloat()), unit)
                    val start = state.sunAt
                    if ((down.position - Offset(place.x(start), place.y(start)) * unit).getDistance() > GRAB.toPx()) return@awaitEachGesture
                    var grabbedAt: Float? = null
                    var bucket = -1
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (grabbedAt == null) {
                                if (!change.pressed || change.isConsumed) break
                                val moved = change.position - down.position
                                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                                if (abs(moved.x) < abs(moved.y)) break
                                grabbedAt = change.position.x
                                haptics.tap()
                                state.goal = null
                                state.isHeld = true
                                state.isLooking = true
                            }
                            val at = place.minute(place.x(start) + (change.position.x - (grabbedAt ?: 0f)) / unit)
                            state.away = at
                            // Tik na każdej pełnej godzinie i przy każdym wydarzeniu.
                            val snapped = DayPlan.snapped(at)
                            val next = snapped / 60 * 100 + (DayPlan.under(state.events, snapped)?.let { state.events.indexOf(it) + 1 } ?: 0)
                            if (bucket != -1 && next != bucket) haptics.tick()
                            bucket = next
                            change.consume()
                            if (!change.pressed) break
                        }
                    } finally {
                        state.isHeld = false
                    }
                }
            }
        )
}

internal fun clockText(minute: Int, short: Boolean = false): String {
    val at = LocalTime.of(minute.mod(DAY_MINUTES) / 60, minute.mod(60))
    return if (short) at.format(DateTimeFormatter.ofPattern(AppText.timePattern(short = true), AppText.locale))
    else AppText.clock(at.format(DateTimeFormatter.ofPattern("HH:mm")))
}

private fun ArcEvent.hoursText(): String = if (to - from < 1) clockText(from) else "${clockText(from)}–${clockText(to)}"

internal fun lengthText(minutes: Int): String = listOfNotNull(
    if (minutes >= 60) str(R.string.h, minutes / 60) else null,
    if (minutes % 60 > 0) str(R.string.min_2, minutes % 60) else null
).joinToString(" ")

private const val SOON_MIN = 180

internal fun nextWords(next: ArcNext): String = when {
    next.running -> str(R.string.until_time, clockText(next.event.to))
    next.left in 1..SOON_MIN -> next.event.hoursText() + " • " + str(R.string.in_time, lengthText(next.left))
    else -> next.event.hoursText()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DayArcWideWidget(
    state: DayArcState,
    hasCalendarAccess: Boolean,
    checklist: List<ChecklistItem>,
    isEditMode: Boolean,
    onRequestPermission: () -> Unit,
    onOpenCard: (CardKind) -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val upcoming by CalendarHub.events.collectAsStateWithLifecycle()
    val latestLong by rememberUpdatedState(onLongClick)
    val looked by remember(state) { derivedStateOf { if (state.isLooking) DayPlan.snapped(state.goal ?: state.sunAt) else null } }
    val now by remember(state) { derivedStateOf { state.now.toInt() } }
    val at = looked
    val hour = weather?.at(state.today, at ?: now, ZonedDateTime.now().offset)

    val title: String
    val detail: String
    if (at != null) {
        title = clockText(at)
        val event = DayPlan.under(state.events, at)
        detail = when {
            event != null -> if (event.to - event.from < 1) event.title else "${event.title} • ${event.hoursText()}"
            hasCalendarAccess || hour == null -> str(R.string.nothing_planned)
            else -> WeatherHub.weatherInfo(hour.weatherCode).second
        }
    } else {
        val next = if (hasCalendarAccess) DayPlan.next(state.events, now) else null
        val whole = upcoming.firstOrNull { it.isToday && it.isAllDay }
        val later = upcoming.firstOrNull { !it.isToday }
        title = when {
            next != null -> next.event.title
            whole != null -> whole.title
            else -> remember(state.today) {
                state.today.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMM"), AppText.locale)).replaceFirstChar { it.uppercase() }
            }
        }
        detail = when {
            !hasCalendarAccess -> str(R.string.tap_to_connect_your_calendar)
            next != null -> nextWords(next)
            whole != null -> str(R.string.all_day)
            later != null -> "${later.timeLabel} • ${later.title}"
            else -> str(R.string.nothing_left_today)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !isEditMode,
                        onClick = { if (hasCalendarAccess) onOpenCard(CardKind.CALENDAR) else onRequestPermission() },
                        onLongClick = { latestLong() }
                    )
            ) {
                MarqueeText(
                    text = title,
                    style = TextStyle(color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow)
                )
                MarqueeText(
                    text = detail,
                    style = TextStyle(color = LiquidColors.ink(alpha = 0.82f), fontSize = 12.sp, shadow = GlassStyle.labelShadow)
                )
            }
            val w = weather
            if (w != null) {
                val code = if (at == null) w.weatherCode else hour?.weatherCode
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !isEditMode,
                        onClick = { onOpenCard(CardKind.WEATHER) },
                        onLongClick = { latestLong() }
                    )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (code != null) LiquidWeatherVectorIcon(weatherCode = code, size = 20.dp, animated = false)
                        Text(
                            text = if (at == null) Degrees.text(w.tempC) else hour?.let { Degrees.text(it.tempC) }.orEmpty(),
                            style = TextStyle(color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow)
                        )
                    }
                    val rain = hour?.rainChance ?: 0
                    if (rain >= RAIN_WORTH_SAYING) Text(
                        text = str(R.string.rain_chance, rain),
                        style = TextStyle(color = LiquidColors.ink(alpha = 0.82f), fontSize = 12.sp, shadow = GlassStyle.labelShadow)
                    )
                }
            }
        }

        val spoken = listOfNotNull(
            str(R.string.day_arc_spoken, clockText(now)),
            state.sun?.let { "${str(R.string.sunrise)} ${clockText(it.rise)}, ${str(R.string.sunset)} ${clockText(it.set)}" },
            state.events.filter { it.to > now }.joinToString { "${it.title} ${it.hoursText()}" }.ifEmpty { null }
        ).joinToString(". ")
        val haptics = rememberLiquidHaptics()
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = (ArcPlace.HEAD - CARD_PAD - 10f).dp)
                .semantics { contentDescription = spoken }
                .then(
                    if (isEditMode) Modifier else Modifier.pointerInput(state) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                            if (up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                            up.consume()
                            haptics.tap()
                            // Karta ma ten sam odstęp z obu stron, a pole zajmuje całą resztę.
                            val pad = CARD_PAD * density / state.scale
                            state.lookAt(ArcPlace(state.arc, (size.width + 2f * pad) / density, 1f).minute((up.position.x + pad) / density))
                        }
                    }
                )
        )

        val left = remember(checklist) { TaskRules.sorted(checklist).filter { !it.isDone } }
        if (left.isNotEmpty()) {
            Text(
                text = strCount(R.plurals.tasks_left, left.size) + " • " + left.first().text,
                color = LiquidColors.ink(alpha = 0.90f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 8.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = !isEditMode) { onOpenCard(CardKind.TASKS) }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

/** Mniejsza szansa opadów tylko zaśmieca widżet. */
internal const val RAIN_WORTH_SAYING = 20
