package app.nivert.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Reguły ruchu kropli, bez Compose, żeby dało się je sprawdzić testem. */
internal object DropRules {
    const val FAST = 620f
    const val SLOW = 260f
    const val HELD_FAST = 1500f
    const val HELD_SLOW = 700f

    /** Najbliższa opcja: najpierw ten sam rząd (tryby pulpitu mogą się zawinąć), potem odległość w poziomie. */
    fun nearest(items: Map<Int, Rect>, x: Float, y: Float): Int? = items.minByOrNull { (_, r) ->
        val dy = if (y in r.top..r.bottom) 0f else minOf(abs(y - r.top), abs(y - r.bottom))
        val dx = if (x in r.left..r.right) 0f else minOf(abs(x - r.left), abs(x - r.right))
        dy * 4f + dx
    }?.key

    /** Rozciągnięta kropla robi się cieńsza, jak prawdziwa ciecz. */
    fun squeeze(width: Float, restWidth: Float): Float {
        if (restWidth <= 0f) return 1f
        return 1f - 0.18f * (width / restWidth - 1.08f).coerceIn(0f, 1f)
    }
}

/** Wygląd kropli w danym miejscu. [corner] = null to pełna pigułka. */
internal data class DropStyle(
    val fill: Color,
    val rim: Color,
    val corner: Dp? = null
)

@Stable
internal class GlassDropScope(private val drop: GlassDropState) {
    /** Opcja, nad którą jest teraz kropla (podczas przeciągania jeszcze niezatwierdzona). */
    val shown: Int get() = drop.shown

    fun Modifier.dropItem(index: Int): Modifier = this.onGloballyPositioned { drop.place(index, it) }
}

@Stable
internal class GlassDropState(selected: Int) {
    val left = Animatable(0f)
    val right = Animatable(0f)
    val middle = Animatable(0f)
    val press = Animatable(0f)
    val items = mutableStateMapOf<Int, Rect>()
    var shown by mutableIntStateOf(selected)
    var held by mutableStateOf(false)
    var dragX by mutableFloatStateOf(Float.NaN)
    var placed = false
    var box: LayoutCoordinates? = null

    fun place(index: Int, at: LayoutCoordinates) {
        val base = box?.takeIf { it.isAttached } ?: return
        val r = base.localBoundingBoxOf(at, clipBounds = false)
        if (items[index] != r) items[index] = r
    }

    /** Dokąd kropla ma dopłynąć. Podczas przeciągania jest odrobinę szersza niż opcja i idzie za palcem. */
    fun target(grow: Float): Rect? {
        val r = items[shown] ?: return null
        if (dragX.isNaN()) return r
        val half = r.width / 2f + grow
        val first = items.values.minOf { it.left }
        val last = items.values.maxOf { it.right }
        val x = if (last - first <= half * 2f) r.center.x else dragX.coerceIn(first + half - grow, last - half + grow)
        return Rect(x - half, r.top, x + half, r.bottom)
    }

    fun rect(grow: Float): Rect? {
        val rest = items[shown] ?: return null
        if (!placed) return rest
        val p = press.value
        val half = rest.height / 2f * DropRules.squeeze(right.value - left.value, rest.width) + grow * p
        return Rect(left.value - grow * p, middle.value - half, right.value + grow * p, middle.value + half)
    }
}

/**
 * Szklana kropla zaznaczająca jedną z opcji. Przepływa do wybranej (przód szybciej niż tył, więc się rozciąga),
 * a złapana palcem jedzie za nim i na Androidzie 13+ wygina napisy pod sobą. Stojąca nie kosztuje nic.
 * Rusza się tylko złapana za siebie, żeby przesuwanie palcem po reszcie dalej zmieniało stronę.
 */
@Composable
internal fun GlassDropGroup(
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    style: DropStyle,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable GlassDropScope.() -> Unit
) {
    val drop = remember { GlassDropState(selected) }
    val scope = remember(drop) { GlassDropScope(drop) }
    val haptics = rememberLiquidHaptics()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelected by rememberUpdatedState(selected)
    val lensOn = LocalLiquidLens.current
    val lens = remember(lensOn) { if (lensOn) DropLens.shared else null }

    LaunchedEffect(count) { drop.items.keys.retainAll { it < count } }
    LaunchedEffect(selected) {
        if (!drop.held && drop.shown != selected) {
            val known = drop.placed
            drop.shown = selected
            if (known) {
                drop.press.animateTo(0.7f, spring(dampingRatio = 1f, stiffness = 900f))
                drop.press.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f))
            }
        }
    }

    val density = LocalDensity.current
    val growPx = with(density) { 3.dp.toPx() }
    val target = drop.target(growPx)
    LaunchedEffect(target) {
        val to = target ?: return@LaunchedEffect
        if (!drop.placed) {
            drop.left.snapTo(to.left)
            drop.right.snapTo(to.right)
            drop.middle.snapTo(to.center.y)
            drop.placed = true
            return@LaunchedEffect
        }
        val fast = if (drop.held) DropRules.HELD_FAST else DropRules.FAST
        val slow = if (drop.held) DropRules.HELD_SLOW else DropRules.SLOW
        val goesRight = to.center.x >= (drop.left.value + drop.right.value) / 2f
        coroutineScope {
            launch { drop.left.animateTo(to.left, spring(0.78f, if (goesRight) slow else fast)) }
            launch { drop.right.animateTo(to.right, spring(0.78f, if (goesRight) fast else slow)) }
            launch { drop.middle.animateTo(to.center.y, spring(0.85f, fast)) }
        }
    }
    LaunchedEffect(drop.held) {
        if (drop.held) drop.press.animateTo(1f, spring(0.6f, 520f))
        else if (drop.press.value > 0f) drop.press.animateTo(0f, spring(0.6f, 260f))
    }

    Box(
        modifier = modifier
            // onPlaced, bo musi być znane przed położeniem opcji.
            .onPlaced { drop.box = it }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(drop) {
                    val reach = 6.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (drop.items[drop.shown]?.inflate(reach)?.contains(down.position) != true) return@awaitEachGesture
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                            ?: return@awaitEachGesture
                        fun follow(at: Offset) {
                            drop.dragX = at.x
                            val next = DropRules.nearest(drop.items, at.x, at.y) ?: return
                            if (next != drop.shown) {
                                drop.shown = next
                                haptics.segment()
                            }
                        }
                        drop.held = true
                        try {
                            follow(start.position)
                            val finished = horizontalDrag(start.id) {
                                follow(it.position)
                                it.consume()
                            }
                            if (finished) {
                                if (drop.shown != currentSelected) currentOnSelect(drop.shown)
                            } else {
                                drop.shown = currentSelected
                            }
                        } finally {
                            drop.dragX = Float.NaN
                            drop.held = false
                        }
                    }
                }
            )
            .drawWithContent {
                val r = drop.rect(growPx)
                if (r == null) {
                    drawContent()
                    return@drawWithContent
                }
                val p = drop.press.value.coerceIn(0f, 1f)
                val corner = CornerRadius(corner(style, r, p))
                val size = Size(r.width, r.height)
                // Uniesiona kropla jest czystsza: mniej mleka, mocniejsza krawędź.
                drawRoundRect(style.fill.copy(alpha = style.fill.alpha * (1f - 0.45f * p)), r.topLeft, size, corner)
                drawContent()
                val line = (1.dp + 0.4.dp * p).toPx()
                drawRoundRect(
                    brush = Brush.linearGradient(
                        0f to style.rim,
                        0.5f to style.rim.copy(alpha = style.rim.alpha * 0.45f),
                        1f to style.rim.copy(alpha = style.rim.alpha * 0.85f),
                        start = r.topLeft,
                        end = r.bottomRight
                    ),
                    topLeft = r.topLeft + Offset(line / 2f, line / 2f),
                    size = Size(size.width - line, size.height - line),
                    cornerRadius = corner,
                    style = Stroke(line)
                )
            }
    ) {
        Box(
            modifier = if (lens == null) Modifier else Modifier.graphicsLayer {
                val p = drop.press.value.coerceIn(0f, 1f)
                val r = if (p > 0.01f) drop.rect(growPx) else null
                renderEffect = if (r != null && lensSupported()) lens.effect(r, p, this, corner = corner(style, r, p)) else null
            }
        ) {
            scope.content()
        }
    }
}

private fun Density.corner(style: DropStyle, r: Rect, press: Float): Float =
    style.corner?.toPx()?.plus(r.height * 0.18f * press)?.coerceAtMost(r.height / 2f) ?: (r.height / 2f)
