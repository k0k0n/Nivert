package app.nivert.launcher

import androidx.lifecycle.compose.LocalLifecycleOwner
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Pulpit: strony, dock i pasek edycji.

/** Rozmiary pulpitu: siatka i dock mają te same ikony, a rząd docka trafia w kolumny siatki. */
internal data class HomeMetrics(
    val sidePadding: Dp,
    val bottomPadding: Dp,
    val iconSize: Dp,
    val dockSlotWidth: Dp,
    val dockOverhang: Dp,
    val dockHeight: Dp,
    val navigationBar: Dp
)

internal fun homeMetrics(
    maxWidth: Dp,
    maxHeight: Dp,
    settings: LauncherSettings,
    navigationBar: Dp,
    /** Motyw Paleta ma pod dockiem pasek wyszukiwania. */
    hasSearchBar: Boolean
): HomeMetrics {
    val homeHorizontalPad = 16.dp
    val homeGridSpacing = 10.dp
    val gridColsCount = settings.gridCols.coerceIn(4, 5)
    val iconScaleClamped = settings.iconScale.coerceIn(0.80f, 1.20f)
    val gridAreaWidthDp = (maxWidth - homeHorizontalPad * 2).coerceAtLeast(1.dp)
    val homeCellWDp = ((gridAreaWidthDp - homeGridSpacing * (gridColsCount - 1)) / gridColsCount).coerceAtLeast(1.dp)
    val dockSlots = TileGridEngine.dockSlots(settings)
    val dockSlotWDp = ((gridAreaWidthDp - homeGridSpacing * (dockSlots - 1)) / dockSlots).coerceAtLeast(1.dp)
    // Przy pięciu kolumnach pole jest wąskie, więc zamiast zmniejszać ikony dock odrobinę wystaje poza siatkę.
    val dockIconLimit = if (dockSlots > 4) 0.94f else 0.82f

    val maxDockVPadDp = (11.5f * iconScaleClamped).coerceIn(8.5f, 13f).dp
    val searchBarSpaceDp = if (hasSearchBar) {
        MATERIAL_SEARCH_BAR_HEIGHT + MATERIAL_SEARCH_BAR_GAP
    } else {
        0.dp
    }
    val estGridHDp = (maxHeight - 8.dp - 134.dp - searchBarSpaceDp).coerceAtLeast(240.dp)
    val estCellHDp = ((estGridHDp - homeGridSpacing * (TileGridEngine.GRID_ROWS - 1)) / TileGridEngine.GRID_ROWS).coerceAtLeast(1.dp)
    val estIconSizeDp = minOf(
        computeHomeIconSizeDp(homeCellWDp, estCellHDp, settings),
        dockSlotWDp * dockIconLimit
    )
    val estDockHPadDp = ((dockSlotWDp - estIconSizeDp) / 2f).coerceAtLeast(7.dp)
    val estDockVPadDp = minOf(estDockHPadDp, maxDockVPadDp).coerceAtLeast(7.dp)
    val navBarBottomDp = if (settings.hideNavigationBar) {
        0.dp
    } else {
        navigationBar
    }
    val estDockHeightDp = estIconSizeDp + estDockVPadDp * 2
    val homeBottomPadDp = (estDockHeightDp + 44.dp + navBarBottomDp + searchBarSpaceDp)
        .coerceAtLeast(112.dp)

    val exactGridHDp = (maxHeight - 8.dp - homeBottomPadDp).coerceAtLeast(240.dp)
    val exactCellHDp = ((exactGridHDp - homeGridSpacing * (TileGridEngine.GRID_ROWS - 1)) / TileGridEngine.GRID_ROWS).coerceAtLeast(1.dp)
    val unifiedIconSizeDp = minOf(
        computeHomeIconSizeDp(homeCellWDp, exactCellHDp, settings),
        dockSlotWDp * dockIconLimit
    )
    val dockSideDp = (dockSlotWDp - unifiedIconSizeDp) / 2f
    val dockHPadDp = dockSideDp.coerceAtLeast(7.dp)
    val dockVPadDp = minOf(dockHPadDp, maxDockVPadDp).coerceAtLeast(7.dp)
    val dockHeightDp = unifiedIconSizeDp + dockVPadDp * 2

    return HomeMetrics(
        sidePadding = homeHorizontalPad,
        bottomPadding = homeBottomPadDp,
        iconSize = unifiedIconSizeDp,
        dockSlotWidth = dockSlotWDp,
        dockOverhang = if (dockSlots > 4) (dockVPadDp - dockSideDp).coerceIn(0.dp, 8.dp) else 0.dp,
        dockHeight = dockHeightDp,
        navigationBar = navBarBottomDp
    )
}

/** Zawartość pulpitu: banery, pasek edycji, strony i dock. */
@Composable
internal fun StartStage.HomeContent(smartSuggestions: List<Pair<AppInfo, SuggestionReason>>) {
    Column(modifier = Modifier.fillMaxSize()) {
        StartScreenTopBanners(
            isEditMode = isEditMode,
            activeCrash = lastCrashReport,
            onCopyCrash = { crashText ->
                CrashLog.copyToClipboard(context, crashText)
                LiquidToast.show(context, str(R.string.error_report_copied_to_clipboard), Toast.LENGTH_SHORT)
            },
            onDismissCrash = {
                CrashLog.clear(context)
                lastCrashReport = null
            }
        )

        if (isEditMode) HomeEditBar()

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val metrics = homeMetrics(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                settings = settings,
                navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                hasSearchBar = LocalGlassPalette.current.tonal != null
            )
            val swipeUpPackages = remember(state.appCustomizations) {
                state.appCustomizations
                    .filterValues { !it.swipeUpPackage.isNullOrBlank() }
                    .keys
            }
            HomePager(metrics, swipeUpPackages, smartSuggestions)
            HomeDock(metrics, swipeUpPackages, Modifier.align(Alignment.BottomCenter))
            // Tuż nad dockiem, w miejscu „Szukaj” albo kropek stron, więc nie zasłania ikon.
            FolderOffer(Modifier.align(Alignment.BottomCenter).padding(bottom = (metrics.bottomPadding - 42.dp).coerceAtLeast(0.dp)))
        }
    }
}

/** Uszczypnięcie dwoma palcami otwiera przegląd stron. */
internal fun Modifier.pinchToPageOverview(stage: StartStage): Modifier = with(stage) {
    this@pinchToPageOverview
        .pointerInput(Unit) {
            awaitEachGesture {
                var initialDistance = 0f
                var pinchTriggered = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val changes = event.changes
                    var pressedCount = 0
                    var firstIdx = -1
                    var secondIdx = -1
                    for (idx in changes.indices) {
                        if (changes[idx].pressed) {
                            if (firstIdx == -1) firstIdx = idx
                            else if (secondIdx == -1) secondIdx = idx
                            pressedCount++
                        }
                    }
                    if (pressedCount == 0) break

                    if (pressedCount >= 2 && !isEditMode && !isTodayEditMode && !anyOverlayOpen && !dockDrag.anyDragging) {
                        val dist = (changes[firstIdx].position - changes[secondIdx].position).getDistance()
                        if (initialDistance == 0f) {
                            initialDistance = dist
                        } else if (!pinchTriggered && initialDistance > 70f && dist < initialDistance * 0.78f) {
                            pinchTriggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            // Uszczypnięcie „zmniejsza” pulpit do przeglądu stron.
                            showPageOverview = true
                            for (idx in changes.indices) {
                                if (changes[idx].pressed) changes[idx].consume()
                            }
                        }
                    } else {
                        initialDistance = 0f
                    }
                }
            }
        }
}

/** „Zrób folder” po odłożeniu zebranych ikon. Znika sam, a także gdy zaczyna się coś innego. */
@Composable
private fun StartStage.FolderOffer(modifier: Modifier) {
    val ids = droppedTogether
    val page = pagerState.currentPage
    LaunchedEffect(ids) {
        if (ids.isEmpty()) return@LaunchedEffect
        delay(FOLDER_OFFER_MS)
        droppedTogether = emptyList()
    }
    LaunchedEffect(page, dockDrag.anyDragging, anyOverlayOpen) {
        if (dockDrag.anyDragging || anyOverlayOpen || !pagerState.isAligned) droppedTogether = emptyList()
    }
    AnimatedVisibility(
        visible = ids.size > 1,
        enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 380f), initialScale = 0.5f) + fadeIn(tween(120)),
        exit = scaleOut(tween(140), targetScale = 0.8f) + fadeOut(tween(140)),
        modifier = modifier
    ) {
        LiquidPillButton(
            text = str(R.string.make_a_folder),
            icon = LiquidIconKind.FOLDER,
            settings = settings,
            bold = true,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                updateState(TileGridEngine.folderOf(state, droppedTogether))
                droppedTogether = emptyList()
                dockDrag.ripple = TileRipple(dockDrag.pointer, null, 1.8f, pushes = false)
            }
        )
    }
}

private const val FOLDER_OFFER_MS = 8_000L

/** Pasek edycji: z „Edytuj” wyrasta menu z podpisanymi pozycjami, a „Gotowe” kończy. */
@Composable
private fun StartStage.HomeEditBar() {
    val scope = rememberCoroutineScope()
    val drop = remember { List(2) { Springy(scope, 1f) } }
    LaunchedEffect(Unit) { drop.forEachIndexed { i, pill -> pill.to(0f, TileBounce.MOVE, after = i * 60L) } }
    fun falls(pill: Springy) = Modifier.graphicsLayer {
        translationY = -64.dp.toPx() * pill.value
        alpha = (1f - pill.value).coerceIn(0f, 1f)
    }
    val edit = rememberLayoutAnchor()
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Box(falls(drop[0]).then(edit.modifier)) {
            LiquidPillButton(
                text = str(R.string.edit),
                icon = LiquidIconKind.PENCIL,
                settings = settings,
                bold = true,
                onClick = { hapticTarget = HapticMenuTarget.EditTarget(pagerState.currentPage, edit.bounds) }
            )
        }
        Box(falls(drop[1])) {
            LiquidPillButton(
                text = str(R.string.done),
                settings = settings,
                bold = true,
                onClick = {
                    editingItemId = null
                    showHomeLook = false
                    isEditMode = false
                }
            )
        }
    }
}

private fun StartStage.isHomeGesturesAllowed(): Boolean =
    !isEditMode && pagerState.currentPage in 1..homePageCount

// Jeden gest dla pulpitu i docka: przy ruchu w górę wyszukiwarka idzie za palcem.
private suspend fun PointerInputScope.homeSwipes(stage: StartStage, fromDock: Boolean) = with(stage) {
    var dragTotal = 0f
    var handled = false
    var pulling = false
    val velocity = VelocityTracker()
    fun swipeUpAction(): GestureAction = state.settings.swipeUpAction
        .let { if (fromDock && it == GestureAction.NONE) GestureAction.SEARCH else it }
    fun act(direction: Int) {
        if (handled || direction == 0 || (direction > 0 && fromDock)) return
        handled = true
        executeGestureAction(if (direction > 0) state.settings.swipeDownAction else swipeUpAction())
    }
    detectSteepDrag(
        onStart = {
            dragTotal = 0f
            pulling = false
            handled = false
            velocity.resetTracking()
            isHomeGesturesAllowed()
        },
        onDrag = { change, amount ->
            velocity.addPosition(change.uptimeMillis, change.position)
            dragTotal += amount
            val total = dragTotal.toDp().value
            if (handled) {
                // Akcja już poszła, reszta ruchu nic nie znaczy.
            } else if (pulling || (swipeUpAction() == GestureAction.SEARCH && total < 0f)) {
                // Wyszukiwarka idzie za palcem i decyduje dopiero po puszczeniu.
                val progress = PullRules.searchProgress(-total)
                if (pulling || progress > 0f) {
                    pulling = true
                    searchPull.dragTo(progress)
                }
            } else if (abs(total) > PullRules.ACTION) {
                act(if (total > 0f) 1 else -1)
            }
        },
        onEnd = {
            val speed = velocity.calculateVelocity().y.toDp().value
            if (pulling) {
                if (PullRules.opensSearch(searchPull.goal, -speed)) showSearch = true
                else searchPull.settle(open = false)
            } else {
                act(PullRules.flick(dragTotal.toDp().value, speed))
            }
        },
        onCancel = { if (pulling) searchPull.settle(open = false) }
    )
}

/** Widok Dzisiaj, strony pulpitu i Biblioteka. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StartStage.HomePager(
    metrics: HomeMetrics,
    swipeUpPackages: Set<String>,
    smartSuggestions: List<Pair<AppInfo, SuggestionReason>>
) {
    val pagerFlingBehavior = rememberCalmPageFling(pagerState)
    val edgePull = rememberEdgePull(pagerState)
    val widgetExtras = rememberWidgetExtras()
    // Za ostatnią stroną system rozciągał cały ekran i ten wracał, co wyglądało jak przycięcie. Listy na stronach mają to dalej.
    val listOverscroll = LocalOverscrollConfiguration.current
    CompositionLocalProvider(LocalOverscrollConfiguration provides null) { HorizontalPager(
        state = pagerState,
        key = { page ->
            when (page) {
                0 -> "today"
                appLibraryPageIndex -> "library"
                else -> visibleHomePages.getOrNull(page - 1)?.let { pageNames[it] } ?: "none $page"
            }
        },
        beyondViewportPageCount = (homePageCount + 1).coerceAtMost(3),
        pageSpacing = 12.dp,
        flingBehavior = pagerFlingBehavior,
        // Ikona niesiona z pulpitu musi być nad dockiem, a nie pod nim.
        modifier = Modifier
            .fillMaxSize()
            .listen(edgePull)
            .zIndex(if (dockDrag.homeDragging) 1f else 0f)
    ) { page ->
        // Ta sama przezroczystość, którą strona ma niżej w swojej warstwie.
        val pageFade: () -> Float = remember(pagerState, page, homePageCount, appLibraryPageIndex) {
            {
                val at = pagerState.currentPage + pagerState.currentPageOffsetFraction
                if (homeEntrance.movesTiles) 1f else if (page == 0 || page == appLibraryPageIndex) {
                    lerpFloat(1f, 0.42f, (at - page).absoluteValue.coerceIn(0f, 1f))
                } else {
                    lerpFloat(1f, 0.72f, maxOf(1f - at, at - homePageCount, 0f).coerceAtMost(1f))
                }
            }
        }
        val pageSeen: () -> Boolean = remember(pagerState, page) {
            { (pagerState.currentPage + pagerState.currentPageOffsetFraction - page).absoluteValue < 0.999f && !anyOverlayOpen && !islandExpanded.value }
        }
        val calm = homeEntrance.motion == HomeMotion.CALM
        val side = page == 0 || page == appLibraryPageIndex
        // W edycji strona rusza się w całości, jak zwykła lista.
        val edited = page == 0 && isTodayEditMode || page == appLibraryPageIndex && isLibraryEditMode
        val tileMotion = remember(pagerState, page, calm, side, edited) {
            if (calm || edited) null else TileMotion(
                homeEntrance,
                width = { pagerState.layoutInfo.viewportSize.width.toFloat() },
                height = { pagerState.layoutInfo.viewportSize.height.toFloat() },
                offset = { page - pagerState.currentPage - pagerState.currentPageOffsetFraction },
                step = { (pagerState.layoutInfo.pageSize + pagerState.layoutInfo.pageSpacing).toFloat() },
                pinned = { side },
                spring = accordion
            )
        }
        // Biblioteka i Dzisiaj dociągają się w całości (pullBack), bo rozciągana lista odjeżdżała od ramek kart.
        val stretch = if (side) null else listOverscroll
        CompositionLocalProvider(LocalRimFade provides pageFade, LocalPageSeen provides pageSeen, LocalTileMotion provides tileMotion, LocalOverscrollConfiguration provides stretch) {
            Box(Modifier.fillMaxSize()) {
                when (page) {
                    0 -> TodayPage(page, widgetExtras, edgePull)
                    appLibraryPageIndex -> AppLibraryPage(page, smartSuggestions, edgePull)
                    else -> HomePage(page, metrics, widgetExtras, swipeUpPackages)
                }
            }
        }
    } }
}

/** Widok Dzisiaj i Biblioteka lekko maleją i gasną, gdy odjeżdżają na bok. W zestawach animacji ruszają się same karty. */
private fun Modifier.sidePageMotion(stage: StartStage, page: Int, motion: TileMotion?): Modifier =
    graphicsLayer {
        if (motion != null && stage.homeEntrance.movesTiles) {
            translationX = motion.hold()
            return@graphicsLayer
        }
        val pagerState = stage.pagerState
        val pageOffset = (pagerState.currentPage - page) +
            pagerState.currentPageOffsetFraction
        val absOff = pageOffset.absoluteValue.coerceIn(0f, 1f)
        val scale = lerpFloat(1f, 0.95f, absOff)
        scaleX = scale
        scaleY = scale
        alpha = lerpFloat(1f, 0.42f, absOff)
        translationX = pageOffset * 18.dp.toPx()
    }

@Composable
private fun StartStage.TodayPage(page: Int, widgetExtras: WidgetExtras, edgePull: EdgePull) {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    val hasNotificationAccess = rememberNotificationAccess()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .sidePageMotion(this, page, LocalTileMotion.current)
            .shift(edgePull)
            .pullBack()
    ) {
        val isTodayVisible by remember(pagerState) {
            derivedStateOf {
                pagerState.settledPage == 0 && !pagerState.isScrollInProgress
            }
        }
        TodayViewPage(
            todayWidgets = state.todayWidgets,
            settings = settings,
            liveDataMap = liveDataMap,
            hasNotificationAccess = hasNotificationAccess,
            widgetExtras = widgetExtras,
            isEditMode = isTodayEditMode,
            onSetEditMode = { isTodayEditMode = it },
            onOpenSearch = { showSearch = true },
            onOpenAddWidgetPicker = {
                widgetPickerDestination = NativeWidgetDestination.TODAY
                showWidgetPicker = true
            },
            onReorderTodayWidgets = { reordered ->
                updateState(state.copy(todayWidgets = reordered))
            },
            onResizeTodayEntry = { entry ->
                val resized = entry.cycledSize()
                updateState(
                    state.copy(
                        todayWidgets = state.todayWidgets.map {
                            if (it.id == entry.id) resized else it
                        }
                    )
                )
            },
            onRemoveTodayEntry = { entry ->
                entry.appWidgetId?.let { awId ->
                    NativeWidgetHostManager.deleteWidgetId(context, awId)
                }
                updateState(
                    state.copy(
                        todayWidgets = state.todayWidgets.filterNot { it.id == entry.id }
                    )
                )
            },
            onWidgetLongPress = { entry, anchor ->
                hapticTarget = HapticMenuTarget.TodayTarget(entry.id, anchor)
            },
            onResetDefault = {
                state.todayWidgets.forEach { entry ->
                    entry.appWidgetId?.let { awId ->
                        NativeWidgetHostManager.deleteWidgetId(context, awId)
                    }
                }
                updateState(state.copy(todayWidgets = defaultTodayWidgets()))
                LiquidToast.show(context, str(R.string.default_today_page_restored), Toast.LENGTH_SHORT)
            },
            onLaunchApp = { launchTrackedApp(it) },
            onOpenNotificationSettings = {
                openSystemActivity(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            onRefreshWeather = {
                scope.launch { WeatherHub.refreshIfNeeded(settings, force = true) }
            },
            focusProfiles = state.focusProfiles,
            activeProfileId = state.activeProfileId,
            onSelectFocusProfile = { pid -> activateFocusProfile(pid) },
            isVisible = isTodayVisible
        )
    }
}

@Composable
private fun StartStage.AppLibraryPage(page: Int, smartSuggestions: List<Pair<AppInfo, SuggestionReason>>, edgePull: EdgePull) {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    val smartSuggestionApps = remember(smartSuggestions) { smartSuggestions.map { it.first } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .sidePageMotion(this, page, LocalTileMotion.current)
            .shift(edgePull)
            .pullBack()
    ) {
        val isCurrent by remember(pagerState, page) { derivedStateOf { pagerState.currentPage == page } }
        AppLibraryPage(
            apps = libraryApps,
            isCurrent = isCurrent,
            isBusy = { pagerState.isScrollInProgress },
            categoryOrder = state.libraryCategoryOrder,
            hiddenCategories = state.hiddenLibraryCategories,
            isEditMode = isLibraryEditMode,
            onSetEditMode = { isLibraryEditMode = it },
            onUpdateLayout = { order, hidden ->
                updateState(
                    state.copy(
                        libraryCategoryOrder = order,
                        hiddenLibraryCategories = hidden
                    )
                )
            },
            appOrder = state.libraryAppOrder,
            onResetLayout = {
                updateState(
                    state.copy(
                        libraryCategoryOrder = emptyList(),
                        hiddenLibraryCategories = emptySet(),
                        libraryAppOrder = emptyMap()
                    )
                )
            },
            usageCounts = state.usageCounts,
            hiddenLockedPackages = state.hiddenLockedPackages,
            hiddenAppPackages = state.hiddenAppPackages,
            smartSuggestions = smartSuggestionApps,
            settings = settings,
            liveDataMap = liveDataMap,
            onLaunchApp = { launchTrackedApp(it) },
            onAppLongPress = { pkg, anchor ->
                hapticTarget = HapticMenuTarget.LibraryTarget(pkg, anchor)
            },
            onExpandCategory = { cat ->
                expandedLibraryCategory = cat
            },
            onOpenHiddenFolder = {
                BiometricAuth.authenticate(
                    context = context,
                    title = str(R.string.locked_apps),
                    subtitle = str(R.string.confirm_your_identity_to_open_the_2),
                    onSuccess = { showHiddenVault = true }
                )
            },
            onOpenSettings = { showSettings = true }
        )
    }
}

@Composable
private fun StartStage.HomePage(page: Int, metrics: HomeMetrics, widgetExtras: WidgetExtras, swipeUpPackages: Set<String>) {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    val hasNotificationAccess = rememberNotificationAccess()
    val tiltState = LocalTiltState.current
    val homePage = visibleHomePages.getOrElse(page - 1) { 0 }
    val pageItems = remember(state.items, homePage) {
        state.items.filter { it.page == homePage }
    }
    val depthFactor = if (isEditMode || dockDrag.active) 0f else settings.depth3DMode.tiltFactor

    val lean = remember { PageLean() }
    Box(
        modifier = Modifier
            .then(lean.outside.modifier)
            .fillMaxSize()
            .pointerInput(Unit) { homeSwipes(this@HomePage, fromDock = false) }
            .graphicsLayer {
                val scrollPos = pagerState.currentPage +
                    pagerState.currentPageOffsetFraction
                val pageOffset = scrollPos - page
                val absOff = pageOffset.absoluteValue.coerceIn(0f, 1f)
                val restFactor = (1f - absOff * 1.4f).coerceIn(0f, 1f)
                val edgeOut = when {
                    homeEntrance.movesTiles -> 0f
                    scrollPos < 1f -> (1f - scrollPos).coerceIn(0f, 1f)
                    scrollPos > homePageCount.toFloat() ->
                        (scrollPos - homePageCount.toFloat()).coerceIn(0f, 1f)
                    else -> 0f
                }

                if (depthFactor > 0f && restFactor > 0f) {
                    val tilt = tiltState.value
                    cameraDistance = 16f * density
                    rotationY = tilt.x * 3.8f * depthFactor * restFactor
                    rotationX = -tilt.y * 2.8f * depthFactor * restFactor
                    translationX = tilt.x * 8.dp.toPx() * depthFactor * restFactor
                    translationY = tilt.y * 6.dp.toPx() * depthFactor * restFactor
                } else {
                    rotationY = 0f
                    rotationX = 0f
                    translationX = 0f
                    translationY = 0f
                }

                val homeScale = lerpFloat(1f, 0.955f, edgeOut)
                scaleX = homeScale
                scaleY = homeScale
                alpha = lerpFloat(1f, 0.72f, edgeOut)
                lean.set(Offset(rotationX, rotationY), Offset(translationX, translationY), homeScale, cameraDistance, size)
            }
            .then(lean.inside.modifier)
            .padding(start = metrics.sidePadding, end = metrics.sidePadding, top = 8.dp, bottom = metrics.bottomPadding)
    ) {
        val isHomePageVisible by remember(pagerState, page) {
            derivedStateOf {
                pagerState.settledPage == page && !pagerState.isScrollInProgress
            }
        }
        val depth = LocalDepthMotion.current
        val view = androidx.compose.ui.platform.LocalView.current
        val depthFront = remember(depth, pagerState, page) {
            depth?.let { motion ->
                DepthFront(
                    motion,
                    lean,
                    seen = { homeEntrance.landed },
                    still = { pagerState.currentPage == page && pagerState.currentPageOffsetFraction == 0f && !homeEntrance.isPending && !accordion.active && !isEditMode },
                    screen = { view.rootView.let { androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) } }
                )
            }
        }
        CompositionLocalProvider(LocalDepthFront provides depthFront) { HomePageGrid(
            pageItems = pageItems,
            currentPage = homePage,
            appsByPackage = appsByPackage,
            settings = settings,
            liveDataMap = liveDataMap,
            hasNotificationAccess = hasNotificationAccess,
            widgetExtras = widgetExtras,
            isEditMode = isEditMode,
            actions = HomeGridActions(
                onLaunchApp = { launchTrackedApp(it) },
                onFolderClick = { folder ->
                    openFolderInEditMode = false
                    openFolderId = folder.id
                },
                onOpenNotificationSettings = {
                    openSystemActivity(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onRefreshWeather = {
                    scope.launch { WeatherHub.refreshIfNeeded(settings, force = true) }
                },
                // Jedna zasada: przytrzymanie elementu (ikona, folder, widżet) = menu
                // kontekstowe; przytrzymanie pustego miejsca = tryb edycji pulpitu.
                onItemLongPress = { item, anchor ->
                    // W trybie edycji przytrzymanie służy do przeciągania — menu
                    // nie może wyskoczyć w trakcie (widżety mają własne onLongClick).
                    if (!isEditMode) {
                        hapticTarget = HapticMenuTarget.HomeTarget(item.id, anchor)
                    }
                },
                onEmptySpaceLongPress = {
                    isEditMode = true
                },
                onMoveItem = { id, col, row ->
                    updateState(TileGridEngine.moveItemOnPage(state, id, col, row))
                },
                onMoveTogether = { ids, col, row ->
                    updateState(TileGridEngine.moveTogether(state, ids, col, row))
                    droppedTogether = ids
                },
                onPreviewMove = { id, col, row ->
                    val moved = TileGridEngine.moveItemOnPage(state, id, col, row).items.filter { it.page == homePage }
                    moved.takeIf { it.size == pageItems.size }
                },
                onMergeIntoFolder = { draggedIds, targetId ->
                    updateState(draggedIds.fold(state) { now, id -> TileGridEngine.mergeIntoFolder(now, id, targetId) })
                },
                onMergeIntoWidgetStack = { draggedId, targetId ->
                    updateState(TileGridEngine.mergeIntoWidgetStack(state, draggedId, targetId))
                    LiquidToast.show(context, str(R.string.combined_into_a_widget_stack), Toast.LENGTH_SHORT)
                },
                onEdgeCross = { ids, direction ->
                    val targetHomePage = (homePage + direction).coerceAtLeast(0)
                    val updated = ids.fold(state) { now, id -> TileGridEngine.moveItemToPage(now, id, targetHomePage) }
                    updateState(updated)
                    goToHomePage(targetHomePage)
                },
                onRemoveWidget = { id ->
                    state.items.find { it.id == id }?.appWidgetId?.let { awId ->
                        NativeWidgetHostManager.deleteWidgetId(context, awId)
                    }
                    updateState(state.copy(items = state.items.filterNot { it.id == id }))
                },
                onResizeWidget = { id ->
                    updateState(TileGridEngine.cycleWidgetSizeOnHome(state, id))
                },
                onStretchWidget = { id, cells -> updateState(WidgetSizes.resize(state, id, cells)) },
                onRemoveAppFromHome = { pkg ->
                    val updated = TileGridEngine.removeAppFromHome(state, pkg, appsByPackage)
                    updateState(updated)
                    LiquidToast.show(context, str(R.string.moved_to_the_library), Toast.LENGTH_SHORT)
                },
                onEditItemTap = { item ->
                    editingItemId = item.id
                },
                onItemSwipeUp = { item ->
                    when {
                        item.isFolder && item.isCoverFolder -> {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            openFolderInEditMode = false
                            openFolderId = item.id
                        }
                        item.isApp && item.packageName != null -> {
                            handleAppSwipeUp(item.packageName)
                        }
                    }
                },
                onDropOnDock = { item, target ->
                    val folderId = state.dockPackages.getOrNull(target.index)?.dockFolderIdOrNull()
                    val pkg = item.packageName
                    updateState(
                        if (target.action == DockTarget.Action.ADD_TO_FOLDER && folderId != null && pkg != null) {
                            TileGridEngine.addAppToDockFolder(state, folderId, pkg, appsByPackage)
                        } else {
                            TileGridEngine.moveHomeItemToDock(state, item.id, target.index, appsByPackage)
                        }
                    )
                },
                onDropOnTrash = { item ->
                    updateState(TileGridEngine.removeHomeItem(state, item.id))
                    item.appWidgetId?.let { NativeWidgetHostManager.deleteWidgetId(context, it) }
                }
            ),
            dockDrag = dockDrag,
            syncedIconSize = metrics.iconSize,
            swipeUpPackages = swipeUpPackages,
            isPageVisible = isHomePageVisible
        ) }
    }
}

/** Wysokość docka w ułamku ekranu, do ruchu rzędami. */
private const val DOCK_Y = 0.92f

/** Pigułka „Szukaj”, dock i pasek wyszukiwania. Zjeżdża na bok razem ze stronami pulpitu. */
@Composable
private fun StartStage.HomeDock(metrics: HomeMetrics, swipeUpPackages: Set<String>, modifier: Modifier) {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    val tiltState = LocalTiltState.current
    val tonalColors = LocalGlassPalette.current.tonal
    val dockDepthFactor = if (isEditMode || dockDrag.active) 0f else settings.depth3DMode.tiltFactor
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp + metrics.navigationBar)
            .graphicsLayer {
                val scrollPos = pagerState.currentPage +
                    pagerState.currentPageOffsetFraction
                val leftSlide = (1f - scrollPos).coerceIn(0f, 1f)
                val rightSlide = (scrollPos - homePageCount).coerceIn(0f, 1f)
                val edgeSlide = maxOf(leftSlide, rightSlide)
                val restFactor = (1f - edgeSlide * 1.5f).coerceIn(0f, 1f)

                val fullyHidden = edgeSlide >= 0.985f
                val offscreenPad = if (fullyHidden) 96.dp.toPx() else 12.dp.toPx()
                val away = leftSlide - rightSlide
                // Domino i harmonijka: dock jedzie jak kafelek z tego samego miejsca strony, więc nic pod niego nie wjeżdża.
                val along = if (fullyHidden || away == 0f || !homeEntrance.movesTiles) null else when (homeEntrance.motion) {
                    HomeMotion.DOMINO -> TileMotion.row(away, DOCK_Y)
                    HomeMotion.ACCORDION -> TileMotion.column(away, 0.5f)
                    else -> null
                }
                val dockSlideX = (along ?: away) * (size.width + offscreenPad)
                val dockScale = if (along != null) 1f else lerpFloat(1f, 0.955f, edgeSlide)

                var gyroTx = 0f
                var gyroTy = 0f
                if (dockDepthFactor > 0f && restFactor > 0f && !fullyHidden) {
                    val tilt = tiltState.value
                    cameraDistance = 14f * density
                    gyroTx = tilt.x * 13.dp.toPx() * dockDepthFactor * restFactor
                    gyroTy = tilt.y * 9.dp.toPx() * dockDepthFactor * restFactor
                    rotationY = tilt.x * 5.2f * dockDepthFactor * restFactor
                    rotationX = -tilt.y * 3.8f * dockDepthFactor * restFactor
                } else {
                    rotationY = 0f
                    rotationX = 0f
                }

                translationX = dockSlideX + gyroTx
                val risen = homeEntrance.dock
                translationY = gyroTy + (1f - risen) * TILE_RISE.toPx()
                scaleX = dockScale
                scaleY = dockScale
                val seen = if (along == null) 1f - edgeSlide * 0.95f else if (homeEntrance.motion == HomeMotion.DOMINO) 1f - 0.55f * along.absoluteValue else 1f
                alpha = if (fullyHidden) 0f else seen.coerceIn(0f, 1f) * risen
            }
            .pointerInput(Unit) { homeSwipes(this@HomeDock, fromDock = true) }
    ) {
        // Na czas „Zrób folder” ustępuje mu miejsca.
        val dots by animateFloatAsState(if (droppedTogether.size > 1) 0f else 1f, tween(140), label = "dots")
        Box(Modifier.graphicsLayer { alpha = dots }) {
            SearchPillOrPageDots(
                pagerState = pagerState,
                isEditMode = isEditMode,
                homePageCount = homePageCount,
                settings = settings,
                onOpenSearch = { showSearch = true },
                onOpenPageOverview = { showPageOverview = true },
                onOpenScreenMenu = { anchor ->
                    hapticTarget = HapticMenuTarget.ScreenTarget(pagerState.currentPage, anchor)
                },
                onJumpToPage = { targetIdx ->
                    scope.launch { pagerState.animateScrollToPage(targetIdx) }
                }
            )
        }

        CompositionLocalProvider(LocalRimFade provides remember { { homeEntrance.dock } }) { GlassDock(
            dockPackages = state.dockPackages,
            dockFolders = state.dockFolders,
            appsByPackage = appsByPackage,
            settings = settings,
            liveDataMap = liveDataMap,
            isEditMode = isEditMode,
            iconSize = metrics.iconSize,
            dockHeight = metrics.dockHeight,
            slotWidth = metrics.dockSlotWidth,
            overhang = metrics.dockOverhang,
            swipeUpPackages = swipeUpPackages,
            onLaunchApp = { launchTrackedApp(it) },
            onOpenDockFolder = { fid ->
                openFolderInEditMode = false
                openFolderId = "$DOCK_FOLDER_PREFIX$fid"
            },
            onDockLongPress = { pkg, anchor ->
                hapticTarget = HapticMenuTarget.DockTarget(pkg, anchor)
            },
            onDockFolderLongPress = { fid, anchor ->
                hapticTarget = HapticMenuTarget.DockFolderTarget(fid, anchor)
            },
            onDockSwipeUp = { pkg ->
                handleAppSwipeUp(pkg)
            },
            onRemoveFromDock = { slot ->
                val fid = slot.dockFolderIdOrNull()
                if (fid != null) {
                    updateState(TileGridEngine.dissolveDockFolder(state, fid, appsByPackage))
                    LiquidToast.show(context, str(R.string.dock_folder_dissolved), Toast.LENGTH_SHORT)
                } else {
                    updateState(TileGridEngine.removeAppFromDock(state, slot, appsByPackage))
                    LiquidToast.show(context, str(R.string.moved_from_the_dock_to_the), Toast.LENGTH_SHORT)
                }
            },
            onAddDockSlot = { showDockPicker = true },
            dockDrag = dockDrag,
            onMoveSlot = { slot, index -> updateState(TileGridEngine.moveDockSlot(state, slot, index)) },
            onMoveSlotToHome = { slot, cell ->
                updateState(
                    TileGridEngine.moveDockSlotToHome(state, slot, cell.page, cell.col, cell.row, appsByPackage)
                )
            },
            onDropSlotOnTrash = { slot ->
                updateState(TileGridEngine.removeDockSlot(state, slot))
            }
        ) }

        if (tonalColors != null) {
            PaletteSearchBar(
                colors = tonalColors,
                enabled = !isEditMode,
                onOpenSearch = { showSearch = true },
                onOpenScreenMenu = { anchor ->
                    hapticTarget = HapticMenuTarget.ScreenTarget(pagerState.currentPage, anchor)
                }
            )
        }
    }
}

/** Dane i akcje widżetów, które są takie same na pulpicie i w Widoku Dzisiaj. */
@Composable
internal fun StartStage.rememberWidgetExtras(): WidgetExtras {
    val folder = settings.photoWidgetFolder
    val inFolder by PhotoFolder.content.collectAsStateWithLifecycle()
    // Nowe zdjęcia z aparatu dochodzą po powrocie na pulpit.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(folder, owner) { if (folder != null) owner.whileOnTop { PhotoFolder.refresh(context, folder) } }
    val folderFiles = inFolder?.takeIf { it.tree == folder }?.files
    return remember(
        hasCalendarAccess,
        state.checklist,
        settings.photoWidgetFiles,
        folder,
        folderFiles,
        settings.photoWidgetAutoRotate,
        settings.photoWidgetSeconds,
        settings.photoWidgetChange,
        state.stepGoal,
        state.screenLimitMin,
        state.habits,
        state.countdowns,
        state.quickContacts,
        state.currencies,
        appsByPackage
    ) {
        WidgetExtras(
            hasCalendarAccess = hasCalendarAccess,
            checklist = state.checklist,
            onRequestCalendarPermission = {
                launchers.calendar.launch(Manifest.permission.READ_CALENDAR)
            },
            onRefreshCalendar = {
                scope.launch { CalendarHub.refreshEvents(context) }
            },
            onToggleChecklistItem = { itemId ->
                launcherViewModel.toggleChecklistItem(itemId)
            },
            // Pusty albo niedostępny folder: zostaje album.
            photoFiles = if (folder != null && !folderFiles.isNullOrEmpty()) folderFiles else settings.photoWidgetFiles,
            photoFolder = folder != null && !folderFiles.isNullOrEmpty(),
            photoAutoRotate = settings.photoWidgetAutoRotate,
            photoSeconds = settings.photoWidgetSeconds,
            photoChange = settings.photoWidgetChange,
            onPickPhotoWidgetImages = {
                launchers.widgetPhotos.launch(ONLY_PHOTOS)
            },
            stepGoal = state.stepGoal,
            screenLimitMin = state.screenLimitMin,
            habits = state.habits,
            countdowns = state.countdowns,
            quickContacts = state.quickContacts,
            onRequestBluetoothPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    launchers.bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    BluetoothBatteryHub.refresh(context)
                }
            },
            onRequestActivityPermission = {
                launchers.steps.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            },
            onTapHabit = { habitId ->
                launcherViewModel.tapHabit(habitId)
            },
            onDecrementHabit = { habitId ->
                launcherViewModel.decrementHabit(habitId)
            },
            onOpenHabitsEditor = { showHabitsEditor = true },
            onOpenCard = { kind, from -> overlays.open(StartOverlay.Card(kind, from)) },
            onOpenPhoto = { name, turn, from ->
                val files = if (folder != null && !folderFiles.isNullOrEmpty()) folderFiles else settings.photoWidgetFiles
                overlays.open(StartOverlay.Photo(files, name, turn, from))
            },
            onOpenQuickContactsEditor = { showQuickContactsEditor = true },
            currencies = state.currencies,
            appOf = { appsByPackage[it] }
        )
    }
}

@Composable
private fun LiquidPillButton(
    text: String,
    settings: LauncherSettings,
    icon: LiquidIconKind? = null,
    bold: Boolean = false,
    onClick: () -> Unit
) {
    // To samo szkło co grupy ustawień i menu: kolor z tapety, frost i pryzmatyczna krawędź.
    val palette = LocalGlassPalette.current
    val fill = rememberGlassFillBrush(settings, palette)
    val backdrop = rememberWidgetBackdropColor(settings, palette)
    val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
    val shape = RoundedCornerShape(50)
    InkShaded {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            modifier = Modifier
                .heightIn(min = 44.dp)
                .wallpaperRim(ROUND, water = true)
                .clip(shape)
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(settings.glassFrost)
                .lightGlassEdge(shape)
                .border(1.dp, rim, shape)
                .clickable { onClick() }
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            if (icon != null) {
                LiquidIcon(kind = icon, size = 18.dp, tint = LiquidColors.Ink)
            }
            Text(
                text = text,
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}
