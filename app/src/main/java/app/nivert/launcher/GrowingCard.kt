package app.nivert.launcher

import android.Manifest
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch

// Otwarty widżet: karta wyrasta z miejsca, w którym stoi widżet, i tam wraca.

enum class CardKind { WEATHER, CALENDAR, STEPS, TASKS, SCREEN_TIME, SYSTEM, BATTERY, CURRENCY }

internal const val CARD_GROW_MS = 380
internal const val CARD_SHRINK_MS = 280
internal val CARD_CORNER = 34.dp

/** Gdzie jest rosnąca karta przy postępie [p]. Bez widżetu rośnie lekko w miejscu. */
internal fun growingRect(from: Rect?, full: Rect, p: Float): Rect {
    val start = from ?: Rect(
        full.left + full.width * 0.05f, full.top + full.height * 0.05f,
        full.right - full.width * 0.05f, full.bottom - full.height * 0.05f
    )
    return lerp(start, full, p)
}

@Composable
internal fun StartStage.WidgetCardWindow() {
    val overlay = overlays.get(StartOverlay.Card::class)
    var last by remember { mutableStateOf(overlay) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(overlay) {
        if (overlay != null) last = overlay else keyboard?.hide()
        if (overlay?.kind == CardKind.WEATHER) WeatherHub.refreshIfNeeded(settings)
        if (overlay?.kind == CardKind.SCREEN_TIME || overlay?.kind == CardKind.SYSTEM) ScreenTimeHub.refresh(context, apps, state.usageCounts)
    }
    val close = { overlays.close(StartOverlay.Card::class) }
    AnimatedVisibility(
        visible = overlay != null,
        enter = EnterTransition.None,
        exit = fadeOut(tween(60, delayMillis = CARD_SHRINK_MS - 60))
    ) {
        val card = overlay ?: last ?: return@AnimatedVisibility
        val grow = remember { Animatable(0f) }
        LaunchedEffect(overlay != null) {
            if (overlay != null) grow.animateTo(1f, tween(CARD_GROW_MS, easing = FastOutSlowInEasing))
            else grow.animateTo(0f, tween(CARD_SHRINK_MS, easing = FastOutSlowInEasing))
        }
        val isGrown by remember { derivedStateOf { grow.value == 1f } }
        var sky by remember { mutableStateOf(GlassWeather.now(WeatherHub.weather.value)) }
        SwipeDownToDismissContainer(
            isVisible = overlay != null,
            small = true,
            returnsToStart = true,
            scrimAlpha = { grow.value },
            onDismiss = close
        ) {
            GrowingCard(
                settings = settings,
                from = card.from,
                sky = if (card.kind == CardKind.WEATHER) sky else null,
                grow = { grow.value },
                // Lista zadań przewija się sama, a pole do pisania stoi nad nią w miejscu.
                scrolls = card.kind != CardKind.TASKS,
                onClose = close
            ) {
                when (card.kind) {
                    CardKind.WEATHER -> WeatherCard(
                        settings = settings,
                        onSky = { sky = it },
                        onClose = close,
                        onRefresh = { scope.launch { WeatherHub.refreshIfNeeded(settings, force = true) } },
                        onOpenApp = {
                            close()
                            WeatherAppLauncher.openWeatherApp(context, cityTitle(settings.weatherCity))
                        }
                    )
                    CardKind.CALENDAR -> CalendarCard(hasCalendarAccess, isGrown, onAskAccess = { launchers.calendar.launch(Manifest.permission.READ_CALENDAR) }, onClose = close)
                    CardKind.STEPS -> StepsCard(
                        goal = state.stepGoal,
                        onGoal = { updateState(state.copy(stepGoal = it)) },
                        onAskAccess = { launchers.steps.launch(Manifest.permission.ACTIVITY_RECOGNITION) },
                        onClose = close
                    )
                    CardKind.SCREEN_TIME -> ScreenTimeCard(
                        settings = settings,
                        appsByPackage = appsByPackage,
                        hidden = state.lockedPackages + state.hiddenLockedPackages,
                        limit = state.screenLimitMin,
                        onLimit = { updateState(state.copy(screenLimitMin = it)) },
                        onClose = close
                    )
                    CardKind.SYSTEM -> SystemCard(
                        settings = settings,
                        appsByPackage = appsByPackage,
                        hidden = state.lockedPackages + state.hiddenLockedPackages,
                        onAppDetails = { openAppDetails(it) },
                        onClose = close
                    )
                    CardKind.BATTERY -> BatteryCard(
                        onAskAccess = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) launchers.bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                        onClose = close
                    )
                    CardKind.CURRENCY -> CurrencyCard(
                        chosen = state.currencies,
                        onChosen = { updateState(state.copy(currencies = it)) },
                        onClose = close
                    )
                    CardKind.TASKS -> TasksCard(
                        tasks = state.checklist,
                        onChange = { updateState(state.copy(checklist = it)) },
                        onClose = close
                    )
                }
            }
        }
    }
}

/** Przycina treść do tej części karty, która już urosła. */
private class GrowingShape(val height: Float, val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, size.width, height, CornerRadius(corner)))
}

@Composable
private fun GrowingCard(
    settings: LauncherSettings,
    from: Rect?,
    sky: GlassWeather?,
    grow: () -> Float,
    scrolls: Boolean,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    var home by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var full by remember { mutableStateOf(Rect.Zero) }
    fun rect() = growingRect(from, full, grow())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { home = it }
            .silentClick(onClose)
            .growingGlass(settings, sky, ::rect, grow)
    ) {
        InkShaded {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .widthIn(max = 460.dp)
                    .onGloballyPositioned { at ->
                        home?.takeIf { it.isAttached }?.let { full = it.localBoundingBoxOf(at, clipBounds = false) }
                    }
                    .growingContent({ full }, ::rect, grow)
                    .keepsTaps()
                    .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp),
                content = content
            )
        }
    }
}

/**
 * To samo ostre szkło co na widżetach, dla okna, które stoi już na swoim miejscu. Zakrywa wszystko pod spodem samą tapetą,
 * więc napisy Ustawień nie prześwitują. Bez kopii tapety zostaje zwykłe szkło okna.
 */
@Composable
internal fun Modifier.widgetGlass(settings: LauncherSettings): Modifier {
    if (ActiveTheme.isFlat || LocalWallpaperRims.current?.windowPen == null || !lensSupported()) {
        return windowGlass(CARD_CORNER, settings, rememberWindowSurface(settings, densityBoost = 0.06f))
    }
    var full by remember { mutableStateOf(Rect.Zero) }
    return onSizeChanged { full = Rect(Offset.Zero, it.toSize()) }
        .growingGlass(settings, sky = null, rect = { full }, grow = { 1f })
        .clip(RoundedCornerShape(CARD_CORNER))
}

/** Szkło popupu, z którego widać tylko [seen]. Pod nim stoi pulpit, więc bez tapety w środku jest gęstsze niż okno. */
@Composable
internal fun Modifier.popupGlass(settings: LauncherSettings, seen: () -> Rect, corner: () -> Float): Modifier {
    val solid = LocalWallpaperRims.current?.windowPen == null || !lensSupported()
    return growingGlass(settings, sky = null, rect = seen, grow = { 1f }, corner = corner, densityBoost = if (solid) 0.40f else 0f)
}

/** Szkło otwartej karty. Tapeta jest pod nim ostra. [sky] to pogoda leżąca na szkle, null = zwykła karta. */
@Composable
private fun Modifier.growingGlass(
    settings: LauncherSettings, sky: GlassWeather?, rect: () -> Rect, grow: () -> Float,
    corner: (() -> Float)? = null, densityBoost: Float = 0f
): Modifier {
    val palette = LocalGlassPalette.current
    val surface = rememberWindowSurface(settings, densityBoost)
    val classic = palette.classic
    val clear = LocalWallpaperRims.current?.windowPen
    val panes = LocalWindowPanes.current
    val pen = if (sky != null) rememberWeatherPen(clear?.photo) else null
    val shownSky = rememberGlassWeather(sky ?: GlassWeather.Dry)
    val time by rememberGlassTime(moving = sky != null && sky.moves, endless = true)
    val light = palette.lightGlass != null
    val rim = remember(palette) { palette.prismaticRimBrush(false) }
    val place = remember { CardOnScreen() }
    val moves = LocalGlassMoves.current
    val cardCorner = with(LocalDensity.current) { CARD_CORNER.toPx() }
    // Bez kopii tapety szkło robi rozmyty pulpit pod kartą, tak jak w innych oknach.
    if (clear == null) WindowPaneEffect(remember { Any() }) { rect().takeIf { it.width > 1f }?.let { HomeGlass(it, corner?.invoke() ?: cardCorner, seen(grow()), false) } }
    return onGloballyPositioned { place.moved(it) }.drawBehind {
        val card = rect()
        if (card.width < 2f) return@drawBehind
        moves()
        val at = place.read() ?: return@drawBehind
        val alpha = seen(grow())
        val cornerPx = corner?.invoke() ?: cardCorner
        // Widżet powiększa tapetę, a otwarta karta nie. Bez wspólnej skali przy zamykaniu widać było dwa obrazy naraz.
        val magnify = lerp(CARD_ZOOM, 1f, grow().coerceIn(0f, 1f))
        val round = CornerRadius(cornerPx)
        when {
            classic != null && sky != null -> drawRoundRect(classic.weather, card.topLeft, card.size, round, alpha = alpha)
            clear != null && lensSupported() -> {
                val shown = Rect((card.topLeft + at.origin) * at.scale, card.size * at.scale)
                onScreen(at) { clear.fill(this, shown, cornerPx * at.scale, alpha, magnify) }
                drawRoundRect(surface.copy(alpha = surface.alpha * (if (light) 0.52f else 0.72f)), card.topLeft, card.size, round, alpha = alpha)
            }
            else -> {
                val body = if (palette.tonal == null && panes == null) surface.copy(alpha = (surface.alpha + 0.10f).coerceAtMost(1f)) else surface
                drawRoundRect(body, card.topLeft, card.size, round, alpha = alpha)
                drawRoundRect(rim, card.topLeft, card.size, round, alpha = alpha, style = Stroke(1.dp.toPx()))
            }
        }
        if (pen != null && lensSupported()) {
            val s = shownSky()
            if (!s.isEmpty && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) pen.draw(this, card, cornerPx, at.origin, at.screen, magnify, if (s.moves) time else 0f, s, alpha)
        }
    }
}

/** Karta pojawia się na widżecie szybko, żeby nie było widać dwóch naraz. */
private fun seen(grow: Float): Float = (grow / 0.14f).coerceIn(0f, 1f)

private fun Modifier.growingContent(full: () -> Rect, rect: () -> Rect, grow: () -> Float): Modifier = graphicsLayer {
    val now = rect()
    val end = full()
    val s = (now.width / end.width.coerceAtLeast(1f)).coerceAtLeast(0.01f)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = s
    scaleY = s
    translationX = now.left - end.left
    translationY = now.top - end.top
    alpha = ((grow() - 0.22f) / 0.5f).coerceIn(0f, 1f)
    clip = true
    val corner = CARD_CORNER.toPx() / s
    val height = now.height / s
    // Nowy kształt przy każdej zmianie, bo ten sam obiekt zostawiałby stary obrys.
    shape = GrowingShape(height, corner)
}

/** [ink] daje kolor o podanym kryciu, bo pogoda w motywie „Klasyczny” ma własny. */
@Composable
internal fun RowScope.CardFact(label: String, value: String, ink: (Float) -> Color = LiquidColors::ink) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
        Text(label, color = ink(0.72f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = ink(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun RowScope.CardButton(label: String, ink: (Float) -> Color = LiquidColors::ink, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(ink(0.13f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Text(label, color = ink(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
