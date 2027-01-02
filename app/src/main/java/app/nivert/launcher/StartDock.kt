package app.nivert.launcher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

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
            val bounce = rememberTileBounce(isEditMode)
            val calm = LocalLightLook.current
            val wasEdited = remember { booleanArrayOf(isEditMode) }
            LaunchedEffect(isEditMode) {
                if (wasEdited[0] == isEditMode) return@LaunchedEffect
                wasEdited[0] = isEditMode
                if (calm) return@LaunchedEffect bounce.badge.set(if (isEditMode) 1f else 0f)
                val after = dockAnchor.bounds?.let { BounceRules.delayMs((it.center - dockDrag.pointer).getDistance() / density.density) } ?: 0L
                bounce.kick(if (isEditMode) BounceRules.ENTER else BounceRules.LEAVE, after)
                if (isEditMode) bounce.badge.to(1f, TileBounce.BADGE, after = after + 90L) else bounce.badge.set(0f)
            }
            val ripple = dockDrag.ripple
            val seenRipple = remember { arrayOf(ripple) }
            LaunchedEffect(ripple) {
                if (ripple == null || ripple.pushes || calm || seenRipple[0] === ripple) return@LaunchedEffect
                seenRipple[0] = ripple
                bounce.kick(ripple.speed, dockAnchor.bounds?.let { BounceRules.delayMs((it.center - ripple.at).getDistance() / density.density) } ?: 0L)
            }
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
                            scaleX = pressScale * dragScale * bounce.stretchX
                            scaleY = pressScale * dragScale * bounce.stretchY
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
                                .graphicsLayer {
                                    scaleX = bounce.badge.value.coerceAtLeast(0f)
                                    scaleY = scaleX
                                }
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
