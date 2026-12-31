package app.nivert.launcher

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
    val isRunningAutoBackup: Boolean = false,
    val isSettingWallpaper: Boolean = false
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
    val onPickWallpaper: () -> Unit = {},
    val onWallpaperOnLock: (Boolean) -> Unit = {},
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

/** Podstrony. Główna lista jest krótka, a rzadsze rzeczy leżą o jeden poziom głębiej. */
internal enum class SettingsRoute(@StringRes private val titleRes: Int, val icon: LiquidIconKind, @StringRes val keywords: Int? = null) {
    UPDATES(R.string.updates, LiquidIconKind.UPDATE, R.string.ota_github_version_update_download_install),
    LOOK(R.string.appearance, LiquidIconKind.PENCIL, R.string.theme_fluid_glass_lens_refracted_wallpaper),
    WALLPAPER(R.string.wallpaper, LiquidIconKind.PICTURE, R.string.wallpaper_keywords),
    PRESETS(R.string.presets, LiquidIconKind.SPARKLES),
    ICONS(R.string.icons_and_grid, LiquidIconKind.WIDGET_GRID, R.string.icons_icon_pack_style_color_colour),
    PACKS(R.string.icon_pack, LiquidIconKind.WIDGET_GRID),
    MOTION(R.string.animations, LiquidIconKind.SPARKLES, R.string.animations_keywords),
    HOME(R.string.home_screen_and_pages, LiquidIconKind.LAYERS, R.string.pages_home_screen_remove_clear_sort),
    FOCUS(R.string.home_screen_profiles, LiquidIconKind.PERSON, R.string.profiles_focus_schedule_work_modes),
    GESTURES(R.string.gestures, LiquidIconKind.COMPASS, R.string.gestures_swipe_up_down),
    SWIPE_UP(R.string.swipe_up, LiquidIconKind.COMPASS),
    SWIPE_DOWN(R.string.swipe_down, LiquidIconKind.COMPASS),
    SEARCH(R.string.search_and_suggestions, LiquidIconKind.SEARCH, R.string.search_find_contacts_auto_launch),
    WIDGETS(R.string.widgets, LiquidIconKind.CALENDAR, R.string.widgets_notifications_music_calendar_adaptiv),
    WEATHER(R.string.weather, LiquidIconKind.WEATHER_CLOUD, R.string.weather_city_gps_location_open_meteo),
    PHOTOS(R.string.widget_photos, LiquidIconKind.EYE_OPEN, R.string.photos_album_frame_photo_widget),
    ISLAND(R.string.island, LiquidIconKind.BELL, R.string.suggestions_smart_hints_island_activity_musi),
    PRIVACY(R.string.privacy_and_biometrics, LiquidIconKind.LOCK, R.string.privacy_biometrics_fingerprint_hidden_locked),
    BACKUP(R.string.backup, LiquidIconKind.UPLOAD, R.string.backup_export_import_nivertbackup_aes_automa),
    HELP(R.string.help, LiquidIconKind.COMPASS),
    DIAGNOSTICS(R.string.diagnostics, LiquidIconKind.SETTINGS, R.string.diagnostics_error_crash_log_report);

    val title: String get() = str(titleRes)
}

/** Pojedyncze ustawienia, które ma znaleźć szukajka, i strona, na której leżą. */
private val settingsIndex: List<Pair<Int, SettingsRoute>> = listOf(
    R.string.theme to SettingsRoute.LOOK,
    R.string.glass_transparency to SettingsRoute.LOOK,
    R.string.lens to SettingsRoute.LOOK,
    R.string.refracted_wallpaper_in_glass to SettingsRoute.WALLPAPER,
    R.string.prism_refraction to SettingsRoute.LOOK,
    R.string.wallpaper_photo to SettingsRoute.WALLPAPER,
    R.string.wallpaper_same_on_lock to SettingsRoute.WALLPAPER,
    R.string.wallpaper_depth to SettingsRoute.WALLPAPER,
    R.string.adapt_glass_to_the_wallpaper to SettingsRoute.LOOK,
    R.string.icon_style to SettingsRoute.ICONS,
    R.string.icon_size to SettingsRoute.ICONS,
    R.string.grid_layout to SettingsRoute.ICONS,
    R.string.labels_under_icons to SettingsRoute.ICONS,
    R.string.n3d_effect to SettingsRoute.ICONS,
    R.string.home_motion to SettingsRoute.MOTION,
    R.string.scroll_long_texts to SettingsRoute.MOTION,
    R.string.lighter_on_battery_saver to SettingsRoute.MOTION,
    R.string.hide_navigation_bar to SettingsRoute.HOME,
    R.string.new_apps_only_in_the_library to SettingsRoute.HOME,
    R.string.sort_alphabetically_a_z to SettingsRoute.HOME,
    R.string.close_gaps to SettingsRoute.HOME,
    R.string.automatic_schedule to SettingsRoute.FOCUS,
    R.string.auto_launch to SettingsRoute.SEARCH,
    R.string.contacts_in_search to SettingsRoute.SEARCH,
    R.string.app_suggestions to SettingsRoute.SEARCH,
    R.string.adaptive_stack to SettingsRoute.WIDGETS,
    R.string.clock_face to SettingsRoute.WIDGETS,
    R.string.notifications_and_music to SettingsRoute.WIDGETS,
    R.string.weather_on_today to SettingsRoute.WEATHER,
    R.string.units to SettingsRoute.WEATHER,
    R.string.messages_on_the_island to SettingsRoute.ISLAND,
    R.string.require_biometrics to SettingsRoute.PRIVACY,
    R.string.export_backup to SettingsRoute.BACKUP,
    R.string.import_backup to SettingsRoute.BACKUP,
    R.string.automatic_backup to SettingsRoute.BACKUP,
    R.string.check_in_the_background to SettingsRoute.UPDATES,
    R.string.report_a_bug to SettingsRoute.UPDATES,
    R.string.whats_new to SettingsRoute.UPDATES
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
    // stack = otwarte podstrony, ostatnia jest na wierzchu; shown = te, które są narysowane (zostają w trakcie
    // animacji powrotu). depth: 0 to główna lista, 1 podstrona, 2 strona w podstronie; gesty sterują nim na żywo.
    var stack by rememberSaveable { mutableStateOf(if (openAppearanceFirst) listOf(SettingsRoute.LOOK) else emptyList()) }
    var shown by remember { mutableStateOf(stack) }
    val depth = remember { Animatable(stack.size.toFloat()) }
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
        if (stack.lastOrNull() != target) {
            stack = stack + target
            shown = stack
            navScope.launch { depth.animateTo(stack.size.toFloat(), tween(340, easing = FastOutSlowInEasing)) }
        }
    }
    val navigateBack: () -> Unit = {
        stack = stack.dropLast(1)
        navScope.launch {
            depth.animateTo(stack.size.toFloat(), tween(300, easing = FastOutSlowInEasing))
            shown = stack
        }
    }

    LaunchedEffect(openUpdates) {
        if (!openUpdates) return@LaunchedEffect
        navigateTo(SettingsRoute.UPDATES)
        onUpdatesOpened()
    }

    // Arkusz potwierdzenia ma pierwszeństwo przed powrotem do listy.
    BackHandler(enabled = isOnTop && confirmRequest != null) { confirmRequest = null }

    // Systemowy gest wstecz (Android 14+ z przewidywanym powrotem): podstrona jedzie za palcem.
    // Na starszych wersjach flow kończy się od razu i działa jak zwykły BackHandler.
    PredictiveBackHandler(enabled = isOnTop && confirmRequest == null && stack.isNotEmpty()) { progress ->
        try {
            progress.collect { event -> depth.snapTo(stack.size - event.progress) }
            navHaptics.tick()
            navigateBack()
        } catch (cancelled: CancellationException) {
            navScope.launch { depth.animateTo(stack.size.toFloat(), tween(220)) }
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
    val pageMoves = remember<() -> Unit>(windowMoves) { { windowMoves(); depth.value } }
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
                    pages = shown,
                    depth = depth.value,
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
                                if (stack.isEmpty() || confirmRequest != null) return@awaitEachGesture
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
                                    navScope.launch { depth.snapTo(stack.size - (offset / width).coerceAtMost(1f)) }
                                }
                                if (dragging) {
                                    val velocity = tracker.calculateVelocity().x
                                    if (velocity > 900f || depth.value < stack.size - 0.4f) {
                                        navHaptics.tick()
                                        navigateBack()
                                    } else {
                                        navScope.launch { depth.animateTo(stack.size.toFloat(), tween(240)) }
                                    }
                                }
                            }
                        }
                ) {
                    SettingsLayer(level = 0, depth = { depth.value }, surface = surface) {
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
                    shown.forEachIndexed { index, page ->
                        key(page) {
                            SettingsLayer(level = index + 1, depth = { depth.value }, surface = surface) {
                                SettingsPageColumn(rememberScrollState(), dropVeil) {
                                    SettingsSubPage(page, dialogState, actions, otaState, navigateTo)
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

/**
 * Jedna strona ustawień na swoim poziomie: wjeżdża z prawej, a poprzednia cofa się o 30% pod spód i znika,
 * bo szkło jest półprzezroczyste.
 */
@Composable
private fun SettingsLayer(level: Int, depth: () -> Float, surface: Color, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val inside = if (level == 0) 1f else (depth() - level + 1).coerceIn(0f, 1f)
                val under = (depth() - level).coerceIn(0f, 1f)
                translationX = size.width * (1f - inside - 0.3f * under)
                alpha = 1f - under
            }
            .drawWithContent {
                // W ruchu podstrona ma własne szkło i cień przy lewej krawędzi; na miejscu tło znika,
                // żeby nie dublować szkła karty.
                val cover = if (level == 0) 0f else ((level - depth()) * 3f).coerceIn(0f, 1f)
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
                drawContent()
                val under = (depth() - level).coerceIn(0f, 1f)
                if (under > 0.001f) drawRect(Color.Black.copy(alpha = 0.22f * under))
            }
            // Pochłania dotyk, żeby nie przechodził do strony pod spodem.
            .then(if (level == 0) Modifier else Modifier.keepsTaps())
    ) { content() }
}

/** Jaką część koloru okna dostają karty. Pod napisami jest ostra tapeta, więc pełną. */
private const val DROP_VEIL = 1f

@Composable
private fun SettingsTopBar(
    veil: Color,
    pages: List<SettingsRoute>,
    depth: Float,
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
        val away = depth.coerceIn(0f, 1f)
        if (away > 0.01f) {
            CompositionLocalProvider(LocalRimFade provides { away }) {
                SettingsGlassBackButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .graphicsLayer { alpha = away }
                )
            }
        }
        TopBarTitle(text = str(R.string.settings), alpha = rootTitleAlpha * (1f - away), modifier = Modifier.align(Alignment.Center))
        pages.forEachIndexed { index, page ->
            TopBarTitle(text = page.title, alpha = 1f - abs(depth - (index + 1)), modifier = Modifier.align(Alignment.Center))
        }
        if (away < 0.99f) {
            CompositionLocalProvider(LocalRimFade provides { 1f - away }) {
                SettingsGlassPill(
                    onClick = onDone,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer { alpha = 1f - away }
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

// ---------------------------------------------------------------- Główna lista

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
    val hasCrash = remember { !CrashLog.getLastCrash(context).isNullOrBlank() }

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
        SettingsSearchResults(query, searchQuery.trim(), actions, onNavigate)
        return
    }

    SettingsVersionCard(otaState = otaState, hasUpdate = otaState.hasUpdate, onClick = { onNavigate(SettingsRoute.UPDATES) })

    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.LOOK, onNavigate, settings.themeStyle.label)
        if (lensSupported()) SettingsPageRow(SettingsRoute.WALLPAPER, onNavigate, settings.wallpaperDepth.takeIf { it != WallpaperDepth.STILL }?.label)
        SettingsPageRow(SettingsRoute.ICONS, onNavigate, if (settings.hasThemedIcons) str(R.string.from_theme) else settings.iconStyle.label)
        SettingsPageRow(SettingsRoute.MOTION, onNavigate, settings.homeMotion.label)
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.HOME, onNavigate, strCount(R.plurals.pages, dialogState.pageCount))
        SettingsPageRow(SettingsRoute.FOCUS, onNavigate, dialogState.focusProfiles.firstOrNull { it.id == dialogState.activeProfileId }?.title)
        SettingsPageRow(SettingsRoute.GESTURES, onNavigate)
        SettingsPageRow(SettingsRoute.SEARCH, onNavigate)
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.WIDGETS, onNavigate)
        SettingsPageRow(SettingsRoute.ISLAND, onNavigate, str(if (settings.liquidIslandEnabled) R.string.island_on else R.string.island_off))
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.PRIVACY, onNavigate)
        SettingsPageRow(SettingsRoute.BACKUP, onNavigate, str(if (dialogState.autoBackupStatus.enabled) R.string.every_7_days else R.string.manual))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            SettingsNavRow(
                label = str(R.string.language),
                icon = LiquidIconKind.GLOBE,
                value = str(R.string.language_name),
                onClick = { AppText.openLanguageSettings(context) }
            )
        }
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.HELP, onNavigate, if (hasCrash) str(R.string.n1_report) else null)
    }

    Text(
        text = str(R.string.nivert_private_launcher_updates_via_github),
        color = SettingsTokens.Header,
        fontSize = 12.5.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

/** Wyniki: całe strony i pojedyncze ustawienia z nazwą strony, na której leżą. */
@Composable
private fun SettingsSearchResults(query: String, typed: String, actions: SettingsDialogActions, onNavigate: (SettingsRoute) -> Unit) {
    val pages = SettingsRoute.entries.filter { page ->
        (page != SettingsRoute.WALLPAPER || lensSupported()) &&
            (foldForSearch(page.title).contains(query) || page.keywords?.let { foldForSearch(str(it)).contains(query) } == true)
    }
    val single = settingsIndex.filter { (label, page) ->
        foldForSearch(str(label)).contains(query) && str(label) != page.title && ((label != R.string.lens && label != R.string.weather_on_today && page != SettingsRoute.WALLPAPER) || lensSupported())
    }
    val guide = foldForSearch(str(R.string.guide)).contains(query)
    val tour = foldForSearch(str(R.string.tour)).contains(query)
    if (pages.isEmpty() && single.isEmpty() && !guide && !tour) {
        Text(
            text = str(R.string.no_results_for, typed),
            color = SettingsTokens.Secondary,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp)
        )
        return
    }
    SettingsGroup(header = str(R.string.results), separatorInset = SettingsTokens.IconInset) {
        if (guide) SettingsNavRow(label = str(R.string.guide), icon = LiquidIconKind.COMPASS, onClick = actions.onOpenGuide)
        if (tour) SettingsNavRow(label = str(R.string.tour), icon = LiquidIconKind.PIN, onClick = actions.onOpenTour)
        single.forEach { (label, page) ->
            SettingsNavRow(label = str(label), subtitle = page.title, icon = page.icon, onClick = { onNavigate(page) })
        }
        pages.forEach { SettingsPageRow(it, onNavigate) }
    }
}

@Composable
internal fun SettingsPageRow(page: SettingsRoute, onNavigate: (SettingsRoute) -> Unit, value: String? = null) =
    SettingsNavRow(label = page.title, icon = page.icon, value = value, onClick = { onNavigate(page) })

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

@Composable
private fun SettingsSubPage(
    page: SettingsRoute,
    dialogState: SettingsDialogState,
    actions: SettingsDialogActions,
    otaState: OtaUiState,
    onNavigate: (SettingsRoute) -> Unit
) {
    val settings = dialogState.settings
    when (page) {
        SettingsRoute.UPDATES -> UpdatesPage(actions, otaState, dialogState.hasPostNotificationsAccess)
        SettingsRoute.LOOK -> LookPage(dialogState, actions, onNavigate)
        SettingsRoute.WALLPAPER -> WallpaperPage(dialogState, actions)
        SettingsRoute.PRESETS -> PresetsPage(dialogState, actions)
        SettingsRoute.ICONS -> IconsPage(dialogState, actions, onNavigate)
        SettingsRoute.PACKS -> PacksPage(dialogState, actions)
        SettingsRoute.MOTION -> MotionPage(settings, actions.onUpdateSettings)
        SettingsRoute.HOME -> HomeSettingsPage(dialogState, actions)
        SettingsRoute.FOCUS -> FocusPage(dialogState, actions)
        SettingsRoute.GESTURES -> GesturesPage(settings, onNavigate)
        SettingsRoute.SWIPE_UP -> GesturePage(settings.swipeUpAction) { actions.onUpdateSettings(settings.copy(swipeUpAction = it)) }
        SettingsRoute.SWIPE_DOWN -> GesturePage(settings.swipeDownAction) { actions.onUpdateSettings(settings.copy(swipeDownAction = it)) }
        SettingsRoute.SEARCH -> SearchPage(dialogState, actions)
        SettingsRoute.WIDGETS -> WidgetsPage(dialogState, actions, onNavigate)
        SettingsRoute.WEATHER -> WeatherPage(dialogState, actions)
        SettingsRoute.PHOTOS -> PhotosPage(dialogState, actions)
        SettingsRoute.ISLAND -> IslandPage(dialogState, actions)
        SettingsRoute.PRIVACY -> PrivacyPage(dialogState)
        SettingsRoute.BACKUP -> BackupPage(dialogState, actions)
        SettingsRoute.HELP -> HelpPage(actions, onNavigate)
        SettingsRoute.DIAGNOSTICS -> DiagnosticsPage()
    }
}
