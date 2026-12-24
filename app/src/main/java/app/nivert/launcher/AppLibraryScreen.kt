package app.nivert.launcher

import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppLibraryPage(
    apps: List<AppInfo>,
    usageCounts: Map<String, Int>,
    hiddenLockedPackages: Set<String>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    /** Czy to ta strona jest teraz przed użytkownikiem. */
    isCurrent: Boolean,
    /** Czy launcher akurat się rusza, więc nie ma miejsca na dodatkową pracę. */
    isBusy: () -> Boolean,
    onLaunchApp: (String) -> Unit,
    onAppLongPress: (String, Rect?) -> Unit,
    onExpandCategory: (AppLibraryCategory) -> Unit,
    onOpenHiddenFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    categoryOrder: List<String> = emptyList(),
    hiddenCategories: Set<String> = emptySet(),
    isEditMode: Boolean = false,
    onSetEditMode: (Boolean) -> Unit = {},
    onUpdateLayout: (order: List<String>, hidden: Set<String>) -> Unit = { _, _ -> },
    /** Własna kolejność aplikacji w kategoriach (id kategorii → pakiety). */
    appOrder: Map<String, List<String>> = emptyMap(),
    onResetLayout: () -> Unit = {},
    /** Ukryte bez blokady: nie ma ich w kartach ani na liście A–Z, są w karcie „Ukryte”. */
    hiddenAppPackages: Set<String> = emptySet(),
    /** Inteligentne sugestie (pora, kontekst, sekwencje); puste = najczęściej używane. */
    smartSuggestions: List<AppInfo> = emptyList()
) {
    BackHandler(enabled = isEditMode) { onSetEditMode(false) }
    var isListMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val glassPalette = LocalGlassPalette.current

    val pullToListThresholdPx = with(density) { 54.dp.toPx() }
    val pullToCategoriesThresholdPx = with(density) { 78.dp.toPx() }

    val categoriesPullConnection = remember(pullToListThresholdPx) {
        object : NestedScrollConnection {
            var accumulatedPull = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !isListMode) {
                    accumulatedPull += available.y
                    if (accumulatedPull >= pullToListThresholdPx) {
                        accumulatedPull = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isListMode = true
                    }
                } else if (available.y < 0f) {
                    accumulatedPull = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                accumulatedPull = 0f
                return Velocity.Zero
            }
        }
    }

    val listPullBackConnection = remember(pullToCategoriesThresholdPx) {
        object : NestedScrollConnection {
            var accumulatedPull = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && isListMode && searchQuery.isEmpty()) {
                    accumulatedPull += available.y
                    if (accumulatedPull >= pullToCategoriesThresholdPx) {
                        accumulatedPull = 0f
                        keyboardController?.hide()
                        isListMode = false
                    }
                } else if (available.y < 0f) {
                    accumulatedPull = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                accumulatedPull = 0f
                return Velocity.Zero
            }
        }
    }
    val tiltState = LocalTiltState.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }

    val visibleApps = remember(apps, hiddenLockedPackages, hiddenAppPackages) {
        if (hiddenLockedPackages.isEmpty() && hiddenAppPackages.isEmpty()) apps
        else apps.filterNot { it.packageName in hiddenLockedPackages || it.packageName in hiddenAppPackages }
    }
    val plainHiddenCategory = remember(apps, hiddenAppPackages, hiddenLockedPackages) {
        AppLibraryCategory(
            id = "cat_hidden_plain",
            title = str(R.string.hidden),
            apps = apps
                .filter { it.packageName in hiddenAppPackages && it.packageName !in hiddenLockedPackages }
                .sortedBy { it.label.lowercase() }
        )
    }
    val hiddenCount = remember(apps, hiddenLockedPackages) {
        if (hiddenLockedPackages.isEmpty()) 0
        else apps.count { it.packageName in hiddenLockedPackages }
    }

    val autoCategories = remember(visibleApps, usageCounts, smartSuggestions, appOrder) {
        buildAppLibraryCategories(visibleApps, usageCounts, smartSuggestions).map { category ->
            val order = appOrder[category.id]
            if (order == null || !category.canReorderApps) category
            else category.copy(apps = LibraryLayout.arrange(category.apps, { it.packageName }, order, emptySet(), includeHidden = true))
        }
    }
    // Kolejność i ukrycie kart ustawione przez użytkownika (tryb edycji pokazuje też ukryte).
    val categories = remember(autoCategories, categoryOrder, hiddenCategories, isEditMode) {
        LibraryLayout.arrange(autoCategories, { it.id }, categoryOrder, hiddenCategories, includeHidden = isEditMode)
    }

    val cardsAhead = remember { ReadyCards() }
    val reorder = rememberGridReorder(key = Unit, source = categoryOrder, grid = rememberLazyGridState(prefetchStrategy = cardsAhead))
    val shownCategories = reorder.arrange(categories) { it.id }
    LaunchedEffect(cardsAhead, reorder.isActive) { if (reorder.isActive) cardsAhead.forget() }
    val latestIsBusy by rememberUpdatedState(isBusy)
    LaunchedEffect(cardsAhead, reorder) {
        cardsAhead.prepare { latestIsBusy() || reorder.grid.isScrollInProgress || reorder.isActive }
    }

    val filteredAlphaApps = remember(visibleApps, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            visibleApps
        } else {
            visibleApps.filter {
                it.label.contains(q, ignoreCase = true) ||
                    categoryTitle(it.category).contains(q, ignoreCase = true)
            }
        }
    }

    val groupedAlphaApps = remember(filteredAlphaApps) {
        filteredAlphaApps
            .groupBy { app ->
                val ch = app.label.trim().firstOrNull()?.uppercaseChar()
                if (ch != null && ch.isLetter()) ch.toString() else "#"
            }
            .let { LetterRules.sorted(it) }
    }

    // Pager trzyma stronę złożoną obok pulpitu, więc porzucone szukanie samo by się nie skończyło.
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            searchQuery = ""
            isListMode = false
        }
    }

    LaunchedEffect(isListMode) {
        if (isListMode) {
            try {
                focusRequester.requestFocus()
            } catch (e: Exception) {
                Log.w("Nivert/AppLibrary", "Nieoczekiwany błąd operacji", e)
            }
        }
    }

    val lensOn = LocalLiquidLens.current && lensSupported()
    val lensSurface = rememberLensSurface()
    val bottomSpace = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    // Z soczewką karty przejeżdżają pod paskiem, bez niej lista zaczyna się dopiero pod nim.
    val listModifier = Modifier
        .fillMaxSize()
        .padding(top = if (lensOn) 0.dp else PAGE_HEADER)
    val listPadding = PaddingValues(top = if (lensOn) PAGE_HEADER else 0.dp, bottom = bottomSpace)
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Pasek wyszukiwania na górze ("Biblioteka aplikacji")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .zIndex(1f)
                .fillMaxWidth()
                .padding(top = 6.dp)
        ) {
            if (isEditMode) {
                LibraryEditHeader(settings = settings, onDone = { onSetEditMode(false) })
            } else if (!isListMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(PAGE_PILL)
                            .then(lensSurface.glass("pasek"))
                            .wallpaperRim(PAGE_PILL / 2, water = true)
                            .clip(RoundedCornerShape(50))
                            .background(backdrop)
                            .background(fill)
                            .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                            .lightGlassEdge(RoundedCornerShape(50), glass)
                            .border(1.1.dp, rim, RoundedCornerShape(50))
                            .clickable { isListMode = true }
                            .padding(horizontal = 18.dp)
                    ) {
                        LiquidIcon(
                            kind = LiquidIconKind.SEARCH,
                            size = 18.dp,
                            tint = LiquidColors.ink(alpha = 0.80f)
                        )
                        Spacer(modifier = Modifier.width(9.dp))
                        Text(
                            text = str(R.string.app_library),
                            color = LiquidColors.ink(alpha = 0.86f),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    listOf(
                        Triple(str(R.string.edit_library), LiquidIconKind.PENCIL) { onSetEditMode(true) },
                        Triple(str(R.string.nivert_settings), LiquidIconKind.SETTINGS) { onOpenSettings() }
                    ).forEach { (label, icon, open) ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(PAGE_PILL)
                                .then(lensSurface.glass(label))
                                .wallpaperRim(PAGE_PILL / 2, water = true)
                                .clip(CircleShape)
                                .background(backdrop)
                                .background(fill)
                                .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                                .lightGlassEdge(CircleShape, glass)
                                .border(1.1.dp, rim, CircleShape)
                                .clickable(onClickLabel = label, role = Role.Button) { open() }
                                .semantics { contentDescription = label }
                        ) {
                            LiquidIcon(kind = icon, size = 21.dp, tint = LiquidColors.ink(alpha = 0.90f))
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .height(PAGE_PILL)
                        .then(lensSurface.glass("pole"))
                        .wallpaperRim(PAGE_PILL / 2, water = true)
                        .clip(RoundedCornerShape(50))
                        .background(backdrop)
                        .background(fill)
                        .lightGlassEdge(RoundedCornerShape(50), glass)
                        .border(1.1.dp, rim, RoundedCornerShape(50))
                        .padding(horizontal = 16.dp)
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.SEARCH,
                        size = 16.dp,
                        tint = LiquidColors.ink(alpha = 0.80f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = str(R.string.search_the_library, apps.size),
                                color = LiquidColors.ink(alpha = 0.56f),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 15.sp),
                            cursorBrush = SolidColor(LiquidColors.Ink),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    filteredAlphaApps.firstOrNull()?.let { onLaunchApp(it.packageName) }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clickable { searchQuery = "" }
                                .padding(start = 6.dp)
                        ) {
                            LiquidIcon(LiquidIconKind.CLOSE, size = 13.dp, tint = LiquidColors.Ink)
                        }
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = str(R.string.cancel),
                    color = LiquidColors.ink(alpha = 0.90f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable {
                        searchQuery = ""
                        isListMode = false
                    }
                )
            }
        }

        if (isEditMode) {
            LibraryEditList(
                categories = categories,
                hiddenCategories = hiddenCategories,
                settings = settings,
                onMove = { id, delta ->
                    onUpdateLayout(LibraryLayout.move(categories.map { it.id }, id, delta), hiddenCategories)
                },
                onToggleHidden = { id ->
                    onUpdateLayout(categories.map { it.id }, LibraryLayout.toggleHidden(hiddenCategories, id))
                },
                onReset = onResetLayout,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = PAGE_HEADER)
            )
        } else if (!isListMode) {
            // Dwie kolumny kart z kategoriami
            CompositionLocalProvider(LocalRimSurface provides lensSurface) {
            LazyVerticalGrid(
                state = reorder.grid,
                userScrollEnabled = reorder.dragging == null,
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = listPadding,
                modifier = listModifier
                    .pageEdges(reorder.grid, lensSurface, PAGE_HEADER)
                    .nestedScroll(categoriesPullConnection)
                    // Przytrzymanie wolnego miejsca = tryb edycji (jak na pulpicie).
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSetEditMode(true)
                            }
                        )
                    }
            ) {
                items(shownCategories, key = { it.id }) { category ->
                    KeepCard { !reorder.isActive }
                    val isMoving = reorder.isMoving(category.id)
                    AppLibraryCategoryCard(
                        reorder = reorder,
                        onReorderStart = { reorder.start(category.id, shownCategories.map { it.id }) },
                        onReordered = { visibleOrder ->
                            val all = LibraryLayout.arrange(autoCategories, { it.id }, categoryOrder, hiddenCategories, includeHidden = true)
                            onUpdateLayout(LibraryLayout.mergeVisible(all.map { it.id }, visibleOrder), hiddenCategories)
                        },
                        onEditLibrary = { onSetEditMode(true) },
                        modifier = Modifier
                            .zIndex(if (isMoving) 10f else 0f)
                            .animateItem(
                                fadeInSpec = null,
                                // Tylko przy przeciąganiu: gotowa karta czeka poza ekranem w innym miejscu i leciałaby stamtąd.
                                placementSpec = if (isMoving || !reorder.isActive) null else spring(stiffness = Spring.StiffnessMediumLow),
                                fadeOutSpec = null
                            ),
                        category = category,
                        settings = settings,
                        liveDataMap = liveDataMap,
                        onLaunchApp = onLaunchApp,
                        onAppLongPress = onAppLongPress,
                        onExpandCategory = { onExpandCategory(category) }
                    )
                }
                if (plainHiddenCategory.apps.isNotEmpty()) {
                    item(key = "cat_hidden_plain") {
                        HiddenLibraryFolderCard(
                            hiddenCount = plainHiddenCategory.apps.size,
                            settings = settings,
                            title = str(R.string.hidden),
                            icon = LiquidIconKind.EYE_OFF,
                            onClick = { onExpandCategory(plainHiddenCategory) }
                        )
                    }
                }
                item(key = "cat_hidden_locked") {
                    HiddenLibraryFolderCard(
                        hiddenCount = hiddenCount,
                        settings = settings,
                        title = str(R.string.locked),
                        icon = LiquidIconKind.LOCK,
                        onClick = onOpenHiddenFolder
                    )
                }
            }
            }
        } else {
            // Alphabetical A–Z App List (all installed apps, including hidden from Home)
            val alphaList = rememberLazyListState()
            val rail = rememberLetterRail()
            val letters = remember(groupedAlphaApps) { groupedAlphaApps.map { it.first } }
            val letterStarts = remember(groupedAlphaApps) { LetterRules.starts(groupedAlphaApps.map { it.second.size }) }
            // Przy szukaniu lista jest krótka i pasek tylko by przeszkadzał.
            val showRail = searchQuery.isBlank() && letters.size >= 4
            var alphaPlace by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var railPlace by remember { mutableStateOf<LayoutCoordinates?>(null) }
            LazyColumn(
                state = alphaList,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = listPadding,
                modifier = Modifier
                    .onPlaced { alphaPlace = it }
                    .underLetterLens(rail)
                    .then(listModifier)
                    .padding(end = if (showRail) 14.dp else 0.dp)
                    .pageEdges(alphaList, lensSurface, PAGE_HEADER)
                    .nestedScroll(listPullBackConnection)
            ) {
                groupedAlphaApps.forEach { (letter, letterApps) ->
                    item(key = "lib_letter_$letter") {
                        Text(
                            text = letter,
                            color = LiquidColors.ink(alpha = 0.62f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp)
                        )
                    }
                    items(letterApps, key = { "lib_app_${it.packageName}" }) { app ->
                        AppLibraryAlphaRow(
                            app = app,
                            settings = settings,
                            badgeCount = liveDataMap[app.packageName]?.count ?: 0,
                            onClick = { onLaunchApp(app.packageName) },
                            onLongClick = { anchor -> onAppLongPress(app.packageName, anchor) }
                        )
                    }
                }
            }
            LetterBubble(rail, letters, settings)
            if (showRail) {
                LetterRail(
                    rail = rail,
                    letters = letters,
                    starts = letterStarts,
                    list = alphaList,
                    origin = {
                        val listAt = alphaPlace?.takeIf { it.isAttached }
                        val railAt = railPlace?.takeIf { it.isAttached }
                        if (listAt == null || railAt == null) Offset.Zero else listAt.localPositionOf(railAt, Offset.Zero)
                    },
                    onGrab = { keyboardController?.hide() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 14.dp)
                        .padding(top = PAGE_HEADER + 10.dp)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))
                        .padding(bottom = 16.dp)
                        .onPlaced { railPlace = it }
                )
            }
        }
    }
}

@Composable
private fun LibraryEditHeader(settings: LauncherSettings, onDone: () -> Unit) {
    val palette = LocalGlassPalette.current
    val fill = rememberGlassFillBrush(settings, palette)
    val backdrop = rememberWidgetBackdropColor(settings, palette)
    val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(PAGE_PILL)
    ) {
        Text(
            text = str(R.string.edit_library),
            color = LiquidColors.Ink,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .wallpaperRim(ROUND, water = true)
                .clip(RoundedCornerShape(50))
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(settings.glassFrost)
                .lightGlassEdge(RoundedCornerShape(50))
                .border(1.dp, rim, RoundedCornerShape(50))
                .clickable { onDone() }
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Text(text = str(R.string.done), color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Tyle, o ile ciemna jest sama strona obok pulpitu ([sceneryBackdrop]). */
private val SIDE_VEIL = Color(0xFF060910).copy(alpha = 0.40f)

/** Tryb edycji Biblioteki: lista kart kategorii ze strzałkami kolejności i przełącznikiem widoczności. */
@Composable
private fun LibraryEditList(
    categories: List<AppLibraryCategory>,
    hiddenCategories: Set<String>,
    settings: LauncherSettings,
    onMove: (String, Int) -> Unit,
    onToggleHidden: (String) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val fill = rememberGlassFillBrush(settings, palette)
    val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
    val glass = remember(fill, rim, settings.glassFrost) {
        SettingsGlass(groupFill = fill, groupRim = rim, frost = settings.glassFrost)
    }
    val scroll = rememberScrollState()
    val frame = remember { DropFrame(inWindow = false) }
    CompositionLocalProvider(LocalSettingsGlass provides glass) {
        WithGlassDrops(if (ActiveTheme.isLight) LightGlassTokens.Sheet.copy(alpha = 0.45f) else SIDE_VEIL, frame) { drops ->
        Column(
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = modifier
                .onGloballyPositioned { frame.window = it.findRootCoordinates() }
                .scrollFade(scroll, PAGE_FADE, pageBottomFade())
                .then(drops)
                .verticalScroll(scroll)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        ) {
            SettingsGroup(
                header = str(R.string.categories),
                footer = str(R.string.arrows_change_the_order_of_the)
            ) {
                categories.forEachIndexed { index, category ->
                    val isHidden = category.id in hiddenCategories
                    SettingsCustomRow {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .graphicsLayer { alpha = if (isHidden) 0.45f else 1f }
                            ) {
                                Text(
                                    text = category.title,
                                    color = LiquidColors.Ink,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isHidden) str(R.string.hidden_2) else strCount(R.plurals.apps, category.apps.size),
                                    color = SettingsTokens.Secondary,
                                    fontSize = 13.sp
                                )
                            }
                            LibraryEditIconButton(
                                icon = LiquidIconKind.ARROW_UP,
                                enabled = index > 0,
                                onClick = { onMove(category.id, -1) }
                            )
                            LibraryEditIconButton(
                                icon = LiquidIconKind.ARROW_UP,
                                rotation = 180f,
                                enabled = index < categories.lastIndex,
                                onClick = { onMove(category.id, 1) }
                            )
                            LibraryEditIconButton(
                                icon = if (isHidden) LiquidIconKind.EYE_OFF else LiquidIconKind.EYE_OPEN,
                                tint = if (isHidden) SettingsTokens.Secondary else LiquidColors.Accent,
                                onClick = { onToggleHidden(category.id) }
                            )
                        }
                    }
                }
            }
            SettingsGroup {
                SettingsActionRow(
                    label = str(R.string.restore_automatic_order),
                    onClick = onReset,
                    icon = LiquidIconKind.REFRESH
                )
            }
        }
        }
    }
}

@Composable
private fun LibraryEditIconButton(
    icon: LiquidIconKind,
    onClick: () -> Unit,
    rotation: Float = 0f,
    enabled: Boolean = true,
    tint: Color = LiquidColors.Ink
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .glassDrop(ROUND, depth = ICON_RIM, layer = 1)
            .clip(CircleShape)
            .background(LiquidColors.ink(alpha = if (enabled) 0.10f else 0.04f))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        LiquidIcon(
            kind = icon,
            size = 18.dp,
            tint = tint.copy(alpha = if (enabled) 0.95f else 0.30f),
            modifier = Modifier.rotate(rotation)
        )
    }
}

private fun buildAppLibraryCategories(
    apps: List<AppInfo>,
    usageCounts: Map<String, Int>,
    smartSuggestions: List<AppInfo> = emptyList()
): List<AppLibraryCategory> {
    if (apps.isEmpty()) return emptyList()
    val result = mutableListOf<AppLibraryCategory>()

    // 1. Sugestie: z modelu sugestii, a bez niego 4 najczęściej używane.
    val visiblePackages = apps.mapTo(HashSet()) { it.packageName }
    val smart = smartSuggestions.filter { it.packageName in visiblePackages }.take(4)
    val suggestions = if (smart.isNotEmpty()) smart else apps
        .sortedWith(
            compareByDescending<AppInfo> { usageCounts[it.packageName] ?: 0 }
                .thenByDescending { it.firstInstallTime }
                .thenBy { it.label.lowercase() }
        )
        .take(4)
    if (suggestions.isNotEmpty()) {
        result.add(
            AppLibraryCategory(
                id = "cat_suggestions",
                title = str(R.string.suggestions),
                apps = suggestions,
                isSuggestions = true
            )
        )
    }

    // 2. Ostatnio dodane (sorted by real system install time descending)
    val recentlyAdded = apps
        .sortedWith(
            compareByDescending<AppInfo> { it.firstInstallTime }
                .thenByDescending { usageCounts[it.packageName] ?: 0 }
        )
        .take(12)
    if (recentlyAdded.isNotEmpty()) {
        result.add(
            AppLibraryCategory(
                id = "cat_recent",
                title = str(R.string.recently_added),
                apps = recentlyAdded
            )
        )
    }

    // 3. Automatic categories grouped by AppInfo.category
    val grouped = apps
        .groupBy { it.category.ifBlank { "Inne" } }
        .map { (catName, catApps) ->
            val sortedApps = catApps.sortedWith(
                compareByDescending<AppInfo> { usageCounts[it.packageName] ?: 0 }
                    .thenBy { it.label.lowercase() }
            )
            val totalUsage = sortedApps.sumOf { usageCounts[it.packageName] ?: 0 }
            Triple(catName, sortedApps, totalUsage)
        }
        .sortedWith(
            compareByDescending<Triple<String, List<AppInfo>, Int>> { it.second.size >= 4 }
                .thenByDescending { it.third }
                .thenByDescending { it.second.size }
                .thenBy { it.first }
        )

    grouped.forEach { (catName, catApps, _) ->
        result.add(
            AppLibraryCategory(
                id = "cat_$catName",
                title = categoryTitle(catName),
                apps = catApps
            )
        )
    }

    return result
}

@Composable
private fun AppLibraryCategoryCard(
    category: AppLibraryCategory,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    onLaunchApp: (String) -> Unit,
    onAppLongPress: (String, Rect?) -> Unit,
    onExpandCategory: () -> Unit,
    reorder: GridReorder,
    onReorderStart: () -> Unit,
    onReordered: (List<String>) -> Unit,
    onEditLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardAnchor = rememberLayoutAnchor()
    val iconAnchors = remember { HashMap<String, LayoutAnchor>() }
    var isHeld by remember { mutableStateOf(false) }
    val liftScale by animateFloatAsState(
        targetValue = if (isHeld || reorder.dragging == category.id) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "libraryCardLift"
    )
    val glassPalette = LocalGlassPalette.current
    val tiltState = LocalTiltState.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }
    val cardShape = RoundedCornerShape(28.dp)

    val showMiniQuad = !category.isSuggestions && category.apps.size > 4
    val mainApps = if (showMiniQuad) category.apps.take(3) else category.apps.take(4)
    val miniApps = if (showMiniQuad) category.apps.drop(3).take(4) else emptyList()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .then(cardAnchor.modifier)
            // Cała karta to jeden gest: ruch przesuwa kartę, a puszczenie na ikonie otwiera menu tej aplikacji.
            .iconDrag(
                key = category.id,
                enabled = true,
                immediate = false,
                onHold = { isHeld = it },
                onMenu = { position ->
                    val point = cardAnchor.toRoot(position)
                    val icon = iconAnchors.entries.firstOrNull { (_, anchor) -> point != null && anchor.bounds?.contains(point) == true }
                    if (icon != null) onAppLongPress(icon.key, icon.value.bounds) else onEditLibrary()
                },
                onStart = onReorderStart,
                onDelta = { reorder.move(it) },
                onEnd = { dropped -> reorder.end(dropped)?.let(onReordered) }
            )
            .graphicsLayer {
                val shift = reorder.offsetOf(category.id)
                translationX = shift.x
                translationY = shift.y
                scaleX = liftScale
                scaleY = liftScale
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                // Podniesiona karta wisi nad tapetą, więc załamanie na ten czas gaśnie.
                .wallpaperRim(28.dp) { if (reorder.isMoving(category.id)) 0f else 1f - (liftScale - 1f) * 25f }
                .clip(cardShape)
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(glass.glassFrost)
                .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                .lightGlassEdge(cardShape, glass)
                .border(1.15.dp, rim, cardShape)
                .iconPicture()
                .padding(12.dp)
        ) {
            val slotGap = 10.dp
            val miniGap = 4.dp

            Column(
                verticalArrangement = Arrangement.spacedBy(slotGap),
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(slotGap),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    LibraryBigIconSlot(
                        app = mainApps.getOrNull(0),
                        settings = settings,
                        badgeCount = mainApps.getOrNull(0)?.let { liveDataMap[it.packageName]?.count ?: 0 } ?: 0,
                        onLaunchApp = onLaunchApp,
                        onAppLongPress = onAppLongPress,
                        anchors = iconAnchors,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    LibraryBigIconSlot(
                        app = mainApps.getOrNull(1),
                        settings = settings,
                        badgeCount = mainApps.getOrNull(1)?.let { liveDataMap[it.packageName]?.count ?: 0 } ?: 0,
                        onLaunchApp = onLaunchApp,
                        onAppLongPress = onAppLongPress,
                        anchors = iconAnchors,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(slotGap),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    LibraryBigIconSlot(
                        app = mainApps.getOrNull(2),
                        settings = settings,
                        badgeCount = mainApps.getOrNull(2)?.let { liveDataMap[it.packageName]?.count ?: 0 } ?: 0,
                        onLaunchApp = onLaunchApp,
                        onAppLongPress = onAppLongPress,
                        anchors = iconAnchors,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    if (showMiniQuad) {
                        val miniInteraction = remember { MutableInteractionSource() }
                        val miniPressed by miniInteraction.collectIsPressedAsState()
                        val miniScale by animateFloatAsState(
                            targetValue = if (miniPressed) 0.90f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "miniQuadScale"
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(miniGap),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = miniScale
                                    scaleY = miniScale
                                }
                                .clickable(
                                    interactionSource = miniInteraction,
                                    indication = null,
                                    onClick = onExpandCategory
                                )
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(miniGap),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            ) {
                                MiniLibraryIcon(miniApps.getOrNull(0), settings, Modifier.weight(1f).fillMaxHeight())
                                MiniLibraryIcon(miniApps.getOrNull(1), settings, Modifier.weight(1f).fillMaxHeight())
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(miniGap),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            ) {
                                MiniLibraryIcon(miniApps.getOrNull(2), settings, Modifier.weight(1f).fillMaxHeight())
                                MiniLibraryIcon(miniApps.getOrNull(3), settings, Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    } else {
                        LibraryBigIconSlot(
                            app = mainApps.getOrNull(3),
                            settings = settings,
                            badgeCount = mainApps.getOrNull(3)?.let { liveDataMap[it.packageName]?.count ?: 0 } ?: 0,
                            onLaunchApp = onLaunchApp,
                            onAppLongPress = onAppLongPress,
                            anchors = iconAnchors,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = category.title,
            style = TextStyle(
                color = LiquidColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                shadow = GlassStyle.labelShadow
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (!category.isSuggestions) onExpandCategory()
                }
                .padding(horizontal = 4.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryBigIconSlot(
    app: AppInfo?,
    settings: LauncherSettings,
    badgeCount: Int,
    onLaunchApp: (String) -> Unit,
    onAppLongPress: (String, Rect?) -> Unit,
    anchors: MutableMap<String, LayoutAnchor>,
    modifier: Modifier = Modifier
) {
    if (app == null) {
        Spacer(modifier = modifier)
        return
    }
    val interaction = remember(app.packageName) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "libIconPress"
    )

    val iconAnchor = rememberLayoutAnchor()
    DisposableEffect(app.packageName, iconAnchor) {
        anchors[app.packageName] = iconAnchor
        onDispose { if (anchors[app.packageName] === iconAnchor) anchors.remove(app.packageName) }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(iconAnchor.modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { onLaunchApp(app.packageName) }
            )
            // Dotykiem menu otwiera karta (iconDrag); to jest wejście dla czytników ekranu.
            .semantics {
                onLongClick(str(R.string.options)) {
                    onAppLongPress(app.packageName, iconAnchor.bounds)
                    true
                }
            }
    ) {
        LiquidIconSquircle(
            app = app,
            fallbackLabel = app.label,
            size = 64.dp,
            settings = settings,
            badgeCount = badgeCount,
            showBadge = true,
            lightweight = true,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun MiniLibraryIcon(
    app: AppInfo?,
    settings: LauncherSettings,
    modifier: Modifier = Modifier
) {
    if (app == null) {
        Spacer(modifier = modifier)
        return
    }
    LiquidIconSquircle(
        app = app,
        fallbackLabel = app.label,
        size = 28.dp,
        settings = settings,
        showBadge = false,
        lightweight = true,
        modifier = modifier
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppLibraryAlphaRow(
    app: AppInfo,
    settings: LauncherSettings,
    badgeCount: Int,
    onClick: () -> Unit,
    onLongClick: (Rect?) -> Unit
) {
    val rowAnchor = rememberLayoutAnchor()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(rowAnchor.modifier)
            .menuOnHold(key = app.packageName) { onLongClick(rowAnchor.bounds) }
            .clip(RoundedCornerShape(16.dp))
            .background(LiquidColors.ink(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        LiquidIconSquircle(
            app = app,
            fallbackLabel = app.label,
            size = 42.dp,
            settings = settings,
            badgeCount = badgeCount,
            showBadge = true,
            lightweight = true
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = categoryTitle(app.category),
                color = LiquidColors.ink(alpha = 0.56f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppLibraryCategoryOverlay(
    category: AppLibraryCategory,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    onDismiss: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onAppLongPress: (String, Rect?) -> Unit,
    isHiddenVault: Boolean = false,
    /** Zapis nowej kolejności aplikacji; null = kolejność w tej kategorii jest automatyczna. */
    onReorderApps: ((List<String>) -> Unit)? = null
) {
    val reorder = rememberGridReorder(key = category.id, source = category.apps)
    val shownApps = reorder.arrange(category.apps) { it.packageName }
    val surface = rememberWindowSurface(settings)

    WindowFrame(onDismiss, PaddingValues(horizontal = 22.dp, vertical = 22.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .keepsTaps()
        ) {
            Text(
                text = category.title,
                style = TextStyle(
                    color = LiquidColors.ScrimInk,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Light,
                    textAlign = TextAlign.Center,
                    shadow = GlassStyle.scrimShadow
                ),
                modifier = Modifier.padding(bottom = 14.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowGlass(32.dp, settings, surface)
                    .padding(18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = if (isHiddenVault) strCount(R.plurals.hidden_hold, category.apps.size) else if (onReorderApps != null) strCount(R.plurals.apps_drag, category.apps.size) else strCount(R.plurals.apps_menu, category.apps.size),
                        color = LiquidColors.ink(alpha = 0.68f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    CloseCircle(onDismiss, size = 28.dp, icon = 12.dp)
                }

                if (category.apps.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp, horizontal = 12.dp)
                    ) {
                        Text(
                            text = if (isHiddenVault) {
                                str(R.string.no_locked_apps_hold_any_icon)
                            } else {
                                str(R.string.no_apps_in_this_category)
                            },
                            color = LiquidColors.ink(alpha = 0.72f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                LazyVerticalGrid(
                    state = reorder.grid,
                    userScrollEnabled = reorder.dragging == null,
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(shownApps, key = { it.packageName }) { app ->
                        val id = app.packageName
                        val tileAnchor = rememberLayoutAnchor()
                        val isMoving = reorder.isMoving(id)
                        var isHeld by remember { mutableStateOf(false) }
                        val liftScale by animateFloatAsState(
                            targetValue = if (isHeld || reorder.dragging == id) 1.10f else 1f,
                            animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                            label = "libraryAppLift"
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .zIndex(if (isMoving) 10f else 0f)
                                .animateItem(
                                    fadeInSpec = null,
                                    placementSpec = if (isMoving) null else spring(stiffness = Spring.StiffnessMediumLow),
                                    fadeOutSpec = null
                                )
                                .then(tileAnchor.modifier)
                                .iconDrag(
                                    key = id,
                                    enabled = true,
                                    immediate = false,
                                    draggable = onReorderApps != null,
                                    onHold = { isHeld = it },
                                    onMenu = { onAppLongPress(id, tileAnchor.bounds) },
                                    onStart = { reorder.start(id, shownApps.map { it.packageName }) },
                                    onDelta = { reorder.move(it) },
                                    onEnd = { dropped -> reorder.end(dropped)?.let { onReorderApps?.invoke(it) } }
                                )
                                .graphicsLayer {
                                    val shift = reorder.offsetOf(id)
                                    translationX = shift.x
                                    translationY = shift.y
                                    scaleX = liftScale
                                    scaleY = liftScale
                                }
                                .clickable {
                                    onDismiss()
                                    onLaunchApp(id)
                                }
                                // Wejście do menu dla czytników ekranu.
                                .semantics {
                                    onLongClick(str(R.string.options)) {
                                        onAppLongPress(id, tileAnchor.bounds)
                                        true
                                    }
                                }
                        ) {
                            LiquidIconSquircle(
                                app = app,
                                fallbackLabel = app.label,
                                size = 60.dp,
                                settings = settings,
                                badgeCount = liveDataMap[app.packageName]?.count ?: 0,
                                showBadge = true
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = app.label,
                                color = LiquidColors.Ink,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun HiddenLibraryFolderCard(
    hiddenCount: Int,
    settings: LauncherSettings,
    title: String,
    icon: LiquidIconKind,
    onClick: () -> Unit
) {
    val glassPalette = LocalGlassPalette.current
    val tiltState = LocalTiltState.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) {
        glassPalette.cardRimBrush(glass)
    }
    val cardShape = RoundedCornerShape(28.dp)
    val ghostShape = settings.iconShape.toComposeShape()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .wallpaperRim(28.dp)
                .clip(cardShape)
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(glass.glassFrost)
                .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled)
                .lightGlassEdge(cardShape, glass)
                .border(1.1.dp, rim, cardShape)
                .clickable { onClick() }
                .padding(14.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                repeat(2) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        repeat(2) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(ghostShape)
                                    .background(LiquidColors.ink(alpha = 0.11f))
                                    .border(0.6.dp, LiquidColors.inkLine(alpha = 0.20f), ghostShape)
                            )
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0E131D).copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                ) {
                    LiquidIcon(icon, size = 20.dp, tint = Color.White)
                }
                if (hiddenCount > 0) {
                    Text(
                        text = "$hiddenCount",
                        color = LiquidColors.ink(alpha = 0.78f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = title,
            style = TextStyle(
                color = LiquidColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                shadow = GlassStyle.labelShadow
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(horizontal = 4.dp)
        )
    }
}

/** Aplikacja przenoszona do innej kategorii i to, co arkusz o niej pokazuje. */
class LibraryMove(
    val packageName: String,
    val app: AppInfo?,
    val currentCategory: String?,
    val hasOverride: Boolean,
    val choices: List<String>
)

/**
 * Arkusz „Przenieś do kategorii” (z menu aplikacji w Bibliotece). Wybór zapisuje ręczne przypisanie;
 * „Automatyczna” albo wybranie kategorii systemowej usuwa je.
 */
@Composable
fun LibraryCategoryPickerSheet(
    move: LibraryMove?,
    settings: LauncherSettings,
    onPick: (packageName: String, category: String?) -> Unit,
    onDismiss: () -> Unit
) {
    // Ostatnie dane zostają na czas animacji zamykania.
    val last = remember { arrayOfNulls<LibraryMove>(1) }
    if (move != null) last[0] = move

    BackHandler(enabled = move != null) { onDismiss() }

    androidx.compose.animation.AnimatedVisibility(
        visible = move != null,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
    ) {
        val shown = last[0] ?: return@AnimatedVisibility
        val palette = LocalGlassPalette.current
        val fill = rememberGlassFillBrush(settings, palette)
        val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
        val surface = remember(settings.glassDarkness, palette) {
            // Biblioteka pod tym arkuszem nie jest rozmyta, więc jej napisy musi zasłonić samo szkło.
            palette.overlaySurfaceColor(settings).let { if (ActiveTheme.isFlat) it else it.copy(alpha = maxOf(it.alpha, 0.84f)) }
        }
        val glass = remember(fill, rim, settings.glassFrost) {
            SettingsGlass(groupFill = fill, groupRim = rim, frost = settings.glassFrost)
        }
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .silentClick(onDismiss)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 48.dp, bottom = 10.dp)
        ) {
            CompositionLocalProvider(LocalSettingsGlass provides glass) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowGlass(32.dp, settings, surface, flatShine = false)
                        .keepsTaps()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = str(R.string.move_to_category),
                            color = LiquidColors.Ink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = shown.app?.label ?: shown.packageName,
                            color = SettingsTokens.Secondary,
                            fontSize = 14.sp
                        )
                    }
                    SettingsGroup {
                        SettingsCheckRow(
                            label = str(R.string.automatic),
                            subtitle = shown.app?.category?.let { str(R.string.system_category, categoryTitle(it)) },
                            selected = !shown.hasOverride,
                            onClick = { onPick(shown.packageName, null) }
                        )
                    }
                    SettingsGroup(header = str(R.string.categories)) {
                        shown.choices.forEach { category ->
                            SettingsCheckRow(
                                label = categoryTitle(category),
                                selected = shown.hasOverride && category == shown.currentCategory,
                                onClick = { onPick(shown.packageName, category) }
                            )
                        }
                    }
                }
            }
        }
    }
}
