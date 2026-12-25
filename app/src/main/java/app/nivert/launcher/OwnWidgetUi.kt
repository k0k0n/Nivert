package app.nivert.launcher

import android.app.AlarmManager
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// Własny widżet na pulpicie i w podglądzie Kreatora: treść klocków, ich wygląd i woda w tle.

/** Co stoi w klocku. [words] to zdanie zamiast liczby. */
private data class BlockFace(val value: String, val label: String? = null, val weatherCode: Int? = null, val words: Boolean = false)

/** Zaznaczanie i przestawianie klocków. Jest tylko w podglądzie Kreatora. */
@Stable
internal class BlockEditing(private val onLift: () -> Unit, private val onMove: (BlockKind, BlockKind) -> Unit) {
    var chosen by mutableStateOf<BlockKind?>(null)
    var held by mutableStateOf<BlockKind?>(null)
        private set
    /** Ostatnio niesiony. Po puszczeniu wraca stąd na swoje miejsce. */
    var last by mutableStateOf<BlockKind?>(null)
        private set
    /** Palec na karcie, w dp. */
    private var finger by mutableStateOf(Offset.Zero)
    /** Za które miejsce klocka trzyma palec: 0 to lewy górny róg, a 1 prawy dolny. */
    private var grip = Offset.Zero
    private var lastSwap = Offset.Zero

    fun lift(kind: BlockKind, cell: BlockCell, finger: Offset) {
        held = kind
        last = kind
        chosen = kind
        grip = Offset((finger.x - cell.x) / cell.w, (finger.y - cell.y) / cell.h)
        lastSwap = finger
        this.finger = finger
        onLift()
    }

    fun carry(finger: Offset, cells: Map<BlockKind, BlockCell>) {
        val kind = held ?: return
        this.finger = finger
        // Po zamianie układ jest inny i pod palcem może stać następny klocek, więc palec musi najpierw kawałek przejechać.
        if ((finger - lastSwap).getDistance() < SWAP_AFTER) return
        val under = cells.entries.firstOrNull { it.value.holds(finger.x, finger.y) }?.key ?: return
        if (under == kind) return
        lastSwap = finger
        onMove(kind, under)
    }

    /** Lewy górny róg niesionego klocka o tych wymiarach. Zostaje pod palcem także wtedy, gdy klocek po drodze rośnie. */
    fun corner(w: Float, h: Float) = Offset(finger.x - grip.x * w, finger.y - grip.y * h)

    fun drop() {
        held = null
    }

    private companion object {
        const val SWAP_AFTER = 14f
    }
}

/** Ile razy wyższa jest karta poza trybem edycji pulpitu. */
internal val LocalCalmStretch = compositionLocalOf { 1f }

/** Wysokość rzędów siatki ponad treść karty: jej wnętrze ma margines 14 dp, a między kartami jest przerwa. */
private const val CARD_AROUND = 42f

internal val LocalBlockEditing = staticCompositionLocalOf<BlockEditing?> { null }

@Composable
internal fun OwnWidgetContent(
    own: OwnWidget,
    settings: LauncherSettings,
    extras: WidgetExtras,
    hasNotificationAccess: Boolean,
    isEditMode: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenCard: (CardKind) -> Unit,
    onLongClick: () -> Unit
) {
    val editing = LocalBlockEditing.current
    val now = rememberMinute()
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val w = maxWidth.value
        val h = maxHeight.value
        // W trybie edycji pulpit jest niższy. Klocki tylko się wtedy ściskają, zamiast przeskakiwać w inny układ.
        val calmH = ((h + CARD_AROUND) * LocalCalmStretch.current - CARD_AROUND).roundToInt().toFloat()
        val calm = remember(own.blocks, w, calmH) { BlockLayout.place(own.blocks, w, calmH) }
        val cells = remember(calm, h) { if (abs(calmH - h) < 1f) calm else calm.mapValues { it.value.taller(h / calmH) } }
        val latestCells by rememberUpdatedState(cells)
        val digits = digitsIn(own.blocks, cells)
        val glide = rememberBlockGlide(cells)
        Box(if (editing == null) Modifier.fillMaxSize() else Modifier.fillMaxSize().movesBlocks(editing) { latestCells }) {
            for (block in own.blocks) {
                val cell = cells[block.kind] ?: continue
                key(block.kind) {
                    val isMain = block.size == BlockSize.MAIN
                    val access = BlockAccess(hasNotificationAccess, extras.hasCalendarAccess)
                    val face = blockFace(block, own, settings, extras, access, now, isMain || block.size == BlockSize.WIDE, cell.w)
                    BlockSlot(block.kind, cell, editing, glide) {
                        val tap = if (editing != null || isEditMode) null else blockTap(block.kind, extras, access, onLaunchApp, onOpenNotificationSettings, onOpenCard)
                        BlockView(face, cell, if (isMain) null else digits, tap, onLongClick, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** Droga klocków z poprzedniego układu do nowego, np. gdy rozciągnięta karta mieści więcej kolumn. */
private class BlockGlide {
    var shape: Map<BlockKind, Pair<Int, Int>>? = null
    var last: Map<BlockKind, BlockCell> = emptyMap()
    var from: Map<BlockKind, BlockCell> = emptyMap()
    var turn = 0
    lateinit var way: Animatable<Float, AnimationVector1D>
}

@Composable
private fun rememberBlockGlide(cells: Map<BlockKind, BlockCell>): BlockGlide {
    val glide = remember { BlockGlide() }
    val shape = remember(cells) { BlockLayout.shapeOf(cells) }
    // Już w tej klatce, bo inaczej klocki na chwilę mignęłyby w nowych miejscach.
    if (glide.shape != shape) {
        if (glide.shape != null) {
            glide.from = glide.last
            glide.turn++
        }
        glide.shape = shape
    }
    val way = remember(glide.turn) { Animatable(if (glide.turn == 0) 1f else 0f) }
    glide.way = way
    SideEffect { glide.last = cells }
    LaunchedEffect(way) { way.animateTo(1f, tween(220)) }
    return glide
}

/** Wspólna wielkość liczb w małych klockach, żeby stały równo. */
private fun digitsIn(blocks: List<WidgetBlock>, cells: Map<BlockKind, BlockCell>): Float =
    blocks.filter { it.size != BlockSize.MAIN }.mapNotNull { block ->
        cells[block.kind]?.let { minOf(it.h * 0.44f, (if (block.size == BlockSize.WIDE) it.w / 2f else it.w) * 0.30f) }
    }.minOrNull()?.coerceIn(15f, 30f) ?: 22f

@Composable
private fun BlockSlot(kind: BlockKind, cell: BlockCell, editing: BlockEditing?, glide: BlockGlide, content: @Composable () -> Unit) {
    if (editing == null) {
        Box(Modifier.offset(cell.x.dp, cell.y.dp).size(cell.w.dp, cell.h.dp).graphicsLayer {
            val left = 1f - glide.way.value
            val from = if (left > 0f) glide.from[kind] else null
            translationX = if (from == null) 0f else (from.x - cell.x) * left * density
            translationY = if (from == null) 0f else (from.y - cell.y) * left * density
        }) { content() }
        return
    }
    val place by animateRectAsState(Rect(Offset(cell.x, cell.y), Offset(cell.x + cell.w, cell.y + cell.h)), tween(220), label = "block")
    val isHeld = editing.held == kind
    val isChosen = editing.chosen == kind
    val chosen by animateFloatAsState(if (isChosen) 0.16f else 0f, tween(140), label = "chosen")
    val lift by animateFloatAsState(if (isHeld) 1f else 0f, if (isHeld) snap() else tween(180), label = "lift")
    val corner = if (editing.last == kind) lerp(place.topLeft, editing.corner(place.width, place.height), if (isHeld) 1f else lift) else place.topLeft
    val name = kind.title
    val seen by animateFloatAsState(if (editing.held == null || isHeld) 1f else 0.45f, tween(180), label = "others")
    Box(
        Modifier
            .zIndex(if (lift > 0f) 1f else 0f)
            .offset(corner.x.dp, corner.y.dp)
            .size(place.width.dp, place.height.dp)
            .graphicsLayer { alpha = seen }
            .clearAndSetSemantics {
                contentDescription = name
                selected = isChosen
                onClick { editing.chosen = kind; true }
            }
    ) {
        Box(Modifier.offset((-HALO).dp, (-HALO / 2).dp).size((place.width + 2 * HALO).dp, (place.height + HALO).dp).background(LiquidColors.ink(alpha = chosen), RoundedCornerShape(12.dp)))
        content()
    }
}

private const val HALO = 6f

private fun Modifier.movesBlocks(editing: BlockEditing, cells: () -> Map<BlockKind, BlockCell>): Modifier = pointerInput(editing) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        fun dp(at: Offset) = at / density
        val start = dp(down.position)
        val under = cells().entries.firstOrNull { it.value.holds(start.x, start.y) }
        // Karta pod spodem odznacza klocek po stuknięciu, więc tego dotyku nie może dostać.
        if (under != null) down.consume()
        var moved = Offset.Zero
        try {
            val lifted = drag(down.id) { change ->
                moved += change.positionChange()
                if (under == null) return@drag
                change.consume()
                if (editing.held == null && moved.getDistance() > viewConfiguration.touchSlop) editing.lift(under.key, under.value, start)
                if (editing.held != null) editing.carry(dp(change.position), cells())
            }
            if (lifted && editing.held == null && moved.getDistance() <= viewConfiguration.touchSlop) {
                editing.chosen = under?.key.takeIf { it != editing.chosen }
            }
        } finally {
            editing.drop()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BlockView(face: BlockFace, cell: BlockCell, digits: Float?, tap: (() -> Unit)?, onLongClick: () -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    fun Float.fixed() = with(density) { dp.toSp() }
    val isMain = digits == null
    val labelH = if (face.label == null) 0f else if (isMain) 20f else 15f
    val size = when {
        face.words && isMain -> minOf(cell.h * 0.26f, cell.w * 0.13f).coerceIn(17f, 28f)
        face.words -> (digits!! * 0.68f).coerceIn(13f, 18f)
        isMain -> ((cell.h - labelH) * 0.78f).coerceIn(24f, 104f)
        else -> digits!!
    }
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .then(
                if (tap == null) Modifier else Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = tap,
                    onLongClick = onLongClick
                )
            )
            .semantics(mergeDescendants = true) {}
    ) {
        val weight = when {
            face.words -> FontWeight.SemiBold
            isMain -> FontWeight.ExtraLight
            size >= 24f -> FontWeight.Light
            else -> FontWeight.Medium
        }
        if (face.words) {
            val style = TextStyle(color = LiquidColors.Ink, fontSize = size.fixed(), lineHeight = (size * 1.18f).fixed(), fontWeight = weight, shadow = GlassStyle.labelShadow)
            val lines = ((cell.h - labelH) / (size * 1.18f)).toInt().coerceIn(1, if (isMain) 3 else 2)
            if (lines == 1) MarqueeText(text = face.value, style = style)
            else Text(text = face.value, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
        } else {
            // Stała wysokość, bo dłuższa liczba bywa zmniejszona i jej podpis stałby wyżej niż u sąsiadów.
            Row(modifier = if (isMain) Modifier else Modifier.height((size * 1.17f).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((size * 0.22f).dp)) {
                if (face.weatherCode != null) LiquidWeatherVectorIcon(weatherCode = face.weatherCode, size = (size * if (isMain) 0.72f else 0.92f).dp, animated = false)
                FittingDigits(face.value, most = size.fixed(), weight = weight)
            }
        }
        if (face.label != null) Text(
            text = face.label,
            style = TextStyle(color = LiquidColors.ink(alpha = 0.80f), fontSize = if (isMain) 13.sp else if (cell.w < 62f) 10.sp else 11.sp, fontWeight = FontWeight.Medium, shadow = GlassStyle.labelShadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Chwila odświeżana co minutę, dopóki ktoś patrzy na pulpit. */
@Composable
internal fun rememberMinute(): ZonedDateTime {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.whileOnTop {
            while (true) {
                now = ZonedDateTime.now()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }
    return now
}

private fun ZonedDateTime.minute(): Int = hour * 60 + minute

private class BlockAccess(val notifications: Boolean, val calendar: Boolean)

/** Krócej niż „2h 35min”, bo klocek bywa wąski. */
private fun screenText(minutes: Int): String = if (minutes < 60) str(R.string.min_2, minutes) else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')} h"

private fun dateText(at: ZonedDateTime, pattern: String): String =
    at.format(DateTimeFormatter.ofPattern(AppText.datePattern(pattern), AppText.locale)).replaceFirstChar { it.uppercase() }

/** [wide] = klocek ma miejsce na zdanie, a nie tylko na liczbę. */
@Composable
private fun blockFace(
    block: WidgetBlock,
    own: OwnWidget,
    settings: LauncherSettings,
    extras: WidgetExtras,
    access: BlockAccess,
    now: ZonedDateTime,
    wide: Boolean,
    width: Float
): BlockFace {
    val name = block.kind.title
    val day = if (width < 136f) "EEE, d MMM" else "EEEE, d MMMM"
    val isMain = block.size == BlockSize.MAIN
    return when (block.kind) {
        BlockKind.TIME -> BlockFace(
            now.format(DateTimeFormatter.ofPattern(AppText.timePattern(short = true), AppText.locale)),
            // Przy dużej godzinie dzień mówi więcej niż słowo „Godzina”, o ile nie ma go już obok.
            if (!isMain) name else dateText(now, day).takeUnless { BlockKind.DATE in own }
        )
        BlockKind.DATE -> if (isMain) BlockFace(now.dayOfMonth.toString(), dateText(now, day)) else BlockFace(dateText(now, "d MMM"), dateText(now, "EEEE"))
        BlockKind.WEATHER, BlockKind.RAIN, BlockKind.SUN, BlockKind.WIND -> weatherFace(block.kind, settings, now, wide)
        BlockKind.STEPS -> {
            val steps by StepCounterHub.snapshot.collectAsStateWithLifecycle()
            val region = Region.locale(LocalContext.current)
            if (!steps.hasSensor) BlockFace("–", name)
            else if (!steps.hasPermission) BlockFace(str(R.string.allow_short), name)
            else BlockFace("%,d".format(region, steps.stepsToday), if (wide) str(R.string.steps_goal_of, "%,d".format(region, extras.stepGoal)) else name)
        }
        BlockKind.BATTERY -> {
            val battery = rememberPhoneBattery()
            BlockFace("${battery.level}%", if (battery.isCharging) str(R.string.charging) else name)
        }
        BlockKind.HEADPHONES -> {
            val found by BluetoothBatteryHub.snapshot.collectAsStateWithLifecycle()
            val device = found.devices.firstOrNull { it.level in 0..100 }
            when {
                !found.hasBluetoothPermission -> BlockFace(str(R.string.allow_short), name)
                device == null -> BlockFace("–", name)
                else -> BlockFace("${device.level}%", device.name)
            }
        }
        BlockKind.EVENT -> eventFace(access.calendar, now)
        BlockKind.TASKS -> {
            val left = remember(extras.checklist) { TaskRules.sorted(extras.checklist).filter { !it.isDone } }
            when {
                !wide -> BlockFace(left.size.toString(), name)
                left.isEmpty() -> BlockFace(str(R.string.all_tasks_done), name, words = true)
                else -> BlockFace(left.first().text, strCount(R.plurals.tasks_left, left.size), words = true)
            }
        }
        BlockKind.HABITS -> {
            val today by TodayDateHub.currentDate.collectAsState()
            BlockFace("${extras.habits.count { HabitProgress.isDoneToday(it, today) }}/${extras.habits.size}", name)
        }
        BlockKind.COUNTDOWN -> {
            val today by TodayDateHub.currentDate.collectAsState()
            val next = remember(extras.countdowns, today) { nextCountdown(extras.countdowns, today) }
            if (next == null) BlockFace("–", name) else BlockFace(str(R.string.days_short, next.second), next.first)
        }
        BlockKind.ALARM -> BlockFace(nextAlarm(LocalContext.current, now) ?: str(R.string.no_alarm), name)
        BlockKind.SCREEN_TIME -> {
            val screen by ScreenTimeHub.data.collectAsStateWithLifecycle()
            BlockFace((if (screen.isSystemExact) "" else "~ ") + screenText(screen.totalMinutes), if (isMain) str(R.string.screen_time) else name)
        }
        BlockKind.MUSIC -> {
            val media by MediaHub.playback.collectAsStateWithLifecycle()
            when {
                !access.notifications -> BlockFace(str(R.string.allow_access), name, words = true)
                media.title.isBlank() -> BlockFace(str(R.string.nothing_is_playing), name, words = true)
                else -> BlockFace(media.title, media.artist.ifBlank { name }, words = true)
            }
        }
        BlockKind.TEXT -> BlockFace(block.text.ifBlank { str(R.string.your_text) }, words = true)
    }
}

@Composable
private fun weatherFace(kind: BlockKind, settings: LauncherSettings, now: ZonedDateTime, wide: Boolean): BlockFace {
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val w = weather
    val name = kind.title
    if (w == null) return BlockFace(if (kind == BlockKind.WEATHER) "--°" else "–", if (kind == BlockKind.WEATHER) cityTitle(settings.weatherCity) else name)
    return when (kind) {
        BlockKind.RAIN -> BlockFace(w.at(now.toLocalDate(), now.minute(), now.offset)?.let { "${it.rainChance}%" } ?: "–", name)
        BlockKind.WIND -> BlockFace(Degrees.wind(w.windKmh), name)
        BlockKind.SUN -> {
            val sun = w.sun?.let { SunTimes(it.rise - w.ahead(now.offset), it.set - w.ahead(now.offset)) }
            val setsNext = sun != null && now.minute() in sun.rise until sun.set
            BlockFace(sun?.let { clockText(if (setsNext) it.set else it.rise) } ?: "–", if (sun == null) name else str(if (setsNext) R.string.sunset else R.string.sunrise))
        }
        else -> {
            val sky = WeatherHub.weatherInfo(w.weatherCode).second
            BlockFace(Degrees.text(w.tempC), if (wide) "$sky • ↑${Degrees.text(w.maxC)} ↓${Degrees.text(w.minC)}" else sky, w.weatherCode)
        }
    }
}

@Composable
private fun eventFace(hasAccess: Boolean, now: ZonedDateTime): BlockFace {
    val name = BlockKind.EVENT.title
    if (!hasAccess) return BlockFace(str(R.string.connect_calendar), name, words = true)
    val todays by CalendarHub.todayEvents.collectAsStateWithLifecycle()
    val upcoming by CalendarHub.events.collectAsStateWithLifecycle()
    val today = now.toLocalDate()
    val next = DayPlan.next(remember(todays, today) { DayPlan.onArc(todays, today, now.zone) }, now.minute())
    val whole = upcoming.firstOrNull { it.isToday && it.isAllDay }
    val later = upcoming.firstOrNull { !it.isToday }
    return when {
        next != null -> BlockFace(next.event.title, nextWords(next), words = true)
        whole != null -> BlockFace(whole.title, str(R.string.all_day), words = true)
        later != null -> BlockFace(later.title, later.timeLabel, words = true)
        else -> BlockFace(str(R.string.nothing_planned), name, words = true)
    }
}

/** Najbliższe odliczanie: nazwa i liczba dni. Minione liczy się dopiero wtedy, gdy nie ma żadnego przed nami. */
internal fun nextCountdown(all: List<CountdownItem>, today: LocalDate): Pair<String, Int>? {
    val days = all.mapNotNull { item ->
        runCatching { LocalDate.parse(item.targetDateIso) }.getOrNull()?.let { item.title to ChronoUnit.DAYS.between(today, it).toInt() }
    }
    return days.filter { it.second >= 0 }.minByOrNull { it.second }
}

/** Budzik z najbliższej doby to sama godzina, a dalszy ma też dzień. */
@Composable
private fun nextAlarm(context: Context, now: ZonedDateTime): String? = remember(now) {
    val at = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
        ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) } ?: return@remember null
    val hour = at.format(DateTimeFormatter.ofPattern(AppText.timePattern(), AppText.locale))
    if (at.isBefore(now.plusDays(1))) hour else at.format(DateTimeFormatter.ofPattern("EEE", AppText.locale)).replaceFirstChar { it.uppercase() } + " " + hour
}

@Composable
private fun blockTap(
    kind: BlockKind,
    extras: WidgetExtras,
    access: BlockAccess,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenCard: (CardKind) -> Unit
): (() -> Unit)? {
    val context = LocalContext.current
    return when (kind) {
        BlockKind.TIME, BlockKind.ALARM -> ({ WidgetAppLauncher.openClockApp(context) })
        BlockKind.DATE, BlockKind.EVENT -> ({ if (access.calendar) onOpenCard(CardKind.CALENDAR) else extras.onRequestCalendarPermission() })
        BlockKind.WEATHER, BlockKind.RAIN, BlockKind.SUN, BlockKind.WIND -> ({ onOpenCard(CardKind.WEATHER) })
        BlockKind.STEPS -> ({ if (StepCounterHub.snapshot.value.hasPermission) onOpenCard(CardKind.STEPS) else extras.onRequestActivityPermission() })
        BlockKind.BATTERY -> ({ WidgetAppLauncher.openBatterySettings(context) })
        BlockKind.HEADPHONES -> ({ if (BluetoothBatteryHub.snapshot.value.hasBluetoothPermission) extras.onRefreshBluetoothBattery() else extras.onRequestBluetoothPermission() })
        BlockKind.TASKS -> ({ onOpenCard(CardKind.TASKS) })
        BlockKind.HABITS, BlockKind.COUNTDOWN -> extras.onOpenHabitsEditor
        BlockKind.SCREEN_TIME -> ({ if (ScreenTimeHub.data.value.isSystemExact) WidgetAppLauncher.openDigitalWellbeing(context) else ScreenTimeHub.openUsageAccessSettings(context) })
        BlockKind.MUSIC -> ({ if (access.notifications) MediaHub.togglePlayPause(context, onLaunchApp) else onOpenNotificationSettings() })
        BlockKind.TEXT -> null
    }
}

/** Woda pod klockami. Sięga tak wysoko, jak pełne jest to, co pokazuje. */
@Composable
internal fun Modifier.ownInWater(of: WaterOf, extras: WidgetExtras, corner: Dp, active: Boolean): Modifier {
    var low = false
    val share = when (of) {
        WaterOf.BATTERY -> rememberPhoneBattery().let { battery ->
            low = battery.level <= LOW_BATTERY && !battery.isCharging
            battery.level / 100f
        }
        WaterOf.STEPS -> {
            val steps by StepCounterHub.snapshot.collectAsStateWithLifecycle()
            steps.stepsToday.toFloat() / extras.stepGoal.coerceAtLeast(1)
        }
        WaterOf.TASKS -> if (extras.checklist.isEmpty()) 0f else extras.checklist.count { it.isDone }.toFloat() / extras.checklist.size
        WaterOf.HABITS -> {
            val today by TodayDateHub.currentDate.collectAsState()
            if (extras.habits.isEmpty()) 0f
            else extras.habits.sumOf { HabitProgress.progressToday(it, today).toDouble() / it.target.coerceAtLeast(1) }.toFloat() / extras.habits.size
        }
        WaterOf.DAY -> rememberMinute().minute() / DAY_MINUTES.toFloat()
    }.coerceIn(0f, 1f)
    val level = animateFloatAsState(share, tween(900), label = "ownWater")
    val water = rememberCardWater(corner, flow = 0f, active, dry = true) { level.value }
    val color = if (low) LiquidColors.Danger else ActiveTheme.tonal?.primary ?: WATER_BLUE
    return cardWater(water, color)
}

private const val LOW_BATTERY = 15
