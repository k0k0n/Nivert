package app.nivert.launcher

import android.Manifest
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Okna otwierane z pulpitu i Biblioteki: wyspa, foldery, wyszukiwarka, menu po przytrzymaniu, nowości.

/** Okno rośnie w miejscu. */
internal val modalGrow = fadeIn(tween(180)) +
    scaleIn(
        initialScale = 0.91f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
    )
/** To samo i lekko podjeżdża. */
internal val modalEnter = modalGrow +
    slideInVertically(
        initialOffsetY = { it / 22 },
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    )
internal val modalExit = fadeOut(tween(130)) +
    scaleOut(targetScale = 0.94f, animationSpec = tween(130))

/** Liquid Island: żywe aktywności w pasku stanu, nad pulpitem, pod nakładkami. */
@Composable
internal fun StartStage.HomeIsland() {
    val hasNotificationAccess = rememberNotificationAccess()
    val glassPalette = LocalGlassPalette.current
    WhileDragging(dockDrag) { dragging ->
        LiquidIslandHost(
            visible = settings.liquidIslandEnabled &&
                hasNotificationAccess &&
                !isEditMode &&
                !isTodayEditMode &&
                !isLibraryEditMode &&
                !anyOverlayOpen &&
                !dragging &&
                homeRemoval == null,
            appsByPackage = appsByPackage,
            onLaunchApp = { launchTrackedApp(it) },
            lockedPackages = state.lockedPackages + state.hiddenLockedPackages,
            showMessages = settings.liquidIslandMessages,
            onExpandedChange = { islandExpanded.value = it },
            // Pod wyspą tapeta nie ciemnieje, więc szkło jest gęstsze niż w oknach.
            cardGlass = if (LocalLiquidLens.current) glassPalette.overlaySurfaceColor(settings, densityBoost = 0.22f) else null
        )
    }
}

/** To, z czego menu składa swoje pozycje. */
private class HoldMenuContent(
    val target: HapticMenuTarget?,
    val state: LauncherState,
    val apps: Map<String, AppInfo>,
    val shortcuts: List<AppShortcutItem>,
    val liveData: Map<String, LiveTileData>
)

private class LoadedShortcuts(val target: HapticMenuTarget, val list: List<AppShortcutItem>)

/** Tyle menu czeka na skróty aplikacji. Zwykle są po klatce lub dwóch, a dołożone później przesuwałyby całą kartę. */
private const val SHORTCUTS_WAIT_MS = 120L

/** Menu po przytrzymaniu. W trakcie ruchu ma stałą treść, bo każda zmiana wysokości wyglądała jak przeskok. */
@Composable
internal fun StartStage.HoldMenu() {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf<LoadedShortcuts?>(null) }
    val target = hapticTarget
    val app = when (target) {
        is HapticMenuTarget.DockTarget -> target.packageName
        is HapticMenuTarget.LibraryTarget -> target.packageName
        is HapticMenuTarget.HomeTarget -> state.items.find { it.id == target.itemId }?.takeIf { it.isApp }?.packageName
        else -> null
    }
    LaunchedEffect(target) {
        if (target == null || app == null) return@LaunchedEffect
        val loading = async { AppRepository.loadAppShortcuts(context, app) }
        val inTime = withTimeoutOrNull(SHORTCUTS_WAIT_MS) { loading.await() }
        if (inTime == null) loaded = LoadedShortcuts(target, emptyList())
        loaded = LoadedShortcuts(target, inTime ?: loading.await())
    }
    val shortcuts = loaded?.takeIf { it.target == target }?.list
    val ready = target != null && (app == null || shortcuts != null)

    // Zamykane menu pokazuje to samo co przed chwilą, choć ikony może już nie być na pulpicie.
    val kept = remember { arrayOfNulls<HoldMenuContent>(1) }
    val current = HoldMenuContent(target, state, appsByPackage, shortcuts.orEmpty(), liveDataMap)
    if (ready) kept[0] = current
    // Nakładka jest tu zawsze, także przed pierwszym menu, bo złożona dopiero z nim pominęłaby animację.
    val content = kept[0] ?: current

    StartScreenHapticOverlay(
        hapticTarget = target.takeIf { ready },
        cachedHapticTarget = content.target,
        state = content.state,
        appsByPackage = content.apps,
        activeShortcuts = content.shortcuts,
        liveDataMap = content.liveData,
        onDismiss = { hapticTarget = null },
        onLaunchTrackedApp = { launchTrackedApp(it) },
        onLaunchShortcutWithLock = { pkg, sc -> launchShortcutWithLock(pkg, sc) },
        onEnterEditMode = { isEditMode = true },
        onOpenSettings = { showSettings = true },
        onOpenAppDetails = { openAppDetails(it) },
        onCustomizeApp = { customizingAppPkg = it },
        onToggleAppLock = { handleToggleAppLock(it) },
        onToggleHideAndLock = { handleToggleHideAndLock(it) },
        onToggleHideOnly = { handleToggleHideOnly(it) },
        onUninstallPackage = { uninstallPackage(it) },
        onOpenFolderEdit = { fid ->
            openFolderInEditMode = true
            openFolderId = fid
        },
        onEditWidgetItem = { wid -> editingItemId = wid },
        // Zamykane menu zna już tylko stary układ, więc drugie stuknięcie cofnęłoby pierwsze.
        onUpdateState = { if (content.state === state) updateState(it) },
        onCloseLibraryCategory = { expandedLibraryCategory = null },
        onMoveToLibraryCategory = { pkg ->
            expandedLibraryCategory = null
            libraryMovePackage = pkg
        },
        onEnterTodayEditMode = { isTodayEditMode = true },
        homePageCount = homePageCount,
        onOpenPageOverview = { showPageOverview = true }
    )
}

/** Karta wyszukiwarki. W ciszy powstaje poza ekranem, żeby pierwsze otwarcie nie zacięło ruchu. */
@Composable
internal fun StartStage.SearchWindow(smartSuggestions: List<Pair<AppInfo, SuggestionReason>>) {
    // Jeden postęp dla gestu, stuknięcia i zamykania: karta zjeżdża z góry razem z palcem.
    val searchOnScreen = showSearch || searchPull.inTree
    if (searchOnScreen || searchPrepared) {
        val systemKeyboard = LocalSoftwareKeyboardController.current
        val searchKeyboard = remember(systemKeyboard, searchPull) {
            object : SoftwareKeyboardController {
                override fun show() {
                    if (!searchPull.holdsKeyboard) systemKeyboard?.show()
                }

                override fun hide() {
                    // Zsuwaną palcem klawiaturę chowa ruch karty.
                    if (!searchPull.holdsKeyboard) systemKeyboard?.hide()
                }
            }
        }
        CompositionLocalProvider(LocalSoftwareKeyboardController provides searchKeyboard) {
        SwipeDownToDismissContainer(
            isVisible = showSearch,
            small = true,
            onDismiss = {
                searchPull.fadeOnClose()
                showSearch = false
            },
            scrimAlpha = { searchPull.progress },
            onPulled = searchPull::pulledDown,
            onScreen = { showSearch || searchPull.inTree }
        ) {
            val searchApps = remember(apps, state.hiddenLockedPackages) {
                if (state.hiddenLockedPackages.isEmpty()) apps
                else apps.filterNot { it.packageName in state.hiddenLockedPackages }
            }
            SearchDialog(
                takesFocus = showSearch || searchPull.focusWhilePulling,
                onFocused = searchPull::onFieldFocused,
                keyboardMoves = { searchPull.holdsKeyboard },
                keptSpace = { searchPull.keptSpace },
                isOpen = showSearch,
                onScreen = searchOnScreen,
                cardModifier = searchFlow.cardModifier,
                apps = searchApps,
                usageCounts = state.usageCounts,
                settings = settings,
                hasContactsAccess = hasContactsAccess,
                onRequestContactsAccess = {
                    launchers.contacts.launch(Manifest.permission.READ_CONTACTS)
                },
                onOpenSettings = { showSettings = true },
                onExecuteSystemCommand = { cmd -> handleSearchSystemCommand(cmd) },
                onDismiss = { showSearch = false },
                onLaunchApp = { launchTrackedApp(it) },
                smartSuggestions = smartSuggestions
            )
        }
        }
    }
}

@Composable
internal fun StartStage.FolderWindow() {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    var cachedOpenFolder by remember { mutableStateOf<HomeItem?>(null) }
    LaunchedEffect(activeOpenFolder) {
        if (activeOpenFolder != null) cachedOpenFolder = activeOpenFolder
    }
    AnimatedVisibility(
        visible = activeOpenFolder != null,
        enter = fadeIn(tween(180)) +
            scaleIn(
                initialScale = 0.84f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            ),
        exit = modalExit
    ) {
        val displayFolder = activeOpenFolder ?: cachedOpenFolder
        if (displayFolder != null) {
            val dockFolderId = displayFolder.id.dockFolderIdOrNull()
            val availableForFolder = remember(
                state.items, state.hiddenLockedPackages, state.hiddenAppPackages,
                displayFolder.folderPackages, apps, dockFolderId, appsByPackage
            ) {
                if (dockFolderId != null) {
                    apps.filter {
                        it.packageName !in displayFolder.folderPackages &&
                            it.packageName !in state.hiddenLockedPackages &&
                                it.packageName !in state.hiddenAppPackages
                    }.sortedBy { it.label.lowercase() }
                } else {
                    state.items
                        .filter { it.isApp && it.packageName != null && it.packageName !in displayFolder.folderPackages }
                        .mapNotNull { appsByPackage[it.packageName] }
                        .sortedBy { it.label.lowercase() }
                }
            }
            SwipeDownToDismissContainer(
                isVisible = activeOpenFolder != null,
                small = true,
                onDismiss = {
                    openFolderId = null
                    openFolderInEditMode = false
                },
                blurBehindDp = menuBlur()
            ) {
            FolderOverlayDialog(
                folder = displayFolder,
                appsByPackage = appsByPackage,
                availableAppsToAdd = availableForFolder,
                settings = settings,
                liveDataMap = liveDataMap,
                initialEditMode = openFolderInEditMode,
                onDismiss = {
                    openFolderId = null
                    openFolderInEditMode = false
                },
                onLaunchApp = { launchTrackedApp(it) },
                onRenameFolder = { newName ->
                    val updated = if (dockFolderId != null) {
                        TileGridEngine.renameDockFolder(state, dockFolderId, newName)
                    } else {
                        TileGridEngine.renameFolder(state, displayFolder.id, newName)
                    }
                    updateState(updated)
                },
                onRemoveAppFromFolder = { pkg ->
                    if (dockFolderId != null) {
                        val updated = TileGridEngine.removeAppFromDockFolder(state, dockFolderId, pkg, appsByPackage)
                        updateState(updated)
                        if (dockFolderId !in updated.dockFolders) {
                            openFolderId = null
                            openFolderInEditMode = false
                        }
                    } else {
                        val updated = TileGridEngine.removeAppFromFolder(state, displayFolder.id, pkg, appsByPackage)
                        updateState(updated)
                        if (updated.items.none { it.id == displayFolder.id && it.isFolder }) {
                            openFolderId = null
                            openFolderInEditMode = false
                        }
                    }
                },
                onAddAppToFolder = { pkg ->
                    val updated = if (dockFolderId != null) {
                        TileGridEngine.addAppToDockFolder(state, dockFolderId, pkg, appsByPackage)
                    } else {
                        TileGridEngine.addAppPackageToFolder(state, pkg, displayFolder.id)
                    }
                    updateState(updated)
                },
                onToggleCoverFolder = {
                    if (dockFolderId != null) {
                        val updated = TileGridEngine.toggleDockCoverFolder(state, dockFolderId)
                        updateState(updated)
                        val nowCover = updated.dockFolders[dockFolderId]?.isCoverFolder == true
                        LiquidToast.show(
                            context,
                            if (nowCover) str(R.string.cover_folder_in_the_dock_on) else str(R.string.cover_folder_mode_off),
                            Toast.LENGTH_SHORT
                        )
                    } else {
                        val updated = TileGridEngine.toggleCoverFolder(state, displayFolder.id)
                        updateState(updated)
                        val nowCover = updated.items.find { it.id == displayFolder.id }?.isCoverFolder == true
                        LiquidToast.show(
                            context,
                            if (nowCover) str(R.string.cover_folder_mode_on_tap_first) else str(R.string.cover_folder_mode_off),
                            Toast.LENGTH_SHORT
                        )
                    }
                }
            )
            }
        }
    }
}

@Composable
internal fun StartStage.LibraryCategoryWindow() {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    var cachedLibraryCategory by remember { mutableStateOf<AppLibraryCategory?>(null) }
    LaunchedEffect(expandedLibraryCategory) {
        if (expandedLibraryCategory != null) cachedLibraryCategory = expandedLibraryCategory
    }
    AnimatedVisibility(
        visible = expandedLibraryCategory != null,
        enter = fadeIn(tween(180)) +
            scaleIn(
                initialScale = 0.86f,
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
            ),
        exit = modalExit
    ) {
        val displayCategory = expandedLibraryCategory ?: cachedLibraryCategory
        if (displayCategory != null) {
            SwipeDownToDismissContainer(
                isVisible = expandedLibraryCategory != null,
                small = true,
                onDismiss = { expandedLibraryCategory = null },
                blurBehindDp = menuBlur()
            ) {
                AppLibraryCategoryOverlay(
                    category = displayCategory,
                    settings = settings,
                    liveDataMap = liveDataMap,
                    onDismiss = { expandedLibraryCategory = null },
                    onReorderApps = if (displayCategory.canReorderApps) {
                        { order ->
                            updateState(state.copy(libraryAppOrder = state.libraryAppOrder + (displayCategory.id to order)))
                        }
                    } else {
                        null
                    },
                    onLaunchApp = { launchTrackedApp(it) },
                    onAppLongPress = { pkg, anchor ->
                        hapticTarget = HapticMenuTarget.LibraryTarget(pkg, anchor)
                    }
                )
            }
        }
    }
}

@Composable
internal fun StartStage.HiddenVaultWindow() {
    val liveDataMap by NotificationHub.notifications.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = showHiddenVault,
        enter = modalEnter,
        exit = modalExit
    ) {
        val hiddenAppsList = remember(apps, state.hiddenLockedPackages) {
            apps.filter { it.packageName in state.hiddenLockedPackages }
                .sortedBy { it.label.lowercase() }
        }
        val hiddenCategory = remember(hiddenAppsList) {
            AppLibraryCategory(
                id = "cat_hidden_vault_overlay",
                title = str(R.string.locked),
                apps = hiddenAppsList
            )
        }
        SwipeDownToDismissContainer(
            isVisible = showHiddenVault,
            small = true,
            onDismiss = { showHiddenVault = false },
            blurBehindDp = menuBlur()
        ) {
            AppLibraryCategoryOverlay(
                category = hiddenCategory,
                settings = settings,
                liveDataMap = liveDataMap,
                onDismiss = { showHiddenVault = false },
                onLaunchApp = { pkg ->
                    showHiddenVault = false
                    launchTrackedApp(pkg, bypassLock = true)
                },
                onAppLongPress = { pkg, anchor ->
                    hapticTarget = HapticMenuTarget.LibraryTarget(pkg, anchor)
                },
                isHiddenVault = true
            )
        }
    }
}

@Composable
internal fun StartStage.WhatsNewWindow() {
    var cachedWhatsNewChangelog by remember { mutableStateOf<ReleaseChangelog?>(null) }
    LaunchedEffect(whatsNewChangelog) {
        if (whatsNewChangelog != null) cachedWhatsNewChangelog = whatsNewChangelog
    }
    AnimatedVisibility(
        visible = whatsNewChangelog != null,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        val activeChangelog = whatsNewChangelog ?: cachedWhatsNewChangelog
        if (activeChangelog != null) {
            SwipeDownToDismissContainer(
                isVisible = whatsNewChangelog != null,
                onDismiss = { whatsNewChangelog = null }
            ) {
                WhatsNewOverlay(activeChangelog, settings, onDismiss = { whatsNewChangelog = null })
            }
        }
    }
}

@Composable
internal fun StartStage.UpdateWindow() {
    LaunchedEffect(showUpdate) { if (!showUpdate) OtaHub.onUpdateWindowClosed() }
    AnimatedVisibility(visible = showUpdate, enter = sheetEnter, exit = sheetExit) {
        val ota by OtaHub.state.collectAsStateWithLifecycle()
        val offersNotifications = remember { !OtaHub.wasNotifyOffered(context) }
        LaunchedEffect(Unit) { if (!hasPostNotificationsAccess) OtaHub.markNotifyOffered(context) }
        SwipeDownToDismissContainer(isVisible = showUpdate, onDismiss = { showUpdate = false }) {
            UpdateOverlay(
                ota = ota,
                settings = settings,
                onAskForNotifications = { askForNotifications() }.takeIf { offersNotifications && !hasPostNotificationsAccess },
                onRun = { OtaHub.runAvailableUpdate(context) },
                onCancelDownload = { OtaHub.cancelActiveOperation(context) },
                onOpenPage = { SystemActions.openPage(context, OtaHub.releasePage(ota.availableRelease)) },
                onDismiss = { showUpdate = false }
            )
        }
    }
}

/** Okno rozmywa się, gdy coś nad nim leży, zwykle menu po przytrzymaniu. Inaczej jego napisy prześwitują przez szkło. */
@Composable
internal fun StartStage.menuBlur(covered: Boolean = hapticTarget != null): Dp {
    val blurBehindOverlays = LocalGlassPalette.current.blursBehindWindows
    val stackedOverlayBlurDp by animateDpAsState(
        targetValue = if (covered && blurBehindOverlays) 14.dp else 0.dp,
        animationSpec = tween(durationMillis = 180),
        label = "stackedOverlayBlur"
    )
    return stackedOverlayBlurDp
}
