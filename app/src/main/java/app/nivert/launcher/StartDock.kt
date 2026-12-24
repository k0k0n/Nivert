package app.nivert.launcher

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

// Dock i pigułka Szukaj / kropki stron ekranu głównego (wydzielone ze StartScreen.kt).

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GlassDock(
    dockPackages: List<String>,
    dockFolders: Map<String, DockFolder> = emptyMap(),
    appsByPackage: Map<String, AppInfo>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    isEditMode: Boolean,
    iconSize: Dp,
    dockHeight: Dp,
    slotWidth: Dp,
    /** O ile dock wystaje poza siatkę z każdej strony, gdy ikony są prawie tak szerokie jak kolumny. */
    overhang: Dp,
    swipeUpPackages: Set<String> = emptySet(),
    onLaunchApp: (String) -> Unit,
    onOpenDockFolder: (String) -> Unit = {},
    onDockLongPress: (String, Rect?) -> Unit,
    onDockFolderLongPress: (String, Rect?) -> Unit = { _, _ -> },
    onDockSwipeUp: (String) -> Unit = {},
    onRemoveFromDock: (String) -> Unit,
    onAddDockSlot: () -> Unit,
    dockDrag: HomeDockDrag,
    /** Przytrzymana ikona ruszyła z miejsca: menu, które zdążyło się otworzyć, ma zniknąć. */
    onMoveSlot: (slot: String, toIndex: Int) -> Unit,
    onMoveSlotToHome: (slot: String, cell: HomeCell) -> Unit,
    onDropSlotOnTrash: (slot: String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val tiltState = LocalTiltState.current
    val glassPalette = LocalGlassPalette.current
    val iconShape = settings.iconShape.toComposeShape()
    val iconInnerCorner = when (settings.iconShape) {
        IconShapeOption.SQUIRCLE -> iconSize * 0.24f
        IconShapeOption.ROUND -> iconSize * 0.50f
        IconShapeOption.ROUNDED -> iconSize * 0.22f
        IconShapeOption.TEARDROP -> iconSize * 0.36f
        IconShapeOption.SQUARE -> iconSize * 0.10f
    }
    val dockPad = ((dockHeight - iconSize) / 2f).coerceAtLeast(7.dp)
    val dockCornerRadius = (iconInnerCorner + dockPad).coerceIn(18.dp, dockHeight / 2f)
    val dockShape = RoundedCornerShape(if (glassPalette.classic != null) minOf(30.dp, dockHeight / 2f) else dockCornerRadius)
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val dockRim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }
    // Gdy z pulpitu jedzie ikona, dock pokazuje wolne miejsce także poza trybem edycji.
    val mostSlots = TileGridEngine.dockSlots(settings)
    val showAddSlot = (isEditMode || dockDrag.homeDragging) && dockPackages.size < mostSlots
    val totalSlots = dockPackages.size + if (showAddSlot) 1 else 0

    val density = LocalDensity.current
    SideEffect {
        dockDrag.dockSlots = dockPackages
        dockDrag.slotCount = totalSlots
        dockDrag.mostSlots = mostSlots
        with(density) {
            dockDrag.sidePad = overhang.toPx()
            dockDrag.slotWidth = slotWidth.toPx()
            dockDrag.spacing = 10.dp.toPx()
            dockDrag.margin = 12.dp.toPx()
            dockDrag.dockCorner = dockCornerRadius.toPx()
        }
    }

    val lensOn = LocalLiquidLens.current
    // W motywie „Paleta” dock nie ma tła, więc puste miejsce leży wprost na tapecie.
    val slotInk = if (glassPalette.tonal != null) LiquidColors.WallpaperInk else LiquidColors.Ink

    // Szkło Docka jest osobną warstwą: przycinamy tylko tło, a nie ikony, żeby plakietki
    // powiadomień przy skrajnych ikonach nie były ucinane przez zaokrąglony brzeg.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp - overhang)
            .height(dockHeight)
            .onGloballyPositioned { dockDrag.dockCoordinates = it }
    ) {
    // W motywie „Paleta” dock nie ma tła — ikony stoją na tapecie, a pod nimi jest pasek Szukaj.
    if (glassPalette.tonal == null) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .wallpaperRim(dockCornerRadius)
                .clip(dockShape)
                .background(glassPalette.classic?.dock ?: backdrop)
                .background(fill)
                .liquidFrostGlassSurface(glass.glassFrost)
                .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                .lightGlassEdge(dockShape, glass)
                .border(1.25.dp, dockRim, dockShape)
        )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (ActiveTheme.isFlat) Modifier else Modifier.dockDrop(
                    index = dockDrag.dockTarget?.index ?: dockDrag.slotIndex,
                    geometry = dockDrag::geometry,
                    iconSize = iconSize,
                    iconCorner = iconInnerCorner
                )
            )
            .padding(horizontal = overhang)
    ) {
        dockPackages.forEachIndexed { index, slot -> key(slot) {
            val dockFolderId = slot.dockFolderIdOrNull()
            val dockFolder = dockFolderId?.let { dockFolders[it] }
            val folderApps = dockFolder?.packages?.mapNotNull { appsByPackage[it] } ?: emptyList()
            val app = if (dockFolder == null) appsByPackage[slot] else null
            val returnTarget = rememberAppReturnTarget(remember(slot, dockFolder) { dockFolder?.packages ?: listOf(slot) })
            val badgeCount = if (dockFolder != null) {
                dockFolder.packages.sumOf { liveDataMap[it]?.count ?: 0 }
            } else {
                liveDataMap[slot]?.count ?: 0
            }
            val interactionSource = remember(slot) { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                targetValue = if (isPressed && !isEditMode) 0.89f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "dockPress"
            )

            val dockAnchor = rememberLayoutAnchor()
            val hasCustomDockSwipe = !isEditMode && (
                (dockFolder != null && dockFolder.isCoverFolder) ||
                    (dockFolder == null && slot in swipeUpPackages)
                )

            val openMenu = {
                if (!isEditMode) {
                    if (dockFolder != null && dockFolderId != null) {
                        onDockFolderLongPress(dockFolderId, dockAnchor.bounds)
                    } else {
                        onDockLongPress(slot, dockAnchor.bounds)
                    }
                }
            }
            var isHeld by remember { mutableStateOf(false) }
            val slotGestureModifier = Modifier
                .then(
                    if (hasCustomDockSwipe) {
                        Modifier.swipeUp(slot, dockFolder?.isCoverFolder) {
                            if (dockFolder != null && dockFolderId != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onOpenDockFolder(dockFolderId)
                            } else {
                                onDockSwipeUp(slot)
                            }
                        }
                    } else {
                        Modifier
                    }
                )
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        if (!isEditMode) {
                            if (dockFolder != null && dockFolderId != null) {
                                if (dockFolder.isCoverFolder && dockFolder.packages.isNotEmpty()) {
                                    onLaunchApp(dockFolder.packages.first())
                                } else {
                                    onOpenDockFolder(dockFolderId)
                                }
                            } else {
                                onLaunchApp(slot)
                            }
                        } else if (dockFolder != null && dockFolderId != null) {
                            onOpenDockFolder(dockFolderId)
                        }
                    }
                )
                // Dotykiem menu otwiera iconDrag; to jest wejście dla czytników ekranu.
                .semantics {
                    onLongClick(str(R.string.options)) {
                        openMenu()
                        true
                    }
                }

            val isDragged = dockDrag.slot == slot
            val dropTarget = dockDrag.dockTarget
            val draggedIndex = dockDrag.slot?.let { dockPackages.indexOf(it) } ?: -1
            val shift = when {
                dropTarget?.action == DockTarget.Action.INSERT -> if (index >= dropTarget.index) 1 else 0
                draggedIndex >= 0 -> dockDrag.slotIndex?.let { DockGeometry.shiftWhileMoving(index, draggedIndex, it) } ?: 0
                else -> 0
            }
            // Po upuszczeniu układ zmienia się od razu, więc przesunięcie też musi zniknąć bez animacji.
            val shiftFraction by animateFloatAsState(
                targetValue = shift.toFloat(),
                animationSpec = if (dockDrag.active) spring(dampingRatio = 0.82f, stiffness = 520f) else snap(),
                label = "dockShift"
            )
            val dragScale by animateFloatAsState(
                targetValue = when {
                    isDragged || isHeld -> 1.10f
                    dropTarget != null && dropTarget.action != DockTarget.Action.INSERT && dropTarget.index == index -> 1.14f
                    else -> 1f
                },
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                label = "dockDragScale"
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = (if (totalSlots >= mostSlots) Modifier.weight(1f) else Modifier.width(slotWidth))
                    .zIndex(if (isDragged) 1f else 0f)
                    .iconDrag(
                        key = slot,
                        enabled = true,
                        immediate = isEditMode,
                        onHold = { isHeld = it },
                        onMenu = { openMenu() },
                        onStart = {
                            if (isEditMode) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dockDrag.startSlot(slot)
                        },
                        onDelta = { dockDrag.moveSlot(it) },
                        onEnd = { dropped ->
                            val cell = dockDrag.homeCell
                            val toIndex = dockDrag.slotIndex
                            if (dropped && dockDrag.overTrash) onDropSlotOnTrash(slot)
                            else if (dropped && cell != null) onMoveSlotToHome(slot, cell)
                            else if (dropped && toIndex != null) onMoveSlot(slot, toIndex)
                            dockDrag.endSlot()
                        }
                    )
            ) {
                Box(
                    modifier = Modifier
                        .then(dockAnchor.modifier)
                        .graphicsLayer {
                            scaleX = pressScale * dragScale
                            scaleY = pressScale * dragScale
                            translationX = if (isDragged) {
                                dockDrag.slotOffset.x
                            } else {
                                shiftFraction * (dockDrag.geometry()?.step ?: 0f)
                            }
                            translationY = if (isDragged) dockDrag.slotOffset.y else 0f
                            renderEffect = if (isDragged && lensOn) {
                                dragGlass(dockDrag, dockAnchor.toRoot(Offset.Zero), dockDrag.slotOffset, pressScale * dragScale, overDock = false)
                            } else null
                        }
                ) {
                    if (dockFolder != null) {
                        val coverApp = if (dockFolder.isCoverFolder) folderApps.firstOrNull() else null
                        if (coverApp != null) {
                            Box(modifier = slotGestureModifier) {
                                LiquidIconSquircle(
                                    app = coverApp,
                                    fallbackLabel = coverApp.label,
                                    size = iconSize,
                                    settings = settings,
                                    badgeCount = badgeCount,
                                    showBadge = !isEditMode,
                                    wallpaperGlass = if (isEditMode) null else ({ 1f }),
                                    modifier = returnTarget
                                )
                                CoverFolderMark(Modifier.align(Alignment.BottomEnd))
                            }
                        } else {
                            Box(modifier = slotGestureModifier) {
                                LiquidFolderSquircle(
                                    apps = folderApps,
                                    size = iconSize,
                                    settings = settings,
                                    badgeCount = badgeCount,
                                    showBadge = !isEditMode,
                                    modifier = returnTarget
                                )
                            }
                        }
                    } else {
                        LiquidIconSquircle(
                            app = app,
                            fallbackLabel = app?.label ?: slot.substringAfterLast('.'),
                            size = iconSize,
                            settings = settings,
                            badgeCount = badgeCount,
                            showBadge = !isEditMode,
                            wallpaperGlass = if (isEditMode) null else ({ 1f }),
                            modifier = slotGestureModifier.then(returnTarget)
                        )
                    }
                    if (isEditMode) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = (-4).dp, y = (-4).dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1F242D).copy(alpha = 0.9f))
                                .border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape)
                                .clickable { onRemoveFromDock(slot) }
                        ) {
                            LiquidIcon(kind = LiquidIconKind.ARROW_UP, size = 13.dp, tint = Color.White, strokeWidthDp = 2.dp)
                        }
                    }
                }
            }
        } }

        if (showAddSlot) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = if (totalSlots >= mostSlots) Modifier.weight(1f) else Modifier.width(slotWidth)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(iconSize)
                        // Wjeżdża tu odsunięta ikona.
                        .alpha(if (dockDrag.dockTarget?.action == DockTarget.Action.INSERT) 0f else 1f)
                        .clip(iconShape)
                        .background(slotInk.copy(alpha = 0.12f))
                        .border(1.dp, slotInk.copy(alpha = 0.5f), iconShape)
                        .clickable { onAddDockSlot() }
                ) {
                    LiquidIcon(kind = LiquidIconKind.PLUS, size = 22.dp, tint = slotInk, strokeWidthDp = 2.dp)
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchPillOrPageDots(
    pagerState: PagerState,
    isEditMode: Boolean,
    homePageCount: Int,
    settings: LauncherSettings,
    onOpenSearch: () -> Unit,
    onOpenPageOverview: () -> Unit,
    onOpenScreenMenu: (Rect?) -> Unit,
    onJumpToPage: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val pillAnchor = rememberLayoutAnchor()
    val appLibraryPageIndex = homePageCount + 1
    val isPagerScrolling by remember(pagerState) {
        derivedStateOf {
            pagerState.isScrollInProgress ||
                pagerState.currentPageOffsetFraction.absoluteValue > 0.02f
        }
    }
    val isOnTodayView by remember(pagerState) {
        derivedStateOf { pagerState.currentPage == 0 }
    }
    val isOnAppLibrary by remember(pagerState, appLibraryPageIndex) {
        derivedStateOf { pagerState.currentPage >= appLibraryPageIndex }
    }
    val activeHomePageIndex by remember(pagerState, homePageCount) {
        derivedStateOf { (pagerState.currentPage - 1).coerceIn(0, homePageCount - 1) }
    }
    val glassPalette = LocalGlassPalette.current
    var showDotsTemporarily by remember { mutableStateOf(false) }
    LaunchedEffect(isPagerScrolling, activeHomePageIndex) {
        if (isPagerScrolling) {
            showDotsTemporarily = true
        } else if (showDotsTemporarily) {
            delay(1150L)
            showDotsTemporarily = false
        }
    }
    val showDotsNow = isEditMode || isPagerScrolling || showDotsTemporarily
    // Szkło przechodzi z pigułki w kropki w tym samym czasie co one.
    val dotsGlass = animateFloatAsState(if (showDotsNow) 1f else 0f, tween(durationMillis = 190), label = "pillGlass")
    val glass = cardGlass(settings)
    val pillFill = rememberGlassFillBrush(glass, glassPalette)
    val cardBackdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val pillBackdrop = glassPalette.classic?.dock ?: cardBackdrop
    val pillRim = remember(glass, glassPalette) {
        glassPalette.cardRimBrush(glass)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .height(24.dp)
            .then(pillAnchor.modifier)
    ) {
        Crossfade(
            targetState = showDotsNow,
            animationSpec = tween(durationMillis = 190),
            label = "searchPillMorph"
        ) { showDots ->
            if (showDots) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(24.dp)
                        .wallpaperRim(12.dp) { dotsGlass.value }
                        .clip(RoundedCornerShape(50))
                        .background(pillBackdrop.copy(alpha = if (isEditMode) 0.42f else 0.26f))
                        .border(
                            width = if (isEditMode) 1.dp else 0.7.dp,
                            color = LiquidColors.inkLine(alpha = if (isEditMode) 0.52f else 0.22f),
                            shape = RoundedCornerShape(50)
                        )
                        .then(
                            if (isEditMode) Modifier.clickable { onOpenPageOverview() }
                            else Modifier
                        )
                        .padding(horizontal = 10.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .clickable { onJumpToPage(0) }
                    ) {
                        LiquidIcon(
                            kind = LiquidIconKind.COMPASS,
                            size = 10.dp,
                            tint = LiquidColors.ink(alpha = 0.64f),
                            strokeWidthDp = 1.25.dp
                        )
                    }
                    repeat(homePageCount) { index ->
                        val pagerIdx = index + 1
                        val active = activeHomePageIndex == index && !isOnTodayView && !isOnAppLibrary
                        Box(
                            modifier = Modifier
                                .size(if (active) 6.dp else 4.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) LiquidColors.Ink
                                    else LiquidColors.ink(alpha = 0.40f)
                                )
                                .clickable {
                                    if (isEditMode) onOpenPageOverview() else onJumpToPage(pagerIdx)
                                }
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .clickable { onJumpToPage(homePageCount + 1) }
                    ) {
                        LiquidIcon(
                            kind = LiquidIconKind.WIDGET_GRID,
                            size = 10.dp,
                            tint = LiquidColors.ink(alpha = 0.64f),
                            strokeWidthDp = 1.25.dp
                        )
                    }
                }
            } else if (glassPalette.tonal != null) {
                // Wyszukiwanie jest w PaletteSearchBar pod dockiem; tu zostaje miejsce na kropki stron.
                Spacer(modifier = Modifier.height(24.dp))
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        // Przed clip(): obszar dotyku może być wtedy wyższy niż sama pigułka (24 dp).
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = str(R.string.search),
                            onLongClickLabel = str(R.string.screen_menu),
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onOpenScreenMenu(pillAnchor.bounds)
                            },
                            onClick = onOpenSearch
                        )
                        .height(24.dp)
                        .wallpaperRim(12.dp) { 1f - dotsGlass.value }
                        .clip(RoundedCornerShape(50))
                        .background(pillBackdrop)
                        .background(pillFill)
                        .liquidFrostGlassSurface(glass.glassFrost)
                        .lightGlassEdge(RoundedCornerShape(50), glass)
                        .border(0.85.dp, pillRim, RoundedCornerShape(50))
                        .padding(horizontal = 11.dp)
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.SEARCH,
                        size = 10.dp,
                        tint = LiquidColors.ink(alpha = 0.88f),
                        strokeWidthDp = 1.5.dp
                    )
                    Text(
                        text = str(R.string.search),
                        color = LiquidColors.ink(alpha = 0.90f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
