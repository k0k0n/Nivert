package app.nivert.launcher

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Ustawienia Nivert: ekran główny z grupami i podstrony (nawigacja w głąb),
// zbudowane z klocków SettingsKit.kt na wspólnym materiale Płynne szkło launchera.

data class SettingsDialogState(
    val settings: LauncherSettings,
    val currentPageIndex: Int,
    val pageCount: Int,
    val hasNotificationAccess: Boolean,
    val hasPostNotificationsAccess: Boolean,
    val hasContactsAccess: Boolean,
    val hasCalendarAccess: Boolean,
    val hiddenFromHomeCount: Int,
    val lockedAppsCount: Int,
    val hiddenLockedAppsCount: Int,
    val hiddenAppsCount: Int = 0,
    val installedIconPacks: List<InstalledIconPack>,
    val customPresets: List<AppearancePreset>,
    val focusProfiles: List<FocusProfile> = defaultFocusProfiles(),
    val activeProfileId: String = FOCUS_PROFILE_NORMAL_ID,
    val autoProfileScheduleEnabled: Boolean = false,
    val hasPreMigrationBackup: Boolean = false,
    val autoBackupStatus: AutoBackupStatus = AutoBackupStatus(),
    val isRunningAutoBackup: Boolean = false
)

data class SettingsDialogActions(
    val onDismiss: () -> Unit,
    val onUpdateSettings: (LauncherSettings) -> Unit,
    val onKeepOnlyFirstPage: () -> Unit,
    val onClearCurrentPage: () -> Unit,
    val onDeleteCurrentPage: () -> Unit,
    val onCompactLayout: () -> Unit,
    val onSortByUsage: () -> Unit,
    val onGroupByCategory: () -> Unit,
    val onSortAlphabetically: () -> Unit,
    val onSearchCity: (String) -> Unit,
    val onDetectGps: () -> Unit,
    val onOpenHomeSettings: () -> Unit,
    val onOpenNotificationSettings: () -> Unit,
    val onRequestContactsAccess: () -> Unit,
    val onRequestCalendarAccess: () -> Unit,
    val onRestoreHiddenApps: () -> Unit,
    val onRequestPostNotifications: () -> Unit,
    val onOpenWhatsNew: () -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
    val onApplyPreset: (AppearancePreset) -> Unit,
    val onSaveCustomPreset: (String) -> Unit,
    val onDeleteCustomPreset: (String) -> Unit,
    val onPickPhotoWidgetImages: () -> Unit,
    val onPickGlassWallpaper: () -> Unit = {},
    val onClearPhotoWidgetAlbum: () -> Unit,
    val onSelectFocusProfile: (String) -> Unit = {},
    val onEditFocusProfile: (FocusProfile) -> Unit = {},
    val onToggleAutoProfileSchedule: (Boolean) -> Unit = {},
    val onRestorePreMigrationBackup: () -> Unit = {},
    val onDiscardPreMigrationBackup: () -> Unit = {},
    val onToggleAutoBackup: (Boolean) -> Unit = {},
    val onPickAutoBackupFolder: () -> Unit = {},
    val onRunAutoBackupNow: () -> Unit = {}
)

private enum class SettingsRoute(val title: String) {
    ROOT("Ustawienia"),
    UPDATES("Aktualizacje"),
    THEME("Motyw"),
    APPEARANCE("Wygląd"),
    ICONS("Ikony"),
    GRID("Siatka i etykiety"),
    PAGES("Pulpit i strony"),
    FOCUS("Profile skupienia"),
    LIBRARY("Biblioteka aplikacji"),
    SMART("Sugestie i wyspa"),
    WIDGETS("Widżety"),
    WEATHER("Pogoda"),
    PHOTOS("Zdjęcia na widżecie"),
    SEARCH("Wyszukiwarka"),
    GESTURES("Gesty"),
    PRIVACY("Prywatność i biometria"),
    BACKUP("Kopia zapasowa"),
    DIAGNOSTICS("Diagnostyka")
}

/** Słowa, po których szukajka na ekranie głównym znajduje podstronę. */
private val settingsSearchKeywords: Map<SettingsRoute, String> = mapOf(
    SettingsRoute.UPDATES to "ota github wersja aktualizacja pobierz zainstaluj co nowego zmiany zgłoś błąd kod źródłowy licencja prywatność",
    SettingsRoute.THEME to "motyw płynne szkło soczewka załamana tapeta w szkle zdjęcie kropla paleta klasyczny barwy mat rozmycie krycie jasny ciemny przezroczystość kart docka jak system systemowy tryb kolory z tapety zaokrąglenie styl całego launchera",
    SettingsRoute.APPEARANCE to "preset szkło wyrazistość przezroczystość pryzmat refrakcja tapeta adaptacja pasek nawigacji pełny ekran animacja ruch przewijanie długi tekst",
    SettingsRoute.ICONS to "ikony paczka icon pack styl kolor ciemny barwione kształt rozmiar efekt 3d żyroskop wypukłość odcień",
    SettingsRoute.GRID to "siatka kolumny układ etykiety podpisy",
    SettingsRoute.PAGES to "strony pulpit usuń wyczyść sortuj alfabetycznie foldery luki porządek",
    SettingsRoute.FOCUS to "profile skupienia focus harmonogram praca",
    SettingsRoute.LIBRARY to "biblioteka aplikacji nowe aplikacje ukryte skróty",
    SettingsRoute.SMART to "sugestie inteligentne podpowiedzi wyspa aktywności muzyka minutnik połączenie nawigacja historia",
    SettingsRoute.WIDGETS to "widżety powiadomienia muzyka kalendarz inteligentny stos uprawnienia",
    SettingsRoute.WEATHER to "pogoda miasto gps lokalizacja open-meteo",
    SettingsRoute.PHOTOS to "zdjęcia album ramka widżet zdjęć",
    SettingsRoute.SEARCH to "wyszukiwarka szukaj wyszukiwanie kontakty auto uruchamianie",
    SettingsRoute.GESTURES to "gesty przesunięcie w górę w dół",
    SettingsRoute.PRIVACY to "prywatność biometria odcisk ukryte zablokowane",
    SettingsRoute.BACKUP to "kopia zapasowa backup eksport import nivertbackup aes automatyczna folder przywróć",
    SettingsRoute.DIAGNOSTICS to "diagnostyka błąd crash log raport"
)

private fun foldForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

@Composable
fun LauncherSettingsDialog(
    dialogState: SettingsDialogState,
    actions: SettingsDialogActions,
    openAppearanceFirst: Boolean = false
) {
    val settings = dialogState.settings
    val onDismiss = actions.onDismiss
    val context = LocalContext.current
    // route = strona logiczna; shownSub = podstrona, która jest narysowana (zostaje w trakcie
    // animacji powrotu). pageProgress 0 = lista główna, 1 = podstrona; gesty sterują nim na żywo.
    var route by rememberSaveable {
        mutableStateOf(if (openAppearanceFirst) SettingsRoute.APPEARANCE else SettingsRoute.ROOT)
    }
    var shownSub by rememberSaveable {
        mutableStateOf(if (openAppearanceFirst) SettingsRoute.APPEARANCE else null)
    }
    val pageProgress = remember { Animatable(if (route != SettingsRoute.ROOT) 1f else 0f) }
    val navScope = rememberCoroutineScope()
    val navHaptics = rememberLiquidHaptics()
    var confirmRequest by remember { mutableStateOf<SettingsConfirmRequest?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val rootScroll = rememberScrollState()
    val otaState by OtaHub.state.collectAsState()

    LaunchedEffect(Unit) {
        OtaHub.refreshInstalledVersion(context)
    }

    val navigateTo: (SettingsRoute) -> Unit = { target ->
        shownSub = target
        route = target
        navScope.launch { pageProgress.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
    }
    val navigateBack: () -> Unit = {
        route = SettingsRoute.ROOT
        navScope.launch {
            pageProgress.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
            if (route == SettingsRoute.ROOT) shownSub = null
        }
    }

    // Arkusz potwierdzenia ma pierwszeństwo przed powrotem do listy.
    BackHandler(enabled = confirmRequest != null) { confirmRequest = null }

    // Systemowy gest wstecz (Android 14+ z przewidywanym powrotem): podstrona jedzie za palcem.
    // Na starszych wersjach flow kończy się od razu i działa jak zwykły BackHandler.
    PredictiveBackHandler(enabled = confirmRequest == null && route != SettingsRoute.ROOT) { progress ->
        try {
            progress.collect { event -> pageProgress.snapTo(1f - event.progress) }
            navHaptics.tick()
            navigateBack()
        } catch (cancelled: CancellationException) {
            navScope.launch { pageProgress.animateTo(1f, tween(220)) }
            throw cancelled
        }
    }

    val glassPalette = LocalGlassPalette.current
    val fill = rememberGlassFillBrush(settings, glassPalette)
    val surface = remember(settings.glassDarkness, glassPalette) {
        glassPalette.tonal?.surface ?: glassPalette.classic?.page ?: glassPalette.overlaySurfaceColor(settings, densityBoost = 0.06f)
    }
    val rim = remember(settings.prismGlassEnabled, glassPalette) {
        glassPalette.prismaticRimBrush(settings.prismGlassEnabled)
    }
    val settingsGlass = remember(fill, rim, settings.glassFrost) {
        SettingsGlass(groupFill = fill, groupRim = rim, frost = settings.glassFrost)
    }
    // Ustawienia to pływająca karta: zaokrąglona ze wszystkich stron, z marginesem od krawędzi ekranu.
    val density = LocalDensity.current
    val smallTitleAlpha by remember {
        derivedStateOf {
            val start = with(density) { 28.dp.toPx() }
            val span = with(density) { 30.dp.toPx() }
            ((rootScroll.value - start) / span).coerceIn(0f, 1f)
        }
    }

    CompositionLocalProvider(
        LocalSettingsGlass provides settingsGlass,
        LocalSettingsConfirm provides { request -> confirmRequest = request }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .silentClick(onDismiss)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowGlass(32.dp, settings, surface, clear = false, flatShine = false)
                    .keepsTaps()
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 8.dp)
                        .size(width = 38.dp, height = 5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.35f))
                )

                SettingsTopBar(
                    sub = shownSub,
                    progress = pageProgress.value,
                    rootTitleAlpha = smallTitleAlpha,
                    onBack = navigateBack,
                    onDone = onDismiss
                )

                // Nawigacja: podstrona wjeżdża z prawej, lista główna cofa się o 30% pod spód
                // i lekko ciemnieje. Przesunięcie w prawo po podstronie (gdziekolwiek, poza suwakami
                // i przewijanymi wierszami, które same zużywają gest) cofa ją za palcem.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (route == SettingsRoute.ROOT || confirmRequest != null) return@awaitEachGesture
                                val slop = viewConfiguration.touchSlop
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val tracker = VelocityTracker()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                var dragging = false
                                var startX = down.position.x
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    if (!dragging) {
                                        if (change.isConsumed) return@awaitEachGesture
                                        val dx = change.position.x - down.position.x
                                        val dy = change.position.y - down.position.y
                                        if (abs(dy) > slop && abs(dy) > abs(dx)) return@awaitEachGesture
                                        if (dx < -slop) return@awaitEachGesture
                                        if (dx > slop && dx > abs(dy) * 1.5f) {
                                            dragging = true
                                            startX = change.position.x
                                        } else {
                                            continue
                                        }
                                    }
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val offset = (change.position.x - startX).coerceAtLeast(0f)
                                    navScope.launch { pageProgress.snapTo(1f - offset / width) }
                                }
                                if (dragging) {
                                    val velocity = tracker.calculateVelocity().x
                                    if (velocity > 900f || pageProgress.value < 0.6f) {
                                        navHaptics.tick()
                                        navigateBack()
                                    } else {
                                        navScope.launch { pageProgress.animateTo(1f, tween(240)) }
                                    }
                                }
                            }
                        }
                ) {
                    val progress = pageProgress.value
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = -size.width * 0.3f * progress
                                // Po pełnym wejściu podstrony lista znika (szkło jest półprzezroczyste).
                                alpha = 1f - progress
                            }
                            .drawWithContent {
                                drawContent()
                                if (progress > 0.001f) {
                                    drawRect(Color.Black.copy(alpha = 0.22f * progress))
                                }
                            }
                    ) {
                        SettingsPageColumn(scroll = rootScroll) {
                            SettingsRootPage(
                                dialogState = dialogState,
                                actions = actions,
                                otaState = otaState,
                                searchQuery = searchQuery,
                                onSearchChange = { searchQuery = it },
                                onNavigate = navigateTo
                            )
                        }
                    }
                    shownSub?.let { sub ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationX = size.width * (1f - progress) }
                                .drawBehind {
                                    // W ruchu podstrona ma własne szkło i cień przy lewej krawędzi;
                                    // na miejscu tło znika, żeby nie dublować szkła karty.
                                    val cover = ((1f - progress) * 3f).coerceIn(0f, 1f)
                                    if (cover > 0f) {
                                        drawRect(surface.copy(alpha = surface.alpha * cover))
                                        val shadow = 18.dp.toPx()
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                0f to Color.Transparent,
                                                1f to Color.Black.copy(alpha = 0.28f * cover),
                                                startX = -shadow,
                                                endX = 0f
                                            ),
                                            topLeft = androidx.compose.ui.geometry.Offset(-shadow, 0f),
                                            size = Size(shadow, size.height)
                                        )
                                    }
                                }
                                // Pochłania dotyk, żeby nie przechodził do listy pod spodem.
                                .keepsTaps()
                        ) {
                            key(sub) {
                                SettingsPageColumn(scroll = rememberScrollState()) {
                                    SettingsSubPage(sub, dialogState, actions, otaState)
                                }
                            }
                        }
                    }
                }
            }

            SettingsConfirmSheet(request = confirmRequest, onDismiss = { confirmRequest = null })
        }
    }
}

@Composable
private fun SettingsTopBar(
    sub: SettingsRoute?,
    progress: Float,
    rootTitleAlpha: Float,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 12.dp)
    ) {
        if (sub != null && progress > 0.01f) {
            SettingsGlassBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer { alpha = progress }
            )
        }
        TopBarTitle(
            text = SettingsRoute.ROOT.title,
            alpha = rootTitleAlpha * (1f - progress),
            modifier = Modifier.align(Alignment.Center)
        )
        if (sub != null) {
            TopBarTitle(
                text = sub.title,
                alpha = progress,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (progress < 0.99f) {
            SettingsGlassPill(
                onClick = onDone,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer { alpha = 1f - progress }
            ) {
                Text(text = "Gotowe", color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TopBarTitle(text: String, alpha: Float, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = LiquidColors.ink(alpha = alpha.coerceIn(0f, 1f)),
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        // Miejsce na okrągły przycisk powrotu (42 dp + margines), żeby tytuł nigdy na niego nie wchodził.
        modifier = modifier.padding(horizontal = 60.dp)
    )
}

@Composable
private fun SettingsPageColumn(
    scroll: ScrollState,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(26.dp),
        modifier = Modifier
            .fillMaxSize()
            .scrollFadeEdges(scroll)
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        content = content
    )
}

/**
 * Miękkie wygaszanie treści przy górnej i dolnej krawędzi.
 * Górne pojawia się dopiero po przewinięciu, dolne znika na końcu listy. Rysowane w warstwie
 * offscreen z BlendMode.DstIn, więc działa na szkle bez dodatkowego tła.
 */
private fun Modifier.scrollFadeEdges(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        val top = (scroll.value / fade).coerceIn(0f, 1f)
        if (top > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 1f - top),
                    1f to Color.Black,
                    startY = 0f,
                    endY = fade
                ),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn
            )
        }
        val remaining = (scroll.maxValue - scroll.value).toFloat()
        val bottom = (remaining / fade).coerceIn(0f, 1f)
        if (bottom > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Black.copy(alpha = 1f - bottom),
                    startY = size.height - fade,
                    endY = size.height
                ),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fade),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn
            )
        }
    }

// ---------------------------------------------------------------- Ekran główny

@Composable
private fun SettingsRootPage(
    dialogState: SettingsDialogState,
    actions: SettingsDialogActions,
    otaState: OtaUiState,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onNavigate: (SettingsRoute) -> Unit
) {
    val context = LocalContext.current
    val settings = dialogState.settings
    val hasOtaBadge = otaState.status == OtaStatus.UPDATE_AVAILABLE ||
        otaState.status == OtaStatus.READY_TO_INSTALL
    val hasCrash = remember { !CrashLog.getLastCrash(context).isNullOrBlank() }
    val presetName = currentPresetName(settings, dialogState.customPresets)
    val profileName = dialogState.focusProfiles.firstOrNull { it.id == dialogState.activeProfileId }?.name

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Ustawienia",
            color = LiquidColors.Ink,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
        SettingsSearchField(query = searchQuery, onQueryChange = onSearchChange)
    }

    val query = foldForSearch(searchQuery.trim())
    if (query.isNotEmpty()) {
        val matches = SettingsRoute.entries.filter { r ->
            r != SettingsRoute.ROOT &&
                (foldForSearch(r.title).contains(query) ||
                    foldForSearch(settingsSearchKeywords[r].orEmpty()).contains(query))
        }
        if (matches.isEmpty()) {
            Text(
                text = "Brak wyników dla „${searchQuery.trim()}”",
                color = SettingsTokens.Secondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
            )
        } else {
            SettingsGroup(header = "Wyniki", separatorInset = SettingsTokens.IconInset) {
                matches.forEach { r ->
                    val (icon, color) = routeIcon(r)
                    SettingsNavRow(label = r.title, icon = icon, iconColor = color, onClick = { onNavigate(r) })
                }
            }
        }
        return
    }

    SettingsVersionCard(otaState = otaState, hasUpdate = hasOtaBadge, onClick = { onNavigate(SettingsRoute.UPDATES) })

    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(SettingsRoute.THEME, onNavigate, value = settings.themeStyle.label)
        RootRow(
            SettingsRoute.APPEARANCE,
            onNavigate,
            value = presetName.takeIf { settings.themeStyle == ThemeStyle.GLASS }
        )
        RootRow(
            SettingsRoute.ICONS,
            onNavigate,
            value = if (settings.hasThemedIcons) "Z motywu" else settings.iconStyle.label
        )
        RootRow(SettingsRoute.GRID, onNavigate, value = "${settings.gridCols}×6")
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(SettingsRoute.PAGES, onNavigate, value = "${dialogState.pageCount} str.")
        RootRow(SettingsRoute.FOCUS, onNavigate, value = profileName)
        RootRow(SettingsRoute.LIBRARY, onNavigate)
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(
            SettingsRoute.SMART,
            onNavigate,
            value = when {
                settings.smartSuggestionsEnabled && settings.liquidIslandEnabled -> "Włączone"
                settings.smartSuggestionsEnabled || settings.liquidIslandEnabled -> "Częściowo"
                else -> "Wyłączone"
            }
        )
        RootRow(SettingsRoute.WIDGETS, onNavigate)
        RootRow(SettingsRoute.WEATHER, onNavigate, value = settings.weatherCity)
        RootRow(
            SettingsRoute.PHOTOS,
            onNavigate,
            value = settings.photoWidgetFiles.size.takeIf { it > 0 }?.toString()
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(SettingsRoute.SEARCH, onNavigate)
        RootRow(SettingsRoute.GESTURES, onNavigate)
        RootRow(SettingsRoute.PRIVACY, onNavigate)
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(
            SettingsRoute.BACKUP,
            onNavigate,
            value = if (dialogState.autoBackupStatus.enabled) "Co 7 dni" else "Ręcznie"
        )
        SettingsNavRow(
            label = "Domyślny launcher",
            icon = LiquidIconKind.HOME,
            iconColor = SettingsTokens.Orange,
            onClick = actions.onOpenHomeSettings
        )
        RootRow(SettingsRoute.DIAGNOSTICS, onNavigate, value = if (hasCrash) "1 raport" else null)
    }

    Text(
        text = "Nivert · prywatny launcher\naktualizacje przez GitHub",
        color = SettingsTokens.Header,
        fontSize = 12.5.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

private fun routeIcon(route: SettingsRoute): Pair<LiquidIconKind, Color> = when (route) {
    SettingsRoute.ROOT -> LiquidIconKind.SETTINGS to SettingsTokens.Gray
    SettingsRoute.UPDATES -> LiquidIconKind.UPDATE to SettingsTokens.Gray
    SettingsRoute.THEME -> LiquidIconKind.PENCIL to SettingsTokens.Purple
    SettingsRoute.APPEARANCE -> LiquidIconKind.SPARKLES to SettingsTokens.Blue
    SettingsRoute.ICONS -> LiquidIconKind.WIDGET_GRID to SettingsTokens.Orange
    SettingsRoute.GRID -> LiquidIconKind.SORT_AZ to SettingsTokens.Indigo
    SettingsRoute.PAGES -> LiquidIconKind.LAYERS to SettingsTokens.Green
    SettingsRoute.FOCUS -> LiquidIconKind.PERSON to SettingsTokens.Indigo
    SettingsRoute.LIBRARY -> LiquidIconKind.FOLDER to SettingsTokens.Purple
    SettingsRoute.SMART -> LiquidIconKind.SPARKLES to SettingsTokens.Purple
    SettingsRoute.WIDGETS -> LiquidIconKind.CALENDAR to SettingsTokens.Orange
    SettingsRoute.WEATHER -> LiquidIconKind.WEATHER_CLOUD to SettingsTokens.Blue
    SettingsRoute.PHOTOS -> LiquidIconKind.EYE_OPEN to SettingsTokens.Pink
    SettingsRoute.SEARCH -> LiquidIconKind.SEARCH to SettingsTokens.Gray
    SettingsRoute.GESTURES -> LiquidIconKind.COMPASS to SettingsTokens.Green
    SettingsRoute.PRIVACY -> LiquidIconKind.LOCK to SettingsTokens.Blue
    SettingsRoute.BACKUP -> LiquidIconKind.UPLOAD to SettingsTokens.Green
    SettingsRoute.DIAGNOSTICS -> LiquidIconKind.SETTINGS to SettingsTokens.Red
}

@Composable
private fun RootRow(
    route: SettingsRoute,
    onNavigate: (SettingsRoute) -> Unit,
    value: String? = null,
    badge: Int = 0
) {
    val (icon, color) = routeIcon(route)
    SettingsNavRow(
        label = route.title,
        icon = icon,
        iconColor = color,
        value = value,
        badge = badge,
        onClick = { onNavigate(route) }
    )
}

private fun currentPresetName(settings: LauncherSettings, customPresets: List<AppearancePreset>): String {
    fun matches(p: AppearancePreset) = settings.iconStyle == p.iconStyle &&
        settings.iconShape == p.iconShape &&
        settings.depth3DMode == p.depth3DMode &&
        settings.prismGlassEnabled == p.prismGlassEnabled
    return builtInAppearancePresets().firstOrNull(::matches)?.name
        ?: customPresets.firstOrNull(::matches)?.name
        ?: "Własny"
}

@Composable
private fun SettingsSearchField(query: String, onQueryChange: (String) -> Unit) {
    val glass = LocalSettingsGlass.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .settingsGlassSurface(glass, RoundedCornerShape(50))
            .padding(horizontal = 14.dp)
    ) {
        LiquidIcon(LiquidIconKind.SEARCH, size = 17.dp, tint = LiquidColors.ink(alpha = 0.72f))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(text = "Szukaj", color = LiquidColors.ink(alpha = 0.60f), fontSize = SettingsTokens.LabelSize)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = SettingsTokens.LabelSize),
                cursorBrush = SolidColor(LiquidColors.Ink),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") }
            ) {
                LiquidIcon(LiquidIconKind.CLOSE, size = 12.dp, tint = LiquidColors.ink(alpha = 0.80f))
            }
        }
    }
}

/** Ikona aplikacji złożona z tych samych warstw co na pulpicie (widoczne środkowe 72 z 108 dp). */
@Composable
private fun NivertLogo(size: Dp) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.24f))
    ) {
        listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach { layer ->
            Image(
                painter = painterResource(layer),
                contentDescription = null,
                modifier = Modifier.requiredSize(size * 1.5f)
            )
        }
    }
}

@Composable
private fun SettingsVersionCard(otaState: OtaUiState, hasUpdate: Boolean, onClick: () -> Unit) {
    val glass = LocalSettingsGlass.current
    val shape = RoundedCornerShape(26.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .settingsGlassSurface(glass, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        NivertLogo(size = 56.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = "Nivert", color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "Wersja ${otaState.currentVersionName} (build ${otaState.currentVersionCode})",
                color = SettingsTokens.Secondary,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (hasUpdate) "Dostępna aktualizacja" else "Aktualizacje i co nowego",
                color = if (hasUpdate) SettingsTokens.Accent else SettingsTokens.Secondary,
                fontSize = 13.5.sp,
                fontWeight = if (hasUpdate) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
        SettingsChevron()
    }
}

// ---------------------------------------------------------------- Podstrony

@Composable
private fun SettingsSubPage(
    route: SettingsRoute,
    dialogState: SettingsDialogState,
    actions: SettingsDialogActions,
    otaState: OtaUiState
) {
    when (route) {
        SettingsRoute.ROOT -> Unit
        SettingsRoute.UPDATES -> UpdatesPage(actions, otaState, dialogState.hasPostNotificationsAccess)
        SettingsRoute.THEME -> ThemePage(dialogState, actions)
        SettingsRoute.APPEARANCE -> AppearancePage(dialogState, actions)
        SettingsRoute.ICONS -> IconsPage(dialogState, actions)
        SettingsRoute.GRID -> GridPage(dialogState, actions)
        SettingsRoute.PAGES -> PagesPage(dialogState, actions)
        SettingsRoute.FOCUS -> FocusPage(dialogState, actions)
        SettingsRoute.LIBRARY -> LibraryPage(dialogState, actions)
        SettingsRoute.SMART -> SmartPage(dialogState, actions)
        SettingsRoute.WIDGETS -> WidgetsPage(dialogState, actions)
        SettingsRoute.WEATHER -> WeatherPage(dialogState, actions)
        SettingsRoute.PHOTOS -> PhotosPage(dialogState, actions)
        SettingsRoute.SEARCH -> SearchPage(dialogState, actions)
        SettingsRoute.GESTURES -> GesturesPage(dialogState, actions)
        SettingsRoute.PRIVACY -> PrivacyPage(dialogState)
        SettingsRoute.BACKUP -> BackupPage(dialogState, actions)
        SettingsRoute.DIAGNOSTICS -> DiagnosticsPage()
    }
}

@Composable
private fun UpdatesPage(
    actions: SettingsDialogActions,
    otaState: OtaUiState,
    hasPostNotificationsAccess: Boolean
) {
    val context = LocalContext.current
    var autoDownload by remember { mutableStateOf(OtaHub.isAutoDownloadEnabled(context)) }

    SettingsGroup(header = "Wersja") {
        SettingsValueRow(
            label = "Zainstalowana",
            value = "v${otaState.currentVersionName} (build ${otaState.currentVersionCode})"
        )
        val available = otaState.availableRelease
        if (available != null && (otaState.status == OtaStatus.UPDATE_AVAILABLE || otaState.status == OtaStatus.READY_TO_INSTALL)) {
            SettingsValueRow(label = "Dostępna", value = "v${available.versionName}", valueColor = LiquidColors.SuccessLight)
        }
    }

    SettingsGroup(footer = otaState.message.takeIf { it.isNotBlank() }) {
        when (otaState.status) {
            OtaStatus.UPDATE_AVAILABLE -> SettingsActionRow(
                label = "Pobierz i zainstaluj v${otaState.availableRelease?.versionName.orEmpty()}",
                onClick = {
                    OtaHub.startDownloadAndInstall(context)
                }
            )
            OtaStatus.READY_TO_INSTALL -> SettingsActionRow(
                label = "Zainstaluj pobrany APK",
                onClick = { OtaHub.installDownloadedApk(context) }
            )
            OtaStatus.DOWNLOADING, OtaStatus.CHECKING -> SettingsActionRow(
                label = if (otaState.status == OtaStatus.CHECKING) "Sprawdzanie… (dotknij, aby anulować)" else "Pobieranie… (dotknij, aby anulować)",
                onClick = { OtaHub.cancelActiveOperation(context) }
            )
            else -> SettingsActionRow(
                label = "Sprawdź aktualizacje",
                onClick = {
                    OtaHub.startCheckForUpdate(context, silent = false)
                }
            )
        }
        if (otaState.status == OtaStatus.DOWNLOADING) {
            SettingsCustomRow {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.18f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(otaState.downloadProgress.coerceIn(0.03f, 1f))
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.Ink)
                    )
                }
            }
        }
    }

    SettingsGroup {
        SettingsToggleRow(
            label = "Pobieraj w tle",
            subtitle = "Tylko przez Wi-Fi",
            checked = autoDownload,
            onCheckedChange = { enabled ->
                autoDownload = enabled
                OtaHub.setAutoDownloadEnabled(context, enabled)
            }
        )
        if (!hasPostNotificationsAccess) {
            SettingsActionRow(
                label = "Włącz powiadomienia o aktualizacjach",
                onClick = actions.onRequestPostNotifications
            )
        }
    }

    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(
            label = "Co nowego",
            icon = LiquidIconKind.SPARKLES,
            iconColor = SettingsTokens.Purple,
            onClick = {
                actions.onDismiss()
                actions.onOpenWhatsNew()
            }
        )
        SettingsNavRow(
            label = "Zgłoś błąd",
            icon = LiquidIconKind.MESSAGE,
            iconColor = SettingsTokens.Orange,
            onClick = { SystemActions.openPage(context, OtaHub.PROJECT_PAGE + "/issues/new/choose") }
        )
        SettingsNavRow(
            label = "Kod źródłowy i licencja",
            icon = LiquidIconKind.GLOBE,
            iconColor = SettingsTokens.Blue,
            onClick = { SystemActions.openPage(context, OtaHub.PROJECT_PAGE) }
        )
    }
}

@Composable
private fun ThemePage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    val haptics = rememberLiquidHaptics()
    val light = ActiveTheme.isLight
    val tonalColors = LocalGlassPalette.current.tonal
        ?: if (light) PaletteTokens.BaselineLight else PaletteTokens.Baseline

    SettingsGroup(
        header = "Motyw",
        footer = "Zmienia wygląd całego launchera. Układ pulpitu, widżety i foldery zostają bez zmian."
    ) {
        SettingsCustomRow {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ThemeStyle.entries.forEach { style ->
                    ThemePreviewCard(
                        style = style,
                        tonalColors = tonalColors,
                        light = light,
                        selected = settings.themeStyle == style,
                        onClick = {
                            if (settings.themeStyle != style) {
                                haptics.confirm()
                                onUpdateSettings(settings.copy(themeStyle = style))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    val isGlassTheme = settings.themeStyle == ThemeStyle.GLASS
    SettingsGroup(
        header = "Wygląd",
        footer = "„Jak system” przełącza motyw razem z trybem ciemnym telefonu." +
            if (isGlassTheme) {
                ""
            } else {
                " Krycie dotyczy widżetów, docka, paska Szukaj i folderów: im mniej, tym mocniej widać tapetę."
            }
    ) {
        SettingsSegmentedRow(
            options = ThemeMode.entries.map { it.label },
            selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
            onSelect = { index -> onUpdateSettings(settings.copy(themeMode = ThemeMode.entries[index])) }
        )
        if (!isGlassTheme) {
            SettingsSliderRow(
                label = "Krycie kart",
                valueText = { "${(it * 100).roundToInt()}%" },
                value = settings.cardOpacity,
                valueRange = MIN_CARD_OPACITY..1f,
                onValueChange = { onUpdateSettings(settings.copy(cardOpacity = (it * 100).roundToInt() / 100f)) }
            )
        }
    }

    when (settings.themeStyle) {
        ThemeStyle.GLASS -> {
        SettingsGroup(
            header = "Tylko w tym motywie",
            footer = "Presety i pryzmat są w „Wygląd”, a styl, kształt i efekt 3D w „Ikony”."
        ) {
            SettingsSliderRow(
                label = "Przezroczystość szkła",
                valueText = { "${(it * 100).roundToInt()}%" },
                value = 1f - settings.glassClarity,
                valueRange = 0f..1f,
                onValueChange = { onUpdateSettings(settings.withGlassClarity(1f - it)) }
            )
            if (lensSupported()) {
                SettingsToggleRow(
                    label = "Soczewka",
                    subtitle = "Krawędzie szkła wyginają to, co pod nimi przejeżdża",
                    checked = settings.liquidLensEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(liquidLensEnabled = it)) }
                )
            }
        }
        if (lensSupported() && settings.liquidLensEnabled) WallpaperLensGroup(settings, actions)
        }
        ThemeStyle.PALETTE -> SettingsGroup(
            header = "Tylko w tym motywie",
            footer = "Ikony ustawione ręcznie zachowują własny obrazek. Ustawienia szkła wrócą razem z motywem Płynne szkło."
        ) {
            SettingsToggleRow(
                label = "Zmieniaj ikony z motywem",
                subtitle = "Okrągłe, w kolorach palety",
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
            SettingsSegmentedRow(
                label = "Efekt 3D",
                options = Depth3DMode.entries.map { it.label },
                selectedIndex = Depth3DMode.entries.indexOf(settings.depth3DMode),
                onSelect = { index -> onUpdateSettings(settings.copy(depth3DMode = Depth3DMode.entries[index])) }
            )
            SettingsToggleRow(
                label = "Paleta z tapety",
                subtitle = "Wyłączona: standardowy fiolet",
                checked = settings.paletteFromWallpaper,
                onCheckedChange = { onUpdateSettings(settings.copy(paletteFromWallpaper = it)) }
            )
            SettingsSliderRow(
                label = "Zaokrąglenie kart",
                valueText = { "${it.roundToInt()}" },
                value = settings.paletteCardRadius,
                valueRange = PaletteTokens.MIN_CARD_RADIUS..PaletteTokens.MAX_CARD_RADIUS,
                onValueChange = { onUpdateSettings(settings.copy(paletteCardRadius = it.roundToInt().toFloat())) }
            )
        }
        ThemeStyle.CLASSIC -> SettingsGroup(
            header = "Tylko w tym motywie",
            footer = "Ikony ustawione ręcznie zachowują własny obrazek. Ustawienia szkła wrócą razem z motywem Płynne szkło."
        ) {
            SettingsToggleRow(
                label = "Zmieniaj ikony z motywem",
                subtitle = "Zaokrąglone kwadraty w pełnym kolorze",
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
            SettingsSegmentedRow(
                label = "Efekt 3D",
                options = Depth3DMode.entries.map { it.label },
                selectedIndex = Depth3DMode.entries.indexOf(settings.depth3DMode),
                onSelect = { index -> onUpdateSettings(settings.copy(depth3DMode = Depth3DMode.entries[index])) }
            )
            SettingsToggleRow(
                label = "Rozmyte tło pod oknami",
                checked = settings.classicBlurEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(classicBlurEnabled = it)) }
            )
        }
    }
}

/** Launcher nie może odczytać tapety systemu, więc załamuje własną kopię zdjęcia, które sam ustawił. */
@Composable
private fun WallpaperLensGroup(settings: LauncherSettings, actions: SettingsDialogActions) {
    val photo by WallpaperCopy.photo.collectAsStateWithLifecycle()
    SettingsGroup(
        header = "Tapeta w szkle",
        footer = "Nivert ustawi wybrane zdjęcie jako tapetę pulpitu, a jego kopię zostawi tylko w telefonie. " +
            "Zdjęcie jest przycinane do środka. Przy wyglądzie „Jak system” ciemniejsze zdjęcie daje białe napisy także w dzień. Gdy zmienisz tapetę poza Nivert, szkło wróci do zwykłego wyglądu."
    ) {
        SettingsToggleRow(
            label = "Tapeta załamana w szkle",
            subtitle = "Pełne szkło w widżetach, docku, oknach i ikonach „Szkło”: tapeta powiększona w środku i wygięta na brzegu",
            checked = settings.wallpaperLensEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(wallpaperLensEnabled = it).let { new -> if (it) new.withGlassClarity(0f) else new }) }
        )
        if (settings.wallpaperLensEnabled) {
            SettingsNavRow(
                label = "Zdjęcie tapety",
                value = if (photo != null) "Zmień" else "Wybierz",
                onClick = actions.onPickGlassWallpaper
            )
        }
    }
}

@Composable
private fun AppearancePage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    if (dialogState.settings.themeStyle == ThemeStyle.GLASS) {
        GlassAppearanceGroups(dialogState, actions)
    }
    ScreenAppearanceGroup(dialogState, actions)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlassAppearanceGroups(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    var showSavePreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val builtInPresets = remember { builtInAppearancePresets() }
    val currentName = currentPresetName(settings, dialogState.customPresets)

    SettingsGroup(header = "Presety") {
        SettingsCustomRow {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                builtInPresets.forEach { preset ->
                    PresetChip(
                        name = preset.name,
                        selected = preset.name == currentName,
                        onClick = { actions.onApplyPreset(preset) }
                    )
                }
                dialogState.customPresets.forEach { preset ->
                    PresetChip(
                        name = preset.name,
                        selected = preset.name == currentName,
                        onClick = { actions.onApplyPreset(preset) },
                        onDelete = { actions.onDeleteCustomPreset(preset.id) }
                    )
                }
            }
        }
        if (showSavePreset) {
            SettingsTextFieldRow(
                value = presetName,
                onValueChange = { presetName = it.take(24) },
                placeholder = "Nazwa presetu",
                onDone = {
                    val clean = presetName.trim()
                    if (clean.isNotEmpty()) {
                        actions.onSaveCustomPreset(clean)
                        presetName = ""
                        showSavePreset = false
                    }
                },
                trailing = {
                    Text(
                        text = "Zapisz",
                        color = SettingsTokens.Accent,
                        fontSize = SettingsTokens.LabelSize,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                val clean = presetName.trim()
                                if (clean.isNotEmpty()) {
                                    actions.onSaveCustomPreset(clean)
                                    presetName = ""
                                    showSavePreset = false
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            )
        } else {
            SettingsActionRow(label = "Zapisz obecny wygląd jako preset", onClick = { showSavePreset = true })
        }
    }

    var previewClarity by remember(settings.glassClarity) { mutableFloatStateOf(settings.glassClarity) }
    SettingsGroup(
        header = "Szkło",
        footer = "Tapeta pozostaje w 100% ostra. Rozmycie działa tylko pod otwartymi oknami, takimi jak wyszukiwarka i Ustawienia."
    ) {
        SettingsCustomRow {
            GlassPreview(settings) { previewClarity }
        }
        SettingsSliderRow(
            label = "Przezroczystość szkła",
            valueText = { "${(it * 100).roundToInt()}%" },
            value = 1f - settings.glassClarity,
            valueRange = 0f..1f,
            onPreview = { previewClarity = 1f - it },
            onValueChange = { onUpdateSettings(settings.withGlassClarity(1f - it)) }
        )
        SettingsToggleRow(
            label = "Refrakcja pryzmatu",
            checked = settings.prismGlassEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(prismGlassEnabled = it)) }
        )
        SettingsToggleRow(
            label = "Adaptacja szkła do tapety",
            checked = settings.adaptiveWallpaperTint,
            onCheckedChange = { onUpdateSettings(settings.copy(adaptiveWallpaperTint = it)) }
        )
    }
}

/** Osobno, żeby ruch suwaka składał od nowa tylko ten kawałek. */
@Composable
private fun GlassPreview(saved: LauncherSettings, clarity: () -> Float) {
    val settings = saved.withGlassClarity(clarity())
    val glassPalette = LocalGlassPalette.current
    val previewFill = rememberGlassFillBrush(settings, glassPalette)
    val previewBackdrop = rememberWidgetBackdropColor(settings, glassPalette, onCopy = false)
    val previewRim = remember(settings.prismGlassEnabled, glassPalette) {
        glassPalette.prismaticRimBrush(settings.prismGlassEnabled)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.horizontalGradient(listOf(Color(0xFF3E6B94), Color(0xFFD08C48), Color(0xFF543C6E)))
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(previewBackdrop)
                .background(previewFill)
                .liquidFrostGlassSurface(settings.glassFrost)
                .lightGlassEdge(RoundedCornerShape(12.dp))
                .border(1.dp, previewRim, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp)
        ) {
            Text(text = "Podgląd szkła", color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "${((1f - settings.glassClarity) * 100).roundToInt()}%",
                color = LiquidColors.ink(alpha = 0.88f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ScreenAppearanceGroup(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    SettingsGroup(header = "Ekran") {
        SettingsToggleRow(
            label = "Ukryj pasek nawigacji",
            subtitle = "Pełny ekran",
            checked = settings.hideNavigationBar,
            onCheckedChange = { onUpdateSettings(settings.copy(hideNavigationBar = it)) }
        )
        SettingsToggleRow(
            label = "Przewijanie długich tekstów",
            subtitle = if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                "Widżety i wyspa"
            } else {
                "Nie działa: animacje są wyłączone w ustawieniach Androida"
            },
            checked = settings.marqueeTextEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(marqueeTextEnabled = it)) }
        )
    }
}

@Composable
private fun PresetChip(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(50)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(shape)
            .background(if (selected) LiquidColors.ink(alpha = 0.28f) else LiquidColors.ink(alpha = 0.09f))
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (selected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.26f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = if (onDelete != null) 6.dp else 14.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Text(
            text = name,
            color = LiquidColors.Ink,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
        if (onDelete != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete)
            ) {
                LiquidIcon(LiquidIconKind.CLOSE, size = 10.dp, tint = LiquidColors.ink(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun IconsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    val glassPalette = LocalGlassPalette.current
    val packs = dialogState.installedIconPacks

    SettingsGroup(
        header = "Paczka ikon",
        footer = if (packs.isEmpty()) {
            "Wykrywa paczki ikon zainstalowane w telefonie. Pojedynczą ikonę zmienisz z menu przytrzymania."
        } else {
            "Paczki działają ze wszystkimi stylami szkła i barwienia. Pojedynczą ikonę zmienisz z menu przytrzymania."
        }
    ) {
        SettingsCheckRow(
            label = "Systemowe",
            selected = settings.iconPackPackage.isNullOrBlank(),
            onClick = { onUpdateSettings(settings.copy(iconPackPackage = null)) }
        )
        packs.forEach { pack ->
            SettingsCheckRow(
                label = pack.label,
                selected = settings.iconPackPackage == pack.packageName,
                onClick = { onUpdateSettings(settings.copy(iconPackPackage = pack.packageName)) }
            )
        }
    }

    if (settings.themeStyle != ThemeStyle.GLASS) {
        SettingsGroup(footer = if (settings.hasThemedIcons) "Styl i kształt ikon ustala teraz motyw." else null) {
            SettingsToggleRow(
                label = "Zmieniaj ikony z motywem",
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
        }
    }

    if (!settings.hasThemedIcons) {
        SettingsGroup(header = "Styl ikon") {
            SettingsSegmentedRow(
                options = IconStyle.entries.map { it.label },
                selectedIndex = IconStyle.entries.indexOf(settings.iconStyle),
                onSelect = { index -> onUpdateSettings(settings.copy(iconStyle = IconStyle.entries[index])) }
            )
        }
    }

    if (settings.iconStyle == IconStyle.TINTED && !settings.hasThemedIcons) {
        val previewTint = glassPalette.effectiveIconTintColor(settings)
        SettingsGroup(header = "Barwienie") {
            SettingsToggleRow(
                label = "Kolor z tapety",
                checked = settings.tintFollowWallpaper,
                onCheckedChange = { onUpdateSettings(settings.copy(tintFollowWallpaper = it)) }
            )
            if (!settings.tintFollowWallpaper) {
                SettingsCustomRow {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Odcień",
                            color = LiquidColors.Ink,
                            fontSize = SettingsTokens.LabelSize,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(previewTint)
                                .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        )
                    }
                    val heldHue = rememberHeldValue(settings.tintHue) { onUpdateSettings(settings.copy(tintHue = it)) }
                    LiquidHueSlider(hue = heldHue.local ?: settings.tintHue, onHueChange = heldHue::move)
                }
            }
            SettingsSliderRow(
                label = "Intensywność",
                valueText = { "${(it * 100).roundToInt()}%" },
                value = settings.tintStrength,
                valueRange = 0.35f..1.0f,
                onValueChange = { onUpdateSettings(settings.copy(tintStrength = it)) }
            )
        }
    }

    SettingsGroup(header = if (settings.hasThemedIcons) "Rozmiar" else "Kształt i rozmiar") {
        if (!settings.hasThemedIcons) SettingsCustomRow {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                IconShapeOption.entries.forEach { option ->
                    val selected = settings.iconShape == option
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) LiquidColors.ink(alpha = 0.24f) else LiquidColors.ink(alpha = 0.07f))
                            .border(
                                width = if (selected) 1.2.dp else 0.8.dp,
                                color = if (selected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.22f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onUpdateSettings(settings.copy(iconShape = option)) }
                            .padding(vertical = 10.dp, horizontal = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(option.toComposeShape())
                                .background(if (selected) LiquidColors.Ink else LiquidColors.ink(alpha = 0.55f))
                        )
                        Text(
                            text = option.label,
                            color = LiquidColors.Ink,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
        SettingsSliderRow(
            label = "Rozmiar ikon",
            valueText = { "${(it * 100).roundToInt()}%" },
            value = settings.iconScale,
            valueRange = 0.80f..1.20f,
            onValueChange = { onUpdateSettings(settings.copy(iconScale = it.coerceIn(0.80f, 1.20f))) }
        )
    }

    SettingsGroup(
        header = "Efekt 3D",
        footer = "Wypukłość ikon i szkła oraz reakcja na przechylenie telefonu (żyroskop)."
    ) {
        SettingsSegmentedRow(
            options = Depth3DMode.entries.map { it.label },
            selectedIndex = Depth3DMode.entries.indexOf(settings.depth3DMode),
            onSelect = { index -> onUpdateSettings(settings.copy(depth3DMode = Depth3DMode.entries[index])) }
        )
    }
}

@Composable
private fun GridPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val gridOptions = listOf(4, 5)
    SettingsGroup(header = "Układ siatki", footer = "${if (settings.gridCols == 4) "4 kolumny" else "${settings.gridCols} kolumn"} × 6 rzędów na stronę.") {
        SettingsSegmentedRow(
            options = gridOptions.map { "$it×6" },
            selectedIndex = gridOptions.indexOf(settings.gridCols).coerceAtLeast(0),
            onSelect = { index -> actions.onUpdateSettings(settings.copy(gridCols = gridOptions[index])) }
        )
    }
    SettingsGroup {
        SettingsToggleRow(
            label = "Podpisy pod ikonami",
            checked = settings.showLabels,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(showLabels = it)) }
        )
    }
}

@Composable
private fun PagesPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val confirm = LocalSettingsConfirm.current
    val pageCount = dialogState.pageCount
    val current = dialogState.currentPageIndex + 1

    SettingsGroup(
        header = "Strona $current z $pageCount",
        footer = "Usunięte z pulpitu aplikacje nie są odinstalowywane — trafiają do Biblioteki aplikacji."
    ) {
        if (pageCount > 1) {
            SettingsActionRow(
                label = "Zostaw tylko 1. stronę",
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = "Zostawić tylko pierwszą stronę?",
                            message = "Usunie ${pageCount - 1} str. Aplikacje z nich trafią do Biblioteki.",
                            confirmLabel = "Zostaw tylko 1. stronę"
                        ) {
                            actions.onKeepOnlyFirstPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
            SettingsActionRow(
                label = "Usuń bieżącą stronę",
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = "Usunąć stronę $current?",
                            confirmLabel = "Usuń stronę"
                        ) {
                            actions.onDeleteCurrentPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
        }
        SettingsActionRow(
            label = "Wyczyść bieżącą stronę",
            danger = true,
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = "Wyczyścić stronę $current?",
                        message = "Strona zostanie, a ikony z niej trafią do Biblioteki.",
                        confirmLabel = "Wyczyść stronę"
                    ) {
                        actions.onClearCurrentPage()
                        actions.onDismiss()
                    }
                )
            }
        )
    }

    SettingsGroup(header = "Porządek i sortowanie", separatorInset = SettingsTokens.IconInset) {
        SettingsActionRow(
            label = "Domknij luki",
            icon = LiquidIconKind.SPARKLES,
            iconColor = SettingsTokens.Blue,
            onClick = {
                actions.onCompactLayout()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = "Najczęściej używane na początku",
            icon = LiquidIconKind.FLAME,
            iconColor = SettingsTokens.Orange,
            onClick = {
                actions.onSortByUsage()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = "Grupuj tematycznie w foldery",
            icon = LiquidIconKind.FOLDER,
            iconColor = SettingsTokens.Purple,
            onClick = {
                actions.onGroupByCategory()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = "Sortuj alfabetycznie (A–Z)",
            icon = LiquidIconKind.SORT_AZ,
            iconColor = SettingsTokens.Indigo,
            onClick = {
                actions.onSortAlphabetically()
                actions.onDismiss()
            }
        )
    }
}

@Composable
private fun FocusPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    FocusProfileStrip(
        profiles = dialogState.focusProfiles,
        activeProfileId = dialogState.activeProfileId,
        settings = dialogState.settings.forRendering(),
        onSelectProfile = actions.onSelectFocusProfile,
        onEditProfile = { profile ->
            actions.onDismiss()
            actions.onEditFocusProfile(profile)
        }
    )
    SettingsGroup(
        footer = "Dotknij profil, aby przełączyć strony i wygląd. Dotknij ⚙ przy profilu, aby wybrać widoczne strony, preset szkła i godziny."
    ) {
        SettingsToggleRow(
            label = "Automatyczny harmonogram",
            checked = dialogState.autoProfileScheduleEnabled,
            onCheckedChange = actions.onToggleAutoProfileSchedule
        )
    }
}

@Composable
private fun LibraryPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(footer = "Nowo zainstalowane aplikacje nie zaśmiecają ekranu głównego — od razu trafiają do Biblioteki.") {
        SettingsToggleRow(
            label = "Nowe aplikacje tylko w Bibliotece",
            checked = settings.newAppsToLibraryOnly,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(newAppsToLibraryOnly = it)) }
        )
    }
    if (dialogState.hiddenFromHomeCount > 0) {
        SettingsGroup {
            SettingsActionRow(
                label = "Przywróć skróty na pulpit (${dialogState.hiddenFromHomeCount})",
                onClick = {
                    actions.onRestoreHiddenApps()
                    actions.onDismiss()
                }
            )
        }
    }
}

@Composable
private fun WidgetsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(
        header = "Dostęp",
        footer = "Powiadomienia zasilają widżety Muzyki i Powiadomień, kalendarz — widżet wydarzeń.",
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsNavRow(
            label = "Powiadomienia i Muzyka",
            icon = LiquidIconKind.BELL,
            iconColor = SettingsTokens.Red,
            value = if (dialogState.hasNotificationAccess) "Włączone" else "Wyłączone",
            onClick = actions.onOpenNotificationSettings
        )
        SettingsNavRow(
            label = "Kalendarz",
            icon = LiquidIconKind.CALENDAR,
            iconColor = SettingsTokens.Orange,
            value = if (dialogState.hasCalendarAccess) "Włączony" else "Wyłączony",
            onClick = actions.onRequestCalendarAccess
        )
    }
    SettingsGroup(
        header = "Inteligentny stos",
        footer = "Stos sam wysuwa Muzykę podczas odtwarzania, aktywny Minutnik, nowe powiadomienia albo Pogodę i Kalendarz rano. Ręczne przewinięcie ma zawsze pierwszeństwo."
    ) {
        SettingsToggleRow(
            label = "Przełączaj według kontekstu",
            checked = settings.smartStackEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartStackEnabled = it)) }
        )
    }
}

@Composable
private fun WeatherPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    var cityInput by remember(settings.weatherCity) { mutableStateOf(settings.weatherCity) }
    SettingsGroup(header = "Miasto", footer = "Dane pogodowe: Open-Meteo.") {
        SettingsValueRow(label = "Aktualne", value = settings.weatherCity)
        SettingsTextFieldRow(
            value = cityInput,
            onValueChange = { cityInput = it },
            placeholder = "Nazwa miasta",
            onDone = { actions.onSearchCity(cityInput) },
            trailing = {
                Text(
                    text = "Ustaw",
                    color = SettingsTokens.Accent,
                    fontSize = SettingsTokens.LabelSize,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { actions.onSearchCity(cityInput) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsActionRow(
            label = "Wykryj miasto przez GPS",
            icon = LiquidIconKind.PIN,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onDetectGps
        )
        SettingsToggleRow(
            label = "Śledź lokalizację automatycznie",
            icon = LiquidIconKind.COMPASS,
            iconColor = SettingsTokens.Teal,
            checked = settings.autoGpsWeather,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(autoGpsWeather = it)) }
        )
    }
}

@Composable
private fun PhotosPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val confirm = LocalSettingsConfirm.current
    val count = settings.photoWidgetFiles.size
    SettingsGroup(header = "Album ($count)") {
        SettingsToggleRow(
            label = "Automatyczna zmiana zdjęć",
            checked = settings.photoWidgetAutoRotate,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(photoWidgetAutoRotate = it)) }
        )
        SettingsActionRow(
            label = if (count == 0) "Wybierz zdjęcia" else "Dodaj kolejne zdjęcia",
            onClick = actions.onPickPhotoWidgetImages
        )
    }
    if (count > 0) {
        SettingsGroup {
            SettingsActionRow(
                label = "Wyczyść album",
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = "Wyczyścić album widżetu zdjęć?",
                            message = "Usunie $count zdjęć z widżetu. Oryginały w galerii zostają.",
                            confirmLabel = "Wyczyść album",
                            onConfirm = actions.onClearPhotoWidgetAlbum
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun SmartPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val context = LocalContext.current
    val confirm = LocalSettingsConfirm.current
    val events by SmartSuggestionsHub.events.collectAsState()
    LaunchedEffect(Unit) { SmartSuggestionsHub.ensureLoaded(context) }

    SettingsGroup(
        header = "Inteligentne sugestie",
        footer = "Launcher uczy się, czego używasz o danej porze, w weekend, ze słuchawkami, podczas ładowania " +
            "i po jakiej aplikacji. Sugestie są w wyszukiwarce, na stronie Dziś i w karcie „Sugestie” w Bibliotece. " +
            "Wszystko liczy się na telefonie: historia nie wychodzi z urządzenia i nie trafia do kopii zapasowej."
    ) {
        SettingsToggleRow(
            label = "Sugestie aplikacji",
            checked = settings.smartSuggestionsEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartSuggestionsEnabled = it)) }
        )
        SettingsValueRow(label = "Zapamiętane uruchomienia", value = events.size.toString())
        SettingsActionRow(
            label = "Wyczyść historię sugestii",
            danger = true,
            enabled = events.isNotEmpty(),
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = "Wyczyścić historię sugestii?",
                        message = "Sugestie zaczną uczyć się od nowa. Liczniki użycia w Bibliotece zostają.",
                        confirmLabel = "Wyczyść historię"
                    ) {
                        SmartSuggestionsHub.clear(context)
                    }
                )
            }
        )
    }

    SettingsGroup(
        header = "Wyspa",
        footer = "Szklana pigułka u góry pulpitu pokazuje to, co trwa: muzykę, minutnik i stoper, połączenie, " +
            "nawigację oraz postęp pobierania czy wysyłki. Stuknij, aby rozwinąć sterowanie, przytrzymaj, " +
            "aby otworzyć aplikację, przesuń w górę lub w bok, aby usunąć z wyspy. Gdy system pokazuje dymek powiadomienia, wyspa na chwilę się chowa. " +
            "Nowe wiadomości trafiają potem na wyspę: stuknij, aby odpowiedzieć, odrzucić albo otworzyć. " +
            "Pomijane są aplikacje z biometrią. Korzysta z dostępu do powiadomień.",
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsToggleRow(
            label = "Wyspa",
            checked = settings.liquidIslandEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandEnabled = it)) }
        )
        if (settings.liquidIslandEnabled) {
            SettingsToggleRow(
                label = "Wiadomości na wyspie",
                checked = settings.liquidIslandMessages,
                onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandMessages = it)) }
            )
        }
        if (!dialogState.hasNotificationAccess) {
            SettingsNavRow(
                label = "Dostęp do powiadomień",
                icon = LiquidIconKind.BELL,
                iconColor = SettingsTokens.Red,
                value = "Wyłączony",
                onClick = actions.onOpenNotificationSettings
            )
        }
    }
}

@Composable
private fun SearchPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(footer = "Otwiera aplikację automatycznie, gdy zostanie dokładnie 1 wynik (wstrzymywane przy obliczeniach i kontaktach).") {
        SettingsToggleRow(
            label = "Auto-uruchamianie",
            checked = settings.searchAutoLaunch,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(searchAutoLaunch = it)) }
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(
            label = "Kontakty w wyszukiwarce",
            icon = LiquidIconKind.PERSON,
            iconColor = SettingsTokens.Gray,
            value = if (dialogState.hasContactsAccess) "Włączone" else "Wyłączone",
            onClick = actions.onRequestContactsAccess
        )
    }
}

@Composable
private fun GesturesPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(
        header = "Menu ekranu",
        footer = "Działa też wtedy, gdy na pulpicie nie ma wolnego miejsca. To samo znajdziesz w menu po przytrzymaniu dowolnej ikony."
    ) {
        SettingsValueRow(label = "Przytrzymaj „Szukaj”", value = "Menu ekranu")
    }
    SettingsGroup(header = "Przesunięcie w górę") {
        GestureAction.entries.forEach { action ->
            SettingsCheckRow(
                label = action.label,
                selected = settings.swipeUpAction == action,
                onClick = { actions.onUpdateSettings(settings.copy(swipeUpAction = action)) }
            )
        }
    }
    SettingsGroup(header = "Przesunięcie w dół") {
        GestureAction.entries.forEach { action ->
            SettingsCheckRow(
                label = action.label,
                selected = settings.swipeDownAction == action,
                onClick = { actions.onUpdateSettings(settings.copy(swipeDownAction = action)) }
            )
        }
    }
}

@Composable
private fun PrivacyPage(dialogState: SettingsDialogState) {
    SettingsGroup(
        footer = "Przytrzymaj ikonę aplikacji i wybierz: „Ukryj” — znika z pulpitu i Biblioteki, ale jest w karcie „Ukryte” " +
            "na dole Biblioteki i w wyszukiwarce; „Zablokuj” — trafia do folderu „Zablokowane” otwieranego odciskiem palca " +
            "i znika z wyszukiwarki; „Wymagaj biometrii” — zostaje na miejscu, ale pyta o odcisk przy otwarciu."
    ) {
        SettingsValueRow(label = "Wymagają biometrii", value = dialogState.lockedAppsCount.toString())
        SettingsValueRow(label = "Ukryte", value = dialogState.hiddenAppsCount.toString())
        SettingsValueRow(label = "Zablokowane", value = dialogState.hiddenLockedAppsCount.toString())
    }
}

@Composable
private fun BackupPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val confirm = LocalSettingsConfirm.current
    SettingsGroup(
        header = "Pełna kopia (.nivertbackup)",
        footer = "Pakuje układ, foldery w Docku, profile, ustawienia, własne ikony i zdjęcia z Ramki do jednego pliku z opcjonalnym szyfrowaniem AES-256. Import obsługuje też starsze pliki .liquidbackup i .json.",
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsActionRow(
            label = "Eksportuj kopię",
            icon = LiquidIconKind.UPLOAD,
            iconColor = SettingsTokens.Green,
            onClick = actions.onExportBackup
        )
        SettingsActionRow(
            label = "Importuj kopię",
            icon = LiquidIconKind.DOWNLOAD,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onImportBackup
        )
    }

    if (dialogState.hasPreMigrationBackup) {
        SettingsGroup(header = "Zapis sprzed aktualizacji") {
            SettingsActionRow(
                label = "Przywróć zapis sprzed aktualizacji",
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = "Przywrócić układ sprzed aktualizacji?",
                            message = "Zastąpi obecny układ (nie można cofnąć). Widżety systemowe trzeba będzie dodać ponownie.",
                            confirmLabel = "Przywróć",
                            onConfirm = actions.onRestorePreMigrationBackup
                        )
                    )
                }
            )
            SettingsActionRow(
                label = "Usuń starą kopię",
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = "Usunąć zapis sprzed aktualizacji?",
                            confirmLabel = "Usuń kopię",
                            onConfirm = actions.onDiscardPreMigrationBackup
                        )
                    )
                }
            )
        }
    }

    val status = dialogState.autoBackupStatus
    val lastLabel = remember(status.lastBackupEpochMs) {
        if (status.lastBackupEpochMs <= 0L) {
            "Jeszcze nie wykonano"
        } else {
            Instant.ofEpochMilli(status.lastBackupEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.forLanguageTag("pl-PL")))
        }
    }
    SettingsGroup(
        header = "Automatyczna kopia",
        footer = "Zapisuje plik .nivertbackup w wybranym folderze i trzyma ${AutoBackupPolicy.MAX_KEPT_BACKUPS} ostatnie kopie (bez hasła; ręczny eksport nadal obsługuje AES-256)."
    ) {
        SettingsToggleRow(
            label = "Co tydzień",
            checked = status.enabled,
            onCheckedChange = actions.onToggleAutoBackup
        )
        SettingsValueRow(label = "Folder", value = if (status.hasFolder) status.folderDisplayName else "Nie wybrano")
        SettingsValueRow(label = "Ostatnia kopia", value = lastLabel)
        if (status.lastError.isNotBlank()) {
            SettingsValueRow(label = "Ostatni błąd", value = status.lastError, valueColor = LiquidColors.adapt(Color(0xFFFFB74D), LiquidColors.LightWarning))
        }
        SettingsActionRow(
            label = if (status.hasFolder) "Zmień folder" else "Wybierz folder",
            onClick = actions.onPickAutoBackupFolder
        )
        if (status.hasFolder) {
            SettingsActionRow(
                label = if (dialogState.isRunningAutoBackup) "Zapisywanie kopii…" else "Wykonaj kopię teraz",
                enabled = !dialogState.isRunningAutoBackup,
                onClick = actions.onRunAutoBackupNow
            )
        }
    }
}

@Composable
private fun DiagnosticsPage() {
    val context = LocalContext.current
    var crashText by remember { mutableStateOf(CrashLog.getLastCrash(context)) }
    val text = crashText
    if (text.isNullOrBlank()) {
        SettingsGroup(footer = "Gdy launcher się zawiesi, tutaj pojawi się raport do skopiowania.") {
            SettingsValueRow(label = "Raporty błędów", value = "Brak")
        }
        return
    }
    SettingsGroup(header = "Ostatni raport błędu") {
        SettingsCustomRow {
            Text(
                text = text.take(480),
                color = LiquidColors.adapt(Color(0xFFFFD0D5), LiquidColors.DangerLight),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 10,
                overflow = TextOverflow.Ellipsis
            )
        }
        SettingsActionRow(
            label = "Kopiuj log",
            onClick = {
                CrashLog.copyToClipboard(context, text)
                LiquidToast.show(context, "Skopiowano raport błędu", Toast.LENGTH_SHORT)
            }
        )
        SettingsActionRow(
            label = "Wyczyść",
            danger = true,
            onClick = {
                CrashLog.clear(context)
                crashText = null
            }
        )
    }
}
