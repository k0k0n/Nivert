package app.nivert.launcher

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Powiększenie zawartości karty rozciągniętej na pulpicie. */
internal val LocalWidgetScale = staticCompositionLocalOf { 1f }

/** Ile razy więcej wierszy mieści karta wyższa niż zwykle. */
internal val LocalWidgetRoom = staticCompositionLocalOf { 1f }

/** Które brzegi karty idą za palcem. */
internal enum class StretchEdge(val x: Int, val y: Int) {
    LEFT(-1, 0), RIGHT(1, 0), TOP(0, -1), BOTTOM(0, 1), CORNER(1, 1)
}

/** Rozciąganie karty: brzeg idzie za palcem, a pola siatki przeskakują pod nim. */
@Stable
internal class WidgetStretch {
    var id by mutableStateOf<String?>(null)
        private set
    /** Pola, na których karta stanie po puszczeniu. */
    var cells by mutableStateOf<CellBox?>(null)
        private set
    /** Strona z kartą na tych polach. */
    var page by mutableStateOf<List<HomeItem>?>(null)
        private set
    /** O ile brzegi karty są poza polami, w pikselach: lewy, górny, prawy i dolny. */
    var over by mutableStateOf(Stray.NONE)
        private set
    var isHeld by mutableStateOf(false)
        private set
    /** Palec chce większej karty, a strona jest pełna. */
    var isCramped = false
        private set

    private var from = CellBox(0, 0, 1, 1)
    private var edge = StretchEdge.CORNER
    private var pull = Offset.Zero
    private var settling: Job? = null

    fun start(item: HomeItem, edge: StretchEdge, gridCols: Int) {
        settling?.cancel()
        page = null
        id = item.id
        from = item.cells(gridCols)
        cells = from
        this.edge = edge
        pull = Offset.Zero
        over = Stray.NONE
        isHeld = true
        isCramped = false
    }

    /** Zwraca true, gdy karta zajęła inne pola. */
    fun move(by: Offset, items: List<HomeItem>, gridCols: Int, stepX: Float, stepY: Float): Boolean {
        val at = cells ?: return false
        pull += by
        val dx = if (edge.x == 0) 0f else pull.x / stepX
        val dy = if (edge.y == 0) 0f else pull.y / stepY
        val cols = (from.cols + edge.x * dx).roundToInt()
        val rows = (from.rows + edge.y * dy).roundToInt()
        fun box(c: Int, r: Int) = CellBox(if (edge.x < 0) from.col + from.cols - c else from.col, if (edge.y < 0) from.row + from.rows - r else from.row, c, r)
        // Gdy jeden kierunek jest zajęty, drugi dalej ma działać.
        var next = at
        for (wanted in listOf(box(cols, rows), box(cols, at.rows), box(at.cols, rows))) {
            if (wanted == at) { if (cols == at.cols && rows == at.rows) break else continue }
            val fitted = WidgetSizes.onPage(items, id.orEmpty(), wanted, gridCols) ?: continue
            next = wanted
            page = fitted
            break
        }
        cells = next
        val asked = box(cols, rows)
        isCramped = next != asked && asked.fits(gridCols) &&
            items.find { it.id == id }?.sized(asked.cols, asked.rows) != null
        // Dalej niż pół pola karta idzie coraz ciężej, jak guma, bo tam już nie stanie.
        fun stray(free: Float, step: Float) = rubber(free) * step
        val x = stray(edge.x * dx - (next.cols - from.cols), stepX)
        val y = stray(edge.y * dy - (next.rows - from.rows), stepY)
        over = Stray(
            left = if (edge.x < 0) -x else 0f,
            top = if (edge.y < 0) -y else 0f,
            right = if (edge.x > 0) x else 0f,
            bottom = if (edge.y > 0) y else 0f
        )
        return next != at
    }

    /** Karta sprężyście dochodzi do pól, na których stanęła. */
    fun settle(scope: CoroutineScope) {
        isHeld = false
        val start = over
        settling = scope.launch {
            animate(1f, 0f, animationSpec = spring(dampingRatio = 0.48f, stiffness = 420f)) { left, _ -> over = start * left }
            clear()
        }
    }

    fun clear() {
        id = null
        cells = null
        page = null
        over = Stray.NONE
        isHeld = false
    }

    companion object {
        private const val REACH = 0.5f
        private const val GIVE = 0.35f

        fun rubber(free: Float): Float {
            val beyond = abs(free) - REACH
            return if (beyond <= 0f) free else (REACH + GIVE * (1f - exp(-beyond))) * sign(free)
        }
    }
}

internal data class Stray(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    operator fun times(k: Float) = Stray(left * k, top * k, right * k, bottom * k)

    fun on(box: IntRect) = IntRect(
        left = box.left + left.roundToInt(),
        top = box.top + top.roundToInt(),
        right = maxOf(box.right + right.roundToInt(), box.left + left.roundToInt() + 1),
        bottom = maxOf(box.bottom + bottom.roundToInt(), box.top + top.roundToInt() + 1)
    )

    companion object {
        val NONE = Stray(0f, 0f, 0f, 0f)
    }
}

/** Uchwyt stoi na brzegu, przy którym jest wolne miejsce. Karta na całą szerokość ma go po prawej, a na całą wysokość na dole. */
internal fun stretchEdges(cells: CellBox, gridCols: Int): List<StretchEdge> = listOf(
    if (cells.col > 0 && cells.col + cells.cols >= gridCols) StretchEdge.LEFT else StretchEdge.RIGHT,
    if (cells.row > 0 && cells.row + cells.rows >= TileGridEngine.GRID_ROWS) StretchEdge.TOP else StretchEdge.BOTTOM
)

/** Ciągnięcie brzegu. Bez ruchu to zwykłe stuknięcie. */
@Composable
internal fun Modifier.stretchDrag(key: Any, onStart: () -> Unit, onDelta: (Offset) -> Unit, onEnd: () -> Unit, onTap: () -> Unit = {}): Modifier {
    val start by rememberUpdatedState(onStart)
    val delta by rememberUpdatedState(onDelta)
    val end by rememberUpdatedState(onEnd)
    val tap by rememberUpdatedState(onTap)
    return pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            var moved = Offset.Zero
            var started = false
            try {
                val lifted = drag(down.id) { change ->
                    val by = change.positionChange()
                    change.consume()
                    moved += by
                    if (started) delta(by)
                    else if (moved.getDistance() > viewConfiguration.touchSlop * 0.45f) {
                        started = true
                        start()
                        delta(moved)
                    }
                }
                if (lifted && !started) tap()
            } finally {
                if (started) end()
            }
        }
    }
}

/** Podłużny uchwyt na środku brzegu. Pole dotyku jest dużo większe niż sam uchwyt. */
@Composable
internal fun BoxScope.StretchGrip(edge: StretchEdge, itemId: String, isHeld: Boolean, onStart: (StretchEdge) -> Unit, onDelta: (Offset) -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val sideways = edge.x != 0
    val spoken = str(if (sideways) R.string.change_width else R.string.change_height)
    Box(
        contentAlignment = when (edge) {
            StretchEdge.LEFT -> Alignment.CenterStart
            StretchEdge.TOP -> Alignment.TopCenter
            StretchEdge.BOTTOM -> Alignment.BottomCenter
            else -> Alignment.CenterEnd
        },
        modifier = Modifier
            .align(
                when (edge) {
                    StretchEdge.LEFT -> Alignment.CenterStart
                    StretchEdge.TOP -> Alignment.TopCenter
                    StretchEdge.BOTTOM -> Alignment.BottomCenter
                    else -> Alignment.CenterEnd
                }
            )
            .then(modifier)
            .size(if (sideways) 30.dp else 72.dp, if (sideways) 72.dp else 30.dp)
            // Przy samym brzegu ekranu system wziąłby ten ruch za gest cofania.
            .then(if (sideways) Modifier.systemGestureExclusion() else Modifier)
            .semantics { contentDescription = spoken }
            .stretchDrag(itemId to edge, onStart = { onStart(edge) }, onDelta = onDelta, onEnd = onEnd)
    ) {
        val long = if (isHeld) 46.dp else 36.dp
        val shape = RoundedCornerShape(50)
        Box(
            Modifier
                .size(if (sideways) 8.dp else long, if (sideways) long else 8.dp)
                .clip(shape)
                .background(Color.White)
                .border(1.2.dp, Color(0xFF1A202B).copy(alpha = 0.72f), shape)
        )
    }
}
