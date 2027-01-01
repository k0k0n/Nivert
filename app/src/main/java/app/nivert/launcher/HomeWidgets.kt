package app.nivert.launcher

import android.os.SystemClock
import android.app.AlarmManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object GlassStyle {
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.72f),
            Color.White.copy(alpha = 0.16f),
            Color.White.copy(alpha = 0.44f)
        )
    )

    /** Biała krawędź ginie na jasnej tapecie, więc jasne szkło ma w połowie obwodu delikatny cień. */
    val lightRimStops = listOf(
        0.00f to Color.White,
        0.34f to Color.White.copy(alpha = 0.70f),
        0.62f to Color(0xFF261C54).copy(alpha = 0.14f),
        1.00f to Color(0xFF261C54).copy(alpha = 0.22f)
    )
    val lightRimBrush = Brush.linearGradient(colorStops = lightRimStops.toTypedArray())

    /** Jasne Szkło na ciemnej tapecie: krawędź świeci dookoła, najmocniej w rogach. */
    val brightRimStops = listOf(
        0.00f to Color.White,
        0.30f to Color.White.copy(alpha = 0.72f),
        0.58f to Color.White.copy(alpha = 0.28f),
        1.00f to Color.White.copy(alpha = 0.88f)
    )
    val brightRimBrush = Brush.linearGradient(colorStops = brightRimStops.toTypedArray())

    val subtleIconRimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.34f),
            Color.White.copy(alpha = 0.06f),
            Color.White.copy(alpha = 0.16f)
        )
    )

    val highlightRimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.98f),
            Color.White.copy(alpha = 0.45f),
            Color.White.copy(alpha = 0.85f)
        )
    )

    /** Cień pod białym tekstem na szkle; ciemny tekst dostaje jasną poświatę tylko nad ciemnym zdjęciem. */
    val labelShadow: Shadow get() = InkShade.shadow ?: if (ActiveTheme.isLight) Shadow.None else darkShadow

    /** Cień podpisów na tapecie i na przyciemnionym tle. */
    val wallpaperShadow: Shadow get() = if (LiquidColors.WallpaperInk == Color.White) darkShadow else lightShadow

    val scrimShadow: Shadow get() = if (LiquidColors.ScrimInk == Color.White) darkShadow else Shadow.None

    private val lightShadow = Shadow(color = Color.White.copy(alpha = 0.70f), offset = Offset(0f, 1f), blurRadius = 4f)

    val darkShadow = Shadow(
        color = Color.Black.copy(alpha = 0.75f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    )

    val silverMonoFilter = ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.344f, 0.675f, 0.131f, 0f, 28f,
                0.344f, 0.675f, 0.131f, 0f, 28f,
                0.344f, 0.675f, 0.131f, 0f, 28f,
                0f, 0f, 0f, 0.82f, 0f
            )
        )
    )
}

/** Srebrny glif ikony w kolorze ciemnego tekstu, dla jasnych kafelków. */
private fun darkGlyphFilter(app: AppInfo): ColorFilter =
    if (app.isAlphaMaskGlyph) ColorFilter.tint(LightGlassTokens.Ink)
    else ColorFilter.tint(LightGlassTokens.Ink, BlendMode.Modulate)

@Composable
fun LiquidIconSquircle(
    app: AppInfo?,
    fallbackLabel: String,
    size: Dp,
    settings: LauncherSettings,
    badgeCount: Int = 0,
    showBadge: Boolean = true,
    isHighlighted: Boolean = false,
    lightweight: Boolean = false,
    /** Ikona w stylu „Szkło” na pulpicie i w docku załamuje tapetę. Wartość mówi, jak mocno. */
    wallpaperGlass: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val iconShape = settings.iconShape.toComposeShape()
    val tiltState = LocalTiltState.current
    val glassPalette = LocalGlassPalette.current
    // Barwione ikony są ciemne w obu wersjach Szkła, więc nie dostają mlecznego wypełnienia.
    val iconPalette = remember(glassPalette, settings.iconStyle) {
        if (settings.iconStyle == IconStyle.TINTED) glassPalette.copy(lightGlass = null) else glassPalette
    }
    val fill = rememberGlassFillBrush(settings, iconPalette)
    // Srebrne glify stylu „szkło” są jasne, więc w jasnej Palecie i Klasycznym dostają ciemne tło.
    // Jasne Szkło ma mleczny kafelek i ciemny glif.
    val cardBackdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val backdrop = if (ActiveTheme.isLight && glassPalette.lightGlass == null) Color(0xFF2C2C2E) else cardBackdrop
    val themedPalette = glassPalette.tonal?.takeIf { settings.hasThemedIcons }
    val iconStyle = if (app?.keepsOwnIcon == true) IconStyle.COLOR else settings.iconStyle
    val is3D = !lightweight && settings.depth3DMode != Depth3DMode.OFF
    val effectiveDepth = if (lightweight) Depth3DMode.OFF else settings.depth3DMode
    val elevationDp = when {
        lightweight || (!is3D && ActiveTheme.isFlat) -> 0.dp
        isHighlighted -> 10.dp
        is3D -> (4f + 4f * settings.depth3DMode.bevelStrength).dp
        else -> 3.dp
    }

    Box(modifier = modifier.size(size)) {
        when (iconStyle) {
            IconStyle.COLOR, IconStyle.DARK -> {
                val dark = iconStyle == IconStyle.DARK
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (elevationDp > 0.dp) {
                                Modifier.shadow(
                                    elevation = elevationDp,
                                    shape = iconShape,
                                    clip = false,
                                    ambientColor = Color.Black.copy(alpha = if (dark) 0.60f else 0.55f),
                                    spotColor = Color.Black.copy(alpha = if (dark) 0.72f else 0.65f)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(iconShape)
                        .convex3DIconOverlay(
                            shape = iconShape,
                            depth3DMode = effectiveDepth,
                            isHighlighted = isHighlighted,
                            isGlassMode = false,
                            tiltState = tiltState,
                            prismEnabled = settings.prismGlassEnabled
                        )
                ) {
                    if (app != null) {
                        Image(
                            bitmap = if (dark) app.darkIcon else app.colorIcon,
                            contentDescription = app.label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(if (dark) 0xFF1A1D26 else 0xFF283044))
                        ) {
                            Text(
                                text = fallbackLabel.take(2).uppercase(),
                                color = Color.White,
                                fontSize = (size.value * 0.30f).sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            IconStyle.GLASS -> {
                val glass = cardGlass(settings)
                val glassFill = rememberGlassFillBrush(glass, iconPalette)
                val corner = settings.iconShape.glassCorner(size)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .wallpaperRim(corner ?: 0.dp, enabled = wallpaperGlass != null && corner != null, depth = ICON_RIM, layer = 1, strength = wallpaperGlass ?: { 1f })
                        .clip(iconShape)
                        .background(backdrop)
                        .background(glassFill)
                        .then(
                            // Czyste szkło widać po załamaniu tapety, a poświata wraca, gdy ikona jest niesiona.
                            if (glass.isClearGlass && wallpaperGlass != null && corner != null && !isHighlighted) Modifier
                            else Modifier.convex3DIconOverlay(
                                shape = iconShape,
                                depth3DMode = effectiveDepth,
                                isHighlighted = isHighlighted,
                                isGlassMode = true,
                                tiltState = tiltState,
                                prismEnabled = settings.prismGlassEnabled
                            )
                        )
                ) {
                    if (app != null) {
                        if (app.isMonoGlyph) {
                            Image(
                                bitmap = app.monoIcon,
                                contentDescription = app.label,
                                colorFilter = glassPalette.lightGlass?.let { darkGlyphFilter(app) },
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Image(
                                bitmap = app.colorIcon,
                                contentDescription = app.label,
                                colorFilter = GlassStyle.silverMonoFilter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(iconShape)
                            )
                        }
                    } else {
                        Text(
                            text = fallbackLabel.take(2).uppercase(),
                            color = if (glassPalette.lightGlass != null) LiquidColors.Ink else Color.White,
                            fontSize = (size.value * 0.30f).sp,
                            fontWeight = FontWeight.Light
                        )
                    }
                }
            }

            IconStyle.TINTED -> {
                val tintColor = remember(settings.tintHue, settings.tintFollowWallpaper, glassPalette) {
                    glassPalette.effectiveIconTintColor(settings)
                }
                val tintedFilter = remember(tintColor, settings.tintStrength) {
                    tintedColorFilter(tintColor, settings.tintStrength)
                }
                val tintedSurface = remember(tintColor, settings.tintStrength, themedPalette) {
                    themedPalette?.iconContainer ?: lerp(Color(0xFF0A0E16), tintColor, 0.10f + 0.06f * settings.tintStrength).copy(alpha = 0.88f)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (is3D) {
                                Modifier.shadow(
                                    elevation = (4f + 3f * settings.depth3DMode.bevelStrength).dp,
                                    shape = iconShape,
                                    clip = false,
                                    ambientColor = Color.Black.copy(alpha = 0.48f),
                                    spotColor = Color.Black.copy(alpha = 0.58f)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(iconShape)
                        .background(tintedSurface)
                        .background(fill)
                        .convex3DIconOverlay(
                            shape = iconShape,
                            depth3DMode = effectiveDepth,
                            isHighlighted = isHighlighted,
                            isGlassMode = true,
                            tiltState = tiltState,
                            prismEnabled = settings.prismGlassEnabled
                        )
                ) {
                    if (app != null) {
                        if (app.isMonoGlyph) {
                            val glyphFilter = if (app.isAlphaMaskGlyph) {
                                ColorFilter.tint(tintColor)
                            } else {
                                ColorFilter.tint(tintColor, BlendMode.Modulate)
                            }
                            Image(
                                bitmap = app.monoIcon,
                                contentDescription = app.label,
                                colorFilter = glyphFilter,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Image(
                                bitmap = app.colorIcon,
                                contentDescription = app.label,
                                colorFilter = tintedFilter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(iconShape)
                            )
                        }
                    } else {
                        Text(
                            text = fallbackLabel.take(2).uppercase(),
                            color = tintColor,
                            fontSize = (size.value * 0.30f).sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (showBadge && badgeCount > 0) {
            NotificationBadgePill(
                count = badgeCount,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
            )
        }
    }
}

@Composable
fun LiquidFolderSquircle(
    apps: List<AppInfo>,
    size: Dp,
    settings: LauncherSettings,
    badgeCount: Int = 0,
    showBadge: Boolean = true,
    isHighlighted: Boolean = false,
    /** Folder stojący wprost na tapecie dostaje pełne szkło, a wartość mówi, jak mocne. W docku szkło ma już sam dock. */
    wallpaperGlass: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val folderShape = settings.iconShape.toComposeShape()
    val glassCorner = settings.iconShape.glassCorner(size)
    val tiltState = LocalTiltState.current
    val glassPalette = LocalGlassPalette.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val cardBackdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val backdrop = glassPalette.classic?.folder ?: cardBackdrop
    val previewApps = apps.take(4)

    val isTightCurve = settings.iconShape == IconShapeOption.ROUND ||
        settings.iconShape == IconShapeOption.TEARDROP
    val miniSize = size * if (isTightCurve) 0.32f else 0.37f
    val innerPad = if (isTightCurve) 7.dp else 5.dp
    val miniGap = if (isTightCurve) 3.dp else 4.dp
    val is3D = settings.depth3DMode != Depth3DMode.OFF

    Box(modifier = modifier.size(size)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(miniGap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .wallpaperRim(glassCorner ?: 0.dp, enabled = wallpaperGlass != null && glassCorner != null, depth = ICON_RIM, strength = wallpaperGlass ?: { 1f })
                .clip(folderShape)
                .background(backdrop)
                .background(fill)
                .then(
                    // Czysty folder pokazuje samo zdjęcie. Poświata wraca, gdy ikona ma do niego wpaść.
                    if (glass.isClearGlass && !isHighlighted) Modifier else Modifier.convex3DIconOverlay(
                        shape = folderShape,
                        depth3DMode = settings.depth3DMode,
                        isHighlighted = isHighlighted,
                        isGlassMode = true,
                        tiltState = tiltState,
                        prismEnabled = settings.prismGlassEnabled
                    )
                )
                .padding(innerPad)
        ) {
            for (rowIndex in 0..1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(miniGap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (colIndex in 0..1) {
                        val app = previewApps.getOrNull(rowIndex * 2 + colIndex)
                        if (app != null) {
                            when (if (app.keepsOwnIcon) IconStyle.COLOR else settings.iconStyle) {
                                IconStyle.COLOR -> {
                                    Image(
                                        bitmap = app.colorIcon,
                                        contentDescription = app.label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(miniSize)
                                            .clip(folderShape)
                                    )
                                }
                                IconStyle.DARK -> {
                                    Image(
                                        bitmap = app.darkIcon,
                                        contentDescription = app.label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(miniSize)
                                            .clip(folderShape)
                                    )
                                }
                                IconStyle.GLASS -> {
                                    if (app.isMonoGlyph) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(miniSize)
                                                .clip(folderShape)
                                                .background(LiquidColors.ink(alpha = 0.14f))
                                        ) {
                                            Image(
                                                bitmap = app.monoIcon,
                                                contentDescription = app.label,
                                                colorFilter = glassPalette.lightGlass?.let { darkGlyphFilter(app) },
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    } else {
                                        Image(
                                            bitmap = app.colorIcon,
                                            contentDescription = app.label,
                                            colorFilter = GlassStyle.silverMonoFilter,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(miniSize)
                                                .clip(folderShape)
                                        )
                                    }
                                }
                                IconStyle.TINTED -> {
                                    val tintColor = remember(settings.tintHue, settings.tintFollowWallpaper, glassPalette) {
                                        glassPalette.effectiveIconTintColor(settings)
                                    }
                                    val tintedFilter = remember(tintColor, settings.tintStrength) {
                                        tintedColorFilter(tintColor, settings.tintStrength)
                                    }
                                    if (app.isMonoGlyph) {
                                        val glyphFilter = if (app.isAlphaMaskGlyph) {
                                            ColorFilter.tint(tintColor)
                                        } else {
                                            ColorFilter.tint(tintColor, BlendMode.Modulate)
                                        }
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(miniSize)
                                                .clip(folderShape)
                                                .background(
                                                    glassPalette.tonal?.takeIf { settings.hasThemedIcons }?.iconContainer
                                                        ?: if (glassPalette.lightGlass != null) Color(0xFF1B2230) else tintColor.copy(alpha = 0.16f)
                                                )
                                        ) {
                                            Image(
                                                bitmap = app.monoIcon,
                                                contentDescription = app.label,
                                                colorFilter = glyphFilter,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    } else {
                                        Image(
                                            bitmap = app.colorIcon,
                                            contentDescription = app.label,
                                            colorFilter = tintedFilter,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(miniSize)
                                                .clip(folderShape)
                                        )
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.size(miniSize))
                        }
                    }
                }
            }
        }

        if (showBadge && badgeCount > 0) {
            NotificationBadgePill(
                count = badgeCount,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
            )
        }
    }
}

@Composable
private fun NotificationBadgePill(
    count: Int,
    modifier: Modifier = Modifier
) {
    val tonal = ActiveTheme.tonal
    val classic = ActiveTheme.classic
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .clip(CircleShape)
            .then(
                if (tonal != null) {
                    Modifier.background(tonal.error)
                } else if (classic != null) {
                    Modifier.background(classic.badge)
                } else {
                    Modifier
                        .background(Color(0xFF1C1F26).copy(alpha = 0.88f))
                        .background(Color.White.copy(alpha = 0.22f))
                        .border(1.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                }
            )
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = tonal?.onError ?: Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun WidgetStackCard(
    widgets: List<WidgetType>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    isEditMode: Boolean,
    isHighlighted: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWeather: () -> Unit,
    onEnterEditMode: () -> Unit,
    isLiveActive: Boolean = true,
    isFrameless: Boolean = false,
    own: OwnWidget? = null,
    modifier: Modifier = Modifier
) {
    if (widgets.isEmpty()) return

    if (widgets.size == 1) {
        WidgetCard(
            widgetType = widgets.first(),
            settings = settings,
            liveDataMap = liveDataMap,
            hasNotificationAccess = hasNotificationAccess,
            widgetExtras = widgetExtras,
            isEditMode = isEditMode,
            isHighlighted = isHighlighted,
            onLaunchApp = onLaunchApp,
            onOpenNotificationSettings = onOpenNotificationSettings,
            onRefreshWeather = onRefreshWeather,
            onEnterEditMode = onEnterEditMode,
            isLiveActive = isLiveActive,
            isFrameless = isFrameless,
            own = own,
            modifier = modifier
        )
        return
    }

    val widgetCount = widgets.size
    val virtualCount = 10_000
    val startPage = remember(widgetCount) {
        val mid = virtualCount / 2
        mid - (mid % widgetCount)
    }
    val pagerState = rememberPagerState(
        initialPage = startPage,
        pageCount = { virtualCount }
    )
    KeepPagerAligned(pagerState)
    val activeRealIndex = ((pagerState.currentPage % widgetCount) + widgetCount) % widgetCount
    // Pełne karty mają jeden kolor, więc zamiast krawędzi szkła rozdziela je przerwa i inny odcień spodu.
    val isFlatTheme = ActiveTheme.isFlat
    val stackPeekDp = 10.dp
    val stackFrame = rememberLayoutAnchor()
    val stackClock = remember(stackFrame) { StackClock(stackFrame) }
    val stackTopRadius = remember(widgets, ActiveTheme.tonal, ActiveTheme.classic) { widgets.minOf { widgetCornerRadius(it) } }

    // Smart Stack context intelligence: observe ONLY hubs relevant to widgets in this stack!
    val hasMusic = remember(widgets) { widgets.any { it == WidgetType.MUSIC_SMALL || it == WidgetType.MUSIC_WIDE } }
    val hasTimer = remember(widgets) { widgets.any { it == WidgetType.TIMER_SMALL || it == WidgetType.TIMER_WIDE } }
    val hasBt = remember(widgets) { widgets.any { it == WidgetType.BLUETOOTH_BATTERY_WIDE } }
    val hasCalendar = remember(widgets) {
        widgets.any {
            it == WidgetType.CALENDAR_SMALL || it == WidgetType.CALENDAR_WIDE || it == WidgetType.CALENDAR_MONTH_LARGE || it == WidgetType.DAY_ARC_WIDE
        }
    }

    val isMusicPlaying = if (settings.smartStackEnabled && hasMusic) {
        MediaHub.playback.collectAsStateWithLifecycle().value.isPlaying
    } else false
    val isTimerRunning = if (settings.smartStackEnabled && hasTimer) {
        TimerHub.state.collectAsStateWithLifecycle().value.isRunning
    } else false
    val hasConnectedBtDevice = if (settings.smartStackEnabled && hasBt) {
        BluetoothBatteryHub.snapshot.collectAsStateWithLifecycle().value.devices.any { it.isConnected }
    } else false
    val calendarCount = if (settings.smartStackEnabled && hasCalendar) {
        CalendarHub.events.collectAsStateWithLifecycle().value.size
    } else 0
    // Priorytet stosu zależy od pory dnia — przeliczamy go dokładnie przy zmianie godziny
    // (wcześniej przypadkowo przy każdym kroku, bo liczba kroków była kluczem `remember`).
    var currentHour by remember { mutableIntStateOf(LocalTime.now().hour) }
    val hourOwner = LocalLifecycleOwner.current
    LaunchedEffect(settings.smartStackEnabled, hourOwner) {
        if (settings.smartStackEnabled) hourOwner.whileOnTop {
            while (true) {
                val now = LocalTime.now()
                currentHour = now.hour
                val msToNextHour = ((60 - now.minute) * 60L - now.second) * 1000L + 500L
                delay(msToNextHour.coerceAtLeast(1_000L))
            }
        }
    }

    var lastManualSwipeMs by remember { mutableLongStateOf(0L) }
    var lastAutoTargetIdx by remember { mutableIntStateOf(-1) }

    var showStackIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.isScrollInProgress, activeRealIndex, isEditMode) {
        if (pagerState.isScrollInProgress) {
            lastManualSwipeMs = System.currentTimeMillis()
        }
        if (isEditMode || pagerState.isScrollInProgress) {
            showStackIndicator = true
        } else {
            showStackIndicator = true
            delay(1800L)
            showStackIndicator = false
        }
    }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (showStackIndicator) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "stackPillAlpha"
    )

    val totalUnreadNotifs = remember(liveDataMap) { liveDataMap.values.sumOf { it.count } }
    val smartTargetIndex = remember(
        settings.smartStackEnabled,
        widgets,
        isMusicPlaying,
        isTimerRunning,
        totalUnreadNotifs,
        calendarCount,
        hasConnectedBtDevice,
        currentHour
    ) {
        if (!settings.smartStackEnabled) return@remember -1
        val hour = currentHour
        val priority: List<WidgetType> = buildList {
            if (isMusicPlaying) {
                add(WidgetType.MUSIC_SMALL)
                add(WidgetType.MUSIC_WIDE)
            }
            if (isTimerRunning) {
                add(WidgetType.TIMER_SMALL)
                add(WidgetType.TIMER_WIDE)
            }
            if (hasConnectedBtDevice) {
                add(WidgetType.BLUETOOTH_BATTERY_WIDE)
            }
            if (totalUnreadNotifs > 0) {
                add(WidgetType.NOTIFICATIONS_WIDE)
            }
            if (hour in 6..10) {
                add(WidgetType.DAY_ARC_WIDE)
                add(WidgetType.AT_A_GLANCE_SLIM)
                add(WidgetType.WEATHER_SMALL)
                add(WidgetType.WEATHER_WIDE)
                add(WidgetType.WEATHER_LARGE)
                add(WidgetType.CALENDAR_SMALL)
                add(WidgetType.CALENDAR_WIDE)
                add(WidgetType.CALENDAR_MONTH_LARGE)
            } else if (hour >= 19) {
                add(WidgetType.STEPS_WIDE)
                add(WidgetType.STEPS_SMALL)
                add(WidgetType.HABITS_COUNTDOWN_WIDE)
                add(WidgetType.HABITS_COUNTDOWN_SMALL)
            } else if (calendarCount > 0 && hour in 9..18) {
                add(WidgetType.DAY_ARC_WIDE)
                add(WidgetType.CALENDAR_WIDE)
                add(WidgetType.CALENDAR_MONTH_LARGE)
                add(WidgetType.CALENDAR_SMALL)
            }
        }
        priority.firstNotNullOfOrNull { desired ->
            widgets.indexOf(desired).takeIf { it >= 0 }
        } ?: -1
    }

    LaunchedEffect(smartTargetIndex, settings.smartStackEnabled, isLiveActive, isEditMode) {
        if (!settings.smartStackEnabled || !isLiveActive || isEditMode) return@LaunchedEffect
        if (smartTargetIndex < 0 || smartTargetIndex == activeRealIndex) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val recentlySwipedByUser = (now - lastManualSwipeMs) < 5L * 60L * 1000L
        if (recentlySwipedByUser && smartTargetIndex == lastAutoTargetIdx) return@LaunchedEffect
        lastAutoTargetIdx = smartTargetIndex
        val delta = (smartTargetIndex - activeRealIndex + widgetCount) % widgetCount
        if (delta > 0) {
            val step = if (delta <= widgetCount / 2) delta else delta - widgetCount
            pagerState.animateScrollToPage((pagerState.currentPage + step).coerceIn(0, virtualCount - 1))
        }
    }

    val clockAround = remember(stackClock) { Modifier.subjectAround(widgetCornerRadius(WidgetType.CLOCK_WIDE)) { stackClock.front } }
    Box(modifier = modifier.fillMaxSize().then(if (WidgetType.CLOCK_WIDE in widgets) clockAround else Modifier)) {
        // Stos kart: następna leży pod spodem i odsłania się w całości, gdy przednia wyjeżdża w górę
        // (geometria i wycinanie w StackCarousel.kt).
        VerticalPager(
            state = pagerState,
            userScrollEnabled = !isEditMode,
            beyondViewportPageCount = 1,
            contentPadding = PaddingValues(bottom = stackPeekDp),
            modifier = Modifier
                .fillMaxSize()
                .then(stackFrame.modifier)
                .clip(RoundedCornerShape(topStart = stackTopRadius, topEnd = stackTopRadius))
        ) { page ->
            val widgetType = widgets[((page % widgetCount) + widgetCount) % widgetCount]
            val coverType = widgets[((page - 1) % widgetCount + widgetCount) % widgetCount]

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(-page.toFloat())
                    .stackCarouselCard(
                        offset = { (page - pagerState.currentPage) - pagerState.currentPageOffsetFraction },
                        peek = stackPeekDp,
                        coverCornerRadius = widgetCornerRadius(coverType),
                        contactShadow = when {
                            ActiveTheme.isLight -> 0.30f
                            !isFlatTheme -> 0f
                            else -> 0.22f
                        },
                        backTint = when {
                            ActiveTheme.isLight -> Color.Black.copy(alpha = 0.14f)
                            !isFlatTheme -> Color.Transparent
                            else -> Color.White.copy(alpha = 0.26f)
                        }
                    )
            ) {
                val isFrontCard = (page == pagerState.currentPage)
                val glassSeen = remember(page) { { StackCarousel.glass((page - pagerState.currentPage) - pagerState.currentPageOffsetFraction) } }
                val lightSeen = remember(page) { { StackCarousel.light((page - pagerState.currentPage) - pagerState.currentPageOffsetFraction) } }
                CompositionLocalProvider(LocalLightStrength provides lightSeen) { WidgetCard(
                    widgetType = widgetType,
                    settings = settings,
                    liveDataMap = liveDataMap,
                    hasNotificationAccess = hasNotificationAccess,
                    widgetExtras = widgetExtras,
                    isEditMode = isEditMode || !isFrontCard,
                    isFrontCard = isFrontCard,
                    showEditBorder = isEditMode,
                    isHighlighted = isHighlighted,
                    isFrameless = isFrameless,
                    own = own,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onRefreshWeather = onRefreshWeather,
                    onEnterEditMode = onEnterEditMode,
                    isLiveActive = isLiveActive && isFrontCard,
                    rimStrength = glassSeen,
                    rimStack = remember(page, stackTopRadius, stackPeekDp, coverType) {
                        RimStack(stackTopRadius, stackPeekDp, widgetCornerRadius(coverType), stackClock, { stackFrame.place }) { pagerState.currentPage + pagerState.currentPageOffsetFraction - page }
                    }
                ) }
            }
        }

        if (indicatorAlpha > 0.01f) {
            Column(
                verticalArrangement = Arrangement.spacedBy(3.5.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, bottom = stackPeekDp)
                    .zIndex(5f)
                    .graphicsLayer { alpha = indicatorAlpha }
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.38f), RoundedCornerShape(50))
                    .padding(horizontal = 2.5.dp, vertical = 4.dp)
            ) {
                if (settings.smartStackEnabled) {
                    Text(
                        text = "✦",
                        color = LiquidColors.AccentOnDark,
                        fontSize = 6.5.sp
                    )
                }
                repeat(widgetCount) { idx ->
                    val active = activeRealIndex == idx
                    Box(
                        modifier = Modifier
                            .size(if (active) 5.dp else 3.5.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) Color.White
                                else Color.White.copy(alpha = 0.42f)
                            )
                    )
                }
            }
        }
    }
}

internal fun widgetCornerRadius(type: WidgetType): Dp =
    if (type == WidgetType.AT_A_GLANCE_SLIM) 22.dp else ActiveTheme.cardRadiusOr(26f).dp

private val WEATHER_WIDGETS = setOf(WidgetType.WEATHER_SMALL, WidgetType.WEATHER_WIDE, WidgetType.WEATHER_LARGE)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WidgetCard(
    widgetType: WidgetType,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    hasNotificationAccess: Boolean,
    widgetExtras: WidgetExtras,
    isEditMode: Boolean,
    isHighlighted: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWeather: () -> Unit,
    onEnterEditMode: () -> Unit,
    isLiveActive: Boolean = true,
    isFrameless: Boolean = false,
    showEditBorder: Boolean = isEditMode,
    /** Ile szkła ma karta; w stosie tylna dostaje je dopiero, gdy zaczyna się odsłaniać. */
    rimStrength: () -> Float = { 1f },
    rimStack: RimStack? = null,
    isFrontCard: Boolean = true,
    /** Klocki widżetu [WidgetType.OWN]. */
    own: OwnWidget? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(widgetCornerRadius(widgetType))
    val tiltState = LocalTiltState.current
    val glassPalette = LocalGlassPalette.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val tonal = glassPalette.tonal
    val classic = glassPalette.classic
    val glassBackdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val backdrop = if (tonal != null && widgetType in WEATHER_WIDGETS) tonal.desktopAccentCard else glassBackdrop
    val rim = remember(glass, isHighlighted, glassPalette) {
        glassPalette.cardRimBrush(glass, isHighlighted)
    }
    val isMusicWidget = widgetType == WidgetType.MUSIC_SMALL || widgetType == WidgetType.MUSIC_WIDE
    val localMediaData = if (isMusicWidget) {
        MediaHub.playback.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val musicGlowBrush = remember(
        localMediaData?.ambientColor1,
        localMediaData?.ambientColor2,
        localMediaData?.isPlaying
    ) {
        val m = localMediaData ?: return@remember null
        val c1 = m.ambientColor1
        val c2 = m.ambientColor2
        if (c1 != null && c2 != null) {
            val boost = if (m.isPlaying) 0.34f else 0.20f
            Brush.linearGradient(
                colors = listOf(
                    Color(c1).copy(alpha = boost),
                    Color(c2).copy(alpha = boost * 0.72f),
                    Color.Transparent
                )
            )
        } else {
            null
        }
    }

    val musicPlace = localMediaData?.let { rememberMusicPlace(it, active = !isEditMode) } ?: remember { MusicPlace() }

    val skyWeather = if (widgetType in WEATHER_WIDGETS) WeatherHub.weather.collectAsStateWithLifecycle().value else null
    val weatherTouch = rememberWeatherTouch(skyWeather, enabled = !isEditMode)

    val dayArc = if (widgetType == WidgetType.DAY_ARC_WIDE) rememberDayArcState(active = !isEditMode, scale = LocalWidgetScale.current) else null

    val skyNews = if (widgetType == WidgetType.CLOCK_WIDE && settings.clockFace == ClockFace.SKY) rememberClockNews(widgetExtras.hasCalendarAccess) else null

    // Ciemny tekst zniknąłby na ciemnej tapecie, a biały na jasnej, więc wtedy karta zostaje.
    val needsCard = ActiveTheme.isLight != glassPalette.isLightWallpaper
    val light = when {
        localMediaData != null -> Modifier.musicInLight(musicPlace, localMediaData, widgetCornerRadius(widgetType), enabled = !isEditMode, active = !isEditMode)
        skyNews != null -> Modifier.clockSky(skyNews, isSouth = settings.weatherLat < 0.0)
        dayArc != null -> Modifier.dayInLight(dayArc, widgetCornerRadius(widgetType), enabled = !isEditMode)
        widgetType == WidgetType.OWN && own?.light != null -> Modifier.ownInLight(own.light, widgetExtras, widgetCornerRadius(widgetType), active = !isEditMode)
        widgetType == WidgetType.TIMER_SMALL || widgetType == WidgetType.TIMER_WIDE -> Modifier.timerInLight(widgetCornerRadius(widgetType), active = !isEditMode)
        else -> Modifier
    }
    val pageFront = if (widgetType == WidgetType.CLOCK_WIDE) LocalDepthFront.current else null
    // Postać stoi przed szkłem karty. Cyfry chowają się za nią tylko wtedy, gdy da się je dalej odczytać, a reszta treści zostaje na wierzchu.
    val face = settings.clockFace
    val clockDigits = rememberLayoutAnchor()
    val clockCard = rememberLayoutAnchor()
    val depthFront = remember(pageFront, rimStack, face) { pageFront?.forCard(clockDigits, clockCard, rimStack?.clock?.frame, isPlain = face == ClockFace.PLAIN, isOpaque = face == ClockFace.SKY) { rimStack?.order?.invoke() ?: 0f } }
    val inCard = remember(depthFront) { Modifier.subjectInCard(depthFront) }
    val around = remember(depthFront) { Modifier.subjectAround(widgetCornerRadius(widgetType)) { depthFront } }
    if (rimStack != null && depthFront != null && isFrontCard) DisposableEffect(rimStack.clock, depthFront) {
        rimStack.clock.front = depthFront
        onDispose { if (rimStack.clock.front === depthFront) rimStack.clock.front = null }
    }
    val surfaceModifier = if (isFrameless && !isHighlighted && !needsCard) {
        Modifier
            .clip(shape)
            .then(light)
            .then(
                if (showEditBorder) {
                    Modifier.border(0.9.dp, Color.White.copy(alpha = 0.28f), shape)
                } else {
                    Modifier
                }
            )
    } else {
        // No Modifier.shadow() on translucent glass — RenderNode shadow bleeds through semi-transparent
        // cards as a dark inner rectangle that resizes during 3D tilt and pager motion.
        Modifier
            .wallpaperRim(widgetCornerRadius(widgetType), stack = rimStack, subject = { 1f - (rimStack?.clock?.front?.takeIf { it !== depthFront }?.around() ?: 0f) }, isStraight = { depthFront?.isStraight == true }, strength = rimStrength)
            .then(if (weatherTouch != null) Modifier.weatherTouch(weatherTouch, widgetCornerRadius(widgetType)) else Modifier)
            .clip(shape)
            .then(
                if (classic != null && widgetType in WEATHER_WIDGETS) Modifier.background(classic.weather)
                else Modifier.background(backdrop)
            )
            .then(if (musicGlowBrush != null && (localMediaData?.durationMs ?: 0L) <= 0L && tonal == null && classic == null && glassPalette.lightGlass == null) Modifier.background(musicGlowBrush) else Modifier)
            .background(fill)
            .liquidFrostGlassSurface(glass.glassFrost)
            .then(if (widgetType in WEATHER_WIDGETS) Modifier.weatherOnGlass(skyWeather, widgetCornerRadius(widgetType), moving = !isEditMode, touch = weatherTouch) else Modifier)
            .then(light)
            .liquid3DGlassHighlight(glass.depth3DMode, tiltState, settings.prismGlassEnabled, under = depthFront != null)
            .lightGlassEdge(shape, glass)
            .border(
                width = if (isHighlighted) 1.8.dp else 1.2.dp,
                brush = rim,
                shape = shape
            )
    }

    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun cardPlace(): Rect? = place[0]?.takeIf { it.isAttached }?.let { Rect(it.localToRoot(Offset.Zero), Size(it.size.width.toFloat(), it.size.height.toFloat())) }
    val openCard: (CardKind) -> Unit = { kind -> widgetExtras.onOpenCard(kind, cardPlace()) }
    val contentPadding = when (widgetType) {
        WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE -> NoPadding
        WidgetType.AT_A_GLANCE_SLIM -> PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        else -> PaddingValues(14.dp)
    }

    InkShaded { WipeTiming(weatherTouch) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { place[0] = it }
                .then(if (depthFront == null) Modifier else depthFront.card.modifier)
                // W stosie obrys rysuje cały stos, bo jego ramka ucina karty.
                .then(if (depthFront == null || rimStack != null) Modifier else around)
                .then(surfaceModifier)
                .then(inCard)
                .then(
                    if (!isEditMode) {
                        Modifier.combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = onEnterEditMode
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(contentPadding)
        ) { WidgetScaled {
            when (widgetType) {
                WidgetType.OWN -> OwnWidgetContent(
                    own = own ?: OwnWidget.START,
                    settings = settings,
                    extras = widgetExtras,
                    hasNotificationAccess = hasNotificationAccess,
                    isEditMode = isEditMode,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onOpenCard = openCard,
                    onLongClick = onEnterEditMode
                )
                WidgetType.CLOCK_WIDE -> if (settings.clockFace == ClockFace.PLAIN) ClockWideWidget(
                    depthFront = depthFront,
                    liveDataMap = liveDataMap,
                    isEditMode = isEditMode,
                    onLongClick = onEnterEditMode
                ) else {
                    val context = LocalContext.current
                    val news = skyNews ?: rememberClockNews(widgetExtras.hasCalendarAccess)
                    val open = Modifier.cardClick(!isEditMode, onEnterEditMode) { WidgetAppLauncher.openClockApp(context) }
                    when (settings.clockFace) {
                        ClockFace.TAPE -> TapeClock(news, open, depthFront)
                        ClockFace.SKY -> SkyClock(news, open, depthFront)
                        else -> WordsClock(news, open, depthFront)
                    }
                }
                WidgetType.CLOCK_ANALOG_SMALL -> ClockAnalogSmallWidget(
                    isEditMode = isEditMode,
                    isLiveActive = isLiveActive,
                    onLongClick = onEnterEditMode
                )
                WidgetType.DAY_ARC_WIDE -> if (dayArc != null) DayArcWideWidget(
                    state = dayArc,
                    hasCalendarAccess = widgetExtras.hasCalendarAccess,
                    checklist = widgetExtras.checklist,
                    isEditMode = isEditMode,
                    onRequestPermission = widgetExtras.onRequestCalendarPermission,
                    onOpenCard = openCard,
                    onLongClick = onEnterEditMode
                )
                WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE -> PhotoFrameWidget(
                    photoFiles = widgetExtras.photoFiles,
                    folder = widgetExtras.photoFolder,
                    autoRotate = widgetExtras.photoAutoRotate,
                    every = widgetExtras.photoSeconds * 1_000L,
                    change = widgetExtras.photoChange,
                    isEditMode = isEditMode,
                    isLiveActive = isLiveActive,
                    onPickPhotos = widgetExtras.onPickPhotoWidgetImages,
                    onOpenPhoto = { name -> widgetExtras.onOpenPhoto(name, PhotoTurn.of(widgetType.name, SystemClock.elapsedRealtime()), cardPlace()) },
                    onLongClick = onEnterEditMode,
                    turn = remember(widgetType) { PhotoTurn.of(widgetType.name, SystemClock.elapsedRealtime()) }
                )
                WidgetType.WEATHER_SMALL -> {
                    val weatherData by WeatherHub.weather.collectAsStateWithLifecycle()
                    val isWeatherLoading by WeatherHub.isLoading.collectAsStateWithLifecycle()
                    WeatherSmallWidget(
                        weather = weatherData,
                        isLoading = isWeatherLoading,
                    cityFallback = cityTitle(settings.weatherCity),
                    isEditMode = isEditMode,
                    isLiveActive = isLiveActive,
                        onRefresh = onRefreshWeather,
                        onOpen = { openCard(CardKind.WEATHER) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.WEATHER_WIDE -> {
                    val weatherData by WeatherHub.weather.collectAsStateWithLifecycle()
                    val isWeatherLoading by WeatherHub.isLoading.collectAsStateWithLifecycle()
                    WeatherWideWidget(
                        weather = weatherData,
                        isLoading = isWeatherLoading,
                    cityFallback = cityTitle(settings.weatherCity),
                    isEditMode = isEditMode,
                    isLiveActive = isLiveActive,
                        onRefresh = onRefreshWeather,
                        onOpen = { openCard(CardKind.WEATHER) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.MUSIC_SMALL -> MusicSmallWidget(
                    media = localMediaData ?: MediaPlaybackData(),
                    place = musicPlace,
                    change = settings.photoWidgetChange,
                    hasNotificationAccess = hasNotificationAccess,
                    isEditMode = isEditMode,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onLongClick = onEnterEditMode
                )
                WidgetType.MUSIC_WIDE -> MusicWideWidget(
                    media = localMediaData ?: MediaPlaybackData(),
                    place = musicPlace,
                    change = settings.photoWidgetChange,
                    hasNotificationAccess = hasNotificationAccess,
                    isEditMode = isEditMode,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onLongClick = onEnterEditMode,
                    isLiveActive = isLiveActive
                )
                WidgetType.CALCULATOR_WIDE -> CalculatorWideWidget(
                    isEditMode = isEditMode
                )
                WidgetType.NOTES_SMALL -> NotesChecklistWidget(
                    checklist = widgetExtras.checklist,
                    isWide = false,
                    isEditMode = isEditMode,
                    onToggleItem = widgetExtras.onToggleChecklistItem,
                    onOpenEditor = { openCard(CardKind.TASKS) }
                )
                WidgetType.NOTES_WIDE -> NotesChecklistWidget(
                    checklist = widgetExtras.checklist,
                    isWide = true,
                    isEditMode = isEditMode,
                    onToggleItem = widgetExtras.onToggleChecklistItem,
                    onOpenEditor = { openCard(CardKind.TASKS) }
                )
                WidgetType.CALENDAR_SMALL -> {
                    val events by CalendarHub.events.collectAsStateWithLifecycle()
                    CalendarSmallWidget(
                        next = events.firstOrNull().takeIf { widgetExtras.hasCalendarAccess },
                        isEditMode = isEditMode,
                        onOpen = { openCard(CardKind.CALENDAR) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.CALENDAR_WIDE -> {
                    val calendarEvents by CalendarHub.events.collectAsStateWithLifecycle()
                    CalendarEventsWideWidget(
                        events = calendarEvents,
                    hasCalendarAccess = widgetExtras.hasCalendarAccess,
                    isEditMode = isEditMode,
                    onRequestPermission = widgetExtras.onRequestCalendarPermission,
                    onRefresh = widgetExtras.onRefreshCalendar,
                        onOpen = { openCard(CardKind.CALENDAR) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.TIMER_SMALL -> TimerSmallWidget(
                    isEditMode = isEditMode
                )
                WidgetType.CONTROLS_SMALL -> ControlsSmallWidget(
                    isEditMode = isEditMode
                )
                WidgetType.BATTERY_SMALL -> BatterySmallWidget(
                    onOpen = { openCard(CardKind.BATTERY) },
                    isEditMode = isEditMode,
                    onLongClick = onEnterEditMode
                )
                WidgetType.NOTIFICATIONS_WIDE -> NotificationsWideWidget(
                    appOf = widgetExtras.appOf,
                    settings = settings,
                    liveDataMap = liveDataMap,
                    hasNotificationAccess = hasNotificationAccess,
                    isEditMode = isEditMode,
                    onLaunchApp = onLaunchApp,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onLongClick = onEnterEditMode
                )
                WidgetType.SCREEN_TIME_WIDE -> {
                    val screenTimeData by ScreenTimeHub.data.collectAsStateWithLifecycle()
                    ScreenTimeWideWidget(
                        screenTime = screenTimeData,
                        limit = widgetExtras.screenLimitMin,
                        isEditMode = isEditMode,
                        onOpen = { openCard(CardKind.SCREEN_TIME) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.LOCATION_COMPASS_WIDE -> {
                    val locationData by LocationCompassHub.location.collectAsStateWithLifecycle()
                    val owner = LocalLifecycleOwner.current
                    val context = LocalContext.current
                    val latest by rememberUpdatedState(settings)
                    LaunchedEffect(owner, isLiveActive) {
                        if (isLiveActive) owner.whileOnTop {
                            delay(AFTER_RETURN_MS)
                            LocationCompassHub.refreshIfOld(context, latest)
                        }
                    }
                    LocationCompassWideWidget(
                        locationData = locationData,
                        isEditMode = isEditMode,
                        onLongClick = onEnterEditMode,
                        isLiveActive = isLiveActive
                    )
                }
                WidgetType.AT_A_GLANCE_SLIM -> {
                    val weatherData by WeatherHub.weather.collectAsStateWithLifecycle()
                    val calendarEvents by CalendarHub.events.collectAsStateWithLifecycle()
                    AtAGlanceSlimWidget(
                        weather = weatherData,
                        events = calendarEvents,
                        isEditMode = isEditMode,
                        isLiveActive = isLiveActive,
                        onRefreshWeather = onRefreshWeather,
                        onOpenCard = openCard,
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.WEATHER_LARGE -> {
                    val weatherData by WeatherHub.weather.collectAsStateWithLifecycle()
                    val isWeatherLoading by WeatherHub.isLoading.collectAsStateWithLifecycle()
                    WeatherLargeWidget(
                        weather = weatherData,
                        isLoading = isWeatherLoading,
                        cityFallback = cityTitle(settings.weatherCity),
                        isEditMode = isEditMode,
                        isLiveActive = isLiveActive,
                        onRefresh = onRefreshWeather,
                        onOpen = { openCard(CardKind.WEATHER) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.CALENDAR_MONTH_LARGE -> {
                    val calendarEvents by CalendarHub.events.collectAsStateWithLifecycle()
                    CalendarMonthLargeWidget(
                        events = calendarEvents,
                        hasCalendarAccess = widgetExtras.hasCalendarAccess,
                        isEditMode = isEditMode,
                        onRequestPermission = widgetExtras.onRequestCalendarPermission,
                        onOpen = { openCard(CardKind.CALENDAR) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.TIMER_WIDE -> TimerWideWidget(
                    isEditMode = isEditMode
                )
                WidgetType.BLUETOOTH_BATTERY_WIDE -> {
                    val btBatteryData by BluetoothBatteryHub.snapshot.collectAsStateWithLifecycle()
                    BluetoothBatteryWideWidget(
                        snapshot = btBatteryData,
                        isEditMode = isEditMode,
                        onRequestBtPermission = widgetExtras.onRequestBluetoothPermission,
                        onOpen = { openCard(CardKind.BATTERY) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.STEPS_SMALL -> {
                    val stepCounterData by StepCounterHub.snapshot.collectAsStateWithLifecycle()
                    StepsActivityWidget(
                        snapshot = stepCounterData,
                        goal = widgetExtras.stepGoal,
                        isWide = false,
                        isEditMode = isEditMode,
                        onRequestActivityPermission = widgetExtras.onRequestActivityPermission,
                        onOpen = { openCard(CardKind.STEPS) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.STEPS_WIDE -> {
                    val stepCounterData by StepCounterHub.snapshot.collectAsStateWithLifecycle()
                    StepsActivityWidget(
                        snapshot = stepCounterData,
                        goal = widgetExtras.stepGoal,
                        isWide = true,
                        isEditMode = isEditMode,
                        onRequestActivityPermission = widgetExtras.onRequestActivityPermission,
                        onOpen = { openCard(CardKind.STEPS) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.HABITS_COUNTDOWN_SMALL -> HabitsCountdownWidget(
                    habits = widgetExtras.habits,
                    countdowns = widgetExtras.countdowns,
                    isWide = false,
                    isEditMode = isEditMode,
                    onTapHabit = widgetExtras.onTapHabit,
                    onDecrementHabit = widgetExtras.onDecrementHabit,
                    onOpenEditor = widgetExtras.onOpenHabitsEditor,
                    onLongClick = onEnterEditMode
                )
                WidgetType.HABITS_COUNTDOWN_WIDE -> HabitsCountdownWidget(
                    habits = widgetExtras.habits,
                    countdowns = widgetExtras.countdowns,
                    isWide = true,
                    isEditMode = isEditMode,
                    onTapHabit = widgetExtras.onTapHabit,
                    onDecrementHabit = widgetExtras.onDecrementHabit,
                    onOpenEditor = widgetExtras.onOpenHabitsEditor,
                    onLongClick = onEnterEditMode
                )
                WidgetType.CURRENCY_SMALL -> CurrencyWidget(
                    isWide = false,
                    isEditMode = isEditMode,
                    chosen = widgetExtras.currencies,
                    onOpen = { openCard(CardKind.CURRENCY) },
                    onLongClick = onEnterEditMode
                )
                WidgetType.CURRENCY_WIDE -> CurrencyWidget(
                    isWide = true,
                    isEditMode = isEditMode,
                    chosen = widgetExtras.currencies,
                    onOpen = { openCard(CardKind.CURRENCY) },
                    onLongClick = onEnterEditMode
                )
                WidgetType.QUICK_CONTACTS_WIDE -> QuickContactsWideWidget(
                    contacts = widgetExtras.quickContacts,
                    isEditMode = isEditMode,
                    onOpenEditor = widgetExtras.onOpenQuickContactsEditor,
                    onLongClick = onEnterEditMode
                )
                WidgetType.SYSTEM_MONITOR_SMALL -> {
                    val systemMonitorData by SystemMonitorHub.snapshot.collectAsStateWithLifecycle()
                    SystemMonitorWidget(
                        snapshot = systemMonitorData,
                        isWide = false,
                        isEditMode = isEditMode,
                        isLiveActive = isLiveActive,
                        onOpen = { openCard(CardKind.SYSTEM) },
                        onLongClick = onEnterEditMode
                    )
                }
                WidgetType.SYSTEM_MONITOR_WIDE -> {
                    val systemMonitorData by SystemMonitorHub.snapshot.collectAsStateWithLifecycle()
                    SystemMonitorWidget(
                        snapshot = systemMonitorData,
                        isWide = true,
                        isEditMode = isEditMode,
                        isLiveActive = isLiveActive,
                        onOpen = { openCard(CardKind.SYSTEM) },
                        onLongClick = onEnterEditMode
                    )
                }
            }
        } }
    } }
}

/** Napisy i ikony karty powiększonej palcem rosną razem z nią. */
@Composable
private fun WidgetScaled(content: @Composable () -> Unit) {
    val scale = LocalWidgetScale.current
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (scale == 1f) density else remember(scale, density) { Density(density.density * scale, density.fontScale) }, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeatherSmallWidget(
    weather: WeatherData?,
    isLoading: Boolean,
    cityFallback: String,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val info = weather?.let { WeatherHub.weatherInfo(it.weatherCode) }
    val cityName = weather?.cityName ?: cityFallback

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { onOpen() }
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            MarqueeText(
                text = cityName,
                color = LiquidColors.weatherInk(alpha = 0.85f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isEditMode) { onRefresh() }
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.REFRESH,
                        size = 12.dp,
                        tint = LiquidColors.weatherInk(alpha = 0.72f)
                    )
                }
                LiquidWeatherVectorIcon(
                    weatherCode = weather?.weatherCode,
                    size = 24.dp, tint = LiquidColors.WeatherInk,
                    animated = isLiveActive
                )
            }
        }

        Text(
            text = if (weather != null) Degrees.text(weather.tempC) else "--°",
            style = TextStyle(
                color = LiquidColors.WeatherInk,
                fontSize = 42.sp,
                fontWeight = FontWeight.ExtraLight,
                shadow = GlassStyle.labelShadow
            )
        )

        Column {
            MarqueeText(
                text = info?.second ?: if (isLoading) str(R.string.loading) else str(R.string.open_weather),
                color = LiquidColors.weatherInk(alpha = 0.82f),
                fontSize = 11.sp
            )
            if (weather != null) {
                Text(
                    text = "↑${Degrees.text(weather.maxC)}  ↓${Degrees.text(weather.minC)}",
                    color = LiquidColors.weatherInk(alpha = 0.65f),
                    fontSize = 11.sp
                )
                val rain = weather.daily.firstOrNull()?.rainChance ?: 0
                if (rain >= RAIN_WORTH_SAYING) Text(
                    text = str(R.string.rain_chance, rain),
                    color = LiquidColors.weatherInk(alpha = 0.90f),
                    fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeatherWideWidget(
    weather: WeatherData?,
    isLoading: Boolean,
    cityFallback: String,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val info = weather?.let { WeatherHub.weatherInfo(it.weatherCode) }
    val cityName = weather?.cityName ?: cityFallback

    BoxWithConstraints { // Na niskiej karcie procenty ucięłyby się na dole.
    val isLow = maxHeight < with(LocalDensity.current) { 88.sp.toDp() } + 40.dp
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { onOpen() }
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (weather != null) Degrees.text(weather.tempC) else "--°",
                    style = TextStyle(
                        color = LiquidColors.WeatherInk,
                        fontSize = if (isLow) 30.sp else 38.sp,
                        fontWeight = FontWeight.ExtraLight,
                        shadow = GlassStyle.labelShadow
                    )
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    MarqueeText(
                        text = cityName,
                        color = LiquidColors.WeatherInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    MarqueeText(
                        text = info?.second ?: if (isLoading) str(R.string.loading) else str(R.string.open_weather_app),
                        color = LiquidColors.weatherInk(alpha = 0.78f),
                        fontSize = 11.sp
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isEditMode) { onRefresh() }
                    ) {
                        LiquidIcon(
                            kind = LiquidIconKind.REFRESH,
                            size = 13.dp,
                            tint = LiquidColors.weatherInk(alpha = 0.74f)
                        )
                    }
                    LiquidWeatherVectorIcon(weatherCode = weather?.weatherCode, size = 28.dp, tint = LiquidColors.WeatherInk, animated = isLiveActive)
                }
                if (weather != null) {
                    Text(
                        text = "${Degrees.wind(weather.windKmh)} • ${weather.humidity}%",
                        color = LiquidColors.weatherInk(alpha = 0.68f),
                        fontSize = 10.sp
                    )
                }
            }
        }

        if (weather != null && weather.hourly.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    // Na szkle osobna płytka pod godzinami wyglądała jak przypadkowy prostokąt.
                    .then(
                        if (ActiveTheme.isFlat) Modifier.clip(RoundedCornerShape(14.dp)).background(LiquidColors.weatherInk(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = if (isLow) 2.dp else 6.dp)
                        else Modifier.padding(horizontal = 4.dp)
                    )
            ) {
                val slots = weather.hourly.take(4)
                val rainy = !isLow && slots.any { it.rainChance >= RAIN_WORTH_SAYING }
                slots.forEach { slot ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = slot.hourLabel,
                            color = LiquidColors.weatherInk(alpha = 0.68f),
                            fontSize = 10.sp
                        )
                        LiquidWeatherVectorIcon(
                            weatherCode = slot.weatherCode,
                            size = 18.dp, tint = LiquidColors.WeatherInk,
                            animated = false,
                            modifier = Modifier.padding(vertical = if (isLow) 0.dp else 2.dp)
                        )
                        Text(
                            text = Degrees.text(slot.tempC),
                            color = LiquidColors.WeatherInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (rainy) RainPercent(slot.rainChance, 10.sp)
                    }
                }
            }
        }
    }
    }
}

/** Szansa opadów z małą kroplą. */
@Composable
internal fun RainPercent(chance: Int, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        val ink = LiquidColors.weatherInk(alpha = 0.86f)
        val drop = remember { Path() }
        Canvas(Modifier.size(with(LocalDensity.current) { (size * 0.62f).toDp() }, with(LocalDensity.current) { (size * 0.82f).toDp() })) {
            val w = this.size.width
            val h = this.size.height
            drop.rewind()
            drop.moveTo(w / 2f, 0f)
            drop.cubicTo(w * 0.62f, h * 0.24f, w, h * 0.42f, w, h * 0.66f)
            drop.cubicTo(w, h * 0.88f, w * 0.78f, h, w / 2f, h)
            drop.cubicTo(w * 0.22f, h, 0f, h * 0.88f, 0f, h * 0.66f)
            drop.cubicTo(0f, h * 0.42f, w * 0.38f, h * 0.24f, w / 2f, 0f)
            drop.close()
            drawPath(drop, ink)
        }
        Text("$chance%", color = ink, fontSize = size, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClockWideWidget(
    depthFront: DepthFront?,
    liveDataMap: Map<String, LiveTileData>,
    isEditMode: Boolean,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val plLocale = remember { AppText.locale }
    var nowTime by remember { mutableStateOf(LocalTime.now()) }
    var nowDate by remember { mutableStateOf(LocalDate.now()) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.whileOnTop {
            while (true) {
                nowTime = LocalTime.now()
                nowDate = LocalDate.now()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }

    val nextAlarm = remember(nowTime) {
        context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
            ?.takeIf { it.isBefore(ZonedDateTime.now().plusDays(1)) }
            ?.format(DateTimeFormatter.ofPattern(AppText.timePattern(), plLocale))
    }
    val timeText = remember(nowTime) {
        nowTime.format(DateTimeFormatter.ofPattern(AppText.timePattern(short = true), plLocale))
    }
    val dateText = remember(nowDate) {
        nowDate.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMMM"), plLocale))
            .replaceFirstChar { it.uppercase(plLocale) }
    }
    val totalNotifs = liveDataMap.values.sumOf { it.count }
    val hasSubject = depthFront?.motion?.photo?.front != null
    val isLight = ActiveTheme.isLight
    val dateInk = remember(depthFront, isLight) { if (isLight) Modifier.lightOnSubject(depthFront) else Modifier }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = null,
                // Zwykłe podświetlenie to ciemny prostokąt w środku karty.
                indication = null,
                enabled = !isEditMode,
                onClick = { WidgetAppLauncher.openClockApp(context) },
                onLongClick = onLongClick
            )
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = timeText,
                modifier = remember(depthFront, isLight) { (if (isLight) Modifier.lightOnSubject(depthFront, hides = true) else Modifier).behindSubject(depthFront) },
                style = TextStyle(
                    color = LiquidColors.Ink,
                    // Przed zegarem przechodzi postać z tapety, więc cyfry są większe i grubsze: część z nich będzie zasłonięta.
                    fontSize = if (hasSubject) 84.sp else 48.sp,
                    fontWeight = if (hasSubject) FontWeight.Normal else FontWeight.ExtraLight,
                    letterSpacing = if (hasSubject) (-3).sp else (-1.5).sp,
                    shadow = GlassStyle.labelShadow
                )
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = dateText,
                modifier = dateInk,
                color = LiquidColors.ink(alpha = 0.85f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Leży na postaci z tapety, która bywa jasna.
                style = LocalTextStyle.current.copy(shadow = GlassStyle.labelShadow.takeIf { hasSubject })
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LiquidColors.ink(alpha = 0.16f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (totalNotifs == 0) str(R.string.silent) else str(R.string.notif, totalNotifs),
                    color = LiquidColors.Ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (nextAlarm != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LiquidIcon(LiquidIconKind.BELL, size = 12.dp, tint = LiquidColors.ink(alpha = 0.70f))
                    Text(
                        text = nextAlarm,
                        color = LiquidColors.ink(alpha = 0.70f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

internal data class PhoneBattery(val level: Int, val isCharging: Boolean, val fullInMin: Int? = null) {
    val isLow: Boolean get() = level <= 20 && !isCharging

    /** Krótko, co się dzieje z baterią. Null, gdy nic wartego napisania. */
    val note: String? get() = batteryNote(level, isCharging, fullInMin)
}

internal fun batteryNote(level: Int, isCharging: Boolean, fullInMin: Int?): String? = when {
    isCharging && level >= 100 -> str(R.string.battery_full)
    isCharging && fullInMin != null -> str(R.string.battery_full_in, ScreenTimeHub.formatDuration(fullInMin))
    isCharging -> str(R.string.charging)
    level <= 20 -> str(R.string.battery_low)
    else -> null
}

@Composable
internal fun rememberPhoneBattery(): PhoneBattery {
    val context = LocalContext.current
    var battery by remember { mutableStateOf(PhoneBattery(100, false)) }

    DisposableEffect(context) {
        fun readBattery(intent: Intent?) {
            if (intent == null) return
            val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            battery = PhoneBattery(
                if (rawLevel >= 0 && scale > 0) (rawLevel * 100) / scale else battery.level,
                charging,
                if (charging) BluetoothBatteryHub.fullIn(context) else null
            )
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                readBattery(intent)
            }
        }
        val sticky = ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        readBattery(sticky)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return battery
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BatterySmallWidget(
    onOpen: () -> Unit,
    isEditMode: Boolean,
    onLongClick: () -> Unit
) {
    val battery = rememberPhoneBattery()
    val (level, isCharging) = battery

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { onOpen() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(1f)
                .padding(4.dp)
        ) {
            val animatedSweep by animateFloatAsState(
                targetValue = 360f * (level / 100f),
                animationSpec = tween(durationMillis = 550),
                label = "batterySweep"
            )
            // Bez pulsowania: ciągła animacja odświeżała cały pulpit w każdej klatce, dopóki telefon się ładował.
            val ringAlpha = if (isCharging) 1f else 0.88f

            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 6.dp.toPx()
                drawRingTrack(strokePx, alpha = 0.18f)
                drawArc(
                    color = if (isCharging) LiquidColors.SuccessLight.copy(alpha = ringAlpha)
                    else if (battery.isLow) LiquidColors.Danger else LiquidColors.ink(alpha = ringAlpha),
                    startAngle = -90f,
                    sweepAngle = animatedSweep,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isCharging) {
                    LiquidIcon(LiquidIconKind.BOLT, size = 13.dp, tint = LiquidColors.Ink)
                }
                Text(
                    text = "$level%",
                    color = LiquidColors.Ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Light
                )
            }
        }

        Text(
            text = battery.note ?: str(R.string.battery),
            color = LiquidColors.ink(alpha = 0.72f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalendarSmallWidget(
    /** Najbliższe wydarzenie. Null, gdy nic nie ma albo kalendarz nie jest połączony. */
    next: CalendarEventItem?,
    isEditMode: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val plLocale = remember { AppText.locale }
    var today by remember { mutableStateOf(LocalDate.now()) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.whileOnTop {
            while (true) {
                today = LocalDate.now()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }

    val dayShort = remember(today) {
        today.format(DateTimeFormatter.ofPattern("EEEE", plLocale)).uppercase(plLocale)
    }
    val monthName = remember(today) {
        today.format(DateTimeFormatter.ofPattern("LLLL", plLocale))
            .replaceFirstChar { it.uppercase(plLocale) }
    }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { onOpen() }
    ) {
        Text(
            text = dayShort,
            color = ActiveTheme.classic?.danger ?: LiquidColors.accentOr(LiquidColors.ink(alpha = 0.72f)),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = today.dayOfMonth.toString(),
            style = TextStyle(
                color = LiquidColors.Ink,
                fontSize = 44.sp,
                fontWeight = FontWeight.ExtraLight,
                shadow = GlassStyle.labelShadow
            )
        )

        Column {
            Text(
                text = monthName,
                color = LiquidColors.ink(alpha = 0.82f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1
            )
            if (next != null) MarqueeText(
                text = "${next.timeLabel} • ${next.title}",
                color = LiquidColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotificationsWideWidget(
    liveDataMap: Map<String, LiveTileData>,
    appOf: (String) -> AppInfo?,
    settings: LauncherSettings,
    hasNotificationAccess: Boolean,
    isEditMode: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val entries = remember(liveDataMap) { liveDataMap.entries.filter { it.value.text.isNotBlank() || it.value.title.isNotBlank() } }
    val totalCount = liveDataMap.values.sumOf { it.count }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = str(R.string.notifications_2),
                style = WidgetTitleStyle
            )
            if (totalCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.22f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = totalCount.toString(),
                        color = LiquidColors.Ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (!hasNotificationAccess) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .cardClick(!isEditMode, onLongClick) { onOpenNotificationSettings() }
            ) {
                Text(
                    text = str(R.string.tap_to_allow_notification_access),
                    color = LiquidColors.ink(alpha = 0.88f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else if (entries.isEmpty()) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .cardClick(!isEditMode, onLongClick) { WidgetAppLauncher.expandNotificationShade(context) }
            ) {
                Text(
                    text = str(R.string.no_new_notifications),
                    color = LiquidColors.ink(alpha = 0.62f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Light
                )
            }
        } else {
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 6.dp)
            ) {
                val row = with(LocalDensity.current) { 34.sp.toDp() } + 12.dp
                val fits = ((maxHeight + NOTIF_GAP) / (row + NOTIF_GAP)).toInt().coerceAtLeast(1)
                // Lista stoi w miejscu, ale usunięty wiersz pozwala reszcie dosunąć się płynnie.
                LazyColumn(userScrollEnabled = false, verticalArrangement = Arrangement.spacedBy(NOTIF_GAP), modifier = Modifier.fillMaxSize()) {
                    items(entries.take(fits), key = { it.key }) { (pkg, data) ->
                        NotificationRow(
                            data = data,
                            app = appOf(pkg),
                            settings = settings,
                            isEditMode = isEditMode,
                            onOpen = { onLaunchApp(pkg) },
                            onClear = { NivertNotificationListener.clear(pkg) },
                            onLongClick = onLongClick,
                            modifier = Modifier.height(row).animateItem(fadeInSpec = tween(200), placementSpec = tween(280), fadeOutSpec = tween(120))
                        )
                    }
                }
            }
        }
    }
}

private val NOTIF_GAP = 6.dp
private const val NOTIF_LEAVE_MS = 220

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotificationRow(
    data: LiveTileData,
    app: AppInfo?,
    settings: LauncherSettings,
    isEditMode: Boolean,
    onOpen: () -> Unit,
    onClear: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier
) {
    val haptics = rememberLiquidHaptics()
    val scope = rememberCoroutineScope()
    val away = remember { Animatable(0f) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer {
                translationX = size.width * away.value
                alpha = 1f - away.value
            }
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .combinedClickable(enabled = !isEditMode, onClick = onOpen, onLongClick = onLongClick)
            .padding(start = 9.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(26.dp)) {
            if (app != null) LiquidIconSquircle(app, app.label, 26.dp, settings, showBadge = false, lightweight = true)
            else LiquidIcon(LiquidIconKind.BELL, size = 17.dp, tint = LiquidColors.ink(alpha = 0.80f))
        }
        Column(modifier = Modifier.weight(1f).padding(start = 9.dp, end = 6.dp)) {
            if (data.title.isNotBlank()) MarqueeText(text = data.title, color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (data.text.isNotBlank()) MarqueeText(text = data.text, color = LiquidColors.ink(alpha = 0.78f), fontSize = 11.sp)
        }
        if (data.count > 1) Text("+${data.count - 1}", color = LiquidColors.ink(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (data.canClear) {
            val spoken = str(R.string.clear_notification, data.title.ifBlank { data.text })
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !isEditMode && !away.isRunning) {
                        haptics.tick()
                        scope.launch {
                            away.animateTo(1f, tween(NOTIF_LEAVE_MS, easing = FastOutLinearInEasing))
                            onClear()
                        }
                    }
                    .semantics { contentDescription = spoken }
            ) { LiquidIcon(LiquidIconKind.CLOSE, size = 13.dp, tint = LiquidColors.ink(alpha = 0.72f), strokeWidthDp = 2.dp) }
        } else Spacer(Modifier.width(10.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClockAnalogSmallWidget(
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onLongClick: () -> Unit
) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    var todayDay by remember { mutableStateOf(LocalDate.now().dayOfMonth.toString()) }
    val glassPalette = LocalGlassPalette.current
    val context = LocalContext.current

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(isLiveActive, owner) {
        now = LocalTime.now()
        todayDay = LocalDate.now().dayOfMonth.toString()
        if (isLiveActive) owner.whileOnTop {
            while (true) {
                now = LocalTime.now()
                todayDay = LocalDate.now().dayOfMonth.toString()
                // Bez sekundnika: karta rysuje się raz na minutę, a nie co sekundę.
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }

    val accentColor = remember(glassPalette) {
        glassPalette.tonal?.primary ?: glassPalette.classic?.accent
            ?: if (glassPalette.lightGlass != null) LightGlassTokens.Accent else lerp(Color(0xFF7FD9FF), glassPalette.primaryTint, 0.35f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { WidgetAppLauncher.openClockApp(context) },
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
            val radius = minOf(size.width, size.height) * 0.48f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Frosted dial surface & outer ring
            drawCircle(
                color = LiquidColors.ink(alpha = 0.06f),
                radius = radius,
                center = center
            )
            drawCircle(
                color = LiquidColors.ink(alpha = 0.24f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )

            // 12 hour markers
            for (i in 0 until 12) {
                val angleRad = (i * 30.0 - 90.0) * PI / 180.0
                val isQuarter = (i % 3) == 0
                val innerR = radius * if (isQuarter) 0.76f else 0.84f
                val outerR = radius * 0.92f
                val start = Offset(
                    center.x + (cos(angleRad) * innerR).toFloat(),
                    center.y + (sin(angleRad) * innerR).toFloat()
                )
                val end = Offset(
                    center.x + (cos(angleRad) * outerR).toFloat(),
                    center.y + (sin(angleRad) * outerR).toFloat()
                )
                drawLine(
                    color = LiquidColors.ink(alpha = if (isQuarter) 0.90f else 0.42f),
                    start = start,
                    end = end,
                    strokeWidth = (if (isQuarter) 2.2.dp else 1.2.dp).toPx(),
                    cap = StrokeCap.Round
                )
            }

            val min = now.minute.toFloat()
            val hr = (now.hour % 12).toFloat() + min / 60f

            // Hour hand
            val hrRad = (hr * 30.0 - 90.0) * PI / 180.0
            drawLine(
                color = LiquidColors.Ink,
                start = center,
                end = Offset(
                    center.x + (cos(hrRad) * radius * 0.50f).toFloat(),
                    center.y + (sin(hrRad) * radius * 0.50f).toFloat()
                ),
                strokeWidth = 3.6.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Minute hand
            val minRad = (min * 6.0 - 90.0) * PI / 180.0
            drawLine(
                color = accentColor,
                start = center,
                end = Offset(
                    center.x + (cos(minRad) * radius * 0.72f).toFloat(),
                    center.y + (sin(minRad) * radius * 0.72f).toFloat()
                ),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Center pivot cap
            drawCircle(color = accentColor, radius = 3.6.dp.toPx(), center = center)
            drawCircle(color = Color(0xFF101520), radius = 1.5.dp.toPx(), center = center)
        }

        // Dzień miesiąca
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                // Między środkiem a kreską szóstej, niezależnie od proporcji karty.
                .layout { measurable, box ->
                    val badge = measurable.measure(box.copy(minWidth = 0, minHeight = 0))
                    val radius = minOf(box.maxWidth, box.maxHeight) * 0.48f
                    layout(box.maxWidth, box.maxHeight) {
                        badge.place((box.maxWidth - badge.width) / 2, (box.maxHeight / 2f + radius * 0.52f - badge.height / 2f).toInt())
                    }
                }
                .clip(RoundedCornerShape(6.dp))
                .background(LiquidColors.ink(alpha = 0.16f))
                .border(0.6.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(6.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                text = todayDay,
                color = LiquidColors.Ink,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoFrameWidget(
    photoFiles: List<String>,
    /** Zdjęcia z folderu: bez licznika i dodawania. */
    folder: Boolean,
    autoRotate: Boolean,
    every: Long,
    change: PhotoChange,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onPickPhotos: () -> Unit,
    onOpenPhoto: (String) -> Unit,
    onLongClick: () -> Unit,
    turn: PhotoTurn
) {
    val context = LocalContext.current
    var currentIndex by remember(photoFiles) { mutableIntStateOf(turn.indexIn(photoFiles)) }
    val safeIndex = if (photoFiles.isNotEmpty()) currentIndex.coerceIn(0, photoFiles.lastIndex) else 0
    val activeFile = photoFiles.getOrNull(safeIndex)
    var touched by remember { mutableStateOf<Offset?>(null) }
    fun next() {
        currentIndex = (currentIndex + 1) % photoFiles.size
        turn.changed(photoFiles[currentIndex], SystemClock.elapsedRealtime())
    }

    // Czas od ostatniej zmiany liczy się także pod innymi aplikacjami. Gdy minął, zdjęcie zmienia się chwilę po
    // powrocie na pulpit, a nie dopiero po całym odstępie patrzenia na ekran.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(photoFiles, autoRotate, every, isLiveActive, owner, currentIndex, turn.isOpen) {
        if (autoRotate && !turn.isOpen && photoFiles.size > 1 && isLiveActive) owner.whileOnTop {
            delay(turn.untilNext(SystemClock.elapsedRealtime(), every))
            touched = null
            next()
        }
    }

    // Na całym ekranie przewinięto dalej, więc ramka też ma to zdjęcie.
    LaunchedEffect(turn.asked, photoFiles) {
        val at = photoFiles.indexOf(turn.asked)
        turn.asked = null
        if (at >= 0) currentIndex = at
    }

    // Poprzednie zdjęcie zostaje, aż wczyta się nowe: bez pustej ramki między nimi.
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    var misses by remember(photoFiles) { mutableIntStateOf(0) }
    LaunchedEffect(activeFile) {
        val loaded = activeFile?.let { PhotoWidgetHub.loadPhoto(context, it) }
        if (loaded != null || activeFile == null) shown = loaded
        // Pliku już nie ma albo nie jest zdjęciem: od razu następny, ale nie w kółko.
        if (loaded != null) misses = 0
        else if (activeFile != null && photoFiles.size > 1 && misses < MOST_MISSES) { misses++; next(); return@LaunchedEffect }
        if (photoFiles.size > 1) PhotoWidgetHub.loadPhoto(context, photoFiles[(safeIndex + 1) % photoFiles.size])
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Tylko podgląda dotyk: stąd ruszy kropla z następnym zdjęciem.
            .pointerInput(Unit) { awaitEachGesture { touched = awaitFirstDown(requireUnconsumed = false).position } }
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (photoFiles.isEmpty()) {
                                onPickPhotos()
                            } else if (photoFiles.size > 1) {
                                next()
                            } else {
                                onOpenPhoto(photoFiles.first())
                            }
                        },
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        if (shown != null) {
            PhotoDrop(
                photo = shown!!,
                description = str(R.string.photo_in_the_widget),
                from = { touched.also { touched = null } },
                modifier = Modifier.fillMaxSize(),
                change = change
            )
            // Subtle bottom vignette for glass controls legibility
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f))
                        )
                    )
            )
            if (!isEditMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                ) {
                    if (photoFiles.size > 1 && !folder) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.46f))
                                .border(0.7.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(50))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${safeIndex + 1}/${photoFiles.size}",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (!folder) PhotoButton(LiquidIconKind.PLUS, str(R.string.choose_photos), onPickPhotos)
                    PhotoButton(LiquidIconKind.RESIZE, str(R.string.photo_full_screen)) { activeFile?.let(onOpenPhoto) }
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .border(0.9.dp, LiquidColors.inkLine(alpha = 0.40f), CircleShape)
                ) {
                    LiquidIcon(LiquidIconKind.PLUS, size = 18.dp, tint = LiquidColors.Ink)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = str(R.string.photo_frame),
                    color = LiquidColors.Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = str(R.string.tap_to_choose_photos),
                    color = LiquidColors.ink(alpha = 0.66f),
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun PhotoButton(icon: LiquidIconKind, spoken: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.48f))
            .border(0.8.dp, Color.White.copy(alpha = 0.48f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = spoken }
    ) { LiquidIcon(icon, size = 14.dp, tint = Color.White) }
}

private const val MOST_MISSES = 5

/** Zdjęcia zajmują całą kartę. */
private val NoPadding = PaddingValues(0.dp)
