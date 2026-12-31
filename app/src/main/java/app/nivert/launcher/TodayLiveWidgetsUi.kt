package app.nivert.launcher

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import android.hardware.GeomagneticField
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Minuty z włączonym ekranem w każdej z 24 godzin. */
@Composable
internal fun HourBars(hourly: List<Int>, progress: () -> Float, modifier: Modifier = Modifier) {
    val maxVal = (hourly.maxOrNull() ?: 1).coerceAtLeast(15)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        val count = 24
        val gap = 3.dp.toPx()
        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val baselineY = size.height

        drawLine(
            color = LiquidColors.ink(alpha = 0.12f),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 0.8.dp.toPx()
        )
        drawLine(
            color = LiquidColors.ink(alpha = 0.16f),
            start = Offset(0f, baselineY),
            end = Offset(size.width, baselineY),
            strokeWidth = 0.8.dp.toPx()
        )

        for (i in 0 until count) {
            val mins = hourly.getOrElse(i) { 0 }
            val rawNorm = (mins.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            val barH = if (mins > 0) {
                (size.height * rawNorm * progress()).coerceAtLeast(4.dp.toPx())
            } else {
                2.5.dp.toPx()
            }
            val left = i * (barW + gap)
            val top = size.height - barH

            if (mins > 0) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            LiquidColors.Accent,
                            Color(0xFF5CA4FF).copy(alpha = 0.88f)
                        )
                    ),
                    topLeft = Offset(left, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            } else {
                drawRoundRect(
                    color = LiquidColors.ink(alpha = 0.16f),
                    topLeft = Offset(left, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenTimeWideWidget(
    screenTime: ScreenTimeData,
    limit: Int,
    isEditMode: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    var animateBars by remember { mutableStateOf(false) }
    LaunchedEffect(screenTime.totalMinutes) {
        animateBars = true
    }

    val barProgress by animateFloatAsState(
        targetValue = if (animateBars) 1f else 0.08f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "screenTimeBars"
    )

    BoxWithConstraints { // Na niskiej karcie ważniejszy jest wykres niż porównanie.
    val isLow = maxHeight < with(LocalDensity.current) { 94.sp.toDp() } + 40.dp
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { onOpen() }
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = str(R.string.screen_time_2),
                    style = WidgetTitleStyle
                )
                Text(
                    text = (if (screenTime.isSystemExact) "" else "~ ") + ScreenTimeHub.formatDuration(screenTime.totalMinutes),
                    style = TextStyle(
                        color = if (limit > 0 && screenTime.totalMinutes >= limit) LiquidColors.Danger else LiquidColors.Ink,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Light,
                        shadow = GlassStyle.labelShadow
                    )
                )
                val change = if (screenTime.isSystemExact && !isLow) againstYesterday(screenTime.totalMinutes, screenTime.yesterdayByNow) else null
                if (change != null) Text(
                    text = change,
                    color = LiquidColors.ink(alpha = 0.80f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!screenTime.isSystemExact) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(50))
                        .clickable(enabled = !isEditMode) { ScreenTimeHub.openUsageAccessSettings(context) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = str(R.string.exact_time),
                        color = LiquidColors.ink(alpha = 0.90f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                Text(
                    text = if (limit > 0) str(R.string.of_limit, ScreenTimeHub.formatDuration(limit)) else str(R.string.since_midnight),
                    color = LiquidColors.ink(alpha = 0.65f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        HourBars(screenTime.hourlyMinutes, { barProgress }, Modifier.weight(1f).padding(vertical = 8.dp))

        if (screenTime.topCategories.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                screenTime.topCategories.take(3).forEach { cat ->
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(cat.color)
                            )
                            Text(
                                text = categoryTitle(cat.name),
                                // Kolor ma kropka, bo jasny napis ginął na jasnej karcie.
                                color = LiquidColors.ink(alpha = 0.92f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (cat.minutes > 0) ScreenTimeHub.formatDuration(cat.minutes) else "—",
                            color = LiquidColors.ink(alpha = 0.78f),
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
}

private const val RADAR_REST = 0.35f

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LocationCompassWideWidget(
    locationData: LocationCompassData,
    isEditMode: Boolean,
    onLongClick: () -> Unit,
    isLiveActive: Boolean = true
) {
    val context = LocalContext.current
    val magnetic by rememberCompassHeadingState(enabled = !isEditMode && isLiveActive)
    // Igła pokazuje północ magnetyczną, a mapa prawdziwą. W Ameryce czy Australii różnią się nawet o kilkanaście stopni.
    val declination = remember(locationData.lat, locationData.lon) {
        GeomagneticField(locationData.lat.toFloat(), locationData.lon.toFloat(), 0f, System.currentTimeMillis()).declination
    }
    val hasCompass = !magnetic.isNaN()
    val heading = if (hasCompass) (magnetic + declination + 360f) % 360f else 0f
    val cardinal = remember(heading) { LocationCompassHub.headingToCardinal(heading) }

    // Trzy fale po pokazaniu widżetu, potem spokój.
    val wave = remember { Animatable(RADAR_REST) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(isLiveActive, owner) {
        wave.snapTo(RADAR_REST)
        if (isLiveActive) owner.whileOnTop {
            repeat(3) {
                wave.snapTo(0f)
                wave.animateTo(1f, tween(durationMillis = 2400, easing = FastOutSlowInEasing))
            }
            wave.snapTo(RADAR_REST)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = null,
                indication = null,
                enabled = !isEditMode,
                onClick = {
                    LocationCompassHub.openMapsApp(
                        context = context,
                        lat = locationData.lat,
                        lon = locationData.lon,
                        label = locationData.placeTitle
                    )
                },
                onLongClick = onLongClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .coverBeside(128.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(LiquidColors.ink(alpha = 0.11f))
                .border(0.9.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(20.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f

                drawCircle(
                    color = LiquidColors.ink(alpha = 0.28f),
                    radius = maxR,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawCircle(
                    color = LiquidColors.ink(alpha = 0.14f),
                    radius = maxR * 0.62f,
                    center = center,
                    style = Stroke(width = 0.9.dp.toPx())
                )

                drawCircle(
                    color = LiquidColors.Accent.copy(alpha = (1f - wave.value) * 0.42f),
                    radius = maxR * (0.20f + wave.value * 0.78f),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                rotate(degrees = -heading, pivot = center) {
                    val northNeedle = Path().apply {
                        moveTo(center.x, center.y - maxR * 0.76f)
                        lineTo(center.x + 5.dp.toPx(), center.y)
                        lineTo(center.x - 5.dp.toPx(), center.y)
                        close()
                    }
                    drawPath(northNeedle, LiquidColors.DangerStrong)

                    val southNeedle = Path().apply {
                        moveTo(center.x, center.y + maxR * 0.76f)
                        lineTo(center.x + 5.dp.toPx(), center.y)
                        lineTo(center.x - 5.dp.toPx(), center.y)
                        close()
                    }
                    drawPath(southNeedle, LiquidColors.ink(alpha = 0.78f))
                }

                drawCircle(
                    color = LiquidColors.Ink,
                    radius = 3.5.dp.toPx(),
                    center = center
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.COMPASS,
                        size = 13.dp,
                        tint = LiquidColors.Accent
                    )
                    Text(
                        text = if (hasCompass) "$cardinal • ${heading.toInt()}°" else str(R.string.no_compass),
                        color = LiquidColors.accentOr(Color(0xFF9BE4FF)),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                MarqueeText(
                    text = locationData.placeTitle,
                    color = LiquidColors.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                MarqueeText(
                    text = locationData.subtitle,
                    color = LiquidColors.ink(alpha = 0.72f),
                    fontSize = 12.sp
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LiquidColors.ink(alpha = 0.14f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                LiquidIcon(LiquidIconKind.PIN, size = 12.dp, tint = LiquidColors.Ink)
                Text(
                    text = str(R.string.open_in_maps),
                    color = LiquidColors.Ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

fun TodayWidgetEntry.canCycleSize(): Boolean {
    if (isNativeAppWidget) return true
    return when (builtInType) {
        WidgetType.CLOCK_WIDE, WidgetType.CLOCK_ANALOG_SMALL, WidgetType.AT_A_GLANCE_SLIM,
        WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE,
        WidgetType.WEATHER_SMALL, WidgetType.WEATHER_WIDE, WidgetType.WEATHER_LARGE,
        WidgetType.MUSIC_SMALL, WidgetType.MUSIC_WIDE,
        WidgetType.NOTES_SMALL, WidgetType.NOTES_WIDE,
        WidgetType.CALENDAR_SMALL, WidgetType.CALENDAR_WIDE, WidgetType.CALENDAR_MONTH_LARGE,
        WidgetType.TIMER_SMALL, WidgetType.TIMER_WIDE,
        WidgetType.BATTERY_SMALL, WidgetType.BLUETOOTH_BATTERY_WIDE,
        WidgetType.STEPS_SMALL, WidgetType.STEPS_WIDE,
        WidgetType.HABITS_COUNTDOWN_SMALL, WidgetType.HABITS_COUNTDOWN_WIDE,
        WidgetType.CURRENCY_SMALL, WidgetType.CURRENCY_WIDE,
        WidgetType.SYSTEM_MONITOR_SMALL, WidgetType.SYSTEM_MONITOR_WIDE, WidgetType.OWN -> true
        else -> false
    }
}

fun TodayWidgetEntry.cycledSize(): TodayWidgetEntry {
    if (isNativeAppWidget) {
        val next = when {
            colSpan <= 2 -> NativeWidgetSize.WIDE_4X2
            rowSpan <= 2 -> NativeWidgetSize.LARGE_4X4
            else -> NativeWidgetSize.SMALL_2X2
        }
        return copy(colSpan = next.colSpan, rowSpan = next.rowSpan)
    }
    if (builtInType == WidgetType.OWN) return when {
        colSpan <= 2 -> copy(colSpan = 4, rowSpan = 2)
        rowSpan == 2 -> copy(rowSpan = 4)
        rowSpan > 2 -> copy(rowSpan = 1)
        else -> copy(colSpan = 2, rowSpan = 2)
    }
    val nextType = builtInType?.let { it.nextSize() ?: it } ?: return this
    return copy(
        builtInType = nextType,
        colSpan = nextType.colSpan,
        rowSpan = nextType.rowSpan
    )
}

@Composable
fun TodayViewPage(
    todayWidgets: List<TodayWidgetEntry>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    isEditMode: Boolean,
    onSetEditMode: (Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAddWidgetPicker: () -> Unit,
    onReorderTodayWidgets: (List<TodayWidgetEntry>) -> Unit,
    onResizeTodayEntry: (TodayWidgetEntry) -> Unit,
    onRemoveTodayEntry: (TodayWidgetEntry) -> Unit,
    onResetDefault: () -> Unit,
    /** Przytrzymanie widżetu poza trybem edycji (menu kontekstowe, jak na pulpicie). */
    onWidgetLongPress: (TodayWidgetEntry, Rect?) -> Unit = { _, _ -> onSetEditMode(true) },
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWeather: () -> Unit,
    focusProfiles: List<FocusProfile> = emptyList(),
    activeProfileId: String = FOCUS_PROFILE_NORMAL_ID,
    onSelectFocusProfile: (String) -> Unit = {},
    isVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val glassPalette = LocalGlassPalette.current
    val tiltState = LocalTiltState.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }
    val scrollState = rememberScrollState()
    val lensOn = LocalLiquidLens.current && lensSupported()
    val lensSurface = rememberLensSurface()
    // Tryb pulpitu stoi w miejscu razem z wyszukiwaniem. Na niskim ekranie zabrałby za dużo miejsca,
    // więc tam przewija się z widżetami.
    val pinned = !isEditMode && LocalConfiguration.current.screenHeightDp >= PINNED_HEADER_MIN_HEIGHT
    val headerPx = remember { mutableIntStateOf(0) }

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragVisualOffset by remember { mutableStateOf(Offset.Zero) }
    var lastSwapMs by remember { mutableLongStateOf(0L) }
    var autoScrollVelocityPx by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }
    var viewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }

    val latestWidgets by rememberUpdatedState(todayWidgets)
    val latestOnReorder by rememberUpdatedState(onReorderTodayWidgets)
    val latestOnSetEditMode by rememberUpdatedState(onSetEditMode)

    LaunchedEffect(isEditMode) {
        if (!isEditMode) {
            draggingId = null
            dragVisualOffset = Offset.Zero
            autoScrollVelocityPx = 0f
        }
    }

    LaunchedEffect(todayWidgets) {
        val validIds = todayWidgets.map { it.id }.toSet()
        itemBounds.keys.retainAll(validIds)
        if (draggingId != null && draggingId !in validIds) {
            draggingId = null
            dragVisualOffset = Offset.Zero
            autoScrollVelocityPx = 0f
        }
    }

    fun tryLiveSwap(entryId: String) {
        val now = System.currentTimeMillis()
        if (now - lastSwapMs < 190L) return

        val currentRect = itemBounds[entryId] ?: return
        val draggedCenter = currentRect.center + dragVisualOffset

        val targetEntry = itemBounds.entries.firstOrNull { (otherId, rect) ->
            otherId != entryId && rect.contains(draggedCenter)
        } ?: return

        val list = latestWidgets
        val fromIdx = list.indexOfFirst { it.id == entryId }
        val toIdx = list.indexOfFirst { it.id == targetEntry.key }
        if (fromIdx == -1 || toIdx == -1 || fromIdx == toIdx) return

        val mutable = list.toMutableList()
        val moved = mutable.removeAt(fromIdx)
        mutable.add(toIdx, moved)

        lastSwapMs = now
        val targetRect = targetEntry.value
        dragVisualOffset += (currentRect.topLeft - targetRect.topLeft)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        latestOnReorder(mutable)
    }

    LaunchedEffect(draggingId) {
        val activeId = draggingId ?: return@LaunchedEffect
        while (draggingId == activeId) {
            val v = autoScrollVelocityPx
            if (v != 0f) {
                val consumed = scrollState.dispatchRawDelta(v)
                if (consumed != 0f) {
                    dragVisualOffset = Offset(dragVisualOffset.x, dragVisualOffset.y + consumed)
                    tryLiveSwap(activeId)
                }
            }
            delay(16L)
        }
    }

    fun handleLiveDrag(entryId: String, delta: Offset) {
        val draggedEntry = todayWidgets.find { it.id == entryId }
        val constrainedDelta = if (draggedEntry != null && draggedEntry.colSpan > 2) {
            Offset(0f, delta.y)
        } else {
            delta
        }
        dragVisualOffset += constrainedDelta
        tryLiveSwap(entryId)

        val currentRect = itemBounds[entryId]
        val parent = containerCoords
        val vp = viewportCoords
        if (currentRect != null && parent != null && vp != null && parent.isAttached && vp.isAttached && viewportHeightPx > 120f) {
            val centerInContainer = currentRect.center + dragVisualOffset
            val centerInVp = vp.localPositionOf(parent, centerInContainer)
            val edgeZonePx = with(density) { 88.dp.toPx() }
            val topZonePx = edgeZonePx + if (lensOn) with(density) { PAGE_HEADER.toPx() } else 0f
            autoScrollVelocityPx = when {
                centerInVp.y < topZonePx -> {
                    val f = ((topZonePx - centerInVp.y) / edgeZonePx).coerceIn(0f, 1f)
                    -18f * f - 4f
                }
                centerInVp.y > viewportHeightPx - edgeZonePx -> {
                    val f = ((centerInVp.y - (viewportHeightPx - edgeZonePx)) / edgeZonePx).coerceIn(0f, 1f)
                    18f * f + 4f
                }
                else -> 0f
            }
        } else {
            autoScrollVelocityPx = 0f
        }
    }

    val gapPx = with(density) { 12.dp.toPx().toInt() }
    val slimHeightPx = with(density) { 78.dp.toPx().toInt() }
    val smallHeightPx = with(density) { 166.dp.toPx().toInt() }
    val calcHeightPx = with(density) { 182.dp.toPx().toInt() }
    val largeHeightPx = with(density) { 344.dp.toPx().toInt() }

    @Composable
    fun FocusStrip(modifier: Modifier = Modifier) {
        FocusProfileStrip(
            profiles = focusProfiles,
            activeProfileId = activeProfileId,
            settings = settings,
            onSelectProfile = onSelectFocusProfile,
            modifier = modifier
        )
    }

    // Z soczewką widżety przejeżdżają pod paskiem i się w nim wyginają, bez niej lista zaczyna się dopiero pod nim.
    Box(modifier = modifier.fillMaxSize()) {
        // Nagłówek (a w edycji przyciski) stoi w miejscu jak w Bibliotece, przewija się tylko to, co pod nim.
        MotionSlot(0.5f, Modifier.zIndex(1f).fillMaxWidth()) { Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { headerPx.intValue = it.height }
                // Palec na nagłówku też przewija widżety, bo zajmuje on sporą część ekranu.
                .scrollable(scrollState, Orientation.Vertical, enabled = !isEditMode, reverseDirection = true)
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp)
        ) {
            if (isEditMode) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PAGE_PILL)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(backdrop)
                                .background(fill)
                                .liquidFrostGlassSurface(glass.glassFrost)
                                .lightGlassEdge(RoundedCornerShape(50), glass)
                                .border(1.dp, rim, RoundedCornerShape(50))
                                .clickable { onOpenAddWidgetPicker() }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            LiquidIcon(LiquidIconKind.PLUS, size = 13.dp, tint = LiquidColors.Ink)
                            Text(
                                text = str(R.string.widget),
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(backdrop)
                                .background(fill)
                                .liquidFrostGlassSurface(glass.glassFrost)
                                .lightGlassEdge(RoundedCornerShape(50), glass)
                                .border(1.dp, rim, RoundedCornerShape(50))
                                .clickable { onResetDefault() }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = str(R.string.reset),
                                color = LiquidColors.ink(alpha = 0.86f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            // Ten sam szklany przycisk „Gotowe” co w pasku edycji pulpitu.
                            .background(backdrop)
                            .background(fill)
                            .liquidFrostGlassSurface(glass.glassFrost)
                            .lightGlassEdge(RoundedCornerShape(50), glass)
                            .border(1.dp, rim, RoundedCornerShape(50))
                            .clickable { onSetEditMode(false) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = str(R.string.done),
                            color = LiquidColors.Ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PAGE_PILL)
                        .then(lensSurface.glass("szukaj"))
                        .wallpaperRim(PAGE_PILL / 2, water = true)
                        .clip(RoundedCornerShape(50))
                        .background(backdrop)
                        .background(fill)
                        .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                        .lightGlassEdge(RoundedCornerShape(50), glass)
                        .border(1.1.dp, rim, RoundedCornerShape(50))
                        .clickable { onOpenSearch() }
                        .padding(horizontal = 18.dp)
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.SEARCH,
                        size = 18.dp,
                        tint = LiquidColors.ink(alpha = 0.80f)
                    )
                    Spacer(modifier = Modifier.width(9.dp))
                    Text(
                        text = str(R.string.search),
                        modifier = lensSurface.label("szukaj"),
                        color = LiquidColors.ink(alpha = 0.86f),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (pinned && focusProfiles.isNotEmpty()) {
                    DisposableEffect(lensSurface) { onDispose { lensSurface.remove("tryb") } }
                    FocusStrip(lensSurface.glass("tryb", FOCUS_STRIP_CORNER).wallpaperRim(FOCUS_STRIP_CORNER, water = true))
                }
            }
        } }

        CompositionLocalProvider(LocalRimSurface provides lensSurface) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (lensOn) Modifier else Modifier.belowHeader(headerPx))
                .onGloballyPositioned { coords ->
                    viewportCoords = coords
                    viewportHeightPx = coords.size.height.toFloat()
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (!isEditMode) {
                            Modifier.pointerInput(Unit) {
                                detectTapGestures(
                                    onLongPress = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestOnSetEditMode(true)
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
                    .pageEdges(scrollState, lensSurface, PAGE_HEADER, glass = !isEditMode)
                    .verticalScroll(state = scrollState, enabled = draggingId == null)
                    .padding(
                        start = 16.dp,
                        end = if (isEditMode && scrollState.maxValue > 0) 24.dp else 16.dp,
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 18.dp
                    )
            ) {
                if (lensOn) Spacer(modifier = Modifier.belowHeader(headerPx))
                if (isEditMode) {
                    Text(
                        text = str(R.string.scroll_normally_or_with_the_side),
                        color = LiquidColors.ink(alpha = 0.64f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(bottom = 10.dp, start = 2.dp)
                    )
                } else {
                    if (!pinned && focusProfiles.isNotEmpty()) {
                        MotionSlot(0.5f) { FocusStrip(Modifier.wallpaperRim(FOCUS_STRIP_CORNER, water = true)) }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }

                if (todayWidgets.isEmpty()) {
                    MotionSlot(0.5f) { Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .wallpaperRim(26.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(backdrop)
                            .background(fill)
                            .lightGlassEdge(RoundedCornerShape(26.dp), glass)
                            .border(1.1.dp, rim, RoundedCornerShape(26.dp))
                            .clickable {
                                if (isEditMode) onOpenAddWidgetPicker() else onSetEditMode(true)
                            }
                            .padding(20.dp)
                    ) {
                        Text(
                            text = if (isEditMode) {
                                str(R.string.tap_widget_at_the_top_to)
                            } else {
                                str(R.string.no_widgets_on_the_today_page)
                            },
                            color = LiquidColors.ink(alpha = 0.80f),
                            fontSize = 13.sp
                        )
                    } }
                } else {
                    val slotX = remember(todayWidgets) { todaySlotX(todayWidgets) }
                    Layout(
                        content = {
                            todayWidgets.forEachIndexed { index, entry ->
                                val isDragged = draggingId == entry.id
                                key("today_${entry.id}") {
                                    MotionSlot(slotX[index], enabled = !isDragged) { TodayEditableCardSlot(
                                        entry = entry,
                                        settings = settings,
                                        liveDataMap = liveDataMap,
                                        hasNotificationAccess = hasNotificationAccess,
                                        widgetExtras = widgetExtras,
                                        isEditMode = isEditMode,
                                        isDragged = isDragged,
                                        dragOffset = if (isDragged) dragVisualOffset else Offset.Zero,
                                        isLiveActive = isVisible && !isEditMode,
                                        onDragStart = {
                                            // Poza edycją karta zawibrowała już przy podniesieniu (iconDrag).
                                            if (isEditMode) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            draggingId = entry.id
                                            dragVisualOffset = Offset.Zero
                                            autoScrollVelocityPx = 0f
                                        },
                                        onDragDelta = { delta -> handleLiveDrag(entry.id, delta) },
                                        onDragEnd = {
                                            if (draggingId == entry.id) {
                                                draggingId = null
                                                dragVisualOffset = Offset.Zero
                                                autoScrollVelocityPx = 0f
                                            }
                                        },
                                        onEnterEditMode = { onSetEditMode(true) },
                                        onLongPressEntry = { anchor -> onWidgetLongPress(entry, anchor) },
                                        onResizeEntry = { onResizeTodayEntry(entry) },
                                        onRemoveEntry = { onRemoveTodayEntry(entry) },
                                        onLaunchApp = onLaunchApp,
                                        onOpenNotificationSettings = onOpenNotificationSettings,
                                        onRefreshWeather = onRefreshWeather
                                    ) }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { containerCoords = it }
                    ) { measurables, constraints ->
                        val totalW = constraints.maxWidth.coerceAtLeast(1)
                        val halfW = ((totalW - gapPx) / 2).coerceAtLeast(1)

                        val placeables = ArrayList<androidx.compose.ui.layout.Placeable>(measurables.size)
                        val positionsX = IntArray(measurables.size)
                        val positionsY = IntArray(measurables.size)

                        var y = 0
                        var i = 0
                        while (i < measurables.size && i < todayWidgets.size) {
                            val entry = todayWidgets[i]
                            val isSmall = entry.colSpan <= 2 && entry.rowSpan <= 2
                            val nextIsSmall = (i + 1 < todayWidgets.size) &&
                                todayWidgets[i + 1].colSpan <= 2 &&
                                todayWidgets[i + 1].rowSpan <= 2

                            if (isSmall && nextIsSmall) {
                                val p1 = measurables[i].measure(Constraints.fixed(halfW, smallHeightPx))
                                val p2 = measurables[i + 1].measure(Constraints.fixed(halfW, smallHeightPx))
                                placeables.add(p1)
                                positionsX[i] = 0
                                positionsY[i] = y
                                itemBounds[entry.id] = Rect(0f, y.toFloat(), halfW.toFloat(), (y + smallHeightPx).toFloat())

                                placeables.add(p2)
                                positionsX[i + 1] = halfW + gapPx
                                positionsY[i + 1] = y
                                itemBounds[todayWidgets[i + 1].id] = Rect(
                                    (halfW + gapPx).toFloat(),
                                    y.toFloat(),
                                    (halfW + gapPx + halfW).toFloat(),
                                    (y + smallHeightPx).toFloat()
                                )

                                y += smallHeightPx + gapPx
                                i += 2
                            } else if (isSmall) {
                                val p = measurables[i].measure(Constraints.fixed(halfW, smallHeightPx))
                                placeables.add(p)
                                positionsX[i] = 0
                                positionsY[i] = y
                                itemBounds[entry.id] = Rect(0f, y.toFloat(), halfW.toFloat(), (y + smallHeightPx).toFloat())

                                y += smallHeightPx + gapPx
                                i += 1
                            } else {
                                val h = when {
                                    entry.rowSpan <= 1 -> slimHeightPx
                                    entry.rowSpan >= 4 -> largeHeightPx
                                    entry.builtInType == WidgetType.CALCULATOR_WIDE -> calcHeightPx
                                    else -> smallHeightPx
                                }
                                val p = measurables[i].measure(Constraints.fixed(totalW, h))
                                placeables.add(p)
                                positionsX[i] = 0
                                positionsY[i] = y
                                itemBounds[entry.id] = Rect(0f, y.toFloat(), totalW.toFloat(), (y + h).toFloat())

                                y += h + gapPx
                                i += 1
                            }
                        }

                        val totalH = (y - gapPx).coerceAtLeast(0)
                        layout(totalW, totalH) {
                            for (idx in placeables.indices) {
                                val z = if (todayWidgets.getOrNull(idx)?.id == draggingId) 30f else 1f
                                placeables[idx].placeRelative(positionsX[idx], positionsY[idx], zIndex = z)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                MotionSlot(0.5f) { Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(backdrop)
                            .background(fill)
                            .lightGlassEdge(RoundedCornerShape(50), glass)
                            .border(1.dp, rim, RoundedCornerShape(50))
                            .clickable {
                                if (isEditMode) onOpenAddWidgetPicker() else onSetEditMode(true)
                            }
                            .padding(horizontal = 24.dp, vertical = 10.dp)
                    ) {
                        if (isEditMode) {
                            LiquidIcon(LiquidIconKind.PLUS, size = 14.dp, tint = LiquidColors.Ink)
                        }
                        Text(
                            text = if (isEditMode) str(R.string.add_widget) else str(R.string.edit),
                            color = LiquidColors.Ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } }

                Spacer(modifier = Modifier.height(26.dp))
            }

            if (isEditMode && scrollState.maxValue > 0) {
                TodayEditSideScrollbar(
                    scrollState = scrollState,
                    onScrollToFraction = { frac ->
                        val target = (frac.coerceIn(0f, 1f) * scrollState.maxValue).toInt()
                        scope.launch { scrollState.scrollTo(target) }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 3.dp, top = if (lensOn) PAGE_HEADER + 8.dp else 8.dp, bottom = 28.dp)
                )
            }
        }
        }
    }
}

/** Środek każdej karty w poziomie: dwie małe obok siebie dzielą rząd, a sama mała stoi po lewej. */
internal fun todaySlotX(entries: List<TodayWidgetEntry>): List<Float> {
    fun small(i: Int) = entries.getOrNull(i)?.let { it.colSpan <= 2 && it.rowSpan <= 2 } == true
    val places = ArrayList<Float>(entries.size)
    while (places.size < entries.size) {
        val i = places.size
        if (small(i)) places += 0.25f else places += 0.5f
        if (small(i) && small(i + 1)) places += 0.75f
    }
    return places
}

/** Od tej wysokości ekranu (dp) tryb pulpitu mieści się w nieruchomym nagłówku. */
private const val PINNED_HEADER_MIN_HEIGHT = 560

/**
 * Miejsce na nagłówek, który stoi nad listą. Nagłówek jest mierzony wcześniej w tym samym przebiegu,
 * więc lista od pierwszej klatki zaczyna się we właściwym miejscu.
 */
private fun Modifier.belowHeader(headerPx: IntState): Modifier = layout { measurable, constraints ->
    val top = headerPx.intValue
    if (constraints.hasBoundedHeight) {
        val height = (constraints.maxHeight - top).coerceAtLeast(0)
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = height))
        layout(placeable.width, placeable.height + top) { placeable.place(0, top) }
    } else {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height + top) { placeable.place(0, top) }
    }
}

@Composable
private fun TodayEditSideScrollbar(
    scrollState: androidx.compose.foundation.ScrollState,
    onScrollToFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnScroll by rememberUpdatedState(onScrollToFraction)
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var isDraggingThumb by remember { mutableStateOf(false) }

    val progress = if (scrollState.maxValue > 0) {
        (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val trackWidth by animateDpAsState(
        targetValue = if (isDraggingThumb) 8.dp else 5.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "sideScrollWidth"
    )

    fun scrollToY(y: Float) {
        val f = (y / trackHeightPx).coerceIn(0f, 1f)
        latestOnScroll(f)
    }

    BoxWithConstraints(
        contentAlignment = Alignment.TopEnd,
        modifier = modifier
            .width(28.dp)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset -> scrollToY(offset.y) }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        isDraggingThumb = true
                        scrollToY(offset.y)
                    },
                    onDragEnd = { isDraggingThumb = false },
                    onDragCancel = { isDraggingThumb = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        scrollToY(change.position.y)
                    }
                )
            }
    ) {
        val thumbHeight = (maxHeight * 0.24f).coerceIn(48.dp, 108.dp)
        val travel = (maxHeight - thumbHeight).coerceAtLeast(0.dp)

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 2.dp)
                .width(trackWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(LiquidColors.ink(alpha = if (isDraggingThumb) 0.22f else 0.12f))
                .border(0.6.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(50))
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 2.dp)
                .offset(y = travel * progress)
                .width(trackWidth)
                .height(thumbHeight)
                .clip(RoundedCornerShape(50))
                .background(LiquidColors.ink(alpha = if (isDraggingThumb) 0.92f else 0.68f))
                .border(0.8.dp, LiquidColors.inkLine(alpha = 0.90f), RoundedCornerShape(50))
        )
    }
}

@Composable
private fun TodayEditableCardSlot(
    entry: TodayWidgetEntry,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    isEditMode: Boolean,
    isDragged: Boolean,
    dragOffset: Offset,
    isLiveActive: Boolean,
    onDragStart: () -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onEnterEditMode: () -> Unit,
    onLongPressEntry: (Rect?) -> Unit,
    onResizeEntry: () -> Unit,
    onRemoveEntry: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWeather: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestIsEditMode by rememberUpdatedState(isEditMode)
    val slotAnchor = rememberLayoutAnchor()
    var isHeld by remember { mutableStateOf(false) }
    val latestOnLongPressEntry by rememberUpdatedState(onLongPressEntry)
    // Tylko poza trybem edycji: w edycji przytrzymanie chwyta kartę do przesunięcia.
    val openMenu: () -> Unit = { if (!latestIsEditMode) latestOnLongPressEntry(slotAnchor.bounds) }
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    // Kąt i skalę czyta dopiero warstwa. Odczyt tutaj składałby całą kartę od nowa w każdej klatce.
    val jiggleAngle: State<Float>? = if (isEditMode && !isDragged) {
        val phaseShift = remember(entry.id) { if ((entry.id.hashCode() and 1) == 0) 1f else -1f }
        val inf = rememberInfiniteTransition(label = "todayJiggle")
        inf.animateFloat(
            initialValue = -0.85f * phaseShift,
            targetValue = 0.85f * phaseShift,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 150, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "todayJiggleAngle"
        )
    } else {
        null
    }

    val dragScale = animateFloatAsState(
        targetValue = if (isDragged || isHeld) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium),
        label = "todayDragScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(slotAnchor.modifier)
            .zIndex(if (isDragged) 30f else 1f)
            .iconDrag(
                key = entry.id,
                enabled = !isEditMode,
                immediate = false,
                onHold = { isHeld = it },
                onMenu = { openMenu() },
                onStart = onDragStart,
                onDelta = onDragDelta,
                onEnd = { onDragEnd() }
            )
            .graphicsLayer {
                translationX = dragOffset.x
                translationY = dragOffset.y
                scaleX = dragScale.value
                scaleY = scaleX
                rotationZ = jiggleAngle?.value ?: 0f
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isEditMode) {
                        Modifier.pointerInput(entry.id, "todayEdit") {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!latestIsEditMode) return@awaitEachGesture
                                val startPos = down.position
                                val slop = viewConfiguration.touchSlop * 0.85f
                                var grabbed = false
                                try {
                                    val movedOrReleased = withTimeoutOrNull(180L) {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val ch = event.changes.firstOrNull { it.id == down.id }
                                            if (ch == null || !ch.pressed) return@withTimeoutOrNull true
                                            if ((ch.position - startPos).getDistance() > slop) return@withTimeoutOrNull true
                                        }
                                    }
                                    if (movedOrReleased == null) {
                                        grabbed = true
                                        down.consume()
                                        latestOnDragStart()
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val ch = event.changes.firstOrNull { it.id == down.id }
                                            if (ch == null || !ch.pressed) break
                                            val delta = ch.positionChange()
                                            ch.consume()
                                            if (delta != Offset.Zero) {
                                                latestOnDragDelta(delta)
                                            }
                                        }
                                    }
                                } finally {
                                    if (grabbed) {
                                        latestOnDragEnd()
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier.semantics {
                            onLongClick(str(R.string.options)) {
                                openMenu()
                                true
                            }
                        }
                    }
                )
        ) {
            if (entry.isNativeAppWidget && entry.appWidgetId != null) {
                NativeAppWidgetCard(
                    appWidgetId = entry.appWidgetId,
                    fallbackLabel = entry.appWidgetLabel,
                    settings = settings,
                    isEditMode = isEditMode,
                    isHighlighted = isDragged,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (entry.builtInType != null) {
                WidgetCard(
                    widgetType = entry.builtInType,
                    own = entry.own,
                    settings = settings,
                    liveDataMap = liveDataMap,
                    hasNotificationAccess = hasNotificationAccess,
                    widgetExtras = widgetExtras,
                    isEditMode = isEditMode,
                    isHighlighted = isDragged,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onRefreshWeather = onRefreshWeather,
                    // Przytrzymanie obsługuje iconDrag na całej karcie.
                    onEnterEditMode = {},
                    isLiveActive = isLiveActive,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (isEditMode && !isDragged) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-5).dp, y = (-5).dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1F242D).copy(alpha = 0.90f))
                    .border(1.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                    .clickable { onRemoveEntry() }
            ) {
                LiquidIcon(
                    kind = LiquidIconKind.MINUS,
                    size = 17.dp,
                    tint = Color.White,
                    strokeWidthDp = 2.dp
                )
            }

            if (entry.canCycleSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF1A202B).copy(alpha = 0.88f))
                        .border(1.dp, Color.White.copy(alpha = 0.68f), RoundedCornerShape(50))
                        .clickable { onResizeEntry() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    LiquidIcon(kind = LiquidIconKind.RESIZE, size = 12.dp, tint = Color.White, strokeWidthDp = 1.8.dp)
                    Text(
                        text = "${entry.colSpan}×${entry.rowSpan}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
