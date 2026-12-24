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
    onOpenUpdate: () -> Unit,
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
                    text = str(R.string.an_error_was_detected_in_the),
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
                    text = str(R.string.copy_log),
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
                    OtaStatus.DOWNLOADING -> str(R.string.downloading_v_2, relVer, (otaState.downloadProgress * 100).toInt())
                    else -> str(R.string.update_available_v, relVer)
                },
                color = LiquidColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenUpdate() }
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
                        text = if (otaState.status == OtaStatus.READY_TO_INSTALL) str(R.string.install) else str(R.string.update),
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
    onEditBlocks: (CreatorTarget) -> Unit,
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
                                str(R.string.biometrics, app?.category?.ifBlank { null }?.let(::categoryTitle) ?: "Dock")
                            } else {
                                app?.category?.let { "${categoryTitle(it)} • Dock" } ?: "Dock"
                            },
                            app = app,
                            shortcuts = activeShortcuts,
                            notificationPreviews = liveDataMap[pkg]?.recentMessages ?: emptyList(),
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = str(R.string.turn_into_a_dock_folder),
                            onDockToggleLabel = str(R.string.move_from_dock_to_home_screen),
                            onLockToggleLabel = if (isLocked) str(R.string.turn_off_biometrics) else str(R.string.require_biometrics_2),
                            onHideToggleLabel = str(R.string.lock_2),
                            onHideOnlyLabel = str(R.string.hide_2),
                            onRemoveFromHomeLabel = str(R.string.remove_from_home_screen),
                            onDangerLabel = str(R.string.uninstall_app)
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
                                    LiquidToast.show(context, str(R.string.cover_folder_created_in_the_dock), Toast.LENGTH_SHORT)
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
                                LiquidToast.show(context, str(R.string.moved_to_the_library), Toast.LENGTH_SHORT)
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
                                title = df.label.ifBlank { null }?.let(::categoryTitle) ?: str(R.string.dock_folder),
                                subtitle = if (df.isCoverFolder) {
                                    strCount(R.plurals.dock_cover_folder, folderApps.size)
                                } else {
                                    strCount(R.plurals.dock_folder, folderApps.size)
                                },
                                folderApps = folderApps,
                                settings = settings,
                                anchorBounds = target.anchorBounds,
                                onPrimaryActionLabel = if (df.isCoverFolder) str(R.string.turn_off_cover_folder) else str(R.string.turn_on_cover_folder),
                                onDangerLabel = str(R.string.dissolve_folder)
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
                                        if (nowCover) str(R.string.cover_folder_tap_first_app_folder) else str(R.string.regular_dock_folder),
                                        Toast.LENGTH_SHORT
                                    )
                                },
                                onDangerAction = {
                                    onUpdateState(TileGridEngine.dissolveDockFolder(state, df.id, appsByPackage))
                                    LiquidToast.show(context, str(R.string.dock_folder_dissolved), Toast.LENGTH_SHORT)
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
                                            str(R.string.biometrics, app?.category?.ifBlank { null }?.let(::categoryTitle) ?: str(R.string.app))
                                        } else {
                                            app?.category?.let(::categoryTitle).orEmpty()
                                        },
                                        app = app,
                                        shortcuts = activeShortcuts,
                                        notificationPreviews = liveDataMap[pkg]?.recentMessages ?: emptyList(),
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onDockToggleLabel = str(R.string.pin_to_dock),
                                        onLockToggleLabel = if (isLocked) str(R.string.turn_off_biometrics) else str(R.string.require_biometrics_2),
                                        onHideToggleLabel = str(R.string.lock_2),
                                        onHideOnlyLabel = str(R.string.hide_2),
                                        onRemoveFromHomeLabel = str(R.string.remove_from_home_screen),
                                        onDangerLabel = str(R.string.uninstall_app)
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
                                            LiquidToast.show(context, str(R.string.pinned_to_dock), Toast.LENGTH_SHORT)
                                        },
                                        onLockToggle = { onToggleAppLock(pkg) },
                                        onHideToggle = { onToggleHideAndLock(pkg) },
                                        onHideOnly = { onToggleHideOnly(pkg) },
                                        onRemoveFromHome = {
                                            onUpdateState(TileGridEngine.removeAppFromHome(state, pkg, appsByPackage))
                                            LiquidToast.show(context, str(R.string.moved_to_the_library), Toast.LENGTH_SHORT)
                                        },
                                        onDangerAction = { onUninstallPackage(pkg) }
                                    )
                                )
                            }

                            item.isFolder -> {
                                val folderApps = item.folderPackages.mapNotNull { appsByPackage[it] }
                                HapticTouchMenuDialog(
                                    config = HapticMenuConfig(
                                        title = folderTitle(item.label),
                                        subtitle = if (item.isCoverFolder) {
                                            strCount(R.plurals.cover_folder, folderApps.size)
                                        } else {
                                            strCount(R.plurals.folder, folderApps.size)
                                        },
                                        folderApps = folderApps,
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onPrimaryActionLabel = if (item.isCoverFolder) str(R.string.turn_off_cover_folder) else str(R.string.turn_on_cover_folder),
                                        onDangerLabel = str(R.string.dissolve_folder)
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
                                                if (nowCover) str(R.string.cover_folder_tap_first_app_folder) else str(R.string.regular_folder_restored),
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
                                            item.isNativeWidget -> item.label.ifBlank { str(R.string.app_widget) }
                                            stackCount > 1 -> str(R.string.widget_stack_2)
                                            else -> item.primaryWidget?.title ?: str(R.string.widget)
                                        },
                                        subtitle = when {
                                            item.isNativeWidget -> str(R.string.app_widget_2, item.colSpan, item.rowSpan)
                                            stackCount > 1 -> strCount(R.plurals.stack_widgets, stackCount)
                                            item.own != null -> item.own.blocks.joinToString(", ") { it.kind.title }
                                            else -> item.primaryWidget?.subtitle ?: ""
                                        },
                                        isWidget = true,
                                        settings = settings,
                                        anchorBounds = target.anchorBounds,
                                        onPrimaryActionLabel = if (item.isBuiltInWidget) {
                                            if (item.isFrameless) str(R.string.show_glass_frame) else str(R.string.frameless_mode_floating)
                                        } else null,
                                        onResizeLabel = str(R.string.resize, item.colSpan, item.rowSpan),
                                        editItemLabel = if (item.own != null && stackCount == 1) str(R.string.edit_blocks) else null,
                                        onDangerLabel = if (stackCount > 1) str(R.string.remove_whole_stack) else str(R.string.remove_widget)
                                    ),
                                    actions = HapticMenuActions(
                                        onDismiss = onDismiss,
                                        onEnterEditMode = onEnterEditMode,
                                        onOpenSettings = onOpenSettings,
                                        // W stosie klocki są o krok dalej, bo menu dotyczy całego stosu.
                                        onEditItemOptions = { if (item.own != null && stackCount == 1) onEditBlocks(CreatorTarget.OnHome(item.id)) else onEditWidgetItem(item.id) },
                                        onPrimaryAction = if (item.isBuiltInWidget) {
                                            {
                                                val updated = TileGridEngine.toggleWidgetFrameless(state, item.id)
                                                onUpdateState(updated)
                                            }
                                        } else null,
                                        // Uchwyty do rozciągania widżetu są w trybie edycji.
                                        onResize = onEnterEditMode,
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
                                subtitle = if (entry.isNativeAppWidget) entry.displaySubtitle else entry.own?.blocks?.joinToString(", ") { it.kind.title } ?: str(R.string.widget_today_page),
                                isWidget = true,
                                settings = settings,
                                anchorBounds = target.anchorBounds,
                                editModeLabel = str(R.string.edit_today_page),
                                editItemLabel = str(R.string.edit_blocks),
                                onResizeLabel = if (entry.canCycleSize()) {
                                    str(R.string.resize, entry.colSpan, entry.rowSpan)
                                } else {
                                    null
                                },
                                onDangerLabel = str(R.string.remove_widget)
                            ),
                            actions = HapticMenuActions(
                                onDismiss = onDismiss,
                                onEnterEditMode = onEnterTodayEditMode,
                                onOpenSettings = onOpenSettings,
                                onEditItemOptions = if (entry.own != null) ({ onEditBlocks(CreatorTarget.OnToday(entry.id)) }) else null,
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
                            title = str(R.string.home_screen),
                            subtitle = str(R.string.page_of, target.homePage.coerceIn(1, homePageCount), homePageCount),
                            isWidget = true,
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = str(R.string.page_overview),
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
                                isHiddenLocked -> str(R.string.locked_folder)
                                isPlainHidden -> str(R.string.hidden_visible_on_the_hidden_card)
                                isLocked -> str(R.string.biometrics, app?.category?.let(::categoryTitle) ?: str(R.string.library))
                                else -> app?.category?.let { str(R.string.library_2, categoryTitle(it)) } ?: str(R.string.app_library)
                            },
                            app = app,
                            shortcuts = if (isHiddenLocked) emptyList() else activeShortcuts,
                            notificationPreviews = if (isHiddenLocked) emptyList() else (liveDataMap[pkg]?.recentMessages ?: emptyList()),
                            settings = settings,
                            anchorBounds = target.anchorBounds,
                            onPrimaryActionLabel = if (!isHiddenLocked && !isPlainHidden && !alreadyOnHome && app != null) str(R.string.add_to_home_screen) else null,
                            onDockToggleLabel = if (!isHiddenLocked && pkg !in state.dockPackages) str(R.string.pin_to_dock) else null,
                            onLockToggleLabel = if (!isHiddenLocked) {
                                if (isLocked) str(R.string.turn_off_biometrics) else str(R.string.require_biometrics_2)
                            } else {
                                null
                            },
                            onHideToggleLabel = if (isHiddenLocked) str(R.string.unlock) else str(R.string.lock_2),
                            onHideOnlyLabel = when {
                                isHiddenLocked -> null
                                isPlainHidden -> str(R.string.show_in_library)
                                else -> str(R.string.hide_2)
                            },
                            hideOnlyIcon = if (isPlainHidden) LiquidIconKind.EYE_OPEN else LiquidIconKind.EYE_OFF,
                            onMoveToCategoryLabel = if (!isHiddenLocked) str(R.string.move_to_category) else null,
                            onRemoveFromHomeLabel = if (alreadyOnHome) str(R.string.remove_from_home_screen) else null,
                            onDangerLabel = str(R.string.uninstall_app)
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
                                    LiquidToast.show(context, str(R.string.added_to_home_screen), Toast.LENGTH_SHORT)
                                }
                            } else {
                                null
                            },
                            onDockToggle = if (!isHiddenLocked && pkg !in state.dockPackages) {
                                {
                                    onUpdateState(TileGridEngine.pinAppToDock(state, pkg, appsByPackage))
                                    LiquidToast.show(context, str(R.string.pinned_to_dock), Toast.LENGTH_SHORT)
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
                                    LiquidToast.show(context, str(R.string.removed_from_home_screen), Toast.LENGTH_SHORT)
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
