package app.nivert.launcher

import androidx.annotation.StringRes
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Wyszukiwarka Search i pole wyszukiwania LiquidSearchField (wydzielone z AppListScreen.kt).

private enum class SearchFilter(@StringRes private val labelRes: Int) {
    ALL(R.string.all_2),
    FREQUENT(R.string.frequent),
    CATEGORIES(R.string.categories);

    val label: String get() = str(labelRes)
}

/** Tyle aplikacji stoi nad poleceniami i kontaktami, reszta pod nimi. */
private const val APPS_FIRST = 5

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchDialog(
    apps: List<AppInfo>,
    usageCounts: Map<String, Int>,
    settings: LauncherSettings,
    hasContactsAccess: Boolean,
    onRequestContactsAccess: () -> Unit,
    onOpenSettings: () -> Unit,
    onExecuteSystemCommand: (SearchSystemCommand) -> Unit = {},
    onDismiss: () -> Unit,
    onLaunchApp: (String) -> Unit,
    smartSuggestions: List<Pair<AppInfo, SuggestionReason>> = emptyList(),
    /** Fokus wysuwa klawiaturę, więc podczas wysuwania palcem może poczekać do końca gestu. */
    takesFocus: Boolean = true,
    onFocused: () -> Unit = {},
    /** Klawiatura jest w ruchu za palcem, więc jej chwilowa wysokość nic nie znaczy. */
    keyboardMoves: () -> Boolean = { false },
    /** Miejsce zostawione po klawiaturze, która właśnie zjeżdża. */
    keptSpace: () -> Int = { 0 },
    isOpen: Boolean = true,
    /** false = okno czeka gotowe poza ekranem: bez sieci i bez reagowania na klawiaturę innych okien. */
    onScreen: Boolean = true,
    cardModifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(SearchFilter.ALL) }
    var matchingContacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    val resultsList = rememberLazyListState()
    var dismissedContactsPrompt by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val surface = rememberWindowSurface(settings, densityBoost = 0.04f)

    var recentQueries by remember { mutableStateOf(SearchHistory.load(context)) }
    val initialNbp = remember { NbpCurrencyHub.getCachedRates(context) }
    var nbpRates by remember { mutableStateOf(initialNbp.first) }
    var nbpDate by remember { mutableStateOf(initialNbp.second) }

    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        val refreshed = NbpCurrencyHub.refreshIfNeeded(context)
        nbpRates = refreshed.first
        nbpDate = refreshed.second
    }

    val mathResult = remember(query) {
        if (MathEvaluator.looksLikeMathExpression(query)) {
            MathEvaluator.evaluate(query)
        } else {
            null
        }
    }

    val conversionResult = remember(query, mathResult, nbpRates, nbpDate) {
        if (mathResult != null) null else UnitCurrencyConverter.evaluate(query, nbpRates, nbpDate)
    }

    val matchedCommands = remember(query, mathResult, conversionResult) {
        if (mathResult != null || conversionResult != null) emptyList()
        else SearchCommandMatcher.match(query)
    }

    val matchesLiquidSettings = remember(matchedCommands) {
        SearchSystemCommand.SETTINGS in matchedCommands
    }

    val matchingApps = remember(apps, query, usageCounts) {
        if (query.isBlank()) {
            apps
        } else {
            val q = query.trim()
            apps.mapNotNull { app ->
                val score = SearchMatcher.scoreMatch(q, app.label, categoryTitle(app.category), app.systemLabel)
                if (score > 0) app to score else null
            }
                .sortedWith(
                    compareByDescending<Pair<AppInfo, Int>> { it.second }
                        .thenByDescending { usageCounts[it.first.packageName] ?: 0 }
                )
                .map { it.first }
        }
    }

    val flatResults = remember(matchingApps, activeFilter, usageCounts) {
        when (activeFilter) {
            SearchFilter.ALL -> matchingApps.take(24)
            SearchFilter.FREQUENT -> matchingApps
                .sortedByDescending { usageCounts[it.packageName] ?: 0 }
                .take(24)
            SearchFilter.CATEGORIES -> matchingApps
        }
    }

    val groupedResults = remember(matchingApps, usageCounts) {
        matchingApps
            .groupBy { it.category }
            .toList()
            .sortedBy { it.first }
            .map { (cat, list) ->
                cat to list.sortedByDescending { usageCounts[it.packageName] ?: 0 }
            }
    }

    var autoLaunchedPkg by remember { mutableStateOf<String?>(null) }

    // Do pojawienia się klawiatury trzymamy dla niej miejsce, żeby karta nie wjechała cała i nie została ucięta.
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val orientation = LocalConfiguration.current.orientation
    val knownKeyboard = remember(orientation) { KeyboardHeight.forOrientation(orientation) }
    var waitsForKeyboard by remember { mutableStateOf(true) }
    val reservedBottom by animateIntAsState(
        targetValue = if (waitsForKeyboard) knownKeyboard else 0,
        animationSpec = tween(200),
        label = "keyboardSpace"
    )
    LaunchedEffect(ime, density, orientation, onScreen) {
        if (!onScreen) return@LaunchedEffect
        snapshotFlow { if (keyboardMoves()) 0 else ime.getBottom(density) }.collectLatest { bottom ->
            if (bottom > 0) {
                if (bottom >= knownKeyboard) waitsForKeyboard = false
                delay(250)
                waitsForKeyboard = false
                KeyboardHeight.remember(bottom, orientation)
            }
        }
    }
    LaunchedEffect(isOpen) {
        if (isOpen) {
            delay(900)
            waitsForKeyboard = false
        }
    }

    // Okno czekające poza ekranem nie może wziąć fokusu: klawiatura wyskakiwała wtedy na pulpicie.
    val focusNow = takesFocus && onScreen
    LaunchedEffect(focusNow) {
        if (focusNow) {
            focusRequester.requestFocus()
            onFocused()
        }
    }

    // Lista trzyma się aplikacji, która była na górze, więc lepsze wyniki lądowały ponad widoczną częścią.
    fun showResults(newQuery: String = query, filter: SearchFilter = activeFilter) {
        if (newQuery != query || filter != activeFilter) resultsList.requestScrollToItem(0)
        query = newQuery
        activeFilter = filter
    }

    LaunchedEffect(query, hasContactsAccess) {
        val trimmed = query.trim()
        val found = if (hasContactsAccess && trimmed.length >= 2 && mathResult == null) {
            ContactsRepository.searchContacts(context, trimmed, limit = 4)
        } else {
            emptyList()
        }
        // Bez pasujących aplikacji kontakty dochodzą na samą górę. Kto zdążył już przewinąć, zostaje na swoim miejscu.
        if (found != matchingContacts && !resultsList.canScrollBackward) resultsList.requestScrollToItem(0)
        matchingContacts = found
    }

    LaunchedEffect(query, matchingApps, matchingContacts, mathResult, matchesLiquidSettings, settings.searchAutoLaunch) {
        val trimmed = query.trim()
        if (
            settings.searchAutoLaunch &&
            trimmed.isNotEmpty() &&
            mathResult == null &&
            conversionResult == null &&
            matchedCommands.isEmpty() &&
            matchingContacts.isEmpty() &&
            matchingApps.size == 1
        ) {
            val single = matchingApps.first()
            if (autoLaunchedPkg != single.packageName) {
                delay(300L)
                autoLaunchedPkg = single.packageName
                onDismiss()
                onLaunchApp(single.packageName)
            }
        } else {
            autoLaunchedPkg = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .silentClick(onDismiss)
            .statusBarsPadding()
            .navigationBarsPadding()
            .windowInsetsPadding(ime.union(WindowInsets(bottom = maxOf(reservedBottom, keptSpace()))))
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = cardModifier
                .fillMaxWidth()
                .windowGlass(28.dp, settings, surface, register = false)
                .keepsTaps()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    LiquidSearchField(
                        query = query,
                        onQueryChange = { showResults(it) },
                        placeholder = str(R.string.apps_50_eur_10_miles_work),
                        onSubmit = {
                            val trimmed = query.trim()
                            if (trimmed.length >= 2) {
                                recentQueries = SearchHistory.record(context, trimmed)
                            }
                            when {
                                mathResult != null -> {
                                    ClipboardHelper.copyText(context, str(R.string.calculation_result), mathResult)
                                }
                                conversionResult != null -> {
                                    ClipboardHelper.copyText(context, str(R.string.conversion_result), conversionResult.outputValue)
                                }
                                matchedCommands.isNotEmpty() && flatResults.isEmpty() -> {
                                    val cmd = matchedCommands.first()
                                    onDismiss()
                                    if (cmd == SearchSystemCommand.SETTINGS) onOpenSettings()
                                    else onExecuteSystemCommand(cmd)
                                }
                                else -> {
                                    val topApp = if (activeFilter == SearchFilter.CATEGORIES) {
                                        groupedResults.firstOrNull()?.second?.firstOrNull()
                                    } else {
                                        flatResults.firstOrNull()
                                    }
                                    if (topApp != null) {
                                        onDismiss()
                                        onLaunchApp(topApp.packageName)
                                    } else if (trimmed.isNotEmpty()) {
                                        onDismiss()
                                        SystemActions.searchGoogle(context, trimmed)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.focusProperties { canFocus = onScreen }.focusRequester(focusRequester)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = str(R.string.cancel),
                    color = LiquidColors.ink(alpha = 0.85f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { onDismiss() }
                )
            }

            // Live Calculator Card
            if (mathResult != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(1.dp, LiquidColors.inkLine(alpha = 0.50f), RoundedCornerShape(18.dp))
                        .clickable {
                            ClipboardHelper.copyText(context, str(R.string.calculation_result), mathResult)
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str(R.string.calculator_tap_to_copy),
                            color = LiquidColors.ink(alpha = 0.58f),
                            fontSize = 9.sp,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "= $mathResult",
                            color = LiquidColors.Ink,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Light,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.ink(alpha = 0.22f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = str(R.string.copy),
                            color = LiquidColors.Ink,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (conversionResult != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LiquidColors.Accent.copy(alpha = 0.16f))
                        .border(1.dp, LiquidColors.AccentLight.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .clickable {
                            recentQueries = SearchHistory.record(context, query)
                            ClipboardHelper.copyText(context, str(R.string.converter), conversionResult.outputValue)
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${conversionResult.categoryLabel} • ${conversionResult.inputLabel}",
                            color = LiquidColors.AccentText,
                            fontSize = 9.sp,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "= ${conversionResult.outputValue}",
                            color = LiquidColors.Ink,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Light,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.ink(alpha = 0.22f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(text = str(R.string.copy), color = LiquidColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (query.isBlank() && smartSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                SmartSuggestionsRow(
                    suggestions = smartSuggestions,
                    settings = settings,
                    iconSize = 50.dp,
                    onLaunchApp = { pkg ->
                        onDismiss()
                        onLaunchApp(pkg)
                    }
                )
            }

            if (query.isBlank() && recentQueries.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = str(R.string.recent_searches),
                        color = LiquidColors.ink(alpha = 0.50f),
                        fontSize = 9.5.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = str(R.string.clear),
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 10.5.sp,
                        modifier = Modifier.clickable {
                            SearchHistory.clear(context)
                            recentQueries = emptyList()
                        }
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    recentQueries.forEach { past ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(LiquidColors.ink(alpha = 0.12f))
                                .border(0.75.dp, LiquidColors.inkLine(alpha = 0.28f), RoundedCornerShape(50))
                                .clickable { showResults(past) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = past,
                                color = LiquidColors.ink(alpha = 0.90f),
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (!ActiveTheme.isFlat) {
                Box(modifier = Modifier.padding(top = 12.dp, bottom = 10.dp)) {
                    GlassSegments(
                        options = SearchFilter.entries.map { it.label },
                        selectedIndex = activeFilter.ordinal,
                        onSelect = { showResults(filter = SearchFilter.entries[it]) }
                    )
                }
            } else Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp)
            ) {
                SearchFilter.entries.forEach { tab ->
                    val selected = activeFilter == tab
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) LiquidColors.ink(alpha = 0.26f)
                                else LiquidColors.ink(alpha = 0.08f)
                            )
                            .border(
                                width = if (selected) 1.1.dp else 0.7.dp,
                                color = if (selected) LiquidColors.inkLine(alpha = 0.85f)
                                else LiquidColors.inkLine(alpha = 0.24f),
                                shape = RoundedCornerShape(50)
                            )
                            .clickable { showResults(filter = tab) }
                            .padding(vertical = 7.dp)
                    ) {
                        Text(
                            text = tab.label,
                            color = LiquidColors.Ink,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }

            LazyColumn(
                state = resultsList,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .scrollFade(resultsList),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Aplikacje są zawsze na górze, a polecenia i kontakty zaraz pod najlepszymi z nich.
                fun LazyListScope.others() {
                    items(matchedCommands, key = { "command_${it.name}" }) { command ->
                        SearchCommandRow(command) {
                            recentQueries = SearchHistory.record(context, query)
                            onDismiss()
                            if (command == SearchSystemCommand.SETTINGS) onOpenSettings() else onExecuteSystemCommand(command)
                        }
                    }
                    if (matchingContacts.isNotEmpty()) {
                        item(key = "contacts_header") {
                            Text(
                                text = str(R.string.contacts, matchingContacts.size),
                                color = LiquidColors.ink(alpha = 0.55f),
                                fontSize = 10.sp,
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 4.dp)
                            )
                        }
                        items(matchingContacts, key = { "contact_${it.id}" }) { SearchContactRow(it, onDismiss) }
                    } else if (!hasContactsAccess && !dismissedContactsPrompt && query.trim().length >= 2 && mathResult == null) {
                        item(key = "contacts_prompt") {
                            ContactsPrompt(onAllow = onRequestContactsAccess, onClose = { dismissedContactsPrompt = true })
                        }
                    }
                }

                if (activeFilter == SearchFilter.CATEGORIES) {
                    groupedResults.forEach { (category, catApps) ->
                        item(key = "cat_$category") {
                            Text(
                                text = "${categoryTitle(category).uppercase()} (${catApps.size})",
                                color = LiquidColors.ink(alpha = 0.55f),
                                fontSize = 10.sp,
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp)
                            )
                        }
                        items(catApps, key = { "${category}_${it.packageName}" }) { app ->
                            SearchAppRow(
                                app = app,
                                usageCount = usageCounts[app.packageName] ?: 0,
                                showCategory = false,
                                showUsage = false,
                                settings = settings,
                                onClick = {
                                    onDismiss()
                                    onLaunchApp(app.packageName)
                                }
                            )
                        }
                    }
                    others()
                } else {
                    fun LazyListScope.appRows(shown: List<AppInfo>) = items(shown, key = { it.packageName }) { app ->
                        SearchAppRow(
                            app = app,
                            usageCount = usageCounts[app.packageName] ?: 0,
                            showCategory = activeFilter == SearchFilter.ALL,
                            showUsage = activeFilter == SearchFilter.FREQUENT,
                            settings = settings,
                            onClick = {
                                onDismiss()
                                onLaunchApp(app.packageName)
                            }
                        )
                    }
                    appRows(flatResults.take(APPS_FIRST))
                    others()
                    appRows(flatResults.drop(APPS_FIRST))
                }

                // Google Web Search tile
                val cleanQuery = query.trim()
                if (cleanQuery.isNotEmpty() && mathResult == null) {
                    item(key = "google_search_tile") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(LiquidColors.ink(alpha = 0.14f))
                                .border(0.9.dp, LiquidColors.inkLine(alpha = 0.40f), RoundedCornerShape(16.dp))
                                .clickable {
                                    onDismiss()
                                    SystemActions.searchGoogle(context, cleanQuery)
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            LiquidIcon(LiquidIconKind.GLOBE, size = 17.dp)
                            Text(
                                text = str(R.string.search_google, cleanQuery),
                                color = LiquidColors.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(text = "↗", color = LiquidColors.ink(alpha = 0.78f), fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchAppRow(
    app: AppInfo,
    usageCount: Int,
    showCategory: Boolean,
    showUsage: Boolean,
    settings: LauncherSettings,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 7.dp)
    ) {
        LiquidIconSquircle(
            app = app,
            fallbackLabel = app.label,
            size = 40.dp,
            settings = settings,
            showBadge = false
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showCategory) {
                Text(
                    text = categoryTitle(app.category),
                    color = LiquidColors.ink(alpha = 0.52f),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        if (showUsage && usageCount > 0) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LiquidColors.ink(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "×$usageCount",
                    color = LiquidColors.ink(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun LiquidSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(LiquidColors.ink(alpha = 0.14f))
            .border(1.dp, GlassStyle.rimBrush, RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        LiquidIcon(
            kind = LiquidIconKind.SEARCH,
            size = 16.dp,
            tint = LiquidColors.ink(alpha = 0.76f),
            modifier = Modifier.padding(end = 8.dp)
        )
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    color = LiquidColors.ink(alpha = 0.58f),
                    fontSize = 14.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 15.sp),
                cursorBrush = SolidColor(LiquidColors.Ink),
                keyboardOptions = KeyboardOptions(
                    imeAction = if (onSubmit != null) ImeAction.Go else ImeAction.Search
                ),
                keyboardActions = KeyboardActions(
                    onGo = { onSubmit?.invoke() },
                    onSearch = { onSubmit?.invoke() }
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clickable { onQueryChange("") }
                    .padding(start = 8.dp)
            ) {
                LiquidIcon(LiquidIconKind.CLOSE, size = 13.dp)
            }
        }
    }
}
