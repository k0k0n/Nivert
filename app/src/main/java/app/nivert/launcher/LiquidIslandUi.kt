package app.nivert.launcher

import androidx.lifecycle.compose.LocalLifecycleOwner
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import android.widget.Toast
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// Wyspa: szklana pigułka pod aparatem i ikonami paska stanu, nad pulpitem.
// Stuknięcie rozwija kartę ze sterowaniem, przytrzymanie otwiera aplikację, przesunięcie w górę lub w bok
// usuwa z wyspy. Druga aktywność to mała bańka obok (te same gesty).

private val IslandBlack = Color(0xFF05070B)
private const val MEDIA_KEY = "nivert_island_media"

@Composable
internal fun LiquidIslandHost(
    visible: Boolean,
    appsByPackage: Map<String, AppInfo>,
    onLaunchApp: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Aplikacje z biometrią: otwierane przez zwykłe uruchomienie (z odciskiem), nie intencją powiadomienia. */
    lockedPackages: Set<String> = emptySet(),
    /** Nowe wiadomości na wyspie (z odpowiedzią); wyłączone = wyspa tylko ustępuje dymkom. */
    showMessages: Boolean = true,
    /** Rozwinięta karta jest na ekranie: pulpit pod nią może się rozmyć. */
    onExpandedChange: (Boolean) -> Unit = {},
    /** Szkło rozwiniętej karty w ciemnym Płynnym szkle. Null = karta zostaje czarna. */
    cardGlass: Color? = null
) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    val lifecycleOwner = LocalLifecycleOwner.current
    val notifActivities by LiquidIslandHub.activities.collectAsStateWithLifecycle()
    val media by MediaHub.playback.collectAsStateWithLifecycle()
    val headsUpUntil by LiquidIslandHub.headsUpUntil.collectAsStateWithLifecycle()
    val rawIncoming by LiquidIslandHub.incoming.collectAsStateWithLifecycle()
    // Wiadomości z aplikacji z biometrią nie pokazujemy na wyspie (prywatność).
    val incoming = rawIncoming?.takeIf { showMessages && it.packageName !in lockedPackages }

    // Wstrzymana muzyka zostaje chwilę na wyspie, potem znika.
    var lastPlayingAt by remember { mutableLongStateOf(0L) }
    var wasPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(media.isPlaying, media.title) {
        if (media.isPlaying || wasPlaying) lastPlayingAt = System.currentTimeMillis()
        wasPlaying = media.isPlaying
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val hasCandidates = notifActivities.isNotEmpty() || media.hasActiveSession || incoming != null ||
        headsUpUntil > System.currentTimeMillis()
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val showsMedia = LiquidIslandRules.shouldShowMedia(media.hasActiveSession, media.title, media.isPlaying, lastPlayingAt, now)
    // Sekundy liczą się tylko wtedy, gdy coś na wyspie od nich zależy. Grająca muzyka w zwiniętej wyspie ich nie potrzebuje.
    val needsClock = visible && hasCandidates && LiquidIslandRules.needsClock(
        notifActivities, lingers = showsMedia && !media.isPlaying, expanded, waits = incoming != null || headsUpUntil > now
    )
    LaunchedEffect(needsClock, incoming?.key, headsUpUntil) {
        now = System.currentTimeMillis()
        if (needsClock) lifecycleOwner.whileOnTop {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    // Miejsce w utworze zmienia się z każdą milisekundą, więc liczy się tylko razem z [now].
    val mediaActivity = remember(media, lastPlayingAt, now, showsMedia) { if (showsMedia) {
        val elapsedSinceUpdate = if (media.isPlaying && media.positionUpdateElapsedMs > 0L) {
            ((SystemClock.elapsedRealtime() - media.positionUpdateElapsedMs) * media.speed).toLong()
        } else {
            0L
        }
        val position = media.positionMs + elapsedSinceUpdate
        IslandActivity(
            key = MEDIA_KEY,
            packageName = media.packageName.orEmpty(),
            kind = IslandKind.MEDIA,
            title = media.title,
            subtitle = media.artist,
            progress = if (media.durationMs > 0L) (position.toFloat() / media.durationMs).coerceIn(0f, 1f) else null,
            isPlaying = media.isPlaying,
            postTimeMs = lastPlayingAt
        )
    } else {
        null
    } }

    // Nowe powiadomienie: po systemowym dymku wisi na wyspie VISIBLE_MS, a rozwinięte — do zamknięcia.
    val incomingExpanded = expanded && incoming != null && selectedKey.let { it == null || it == incoming.key }
    val incomingSurfaced = incoming != null && IncomingRules.isSurfaced(incoming.surfaceFromMs, now, incomingExpanded)
    LaunchedEffect(incoming?.key, now >= (incoming?.surfaceFromMs ?: 0L) + IncomingRules.VISIBLE_MS) {
        val inc = incoming ?: return@LaunchedEffect
        if (!incomingExpanded && now >= inc.surfaceFromMs + IncomingRules.VISIBLE_MS) {
            LiquidIslandHub.consumeIncoming(inc.key)
        }
    }
    // Nowa wiadomość wychodzi na pierwszy plan, ale nie podmienia karty, która jest właśnie rozwinięta.
    LaunchedEffect(incoming?.key) { if (incoming != null && !expanded) selectedKey = null }
    val messageActivity = if (incomingSurfaced && incoming != null) {
        IslandActivity(
            key = incoming.key,
            packageName = incoming.packageName,
            kind = IslandKind.MESSAGE,
            title = incoming.title,
            subtitle = incoming.text,
            postTimeMs = incoming.postTimeMs
        )
    } else {
        null
    }

    // Odsunięte palcem: znikają z wyspy do końca danej aktywności (powiadomienie i muzyka zostają).
    var dismissed by remember { mutableStateOf(emptySet<String>()) }
    val ongoing = notifActivities + listOfNotNull(mediaActivity)
    val presentIds = ongoing.mapTo(HashSet()) { LiquidIslandRules.dismissId(it) }
    LaunchedEffect(presentIds) {
        dismissed = LiquidIslandRules.pruneDismissed(dismissed, presentIds, keepMedia = true)
        delay(5_000L)
        dismissed = LiquidIslandRules.pruneDismissed(dismissed, presentIds, keepMedia = false)
    }

    val all = LiquidIslandRules.arrange(
        listOfNotNull(messageActivity) + LiquidIslandRules.withoutDismissed(ongoing, dismissed)
    )
    val primary = all.firstOrNull()
    val secondary = all.getOrNull(1)
    // Karta może należeć do małej bańki: wyrasta z niej i do niej wraca, a pigułka zostaje bez zmian.
    val selected = all.firstOrNull { it.key == selectedKey } ?: primary
    // Wyspa ustępuje systemowemu dymkowi (Android nie pozwala go wyciszyć), chyba że ją właśnie rozwinąłeś.
    val yieldToHeadsUp = now < headsUpUntil && !expanded
    val show = visible && primary != null && !yieldToHeadsUp
    LaunchedEffect(visible, primary == null) { if (!visible || primary == null) expanded = false }

    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    LaunchedEffect(show && expanded) { currentOnExpandedChange(show && expanded) }

    fun collapse() {
        val current = selected
        if (expanded && current?.kind == IslandKind.MESSAGE) LiquidIslandHub.consumeIncoming(current.key)
        expanded = false
    }

    fun open(activity: IslandActivity) {
        haptics.tap()
        expanded = false
        if (activity.kind == IslandKind.MESSAGE && incoming != null) {
            LiquidIslandHub.openIncoming(context, incoming, onLaunchApp)
        } else if (activity.packageName in lockedPackages) {
            onLaunchApp(activity.packageName)
        } else if (activity.kind == IslandKind.MEDIA) {
            MediaHub.openPlayerApp(context, onLaunchApp)
        } else {
            LiquidIslandHub.open(context, activity, onLaunchApp)
        }
    }

    fun expand(activity: IslandActivity) {
        haptics.tap()
        selectedKey = activity.key
        expanded = true
    }

    fun dismiss(activity: IslandActivity) {
        haptics.confirm()
        if (selectedKey == activity.key) selectedKey = null
        if (activity.kind == IslandKind.MESSAGE) {
            LiquidIslandHub.consumeIncoming(activity.key)
        } else {
            dismissed = dismissed + LiquidIslandRules.dismissId(activity)
        }
    }

    val motion = remember { IslandMotion() }
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    // Pasek stanu należy do systemu i zabiera dotyk, więc w jego pusty dół wchodzi tylko góra wyspy,
    // a brakujące miejsce dla palca jest pod nią (ISLAND_TOUCH_BELOW).
    val pillHeight = 32.dp
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val pillTop = remember(statusBarTop, configuration, density) {
        val camera = with(density) { cameraBottomPx(view)?.toDp()?.value }
        IslandPlacement.pillTop(statusBarTop.value, camera).dp
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Zasłona za rozwiniętą kartą: stuknięcie obok zwija wyspę.
        AnimatedVisibility(visible = show && expanded, enter = fadeIn(tween(ISLAND_OPEN_MS)), exit = fadeOut(tween(ISLAND_CLOSE_MS))) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        collapse()
                    }
            )
        }

        // Podczas znikania i zwijania wyspa dalej pokazuje ostatnią treść, inaczej kształt gasłby pusty.
        val pillActivity = rememberLast(primary)
        val bubbleActivity = rememberLast(secondary)
        val cardActivity = rememberLast(selected.takeIf { expanded })
        val cardIncoming = rememberLast(incoming?.takeIf { expanded && it.key == selected?.key })
        val pillPress = remember { MutableInteractionSource() }
        val pillPressed by pillPress.collectIsPressedAsState()

        val pillDrag = remember(pillActivity?.key) { Animatable(Offset.Zero, Offset.VectorConverter) }
        val bubbleDrag = remember(bubbleActivity?.key) { Animatable(Offset.Zero, Offset.VectorConverter) }

        IslandMorph(
            motion = motion,
            visible = show,
            expanded = expanded,
            hasBubble = show && secondary != null,
            pressed = pillPressed && !expanded,
            cardFromBubble = secondary != null && selected?.key == secondary.key,
            shareIcon = cardActivity != null &&
                (cardActivity.key == pillActivity?.key || cardActivity.key == bubbleActivity?.key),
            pillHeight = pillHeight,
            skin = islandSkin(cardGlass),
            pillDrag = { pillDrag.value },
            bubbleDrag = { bubbleDrag.value },
            pillGestures = Modifier.islandSwipeToDismiss(drag = pillDrag, enabled = !expanded) {
                // Kształt już odleciał z palcem, więc następna aktywność wyrasta od nowa.
                motion.restartAppear()
                pillActivity?.let { dismiss(it) }
            },
            bubbleGestures = Modifier.islandSwipeToDismiss(drag = bubbleDrag, enabled = !expanded) {
                motion.restartBubble()
                bubbleActivity?.let { dismiss(it) }
            },
            compact = { iconModifier ->
                if (pillActivity != null) {
                    IslandCompactPill(
                        activity = pillActivity,
                        appsByPackage = appsByPackage,
                        media = media,
                        nowMs = now,
                        height = pillHeight,
                        interactionSource = pillPress,
                        iconModifier = iconModifier,
                        onClick = { primary?.let { expand(it) } },
                        onLongClick = { primary?.let { open(it) } }
                    )
                }
            },
            card = { iconModifier ->
                if (cardActivity != null) {
                    if (cardActivity.kind == IslandKind.MESSAGE && cardIncoming != null) {
                        IslandIncomingCard(
                            incoming = cardIncoming,
                            app = appsByPackage[cardIncoming.packageName],
                            iconModifier = iconModifier,
                            onOpen = { open(cardActivity) },
                            onClose = { collapse() }
                        )
                    } else {
                        IslandExpandedCard(
                            activity = cardActivity,
                            app = appsByPackage[cardActivity.packageName],
                            media = media,
                            nowMs = now,
                            iconModifier = iconModifier,
                            onOpen = { open(cardActivity) },
                            onLaunchApp = onLaunchApp,
                            onActionDone = { expanded = false }
                        )
                    }
                }
            },
            sharedIcon = { size ->
                if (cardActivity != null) {
                    IslandLeadingIcon(cardActivity, appsByPackage[cardActivity.packageName], media, size)
                }
            },
            bubble = { iconModifier ->
                if (bubbleActivity != null) {
                    IslandBubble(
                        activity = bubbleActivity,
                        app = appsByPackage[bubbleActivity.packageName],
                        media = media,
                        size = pillHeight,
                        iconModifier = iconModifier,
                        onClick = { expand(bubbleActivity) },
                        onLongClick = { open(bubbleActivity) }
                    )
                }
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = pillTop)
        )
    }
}

private class Last<T>(var value: T?)

/** Ostatnia niepusta wartość: trzyma treść na czas animacji wyjścia. */
@Composable
private fun <T : Any> rememberLast(value: T?): T? {
    // Zwykłe pole, a nie stan: zapis stanu w czasie składania wywoływał następne składanie i wyspa z muzyką robiła to co klatkę.
    val holder = remember { Last(value) }
    if (value != null) holder.value = value
    return value ?: holder.value
}

/** Dolna krawędź aparatu albo wcięcia nad środkiem ekranu, null gdy go tam nie ma. */
private fun cameraBottomPx(view: View): Float? {
    val cutout = view.rootWindowInsets?.displayCutout ?: return null
    val width = view.rootView.width.toFloat()
    fun aboveIsland(rect: RectF) =
        rect.top < view.rootView.height / 4f && rect.right > width * 0.25f && rect.left < width * 0.75f
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Dokładny kształt otworu, a nie opisany na nim prostokąt.
        val exact = RectF()
        cutout.cutoutPath?.computeBounds(exact, true)
        if (!exact.isEmpty && aboveIsland(exact)) return exact.bottom
    }
    return cutout.boundingRects.map { RectF(it) }.filter { aboveIsland(it) }.maxOfOrNull { it.bottom }
}

private fun islandSkin(cardGlass: Color?): IslandSkin {
    ActiveTheme.tonal?.let { return IslandSkin(fill = if (it.isLight) it.primaryContainer else it.accentCard, opacity = 1f) }
    if (ActiveTheme.classic != null) return IslandSkin(fill = Color.Black, opacity = 1f)
    ActiveTheme.lightGlass?.let { glass ->
        // To samo szkło co na kartach pulpitu, trochę gęstsze, bo pod zwiniętą wyspą nie ma rozmycia.
        return IslandSkin(
            fill = glass.card.copy(alpha = (glass.card.alpha + 0.14f).coerceAtMost(0.80f)),
            // Android 10 i 11 nie rozmywa pulpitu, więc tam karta jest prawie pełna.
            openFill = glass.card.copy(alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.76f else 0.92f),
            opacity = 1f,
            sheen = Color.White.copy(alpha = if (glass.lightWallpaper) 0.30f else 0.16f),
            rim = if (glass.lightWallpaper) GlassStyle.lightRimStops else GlassStyle.brightRimStops
        )
    }
    val rim = Color.White.copy(alpha = 0.16f)
    return IslandSkin(
        fill = IslandBlack,
        openFill = cardGlass ?: IslandBlack,
        opacity = 0.90f,
        sheen = Color.White.copy(alpha = 0.10f),
        rim = listOf(0f to rim, 1f to rim)
    )
}

/** Wyspa jest ciemna w każdym motywie poza jasną Paletą i jasnym Szkłem, więc ma własny zestaw kolorów. */
private object IslandColors {
    private val onLight: Boolean get() = ActiveTheme.isLight && ActiveTheme.classic == null
    private fun pick(dark: Color, themed: Color): Color = if (ActiveTheme.isLight && !onLight) dark else themed

    val Ink: Color get() = if (onLight) ActiveTheme.tonal?.onPrimaryContainer ?: LightGlassTokens.Ink else Color.White
    fun ink(alpha: Float): Color =
        Ink.copy(alpha = if (onLight) LiquidColors.lightInkAlpha(alpha) else alpha)

    val Accent: Color get() = pick(Color(0xFF4DA3FF), LiquidColors.Accent)
    val AccentLight: Color get() = pick(Color(0xFF4DA3FF), LiquidColors.AccentLight)
    val Success: Color get() = pick(Color(0xFF4CE88A), LiquidColors.Success)
    val Warning: Color get() = pick(Color(0xFFFFB46E), LiquidColors.Warning)
    val DangerStrong: Color get() = pick(Color(0xFFFF6B7A), LiquidColors.DangerStrong)
    val OnAccent: Color get() = if (onLight) LiquidColors.OnAccent else Color(0xFF05222E)
}

private fun accentFor(activity: IslandActivity, media: MediaPlaybackData): Color = when (activity.kind) {
    IslandKind.MESSAGE -> IslandColors.Accent
    IslandKind.CALL -> IslandColors.Success
    IslandKind.TIMER -> if (activity.countDown) IslandColors.Warning else IslandColors.Accent
    IslandKind.NAVIGATION -> IslandColors.Accent
    IslandKind.PROGRESS -> IslandColors.Accent
    IslandKind.MEDIA -> ActiveTheme.tonal?.primary
        ?: media.ambientColor1?.takeIf { !ActiveTheme.hasDarkInkGlass }?.let { Color(it) }
        ?: IslandColors.AccentLight
}

private fun kindIcon(kind: IslandKind): LiquidIconKind = when (kind) {
    IslandKind.MESSAGE -> LiquidIconKind.MESSAGE
    IslandKind.CALL -> LiquidIconKind.PHONE
    IslandKind.NAVIGATION -> LiquidIconKind.COMPASS
    IslandKind.TIMER -> LiquidIconKind.UPDATE
    IslandKind.PROGRESS -> LiquidIconKind.DOWNLOAD
    IslandKind.MEDIA -> LiquidIconKind.MUSIC_NOTE
}

@Composable
private fun IslandLeadingIcon(activity: IslandActivity, app: AppInfo?, media: MediaPlaybackData, size: Dp, modifier: Modifier = Modifier) {
    val art = if (activity.kind == IslandKind.MEDIA) media.artBitmap else null
    when {
        art != null -> Image(
            bitmap = art,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
        )
        app != null -> Image(
            bitmap = app.colorIcon,
            contentDescription = app.label,
            modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
        )
        else -> Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
            LiquidIcon(kind = kindIcon(activity.kind), size = size * 0.7f, tint = accentFor(activity, media))
        }
    }
}

/** Prawa strona zwiniętej wyspy: licznik, korektor, pierścień postępu albo ikona rodzaju. */
@Composable
private fun IslandTrailing(activity: IslandActivity, media: MediaPlaybackData, nowMs: Long, height: Dp) {
    val accent = accentFor(activity, media)
    val chrono = LiquidIslandRules.chronometerText(activity, nowMs)
    when {
        chrono != null -> Text(
            text = chrono,
            color = accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
        activity.kind == IslandKind.MEDIA -> if (activity.isPlaying) {
            EqualizerBars(color = accent, height = height * 0.5f)
        } else {
            LiquidIcon(kind = LiquidIconKind.PAUSE, size = height * 0.45f, tint = accent)
        }
        activity.kind == IslandKind.PROGRESS -> ProgressRing(
            progress = activity.progress,
            color = accent,
            size = height * 0.6f
        )
        else -> LiquidIcon(kind = kindIcon(activity.kind), size = height * 0.5f, tint = accent)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IslandCompactPill(
    activity: IslandActivity,
    appsByPackage: Map<String, AppInfo>,
    media: MediaPlaybackData,
    nowMs: Long,
    height: Dp,
    interactionSource: MutableInteractionSource,
    iconModifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    // Zmiana aktywności: stara treść gaśnie, nowa wchodzi, a pigułka płynnie zmienia szerokość.
    AnimatedContent(
        targetState = activity.key,
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 110)) + scaleIn(tween(320, delayMillis = 110), initialScale = 0.85f))
                .togetherWith(fadeOut(tween(160)))
                .using(null)
        },
        contentAlignment = Alignment.Center,
        label = "islandPill",
        modifier = Modifier
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = str(R.string.expand),
                onLongClickLabel = str(R.string.open_app),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(bottom = ISLAND_TOUCH_BELOW)
            .animateContentSize(spring(dampingRatio = 0.78f, stiffness = 160f))
    ) { key ->
        val shown = rememberLast(activity.takeIf { it.key == key }) ?: return@AnimatedContent
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(height)
                .widthIn(min = height * 3.4f)
                .padding(horizontal = 7.dp)
        ) {
            IslandLeadingIcon(
                shown,
                appsByPackage[shown.packageName],
                media,
                size = height - 10.dp,
                modifier = if (key == activity.key) iconModifier else Modifier
            )
            Spacer(modifier = Modifier.width(8.dp))
            // Krótki opis: nadawca wiadomości albo tytuł utworu (pozostałe rodzaje mówią licznikiem/ikoną).
            val showTitle = (shown.kind == IslandKind.MESSAGE || shown.kind == IslandKind.MEDIA) &&
                shown.title.isNotBlank()
            if (showTitle) {
                MarqueeText(
                    text = shown.title,
                    color = IslandColors.Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.widthIn(max = 130.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Box(modifier = Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterEnd) {
                IslandTrailing(shown, media, nowMs, height)
            }
            Spacer(modifier = Modifier.width(3.dp))
        }
    }
}

/**
 * Odsunięcie palcem w górę albo w bok usuwa element z wyspy: kształt odlatuje w tę samą stronę
 * i dopiero wtedy wołane jest [onDismiss]. Za krótkie przesunięcie wraca sprężyście.
 * Stuknięcie i przytrzymanie obsługuje zawartość (przeciąganie rusza dopiero po progu dotyku).
 * Samo przesunięcie rysuje [IslandMorph], bo tło wyspy jest wspólne dla pigułki i bańki.
 */
@Composable
private fun Modifier.islandSwipeToDismiss(
    drag: Animatable<Offset, AnimationVector2D>,
    enabled: Boolean,
    onDismiss: suspend () -> Unit
): Modifier {
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val gestures = if (!enabled) Modifier else Modifier.pointerInput(drag) {
        val threshold = 36.dp.toPx()
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero },
            onDragCancel = { scope.launch { drag.animateTo(Offset.Zero) } },
            onDragEnd = {
                if (-total.y > threshold || abs(total.x) > threshold) {
                    // Zapamiętane teraz: w trakcie odlotu wyspa mogłaby już pokazywać coś innego.
                    val dismissThis = latestOnDismiss
                    scope.launch {
                        val direction = drag.value / drag.value.getDistance().coerceAtLeast(1f)
                        drag.animateTo(drag.value + direction * ISLAND_DISMISS_DISTANCE.toPx(), tween(200))
                        dismissThis()
                        drag.snapTo(Offset.Zero)
                    }
                } else {
                    scope.launch { drag.animateTo(Offset.Zero, spring(dampingRatio = 0.65f, stiffness = 260f)) }
                }
            }
        ) { change, amount ->
            change.consume()
            total += amount
            // W dół tylko lekki opór: ten kierunek niczego nie usuwa.
            val shown = Offset(total.x, if (total.y > 0f) total.y * 0.2f else total.y)
            scope.launch { drag.snapTo(shown) }
        }
    }
    return this.then(gestures)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IslandBubble(
    activity: IslandActivity,
    app: AppInfo?,
    media: MediaPlaybackData,
    size: Dp,
    iconModifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = size, height = size + ISLAND_TOUCH_BELOW)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = str(R.string.expand),
                onLongClickLabel = str(R.string.open_app),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            IslandLeadingIcon(activity, app, media, size = size - 10.dp, modifier = iconModifier)
        }
    }
}

@Composable
private fun IslandExpandedCard(
    activity: IslandActivity,
    app: AppInfo?,
    media: MediaPlaybackData,
    nowMs: Long,
    iconModifier: Modifier,
    onOpen: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onActionDone: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    val accent = accentFor(activity, media)
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .silentClick(onOpen)
        ) {
            IslandLeadingIcon(activity, app, media, size = 48.dp, modifier = iconModifier)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                MarqueeText(
                    text = activity.title.ifBlank { app?.label.orEmpty() },
                    color = IslandColors.Ink,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val sub = activity.subtitle.ifBlank { app?.label.orEmpty() }
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = IslandColors.ink(alpha = 0.62f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            IslandTrailing(activity, media, nowMs, 34.dp)
        }

        val progress = activity.progress
        if (progress != null || activity.indeterminate) {
            LinearIslandProgress(progress = progress, color = accent)
        }

        if (activity.kind == IslandKind.MEDIA) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IslandRoundButton(LiquidIconKind.PREV, 44.dp) { haptics.tap(); MediaHub.skipPrevious() }
                IslandRoundButton(if (media.isPlaying) LiquidIconKind.PAUSE else LiquidIconKind.PLAY, 56.dp) {
                    haptics.tap()
                    MediaHub.togglePlayPause(context, onLaunchApp)
                }
                IslandRoundButton(LiquidIconKind.NEXT, 44.dp) { haptics.tap(); MediaHub.skipNext() }
            }
        } else {
            val actions = remember(activity.key, activity.postTimeMs) { LiquidIslandHub.actionsFor(activity.key) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                actions.forEach { action ->
                    IslandTextButton(
                        label = action.title,
                        color = if (activity.kind == IslandKind.CALL && actions.size > 1 && action == actions.last()) {
                            IslandColors.DangerStrong
                        } else {
                            IslandColors.ink(alpha = 0.16f)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        haptics.tap()
                        LiquidIslandHub.runAction(context, action)
                        onActionDone()
                    }
                }
                if (actions.size < 3) {
                    IslandTextButton(
                        label = str(R.string.open),
                        color = accent.copy(alpha = 0.30f),
                        modifier = Modifier.weight(1f),
                        onClick = onOpen
                    )
                }
            }
        }
    }
}

@Composable
private fun IslandRoundButton(icon: LiquidIconKind, size: Dp, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(IslandColors.ink(alpha = 0.12f))
            .clickable(onClick = onClick)
    ) {
        LiquidIcon(kind = icon, size = size * 0.42f, tint = IslandColors.Ink)
    }
}

@Composable
private fun IslandTextButton(label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        Text(
            text = label,
            color = IslandColors.Ink,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EqualizerBars(color: Color, height: Dp) {
    val clock = rememberEqualizerClock()
    Canvas(modifier = Modifier.size(width = height * 0.95f, height = height)) {
        val barW = size.width / 5f
        val ms = clock.value
        repeat(3) { i ->
            val h = size.height * (0.3f + 0.7f * LiveTicks.bar(ms, 420f, i * 0.43f))
            drawRoundRect(
                color = color,
                topLeft = Offset(x = barW * (i * 2), y = (size.height - h) / 2f),
                size = Size(barW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun ProgressRing(progress: Float?, color: Color, size: Dp) {
    // Ruch tylko bez znanego postępu: nieużywana animacja też budzi ekran co klatkę.
    val spin = if (progress == null) {
        rememberInfiniteTransition(label = "islandRing").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "ringSpin"
        )
    } else {
        null
    }
    Canvas(modifier = Modifier.size(size)) {
        val stroke = this.size.minDimension * 0.16f
        val inset = stroke / 2f
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(
            color = color.copy(alpha = 0.25f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke)
        )
        drawArc(
            color = color,
            startAngle = (spin?.value ?: 0f) - 90f,
            sweepAngle = if (progress == null) 90f else 360f * progress,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun LinearIslandProgress(progress: Float?, color: Color) {
    val sweep = if (progress == null) {
        rememberInfiniteTransition(label = "islandBar").animateFloat(
            initialValue = -0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
            label = "barSweep"
        )
    } else {
        null
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(50))
            .background(IslandColors.ink(alpha = 0.14f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (progress != null) {
                drawRoundRect(
                    color = color,
                    size = Size(size.width * progress, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                )
            } else {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(size.width * (sweep?.value ?: 0f), 0f),
                    size = Size(size.width * 0.3f, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                )
            }
        }
    }
}

/** Rozwinięta wiadomość: treść, odpowiedź tekstem (RemoteInput), akcje aplikacji, Odrzuć i Otwórz. */
@Composable
private fun IslandIncomingCard(
    incoming: IncomingNotification,
    app: AppInfo?,
    iconModifier: Modifier,
    onOpen: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    var reply by remember(incoming.key) { mutableStateOf("") }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .silentClick(onOpen)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (app != null) {
                        Image(
                            bitmap = app.colorIcon,
                            contentDescription = app.label,
                            modifier = iconModifier.size(40.dp).clip(RoundedCornerShape(11.dp))
                        )
                    } else {
                        LiquidIcon(kind = LiquidIconKind.MESSAGE, size = 28.dp, tint = IslandColors.Accent, modifier = iconModifier)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = app?.label.orEmpty().uppercase(),
                            color = IslandColors.ink(alpha = 0.50f),
                            fontSize = 10.5.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        MarqueeText(
                            text = incoming.title.ifBlank { app?.label.orEmpty() },
                            color = IslandColors.Ink,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(IslandColors.ink(alpha = 0.12f))
                    .clickable { haptics.tap(); onClose() }
            ) {
                LiquidIcon(kind = LiquidIconKind.CLOSE, size = 12.dp, tint = IslandColors.ink(alpha = 0.85f))
            }
        }

        if (incoming.text.isNotBlank()) {
            Text(
                text = incoming.text,
                color = IslandColors.ink(alpha = 0.86f),
                fontSize = 14.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (incoming.replyAction != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(IslandColors.ink(alpha = 0.10f))
                        .border(0.6.dp, IslandColors.ink(alpha = 0.16f), RoundedCornerShape(21.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (reply.isEmpty()) {
                        Text(
                            text = incoming.replyLabel ?: str(R.string.reply),
                            color = IslandColors.ink(alpha = 0.45f),
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = reply,
                        onValueChange = { reply = it },
                        textStyle = TextStyle(color = IslandColors.Ink, fontSize = 14.sp),
                        cursorBrush = SolidColor(IslandColors.Accent),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val canSend = reply.isNotBlank()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (canSend) IslandColors.Accent else IslandColors.ink(alpha = 0.10f))
                        .clickable(enabled = canSend) {
                            if (LiquidIslandHub.reply(context, incoming, reply.trim())) {
                                haptics.confirm()
                                LiquidToast.show(context, str(R.string.sent), Toast.LENGTH_SHORT)
                                onClose()
                            } else {
                                LiquidToast.show(context, str(R.string.could_not_send_the_reply), Toast.LENGTH_SHORT)
                            }
                        }
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.ARROW_UP,
                        size = 18.dp,
                        tint = if (canSend) IslandColors.OnAccent else IslandColors.ink(alpha = 0.45f),
                        strokeWidthDp = 2.2.dp
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            incoming.actions.forEach { action ->
                IslandTextButton(
                    label = action.title,
                    color = IslandColors.ink(alpha = 0.16f),
                    modifier = Modifier.weight(1f)
                ) {
                    haptics.tap()
                    LiquidIslandHub.runIncomingAction(context, incoming, action)
                    onClose()
                }
            }
            if (incoming.clearable) {
                IslandTextButton(
                    label = str(R.string.dismiss),
                    color = IslandColors.DangerStrong.copy(alpha = 0.55f),
                    modifier = Modifier.weight(1f)
                ) {
                    haptics.tap()
                    LiquidIslandHub.dismiss(incoming)
                    onClose()
                }
            }
            IslandTextButton(
                label = str(R.string.open),
                color = IslandColors.Accent.copy(alpha = 0.30f),
                modifier = Modifier.weight(1f),
                onClick = onOpen
            )
        }
    }
}
