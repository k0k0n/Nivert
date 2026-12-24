package app.nivert.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Zmiana kolejności przeciąganiem w przewijanej siatce (Biblioteka). Klucz elementu siatki musi być jego id.
 * W trakcie ruchu kolejność jest lokalna, a zapis następuje raz, po upuszczeniu.
 */
@Stable
internal class GridReorder(val grid: LazyGridState, private val scope: CoroutineScope) {
    var dragging by mutableStateOf<String?>(null)
        private set
    private var order by mutableStateOf<List<String>?>(null)
    private var original: List<String> = emptyList()

    /** Środek przeciąganego elementu w układzie siatki. */
    private var center by mutableStateOf(Offset.Zero)

    /** Miejsce sprzed ostatniej zamiany: dopóki siatka się nie przeliczy, kolejna cofnęłaby poprzednią. */
    private var pendingFrom: IntOffset? = null
    private var settling by mutableStateOf<String?>(null)
    private val settle = Animatable(Offset.Zero, Offset.VectorConverter)

    fun <T> arrange(items: List<T>, idOf: (T) -> String): List<T> =
        order?.let { LibraryLayout.arrange(items, idOf, it, emptySet(), includeHidden = true) } ?: items

    /** Trwa przeciąganie albo niesiony element wraca jeszcze na miejsce. */
    val isActive: Boolean get() = dragging != null || settling != null

    fun isMoving(id: String): Boolean = dragging == id || settling == id

    fun offsetOf(id: String): Offset = when (id) {
        dragging -> info(id)?.let { center - it.center } ?: Offset.Zero
        settling -> settle.value
        else -> Offset.Zero
    }

    fun start(id: String, ids: List<String>) {
        val info = info(id) ?: return
        original = ids
        order = ids
        center = info.center
        pendingFrom = null
        dragging = id
    }

    fun move(delta: Offset) {
        if (dragging == null) return
        center += delta
        swapIfOverAnother()
    }

    /** Nowa kolejność do zapisania albo null, gdy nic się nie zmieniło. */
    fun end(dropped: Boolean): List<String>? {
        val id = dragging ?: return null
        val from = offsetOf(id)
        val result = order?.takeIf { dropped && it != original }
        settling = id
        dragging = null
        if (result == null) order = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            settle.snapTo(from)
            settle.animateTo(Offset.Zero, spring(dampingRatio = 0.85f, stiffness = 500f))
            if (settling == id) settling = null
        }
        return result
    }

    /** Zapisana kolejność dotarła z powrotem, więc lokalna nie jest już potrzebna. */
    fun onSourceChanged() {
        if (dragging == null) order = null
    }

    fun autoScroll(edge: Float, step: Float) {
        val info = grid.layoutInfo
        val delta = when {
            center.y < info.viewportStartOffset + info.beforeContentPadding + edge -> -step
            center.y > info.viewportEndOffset - edge -> step
            else -> return
        }
        if (grid.dispatchRawDelta(delta) != 0f) {
            pendingFrom = null
            swapIfOverAnother()
        }
    }

    private fun swapIfOverAnother() {
        val id = dragging ?: return
        val ids = order ?: return
        val own = info(id) ?: return
        if (own.offset == pendingFrom) return
        pendingFrom = null
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && center in it } ?: return
        // Karty spoza kolejności (np. „Zablokowane”) nie są miejscem do upuszczenia.
        val index = ids.indexOf(target.key as? String)
        if (index < 0) return
        pendingFrom = own.offset
        order = LibraryLayout.moveTo(ids, id, index)
        // Siatka trzyma się pierwszego widocznego elementu; bez tego pojechałaby razem z nim.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
    }

    private fun info(id: String): LazyGridItemInfo? = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    private val LazyGridItemInfo.center: Offset
        get() = Offset(offset.x + size.width / 2f, offset.y + size.height / 2f)

    private operator fun LazyGridItemInfo.contains(point: Offset): Boolean =
        point.x >= offset.x && point.x < offset.x + size.width && point.y >= offset.y && point.y < offset.y + size.height
}

@Composable
internal fun rememberGridReorder(key: Any?, source: Any?, grid: LazyGridState = rememberLazyGridState()): GridReorder {
    val scope = rememberCoroutineScope()
    val reorder = remember(key, grid) { GridReorder(grid, scope) }
    val density = LocalDensity.current
    LaunchedEffect(reorder, source) { reorder.onSourceChanged() }
    LaunchedEffect(reorder, reorder.dragging) {
        if (reorder.dragging == null) return@LaunchedEffect
        val edge = with(density) { 90.dp.toPx() }
        val speed = with(density) { 520.dp.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            reorder.autoScroll(edge, speed * ((now - last) / 1_000_000_000f).coerceAtMost(0.05f))
            last = now
        }
    }
    return reorder
}
