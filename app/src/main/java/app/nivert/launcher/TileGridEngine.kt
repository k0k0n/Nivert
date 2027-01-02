package app.nivert.launcher

import java.text.Collator
import java.util.Locale
import java.util.UUID

object TileGridEngine {
    const val GRID_ROWS = 6

    /** Dock ma tyle miejsc, ile kolumn ma pulpit, więc ikony stoją w nim dokładnie pod kolumnami. */
    fun dockSlots(settings: LauncherSettings): Int = settings.gridCols.coerceIn(4, 5)

    private fun spanCols(item: HomeItem, cols: Int): Int = minOf(item.colSpan, cols)

    fun canPlace(
        pageItems: List<HomeItem>,
        col: Int,
        row: Int,
        colSpan: Int,
        rowSpan: Int,
        cols: Int
    ): Boolean {
        val effColSpan = minOf(colSpan, cols)
        if (col < 0 || row < 0 || col + effColSpan > cols || row + rowSpan > GRID_ROWS) {
            return false
        }
        val targetRight = col + effColSpan
        val targetBottom = row + rowSpan

        return pageItems.none { other ->
            val otherRight = other.col + spanCols(other, cols)
            val otherBottom = other.row + other.rowSpan

            col < otherRight && targetRight > other.col &&
                row < otherBottom && targetBottom > other.row
        }
    }

    fun findFreePositionOnPage(
        pageItems: List<HomeItem>,
        colSpan: Int,
        rowSpan: Int,
        cols: Int
    ): Pair<Int, Int>? {
        val effColSpan = minOf(colSpan, cols)
        for (row in 0..(GRID_ROWS - rowSpan)) {
            for (col in 0..(cols - effColSpan)) {
                if (canPlace(pageItems, col, row, effColSpan, rowSpan, cols)) {
                    return col to row
                }
            }
        }
        return null
    }

    fun findFreeSlotAcrossPages(
        allItems: List<HomeItem>,
        preferredPage: Int,
        pageCount: Int,
        colSpan: Int,
        rowSpan: Int,
        cols: Int
    ): Triple<Int, Int, Int> {
        val safeCount = pageCount.coerceAtLeast(1)
        val safeStart = preferredPage.coerceIn(0, safeCount - 1)
        val pageOrder = (safeStart until safeCount) + (0 until safeStart)

        for (page in pageOrder) {
            val pageItems = allItems.filter { it.page == page }
            val slot = findFreePositionOnPage(pageItems, colSpan, rowSpan, cols)
            if (slot != null) {
                return Triple(page, slot.first, slot.second)
            }
        }
        return Triple(safeCount, 0, 0)
    }

    fun addItem(
        state: LauncherState,
        item: HomeItem,
        preferredPage: Int
    ): LauncherState {
        val cols = state.settings.gridCols
        val (page, col, row) = findFreeSlotAcrossPages(
            allItems = state.items,
            preferredPage = preferredPage,
            pageCount = state.pageCount,
            colSpan = item.colSpan,
            rowSpan = item.rowSpan,
            cols = cols
        )
        val placed = item.copy(page = page, col = col, row = row)
        return state.copy(
            items = state.items + placed,
            pageCount = maxOf(state.pageCount, page + 1)
        )
    }

    fun moveItemOnPage(
        state: LauncherState,
        itemId: String,
        targetCol: Int,
        targetRow: Int
    ): LauncherState {
        val cols = state.settings.gridCols
        val target = state.items.find { it.id == itemId } ?: return state
        val effColSpan = spanCols(target, cols)
        val clampedCol = targetCol.coerceIn(0, cols - effColSpan)
        val clampedRow = targetRow.coerceIn(0, GRID_ROWS - target.rowSpan)

        if (target.col == clampedCol && target.row == clampedRow) return state

        val movedTarget = target.copy(col = clampedCol, row = clampedRow)
        val otherPagesItems = state.items.filter { it.page != target.page }
        val samePageOthers = state.items
            .filter { it.page == target.page && it.id != target.id }
            .sortedWith(compareBy({ it.row }, { it.col }))

        val placedOnPage = mutableListOf(movedTarget)
        val overflow = mutableListOf<HomeItem>()

        for (item in samePageOthers) {
            if (canPlace(placedOnPage, item.col, item.row, item.colSpan, item.rowSpan, cols)) {
                placedOnPage.add(item)
            } else {
                // Wypchnięta ikona idzie w pierwszej kolejności na zwolnione miejsce, czyli elementy się zamieniają.
                val free = (target.col to target.row)
                    .takeIf { (c, r) -> canPlace(placedOnPage, c, r, item.colSpan, item.rowSpan, cols) }
                    ?: findFreePositionOnPage(placedOnPage, item.colSpan, item.rowSpan, cols)
                if (free != null) {
                    placedOnPage.add(item.copy(col = free.first, row = free.second))
                } else {
                    overflow.add(item)
                }
            }
        }

        var resultState = state.copy(items = otherPagesItems + placedOnPage)
        for (item in overflow) {
            resultState = addItem(resultState, item, preferredPage = target.page + 1)
        }
        return resultState
    }

    /** Zebrane ikony stają jedna za drugą od wskazanego pola. Pierwsza ma pierwszeństwo, reszta idzie na najbliższe wolne miejsca. */
    fun moveTogether(state: LauncherState, ids: List<String>, col: Int, row: Int): LauncherState {
        val first = state.items.find { it.id == ids.firstOrNull() } ?: return state
        val rest = ids.drop(1).mapNotNull { id -> state.items.find { it.id == id } }
        val cols = state.settings.gridCols
        var result = moveItemOnPage(state.copy(items = state.items - rest.toSet()), first.id, col, row)
        val lead = result.items.first { it.id == first.id }
        // Najpierw pola za pierwszą ikoną, a gdy strona się kończy, najbliższe przed nią.
        val at = lead.row * cols + lead.col
        val cells = (at + 1 until GRID_ROWS * cols) + (at - 1 downTo 0)
        for (item in rest) {
            val onPage = result.items.filter { it.page == first.page }
            val free = cells.firstOrNull { canPlace(onPage, it % cols, it / cols, item.colSpan, item.rowSpan, cols) }
            result = if (free == null) addItem(result, item, preferredPage = first.page)
            else result.copy(items = result.items + item.copy(page = first.page, col = free % cols, row = free / cols))
        }
        return result
    }

    /** Zebrane ikony trafiają do folderu na miejscu pierwszej z nich. */
    fun folderOf(state: LauncherState, ids: List<String>): LauncherState {
        val apps = ids.filter { id -> state.items.any { it.id == id && it.isApp } }
        val first = apps.firstOrNull() ?: return state
        return apps.drop(1).fold(state) { now, id -> mergeIntoFolder(now, id, first) }
    }

    fun moveItemToPage(
        state: LauncherState,
        itemId: String,
        targetPage: Int
    ): LauncherState {
        val target = state.items.find { it.id == itemId } ?: return state
        if (target.page == targetPage || targetPage < 0) return state

        val withoutTarget = state.copy(
            items = state.items.filterNot { it.id == itemId },
            pageCount = maxOf(state.pageCount, targetPage + 1)
        )
        return addItem(withoutTarget, target, preferredPage = targetPage)
    }

    fun reflowForGridCols(
        state: LauncherState,
        newCols: Int
    ): LauncherState {
        val updatedSettings = state.settings.copy(gridCols = newCols)
        if (newCols == state.settings.gridCols) return state.copy(settings = updatedSettings)

        var rebuilt = state.copy(
            items = emptyList(),
            settings = updatedSettings
        )
        val sorted = WidgetSizes.widenFull(state.items, state.settings.gridCols, newCols).sortedWith(compareBy({ it.page }, { it.row }, { it.col }))
        for (item in sorted) {
            val pageItems = rebuilt.items.filter { it.page == item.page }
            if (canPlace(pageItems, item.col, item.row, item.colSpan, item.rowSpan, newCols)) {
                rebuilt = rebuilt.copy(
                    items = rebuilt.items + item,
                    pageCount = maxOf(rebuilt.pageCount, item.page + 1)
                )
            } else {
                rebuilt = addItem(rebuilt, item, preferredPage = item.page)
            }
        }
        return shrinkDock(rebuilt)
    }

    /** Ikony, które przestały się mieścić w docku, wracają na pulpit. */
    private fun shrinkDock(state: LauncherState): LauncherState =
        state.dockPackages.drop(dockSlots(state.settings)).fold(state) { current, slot ->
            val home = slotToHomeItem(current, slot, emptyMap())
            val without = current.copy(
                dockPackages = current.dockPackages - slot,
                dockFolders = current.dockFolders - slot.dockFolderIdOrNull().orEmpty()
            )
            if (home == null) without else addItem(without, home, preferredPage = 0)
        }

    fun recordAppLaunch(state: LauncherState, packageName: String): LauncherState {
        val updated = state.usageCounts.toMutableMap()
        updated[packageName] = (updated[packageName] ?: 0) + 1
        return state.copy(usageCounts = updated)
    }

    fun compactLayout(state: LauncherState): LauncherState {
        val orderedNonWidgets = state.items
            .filterNot { it.isWidget }
            .sortedWith(compareBy({ it.page }, { it.row }, { it.col }))
        return repackItemsAroundWidgets(state, orderedNonWidgets)
    }

    fun sortByUsage(
        state: LauncherState,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))
        val nonWidgets = state.items
            .filterNot { it.isWidget }
            .map { item ->
                if (item.isFolder) {
                    item.copy(
                        folderPackages = item.folderPackages.sortedWith(
                            compareByDescending<String> { state.usageCounts[it] ?: 0 }
                                .thenComparator { a, b ->
                                    collator.compare(
                                        appsByPackage[a]?.label ?: a,
                                        appsByPackage[b]?.label ?: b
                                    )
                                }
                        )
                    )
                } else {
                    item
                }
            }
            .sortedWith(
                compareByDescending<HomeItem> { item ->
                    when {
                        item.isApp && item.packageName != null -> state.usageCounts[item.packageName] ?: 0
                        item.isFolder -> item.folderPackages.sumOf { state.usageCounts[it] ?: 0 }
                        else -> 0
                    }
                }.thenComparator { a, b ->
                    val nameA = a.packageName?.let { appsByPackage[it]?.label } ?: a.label
                    val nameB = b.packageName?.let { appsByPackage[it]?.label } ?: b.label
                    collator.compare(nameA, nameB)
                }
            )
        return repackItemsAroundWidgets(state, nonWidgets)
    }

    fun sortAlphabetically(
        state: LauncherState,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))
        val nonWidgets = state.items
            .filterNot { it.isWidget }
            .map { item ->
                if (item.isFolder) {
                    item.copy(
                        folderPackages = item.folderPackages.sortedWith { a, b ->
                            collator.compare(
                                appsByPackage[a]?.label ?: a,
                                appsByPackage[b]?.label ?: b
                            )
                        }
                    )
                } else {
                    item
                }
            }
            .sortedWith { a, b ->
                val nameA = a.packageName?.let { appsByPackage[it]?.label } ?: a.label
                val nameB = b.packageName?.let { appsByPackage[it]?.label } ?: b.label
                collator.compare(nameA, nameB)
            }
        return repackItemsAroundWidgets(state, nonWidgets)
    }

    fun groupByCategory(
        state: LauncherState,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))
        val allHomePackages = buildList {
            state.items.forEach { item ->
                when {
                    item.isApp && item.packageName != null -> add(item.packageName)
                    item.isFolder -> addAll(item.folderPackages)
                }
            }
        }.distinct().filter { it in appsByPackage && it !in state.dockPackages }

        val byCategory = allHomePackages.groupBy { pkg ->
            appsByPackage[pkg]?.category ?: "Inne"
        }

        val categoryOrder = listOf(
            "Komunikacja",
            "Społeczność",
            "Media i Audio",
            "Foto i Wideo",
            "Finanse i Zakupy",
            "Mapy i Podróże",
            "Narzędzia",
            "Gry",
            "Inne"
        )

        val resultItems = mutableListOf<HomeItem>()
        val singletons = mutableListOf<String>()

        val orderedCategories = (categoryOrder + byCategory.keys).distinct()
        for (cat in orderedCategories) {
            val pkgs = byCategory[cat].orEmpty()
                .sortedWith(
                    compareByDescending<String> { state.usageCounts[it] ?: 0 }
                        .thenComparator { a, b ->
                            collator.compare(
                                appsByPackage[a]?.label ?: a,
                                appsByPackage[b]?.label ?: b
                            )
                        }
                )
            if (pkgs.isEmpty()) continue
            if (cat == "Inne" || pkgs.size == 1) {
                singletons.addAll(pkgs)
            } else {
                resultItems.add(
                    HomeItem(
                        id = UUID.randomUUID().toString(),
                        page = 0,
                        col = 0,
                        row = 0,
                        label = cat,
                        folderPackages = pkgs
                    )
                )
            }
        }

        val cleanSingletons = singletons.distinct()
        if (cleanSingletons.size >= 2) {
            resultItems.add(
                HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    col = 0,
                    row = 0,
                    label = "Inne",
                    folderPackages = cleanSingletons
                )
            )
        } else if (cleanSingletons.size == 1) {
            val pkg = cleanSingletons.first()
            resultItems.add(
                HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    col = 0,
                    row = 0,
                    packageName = pkg,
                    label = appsByPackage[pkg]?.label ?: pkg.substringAfterLast('.')
                )
            )
        }

        return repackItemsAroundWidgets(state, resultItems)
    }

    private fun repackItemsAroundWidgets(
        state: LauncherState,
        orderedNonWidgets: List<HomeItem>
    ): LauncherState {
        val cols = state.settings.gridCols
        val widgets = state.items
            .filter { it.isWidget }
            .sortedWith(compareBy({ it.page }, { it.row }, { it.col }))

        var rebuilt = state.copy(items = emptyList(), pageCount = 1)
        for (widget in widgets) {
            val pageItems = rebuilt.items.filter { it.page == widget.page }
            if (canPlace(pageItems, widget.col, widget.row, widget.colSpan, widget.rowSpan, cols)) {
                rebuilt = rebuilt.copy(
                    items = rebuilt.items + widget,
                    pageCount = maxOf(rebuilt.pageCount, widget.page + 1)
                )
            } else {
                rebuilt = addItem(rebuilt, widget, preferredPage = widget.page)
            }
        }

        for (item in orderedNonWidgets) {
            rebuilt = addItem(rebuilt, item, preferredPage = 0)
        }

        return rebuilt.copy(pageCount = maxOf(rebuilt.pageCount, state.pageCount)) // Puste strony znikną same.
    }

    fun mergeIntoWidgetStack(
        state: LauncherState,
        draggedId: String,
        targetId: String
    ): LauncherState {
        val dragged = state.items.find { it.id == draggedId } ?: return state
        val target = state.items.find { it.id == targetId } ?: return state

        // Dwa własne widżety w jednym stosie też odpadają: drugi by przepadł.
        if (dragged.id == target.id || !target.stacksWith(dragged)) return state

        val merged = (target.effectiveWidgets + dragged.effectiveWidgets).distinct()
        val updatedTarget = target.copy(
            widgetType = merged.first(),
            widgetStack = if (merged.size > 1) merged else emptyList(),
            own = target.own ?: dragged.own
        )

        val updatedItems = state.items
            .filterNot { it.id == draggedId }
            .map { if (it.id == targetId) updatedTarget else it }

        return state.copy(items = updatedItems)
    }

    fun addWidgetToStack(
        state: LauncherState,
        itemId: String,
        widgetType: WidgetType
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isBuiltInWidget } ?: return state
        if (!target.stacksWith(widgetType)) return state

        val merged = (target.effectiveWidgets + widgetType).distinct()
        return state.copy(
            items = state.items.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        widgetType = merged.first(),
                        widgetStack = if (merged.size > 1) merged else emptyList()
                    )
                } else {
                    item
                }
            }
        )
    }

    fun removeWidgetFromStack(
        state: LauncherState,
        itemId: String,
        widgetType: WidgetType
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isWidget } ?: return state
        val remaining = target.effectiveWidgets.filterNot { it == widgetType }

        val updatedItems = if (remaining.isEmpty()) {
            state.items.filterNot { it.id == itemId }
        } else {
            state.items.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        widgetType = remaining.first(),
                        widgetStack = if (remaining.size > 1) remaining else emptyList(),
                        own = item.own.takeIf { WidgetType.OWN in remaining }
                    )
                } else {
                    item
                }
            }
        }
        return state.copy(items = updatedItems)
    }

    fun moveWidgetToTopOfStack(
        state: LauncherState,
        itemId: String,
        widgetType: WidgetType
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isWidgetStack } ?: return state
        if (widgetType !in target.effectiveWidgets) return state

        val reordered = listOf(widgetType) + target.effectiveWidgets.filterNot { it == widgetType }
        return state.copy(
            items = state.items.map { item ->
                if (item.id == itemId) {
                    item.copy(widgetType = reordered.first(), widgetStack = reordered)
                } else {
                    item
                }
            }
        )
    }

    fun canCycleHomeWidgetSize(item: HomeItem): Boolean {
        if (item.isNativeWidget) return true
        if (!item.isBuiltInWidget || item.isWidgetStack) return false
        return when (item.primaryWidget) {
            WidgetType.CLOCK_WIDE, WidgetType.CLOCK_ANALOG_SMALL,
            WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE,
            WidgetType.WEATHER_SMALL, WidgetType.WEATHER_WIDE,
            WidgetType.MUSIC_SMALL, WidgetType.MUSIC_WIDE,
            WidgetType.NOTES_SMALL, WidgetType.NOTES_WIDE,
            WidgetType.CALENDAR_SMALL, WidgetType.CALENDAR_WIDE -> true
            else -> false
        }
    }

    fun cycleWidgetSizeOnHome(
        state: LauncherState,
        itemId: String
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isWidget } ?: return state
        if (target.isNativeWidget) {
            val nextSize = when {
                target.colSpan <= 2 -> NativeWidgetSize.WIDE_4X2
                target.rowSpan <= 2 -> NativeWidgetSize.LARGE_4X4
                else -> NativeWidgetSize.SMALL_2X2
            }
            return resizeNativeWidget(state, itemId, nextSize)
        }

        if (target.isWidgetStack) return state
        val nextType = target.primaryWidget?.nextSize() ?: return state

        val withoutTarget = state.items.filterNot { it.id == itemId }
        val cols = state.settings.gridCols
        val pageItems = withoutTarget.filter { it.page == target.page }
        val effCols = minOf(nextType.colSpan, cols)
        val clampedCol = target.col.coerceIn(0, (cols - effCols).coerceAtLeast(0))
        val clampedRow = target.row.coerceIn(0, (GRID_ROWS - nextType.rowSpan).coerceAtLeast(0))

        val resized = target.copy(
            widgetType = nextType,
            widgetStack = emptyList(),
            customColSpan = null,
            customRowSpan = null
        )

        if (canPlace(pageItems, clampedCol, clampedRow, nextType.colSpan, nextType.rowSpan, cols)) {
            val placed = resized.copy(col = clampedCol, row = clampedRow)
            return state.copy(items = withoutTarget + placed)
        }

        val (destPage, destCol, destRow) = findFreeSlotAcrossPages(
            allItems = withoutTarget,
            preferredPage = target.page,
            pageCount = state.pageCount,
            colSpan = nextType.colSpan,
            rowSpan = nextType.rowSpan,
            cols = cols
        )
        val placed = resized.copy(page = destPage, col = destCol, row = destRow)
        return state.copy(
            items = withoutTarget + placed,
            pageCount = maxOf(state.pageCount, destPage + 1)
        )
    }

    fun resizeNativeWidget(
        state: LauncherState,
        itemId: String,
        newSize: NativeWidgetSize
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isNativeWidget } ?: return state
        if (target.colSpan == newSize.colSpan && target.rowSpan == newSize.rowSpan) return state

        val withoutTarget = state.items.filterNot { it.id == itemId }
        val cols = state.settings.gridCols
        val pageItems = withoutTarget.filter { it.page == target.page }
        val clampedCol = target.col.coerceIn(0, (cols - minOf(newSize.colSpan, cols)).coerceAtLeast(0))
        val clampedRow = target.row.coerceIn(0, (GRID_ROWS - newSize.rowSpan).coerceAtLeast(0))

        val resized = target.copy(
            customColSpan = newSize.colSpan,
            customRowSpan = newSize.rowSpan
        )

        if (canPlace(pageItems, clampedCol, clampedRow, newSize.colSpan, newSize.rowSpan, cols)) {
            val placed = resized.copy(col = clampedCol, row = clampedRow)
            return state.copy(items = withoutTarget + placed)
        }

        val (destPage, destCol, destRow) = findFreeSlotAcrossPages(
            allItems = withoutTarget,
            preferredPage = target.page,
            pageCount = state.pageCount,
            colSpan = newSize.colSpan,
            rowSpan = newSize.rowSpan,
            cols = cols
        )
        val placed = resized.copy(page = destPage, col = destCol, row = destRow)
        return state.copy(
            items = withoutTarget + placed,
            pageCount = maxOf(state.pageCount, destPage + 1)
        )
    }

    fun splitWidgetStack(
        state: LauncherState,
        itemId: String
    ): LauncherState {
        val target = state.items.find { it.id == itemId && it.isWidgetStack } ?: return state
        val widgets = target.effectiveWidgets
        if (widgets.size <= 1) return state

        var current = state.copy(
            items = state.items.map { item ->
                if (item.id == itemId) {
                    item.copy(widgetType = widgets.first(), widgetStack = emptyList(), own = item.own.takeIf { widgets.first() == WidgetType.OWN })
                } else {
                    item
                }
            }
        )

        widgets.drop(1).forEach { widgetType ->
            current = addItem(
                state = current,
                item = HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = target.page,
                    col = 0,
                    row = 0,
                    widgetType = widgetType,
                    customColSpan = target.customColSpan,
                    customRowSpan = target.customRowSpan,
                    own = target.own.takeIf { widgetType == WidgetType.OWN }
                ),
                preferredPage = target.page
            )
        }
        return current
    }

    fun mergeIntoFolder(
        state: LauncherState,
        draggedId: String,
        targetId: String
    ): LauncherState {
        val dragged = state.items.find { it.id == draggedId } ?: return state
        val target = state.items.find { it.id == targetId } ?: return state

        if (!dragged.isApp || dragged.id == target.id || target.isWidget) return state
        val draggedPkg = dragged.packageName ?: return state

        val updatedTarget = if (target.isFolder) {
            target.copy(folderPackages = (target.folderPackages + draggedPkg).distinct())
        } else {
            val targetPkg = target.packageName ?: return state
            target.copy(
                packageName = null,
                label = "Folder",
                folderPackages = listOf(targetPkg, draggedPkg).distinct()
            )
        }

        val updatedItems = state.items
            .filterNot { it.id == draggedId }
            .map { if (it.id == targetId) updatedTarget else it }

        return state.copy(items = updatedItems)
    }

    fun convertAppToFolder(
        state: LauncherState,
        itemId: String
    ): Pair<LauncherState, String?> {
        val target = state.items.find { it.id == itemId } ?: return state to null
        val pkg = target.packageName ?: return state to null
        if (!target.isApp) return state to null

        val folderItem = target.copy(
            packageName = null,
            label = "Folder",
            folderPackages = listOf(pkg)
        )
        val updated = state.copy(
            items = state.items.map { if (it.id == itemId) folderItem else it }
        )
        return updated to folderItem.id
    }

    fun addAppPackageToFolder(
        state: LauncherState,
        appPackage: String,
        folderId: String
    ): LauncherState {
        val cleanedItems = state.items
            .filterNot { it.isApp && it.packageName == appPackage }
            .map { item ->
                if (item.id == folderId && item.isFolder) {
                    item.copy(folderPackages = (item.folderPackages + appPackage).distinct())
                } else {
                    item
                }
            }
        return state.copy(
            items = cleanedItems,
            dockPackages = state.dockPackages.filterNot { it == appPackage }
        )
    }

    fun removeAppFromFolder(
        state: LauncherState,
        folderId: String,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val folder = state.items.find { it.id == folderId && it.isFolder } ?: return state
        val remaining = folder.folderPackages.filterNot { it == appPackage }

        val updatedItems = when {
            remaining.isEmpty() -> state.items.filterNot { it.id == folderId }
            remaining.size == 1 -> {
                val lastPkg = remaining.first()
                val lastLabel = appsByPackage[lastPkg]?.label ?: lastPkg.substringAfterLast('.')
                state.items.map { item ->
                    if (item.id == folderId) {
                        item.copy(
                            packageName = lastPkg,
                            label = lastLabel,
                            folderPackages = emptyList()
                        )
                    } else {
                        item
                    }
                }
            }
            else -> state.items.map { item ->
                if (item.id == folderId) item.copy(folderPackages = remaining) else item
            }
        }

        val movedOutLabel = appsByPackage[appPackage]?.label ?: appPackage.substringAfterLast('.')
        val restoredItem = HomeItem(
            id = UUID.randomUUID().toString(),
            page = folder.page,
            col = 0,
            row = 0,
            packageName = appPackage,
            label = movedOutLabel
        )
        return addItem(state.copy(items = updatedItems), restoredItem, preferredPage = folder.page)
    }

    fun dissolveFolder(
        state: LauncherState,
        folderId: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val folder = state.items.find { it.id == folderId && it.isFolder } ?: return state
        val packages = folder.folderPackages
        if (packages.isEmpty()) return state

        val firstPkg = packages.first()
        val firstLabel = appsByPackage[firstPkg]?.label ?: firstPkg.substringAfterLast('.')

        var currentState = state.copy(
            items = state.items.map { item ->
                if (item.id == folderId) {
                    item.copy(
                        packageName = firstPkg,
                        label = firstLabel,
                        folderPackages = emptyList()
                    )
                } else {
                    item
                }
            }
        )

        packages.drop(1).forEach { pkg ->
            val label = appsByPackage[pkg]?.label ?: pkg.substringAfterLast('.')
            currentState = addItem(
                state = currentState,
                item = HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = folder.page,
                    col = 0,
                    row = 0,
                    packageName = pkg,
                    label = label
                ),
                preferredPage = folder.page
            )
        }
        return currentState
    }

    fun toggleWidgetFrameless(
        state: LauncherState,
        itemId: String
    ): LauncherState {
        return state.copy(
            items = state.items.map { item ->
                if (item.id == itemId && item.isWidget) {
                    item.copy(isFrameless = !item.isFrameless)
                } else {
                    item
                }
            }
        )
    }

    fun toggleCoverFolder(
        state: LauncherState,
        folderId: String
    ): LauncherState {
        return state.copy(
            items = state.items.map { item ->
                if (item.id == folderId && item.isFolder) {
                    item.copy(isCoverFolder = !item.isCoverFolder)
                } else {
                    item
                }
            }
        )
    }

    fun renameFolder(
        state: LauncherState,
        folderId: String,
        newName: String
    ): LauncherState {
        return state.copy(
            items = state.items.map { item ->
                if (item.id == folderId && item.isFolder) {
                    item.copy(label = newName.ifBlank { "Folder" })
                } else {
                    item
                }
            }
        )
    }

    fun pinAppToDock(
        state: LauncherState,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        if (appPackage in collectDockAppPackages(state)) return state

        var current = state.copy(
            items = state.items.filterNot { it.isApp && it.packageName == appPackage },
            hiddenFromHomePackages = state.hiddenFromHomePackages - appPackage
        )

        val containingFolder = current.items.find { it.isFolder && appPackage in it.folderPackages }
        if (containingFolder != null) {
            val remaining = containingFolder.folderPackages.filterNot { it == appPackage }
            current = current.copy(
                items = when {
                    remaining.isEmpty() -> current.items.filterNot { it.id == containingFolder.id }
                    remaining.size == 1 -> {
                        val lastPkg = remaining.first()
                        val lastLabel = appsByPackage[lastPkg]?.label ?: lastPkg.substringAfterLast('.')
                        current.items.map { item ->
                            if (item.id == containingFolder.id) {
                                item.copy(packageName = lastPkg, label = lastLabel, folderPackages = emptyList())
                            } else {
                                item
                            }
                        }
                    }
                    else -> current.items.map { item ->
                        if (item.id == containingFolder.id) item.copy(folderPackages = remaining) else item
                    }
                }
            )
        }

        val newDock = current.dockPackages.toMutableList()
        var bumpedPackage: String? = null
        if (newDock.size >= dockSlots(state.settings)) {
            bumpedPackage = newDock.removeAt(newDock.lastIndex)
        }
        newDock.add(appPackage)
        current = current.copy(dockPackages = newDock)

        if (bumpedPackage != null) {
            val bumpedFid = bumpedPackage.dockFolderIdOrNull()
            if (bumpedFid != null) {
                val df = current.dockFolders[bumpedFid]
                current = current.copy(dockFolders = current.dockFolders - bumpedFid)
                if (df != null && df.packages.isNotEmpty()) {
                    current = addItem(
                        state = current,
                        item = HomeItem(
                            id = UUID.randomUUID().toString(),
                            page = 0,
                            col = 0,
                            row = 0,
                            label = df.label,
                            folderPackages = df.packages,
                            isCoverFolder = df.isCoverFolder
                        ),
                        preferredPage = 0
                    )
                }
            } else {
                val bumpedLabel = appsByPackage[bumpedPackage]?.label ?: bumpedPackage.substringAfterLast('.')
                current = addItem(
                    state = current,
                    item = HomeItem(
                        id = UUID.randomUUID().toString(),
                        page = 0,
                        col = 0,
                        row = 0,
                        packageName = bumpedPackage,
                        label = bumpedLabel
                    ),
                    preferredPage = 0
                )
            }
        }
        return current
    }

    fun removeAppFromDock(
        state: LauncherState,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        if (appPackage !in state.dockPackages) return state
        val withoutDock = state.copy(
            dockPackages = state.dockPackages.filterNot { it == appPackage }
        )
        val label = appsByPackage[appPackage]?.label ?: appPackage.substringAfterLast('.')
        return addItem(
            state = withoutDock,
            item = HomeItem(
                id = UUID.randomUUID().toString(),
                page = 0,
                col = 0,
                row = 0,
                packageName = appPackage,
                label = label
            ),
            preferredPage = 0
        )
    }

    /** Przestawia ikonę w docku; pozostałe się rozsuwają. */
    fun moveDockSlot(state: LauncherState, slot: String, toIndex: Int): LauncherState {
        if (slot !in state.dockPackages) return state
        val rest = state.dockPackages - slot
        val index = toIndex.coerceIn(0, rest.size)
        return state.copy(dockPackages = rest.take(index) + slot + rest.drop(index))
    }

    /**
     * Przenosi aplikację albo folder z pulpitu do docka. W pełnym docku zamienia się miejscami
     * z ikoną na pozycji [index]: tamta trafia na zwolnione pole pulpitu.
     */
    fun moveHomeItemToDock(
        state: LauncherState,
        itemId: String,
        index: Int,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val item = state.items.find { it.id == itemId } ?: return state
        if (!item.isApp && !item.isFolder) return state
        val packages = if (item.isFolder) item.folderPackages else listOfNotNull(item.packageName)
        if (packages.any { it in collectDockAppPackages(state) }) return state

        val occupant = state.dockPackages.getOrNull(index.coerceIn(0, dockSlots(state.settings) - 1))
            ?.takeIf { state.dockPackages.size >= dockSlots(state.settings) }
        val (withItem, slot) = homeItemToSlot(state.copy(items = state.items.filterNot { it.id == itemId }), item)
        if (occupant == null) {
            val at = index.coerceIn(0, withItem.dockPackages.size)
            return withItem.copy(
                dockPackages = withItem.dockPackages.take(at) + slot + withItem.dockPackages.drop(at)
            )
        }
        val returned = slotToHomeItem(state, occupant, appsByPackage) ?: return state
        return withItem.copy(
            items = withItem.items + returned.copy(page = item.page, col = item.col, row = item.row),
            dockPackages = withItem.dockPackages.map { if (it == occupant) slot else it },
            dockFolders = withItem.dockFolders - occupant.dockFolderIdOrNull().orEmpty()
        )
    }

    /**
     * Przenosi ikonę z docka na wskazane pole pulpitu. Zajęte przez aplikację albo folder: zamieniają się
     * miejscami. Zajęte przez widżet: ikona trafia na najbliższe wolne miejsce.
     */
    fun moveDockSlotToHome(
        state: LauncherState,
        slot: String,
        page: Int,
        col: Int,
        row: Int,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        if (slot !in state.dockPackages) return state
        val moved = slotToHomeItem(state, slot, appsByPackage) ?: return state
        val cols = state.settings.gridCols
        val safeCol = col.coerceIn(0, cols - 1)
        val safeRow = row.coerceIn(0, GRID_ROWS - 1)
        val placed = moved.copy(page = page, col = safeCol, row = safeRow)
        val withoutFolder = state.copy(dockFolders = state.dockFolders - slot.dockFolderIdOrNull().orEmpty())
        val withoutSlot = withoutFolder.copy(dockPackages = state.dockPackages - slot)

        val occupant = state.items.find { other ->
            other.page == page && safeCol in other.col until other.col + spanCols(other, cols) &&
                safeRow in other.row until other.row + other.rowSpan
        }
        return when {
            occupant == null -> withoutSlot.copy(
                items = withoutSlot.items + placed,
                pageCount = maxOf(state.pageCount, page + 1)
            )
            occupant.isApp || occupant.isFolder -> {
                val (swapped, newSlot) = homeItemToSlot(withoutFolder, occupant)
                swapped.copy(
                    items = swapped.items.filterNot { it.id == occupant.id } + placed,
                    dockPackages = swapped.dockPackages.map { if (it == slot) newSlot else it }
                )
            }
            else -> addItem(withoutSlot, moved, preferredPage = page)
        }
    }

    private fun homeItemToSlot(state: LauncherState, item: HomeItem): Pair<LauncherState, String> {
        if (!item.isFolder) return state to item.packageName.orEmpty()
        val folder = DockFolder(
            id = "df_${UUID.randomUUID().toString().take(8)}",
            label = item.label,
            packages = item.folderPackages,
            isCoverFolder = item.isCoverFolder
        )
        return state.copy(dockFolders = state.dockFolders + (folder.id to folder)) to "$DOCK_FOLDER_PREFIX${folder.id}"
    }

    private fun slotToHomeItem(state: LauncherState, slot: String, appsByPackage: Map<String, AppInfo>): HomeItem? {
        val base = HomeItem(id = UUID.randomUUID().toString(), page = 0, col = 0, row = 0, label = "")
        val folderId = slot.dockFolderIdOrNull()
            ?: return base.copy(packageName = slot, label = appsByPackage[slot]?.label ?: slot.substringAfterLast('.'))
        val folder = state.dockFolders[folderId]?.takeIf { it.packages.isNotEmpty() } ?: return null
        return base.copy(
            label = folder.label,
            folderPackages = folder.packages,
            isCoverFolder = folder.isCoverFolder
        )
    }

    fun collectDockAppPackages(state: LauncherState): Set<String> = buildSet {
        state.dockPackages.forEach { slot ->
            val fid = slot.dockFolderIdOrNull()
            if (fid != null) {
                state.dockFolders[fid]?.packages?.let { addAll(it) }
            } else {
                add(slot)
            }
        }
    }

    fun convertDockAppToFolder(
        state: LauncherState,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): Pair<LauncherState, String?> {
        val idx = state.dockPackages.indexOf(appPackage)
        if (idx < 0) return state to null
        val folderId = "df_${UUID.randomUUID().toString().take(8)}"
        val appLabel = appsByPackage[appPackage]?.label ?: "Folder"
        val newFolder = DockFolder(
            id = folderId,
            label = appLabel,
            packages = listOf(appPackage),
            isCoverFolder = true
        )
        val newDock = state.dockPackages.toMutableList()
        newDock[idx] = "$DOCK_FOLDER_PREFIX$folderId"
        val updated = state.copy(
            dockPackages = newDock,
            dockFolders = state.dockFolders + (folderId to newFolder)
        )
        return updated to folderId
    }

    fun addAppToDockFolder(
        state: LauncherState,
        folderId: String,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val folder = state.dockFolders[folderId] ?: return state
        if (appPackage in folder.packages) return state
        var cleaned = state.copy(
            items = state.items.filterNot { it.isApp && it.packageName == appPackage },
            dockPackages = state.dockPackages.filterNot { it == appPackage },
            hiddenFromHomePackages = state.hiddenFromHomePackages - appPackage
        )
        val containingFolder = cleaned.items.find { it.isFolder && appPackage in it.folderPackages }
        if (containingFolder != null) {
            val remaining = containingFolder.folderPackages.filterNot { it == appPackage }
            cleaned = cleaned.copy(
                items = when {
                    remaining.isEmpty() -> cleaned.items.filterNot { it.id == containingFolder.id }
                    remaining.size == 1 -> {
                        val lastPkg = remaining.first()
                        val lastLabel = appsByPackage[lastPkg]?.label ?: lastPkg.substringAfterLast('.')
                        cleaned.items.map { item ->
                            if (item.id == containingFolder.id) {
                                item.copy(packageName = lastPkg, label = lastLabel, folderPackages = emptyList())
                            } else item
                        }
                    }
                    else -> cleaned.items.map { item ->
                        if (item.id == containingFolder.id) item.copy(folderPackages = remaining) else item
                    }
                }
            )
        }
        val updatedFolder = folder.copy(packages = folder.packages + appPackage)
        return cleaned.copy(dockFolders = cleaned.dockFolders + (folderId to updatedFolder))
    }

    fun removeAppFromDockFolder(
        state: LauncherState,
        folderId: String,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val folder = state.dockFolders[folderId] ?: return state
        if (appPackage !in folder.packages) return state
        val remaining = folder.packages.filterNot { it == appPackage }
        val slotKey = "$DOCK_FOLDER_PREFIX$folderId"
        var updated = when {
            remaining.isEmpty() -> state.copy(
                dockPackages = state.dockPackages.filterNot { it == slotKey },
                dockFolders = state.dockFolders - folderId
            )
            remaining.size == 1 -> {
                val onlyPkg = remaining.first()
                state.copy(
                    dockPackages = state.dockPackages.map { if (it == slotKey) onlyPkg else it },
                    dockFolders = state.dockFolders - folderId
                )
            }
            else -> state.copy(
                dockFolders = state.dockFolders + (folderId to folder.copy(packages = remaining))
            )
        }
        val label = appsByPackage[appPackage]?.label ?: appPackage.substringAfterLast('.')
        updated = addItem(
            state = updated,
            item = HomeItem(
                id = UUID.randomUUID().toString(),
                page = 0,
                col = 0,
                row = 0,
                packageName = appPackage,
                label = label
            ),
            preferredPage = 0
        )
        return updated
    }

    fun renameDockFolder(
        state: LauncherState,
        folderId: String,
        newName: String
    ): LauncherState {
        val folder = state.dockFolders[folderId] ?: return state
        val clean = newName.trim().ifEmpty { "Folder" }
        return state.copy(dockFolders = state.dockFolders + (folderId to folder.copy(label = clean)))
    }

    fun toggleDockCoverFolder(
        state: LauncherState,
        folderId: String
    ): LauncherState {
        val folder = state.dockFolders[folderId] ?: return state
        return state.copy(
            dockFolders = state.dockFolders + (folderId to folder.copy(isCoverFolder = !folder.isCoverFolder))
        )
    }

    fun dissolveDockFolder(
        state: LauncherState,
        folderId: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val folder = state.dockFolders[folderId] ?: return state
        val slotKey = "$DOCK_FOLDER_PREFIX$folderId"
        val firstPkg = folder.packages.firstOrNull()
        val newDock = if (firstPkg != null) {
            state.dockPackages.map { if (it == slotKey) firstPkg else it }
        } else {
            state.dockPackages.filterNot { it == slotKey }
        }
        var updated = state.copy(
            dockPackages = newDock,
            dockFolders = state.dockFolders - folderId
        )
        folder.packages.drop(1).forEach { pkg ->
            val label = appsByPackage[pkg]?.label ?: pkg.substringAfterLast('.')
            updated = addItem(
                state = updated,
                item = HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    col = 0,
                    row = 0,
                    packageName = pkg,
                    label = label
                ),
                preferredPage = 0
            )
        }
        return updated
    }

    fun isAppVisibleOnHome(state: LauncherState, appPackage: String): Boolean {
        if (appPackage in collectDockAppPackages(state)) return true
        return state.items.any { item ->
            (item.isApp && item.packageName == appPackage) ||
                (item.isFolder && appPackage in item.folderPackages)
        }
    }

    fun removeAppFromHome(
        state: LauncherState,
        appPackage: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        var newItems = state.items.filterNot { it.isApp && it.packageName == appPackage }
        var newDock = state.dockPackages.filterNot { it == appPackage }
        val newDockFolders = state.dockFolders.toMutableMap()
        state.dockFolders.forEach { (fid, df) ->
            if (appPackage in df.packages) {
                val rem = df.packages.filterNot { it == appPackage }
                val slotKey = "$DOCK_FOLDER_PREFIX$fid"
                when {
                    rem.isEmpty() -> {
                        newDock = newDock.filterNot { it == slotKey }
                        newDockFolders.remove(fid)
                    }
                    rem.size == 1 -> {
                        newDock = newDock.map { if (it == slotKey) rem.first() else it }
                        newDockFolders.remove(fid)
                    }
                    else -> newDockFolders[fid] = df.copy(packages = rem)
                }
            }
        }

        // Also remove from any folder if present
        newItems = newItems.mapNotNull { item ->
            if (item.isFolder && appPackage in item.folderPackages) {
                val remaining = item.folderPackages.filterNot { it == appPackage }
                when {
                    remaining.isEmpty() -> null
                    remaining.size == 1 -> {
                        val lastPkg = remaining.first()
                        val lastLabel = appsByPackage[lastPkg]?.label ?: lastPkg.substringAfterLast('.')
                        item.copy(
                            packageName = lastPkg,
                            label = lastLabel,
                            folderPackages = emptyList()
                        )
                    }
                    else -> item.copy(folderPackages = remaining)
                }
            } else {
                item
            }
        }

        // Pusta strona znika osobno (DropEmptyPages). Zabrana tutaj spod palca przerzucała na Bibliotekę.
        return state.copy(
            items = newItems,
            dockPackages = newDock,
            dockFolders = newDockFolders,
            hiddenFromHomePackages = state.hiddenFromHomePackages + appPackage
        )
    }

    /** Zdejmuje z pulpitu jeden element: aplikację, folder albo widżet. Aplikacje zostają w Bibliotece. */
    fun removeHomeItem(state: LauncherState, itemId: String): LauncherState {
        val item = state.items.find { it.id == itemId } ?: return state
        val packages = if (item.isFolder) item.folderPackages else listOfNotNull(item.packageName)
        return hideRemoved(state.copy(items = state.items - item), packages)
    }

    /** Jak wyżej, dla aplikacji albo folderu z docka. */
    fun removeDockSlot(state: LauncherState, slot: String): LauncherState {
        if (slot !in state.dockPackages) return state
        val folderId = slot.dockFolderIdOrNull()
        val packages = if (folderId != null) state.dockFolders[folderId]?.packages.orEmpty() else listOf(slot)
        return hideRemoved(
            state.copy(
                dockPackages = state.dockPackages - slot,
                dockFolders = state.dockFolders - folderId.orEmpty()
            ),
            packages
        )
    }

    /** Aplikacja, która ma na pulpicie jeszcze drugą ikonę, nie jest ukryta. */
    private fun hideRemoved(state: LauncherState, packages: List<String>): LauncherState = state.copy(
        hiddenFromHomePackages = state.hiddenFromHomePackages + packages.filterNot { isAppVisibleOnHome(state, it) }
    )

    fun addAppToHomeFromLibrary(
        state: LauncherState,
        app: AppInfo,
        preferredPage: Int = 0
    ): LauncherState {
        val unhidden = state.copy(
            hiddenFromHomePackages = state.hiddenFromHomePackages - app.packageName
        )
        if (isAppVisibleOnHome(unhidden, app.packageName)) {
            return unhidden
        }
        val targetPage = preferredPage.coerceIn(0, (unhidden.pageCount - 1).coerceAtLeast(0))
        return addItem(
            state = unhidden,
            item = HomeItem(
                id = UUID.randomUUID().toString(),
                page = targetPage,
                col = 0,
                row = 0,
                packageName = app.packageName,
                label = app.label
            ),
            preferredPage = targetPage
        )
    }

    private fun collectPackagesFromItems(items: List<HomeItem>): Set<String> = buildSet {
        items.forEach { item ->
            if (item.isApp && item.packageName != null) add(item.packageName)
            if (item.isFolder) addAll(item.folderPackages)
        }
    }

    fun clearPageToLibrary(
        state: LauncherState,
        pageIndex: Int
    ): LauncherState {
        val removedItems = state.items.filter { it.page == pageIndex }
        if (removedItems.isEmpty()) return state

        val remainingItems = state.items.filterNot { it.page == pageIndex }
        val removedPkgs = collectPackagesFromItems(removedItems)
        val stillVisible = buildSet {
            addAll(collectDockAppPackages(state))
            addAll(collectPackagesFromItems(remainingItems))
        }
        val newlyHidden = removedPkgs - stillVisible

        return state.copy(
            items = remainingItems,
            hiddenFromHomePackages = state.hiddenFromHomePackages + newlyHidden
        )
    }

    fun deletePageToLibrary(
        state: LauncherState,
        pageIndex: Int
    ): LauncherState {
        if (state.pageCount <= 1) {
            return clearPageToLibrary(state, 0)
        }
        val safePage = pageIndex.coerceIn(0, state.pageCount - 1)
        val removedItems = state.items.filter { it.page == safePage }
        val shiftedItems = state.items
            .filterNot { it.page == safePage }
            .map { item ->
                if (item.page > safePage) item.copy(page = item.page - 1) else item
            }

        val removedPkgs = collectPackagesFromItems(removedItems)
        val stillVisible = buildSet {
            addAll(collectDockAppPackages(state))
            addAll(collectPackagesFromItems(shiftedItems))
        }
        val newlyHidden = removedPkgs - stillVisible
        val newPageCount = (state.pageCount - 1).coerceAtLeast(1)

        return state.copy(
            items = shiftedItems,
            pageCount = newPageCount,
            focusProfiles = FocusProfileEngine.followPages(state.focusProfiles) { page ->
                when {
                    page == safePage -> null
                    page > safePage -> page - 1
                    else -> page
                }
            },
            hiddenFromHomePackages = state.hiddenFromHomePackages + newlyHidden
        )
    }

    /** Strony, na których nic nie ma. Pierwsza zostaje zawsze, bo prowadzi do niej przycisk domu. */
    fun emptyPages(state: LauncherState): List<Int> {
        val used = state.items.mapTo(HashSet()) { it.page }
        return (1 until state.pageCount).filter { it !in used }
    }

    /** Zdejmuje te z podanych stron, które są puste, a następne zsuwa na ich miejsce. */
    fun dropEmptyPages(state: LauncherState, pages: Collection<Int>): LauncherState =
        emptyPages(state).filter { it in pages }.asReversed().fold(state, ::deletePageToLibrary)

    fun keepOnlyFirstPage(state: LauncherState): LauncherState {
        val removedItems = state.items.filter { it.page > 0 }
        val keptItems = state.items.filter { it.page == 0 }
        val removedPkgs = collectPackagesFromItems(removedItems)
        val stillVisible = buildSet {
            addAll(collectDockAppPackages(state))
            addAll(collectPackagesFromItems(keptItems))
        }
        val newlyHidden = removedPkgs - stillVisible

        return state.copy(
            items = keptItems,
            pageCount = 1,
            focusProfiles = FocusProfileEngine.followPages(state.focusProfiles) { page -> page.takeIf { it == 0 } },
            hiddenFromHomePackages = state.hiddenFromHomePackages + newlyHidden
        )
    }

    fun restoreAllHiddenAppsToHome(
        state: LauncherState,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        if (state.hiddenFromHomePackages.isEmpty()) return state
        // Ukryte („Ukryj”) i zablokowane („Zablokuj”) zostają tam, gdzie są — przywracamy tylko
        // aplikacje zdjęte zwykłym „Usuń z ekranu głównego”.
        val keepHidden = state.hiddenFromHomePackages.filter {
            it in state.hiddenLockedPackages || it in state.hiddenAppPackages
        }.toSet()
        var current = state.copy(hiddenFromHomePackages = keepHidden)
        (state.hiddenFromHomePackages - keepHidden)
            .mapNotNull { appsByPackage[it] }
            .sortedBy { it.label.lowercase() }
            .forEach { app ->
                if (!isAppVisibleOnHome(current, app.packageName)) {
                    current = addItem(
                        state = current,
                        item = HomeItem(
                            id = UUID.randomUUID().toString(),
                            page = (current.pageCount - 1).coerceAtLeast(0),
                            col = 0,
                            row = 0,
                            packageName = app.packageName,
                            label = app.label
                        ),
                        preferredPage = (current.pageCount - 1).coerceAtLeast(0)
                    )
                }
            }
        return current
    }

    fun toggleAppLock(
        state: LauncherState,
        packageName: String
    ): LauncherState {
        val updated = if (packageName in state.lockedPackages) {
            state.lockedPackages - packageName
        } else {
            state.lockedPackages + packageName
        }
        return state.copy(lockedPackages = updated)
    }

    fun hideAndLockApp(
        state: LauncherState,
        packageName: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val removedFromHome = removeAppFromHome(state, packageName, appsByPackage)
        return removedFromHome.copy(
            dockPackages = removedFromHome.dockPackages.filterNot { it == packageName },
            hiddenFromHomePackages = removedFromHome.hiddenFromHomePackages + packageName,
            hiddenLockedPackages = removedFromHome.hiddenLockedPackages + packageName,
            // Zablokowanie „przenosi” z folderu Ukryte do Zablokowane.
            hiddenAppPackages = removedFromHome.hiddenAppPackages - packageName
        )
    }

    /** Ukrywa aplikację bez blokady: znika z pulpitu, Docka i kart Biblioteki, trafia do karty „Ukryte”. */
    fun hideApp(
        state: LauncherState,
        packageName: String,
        appsByPackage: Map<String, AppInfo>
    ): LauncherState {
        val removedFromHome = removeAppFromHome(state, packageName, appsByPackage)
        return removedFromHome.copy(
            dockPackages = removedFromHome.dockPackages.filterNot { it == packageName },
            hiddenFromHomePackages = removedFromHome.hiddenFromHomePackages + packageName,
            hiddenAppPackages = removedFromHome.hiddenAppPackages + packageName
        )
    }

    /** Przywraca ukrytą (bez blokady) aplikację do Biblioteki; na pulpit dodaje się ją osobno. */
    fun showApp(state: LauncherState, packageName: String): LauncherState =
        state.copy(hiddenAppPackages = state.hiddenAppPackages - packageName)

    fun unhideApp(
        state: LauncherState,
        packageName: String
    ): LauncherState {
        return state.copy(
            hiddenLockedPackages = state.hiddenLockedPackages - packageName,
            lockedPackages = state.lockedPackages - packageName
        )
    }

    fun swapHomePages(
        state: LauncherState,
        pageA: Int,
        pageB: Int
    ): LauncherState {
        if (pageA == pageB || pageA !in 0 until state.pageCount || pageB !in 0 until state.pageCount) {
            return state
        }
        val swappedItems = state.items.map { item ->
            when (item.page) {
                pageA -> item.copy(page = pageB)
                pageB -> item.copy(page = pageA)
                else -> item
            }
        }
        return state.copy(
            items = swappedItems,
            focusProfiles = FocusProfileEngine.followPages(state.focusProfiles) { page ->
                when (page) {
                    pageA -> pageB
                    pageB -> pageA
                    else -> page
                }
            }
        )
    }

    fun syncInstalledApps(
        state: LauncherState,
        installedApps: List<AppInfo>
    ): LauncherState {
        val installedByPkg = installedApps.associateBy { it.packageName }
        val cleanHiddenLocked = state.hiddenLockedPackages.filter { it in installedByPkg }.toSet()
        val cleanLocked = state.lockedPackages.filter { it in installedByPkg }.toSet()
        val cleanDockFolders = mutableMapOf<String, DockFolder>()
        val cleanDock = mutableListOf<String>()
        for (slot in state.dockPackages) {
            if (cleanDock.size >= dockSlots(state.settings)) break
            val fid = slot.dockFolderIdOrNull()
            if (fid != null) {
                val df = state.dockFolders[fid] ?: continue
                val validPkgs = df.packages.filter { it in installedByPkg && it !in cleanHiddenLocked }.distinct()
                when {
                    validPkgs.isEmpty() -> Unit
                    validPkgs.size == 1 && df.packages.size > 1 -> {
                        val only = validPkgs.first()
                        if (only !in cleanDock) cleanDock.add(only)
                    }
                    else -> {
                        cleanDockFolders[fid] = df.copy(packages = validPkgs)
                        if (slot !in cleanDock) cleanDock.add(slot)
                    }
                }
            } else if (slot in installedByPkg && slot !in cleanHiddenLocked && slot !in cleanDock) {
                cleanDock.add(slot)
            }
        }

        val cleanItems = state.items.mapNotNull { item ->
            when {
                item.isWidget -> item
                item.isFolder -> {
                    val validPkgs = item.folderPackages
                        .filter { it in installedByPkg && it !in cleanHiddenLocked }
                        .distinct()
                    when {
                        validPkgs.isEmpty() -> null
                        validPkgs.size == 1 && item.folderPackages.size > 1 -> {
                            val onlyPkg = validPkgs.first()
                            item.copy(
                                packageName = onlyPkg,
                                label = installedByPkg[onlyPkg]?.label ?: item.label,
                                folderPackages = emptyList()
                            )
                        }
                        else -> item.copy(folderPackages = validPkgs)
                    }
                }
                item.packageName != null && item.packageName in installedByPkg && item.packageName !in cleanHiddenLocked -> {
                    item.copy(label = installedByPkg[item.packageName]!!.label)
                }
                else -> null
            }
        }

        val placedPackages = buildSet {
            cleanDock.forEach { slot ->
                val fid = slot.dockFolderIdOrNull()
                if (fid != null) {
                    cleanDockFolders[fid]?.packages?.let { addAll(it) }
                } else {
                    add(slot)
                }
            }
            cleanItems.forEach { item ->
                item.packageName?.let { add(it) }
                addAll(item.folderPackages)
            }
        }

        val cleanHidden = state.hiddenFromHomePackages
            .filter { it in installedByPkg && it !in placedPackages }
            .toMutableSet()
        cleanHidden.addAll(cleanHiddenLocked)

        var synced = state.copy(
            items = cleanItems,
            dockPackages = cleanDock,
            dockFolders = cleanDockFolders,
            pageCount = maxOf(state.pageCount, (cleanItems.maxOfOrNull { it.page } ?: 0) + 1),
            hiddenFromHomePackages = cleanHidden,
            lockedPackages = cleanLocked,
            hiddenLockedPackages = cleanHiddenLocked,
            hiddenAppPackages = state.hiddenAppPackages.filter { it in installedByPkg }.toSet()
        )

        val hasExistingLayout = cleanItems.isNotEmpty() || cleanDock.isNotEmpty()

        installedApps
            .filterNot { it.packageName in placedPackages || it.packageName in cleanHiddenLocked }
            .forEach { app ->
                if (app.packageName in cleanHidden) {
                    // Explicitly hidden from Home Screen -> stays in App Library only
                    return@forEach
                }
                if (synced.settings.newAppsToLibraryOnly && hasExistingLayout) {
                    cleanHidden.add(app.packageName)
                    return@forEach
                }
                synced = addItem(
                    state = synced,
                    item = HomeItem(
                        id = UUID.randomUUID().toString(),
                        page = (synced.pageCount - 1).coerceAtLeast(0),
                        col = 0,
                        row = 0,
                        packageName = app.packageName,
                        label = app.label
                    ),
                    preferredPage = (synced.pageCount - 1).coerceAtLeast(0)
                )
            }

        return synced.copy(hiddenFromHomePackages = cleanHidden)
    }
}
