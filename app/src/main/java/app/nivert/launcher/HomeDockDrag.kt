package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.roundToInt

// Przeciąganie ikon w docku oraz między dockiem a pulpitem.

/** Co się stanie po upuszczeniu ikony z pulpitu na dock. */
internal data class DockTarget(val index: Int, val action: Action) {
    enum class Action { INSERT, SWAP, ADD_TO_FOLDER }
}

internal data class HomeCell(val page: Int, val col: Int, val row: Int)

/** Położenie miejsc w docku, w pikselach od jego lewej krawędzi. Musi odpowiadać układowi [GlassDock]. */
internal class DockGeometry(width: Float, val slotCount: Int, slotWidth: Float, spacing: Float, private val mostSlots: Int = 4, sidePad: Float = 0f) {
    private val cell = if (slotCount >= mostSlots) {
        (width - sidePad * 2f - spacing * (slotCount - 1)) / slotCount
    } else {
        slotWidth
    }
    val step = cell + spacing
    private val first = (width - (step * slotCount - spacing)) / 2f + cell / 2f

    fun center(index: Int): Float = first + step * index
    fun nearest(x: Float): Int = ((x - first) / step).roundToInt()

    fun targetForHomeItem(x: Float, slots: List<String>, isApp: Boolean): DockTarget {
        val full = slots.size >= mostSlots
        val index = nearest(x).coerceIn(0, if (full) slots.lastIndex else slots.size)
        val overFolder = slots.getOrNull(index)?.isDockFolderSlot() == true && abs(x - center(index)) < cell * 0.28f
        return DockTarget(
            index = index,
            action = when {
                isApp && overFolder -> DockTarget.Action.ADD_TO_FOLDER
                full -> DockTarget.Action.SWAP
                else -> DockTarget.Action.INSERT
            }
        )
    }

    companion object {
        /** O ile miejsc odsuwa się ikona [index], gdy inna jedzie z [from] na [to]. */
        fun shiftWhileMoving(index: Int, from: Int, to: Int): Int = when {
            index == from -> 0
            index in (from + 1)..to -> -1
            index in to until from -> 1
            else -> 0
        }
    }
}

/** Siatka widocznej strony pulpitu. */
internal class HomeGridMetrics(
    val coordinates: () -> LayoutCoordinates?,
    val page: Int,
    val cols: Int,
    val stepX: Float,
    val stepY: Float
)

/** Ruch do samej góry ekranu też trafia w kosz: przy wysokim pasku stanu palec łatwo mija pigułkę. */
internal fun hitsTrash(pointer: Offset, pill: Rect, margin: Float): Boolean =
    pointer.y <= pill.bottom + margin && pointer.x in (pill.left - margin)..(pill.right + margin)

/** Szkło [glass] widziane z przeciąganej ikony o wymiarach [size], która stoi w [at], odjechała o [moved] i ma skalę [scale]. */
internal fun glassFromIcon(glass: Rect, at: Offset, moved: Offset, scale: Float, size: Size): Rect {
    val middle = Offset(size.width / 2f, size.height / 2f)
    fun local(p: Offset) = middle + (p - at - moved - middle) / scale
    return Rect(local(glass.topLeft), local(glass.bottomRight))
}

/** Ikona pod palcem załamana na brzegu kosza albo docka. Null, gdy nie jest pod żadnym z nich. */
internal fun GraphicsLayerScope.dragGlass(
    drag: HomeDockDrag,
    at: Offset?,
    moved: Offset,
    scale: Float,
    overDock: Boolean = true
): RenderEffect? {
    if (at == null || scale < 0.1f || !lensSupported()) return null
    val lens = DropLens.shared ?: return null
    val icon = size.toRect()
    val trash = drag.trashBounds?.let { glassFromIcon(it, at, moved, scale, size) }
    if (trash != null && trash.overlaps(icon)) {
        return lens.effect(trash, 1f, this, bend = 14.dp / scale, zoom = 0.06f, depth = 16.dp / scale)
    }
    val dock = (if (overDock) drag.dockBounds() else null)?.let { glassFromIcon(it, at, moved, scale, size) }
    if (dock == null || !dock.overlaps(icon)) return null
    return lens.effect(dock, 1f, this, corner = drag.dockCorner / scale, bend = 9.dp, zoom = 0f)
}

@Stable
internal class HomeDockDrag {
    // Uzupełniane przez dock i siatkę, czytane tylko w trakcie gestu.
    var dockCoordinates: LayoutCoordinates? = null
    var dockSlots: List<String> = emptyList()
    var slotCount = 0
    var mostSlots = 4
    var sidePad = 0f
    var slotWidth = 0f
    var spacing = 0f
    var margin = 0f
    var dockCorner = 0f
    var grid: HomeGridMetrics? = null
    /** Odstęp rzędów poza trybem edycji, w którym pasek na górze ściska siatkę. 0 = jeszcze nieznany. */
    var calmStepY by mutableFloatStateOf(0f)

    /** Strona, z której jedzie ikona pulpitu; null = nic z pulpitu nie jedzie. */
    private var homePage by mutableStateOf<Int?>(null)
    val homeDragging: Boolean get() = homePage != null
    var dockTarget by mutableStateOf<DockTarget?>(null)
        private set

    /** Ikona wyciągana z docka. */
    var slot by mutableStateOf<String?>(null)
        private set
    var slotOffset by mutableStateOf(Offset.Zero)
        private set
    var slotIndex by mutableStateOf<Int?>(null)
        private set
    var homeCell by mutableStateOf<HomeCell?>(null)
        private set

    val active: Boolean get() = homeDragging || slot != null

    /** Strona, z której jedzie cokolwiek, także widżet, którego dock nie przyjmuje. */
    private var dragPage by mutableStateOf<Int?>(null)
    val anyDragging: Boolean get() = dragPage != null || slot != null

    /** Położenie palca i kosza na ekranie. O koszu decyduje palec, bo środek dużego widżetu tam nie sięga. */
    var pointer = Offset.Zero
    var trashBounds: Rect? = null
    var trashMargin = 0f
    var overTrash by mutableStateOf(false)
        private set

    /** Odłożony stosik ikon, który czeka na wybór, co z nim zrobić. Pierwsza stoi na swoim polu, reszta leży pod nią. */
    var parked by mutableStateOf<List<String>>(emptyList())

    /** Ile ikon jedzie razem pod palcem. */
    var gathered by mutableStateOf(0)
    var ripple by mutableStateOf<TileRipple?>(null)

    private fun updateTrash() {
        overTrash = anyDragging && trashBounds?.let { hitsTrash(pointer, it, trashMargin) } == true
    }

    fun dockBounds(): Rect? = dockCoordinates?.takeIf { it.isAttached }?.boundsInRoot()

    fun geometry(): DockGeometry? {
        val dock = dockCoordinates?.takeIf { it.isAttached } ?: return null
        if (slotCount <= 0) return null
        return DockGeometry(dock.size.width.toFloat(), slotCount, slotWidth, spacing, mostSlots, sidePad)
    }

    fun startHome(page: Int, fitsDock: Boolean) {
        dragPage = page
        homePage = page.takeIf { fitsDock }
        dockTarget = null
        overTrash = false
    }

    fun moveHome(center: Offset, from: LayoutCoordinates?, isApp: Boolean) {
        updateTrash()
        val dock = dockCoordinates?.takeIf { it.isAttached }
        if (!homeDragging || dock == null || from == null || !from.isAttached) return
        val point = dock.localPositionOf(from, center)
        dockTarget = if (point.y > -margin) geometry()?.targetForHomeItem(point.x, dockSlots, isApp) else null
    }

    fun endHome(page: Int) {
        if (dragPage == page) gathered = 0
        if (dragPage == page) {
            dragPage = null
            overTrash = false
        }
        if (homePage != page) return
        homePage = null
        dockTarget = null
    }

    fun startSlot(dragged: String) {
        slot = dragged
        overTrash = false
        slotOffset = Offset.Zero
        slotIndex = dockSlots.indexOf(dragged)
        homeCell = null
    }

    fun moveSlot(delta: Offset) {
        val dock = dockCoordinates?.takeIf { it.isAttached } ?: return
        val from = dockSlots.indexOf(slot ?: return)
        val geometry = geometry() ?: return
        if (from < 0) return
        slotOffset += delta
        updateTrash()
        if (overTrash) {
            homeCell = null
            slotIndex = null
            return
        }
        val center = Offset(geometry.center(from) + slotOffset.x, dock.size.height / 2f + slotOffset.y)
        homeCell = grid?.takeIf { center.y < -margin }?.let { grid ->
            val coordinates = grid.coordinates()?.takeIf { it.isAttached } ?: return@let null
            val point = coordinates.localPositionOf(dock, center)
            // Pas między pulpitem a dockiem należy jeszcze do docka.
            if (point.y > coordinates.size.height) null else HomeCell(
                page = grid.page,
                col = (point.x / grid.stepX).toInt().coerceIn(0, grid.cols - 1),
                row = (point.y / grid.stepY).toInt().coerceIn(0, TileGridEngine.GRID_ROWS - 1)
            )
        }
        slotIndex = if (homeCell != null) null else geometry.nearest(center.x).coerceIn(0, dockSlots.lastIndex)
    }

    fun endSlot() {
        slot = null
        overTrash = false
        slotOffset = Offset.Zero
        slotIndex = null
        homeCell = null
    }
}

/**
 * Przytrzymanie podnosi ikonę ([onHold]). Ruch palca od razu ją przeciąga, a puszczenie w miejscu
 * otwiera menu ([onMenu]), więc menu nigdy nie zasłania ikony, którą ktoś chce przesunąć.
 * Z [immediate] (tryb edycji) ikona rusza bez przytrzymania i bez menu, a bez [draggable] zostaje samo menu.
 * Musi stać na warstwie, która nie znika w trakcie gestu.
 */
@Composable
internal fun Modifier.iconDrag(
    key: Any,
    enabled: Boolean,
    immediate: Boolean,
    onHold: (held: Boolean) -> Unit,
    onMenu: (Offset) -> Unit,
    onStart: () -> Unit,
    onDelta: (Offset) -> Unit,
    onEnd: (dropped: Boolean) -> Unit,
    draggable: Boolean = true,
    /** Drugi palec stuknął w ten element, gdy pierwszy niesie inny. True = element dołączył i gest się tu kończy. */
    onJoin: () -> Boolean = { false }
): Modifier {
    val currentOnJoin by rememberUpdatedState(onJoin)
    val currentDraggable by rememberUpdatedState(draggable)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentImmediate by rememberUpdatedState(immediate)
    val haptic = LocalHapticFeedback.current
    val currentOnHold by rememberUpdatedState(onHold)
    val currentOnMenu by rememberUpdatedState(onMenu)
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnDelta by rememberUpdatedState(onDelta)
    val currentOnEnd by rememberUpdatedState(onEnd)
    return this.pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!currentEnabled) return@awaitEachGesture
            if (currentOnJoin()) {
                swallow(down.id)
                return@awaitEachGesture
            }
            val holdFirst = !currentImmediate
            val slop = viewConfiguration.touchSlop * (if (holdFirst) 1f else 0.6f)
            if (holdFirst) {
                // Dotknięcie należy do elementu, a nie do tła pod nim, które po przytrzymaniu włącza edycję.
                awaitPointerEvent(PointerEventPass.Main).changes.forEach { if (it.id == down.id) it.consume() }
                val interrupted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed || event.changes.size > 1 ||
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        ) break
                    }
                    true
                }
                if (interrupted == true) return@awaitEachGesture
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                currentOnHold(true)
                Tour.iconHeld = true
            }
            var total = Offset.Zero
            var started = false
            var moved = false
            var dropped = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        dropped = true
                        // Zużyte puszczenie nie uruchomi aplikacji.
                        if (started || holdFirst) change.consume()
                        break
                    }
                    val delta = change.positionChangeIgnoreConsumed()
                    total += delta
                    if (started) {
                        currentOnDelta(delta)
                    } else if (!moved && total.getDistance() > slop) {
                        moved = true
                        if (currentDraggable) {
                            started = true
                            currentOnStart()
                            currentOnDelta(total)
                        }
                    }
                    // Po przytrzymaniu gest należy do ikony, także zanim ruszy: strony nie mogą się przewinąć.
                    if (started || holdFirst) change.consume()
                }
            } finally {
                if (holdFirst) {
                    currentOnHold(false)
                    Tour.iconHeld = false
                }
                if (started) currentOnEnd(dropped)
            }
            if (holdFirst && dropped && !moved) currentOnMenu(down.position)
        }
    }
}

/** Zużywa cały gest jednego palca, żeby nic pod spodem nie uznało go za stuknięcie. */
internal suspend fun AwaitPointerEventScope.swallow(id: PointerId) {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id } ?: return
        change.consume()
        if (!change.pressed) return
    }
}

/** Menu po przytrzymaniu i puszczeniu tam, gdzie nie ma czego przesuwać (lista A–Z). */
@Composable
internal fun Modifier.menuOnHold(key: Any, onMenu: () -> Unit): Modifier = iconDrag(
    key = key,
    enabled = true,
    immediate = false,
    draggable = false,
    onHold = {},
    onMenu = { onMenu() },
    onStart = {},
    onDelta = {},
    onEnd = {}
).semantics {
    onLongClick(str(R.string.options)) {
        onMenu()
        true
    }
}
