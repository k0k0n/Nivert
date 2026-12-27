package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Kryjąca karta w stałych kolorach: polecenie musi być czytelne na każdej tapecie i w każdym motywie.
private val Fill = Color(0xFF101736)
private val Edge = Color(0xFF8BE9FF)
private val Soft = Color(0xFFD9E0F4)

private const val PRAISE_MS = 1_100L

private fun StartStage.tourView() = TourView(
    place = when (pagerState.currentPage) {
        0 -> TourPlace.OTHER
        appLibraryPageIndex -> TourPlace.LIBRARY
        else -> TourPlace.HOME
    },
    menu = when (val target = hapticTarget) {
        null -> TourMenu.NONE
        is HapticMenuTarget.LibraryTarget -> TourMenu.LIBRARY
        is HapticMenuTarget.HomeTarget, is HapticMenuTarget.DockTarget, is HapticMenuTarget.DockFolderTarget -> TourMenu.ICON
        else -> TourMenu.OTHER
    },
    held = Tour.iconHeld,
    editing = isEditMode,
    picking = showWidgetPicker || widgetCreator != null,
    searching = showSearch,
    apps = state.items.filter { it.isApp }.mapTo(HashSet()) { it.id },
    canAdd = apps.any { !TileGridEngine.isAppVisibleOnHome(state, it.packageName) },
    widgets = state.items.filter { it.isWidget }.mapTo(HashSet()) { it.id },
    spots = state.items.associate { it.id to Triple(it.page, it.col, it.row) }
)

/** Zaczyna naukę od czystego pulpitu. */
internal fun StartStage.startTour() {
    overlays.closeAll()
    isEditMode = false
    isTodayEditMode = false
    // Najpierw pulpit: włączona z Biblioteki od razu zaliczałaby pierwsze ćwiczenie.
    scope.launch {
        pagerState.animateScrollToPage(1)
        Tour.go(context, TourStep.entries.first())
    }
}

/**
 * Karta z jednym poleceniem naraz. Pulpit pod nią działa normalnie: ćwiczy się na prawdziwych ikonach,
 * a następne polecenie przychodzi dopiero, gdy poprzednie się uda.
 */
@Composable
internal fun StartStage.TourWindow() {
    val running by Tour.step.collectAsState()
    val step = running ?: return
    if (isLoading) return
    val now by remember { derivedStateOf { tourView() } }
    var praise by remember(step) { mutableStateOf(false) }

    LaunchedEffect(step) {
        val from = tourView()
        snapshotFlow { tourView() }.first { TourRules.isDone(step, from, it) }
        // Od razu spełnione na starcie kroku, np. ktoś sam wrócił już na pulpit: bez pochwały za nic.
        if (!TourRules.isDone(step, from, from)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            praise = true
            delay(PRAISE_MS)
        }
        Tour.go(context, TourRules.next(step))
    }

    // Pod wyszukiwarką, Ustawieniami i folderem karta czeka schowana.
    val clear = !overlays.anyOpenExcept(
        StartOverlay.HapticMenu::class, StartOverlay.WidgetPicker::class, StartOverlay.WidgetCreator::class,
        StartOverlay.LibraryCategory::class
    )
    // Karta nie może zasłaniać tego, o czym mówi: przycisków edycji u góry, otwartego menu ani napisu „Szukaj”.
    val screen = LocalConfiguration.current.screenHeightDp
    val anchor = hapticTarget?.anchorBounds?.center?.y?.let { it / context.resources.displayMetrics.density }
    val low = when {
        isEditMode || now.picking -> true
        anchor != null -> anchor < screen / 2f
        // W Bibliotece pierwszy rząd stoi pod samą górą i nie dałoby się go spod karty wysunąć.
        else -> now.place == TourPlace.LIBRARY
    }
    AnimatedVisibility(visible = clear, enter = fadeIn(tween(220)), exit = fadeOut(tween(120))) {
        Box(
            contentAlignment = if (low) Alignment.BottomCenter else Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(10.dp)
        ) {
            TourCard(
                // Przesunięcie zaczęte na karcie też zmienia stronę: to ten sam ruch, którego karta uczy.
                modifier = Modifier.stopAtLastPage(pagerState).scrollable(
                    state = pagerState,
                    orientation = Orientation.Horizontal,
                    enabled = now.menu == TourMenu.NONE && !now.picking && !now.editing,
                    reverseDirection = true,
                    flingBehavior = PagerDefaults.flingBehavior(pagerState)
                ),
                step = step,
                hint = TourRules.hint(step, now),
                praise = praise,
                // Menu i lista widżetów bywają wysokie i nie mogą chować się pod kartą.
                small = now.menu != TourMenu.NONE || now.picking,
                maxHeight = screen * 0.46f,
                onNext = { Tour.go(context, TourRules.next(step)) },
                onEnd = { Tour.go(context, null) }
            )
        }
    }
}

@Composable
private fun TourCard(modifier: Modifier, step: TourStep, hint: TourHint, praise: Boolean, small: Boolean, maxHeight: Float, onNext: () -> Unit, onEnd: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Fill)
            .border(2.dp, Edge, shape)
            // Stuknięcie w kartę nie trafia w ikonę pod nią.
            .keepsTaps()
            .heightIn(max = maxHeight.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = if (small) 16.dp else 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            if (praise || hint.move == null) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(60.dp)) {
                    LiquidIcon(LiquidIconKind.CHECK, size = 40.dp, tint = Edge, strokeWidthDp = 3.dp)
                }
            } else {
                MovePicture(hint.move)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!small) TourRules.number(step)?.let { (at, all) ->
                    Text(str(R.string.tour_step_of, at, all), color = Soft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (praise || !small) Text(str(if (praise) R.string.tour_well_done else hint.title), color = Color.White, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                if (!praise) Text(str(hint.text), color = Color.White, fontSize = 17.sp, lineHeight = 24.sp)
            }
        }
        if (step == TourStep.END) {
            TourButton(str(R.string.tour_close), Modifier.fillMaxWidth(), filled = true, onEnd)
        } else if (!small) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TourButton(str(R.string.tour_stop), onClick = onEnd)
                if (!praise) TourButton(str(R.string.tour_skip), onClick = onNext)
            }
        }
    }
}

@Composable
private fun TourButton(label: String, modifier: Modifier = Modifier, filled: Boolean = false, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (filled) Color.White else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = if (filled) 14.dp else 4.dp)
    ) {
        Text(label, color = if (filled) Fill else Soft, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Ruch palca: kropka jedzie w stronę przesunięcia, a przy przytrzymaniu stoi i dookoła niej wypełnia się obręcz. */
@Composable
private fun MovePicture(move: TourMove) {
    val phase by rememberInfiniteTransition(label = "move").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (move == TourMove.HOLD) 1_900 else 1_200, delayMillis = 250, easing = if (move == TourMove.HOLD) LinearEasing else FastOutSlowInEasing), RepeatMode.Restart),
        label = "move"
    )
    Canvas(Modifier.size(60.dp).clearAndSetSemantics {}) {
        val finger = 11.dp.toPx()
        val line = 3.dp.toPx()
        val ring = size.minDimension / 2 - line
        val travel = size.width / 2 - finger
        when (move) {
            TourMove.LEFT, TourMove.RIGHT, TourMove.DRAG -> {
                val way = if (move == TourMove.LEFT) -1f else 1f
                val from = center - Offset(travel * way, if (move == TourMove.DRAG) travel * 0.6f else 0f)
                val to = center + Offset(travel * way, if (move == TourMove.DRAG) travel * 0.6f else 0f)
                val at = from + (to - from) * phase
                drawLine(Edge.copy(alpha = 0.35f), from, to, line, StrokeCap.Round)
                drawLine(Edge, from, at, line, StrokeCap.Round)
                drawCircle(Color.White, finger, at)
            }
            TourMove.HOLD -> {
                // Obręcz się wypełnia, a potem palec się unosi: menu otwiera dopiero puszczenie.
                val filled = (phase / 0.7f).coerceAtMost(1f)
                val up = ((phase - 0.7f) / 0.2f).coerceIn(0f, 1f)
                drawCircle(Edge.copy(alpha = 0.25f), ring, style = Stroke(line))
                drawArc(Edge, -90f, 360f * filled, false, center - Offset(ring, ring), Size(ring * 2, ring * 2), style = Stroke(line, cap = StrokeCap.Round))
                drawCircle(Color.White.copy(alpha = 1f - up), finger * (1f + 0.5f * up))
            }
            TourMove.TAP -> {
                drawCircle(Edge.copy(alpha = 1f - phase), finger + (ring - finger) * phase, style = Stroke(line))
                drawCircle(Color.White, finger)
            }
        }
    }
}
