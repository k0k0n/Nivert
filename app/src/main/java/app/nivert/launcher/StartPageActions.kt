package app.nivert.launcher

import android.app.Activity
import android.widget.Toast
import java.util.UUID
import kotlinx.coroutines.launch

// Akcje ekranu głównego na układzie: strony, przycisk domu, cofanie usunięcia, kopie i widżety z innych aplikacji.

private fun StartStage.cleanupNativeWidgetsInItems(removedItems: List<HomeItem>) {
    removedItems.forEach { item ->
        item.appWidgetId?.let { NativeWidgetHostManager.deleteWidgetId(context, it) }
    }
}

/** Przewija do strony o numerze z układu. Profil skupienia może ją chować i wtedy zostajemy tam, gdzie jesteśmy. */
internal fun StartStage.goToHomePage(page: Int) {
    val shownAs = visibleHomePages.indexOf(page)
    if (shownAs >= 0) {
        scope.launch { pagerState.animateScrollToPage(shownAs + 1) }
    } else {
        LiquidToast.show(context, str(R.string.the_profile_does_not_show_page, activeFocusProfile?.title, page + 1), Toast.LENGTH_SHORT)
    }
}

internal fun StartStage.addPageAndGo() {
    val newPage = state.pageCount
    updateState(state.copy(pageCount = newPage + 1))
    keptPage = newPage
    goToHomePage(newPage)
}

/** Numery stron są z układu, a nie z tego, co akurat pokazuje profil skupienia. */
internal fun StartStage.deletePageAndSync(targetPage: Int) {
    val wasOnlyPage = state.pageCount <= 1
    val safePage = targetPage.coerceIn(0, (state.pageCount - 1).coerceAtLeast(0))
    val (updated, removed) = launcherViewModel.deletePage(safePage)
    cleanupNativeWidgetsInItems(removed)
    keptPage = keptPage?.takeIf { it != safePage }?.let { if (it > safePage) it - 1 else it }
    val destination = safePage.coerceIn(0, (updated.pageCount - 1).coerceAtLeast(0))
    if (destination in visibleHomePages) goToHomePage(destination)
    LiquidToast.show(
        context,
        if (wasOnlyPage) str(R.string.page_1_cleared_apps_library) else str(R.string.page_removed_apps_library, safePage + 1),
        Toast.LENGTH_SHORT
    )
}

internal fun StartStage.clearPageAndSync(targetPage: Int) {
    val safePage = targetPage.coerceIn(0, (state.pageCount - 1).coerceAtLeast(0))
    cleanupNativeWidgetsInItems(launcherViewModel.clearPage(safePage))
    keptPage = safePage
    LiquidToast.show(context, str(R.string.page_cleared_apps_library, safePage + 1), Toast.LENGTH_SHORT)
}

internal fun StartStage.keepOnlyFirstPageAndSync() {
    cleanupNativeWidgetsInItems(launcherViewModel.keepOnlyFirstPage())
    keptPage = null
    scope.launch { pagerState.animateScrollToPage(1) }
    LiquidToast.show(context, str(R.string.only_page_1_left_the_rest), Toast.LENGTH_SHORT)
}

internal fun StartStage.onHomePressed() {
    val hadOverlayOrEdit = anyOverlayOpen || isEditMode || isTodayEditMode
    // Home zamyka wszystkie nakładki — także edytory nawyków, kontaktów i profili oraz dialogi kopii,
    // które wcześniej zostawały otwarte, bo nie było ich na tej liście.
    overlays.closeAll()
    openFolderInEditMode = false
    importPasswordError = null
    isTodayEditMode = false
    isEditMode = false
    // Kolejne naciśnięcie Home przerywa trwające przewijanie. Za połową drogi strona jest już „pierwsza”,
    // więc sam jej numer nie wystarczy: pulpit zostałby między stronami.
    if (pagerState.currentPage != 1 || !pagerState.isAligned) {
        // Po powrocie z aplikacji pulpitu jeszcze nie widać, więc przewijanie tylko dokładałoby drugi ruch.
        val comesFromApp = homeEntrance.isPending
        scope.launch {
            if (hadOverlayOrEdit || comesFromApp) pagerState.scrollToPage(1) else pagerState.animateScrollToPage(1)
        }
    }
}

internal fun StartStage.forgetRemoval() {
    homeRemoval?.appWidgetId?.let { NativeWidgetHostManager.deleteWidgetId(context, it) }
    homeRemoval = null
}

internal fun StartStage.removeWithUndo(label: String, appWidgetId: Int?, updated: LauncherState) {
    forgetRemoval()
    homeRemoval = HomeRemoval(label, before = state, after = updated, appWidgetId = appWidgetId)
    updateState(updated)
}

internal fun StartStage.applyRestoredBackup(restored: LauncherState, assetsCount: Int) {
    val (oldItems, oldToday) = launcherViewModel.applyRestoredBackup(restored, reloadAssets = assetsCount > 0)
    oldItems.forEach { it.appWidgetId?.let { id -> NativeWidgetHostManager.deleteWidgetId(context, id) } }
    oldToday.forEach { it.appWidgetId?.let { id -> NativeWidgetHostManager.deleteWidgetId(context, id) } }
    showSettings = false
    pendingEncryptedImportBytes = null
    importPasswordError = null
    scope.launch { pagerState.animateScrollToPage(1) }
    val msg = if (assetsCount > 0) {
        strCount(R.plurals.restored_pictures, assetsCount)
    } else {
        str(R.string.layout_and_settings_restored_from_backup)
    }
    LiquidToast.show(context, msg, Toast.LENGTH_LONG)
}

private fun StartStage.commitNativeWidget(req: PendingNativeWidgetRequest) {
    when (req.destination) {
        NativeWidgetDestination.HOME -> {
            val targetPage = currentHomePageIndex()
            val newItem = HomeItem(
                id = UUID.randomUUID().toString(),
                page = targetPage,
                col = 0,
                row = 0,
                label = req.info.widgetLabel,
                appWidgetId = req.appWidgetId,
                customColSpan = req.size.colSpan,
                customRowSpan = req.size.rowSpan
            )
            val updated = TileGridEngine.addItem(state, newItem, preferredPage = targetPage)
            updateState(updated)
            showWidgetPicker = false
            val placedPage = updated.items.lastOrNull()?.page ?: targetPage
            goToHomePage(placedPage)
            LiquidToast.show(context, str(R.string.widget_added, req.info.widgetLabel), Toast.LENGTH_SHORT)
        }
        NativeWidgetDestination.TODAY -> {
            val newEntry = TodayWidgetEntry(
                id = UUID.randomUUID().toString(),
                appWidgetId = req.appWidgetId,
                appWidgetLabel = req.info.widgetLabel,
                colSpan = req.size.colSpan,
                rowSpan = req.size.rowSpan
            )
            updateState(state.copy(todayWidgets = state.todayWidgets + newEntry))
            showWidgetPicker = false
            LiquidToast.show(context, str(R.string.added_to_the_today_page, req.info.widgetLabel), Toast.LENGTH_SHORT)
        }
    }
}

internal fun StartStage.proceedToConfigureOrCommit(req: PendingNativeWidgetRequest) {
    NativeWidgetHostManager.launchConfigureIfNeeded(
        activity = context as? Activity,
        appWidgetId = req.appWidgetId,
        info = req.info.providerInfo
    ) { ok ->
        pendingNativeWidget = null
        if (ok) {
            commitNativeWidget(req)
        } else {
            NativeWidgetHostManager.deleteWidgetId(context, req.appWidgetId)
        }
    }
}

internal fun StartStage.requestAddNativeWidget(
    info: InstalledAppWidgetInfo,
    size: NativeWidgetSize,
    destination: NativeWidgetDestination
) {
    val widgetId = NativeWidgetHostManager.allocateWidgetId(context)
    val req = PendingNativeWidgetRequest(
        appWidgetId = widgetId,
        info = info,
        size = size,
        destination = destination
    )
    pendingNativeWidget = req
    val bound = NativeWidgetHostManager.bindIfAllowed(context, widgetId, info.providerInfo)
    if (bound) {
        proceedToConfigureOrCommit(req)
    } else {
        try {
            launchers.bindWidget.launch(
                NativeWidgetHostManager.createBindIntent(widgetId, info.providerInfo)
            )
        } catch (_: Exception) {
            pendingNativeWidget = null
            NativeWidgetHostManager.deleteWidgetId(context, widgetId)
            LiquidToast.show(context, str(R.string.this_widget_cant_be_attached), Toast.LENGTH_SHORT)
        }
    }
}
