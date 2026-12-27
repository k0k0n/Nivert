package app.nivert.launcher

import androidx.lifecycle.compose.LifecycleResumeEffect
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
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
    val onOpenGuide: () -> Unit,
    val onOpenTour: () -> Unit,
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
    val onPickPhotoFolder: () -> Unit = {},
    val onUseAlbum: () -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onSelectFocusProfile: (String) -> Unit = {},
    val onEditFocusProfile: (FocusProfile) -> Unit = {},
    val onToggleAutoProfileSchedule: (Boolean) -> Unit = {},
    val onRestorePreMigrationBackup: () -> Unit = {},
    val onDiscardPreMigrationBackup: () -> Unit = {},
    val onToggleAutoBackup: (Boolean) -> Unit = {},
    val onPickAutoBackupFolder: () -> Unit = {},
    val onRunAutoBackupNow: () -> Unit = {}
)

private enum class SettingsRoute(@StringRes private val titleRes: Int) {
    ROOT(R.string.settings),
    UPDATES(R.string.updates),
    THEME(R.string.theme),
    APPEARANCE(R.string.appearance),
    ICONS(R.string.icons),
    GRID(R.string.grid_and_labels),
    PAGES(R.string.home_screen_and_pages),
    FOCUS(R.string.home_screen_profiles),
    LIBRARY(R.string.app_library),
    SMART(R.string.suggestions_and_island),
    WIDGETS(R.string.widgets),
    WEATHER(R.string.weather),
    PHOTOS(R.string.widget_photos),
    SEARCH(R.string.search_2),
    GESTURES(R.string.gestures),
    PRIVACY(R.string.privacy_and_biometrics),
    BACKUP(R.string.backup),
    DIAGNOSTICS(R.string.diagnostics);

    val title: String get() = str(titleRes)
}

/** Ile zdjęć ma ramka z tego źródła, które jest wybrane. Zanim folder się wczyta, stoi tu jego nazwa. */
internal fun photoSourceValue(settings: LauncherSettings, inFolder: PhotoFolder.Content?): String? {
    val folder = settings.photoWidgetFolder ?: return settings.photoWidgetFiles.size.takeIf { it > 0 }?.toString()
    return inFolder?.takeIf { it.tree == folder }?.files?.size?.toString() ?: PhotoFolder.name(folder).ifEmpty { null }
}

/** Słowa, po których szukajka na ekranie głównym znajduje podstronę. */
private val settingsSearchKeywords: Map<SettingsRoute, Int> = mapOf(
    SettingsRoute.UPDATES to R.string.ota_github_version_update_download_install,
    SettingsRoute.THEME to R.string.theme_fluid_glass_lens_refracted_wallpaper,
    SettingsRoute.APPEARANCE to R.string.preset_glass_clarity_transparency_prism_refr,
    SettingsRoute.ICONS to R.string.icons_icon_pack_style_color_colour,
    SettingsRoute.GRID to R.string.grid_columns_layout_labels_captions,
    SettingsRoute.PAGES to R.string.pages_home_screen_remove_clear_sort,
    SettingsRoute.FOCUS to R.string.profiles_focus_schedule_work_modes,
    SettingsRoute.LIBRARY to R.string.library_apps_new_apps_hidden_shortcuts,
    SettingsRoute.SMART to R.string.suggestions_smart_hints_island_activity_musi,
    SettingsRoute.WIDGETS to R.string.widgets_notifications_music_calendar_adaptiv,
    SettingsRoute.WEATHER to R.string.weather_city_gps_location_open_meteo,
    SettingsRoute.PHOTOS to R.string.photos_album_frame_photo_widget,
    SettingsRoute.SEARCH to R.string.search_find_contacts_auto_launch,
    SettingsRoute.GESTURES to R.string.gestures_swipe_up_down,
    SettingsRoute.PRIVACY to R.string.privacy_biometrics_fingerprint_hidden_locked,
    SettingsRoute.BACKUP to R.string.backup_export_import_nivertbackup_aes_automa,
    SettingsRoute.DIAGNOSTICS to R.string.diagnostics_error_crash_log_report
)

private fun foldForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

@Composable
fun LauncherSettingsDialog(
    dialogState: SettingsDialogState,
    actions: SettingsDialogActions,
    openAppearanceFirst: Boolean = false,
    /** Ktoś przyszedł po aktualizację: z popupu albo z powiadomienia. */
    openUpdates: Boolean = false,
    onUpdatesOpened: () -> Unit = {},
    /** false = nad Ustawieniami leży inne okno i Wstecz należy do niego, a nie do podstrony pod spodem. */
    isOnTop: Boolean = true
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

    LaunchedEffect(openUpdates) {
        if (!openUpdates) return@LaunchedEffect
        if (route != SettingsRoute.UPDATES) navigateTo(SettingsRoute.UPDATES)
        onUpdatesOpened()
    }

    // Arkusz potwierdzenia ma pierwszeństwo przed powrotem do listy.
    BackHandler(enabled = isOnTop && confirmRequest != null) { confirmRequest = null }

    // Systemowy gest wstecz (Android 14+ z przewidywanym powrotem): podstrona jedzie za palcem.
    // Na starszych wersjach flow kończy się od razu i działa jak zwykły BackHandler.
    PredictiveBackHandler(enabled = isOnTop && confirmRequest == null && route != SettingsRoute.ROOT) { progress ->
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
    // Podstrony wjeżdżają z boku po tapecie, która stoi w miejscu.
    val windowMoves = LocalGlassMoves.current
    val pageMoves = remember<() -> Unit>(windowMoves) { { windowMoves(); pageProgress.value } }
    val dropVeil = surface.copy(alpha = surface.alpha * DROP_VEIL)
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
        LocalGlassMoves provides pageMoves,
        LocalSettingsConfirm provides { request -> confirmRequest = request }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .silentClick(onDismiss)
                .statusBarsPadding()
                .navigationBarsPadding()
                .ownKeyboardPadding()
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
                    veil = dropVeil,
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
                        SettingsPageColumn(rootScroll, dropVeil) {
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
                                SettingsPageColumn(rememberScrollState(), dropVeil) {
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

/** Jaką część koloru okna dostają karty. Pod napisami jest ostra tapeta, więc pełną. */
private const val DROP_VEIL = 1f

@Composable
private fun SettingsTopBar(
    veil: Color,
    sub: SettingsRoute?,
    progress: Float,
    rootTitleAlpha: Float,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    WithGlassDrops(veil, inWindow = true) { drops ->
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .then(drops)
            .padding(horizontal = 12.dp)
    ) {
        if (sub != null && progress > 0.01f) {
            CompositionLocalProvider(LocalRimFade provides { progress }) {
                SettingsGlassBackButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .graphicsLayer { alpha = progress }
                )
            }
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
            CompositionLocalProvider(LocalRimFade provides { 1f - progress }) {
                SettingsGlassPill(
                    onClick = onDone,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer { alpha = 1f - progress }
                ) {
                    Text(text = str(R.string.done), color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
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
    veil: Color,
    content: @Composable ColumnScope.() -> Unit
) = WithGlassDrops(veil, inWindow = true) { drops ->
    Column(
        verticalArrangement = Arrangement.spacedBy(26.dp),
        modifier = Modifier
            .fillMaxSize()
            .scrollFadeEdges(scroll)
            .then(drops)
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
    val hasOtaBadge = otaState.hasUpdate
    val hasCrash = remember { !CrashLog.getLastCrash(context).isNullOrBlank() }
    val presetName = currentPresetName(settings, dialogState.customPresets)
    val profileName = dialogState.focusProfiles.firstOrNull { it.id == dialogState.activeProfileId }?.title

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = str(R.string.settings),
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
                    foldForSearch(settingsSearchKeywords[r]?.let { str(it) }.orEmpty()).contains(query))
        }
        val guideMatches = foldForSearch(str(R.string.guide)).contains(query)
        val tourMatches = foldForSearch(str(R.string.tour)).contains(query)
        if (matches.isEmpty() && !guideMatches && !tourMatches) {
            Text(
                text = str(R.string.no_results_for, searchQuery.trim()),
                color = SettingsTokens.Secondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
            )
        } else {
            SettingsGroup(header = str(R.string.results), separatorInset = SettingsTokens.IconInset) {
                matches.forEach { r ->
                    val (icon, color) = routeIcon(r)
                    SettingsNavRow(label = r.title, icon = icon, iconColor = color, onClick = { onNavigate(r) })
                }
                if (guideMatches) {
                    SettingsNavRow(label = str(R.string.guide), icon = LiquidIconKind.COMPASS, iconColor = SettingsTokens.Indigo, onClick = actions.onOpenGuide)
                }
                if (tourMatches) {
                    SettingsNavRow(label = str(R.string.tour), icon = LiquidIconKind.PIN, iconColor = SettingsTokens.Indigo, onClick = actions.onOpenTour)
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
            value = if (settings.hasThemedIcons) str(R.string.from_theme) else settings.iconStyle.label
        )
        RootRow(SettingsRoute.GRID, onNavigate, value = "${settings.gridCols}×6")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val context = LocalContext.current
            SettingsNavRow(
                label = str(R.string.language),
                icon = LiquidIconKind.GLOBE,
                iconColor = SettingsTokens.Blue,
                value = str(R.string.language_name),
                onClick = { AppText.openLanguageSettings(context) }
            )
        }
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(SettingsRoute.PAGES, onNavigate, value = strCount(R.plurals.pages, dialogState.pageCount))
        RootRow(SettingsRoute.FOCUS, onNavigate, value = profileName)
        RootRow(SettingsRoute.LIBRARY, onNavigate)
    }
    val inFolder by PhotoFolder.content.collectAsState()
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        RootRow(
            SettingsRoute.SMART,
            onNavigate,
            value = when {
                settings.smartSuggestionsEnabled && settings.liquidIslandEnabled -> str(R.string.on_2)
                settings.smartSuggestionsEnabled || settings.liquidIslandEnabled -> str(R.string.partly)
                else -> str(R.string.off)
            }
        )
        RootRow(SettingsRoute.WIDGETS, onNavigate)
        RootRow(SettingsRoute.WEATHER, onNavigate, value = cityTitle(settings.weatherCity))
        RootRow(
            SettingsRoute.PHOTOS,
            onNavigate,
            value = photoSourceValue(settings, inFolder)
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
            value = if (dialogState.autoBackupStatus.enabled) str(R.string.every_7_days) else str(R.string.manual)
        )
        SettingsNavRow(
            label = str(R.string.guide),
            icon = LiquidIconKind.COMPASS,
            iconColor = SettingsTokens.Indigo,
            onClick = actions.onOpenGuide
        )
        SettingsNavRow(
            label = str(R.string.tour),
            icon = LiquidIconKind.PIN,
            iconColor = SettingsTokens.Indigo,
            onClick = actions.onOpenTour
        )
        SettingsNavRow(
            label = str(R.string.default_launcher),
            icon = LiquidIconKind.HOME,
            iconColor = SettingsTokens.Orange,
            onClick = actions.onOpenHomeSettings
        )
        RootRow(SettingsRoute.DIAGNOSTICS, onNavigate, value = if (hasCrash) str(R.string.n1_report) else null)
    }

    Text(
        text = str(R.string.nivert_private_launcher_updates_via_github),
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

internal fun currentPresetName(settings: LauncherSettings, customPresets: List<AppearancePreset>): String {
    fun matches(p: AppearancePreset) = settings.iconStyle == p.iconStyle &&
        settings.iconShape == p.iconShape &&
        settings.depth3DMode == p.depth3DMode &&
        settings.prismGlassEnabled == p.prismGlassEnabled &&
        settings.adaptiveWallpaperTint == p.adaptiveWallpaperTint &&
        abs(settings.glassClarity - settings.copy(glassDarkness = p.glassDarkness).glassClarity) < 0.02f &&
        (p.liquidLensEnabled == null || settings.liquidLensEnabled == p.liquidLensEnabled)
    return builtInAppearancePresets().firstOrNull(::matches)?.title
        ?: customPresets.firstOrNull(::matches)?.title
        ?: str(R.string.custom)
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
            .settingsGlassSurface(glass, RoundedCornerShape(50), ROUND)
            .padding(horizontal = 14.dp)
    ) {
        LiquidIcon(LiquidIconKind.SEARCH, size = 17.dp, tint = LiquidColors.ink(alpha = 0.72f))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(text = str(R.string.search), color = LiquidColors.ink(alpha = 0.60f), fontSize = SettingsTokens.LabelSize)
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
            .settingsGlassSurface(glass, shape, 26.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        NivertLogo(size = 56.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = "Nivert", color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = str(R.string.version_build, otaState.currentVersionName, otaState.currentVersionCode),
                color = SettingsTokens.Secondary,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (hasUpdate) str(R.string.update_available) else str(R.string.updates_and_whats_new),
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
    var autoCheck by remember { mutableStateOf(OtaHub.isAutoCheckEnabled(context)) }
    var autoDownload by remember { mutableStateOf(OtaHub.isAutoDownloadEnabled(context)) }
    var autoInstall by remember { mutableStateOf(OtaHub.isAutoInstallEnabled(context)) }

    UpdateCard(otaState)

    SettingsGroup {
        SettingsToggleRow(
            label = str(R.string.check_in_the_background),
            checked = autoCheck,
            onCheckedChange = { enabled ->
                autoCheck = enabled
                OtaHub.setAutoCheckEnabled(context, enabled)
            }
        )
        SettingsToggleRow(
            label = str(R.string.download_over_wifi),
            subtitle = str(R.string.only_on_unmetered_networks),
            checked = autoDownload,
            onCheckedChange = { enabled ->
                autoDownload = enabled
                OtaHub.setAutoDownloadEnabled(context, enabled)
            }
        )
        SettingsToggleRow(
            label = str(R.string.install_when_screen_is_off),
            subtitle = str(R.string.without_asking_while_phone_rests),
            checked = autoInstall,
            onCheckedChange = { enabled ->
                autoInstall = enabled
                OtaHub.setAutoInstallEnabled(context, enabled)
            }
        )
    }

    // Zgody widać tylko wtedy, gdy ich brakuje.
    var mayInstall by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    LifecycleResumeEffect(Unit) {
        mayInstall = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    if (!hasPostNotificationsAccess || !mayInstall) {
        SettingsGroup {
            if (!hasPostNotificationsAccess) {
                SettingsActionRow(
                    label = str(R.string.turn_on_update_notifications),
                    onClick = actions.onRequestPostNotifications
                )
            }
            if (!mayInstall) {
                SettingsActionRow(
                    label = str(R.string.allow_installing_updates),
                    onClick = {
                        openSystemActivity(
                            context,
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    }
                )
            }
        }
    }

    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(
            label = str(R.string.whats_new),
            icon = LiquidIconKind.SPARKLES,
            iconColor = SettingsTokens.Purple,
            onClick = {
                actions.onOpenWhatsNew()
            }
        )
        SettingsNavRow(
            label = str(R.string.report_a_bug),
            icon = LiquidIconKind.MESSAGE,
            iconColor = SettingsTokens.Orange,
            onClick = { SystemActions.openPage(context, OtaHub.PROJECT_PAGE + "/issues/new/choose") }
        )
        SettingsNavRow(
            label = str(R.string.source_code_and_licence),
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
        header = str(R.string.theme),
        footer = str(R.string.changes_the_look_of_the_whole)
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
        header = str(R.string.appearance),
        footer = str(R.string.follow_system_switches_the_theme_together) +
            if (isGlassTheme) {
                ""
            } else {
                str(R.string.opacity_applies_to_widgets_the_dock)
            }
    ) {
        SettingsSegmentedRow(
            options = ThemeMode.entries.map { it.label },
            selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
            onSelect = { index -> onUpdateSettings(settings.copy(themeMode = ThemeMode.entries[index])) }
        )
        if (!isGlassTheme) {
            SettingsSliderRow(
                label = str(R.string.card_opacity),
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
            header = str(R.string.only_in_this_theme),
            footer = str(R.string.presets_and_the_prism_are_in)
        ) {
            SettingsSliderRow(
                label = str(R.string.glass_transparency),
                valueText = { "${(it * 100).roundToInt()}%" },
                value = 1f - settings.glassClarity,
                valueRange = 0f..1f,
                onValueChange = { onUpdateSettings(settings.withGlassClarity(1f - it)) }
            )
            if (lensSupported()) {
                SettingsToggleRow(
                    label = str(R.string.lens),
                    subtitle = str(R.string.the_edges_of_the_glass_bend),
                    checked = settings.liquidLensEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(liquidLensEnabled = it)) }
                )
            }
        }
        if (lensSupported() && settings.liquidLensEnabled) WallpaperLensGroup(settings, actions)
        }
        ThemeStyle.PALETTE -> SettingsGroup(
            header = str(R.string.only_in_this_theme),
            footer = str(R.string.icons_you_set_by_hand_keep)
        ) {
            SettingsToggleRow(
                label = str(R.string.change_icons_with_the_theme),
                subtitle = str(R.string.round_in_palette_colours),
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
            SettingsSegmentedRow(
                label = str(R.string.n3d_effect),
                options = Depth3DMode.entries.map { it.label },
                selectedIndex = Depth3DMode.entries.indexOf(settings.depth3DMode),
                onSelect = { index -> onUpdateSettings(settings.copy(depth3DMode = Depth3DMode.entries[index])) }
            )
            SettingsToggleRow(
                label = str(R.string.palette_from_wallpaper),
                subtitle = str(R.string.off_standard_violet),
                checked = settings.paletteFromWallpaper,
                onCheckedChange = { onUpdateSettings(settings.copy(paletteFromWallpaper = it)) }
            )
            SettingsSliderRow(
                label = str(R.string.card_corner_radius),
                valueText = { "${it.roundToInt()}" },
                value = settings.paletteCardRadius,
                valueRange = PaletteTokens.MIN_CARD_RADIUS..PaletteTokens.MAX_CARD_RADIUS,
                onValueChange = { onUpdateSettings(settings.copy(paletteCardRadius = it.roundToInt().toFloat())) }
            )
        }
        ThemeStyle.CLASSIC -> SettingsGroup(
            header = str(R.string.only_in_this_theme),
            footer = str(R.string.icons_you_set_by_hand_keep)
        ) {
            SettingsToggleRow(
                label = str(R.string.change_icons_with_the_theme),
                subtitle = str(R.string.rounded_squares_in_full_colour),
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
            SettingsSegmentedRow(
                label = str(R.string.n3d_effect),
                options = Depth3DMode.entries.map { it.label },
                selectedIndex = Depth3DMode.entries.indexOf(settings.depth3DMode),
                onSelect = { index -> onUpdateSettings(settings.copy(depth3DMode = Depth3DMode.entries[index])) }
            )
            SettingsToggleRow(
                label = str(R.string.blurred_background_under_windows),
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
    // Bez tego wygląda to na awarię: zdjęcie się ustawia, a szkła dalej nie ma.
    val isLight = settings.isLight(rememberPowerSaveMode().value)
    // Przy lżejszym wyglądzie zdjęcia nie ma w pamięci, ale dalej jest wybrane. Bitmapa w kluczu, bo zmienia się razem z plikiem.
    val context = LocalContext.current
    val isChosen = photo != null || isLight && remember(photo) { WallpaperCopy.saved(context) }
    SettingsGroup(
        header = str(R.string.wallpaper_in_glass),
        footer = str(R.string.nivert_sets_the_chosen_photo_as)
    ) {
        SettingsToggleRow(
            label = str(R.string.refracted_wallpaper_in_glass),
            subtitle = str(if (isLight) R.string.glass_off_battery_saver else R.string.full_glass_in_widgets_the_dock),
            checked = settings.wallpaperLensEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.withWallpaperInGlass(it)) }
        )
        if (settings.wallpaperLensEnabled) {
            SettingsNavRow(
                label = str(R.string.wallpaper_photo),
                value = if (isChosen) str(R.string.change) else str(R.string.choose),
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

@Composable
private fun GlassAppearanceGroups(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    var showSavePreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val builtInPresets = remember { builtInAppearancePresets() }
    val currentName = currentPresetName(settings, dialogState.customPresets)

    SettingsGroup(header = str(R.string.presets)) {
        SettingsCustomRow {
            EvenChips(modifier = Modifier.fillMaxWidth()) {
                builtInPresets.forEach { preset ->
                    PresetChip(
                        name = preset.title,
                        selected = preset.title == currentName,
                        onClick = { actions.onApplyPreset(preset) }
                    )
                }
                dialogState.customPresets.forEach { preset ->
                    PresetChip(
                        name = preset.title,
                        selected = preset.title == currentName,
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
                placeholder = str(R.string.preset_name),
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
                        text = str(R.string.save),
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
            SettingsActionRow(label = str(R.string.save_the_current_look_as_a), onClick = { showSavePreset = true })
        }
    }

    var previewClarity by remember(settings.glassClarity) { mutableFloatStateOf(settings.glassClarity) }
    SettingsGroup(
        header = str(R.string.glass),
        footer = str(R.string.the_wallpaper_stays_100_sharp_blur)
    ) {
        SettingsCustomRow {
            GlassPreview(settings) { previewClarity }
        }
        SettingsSliderRow(
            label = str(R.string.glass_transparency),
            valueText = { "${(it * 100).roundToInt()}%" },
            value = 1f - settings.glassClarity,
            valueRange = 0f..1f,
            onPreview = { previewClarity = 1f - it },
            onValueChange = { onUpdateSettings(settings.withGlassClarity(1f - it)) }
        )
        SettingsToggleRow(
            label = str(R.string.prism_refraction),
            checked = settings.prismGlassEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(prismGlassEnabled = it)) }
        )
        SettingsToggleRow(
            label = str(R.string.adapt_glass_to_the_wallpaper),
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
            Text(text = str(R.string.glass_preview), color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
    SettingsGroup(header = str(R.string.screen)) {
        SettingsToggleRow(
            label = str(R.string.hide_navigation_bar),
            subtitle = str(R.string.full_screen),
            checked = settings.hideNavigationBar,
            onCheckedChange = { onUpdateSettings(settings.copy(hideNavigationBar = it)) }
        )
        SettingsToggleRow(
            label = str(R.string.scroll_long_texts),
            subtitle = if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                str(R.string.widgets_and_island)
            } else {
                str(R.string.not_working_animations_are_turned_off)
            },
            checked = settings.marqueeTextEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(marqueeTextEnabled = it)) }
        )
        SettingsToggleRow(
            label = str(R.string.lighter_on_battery_saver),
            subtitle = str(R.string.lighter_on_battery_saver_what),
            checked = settings.lightOnBatterySaver,
            onCheckedChange = { onUpdateSettings(settings.copy(lightOnBatterySaver = it)) }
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
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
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
        header = str(R.string.icon_pack),
        footer = if (packs.isEmpty()) {
            str(R.string.finds_icon_packs_installed_on_your)
        } else {
            str(R.string.packs_work_with_all_glass_and)
        }
    ) {
        SettingsCheckRow(
            label = str(R.string.system),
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
        SettingsGroup(footer = if (settings.hasThemedIcons) str(R.string.icon_style_and_shape_are_now) else null) {
            SettingsToggleRow(
                label = str(R.string.change_icons_with_the_theme),
                checked = settings.themeIconsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(themeIconsEnabled = it)) }
            )
        }
    }

    if (!settings.hasThemedIcons) {
        SettingsGroup(header = str(R.string.icon_style)) {
            SettingsSegmentedRow(
                options = IconStyle.entries.map { it.label },
                selectedIndex = IconStyle.entries.indexOf(settings.iconStyle),
                onSelect = { index -> onUpdateSettings(settings.copy(iconStyle = IconStyle.entries[index])) }
            )
        }
    }

    if (settings.iconStyle == IconStyle.TINTED && !settings.hasThemedIcons) {
        val previewTint = glassPalette.effectiveIconTintColor(settings)
        SettingsGroup(header = str(R.string.tint)) {
            SettingsToggleRow(
                label = str(R.string.colour_from_wallpaper),
                checked = settings.tintFollowWallpaper,
                onCheckedChange = { onUpdateSettings(settings.copy(tintFollowWallpaper = it)) }
            )
            if (!settings.tintFollowWallpaper) {
                SettingsCustomRow {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = str(R.string.hue),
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
                label = str(R.string.intensity),
                valueText = { "${(it * 100).roundToInt()}%" },
                value = settings.tintStrength,
                valueRange = 0.35f..1.0f,
                onValueChange = { onUpdateSettings(settings.copy(tintStrength = it)) }
            )
        }
    }

    SettingsGroup(header = if (settings.hasThemedIcons) str(R.string.size) else str(R.string.shape_and_size)) {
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
            label = str(R.string.icon_size),
            valueText = { "${(it * 100).roundToInt()}%" },
            value = settings.iconScale,
            valueRange = 0.80f..1.20f,
            onValueChange = { onUpdateSettings(settings.copy(iconScale = it.coerceIn(0.80f, 1.20f))) }
        )
    }

    SettingsGroup(
        header = str(R.string.n3d_effect),
        footer = str(R.string.depth_of_icons_and_glass_and)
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
    SettingsGroup(header = str(R.string.grid_layout), footer = strCount(R.plurals.grid_size, settings.gridCols)) {
        SettingsSegmentedRow(
            options = gridOptions.map { "$it×6" },
            selectedIndex = gridOptions.indexOf(settings.gridCols).coerceAtLeast(0),
            onSelect = { index -> actions.onUpdateSettings(settings.copy(gridCols = gridOptions[index])) }
        )
    }
    SettingsGroup {
        SettingsToggleRow(
            label = str(R.string.labels_under_icons),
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
        header = str(R.string.page_of, current, pageCount),
        footer = str(R.string.apps_removed_from_the_home_screen)
    ) {
        if (pageCount > 1) {
            SettingsActionRow(
                label = str(R.string.keep_only_page_1),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.keep_only_the_first_page),
                            message = strCount(R.plurals.removes_pages, pageCount - 1),
                            confirmLabel = str(R.string.keep_only_page_1)
                        ) {
                            actions.onKeepOnlyFirstPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
            SettingsActionRow(
                label = str(R.string.remove_current_page),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.remove_page, current),
                            confirmLabel = str(R.string.remove_page_2)
                        ) {
                            actions.onDeleteCurrentPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
        }
        SettingsActionRow(
            label = str(R.string.clear_current_page),
            danger = true,
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = str(R.string.clear_page, current),
                        message = str(R.string.the_page_stays_its_icons_go),
                        confirmLabel = str(R.string.clear_page_2)
                    ) {
                        actions.onClearCurrentPage()
                        actions.onDismiss()
                    }
                )
            }
        )
    }

    SettingsGroup(header = str(R.string.tidy_up_and_sort), separatorInset = SettingsTokens.IconInset) {
        SettingsActionRow(
            label = str(R.string.close_gaps),
            icon = LiquidIconKind.SPARKLES,
            iconColor = SettingsTokens.Blue,
            onClick = {
                actions.onCompactLayout()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.most_used_first),
            icon = LiquidIconKind.FLAME,
            iconColor = SettingsTokens.Orange,
            onClick = {
                actions.onSortByUsage()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.group_into_folders_by_topic),
            icon = LiquidIconKind.FOLDER,
            iconColor = SettingsTokens.Purple,
            onClick = {
                actions.onGroupByCategory()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.sort_alphabetically_a_z),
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
    SettingsGroup(
        footer = str(R.string.modes_explained),
        separatorInset = SettingsTokens.IconInset
    ) {
        dialogState.focusProfiles.forEach { profile ->
            SettingsModeRow(
                label = profile.title,
                subtitle = FocusProfileEngine.describe(profile, dialogState.pageCount, dialogState.customPresets),
                icon = FocusProfileEngine.icon(profile),
                selected = profile.id == dialogState.activeProfileId,
                onSelect = { actions.onSelectFocusProfile(profile.id) },
                onEdit = { actions.onEditFocusProfile(profile) }
            )
        }
    }
    val hasHours = dialogState.focusProfiles.any { it.scheduleEnabled }
    SettingsGroup(
        footer = if (hasHours) str(R.string.modes_after_hours) else str(R.string.modes_no_hours)
    ) {
        SettingsToggleRow(
            label = str(R.string.automatic_schedule),
            checked = dialogState.autoProfileScheduleEnabled,
            onCheckedChange = actions.onToggleAutoProfileSchedule
        )
    }
}

@Composable
private fun LibraryPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(footer = str(R.string.newly_installed_apps_dont_clutter_the)) {
        SettingsToggleRow(
            label = str(R.string.new_apps_only_in_the_library),
            checked = settings.newAppsToLibraryOnly,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(newAppsToLibraryOnly = it)) }
        )
    }
    if (dialogState.hiddenFromHomeCount > 0) {
        SettingsGroup {
            SettingsActionRow(
                label = str(R.string.restore_home_screen_shortcuts, dialogState.hiddenFromHomeCount),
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
        header = str(R.string.access),
        footer = str(R.string.notifications_power_the_music_and_notificati),
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsNavRow(
            label = str(R.string.notifications_and_music),
            icon = LiquidIconKind.BELL,
            iconColor = SettingsTokens.Red,
            value = if (dialogState.hasNotificationAccess) str(R.string.on_2) else str(R.string.off),
            onClick = actions.onOpenNotificationSettings
        )
        SettingsNavRow(
            label = str(R.string.calendar_2),
            icon = LiquidIconKind.CALENDAR,
            iconColor = SettingsTokens.Orange,
            value = if (dialogState.hasCalendarAccess) str(R.string.on_3) else str(R.string.off_2),
            onClick = actions.onRequestCalendarAccess
        )
    }
    SettingsGroup(
        header = str(R.string.adaptive_stack),
        footer = str(R.string.the_stack_brings_up_music_while) + "\n\n" + str(R.string.currency_data)
    ) {
        SettingsToggleRow(
            label = str(R.string.switch_by_context),
            checked = settings.smartStackEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartStackEnabled = it)) }
        )
    }
}

@Composable
private fun WeatherPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    var cityInput by remember(settings.weatherCity) { mutableStateOf(cityTitle(settings.weatherCity)) }
    SettingsGroup(header = str(R.string.city), footer = str(R.string.weather_data_open_meteo)) {
        SettingsValueRow(label = str(R.string.current), value = cityTitle(settings.weatherCity))
        SettingsTextFieldRow(
            value = cityInput,
            onValueChange = { cityInput = it },
            placeholder = str(R.string.city_name),
            onDone = { actions.onSearchCity(cityInput) },
            trailing = {
                Text(
                    text = str(R.string.set),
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
    SettingsGroup(header = str(R.string.units), footer = str(R.string.automatic_follows_your_phone)) {
        SettingsSegmentedRow(
            options = TemperatureUnit.entries.map { it.label },
            selectedIndex = settings.temperatureUnit.ordinal,
            onSelect = { index -> actions.onUpdateSettings(settings.copy(temperatureUnit = TemperatureUnit.entries[index])) }
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsActionRow(
            label = str(R.string.detect_city_with_gps),
            icon = LiquidIconKind.PIN,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onDetectGps
        )
        SettingsToggleRow(
            label = str(R.string.follow_my_location_automatically),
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
    val folder = settings.photoWidgetFolder
    val inFolder by PhotoFolder.content.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(folder) { if (folder != null) PhotoFolder.refresh(context, folder) }

    SettingsGroup(footer = str(if (folder == null) R.string.album_or_folder_hint else R.string.folder_photos_hint)) {
        SettingsSegmentedRow(
            options = listOf(str(R.string.my_album), str(R.string.phone_folder)),
            selectedIndex = if (folder == null) 0 else 1,
            // Folder włącza się dopiero, gdy ktoś go wskaże w oknie systemu.
            onSelect = { if (it == 0) actions.onUseAlbum() else if (folder == null) actions.onPickPhotoFolder() }
        )
        if (folder != null) {
            val found = inFolder?.takeIf { it.tree == folder }?.files
            SettingsValueRow(
                label = PhotoFolder.name(folder).ifEmpty { str(R.string.phone_folder) },
                value = found?.let { strCount(R.plurals.photo_count, it.size) } ?: "…"
            )
            SettingsActionRow(label = str(R.string.change_folder), onClick = actions.onPickPhotoFolder)
        }
        SettingsToggleRow(
            label = str(R.string.change_photos_automatically),
            checked = settings.photoWidgetAutoRotate,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(photoWidgetAutoRotate = it)) }
        )
    }
    if (folder == null) SettingsGroup(
        header = str(R.string.album, count),
        footer = str(R.string.tap_a_photo_to_remove_it).takeIf { count > 0 }
    ) {
        if (count > 0) AlbumStrip(settings.photoWidgetFiles) { name ->
            confirm(
                SettingsConfirmRequest(
                    title = str(R.string.remove_this_photo),
                    message = str(R.string.only_from_the_frame),
                    confirmLabel = str(R.string.remove_photo),
                    onConfirm = { actions.onRemovePhoto(name) }
                )
            )
        }
        SettingsActionRow(
            label = if (count == 0) str(R.string.choose_photos) else str(R.string.add_more_photos),
            onClick = actions.onPickPhotoWidgetImages
        )
    }
    if (settings.photoWidgetAutoRotate) PhotoPaceGroup(settings.photoWidgetSeconds) {
        actions.onUpdateSettings(settings.copy(photoWidgetSeconds = it))
    }
    if (count > 0 && folder == null) {
        SettingsGroup {
            SettingsActionRow(
                label = str(R.string.clear_album),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.clear_the_photo_widget_album),
                            message = strCount(R.plurals.removes_photos, count),
                            confirmLabel = str(R.string.clear_album),
                            onConfirm = actions.onClearPhotoWidgetAlbum
                        )
                    )
                }
            )
        }
    }
}

/** Cały album w jednym przewijanym rzędzie, od najnowszych. Miniatury wczytują się dopiero, gdy je widać. */
@Composable
private fun AlbumStrip(files: List<String>, onTap: (String) -> Unit) {
    val context = LocalContext.current
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
    ) {
        items(files.asReversed(), key = { it }) { name ->
            var thumb by remember(name) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(name) { thumb = PhotoWidgetHub.loadThumb(context, name) }
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LiquidColors.ink(alpha = 0.10f))
                    .clickable(onClickLabel = str(R.string.remove_photo)) { onTap(name) }
            ) {
                thumb?.let {
                    Image(it, str(R.string.photo_in_the_widget), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Gotowe czasy pod ręką, a „Własny” odsłania suwak od kilku sekund do godziny. */
@Composable
private fun PhotoPaceGroup(seconds: Int, onChange: (Int) -> Unit) {
    var custom by remember { mutableStateOf(seconds !in PhotoPace.PRESETS) }
    SettingsGroup(header = str(R.string.new_photo_every)) {
        SettingsSegmentedRow(
            options = PhotoPace.PRESETS.map(PhotoPace::text) + str(R.string.custom_time),
            selectedIndex = if (custom) PhotoPace.PRESETS.size else PhotoPace.PRESETS.indexOf(seconds),
            onSelect = { index ->
                custom = index == PhotoPace.PRESETS.size
                PhotoPace.PRESETS.getOrNull(index)?.let(onChange)
            }
        )
        if (custom) SettingsSliderRow(
            label = str(R.string.time_2),
            valueText = { PhotoPace.text(PhotoPace.STEPS[it.roundToInt()]) },
            value = PhotoPace.step(seconds).toFloat(),
            valueRange = 0f..PhotoPace.STEPS.lastIndex.toFloat(),
            onValueChange = { onChange(PhotoPace.STEPS[it.roundToInt()]) }
        )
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
        header = str(R.string.smart_suggestions),
        footer = str(R.string.the_launcher_learns_what_you_use)
    ) {
        SettingsToggleRow(
            label = str(R.string.app_suggestions),
            checked = settings.smartSuggestionsEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartSuggestionsEnabled = it)) }
        )
        SettingsValueRow(label = str(R.string.remembered_launches), value = events.size.toString())
        SettingsActionRow(
            label = str(R.string.clear_suggestion_history),
            danger = true,
            enabled = events.isNotEmpty(),
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = str(R.string.clear_suggestion_history_2),
                        message = str(R.string.suggestions_will_start_learning_again_usage),
                        confirmLabel = str(R.string.clear_history)
                    ) {
                        SmartSuggestionsHub.clear(context)
                    }
                )
            }
        )
    }

    SettingsGroup(
        header = str(R.string.island),
        footer = str(R.string.a_glass_pill_at_the_top),
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsToggleRow(
            label = str(R.string.island),
            checked = settings.liquidIslandEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandEnabled = it)) }
        )
        if (settings.liquidIslandEnabled) {
            SettingsToggleRow(
                label = str(R.string.messages_on_the_island),
                checked = settings.liquidIslandMessages,
                onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandMessages = it)) }
            )
        }
        if (!dialogState.hasNotificationAccess) {
            SettingsNavRow(
                label = str(R.string.notification_access),
                icon = LiquidIconKind.BELL,
                iconColor = SettingsTokens.Red,
                value = str(R.string.off_2),
                onClick = actions.onOpenNotificationSettings
            )
        }
    }
}

@Composable
private fun SearchPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(footer = str(R.string.opens_the_app_automatically_when_exactly)) {
        SettingsToggleRow(
            label = str(R.string.auto_launch),
            checked = settings.searchAutoLaunch,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(searchAutoLaunch = it)) }
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(
            label = str(R.string.contacts_in_search),
            icon = LiquidIconKind.PERSON,
            iconColor = SettingsTokens.Gray,
            value = if (dialogState.hasContactsAccess) str(R.string.on_2) else str(R.string.off),
            onClick = actions.onRequestContactsAccess
        )
    }
}

@Composable
private fun GesturesPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(
        header = str(R.string.screen_menu),
        footer = str(R.string.works_even_when_there_is_no)
    ) {
        SettingsValueRow(label = str(R.string.hold_search), value = str(R.string.screen_menu))
    }
    SettingsGroup(header = str(R.string.swipe_up)) {
        GestureAction.entries.forEach { action ->
            SettingsCheckRow(
                label = action.label,
                selected = settings.swipeUpAction == action,
                onClick = { actions.onUpdateSettings(settings.copy(swipeUpAction = action)) }
            )
        }
    }
    SettingsGroup(header = str(R.string.swipe_down)) {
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
        footer = str(R.string.hold_an_app_icon_and_choose)
    ) {
        SettingsValueRow(label = str(R.string.require_biometrics), value = dialogState.lockedAppsCount.toString())
        SettingsValueRow(label = str(R.string.hidden), value = dialogState.hiddenAppsCount.toString())
        SettingsValueRow(label = str(R.string.locked), value = dialogState.hiddenLockedAppsCount.toString())
    }
}

@Composable
private fun BackupPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val confirm = LocalSettingsConfirm.current
    SettingsGroup(
        header = str(R.string.full_backup_nivertbackup),
        footer = str(R.string.packs_your_layout_dock_folders_profiles),
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsActionRow(
            label = str(R.string.export_backup),
            icon = LiquidIconKind.UPLOAD,
            iconColor = SettingsTokens.Green,
            onClick = actions.onExportBackup
        )
        SettingsActionRow(
            label = str(R.string.import_backup),
            icon = LiquidIconKind.DOWNLOAD,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onImportBackup
        )
    }

    if (dialogState.hasPreMigrationBackup) {
        SettingsGroup(header = str(R.string.save_from_before_the_update)) {
            SettingsActionRow(
                label = str(R.string.restore_the_save_from_before_the),
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.restore_the_layout_from_before_the),
                            message = str(R.string.it_will_replace_the_current_layout),
                            confirmLabel = str(R.string.restore),
                            onConfirm = actions.onRestorePreMigrationBackup
                        )
                    )
                }
            )
            SettingsActionRow(
                label = str(R.string.delete_old_copy),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.delete_the_save_from_before_the),
                            confirmLabel = str(R.string.delete_copy),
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
            str(R.string.not_done_yet)
        } else {
            Instant.ofEpochMilli(status.lastBackupEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
                .format(DateTimeFormatter.ofPattern(AppText.datePattern("dd.MM.yyyy") + " " + AppText.timePattern(), AppText.locale))
        }
    }
    SettingsGroup(
        header = str(R.string.automatic_backup),
        footer = str(R.string.saves_a_nivertbackup_file_in_the, AutoBackupPolicy.MAX_KEPT_BACKUPS)
    ) {
        SettingsToggleRow(
            label = str(R.string.every_week),
            checked = status.enabled,
            onCheckedChange = actions.onToggleAutoBackup
        )
        SettingsValueRow(label = "Folder", value = if (status.hasFolder) status.folderDisplayName else str(R.string.not_selected))
        SettingsValueRow(label = str(R.string.last_backup), value = lastLabel)
        if (status.lastError.isNotBlank()) {
            SettingsValueRow(label = str(R.string.last_error), value = status.lastError, valueColor = LiquidColors.adapt(Color(0xFFFFB74D), LiquidColors.LightWarning))
        }
        SettingsActionRow(
            label = if (status.hasFolder) str(R.string.change_folder) else str(R.string.choose_folder),
            onClick = actions.onPickAutoBackupFolder
        )
        if (status.hasFolder) {
            SettingsActionRow(
                label = if (dialogState.isRunningAutoBackup) str(R.string.saving_backup) else str(R.string.back_up_now),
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
        SettingsGroup(footer = str(R.string.if_the_launcher_crashes_a_report)) {
            SettingsValueRow(label = str(R.string.error_reports), value = str(R.string.none))
        }
        return
    }
    SettingsGroup(header = str(R.string.last_error_report)) {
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
            label = str(R.string.copy_log),
            onClick = {
                CrashLog.copyToClipboard(context, text)
                LiquidToast.show(context, str(R.string.error_report_copied), Toast.LENGTH_SHORT)
            }
        )
        SettingsActionRow(
            label = str(R.string.clear),
            danger = true,
            onClick = {
                CrashLog.clear(context)
                crashText = null
            }
        )
    }
}
