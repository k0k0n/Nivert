package app.nivert.launcher

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Banery, menu haptyczne oraz nakładki kopii zapasowej i profili (wydzielone ze StartScreen.kt).

@Composable
internal fun StartScreenTopBanners(
    isEditMode: Boolean,
    activeCrash: String?,
    settings: LauncherSettings,
    onCopyCrash: (String) -> Unit,
    onDismissCrash: () -> Unit,
    onRunUpdate: () -> Unit
) {
    val glassPalette = LocalGlassPalette.current
    val otaState by OtaHub.state.collectAsStateWithLifecycle()
    var otaBannerDismissed by remember { mutableStateOf(false) }
    var lastOtaBannerKey by remember { mutableStateOf("") }
    LaunchedEffect(otaState.availableRelease?.tagName, otaState.status) {
        val tag = otaState.availableRelease?.tagName.orEmpty()
        if (tag.isNotEmpty() && (otaState.status == OtaStatus.UPDATE_AVAILABLE || otaState.status == OtaStatus.READY_TO_INSTALL)) {
            val key = "${tag}_${otaState.status.name}"
            if (key != lastOtaBannerKey) {
                lastOtaBannerKey = key
                otaBannerDismissed = false
            }
        }
    }

    if (!isEditMode && !activeCrash.isNullOrBlank()) {
        val summaryLine = remember(activeCrash) {
            activeCrash.lineSequence()
                .drop(1)
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                ?: activeCrash.take(120)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF33141B).copy(alpha = 0.88f))
                .border(1.1.dp, LiquidColors.Danger.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "⚠ Wykryto błąd w poprzednim uruchomieniu",
                    color = Color(0xFFFFB2BA),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summaryLine,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.22f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.50f), RoundedCornerShape(50))
                    .clickable { onCopyCrash(activeCrash) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Kopiuj log",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            LiquidIcon(
                kind = LiquidIconKind.CLOSE,
                size = 15.dp,
                tint = Color.White.copy(alpha = 0.78f),
                strokeWidthDp = 2.dp,
                modifier = Modifier
                    .clickable { onDismissCrash() }
                    .padding(start = 2.dp)
            )
        }
    }

    val showOtaBanner = !isEditMode && !otaBannerDismissed && (
        otaState.status == OtaStatus.UPDATE_AVAILABLE ||
            otaState.status == OtaStatus.DOWNLOADING ||
            otaState.status == OtaStatus.READY_TO_INSTALL
        )
    if (showOtaBanner) {
        val bannerFill = rememberGlassFillBrush(settings, glassPalette)
        val bannerBackdrop = rememberWidgetBackdropColor(settings, glassPalette, onCopy = false)
        val bannerRim = remember(settings.prismGlassEnabled, glassPalette) { glassPalette.prismaticRimBrush(settings.prismGlassEnabled) }
        val relVer = otaState.availableRelease?.versionName.orEmpty()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(bannerBackdrop)
                .background(bannerFill)
                .lightGlassEdge(RoundedCornerShape(20.dp))
                .border(1.1.dp, bannerRim, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = when (otaState.status) {
                    OtaStatus.DOWNLOADING -> "Pobieranie v$relVer (${(otaState.downloadProgress * 100).toInt()}%)"
                    else -> "Aktualizacja v$relVer jest gotowa"
                },
                color = LiquidColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = otaState.status != OtaStatus.DOWNLOADING) { onRunUpdate() }
            )
            if (otaState.status != OtaStatus.DOWNLOADING) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.24f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable { onRunUpdate() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (otaState.status == OtaStatus.READY_TO_INSTALL) "Instaluj" else "Aktualizuj",
                        color = LiquidColors.Ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                LiquidIcon(
                    kind = LiquidIconKind.CLOSE,
                    size = 15.dp,
                    tint = LiquidColors.ink(alpha = 0.72f),
                    strokeWidthDp = 2.dp,
                    modifier = Modifier
                        .clickable { otaBannerDismissed = true }
                        .padding(start = 2.dp)
                )
            }
        }
    }
}

@Composable
internal fun StartScreenHapticOverlay(
    hapticTarget: HapticMenuTarget?,
    cachedHapticTarget: HapticMenuTarget?,
    state: LauncherState,
    appsByPackage: Map<String, AppInfo>,
    activeShortcuts: List<AppShortcutItem>,
    liveDataMap: Map<String, LiveTileData>,
    onDismiss: () -> Unit,
    onLaunchTrackedApp: (String) -> Unit,
    onLaunchShortcutWithLock: (String, AppShortcutItem) -> Unit,
    onEnterEditMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppDetails: (String) -> Unit,
    onCustomizeApp: (String) -> Unit,
    onToggleAppLock: (String) -> Unit,
    onToggleHideAndLock: (String) -> Unit,
    onToggleHideOnly: (String) -> Unit = {},
    onUninstallPackage: (String) -> Unit,
    onOpenFolderEdit: (String) -> Unit,
    onEditWidgetItem: (String) -> Unit,
    onUpdateState: (LauncherState) -> Unit,
    onCloseLibraryCategory: () -> Unit,
    onMoveToLibraryCategory: (String) -> Unit = {},
    onEnterTodayEditMode: () -> Unit = {},
    homePageCount: Int = 1,
    onOpenPageOverview: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = state.settings
    // Płynne szkło: menu wypływa z ikony i do niej wraca. Paleta i Klasyczny otwierają je jak dotąd.
    val flows = !ActiveTheme.isFlat
    AnimatedVisibility(
        visible = hapticTarget != null,
        enter = if (flows) fadeIn(tween(90)) else modalEnter,
        exit = if (flows) fadeOut(tween(90, delayMillis = MENU_BACK_MS - 90)) else modalExit
    ) {
        val flow = if (!flows) null else transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) spring(dampingRatio = 0.8f, stiffness = 330f)
                else tween(MENU_BACK_MS, easing = FastOutSlowInEasing)
            },
            label = "menuFlow"
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        CompositionLocalProvider(LocalMenuFlow provides flow) { SwipeDownToDismissContainer(
            isVisible = hapticTarget != null,
            small = true,
            returnsToStart = flows,
            scrimAlpha = { flow?.value?.coerceIn(0f, 1f) ?: 1f },
            onDismiss = onDismiss
        ) {
            when (val target = hapticTarget ?: cachedHapticTarget) {
                is HapticMenuTarget.DockTarget -> {
                    val pkg = target.packageName
                    val app = appsByPackage[pkg]
                    val isLocked = pkg in state.lockedPackages
                    HapticTouchMenuDialog(
                        config = HapticMenuConfig(
                            title = app?.label ?: pkg.substringAfterLast('.'),
                            subtitle = if (isLocked) {
                                "${app?.category?.ifBlank { "Dock" } ?: "Dock"} • Biometria"
                            } else {
                                app?.category?.let { "$it • Dock" } ?: "Dock"
                            },
                            app = app,
                            shortcuts = activeShortcuts,
                            notificationPreviews = liveDataMap[pkg]?.recentMessages ?: emptyList(),
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = "Zamień w folder w Docku",
                            onDockToggleLabel = "Wyjmij z Docka na pulpit",
                            onLockToggleLabel = if (isLocked) "Wyłącz biometrię" else "Wymagaj biometrii",
                            onHideToggleLabel = "Zablokuj",
                            onHideOnlyLabel = "Ukryj",
                            onRemoveFromHomeLabel = "Usuń z ekranu głównego",
                            onDangerLabel = "Odinstaluj aplikację"
                        ),
                        actions = HapticMenuActions(
                            onDismiss = onDismiss,
                            onLaunchShortcut = { sc -> onLaunchShortcutWithLock(pkg, sc) },
                            onOpenFromNotification = { onLaunchTrackedApp(pkg) },
                            onEnterEditMode = onEnterEditMode,
                            onOpenSettings = onOpenSettings,
                            onOpenDetails = { onOpenAppDetails(pkg) },
                            onCustomizeApp = { onCustomizeApp(pkg) },
                            onPrimaryAction = {
                                val (updated, newFid) = TileGridEngine.convertDockAppToFolder(state, pkg, appsByPackage)
                                onUpdateState(updated)
                                if (newFid != null) {
                                    onOpenFolderEdit("$DOCK_FOLDER_PREFIX$newFid")
                                    LiquidToast.show(context, "Utworzono Cover Folder w Docku — dodaj aplikacje", Toast.LENGTH_SHORT)
                                }
                            },
                            onDockToggle = {
                                onUpdateState(TileGridEngine.removeAppFromDock(state, pkg, appsByPackage))
                            },
                            onLockToggle = { onToggleAppLock(pkg) },
                            onHideToggle = { onToggleHideAndLock(pkg) },
                            onHideOnly = { onToggleHideOnly(pkg) },
                            onRemoveFromHome = {
                                onUpdateState(TileGridEngine.removeAppFromHome(state, pkg, appsByPackage))
                                LiquidToast.show(context, "Przeniesiono do Biblioteki aplikacji", Toast.LENGTH_SHORT)
                            },
                            onDangerAction = { onUninstallPackage(pkg) }
                        )
                    )
                }

                is HapticMenuTarget.DockFolderTarget -> {
                    val df = state.dockFolders[target.folderId]
                    if (df != null) {
                        val folderApps = df.packages.mapNotNull { appsByPackage[it] }
                        HapticTouchMenuDialog(
                            config = HapticMenuConfig(
                                title = df.label.ifBlank { "Folder w Docku" },
                                subtitle = if (df.isCoverFolder) {
                                    "Cover Folder w Docku • ${folderApps.size} aplikacji"
                                } else {
                                    "Folder w Docku • ${folderApps.size} aplikacji"
                                },
                                folderApps = folderApps,
                                settings = settings,
                                anchorBounds = target.anchorBounds,
                                onPrimaryActionLabel = if (df.isCoverFolder) "Wyłącz Cover Folder" else "Włącz Cover Folder",
                                onDangerLabel = "Rozwiąż folder"
                            ),
                            actions = HapticMenuActions(
                                onDismiss = onDismiss,
                                onEnterEditMode = onEnterEditMode,
                                onOpenSettings = onOpenSettings,
                                onEditItemOptions = { onOpenFolderEdit("$DOCK_FOLDER_PREFIX${df.id}") },
                                onPrimaryAction = {
                                    val updated = TileGridEngine.toggleDockCoverFolder(state, df.id)
                                    onUpdateState(updated)
                                    val nowCover = updated.dockFolders[df.id]?.isCoverFolder == true
                                    LiquidToast.show(
                                        context,
                                        if (nowCover) "Cover Folder: klik = 1. apka, ↑ = folder" else "Zwykły folder w Docku",
                                        Toast.LENGTH_SHORT
                                    )
                                },
                                onDangerAction = {
                                    onUpdateState(TileGridEngine.dissolveDockFolder(state, df.id, appsByPackage))
                                    LiquidToast.show(context, "Rozwiązano folder w Docku", Toast.LENGTH_SHORT)
                                }
                            )
                        )
                    }
                }

                is HapticMenuTarget.HomeTarget -> {
                    val item = state.items.find { it.id == target.itemId }
                    if (item != null) {
                        when {
                            item.isApp && item.packageName != null -> {
                                val pkg = item.packageName
                                val app = appsByPackage[pkg]
                                val isLocked = pkg in state.lockedPackages
                                HapticTouchMenuDialog(
                                    config = HapticMenuConfig(
                                        title = app?.label ?: item.label,
                                        subtitle = if (isLocked) {
                                            "${app?.category?.ifBlank { "Aplikacja" } ?: "Aplikacja"} • Biometria"
                                        } else {
                                            app?.category ?: ""
                                        },
                                        app = app,
                                        shortcuts = activeShortcuts,
                                        notificationPreviews = liveDataMap[pkg]?.recentMessages ?: emptyList(),
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onDockToggleLabel = "Przypnij do Docka",
                                        onLockToggleLabel = if (isLocked) "Wyłącz biometrię" else "Wymagaj biometrii",
                                        onHideToggleLabel = "Zablokuj",
                                        onHideOnlyLabel = "Ukryj",
                                        onRemoveFromHomeLabel = "Usuń z ekranu głównego",
                                        onDangerLabel = "Odinstaluj aplikację"
                                    ),
                                    actions = HapticMenuActions(
                                        onDismiss = onDismiss,
                                        onLaunchShortcut = { sc -> onLaunchShortcutWithLock(pkg, sc) },
                                        onOpenFromNotification = { onLaunchTrackedApp(pkg) },
                                        onEnterEditMode = onEnterEditMode,
                                        onOpenSettings = onOpenSettings,
                                        onOpenDetails = { onOpenAppDetails(pkg) },
                                        onCustomizeApp = { onCustomizeApp(pkg) },
                                        onDockToggle = {
                                            onUpdateState(TileGridEngine.pinAppToDock(state, pkg, appsByPackage))
                                            LiquidToast.show(context, "Przypięto do Docka", Toast.LENGTH_SHORT)
                                        },
                                        onLockToggle = { onToggleAppLock(pkg) },
                                        onHideToggle = { onToggleHideAndLock(pkg) },
                                        onHideOnly = { onToggleHideOnly(pkg) },
                                        onRemoveFromHome = {
                                            onUpdateState(TileGridEngine.removeAppFromHome(state, pkg, appsByPackage))
                                            LiquidToast.show(context, "Przeniesiono do Biblioteki aplikacji", Toast.LENGTH_SHORT)
                                        },
                                        onDangerAction = { onUninstallPackage(pkg) }
                                    )
                                )
                            }

                            item.isFolder -> {
                                val folderApps = item.folderPackages.mapNotNull { appsByPackage[it] }
                                HapticTouchMenuDialog(
                                    config = HapticMenuConfig(
                                        title = item.label.ifBlank { "Folder" },
                                        subtitle = if (item.isCoverFolder) {
                                            "Cover Folder • ${folderApps.size} aplikacji"
                                        } else {
                                            "Folder • ${folderApps.size} aplikacji"
                                        },
                                        folderApps = folderApps,
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onPrimaryActionLabel = if (item.isCoverFolder) "Wyłącz Cover Folder" else "Włącz Cover Folder",
                                        onDangerLabel = "Rozwiąż folder"
                                    ),
                                    actions = HapticMenuActions(
                                        onDismiss = onDismiss,
                                        onEnterEditMode = onEnterEditMode,
                                        onOpenSettings = onOpenSettings,
                                        onEditItemOptions = { onOpenFolderEdit(item.id) },
                                        onPrimaryAction = {
                                            val updated = TileGridEngine.toggleCoverFolder(state, item.id)
                                            onUpdateState(updated)
                                            val nowCover = updated.items.find { it.id == item.id }?.isCoverFolder == true
                                            LiquidToast.show(
                                                context,
                                                if (nowCover) "Cover Folder: klik = 1. apka, ↑ = folder" else "Przywrócono zwykły folder",
                                                Toast.LENGTH_SHORT
                                            )
                                        },
                                        onDangerAction = {
                                            onUpdateState(TileGridEngine.dissolveFolder(state, item.id, appsByPackage))
                                        }
                                    )
                                )
                            }

                            item.isWidget -> {
                                val stackCount = item.effectiveWidgets.size
                                HapticTouchMenuDialog(
                                    config = HapticMenuConfig(
                                        title = when {
                                            item.isNativeWidget -> item.label.ifBlank { "Widżet z aplikacji" }
                                            stackCount > 1 -> "Stos widżetów"
                                            else -> item.primaryWidget?.title ?: "Widżet"
                                        },
                                        subtitle = when {
                                            item.isNativeWidget -> "Widżet aplikacji • ${item.colSpan}×${item.rowSpan}"
                                            stackCount > 1 -> "$stackCount widżety • przewijaj w karuzeli 3D"
                                            else -> item.primaryWidget?.subtitle ?: ""
                                        },
                                        isWidget = true,
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onPrimaryActionLabel = if (item.isBuiltInWidget) {
                                            if (item.isFrameless) "Pokaż szklaną ramkę" else "Tryb bezramkowy (Floating)"
                                        } else null,
                                        onResizeLabel = "Zmień rozmiar (${item.colSpan}×${item.rowSpan})",
                                        onDangerLabel = if (stackCount > 1) "Usuń cały stos" else "Usuń widżet"
                                    ),
                                    actions = HapticMenuActions(
                                        onDismiss = onDismiss,
                                        onEnterEditMode = onEnterEditMode,
                                        onOpenSettings = onOpenSettings,
                                        onEditItemOptions = { onEditWidgetItem(item.id) },
                                        onPrimaryAction = if (item.isBuiltInWidget) {
                                            {
                                                val updated = TileGridEngine.toggleWidgetFrameless(state, item.id)
                                                onUpdateState(updated)
                                            }
                                        } else null,
                                        onResize = {
                                            onUpdateState(TileGridEngine.cycleWidgetSizeOnHome(state, item.id))
                                        },
                                        onDangerAction = {
                                            item.appWidgetId?.let { awId ->
                                                NativeWidgetHostManager.deleteWidgetId(context, awId)
                                            }
                                            onUpdateState(state.copy(items = state.items.filterNot { it.id == item.id }))
                                        }
                                    )
                                )
                            }
                        }
                    }
                }

                is HapticMenuTarget.TodayTarget -> {
                    // Ten sam model co na pulpicie: przytrzymanie widżetu na stronie Dziś = menu.
                    val entry = state.todayWidgets.find { it.id == target.entryId }
                    if (entry != null) {
                        HapticTouchMenuDialog(
                            config = HapticMenuConfig(
                                title = entry.displayTitle,
                                subtitle = if (entry.isNativeAppWidget) entry.displaySubtitle else "Widżet • Widok Dzisiaj",
                                isWidget = true,
                                settings = settings,
                                anchorBounds = target.anchorBounds,
                                editModeLabel = "Edytuj stronę Dziś",
                                onResizeLabel = if (entry.canCycleSize()) {
                                    "Zmień rozmiar (${entry.colSpan}×${entry.rowSpan})"
                                } else {
                                    null
                                },
                                onDangerLabel = "Usuń widżet"
                            ),
                            actions = HapticMenuActions(
                                onDismiss = onDismiss,
                                onEnterEditMode = onEnterTodayEditMode,
                                onOpenSettings = onOpenSettings,
                                onResize = if (entry.canCycleSize()) {
                                    {
                                        val resized = entry.cycledSize()
                                        onUpdateState(
                                            state.copy(todayWidgets = state.todayWidgets.map { if (it.id == entry.id) resized else it })
                                        )
                                    }
                                } else {
                                    null
                                },
                                onDangerAction = {
                                    entry.appWidgetId?.let { awId ->
                                        NativeWidgetHostManager.deleteWidgetId(context, awId)
                                    }
                                    onUpdateState(state.copy(todayWidgets = state.todayWidgets.filterNot { it.id == entry.id }))
                                }
                            )
                        )
                    }
                }

                is HapticMenuTarget.ScreenTarget -> {
                    HapticTouchMenuDialog(
                        config = HapticMenuConfig(
                            title = "Ekran główny",
                            subtitle = "Strona ${target.homePage.coerceIn(1, homePageCount)} z $homePageCount",
                            isWidget = true,
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = "Przegląd stron",
                            primaryActionIcon = LiquidIconKind.LAYERS
                        ),
                        actions = HapticMenuActions(
                            onDismiss = onDismiss,
                            onPrimaryAction = onOpenPageOverview,
                            onEnterEditMode = onEnterEditMode,
                            onOpenSettings = onOpenSettings
                        )
                    )
                }

                is HapticMenuTarget.LibraryTarget -> {
                    val pkg = target.packageName
                    val app = appsByPackage[pkg]
                    val isHiddenLocked = pkg in state.hiddenLockedPackages
                    val isLocked = pkg in state.lockedPackages
                    val isPlainHidden = pkg in state.hiddenAppPackages
                    val alreadyOnHome = !isHiddenLocked && TileGridEngine.isAppVisibleOnHome(state, pkg)
                    HapticTouchMenuDialog(
                        config = HapticMenuConfig(
                            title = app?.label ?: pkg.substringAfterLast('.'),
                            subtitle = when {
                                isHiddenLocked -> "Folder Zablokowane"
                                isPlainHidden -> "Ukryta • widoczna w karcie Ukryte i w wyszukiwarce"
                                isLocked -> "${app?.category ?: "Biblioteka"} • Biometria"
                                else -> app?.category?.let { "$it • Biblioteka" } ?: "Biblioteka aplikacji"
                            },
                            app = app,
                            shortcuts = if (isHiddenLocked) emptyList() else activeShortcuts,
                            notificationPreviews = if (isHiddenLocked) emptyList() else (liveDataMap[pkg]?.recentMessages ?: emptyList()),
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = if (!isHiddenLocked && !isPlainHidden && !alreadyOnHome && app != null) "Dodaj do ekranu głównego" else null,
                            onDockToggleLabel = if (!isHiddenLocked && pkg !in state.dockPackages) "Przypnij do Docka" else null,
                            onLockToggleLabel = if (!isHiddenLocked) {
                                if (isLocked) "Wyłącz biometrię" else "Wymagaj biometrii"
                            } else {
                                null
                            },
                            onHideToggleLabel = if (isHiddenLocked) "Odblokuj" else "Zablokuj",
                            onHideOnlyLabel = when {
                                isHiddenLocked -> null
                                isPlainHidden -> "Pokaż w Bibliotece"
                                else -> "Ukryj"
                            },
                            hideOnlyIcon = if (isPlainHidden) LiquidIconKind.EYE_OPEN else LiquidIconKind.EYE_OFF,
                            onMoveToCategoryLabel = if (!isHiddenLocked) "Przenieś do kategorii" else null,
                            onRemoveFromHomeLabel = if (alreadyOnHome) "Usuń z ekranu głównego" else null,
                            onDangerLabel = "Odinstaluj aplikację"
                        ),
                        actions = HapticMenuActions(
                            onDismiss = onDismiss,
                            onLaunchShortcut = { sc -> onLaunchShortcutWithLock(pkg, sc) },
                            onOpenFromNotification = { onLaunchTrackedApp(pkg) },
                            onOpenSettings = onOpenSettings,
                            onOpenDetails = { onOpenAppDetails(pkg) },
                            onCustomizeApp = { onCustomizeApp(pkg) },
                            onMoveToCategory = if (!isHiddenLocked) {
                                { onMoveToLibraryCategory(pkg) }
                            } else {
                                null
                            },
                            onHideOnly = if (!isHiddenLocked) {
                                { onToggleHideOnly(pkg) }
                            } else {
                                null
                            },
                            onPrimaryAction = if (!isHiddenLocked && !isPlainHidden && !alreadyOnHome && app != null) {
                                {
                                    val updated = TileGridEngine.addAppToHomeFromLibrary(state, app, preferredPage = 0)
                                    onUpdateState(updated)
                                    onCloseLibraryCategory()
                                    LiquidToast.show(context, "Dodano na ekran główny", Toast.LENGTH_SHORT)
                                }
                            } else {
                                null
                            },
                            onDockToggle = if (!isHiddenLocked && pkg !in state.dockPackages) {
                                {
                                    onUpdateState(TileGridEngine.pinAppToDock(state, pkg, appsByPackage))
                                    LiquidToast.show(context, "Przypięto do Docka", Toast.LENGTH_SHORT)
                                }
                            } else {
                                null
                            },
                            onLockToggle = if (!isHiddenLocked) {
                                { onToggleAppLock(pkg) }
                            } else {
                                null
                            },
                            onHideToggle = { onToggleHideAndLock(pkg) },
                            onRemoveFromHome = if (alreadyOnHome) {
                                {
                                    onUpdateState(TileGridEngine.removeAppFromHome(state, pkg, appsByPackage))
                                    LiquidToast.show(context, "Usunięto z ekranu głównego", Toast.LENGTH_SHORT)
                                }
                            } else {
                                null
                            },
                            onDangerAction = { onUninstallPackage(pkg) }
                        )
                    )
                }

                null -> Unit
            }
        } }
    }
}

@Composable
internal fun StartScreenBackupAndProfileOverlays(
    editingProfile: FocusProfile?,
    totalPageCount: Int,
    allPresets: List<AppearancePreset>,
    showExportBackupDialog: Boolean,
    showImportPasswordDialog: Boolean,
    importPasswordError: String?,
    settings: LauncherSettings,
    onDismissProfileEditor: () -> Unit,
    onSaveProfile: (FocusProfile) -> Unit,
    onDismissExportDialog: () -> Unit,
    onConfirmExportPassword: (String) -> Unit,
    onDismissImportPassword: () -> Unit,
    onConfirmImportPassword: (String) -> Unit
) {
    var cachedProfile by remember { mutableStateOf<FocusProfile?>(null) }
    LaunchedEffect(editingProfile) {
        if (editingProfile != null) cachedProfile = editingProfile
    }

    AnimatedVisibility(
        visible = editingProfile != null,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        val displayProfile = editingProfile ?: cachedProfile
        if (displayProfile != null) {
            SwipeDownToDismissContainer(
                isVisible = editingProfile != null,
                onDismiss = onDismissProfileEditor
            ) {
                FocusProfileEditorDialog(
                    profile = displayProfile,
                    totalPageCount = totalPageCount,
                    allPresets = allPresets,
                    settings = settings,
                    onDismiss = onDismissProfileEditor,
                    onSave = onSaveProfile
                )
            }
        }
    }

    AnimatedVisibility(
        visible = showExportBackupDialog,
        enter = modalGrow,
        exit = modalExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showExportBackupDialog,
            small = true,
            onDismiss = onDismissExportDialog
        ) {
            BackupPasswordDialog(
                isExport = true,
                settings = settings,
                onDismiss = onDismissExportDialog,
                onConfirm = onConfirmExportPassword
            )
        }
    }

    AnimatedVisibility(
        visible = showImportPasswordDialog,
        enter = modalGrow,
        exit = modalExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showImportPasswordDialog,
            small = true,
            onDismiss = onDismissImportPassword
        ) {
            BackupPasswordDialog(
                isExport = false,
                errorMessage = importPasswordError,
                settings = settings,
                onDismiss = onDismissImportPassword,
                onConfirm = onConfirmImportPassword
            )
        }
    }
}
