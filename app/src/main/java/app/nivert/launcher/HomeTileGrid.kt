package app.nivert.launcher

import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal fun computeHomeIconSizeDp(
    cellWidthDp: Dp,
    cellHeightDp: Dp,
    settings: LauncherSettings
): Dp {
    val scaleFactor = settings.iconScale.coerceIn(0.80f, 1.20f)
    val widthFactor = if (settings.showLabels) 0.78f else 0.90f
    val heightFactor = if (settings.showLabels) 0.64f else 0.84f
    val maxCap = if (settings.showLabels) 72.dp else 84.dp
    val baseIconSize = minOf(cellWidthDp * widthFactor, cellHeightDp * heightFactor)
        .coerceIn(44.dp, if (settings.showLabels) 64.dp else 76.dp)
    val cellLimit = minOf(
        cellWidthDp * 0.94f,
        if (settings.showLabels) cellHeightDp * 0.76f else cellHeightDp * 0.92f
    )
    return (baseIconSize * scaleFactor).coerceIn(36.dp, minOf(maxCap, cellLimit))
}

internal data class HomeGridActions(
    val onLaunchApp: (String) -> Unit,
    val onFolderClick: (HomeItem) -> Unit,
    val onOpenNotificationSettings: () -> Unit,
    val onRefreshWeather: () -> Unit,
    val onItemLongPress: (HomeItem, Rect?) -> Unit,
    val onEmptySpaceLongPress: () -> Unit,
    val onMoveItem: (String, Int, Int) -> Unit,
    /** Stosik zebranych ikon odłożony na wskazane pole. Zostaje razem, dopóki ktoś nie wybierze, co z nim zrobić. */
    val onParkTogether: (List<String>, Int, Int) -> Unit = { _, _, _ -> },
    /** Strona tak, jak wyglądałaby po upuszczeniu. Null, gdy coś musiałoby z niej wypaść. */
    val onPreviewMove: (String, Int, Int) -> List<HomeItem>? = { _, _, _ -> null },
    val onMergeIntoFolder: (List<String>, String) -> Unit,
    val onMergeIntoWidgetStack: (String, String) -> Unit,
    val onEdgeCross: (List<String>, Int) -> Unit,
    val onRemoveWidget: (String) -> Unit,
    val onResizeWidget: (String) -> Unit,
    /** Karta rozciągnięta palcem na inne pola. */
    val onStretchWidget: (String, CellBox) -> Unit = { _, _ -> },
    val onRemoveAppFromHome: (String) -> Unit,
    val onEditItemTap: (HomeItem) -> Unit,
    val onItemSwipeUp: (HomeItem) -> Unit = {},
    /** Przytrzymana ikona ruszyła z miejsca: menu, które zdążyło się otworzyć, ma zniknąć. */
    val onDropOnDock: (HomeItem, DockTarget) -> Unit = { _, _ -> },
    val onDropOnTrash: (HomeItem) -> Unit = {}
)

@Composable
internal fun HomePageGrid(
    pageItems: List<HomeItem>,
    currentPage: Int,
    appsByPackage: Map<String, AppInfo>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    isEditMode: Boolean,
    actions: HomeGridActions,
    dockDrag: HomeDockDrag,
    syncedIconSize: Dp? = null,
    swipeUpPackages: Set<String> = emptySet(),
    isPageVisible: Boolean = true,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp
) {
    val onLaunchApp = actions.onLaunchApp
    val onFolderClick = actions.onFolderClick
    val onOpenNotificationSettings = actions.onOpenNotificationSettings
    val onRefreshWeather = actions.onRefreshWeather
    val onItemLongPress = actions.onItemLongPress
    val onEmptySpaceLongPress = actions.onEmptySpaceLongPress
    val onMoveItem = actions.onMoveItem
    val onMergeIntoFolder = actions.onMergeIntoFolder
    val onMergeIntoWidgetStack = actions.onMergeIntoWidgetStack
    val onEdgeCross = actions.onEdgeCross
    val onRemoveWidget = actions.onRemoveWidget
    val onResizeWidget = actions.onResizeWidget
    val onRemoveAppFromHome = actions.onRemoveAppFromHome
    val onEditItemTap = actions.onEditItemTap
    val onItemSwipeUp = actions.onItemSwipeUp
    val cols = settings.gridCols.coerceIn(4, 5)
    val haptic = LocalHapticFeedback.current

    var draggingItemId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    /** Ikony zebrane drugim palcem do tej, która jedzie. */
    val gathered = remember { mutableStateListOf<String>() }
    /** Strona z sąsiadami, którzy już ustąpili miejsca trzymanemu widżetowi. */
    var preview by remember { mutableStateOf<List<HomeItem>?>(null) }
    val stretch = remember { WidgetStretch() }
    val haptics = rememberLiquidHaptics()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(isEditMode) {
        if (!isEditMode) {
            draggingItemId = null
            dragOffset = Offset.Zero
            preview = null
            gathered.clear()
            stretch.clear()
        }
    }

    // Zwykłe pole, nie stan: pozycja zmienia się co klatkę przy przewijaniu stron i nie może przerysowywać siatki.
    val gridCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val isDragActive = draggingItemId != null && pageItems.any { it.id == draggingItemId }
    LaunchedEffect(isDragActive) { if (!isDragActive) dockDrag.endHome(currentPage) }
    DisposableEffect(currentPage) { onDispose { dockDrag.endHome(currentPage) } }

    val squeeze = remember { GridSqueeze(scope) }
    val rowStep = remember { floatArrayOf(0f) }
    val moves = isPageVisible && !LocalLightLook.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onPlaced { squeeze.placed(it.positionInRoot().y, rowStep[0], isEditMode, moves) }
            .onGloballyPositioned { gridCoordinates[0] = it }
    ) {
        val density = LocalDensity.current
        val spacingPx = with(density) { spacing.roundToPx() }
        val totalW = with(density) { maxWidth.roundToPx() }
        val totalH = with(density) { maxHeight.roundToPx() }

        val cellW = ((totalW - spacingPx * (cols - 1)) / cols).coerceAtLeast(1)
        val cellH = ((totalH - spacingPx * (TileGridEngine.GRID_ROWS - 1)) / TileGridEngine.GRID_ROWS)
            .coerceAtLeast(1)
        val stepX = (cellW + spacingPx).toFloat()
        val stepY = (cellH + spacingPx).toFloat()
        rowStep[0] = stepY

        fun computeDropResult(item: HomeItem, offset: Offset): Triple<Int, Int, String?> {
            val effColSpan = minOf(item.colSpan, cols)
            val rawCol = (item.col * stepX + offset.x) / stepX
            val rawRow = (item.row * stepY + offset.y) / stepY
            val targetCol = rawCol.roundToInt().coerceIn(0, cols - effColSpan)
            val targetRow = rawRow.roundToInt().coerceIn(0, TileGridEngine.GRID_ROWS - item.rowSpan)

            val dx = (rawCol - targetCol).absoluteValue
            val dy = (rawRow - targetRow).absoluteValue

            val mergeTargetId = when {
                item.isApp && dx < 0.34f && dy < 0.34f -> {
                    pageItems.find { other ->
                        other.id != item.id &&
                            // Zebrane ikony wpadają tylko do gotowego folderu. Nowy robi się przyciskiem po puszczeniu.
                            (other.isFolder || other.isApp && gathered.isEmpty()) &&
                            other.id !in gathered &&
                            other.col == targetCol &&
                            other.row == targetRow
                    }?.id
                }
                item.isBuiltInWidget && dx < 0.42f && dy < 0.42f -> {
                    pageItems.find { other ->
                        other.id != item.id &&
                            other.stacksWith(item) &&
                            other.col == targetCol &&
                            other.row == targetRow
                    }?.id
                }
                else -> null
            }

            return Triple(targetCol, targetRow, mergeTargetId)
        }

        LaunchedEffect(isEditMode, stepY) {
            if (isEditMode) return@LaunchedEffect
            // Po wyjściu z edycji siatka jeszcze przez chwilę rośnie.
            if (dockDrag.calmStepY > 0f) delay(400)
            dockDrag.calmStepY = stepY
        }
        SideEffect {
            if (isPageVisible) {
                dockDrag.grid = HomeGridMetrics({ gridCoordinates[0] }, currentPage, cols, stepX, stepY)
            }
        }
        // Nad dockiem i nad koszem siatka niczego nie podpowiada.
        val overTrash = draggingItemId != null && dockDrag.overTrash
        val overDock = overTrash || (dockDrag.homeDragging && dockDrag.dockTarget != null)
        val draggedItem = pageItems.find { it.id == draggingItemId }
        // Stosik pod palcem albo odłożony i czekający na decyzję.
        val parkedItem = if (draggedItem != null) null else pageItems.find { it.id == dockDrag.parked.firstOrNull() }
        val stackLead = draggedItem ?: parkedItem
        val stacked: List<String> = if (parkedItem != null) dockDrag.parked.drop(1) else gathered
        val dropPreview = draggedItem?.let { computeDropResult(it, dragOffset) }
        val mergeTargetId = dropPreview?.third?.takeUnless { overDock }

        val edgeZonePx = with(density) { 40.dp.toPx() }
        val edgeHoverDir = if (draggedItem != null && !overDock) {
            val effSpan = minOf(draggedItem.colSpan, cols)
            val itemW = cellW * effSpan + spacingPx * (effSpan - 1)
            val centerX = draggedItem.col * (cellW + spacingPx) + dragOffset.x + itemW / 2f
            when {
                centerX < edgeZonePx && currentPage > 0 -> -1
                centerX > totalW - edgeZonePx -> 1
                else -> 0
            }
        } else {
            0
        }

        val latestOnMove by rememberUpdatedState(onMoveItem)
        val latestOnMergeFolder by rememberUpdatedState(onMergeIntoFolder)
        val latestOnMergeStack by rememberUpdatedState(onMergeIntoWidgetStack)
        val latestOnEdgeCross by rememberUpdatedState(onEdgeCross)
        val latestOnEmptyLongPress by rememberUpdatedState(onEmptySpaceLongPress)

        LaunchedEffect(draggingItemId, edgeHoverDir) {
            val id = draggingItemId
            if (id != null && edgeHoverDir != 0) {
                delay(480L)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val all = listOf(id) + gathered
                draggingItemId = null
                dragOffset = Offset.Zero
                preview = null
                gathered.clear()
                latestOnEdgeCross(all, edgeHoverDir)
                if (all.size > 1) dockDrag.parked = all
            }
        }

        // Widżet i ikona nad widżetem od razu pokazują, kto się przesunie. Ikona nad ikoną nie, bo tam może powstać folder.
        val latestPreview by rememberUpdatedState(actions.onPreviewMove)
        val landing = dropPreview?.takeIf { mergeTargetId == null && edgeHoverDir == 0 && !overDock && gathered.isEmpty() }?.let { it.first to it.second }
        LaunchedEffect(draggingItemId, landing) {
            val item = draggedItem
            if (item == null) {
                preview = null
                return@LaunchedEffect
            }
            delay(PREVIEW_AFTER_MS)
            preview = landing?.takeIf { (c, r) ->
                item.isWidget || pageItems.any { it.isWidget && it.cells(cols).let { b -> c in b.col until b.col + b.cols && r in b.row until b.row + b.rows } }
            }?.let { (c, r) -> latestPreview(item.id, c, r) }
        }

        if (!isEditMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestOnEmptyLongPress()
                            }
                        )
                    }
            )
        }

        if (draggedItem != null && dropPreview != null && mergeTargetId == null && edgeHoverDir == 0 && !overDock) {
            val effColSpan = minOf(draggedItem.colSpan, cols)
            val ghostW = with(density) {
                (cellW * effColSpan + spacingPx * (effColSpan - 1)).toDp()
            }
            val ghostH = with(density) {
                (cellH * draggedItem.rowSpan + spacingPx * (draggedItem.rowSpan - 1)).toDp()
            }
            val ghostShape = if (draggedItem.isWidget) RoundedCornerShape(ActiveTheme.cardRadiusOr(26f).dp) else settings.iconShape.toComposeShape()

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = dropPreview.first * (cellW + spacingPx),
                            y = dropPreview.second * (cellH + spacingPx)
                        )
                    }
                    .size(ghostW, ghostH)
                    .padding(if (draggedItem.isWidget) 2.dp else 6.dp)
                    .clip(ghostShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.75f), ghostShape)
            )
        }

        // Pole, na które spadnie ikona wyciągana z docka.
        dockDrag.homeCell?.takeIf { it.page == currentPage }?.let { cell ->
            val ghostShape = settings.iconShape.toComposeShape()
            Box(
                modifier = Modifier
                    .offset { IntOffset(cell.col * (cellW + spacingPx), cell.row * (cellH + spacingPx)) }
                    .size(with(density) { cellW.toDp() }, with(density) { cellH.toDp() })
                    .padding(6.dp)
                    .clip(ghostShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.75f), ghostShape)
            )
        }

        // Sąsiedzi rozsuwają się od razu, pod palcem. Trzymany element liczy drogę od swojego pola, więc on czeka.
        val planned = stretch.page ?: preview.takeIf { draggingItemId != null }
        // Stała kolejność: przestawiony na liście element powstawałby od nowa i nie miałby skąd dojechać.
        val shownItems = pageItems.sortedBy { it.id }.map { item ->
            if (planned == null || item.id == draggingItemId) item else planned.find { it.id == item.id } ?: item
        }
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                shownItems.forEach { item ->
                    val isDragging = item.id == draggingItemId
                    val isMergeTarget = item.id == mergeTargetId
                    key(item.id) {
                        val place = stacked.indexOf(item.id)
                        GridItemSlot(
                            stepX = stepX,
                            stepY = stepY,
                            squeeze = squeeze,
                            moves = moves,
                            // Stosik pod palcem: kolejne ikony wystają coraz dalej, ale od czwartej już tak samo.
                            isPacked = place >= 0 && stackLead != null,
                            isParked = parkedItem != null,
                            pack = {
                                val lead = stackLead ?: item
                                val out = minOf(place + 1, 3) * with(density) { 6.dp.toPx() }
                                // Palec już puścił, a układ jeszcze się nie zmienił.
                                if (draggingItemId == null && parkedItem == null) null else Offset((lead.col - item.col) * stepX + dragOffset.x + out, (lead.row - item.row) * stepY + dragOffset.y + out)
                            },
                            packPlace = place,
                            packCount = if (item.id == stackLead?.id && stacked.isNotEmpty()) stacked.size + 1 else 0,
                            onJoin = {
                                if (stackLead == null || stackLead.id == item.id) false else {
                                    if (stackLead.isApp && item.isApp && item.id !in stacked) {
                                        if (parkedItem != null) dockDrag.parked += item.id else {
                                            gathered += item.id
                                            dockDrag.gathered = gathered.size + 1
                                        }
                                        haptics.tick()
                                    }
                                    true
                                }
                            },
                            calmStretch = if (dockDrag.calmStepY > 0f) dockDrag.calmStepY / stepY else 1f,
                            item = item,
                            app = item.packageName?.let { appsByPackage[it] },
                            folderApps = if (item.isFolder) {
                                item.folderPackages.mapNotNull { appsByPackage[it] }
                            } else {
                                emptyList()
                            },
                            settings = settings,
                            liveDataMap = liveDataMap,
                            hasNotificationAccess = hasNotificationAccess,
                            widgetExtras = widgetExtras,
                            iconSize = syncedIconSize ?: computeHomeIconSizeDp(
                                cellWidthDp = with(density) { cellW.toDp() },
                                cellHeightDp = with(density) { cellH.toDp() },
                                settings = settings
                            ),
                            isEditMode = isEditMode,
                            isDragging = isDragging,
                            isMergeTarget = isMergeTarget,
                            isOverTrash = isDragging && overTrash,
                            dockDrag = dockDrag,
                            dragOffset = if (isDragging) dragOffset else Offset.Zero,
                            onLaunchApp = onLaunchApp,
                            onFolderClick = { onFolderClick(item) },
                            onOpenNotificationSettings = onOpenNotificationSettings,
                            onRefreshWeather = onRefreshWeather,
                            onItemLongPress = { anchor ->
                                onItemLongPress(item, anchor)
                            },
                            onDragStart = {
                                draggingItemId = item.id
                                dragOffset = Offset.Zero
                                preview = null
                                gathered.clear()
                                // Złapany stosik jedzie dalej w całości.
                                if (dockDrag.parked.firstOrNull() == item.id) gathered += dockDrag.parked.drop(1)
                                dockDrag.parked = emptyList()
                                dockDrag.startHome(currentPage, fitsDock = item.isApp || item.isFolder)
                            },
                            onDragCancel = {
                                draggingItemId = null
                                preview = null
                                gathered.clear()
                                dragOffset = Offset.Zero
                            },
                            onDragDelta = { delta ->
                                if (draggingItemId == item.id) {
                                    dragOffset += delta
                                    val center = Offset(
                                        item.col * stepX + cellW / 2f + dragOffset.x,
                                        item.row * stepY + cellH / 2f + dragOffset.y
                                    )
                                    dockDrag.moveHome(center, gridCoordinates[0], item.isApp)
                                }
                            },
                            onDragEnd = {
                                if (draggingItemId == item.id) {
                                    val (c, r, targetId) = computeDropResult(item, dragOffset)
                                    val dockTarget = dockDrag.dockTarget.takeIf { item.isApp || item.isFolder }
                                    val all = listOf(item.id) + gathered
                                    if (dockDrag.overTrash) {
                                        all.forEach { id -> pageItems.find { it.id == id }?.let(actions.onDropOnTrash) }
                                    } else if (dockTarget != null) {
                                        actions.onDropOnDock(item, dockTarget)
                                    } else if (targetId != null) {
                                        if (item.isWidget) {
                                            latestOnMergeStack(item.id, targetId)
                                        } else {
                                            latestOnMergeFolder(all - targetId, targetId)
                                        }
                                    } else {
                                        if (all.size > 1) actions.onParkTogether(all, c, r) else latestOnMove(item.id, c, r)
                                        gridCoordinates[0]?.takeIf { it.isAttached }?.let { grid ->
                                            val middle = Offset((c + minOf(item.colSpan, cols) / 2f) * stepX, (r + item.rowSpan / 2f) * stepY)
                                            dockDrag.ripple = TileRipple(grid.localToRoot(middle), item.id, 0.9f, pushes = true)
                                        }
                                    }
                                    dockDrag.endHome(currentPage)
                                    draggingItemId = null
                                    preview = null
                                    gathered.clear()
                                    dragOffset = Offset.Zero
                                }
                            },
                            onRemoveWidget = { onRemoveWidget(item.id) },
                            onResizeWidget = { onResizeWidget(item.id) },
                            gridCols = cols,
                            isStretched = stretch.isHeld && stretch.id == item.id,
                            onStretchStart = { edge ->
                                haptics.tap()
                                stretch.start(item, edge, cols)
                            },
                            onStretch = { by -> if (stretch.move(by, pageItems, cols, stepX, stepY)) haptics.tick() },
                            onStretchEnd = {
                                stretch.cells?.takeIf { it != pageItems.find { it.id == item.id }?.cells(cols) }?.let { actions.onStretchWidget(item.id, it) }
                                if (stretch.isCramped) LiquidToast.show(context, str(R.string.no_room_to_stretch), Toast.LENGTH_SHORT)
                                stretch.settle(scope)
                            },
                            onRemoveAppFromHome = { item.packageName?.let { onRemoveAppFromHome(it) } },
                            onEditTap = { if (item.id != parkedItem?.id) onEditItemTap(item) },
                            onSwipeUp = if (
                                (item.isFolder && item.isCoverFolder) ||
                                (item.isApp && item.packageName != null && item.packageName in swipeUpPackages)
                            ) {
                                { onItemSwipeUp(item) }
                            } else {
                                null
                            },
                            isPageVisible = isPageVisible
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val boxes = shownItems.map { item ->
                val effColSpan = minOf(item.colSpan, cols)
                val x = item.col * (cellW + spacingPx)
                val y = item.row * (cellH + spacingPx)
                val box = IntRect(
                    IntOffset(x, y),
                    IntSize(cellW * effColSpan + spacingPx * (effColSpan - 1), cellH * item.rowSpan + spacingPx * (item.rowSpan - 1))
                )
                if (item.id == stretch.id) stretch.over.on(box) else box
            }
            val placeables = measurables.mapIndexed { index, measurable ->
                measurable.measure(Constraints.fixed(boxes[index].width, boxes[index].height))
            }

            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEachIndexed { index, placeable ->
                    val item = shownItems[index]
                    val z = when {
                        item.id == draggingItemId || item.id == stretch.id -> 10f
                        item.id == stackLead?.id -> 9.5f
                        item.id in stacked -> 9f - stacked.indexOf(item.id) * 0.01f
                        item.id == mergeTargetId -> 5f
                        else -> 0f
                    }
                    placeable.placeRelative(boxes[index].left, boxes[index].top, zIndex = z)
                }
            }
        }

        if (edgeHoverDir != 0) {
            val isLeft = edgeHoverDir < 0
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight(0.55f)
                    .width(26.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.08f),
                                Color.White.copy(alpha = 0.42f),
                                Color.White.copy(alpha = 0.08f)
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(50))
            ) {
                Text(
                    text = if (isLeft) "‹" else "›",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** Chwila na trafienie w środek innego elementu, zanim zacznie ustępować. */
private const val PREVIEW_AFTER_MS = 190L

/** Z jakiej głębokości wypływa pulpit po odblokowaniu. */
internal val TILE_RISE = 130.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridItemSlot(
    stepX: Float,
    stepY: Float,
    squeeze: GridSqueeze,
    /** False, gdy strony nie widać albo telefon oszczędza baterię: wszystko staje od razu na miejscu. */
    moves: Boolean,
    /** Gdzie ma stać ikona zebrana pod palec, licząc od jej pola. */
    pack: () -> Offset?,
    isPacked: Boolean,
    isParked: Boolean,
    packPlace: Int,
    packCount: Int,
    onJoin: () -> Boolean,
    /** Ile razy wyższa jest siatka poza trybem edycji. */
    calmStretch: Float,
    item: HomeItem,
    app: AppInfo?,
    folderApps: List<AppInfo>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    iconSize: Dp,
    isEditMode: Boolean,
    isDragging: Boolean,
    isMergeTarget: Boolean,
    isOverTrash: Boolean,
    dockDrag: HomeDockDrag,
    dragOffset: Offset,
    onLaunchApp: (String) -> Unit,
    onFolderClick: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWeather: () -> Unit,
    onItemLongPress: (Rect?) -> Unit,
    onDragStart: () -> Unit,
    onDragCancel: () -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onRemoveWidget: () -> Unit,
    onResizeWidget: () -> Unit,
    gridCols: Int,
    isStretched: Boolean,
    onStretchStart: (StretchEdge) -> Unit,
    onStretch: (Offset) -> Unit,
    onStretchEnd: () -> Unit,
    onRemoveAppFromHome: () -> Unit,
    onEditTap: () -> Unit,
    onSwipeUp: (() -> Unit)? = null,
    isPageVisible: Boolean = true
) {
    val currentIsEditMode by rememberUpdatedState(isEditMode)
    val currentOnJoin by rememberUpdatedState(onJoin)
    val currentOnItemLongPress by rememberUpdatedState(onItemLongPress)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnEditTap by rememberUpdatedState(onEditTap)
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)

    // Widżet ze szkłem w edycji stoi: kołysanie kazałoby rysować załamaną tapetę w każdej klatce.
    val still = item.isWidget && LocalWallpaperRims.current != null
    // Kąt i skalę czyta dopiero warstwa. Odczyt tutaj składałby całe pole od nowa w każdej klatce.
    val jiggleAngle: State<Float>? = if (isEditMode && !isDragging && !isPacked && !isMergeTarget && !isStretched && !still) {
        val infiniteTransition = rememberInfiniteTransition(label = "jiggle")
        val amplitude = if (item.isWidget) 0.7f else 1.8f
        val duration = 125 + (item.id.hashCode().absoluteValue % 35)
        infiniteTransition.animateFloat(
            initialValue = -amplitude,
            targetValue = amplitude,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = duration, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "jiggleAngle"
        )
    } else {
        null
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var isHeld by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = when {
            isMergeTarget && item.isWidget -> 1.05f
            isMergeTarget -> 1.14f
            isOverTrash -> 0.72f
            isDragging -> if (item.isWidget) 1.04f else 1.16f
            isPacked -> 1.08f
            isHeld -> if (item.isWidget) 1.04f else 1.10f
            isPressed && !isEditMode && !item.isWidget -> 0.90f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = 0.42f,
            stiffness = 420f
        ),
        label = "dragScale"
    )

    val slotAnchorBounds = rememberLayoutAnchor()
    val bounce = rememberTileBounce(isEditMode)
    val density = LocalDensity.current
    val latestPacked by rememberUpdatedState(isPacked)
    val latestPack by rememberUpdatedState(pack)
    SideEffect { bounce.at(item.col, item.row, stepX, stepY, dragOffset, isDragging || isPacked, moves, if (isPacked && isParked) pack() else null) }
    LaunchedEffect(isPacked) {
        if (isPacked) bounce.gathered.to(1f, TileBounce.GATHER) else bounce.gathered.set(0f)
    }
    val amount = BounceRules.amount(item.isWidget)
    val wasEdited = remember { booleanArrayOf(isEditMode) }
    LaunchedEffect(isEditMode) {
        if (wasEdited[0] == isEditMode) return@LaunchedEffect
        wasEdited[0] = isEditMode
        if (!moves) return@LaunchedEffect bounce.badge.set(if (isEditMode) 1f else 0f)
        val far = slotAnchorBounds.bounds?.let { (it.center - dockDrag.pointer).getDistance() / density.density } ?: 0f
        val after = BounceRules.delayMs(far)
        bounce.kick((if (isEditMode) BounceRules.ENTER else BounceRules.LEAVE) * amount, after)
        if (isEditMode) bounce.badge.to(1f, TileBounce.BADGE, after = after + 90L) else bounce.badge.to(0f, tween(110))
    }
    val wasHeld = remember { booleanArrayOf(false) }
    LaunchedEffect(isDragging) {
        if (moves && (isDragging || wasHeld[0])) bounce.kick((if (isDragging) 1.6f else BounceRules.LAND) * amount)
        if (!isDragging) bounce.straighten()
        wasHeld[0] = isDragging
    }
    LaunchedEffect(packCount) { if (packCount > 1) bounce.kick(2.2f) }
    val ripple = dockDrag.ripple
    val seenRipple = remember { arrayOf(ripple) }
    LaunchedEffect(ripple) {
        if (ripple == null || seenRipple[0] === ripple) return@LaunchedEffect
        seenRipple[0] = ripple
        if (!moves || ripple.lifted == item.id) return@LaunchedEffect
        val middle = slotAnchorBounds.bounds?.center ?: return@LaunchedEffect
        val from = ripple.at / density.density
        val to = middle / density.density
        val after = BounceRules.delayMs((to - from).getDistance())
        if (ripple.pushes) bounce.push(BounceRules.push(from, to) * density.density * amount, after)
        else bounce.kick(ripple.speed * amount, after)
    }
    // Odczyt położenia i skali przy rysowaniu szkła: ma jechać za palcem w tej samej klatce co widżet.
    val latestOffset by rememberUpdatedState(dragOffset)
    val latestDragging by rememberUpdatedState(isDragging)
    val lift: () -> Float = remember { {
            val moving = bounce.shift.x + bounce.shift.y + bounce.stretchX + squeeze.tall() + scaleState.value
            if (latestDragging) 100f + 0f * (latestOffset.x + moving) else 0f * moving
        } }
    val lensOn = LocalLiquidLens.current
    val motion = LocalTileMotion.current.takeIf { !isEditMode && !isDragging }
    val pageFade = LocalRimFade.current
    // Środek pola w ułamkach strony. Strony jeżdżą tylko w bok, więc wysokość można czytać także w ruchu.
    val slotX = (item.col + minOf(item.colSpan, gridCols) / 2f) / gridCols
    val slotHalf = remember { floatArrayOf(0f) }
    val slotY: () -> Float = remember(motion) {
        { (slotAnchorBounds.toRoot(Offset(0f, slotHalf[0]))?.y ?: 0f) / (motion?.height?.invoke() ?: 1f).coerceAtLeast(1f) }
    }
    val risen: () -> Float = remember(motion, slotX) { { motion?.risen(slotX, slotY()) ?: 1f } }
    val rimTurn: () -> Offset = remember(motion, slotX) {
        if (motion?.turns != true) ({ Offset.Zero }) else ({ Offset(motion.tilt(risen()), 0f) })
    }
    // Szkło karty jest rysowane pod stronami, więc musi gasnąć razem z nią.
    val rimFade: () -> Float = remember(motion, pageFade, slotX) {
        if (motion == null) pageFade else ({ pageFade() * risen() * (1f - motion.gone(slotX)) * (1f - motion.faded(slotY())) })
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(slotAnchorBounds.modifier)
            // W trybie edycji przeciąganiem zajmuje się warstwa niżej.
            .iconDrag(
                key = item.id,
                enabled = !isEditMode,
                immediate = false,
                onHold = { isHeld = it },
                onMenu = { currentOnItemLongPress(slotAnchorBounds.bounds) },
                onStart = onDragStart,
                onDelta = {
                    if (!item.isWidget) bounce.leanTo(it.x)
                    onDragDelta(it)
                },
                onEnd = { dropped -> if (dropped) onDragEnd() else onDragCancel() },
                onJoin = { currentOnJoin() }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isEditMode) {
                        Modifier.pointerInput(item.id, "edit") {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!currentIsEditMode) return@awaitEachGesture
                                down.consume()
                                if (currentOnJoin()) {
                                    swallow(down.id)
                                    return@awaitEachGesture
                                }
                                var started = false
                                var accumulated = Offset.Zero
                                val slop = viewConfiguration.touchSlop * 0.45f

                                drag(down.id) { change ->
                                    val delta = change.positionChange()
                                    if (delta != Offset.Zero) {
                                        change.consume()
                                        accumulated += delta
                                        if (!started && accumulated.getDistance() >= slop) {
                                            started = true
                                            currentOnDragStart()
                                            currentOnDragDelta(accumulated)
                                        } else if (started) {
                                            if (!item.isWidget) bounce.leanTo(delta.x)
                                            currentOnDragDelta(delta)
                                        }
                                    }
                                }

                                if (started) {
                                    currentOnDragEnd()
                                } else {
                                    currentOnEditTap()
                                }
                            }
                        }
                    } else if (item.isWidget) {
                        Modifier.semantics {
                            onLongClick(str(R.string.options)) {
                                currentOnItemLongPress(slotAnchorBounds.bounds)
                                true
                            }
                        }
                    } else {
                        val hasCustomSwipe = onSwipeUp != null
                        Modifier
                            .then(
                                if (hasCustomSwipe) {
                                    Modifier.swipeUp(item.id, item.isCoverFolder) { currentOnSwipeUp?.invoke() }
                                } else {
                                    Modifier
                                }
                            )
                            .combinedClickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = {
                                    when {
                                        item.isFolder && item.isCoverFolder && item.folderPackages.isNotEmpty() -> {
                                            onLaunchApp(item.folderPackages.first())
                                        }
                                        item.isFolder -> onFolderClick()
                                        item.packageName != null -> onLaunchApp(item.packageName)
                                    }
                                }
                            )
                            // Dotykiem menu otwiera iconDrag; to jest wejście dla czytników ekranu.
                            .semantics {
                                onLongClick(str(R.string.options)) {
                                    currentOnItemLongPress(slotAnchorBounds.bounds)
                                    true
                                }
                            }
                    }
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        slotHalf[0] = size.height / 2f
                        val up = risen()
                        val gone = motion?.gone(slotX) ?: 0f
                        val pull = motion?.stretch(slotX) ?: 0f
                        val gather = bounce.gathered.value
                        // Ostatnie miejsce w stosiku zostaje zapamiętane, bo stąd ikona pojedzie po puszczeniu.
                        val packed = if (!latestPacked) Offset.Zero else {
                            latestPack()?.let { bounce.packed = it * gather }
                            bounce.packed
                        }
                        val hop = bounce.shift + packed
                        translationX = dragOffset.x + hop.x + (motion?.let { it.slide(slotX, slotY()) + it.unfold(slotX, up) } ?: 0f)
                        rotationX = motion?.tilt(up) ?: 0f
                        cameraDistance = TURN_CAMERA
                        translationY = dragOffset.y + hop.y + squeeze.shift(item.row, item.rowSpan) + ((1f - up) * (motion?.rise ?: 0f) + 0.5f * gone) * TILE_RISE.toPx()
                        val scale = scaleState.value * (0.75f + 0.25f * up) * (1f - 0.55f * gone)
                        scaleX = scale * (1f + TileMotion.STRETCH_X * pull) * bounce.stretchX
                        scaleY = scale * (1f - TileMotion.STRETCH_Y * pull) * bounce.stretchY * (if (item.isWidget) squeeze.tall() else 1f)
                        rotationZ = (jiggleAngle?.value ?: 0f) + bounce.tilt + gather * (if (packPlace % 2 == 0) 7f else -7f)
                        alpha = up * (1f - gone) * (1f - (motion?.faded(slotY()) ?: 0f))
                        // Ikona wjeżdżająca pod kosz albo nad dock załamuje się na jego krawędzi.
                        renderEffect = if (isDragging && lensOn && !item.isWidget) {
                            dragGlass(dockDrag, slotAnchorBounds.toRoot(Offset.Zero), dragOffset, scale)
                        } else null
                    }
            ) {
                val contentScale by animateFloatAsState(item.contentScale(gridCols), tween(180), label = "widgetScale")
                CompositionLocalProvider(LocalRimLift provides lift, LocalRimFade provides rimFade, LocalRimTurn provides rimTurn, LocalWidgetScale provides contentScale, LocalWidgetRoom provides item.contentRoom(gridCols), LocalCalmStretch provides calmStretch) { when {
                    item.isNativeWidget && item.appWidgetId != null -> {
                        NativeAppWidgetCard(
                            appWidgetId = item.appWidgetId,
                            fallbackLabel = item.label,
                            settings = settings,
                            isEditMode = isEditMode,
                            isHighlighted = isDragging || isMergeTarget,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }

                    item.isWidget -> {
                        WidgetStackCard(
                            widgets = item.effectiveWidgets,
                            own = item.own,
                            settings = settings,
                            liveDataMap = liveDataMap,
                            hasNotificationAccess = hasNotificationAccess,
                            widgetExtras = widgetExtras,
                            isEditMode = isEditMode,
                            isHighlighted = isDragging || isMergeTarget,
                            onLaunchApp = onLaunchApp,
                            onOpenNotificationSettings = onOpenNotificationSettings,
                            onRefreshWeather = onRefreshWeather,
                            // Przytrzymanie obsługuje iconDrag na całym polu.
                            onEnterEditMode = {},
                            isLiveActive = isPageVisible,
                            isFrameless = item.isFrameless,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }

                    item.isFolder -> {
                        val folderBadge = item.folderPackages.sumOf { liveDataMap[it]?.count ?: 0 }
                        val coverApp = if (item.isCoverFolder) folderApps.firstOrNull() else null
                        val returnTarget = rememberAppReturnTarget(item.folderPackages)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (coverApp != null) {
                                Box {
                                    LiquidIconSquircle(
                                        app = coverApp,
                                        fallbackLabel = coverApp.label,
                                        size = iconSize,
                                        settings = settings,
                                        badgeCount = folderBadge,
                                        showBadge = !isEditMode,
                                        isHighlighted = isDragging || isMergeTarget,
                                        wallpaperGlass = if (isEditMode) null else ({ 1f }),
                                        modifier = returnTarget
                                    )
                                    CoverFolderMark(Modifier.align(Alignment.BottomEnd))
                                }
                            } else {
                                LiquidFolderSquircle(
                                    apps = folderApps,
                                    size = iconSize,
                                    settings = settings,
                                    badgeCount = folderBadge,
                                    showBadge = !isEditMode,
                                    isHighlighted = isDragging || isMergeTarget,
                                    // Kołyszący się folder i ikona nie mają załamanej tapety, bo szkło by za nimi nie trafiało.
                                    wallpaperGlass = if (isEditMode) null else ({ 1f }),
                                    modifier = returnTarget
                                )
                            }
                            if (settings.showLabels) {
                                Spacer(modifier = Modifier.height(5.dp))
                                IconLabel(folderTitle(item.label))
                            }
                        }
                    }

                    else -> {
                        val badgeCount = item.packageName?.let { liveDataMap[it]?.count } ?: 0
                        val displayName = app?.label ?: item.label
                        val returnTarget = rememberAppReturnTarget(remember(item.packageName) { listOfNotNull(item.packageName) })

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            LiquidIconSquircle(
                                app = app,
                                fallbackLabel = displayName,
                                size = iconSize,
                                settings = settings,
                                badgeCount = badgeCount,
                                showBadge = !isEditMode,
                                isHighlighted = isDragging || isMergeTarget,
                                wallpaperGlass = if (isEditMode) null else ({ 1f }),
                                modifier = returnTarget
                            )
                            if (settings.showLabels) {
                                Spacer(modifier = Modifier.height(5.dp))
                                Box(Modifier.alpha(if (isPacked) 0f else 1f)) { IconLabel(displayName) }
                            }
                        }
                    }
                } }
            }
        }

        if (packCount > 1) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        translationX = dragOffset.x + iconSize.toPx() * 0.56f
                        translationY = dragOffset.y - 6.dp.toPx()
                        val pop = 1f + (bounce.stretchX - 1f) * 1.6f
                        scaleX = pop
                        scaleY = pop
                    }
                    .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(horizontal = 7.dp)
            ) {
                Text(packCount.toString(), color = Color(0xFF1A202B), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        val badgeLayer = Modifier.graphicsLayer {
            val hop = bounce.shift
            translationX = hop.x
            translationY = hop.y + squeeze.shift(item.row, item.rowSpan)
            scaleX = bounce.badge.value.coerceAtLeast(0f)
            scaleY = scaleX
        }
        val hasBadges by remember { derivedStateOf { bounce.badge.value > 0.01f } }
        if ((isEditMode || hasBadges) && !isDragging && !isPacked && packCount == 0 && (item.isWidget || item.isApp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = if (item.isWidget) (-5).dp else 2.dp, y = if (item.isWidget) (-5).dp else 2.dp)
                    .then(badgeLayer)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1F242D).copy(alpha = 0.88f))
                    .border(1.dp, Color.White.copy(alpha = 0.76f), CircleShape)
                    .clickable(enabled = isEditMode) {
                        if (item.isWidget) onRemoveWidget() else onRemoveAppFromHome()
                    }
            ) {
                LiquidIcon(
                    kind = LiquidIconKind.MINUS,
                    size = 17.dp,
                    tint = Color.White,
                    strokeWidthDp = 2.dp
                )
            }
        }

        if (isEditMode && !isDragging && item.isWidget) {
            for (edge in stretchEdges(item.cells(gridCols), gridCols)) {
                StretchGrip(edge, item.id, isStretched, onStretchStart, onStretch, onStretchEnd, badgeLayer)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(badgeLayer)
                    .stretchDrag(
                        key = item.id,
                        onStart = { onStretchStart(StretchEdge.CORNER) },
                        onDelta = onStretch,
                        onEnd = onStretchEnd,
                        onTap = { if (TileGridEngine.canCycleHomeWidgetSize(item)) onResizeWidget() }
                    )
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1A202B).copy(alpha = 0.88f))
                    .border(1.dp, Color.White.copy(alpha = 0.68f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                LiquidIcon(kind = LiquidIconKind.RESIZE, size = 11.dp, tint = Color.White, strokeWidthDp = 1.8.dp)
                Text(
                    text = "${minOf(item.colSpan, gridCols)}×${item.rowSpan}",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
