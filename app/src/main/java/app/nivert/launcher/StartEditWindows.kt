package app.nivert.launcher

import android.Manifest
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Okna, w których coś się ustawia: ikony, widżety, strony, checklista, nawyki, kopie i profile.

/** To samo dla strony Dzisiaj, gdzie widżet nie ma stron, stosów ani ramki do wyłączenia. */
@Composable
internal fun StartStage.TodayLookWindow() {
    var cached by remember { mutableStateOf<WidgetType?>(null) }
    LaunchedEffect(todayLook) { if (todayLook != null) cached = todayLook }
    AnimatedVisibility(visible = todayLook != null, enter = sheetEnter, exit = sheetExit) {
        val type = todayLook ?: cached
        if (type != null) SwipeDownToDismissContainer(isVisible = todayLook != null, onDismiss = { todayLook = null }) {
            WidgetLookDialog(type, settings, hasCalendarAccess, onDismiss = { todayLook = null }) { change -> launcherViewModel.updateSettings(change) }
        }
    }
}

@Composable
internal fun StartStage.ItemEditWindow() {
    var cachedEditingItem by remember { mutableStateOf<HomeItem?>(null) }
    LaunchedEffect(activeEditingItem) {
        if (activeEditingItem != null) cachedEditingItem = activeEditingItem
    }
    AnimatedVisibility(
        visible = activeEditingItem != null,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        val editItem = activeEditingItem ?: cachedEditingItem
        if (editItem != null) {
            SwipeDownToDismissContainer(
                isVisible = activeEditingItem != null,
                onDismiss = { editingItemId = null }
            ) {
            ItemEditDialog(
                item = editItem,
                pageCount = state.pageCount,
                settings = settings,
                existingFolders = existingFolders,
                onDismiss = { editingItemId = null },
                onMoveToPage = { newPage ->
                    val updated = TileGridEngine.moveItemToPage(state, editItem.id, newPage)
                    updateState(updated)
                    editingItemId = null
                    goToHomePage(newPage)
                },
                onResizeNativeWidget = if (editItem.isNativeWidget) {
                    { newSize ->
                        updateState(TileGridEngine.resizeNativeWidget(state, editItem.id, newSize))
                    }
                } else {
                    null
                },
                onEditBlocks = if (editItem.own != null) {
                    {
                        editingItemId = null
                        widgetCreator = CreatorTarget.OnHome(editItem.id)
                    }
                } else {
                    null
                },
                look = if (editItem.effectiveWidgets.any { WidgetLook.has(it) }) {
                    { WidgetLookPickers(editItem.effectiveWidgets, settings, hasCalendarAccess) { change -> launcherViewModel.updateSettings(change) } }
                } else {
                    null
                },
                onToggleFrameless = if (editItem.isBuiltInWidget) {
                    {
                        val updated = TileGridEngine.toggleWidgetFrameless(state, editItem.id)
                        updateState(updated)
                        val nowFrameless = updated.items.find { it.id == editItem.id }?.isFrameless == true
                        LiquidToast.show(
                            context,
                            if (nowFrameless) str(R.string.frameless_mode_on) else str(R.string.glass_widget_card_restored),
                            Toast.LENGTH_SHORT
                        )
                    }
                } else {
                    null
                },
                onAddWidgetToStack = if (editItem.isBuiltInWidget) {
                    { wType ->
                        updateState(TileGridEngine.addWidgetToStack(state, editItem.id, wType))
                    }
                } else {
                    null
                },
                onRemoveWidgetFromStack = if (editItem.isWidgetStack) {
                    { wType ->
                        updateState(TileGridEngine.removeWidgetFromStack(state, editItem.id, wType))
                    }
                } else {
                    null
                },
                onPromoteWidgetInStack = if (editItem.isWidgetStack) {
                    { wType ->
                        updateState(TileGridEngine.moveWidgetToTopOfStack(state, editItem.id, wType))
                    }
                } else {
                    null
                },
                onSplitWidgetStack = if (editItem.isWidgetStack) {
                    {
                        updateState(TileGridEngine.splitWidgetStack(state, editItem.id))
                        editingItemId = null
                    }
                } else {
                    null
                },
                onCreateFolderWithApp = if (editItem.isApp) {
                    {
                        val (updated, folderId) = TileGridEngine.convertAppToFolder(state, editItem.id)
                        updateState(updated)
                        editingItemId = null
                        if (folderId != null) {
                            openFolderInEditMode = true
                            openFolderId = folderId
                        }
                    }
                } else {
                    null
                },
                onAddAppToFolder = if (editItem.isApp && editItem.packageName != null) {
                    { folderId ->
                        updateState(
                            TileGridEngine.addAppPackageToFolder(state, editItem.packageName, folderId)
                        )
                        editingItemId = null
                    }
                } else {
                    null
                },
                onOpenFolderEditor = if (editItem.isFolder) {
                    {
                        editingItemId = null
                        openFolderInEditMode = true
                        openFolderId = editItem.id
                    }
                } else {
                    null
                },
                onDissolveFolder = if (editItem.isFolder) {
                    {
                        updateState(TileGridEngine.dissolveFolder(state, editItem.id, appsByPackage))
                        editingItemId = null
                    }
                } else {
                    null
                },
                onPinToDock = editItem.packageName?.takeIf { editItem.isApp }?.let { pkg ->
                    {
                        updateState(TileGridEngine.pinAppToDock(state, pkg, appsByPackage))
                        editingItemId = null
                        LiquidToast.show(context, str(R.string.pinned_to_dock), Toast.LENGTH_SHORT)
                    }
                },
                onRemoveWidget = if (editItem.isWidget) {
                    {
                        editItem.appWidgetId?.let { awId ->
                            NativeWidgetHostManager.deleteWidgetId(context, awId)
                        }
                        updateState(state.copy(items = state.items.filterNot { it.id == editItem.id }))
                        editingItemId = null
                    }
                } else {
                    null
                },
                onRemoveAppFromHome = editItem.packageName?.takeIf { editItem.isApp }?.let { pkg ->
                    {
                        editingItemId = null
                        updateState(TileGridEngine.removeAppFromHome(state, pkg, appsByPackage))
                        LiquidToast.show(context, str(R.string.moved_to_the_library), Toast.LENGTH_SHORT)
                    }
                },
                onUninstallApp = editItem.packageName?.takeIf { editItem.isApp }?.let { pkg ->
                    {
                        editingItemId = null
                        uninstallPackage(pkg)
                    }
                }
            )
            }
        }
    }
}

@Composable
internal fun StartStage.AppCustomizationWindow() {
    var cachedCustomizingPkg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(customizingAppPkg) {
        if (customizingAppPkg != null) cachedCustomizingPkg = customizingAppPkg
    }
    AnimatedVisibility(
        visible = customizingAppPkg != null,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        val activeCustPkg = customizingAppPkg ?: cachedCustomizingPkg
        val activeCustApp = activeCustPkg?.let { appsByPackage[it] }
        if (activeCustPkg != null && activeCustApp != null) {
            SwipeDownToDismissContainer(
                isVisible = customizingAppPkg != null,
                onDismiss = { customizingAppPkg = null }
            ) {
                AppCustomizationDialog(
                    app = activeCustApp,
                    allApps = apps,
                    initialCustomization = state.appCustomizations[activeCustPkg] ?: AppCustomization(),
                    installedIconPacks = installedIconPacks,
                    settings = settings,
                    onDismiss = { customizingAppPkg = null },
                    onSave = { updatedCust ->
                        val cur = state
                        val oldCust = cur.appCustomizations[activeCustPkg]
                        if (oldCust?.customIconFileName != null && oldCust.customIconFileName != updatedCust.customIconFileName) {
                            IconPackManager.deleteCustomIconFile(context, oldCust.customIconFileName)
                        }
                        val newMap = cur.appCustomizations.toMutableMap()
                        if (updatedCust.isEmpty) {
                            newMap.remove(activeCustPkg)
                        } else {
                            newMap[activeCustPkg] = updatedCust
                        }
                        updateState(cur.copy(appCustomizations = newMap))
                        customizingAppPkg = null
                        LiquidToast.show(context, str(R.string.app_look_saved), Toast.LENGTH_SHORT)
                    },
                    onPickGalleryIcon = {
                        launchers.iconPhoto.launch("image/*")
                    },
                    onResetDefault = {
                        val cur = state
                        IconPackManager.deleteCustomIconFile(context, cur.appCustomizations[activeCustPkg]?.customIconFileName)
                        val newMap = cur.appCustomizations.toMutableMap().apply { remove(activeCustPkg) }
                        updateState(cur.copy(appCustomizations = newMap))
                        customizingAppPkg = null
                        LiquidToast.show(context, str(R.string.default_name_and_icon_restored), Toast.LENGTH_SHORT)
                    }
                )
            }
        }
    }
}

@Composable
internal fun StartStage.WidgetPickerWindow() {
    AnimatedVisibility(
        visible = showWidgetPicker,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showWidgetPicker,
            onDismiss = { showWidgetPicker = false }
        ) {
        WidgetPickerDialog(
            settings = settings,
            onDismiss = { showWidgetPicker = false },
            onSelectNativeWidget = { info, chosenSize ->
                requestAddNativeWidget(info, chosenSize, widgetPickerDestination)
            },
            onSelectWidget = { widgetType ->
                if (widgetType == WidgetType.OWN) {
                    showWidgetPicker = false
                    widgetCreator = CreatorTarget.New(widgetPickerDestination)
                } else if (widgetPickerDestination == NativeWidgetDestination.TODAY) {
                    val newEntry = TodayWidgetEntry(
                        id = UUID.randomUUID().toString(),
                        builtInType = widgetType
                    )
                    updateState(state.copy(todayWidgets = state.todayWidgets + newEntry))
                    showWidgetPicker = false
                    LiquidToast.show(context, str(R.string.added_to_the_today_page, widgetType.title), Toast.LENGTH_SHORT)
                } else {
                    val targetPage = currentHomePageIndex()
                    val newWidget = HomeItem(
                        id = UUID.randomUUID().toString(),
                        page = targetPage,
                        col = 0,
                        row = 0,
                        widgetType = widgetType
                    )
                    val updated = TileGridEngine.addItem(state, newWidget, preferredPage = targetPage)
                    updateState(updated)
                    showWidgetPicker = false
                    val placedPage = updated.items.lastOrNull()?.page ?: targetPage
                    goToHomePage(placedPage)
                }
            }
        )
        }
    }
}

@Composable
internal fun StartStage.DockPickerWindow() {
    AnimatedVisibility(
        visible = showDockPicker,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showDockPicker,
            onDismiss = { showDockPicker = false }
        ) {
            DockAppPickerDialog(
                apps = apps.filterNot { it.packageName in TileGridEngine.collectDockAppPackages(state) },
                settings = settings,
                onDismiss = { showDockPicker = false },
                onSelectApp = { app ->
                    updateState(TileGridEngine.pinAppToDock(state, app.packageName, appsByPackage))
                    showDockPicker = false
                }
            )
        }
    }
}

@Composable
internal fun StartStage.HabitsAndContactsWindows() {
    StartScreenProWidgetOverlays(
        showHabitsEditor = showHabitsEditor,
        showQuickContactsEditor = showQuickContactsEditor,
        habits = state.habits,
        countdowns = state.countdowns,
        stepGoal = state.stepGoal,
        quickContacts = state.quickContacts,
        hasContactsAccess = hasContactsAccess,
        settings = settings,
        onDismissHabitsEditor = { showHabitsEditor = false },
        onSaveHabitsAndGoal = { newHabits, newCountdowns, newGoal ->
            updateState(
                state.copy(
                    habits = newHabits,
                    countdowns = newCountdowns,
                    stepGoal = newGoal
                )
            )
            showHabitsEditor = false
            LiquidToast.show(context, str(R.string.habits_countdown_and_step_goal_saved), Toast.LENGTH_SHORT)
        },
        onDismissQuickContactsEditor = { showQuickContactsEditor = false },
        onRequestContactsAccess = {
            launchers.contacts.launch(Manifest.permission.READ_CONTACTS)
        },
        onSaveQuickContacts = { newContacts ->
            updateState(state.copy(quickContacts = newContacts))
            showQuickContactsEditor = false
            LiquidToast.show(context, str(R.string.quick_contacts_saved), Toast.LENGTH_SHORT)
        }
    )
}

@Composable
internal fun StartStage.PageOverviewWindow() {
    AnimatedVisibility(
        visible = showPageOverview,
        enter = modalEnter,
        exit = modalExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showPageOverview,
            slides = false,
            onDismiss = { showPageOverview = false }
        ) {
            PageOverviewDialog(
                state = state,
                appsByPackage = appsByPackage,
                activeHomePage = currentHomePageIndex(),
                settings = settings,
                onDismiss = { showPageOverview = false },
                onSelectPage = { pageIdx ->
                    showPageOverview = false
                    goToHomePage(pageIdx)
                },
                onAddPage = {
                    showPageOverview = false
                    addPageAndGo()
                },
                onSwapPages = { pageA, pageB ->
                    updateState(TileGridEngine.swapHomePages(state, pageA, pageB))
                    keptPage = when (val kept = keptPage) {
                        pageA -> pageB
                        pageB -> pageA
                        else -> kept
                    }
                },
                onDeletePage = { pageIdx ->
                    deletePageAndSync(pageIdx)
                },
                onClearPage = { pageIdx ->
                    clearPageAndSync(pageIdx)
                }
            )
        }
    }
}

@Composable
internal fun StartStage.LibraryCategoryPickerWindow() {
    val choices = remember(libraryApps) { LibraryLayout.categoryChoices(libraryApps.map { it.category }) }
    LibraryCategoryPickerSheet(
        move = libraryMovePackage?.let { pkg ->
            LibraryMove(
                packageName = pkg,
                app = appsByPackage[pkg],
                currentCategory = state.libraryCategoryOverrides[pkg] ?: appsByPackage[pkg]?.category,
                hasOverride = pkg in state.libraryCategoryOverrides,
                choices = choices
            )
        },
        settings = settings,
        onPick = { pkg, category ->
            val systemCategory = appsByPackage[pkg]?.category
            val updated = if (category == null || category == systemCategory) {
                state.libraryCategoryOverrides - pkg
            } else {
                state.libraryCategoryOverrides + (pkg to category)
            }
            updateState(state.copy(libraryCategoryOverrides = updated))
            libraryMovePackage = null
        },
        onDismiss = { libraryMovePackage = null }
    )
}

@Composable
internal fun StartStage.BackupAndProfileWindows() {
    StartScreenBackupAndProfileOverlays(
        editingProfile = state.focusProfiles.find { it.id == editingFocusProfileId },
        totalPageCount = state.pageCount,
        allPresets = remember(state.customPresets) { builtInAppearancePresets() + state.customPresets },
        showExportBackupDialog = showExportBackupDialog,
        showImportPasswordDialog = pendingEncryptedImportBytes != null,
        importPasswordError = importPasswordError,
        isDecryptingBackup = isDecryptingBackup,
        settings = settings,
        onDismissProfileEditor = { editingFocusProfileId = null },
        onSaveProfile = { edited ->
            val updatedProfiles = state.focusProfiles.map { if (it.id == edited.id) edited else it }
            val hadHours = state.focusProfiles.any { it.id == edited.id && it.scheduleEnabled }
            var nextState = state.copy(
                focusProfiles = updatedProfiles,
                // Godziny ustawione w trybie mają działać od razu, bez szukania drugiego przełącznika.
                autoProfileScheduleEnabled = state.autoProfileScheduleEnabled || (edited.scheduleEnabled && !hadHours)
            )
            if (nextState.activeProfileId == edited.id) {
                nextState = FocusProfileEngine.applyProfileToState(nextState, edited.id, before = state.focusProfiles).copy(clockProfileId = state.clockProfileId)
            }
            updateState(nextState)
            editingFocusProfileId = null
            LiquidToast.show(context, str(R.string.profile_saved, edited.title), Toast.LENGTH_SHORT)
        },
        onDismissExportDialog = { showExportBackupDialog = false },
        onConfirmExportPassword = { pwd ->
            showExportBackupDialog = false
            pendingExportPassword = pwd
            val today = LocalDate.now().toString()
            launchers.exportBackup.launch("Nivert-backup-$today.nivertbackup")
        },
        onDismissImportPassword = {
            pendingEncryptedImportBytes = null
            importPasswordError = null
        },
        onConfirmImportPassword = { pwd ->
            val bytes = pendingEncryptedImportBytes ?: return@StartScreenBackupAndProfileOverlays
            if (isDecryptingBackup) return@StartScreenBackupAndProfileOverlays
            isDecryptingBackup = true
            importPasswordError = null
            scope.launch {
                val res = try {
                    withContext(Dispatchers.IO) {
                        EncryptedBackupManager.importBackupBytes(context, bytes, password = pwd, installedApps = apps)
                    }
                } finally {
                    isDecryptingBackup = false
                }
                // Okno zamknięte w trakcie: kopia nie może się już wczytać sama.
                if (pendingEncryptedImportBytes !== bytes) return@launch
                when (res) {
                    is BackupImportResult.Success -> applyRestoredBackup(res.state, res.restoredAssetsCount)
                    BackupImportResult.WrongPassword -> {
                        importPasswordError = str(R.string.wrong_password_try_again)
                    }
                    else -> {
                        pendingEncryptedImportBytes = null
                        importPasswordError = null
                        LiquidToast.show(context, str(R.string.damaged_backup_file), Toast.LENGTH_LONG)
                    }
                }
            }
        }
    )
}
