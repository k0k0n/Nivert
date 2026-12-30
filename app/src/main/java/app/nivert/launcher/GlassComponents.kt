package app.nivert.launcher

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.util.Log
import android.app.WallpaperColors
import android.os.Build
import android.app.WallpaperManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun hueToAccentColor(
    hueDeg: Float,
    saturation: Float = 0.68f,
    lightness: Float = 0.74f
): Color = Color.hsl(
    hue = ((hueDeg % 360f) + 360f) % 360f,
    saturation = saturation.coerceIn(0f, 1f),
    lightness = lightness.coerceIn(0f, 1f)
)

internal fun rgbToHsl(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) * 0.5f
    if (max == min) {
        return floatArrayOf(0f, 0f, l)
    }
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val hRaw = when (max) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    }
    return floatArrayOf(((hRaw * 60f) % 360f + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun normalizeWallpaperIconTint(primary: Color, secondary: Color): Color {
    val hsl1 = rgbToHsl(primary)
    val hsl2 = rgbToHsl(secondary)
    val useSecondary = (hsl1[1] < 0.16f || hsl1[2] < 0.14f) && (hsl2[1] > hsl1[1] + 0.08f)
    val chosen = if (useSecondary) hsl2 else hsl1
    val h = chosen[0]
    val s = chosen[1]
    return if (s < 0.14f) {
        // Dark or monochrome wallpaper -> luminous titanium silver-blue so icons stay razor-sharp
        val cleanHue = if (s > 0.05f) h else 212f
        hueToAccentColor(cleanHue, saturation = 0.24f, lightness = 0.84f)
    } else {
        hueToAccentColor(h, saturation = (s * 1.15f).coerceIn(0.45f, 0.76f), lightness = 0.78f)
    }
}

fun tintedColorFilter(tintColor: Color, strength: Float): ColorFilter {
    val s = strength.coerceIn(0.35f, 1.0f)
    val lr = 0.299f
    val lg = 0.587f
    val lb = 0.114f
    val gain = 1.08f + 0.18f * s
    val mr = tintColor.red * gain
    val mg = tintColor.green * gain
    val mb = tintColor.blue * gain
    val keepOrig = (1f - s) * 0.45f
    val monoWeight = 1f - keepOrig
    val lift = 26f * s
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                keepOrig + lr * mr * monoWeight, lg * mr * monoWeight, lb * mr * monoWeight, 0f, tintColor.red * lift,
                lr * mg * monoWeight, keepOrig + lg * mg * monoWeight, lb * mg * monoWeight, 0f, tintColor.green * lift,
                lr * mb * monoWeight, lg * mb * monoWeight, keepOrig + lb * mb * monoWeight, 0f, tintColor.blue * lift,
                0f, 0f, 0f, 0.98f, 0f
            )
        )
    )
}

data class WallpaperGlassPalette(
    val primaryTint: Color = Color(0xFF7CB8FF),
    val secondaryTint: Color = Color(0xFFFFC8E0),
    val isLightWallpaper: Boolean = false,
    val adaptiveEnabled: Boolean = true,
    /** Kolory motywu „Paleta”; null = inny motyw. */
    val tonal: PaletteTokens? = null,
    /** Kolory motywu „Klasyczny”. */
    val classic: ClassicTokens? = null,
    /** Jasna wersja Szkła; null = ciemna. */
    val lightGlass: LightGlassTokens? = null
) {
    private val isFlat: Boolean get() = tonal != null || classic != null

    fun effectiveIconTintColor(settings: LauncherSettings): Color {
        if (tonal != null && settings.hasThemedIcons) return tonal.iconGlyph
        return if (settings.tintFollowWallpaper) {
            normalizeWallpaperIconTint(primaryTint, secondaryTint)
        } else {
            hueToAccentColor(settings.tintHue, saturation = 0.72f, lightness = 0.78f)
        }
    }

    /** [copy]: pod kartą leży kopia zdjęcia z gotowymi kolorami (SoftBlur.tone), więc szkło może być prawie czyste. */
    fun widgetBackdropColor(settings: LauncherSettings, copy: Boolean = false): Color {
        if (classic != null) return classic.card
        if (tonal != null) return tonal.desktopCard
        if (lightGlass != null) return LightGlassTokens.of(settings, isLightWallpaper, primaryTint).card.let {
            if (copy) it.copy(alpha = GlassTone.film(settings)) else it
        }
        val baseDark = Color(0xFF0A0E16)
        val tintedBase = when {
            settings.iconStyle == IconStyle.TINTED -> {
                val accent = effectiveIconTintColor(settings)
                lerp(baseDark, accent, 0.16f + 0.10f * settings.tintStrength)
            }
            adaptiveEnabled -> lerp(baseDark, primaryTint, 0.16f)
            else -> Color.Black
        }
        if (copy) return tintedBase.copy(alpha = GlassTone.film(settings))
        // Na jasnej tapecie szkło jest trochę ciemniejsze, ale dalej przezroczyste: resztę robi cień pod napisami (InkShade).
        val alpha = if (isLightWallpaper) {
            maxOf(settings.glassDarkness + 0.18f, 0.34f).coerceAtMost(0.72f)
        } else {
            settings.glassDarkness.coerceIn(0.06f, 0.68f)
        }
        return tintedBase.copy(alpha = alpha)
    }

    fun overlaySurfaceColor(settings: LauncherSettings, densityBoost: Float = 0f): Color {
        if (classic != null) return classic.elevated
        if (tonal != null) return tonal.card
        if (lightGlass != null) return LightGlassTokens.window(settings, isLightWallpaper, primaryTint, densityBoost).readableWithoutBlur()
        // Ciemny odcień samej tapety. Stały granat z białą mgłą dawał na każdej tapecie ten sam szary.
        val hsl = rgbToHsl(primaryTint)
        val tintedBase = if (adaptiveEnabled) Color.hsl(hsl[0], (hsl[1] * 0.8f).coerceAtMost(0.50f), 0.10f) else Color(0xFF101217)
        val alpha = (0.27f + settings.glassDarkness * 0.42f + densityBoost + if (isLightWallpaper) 0.12f else 0f).coerceIn(0.26f, 0.74f)
        return tintedBase.copy(alpha = alpha).readableWithoutBlur()
    }

    fun overlayScrimColor(): Color {
        // Bez rozmycia tło pod oknem trzeba przyciemnić mocniej.
        if (classic != null) return Color.Black.copy(alpha = if (classic.blurBehind) 0.38f else 0.52f)
        if (tonal?.isLight == true) return Color.Black.copy(alpha = 0.46f)
        if (tonal != null) return lerp(Color.Black, tonal.surface, 0.5f).copy(alpha = 0.50f)
        if (lightGlass?.hasLightScrim == true) return LightGlassTokens.Scrim.copy(alpha = 0.24f)
        val base = if (adaptiveEnabled) lerp(Color.Black, primaryTint, 0.08f) else Color.Black
        return base.copy(alpha = if (isLightWallpaper) 0.30f else 0.20f)
    }

    fun glassFillBrush(settings: LauncherSettings): Brush {
        if (isFlat || settings.isClearGlass) return SolidColor(Color.Transparent)
        if (lightGlass != null) {
            val glow = settings.glassFrost.coerceIn(0.06f, 0.45f)
            return Brush.linearGradient(
                listOf(
                    lerp(Color.White, primaryTint, 0.12f).copy(alpha = 0.03f + glow * 0.60f),
                    Color.White.copy(alpha = 0.02f),
                    lerp(Color.White, secondaryTint, 0.10f).copy(alpha = 0.01f + glow * 0.30f)
                )
            )
        }
        // Na jasnej tapecie białe zamglenie zlewa się z tłem i zjada kontrast tekstu — przygaszamy je.
        val lightDim = if (isLightWallpaper) 0.55f else 1f
        val frost = settings.glassFrost.coerceIn(0.06f, 0.45f)
        val top = frost * lightDim
        val mid = (frost * 0.32f).coerceIn(0.02f, 0.22f) * lightDim
        val bot = (frost * 0.65f).coerceIn(0.04f, 0.32f) * lightDim
        val topColor = when {
            settings.iconStyle == IconStyle.TINTED ->
                lerp(Color.White, effectiveIconTintColor(settings), 0.24f * settings.tintStrength)
            adaptiveEnabled -> lerp(Color.White, primaryTint, 0.12f)
            else -> Color.White
        }
        val botColor = when {
            settings.iconStyle == IconStyle.TINTED ->
                lerp(Color.White, effectiveIconTintColor(settings), 0.18f * settings.tintStrength)
            adaptiveEnabled -> lerp(Color.White, secondaryTint, 0.10f)
            else -> Color.White
        }
        return Brush.linearGradient(
            colors = listOf(
                topColor.copy(alpha = top),
                Color.White.copy(alpha = mid),
                botColor.copy(alpha = bot)
            )
        )
    }

    /** Obwódka karty. Czyste szkło ma tylko załamany brzeg, więc obwódka zostaje na czas podniesienia. */
    fun cardRimBrush(card: LauncherSettings, isHighlighted: Boolean = false): Brush =
        if (card.isClearGlass && !isHighlighted) SolidColor(Color.Transparent)
        else prismaticRimBrush(card.prismGlassEnabled, isHighlighted)

    fun prismaticRimBrush(
        prismEnabled: Boolean,
        isHighlighted: Boolean = false
    ): Brush {
        if (classic != null) return SolidColor(if (isHighlighted) classic.accent else Color.Transparent)
        if (tonal != null) return SolidColor(if (isHighlighted) tonal.primary else Color.Transparent)
        if (lightGlass != null) {
            return when {
                !isLightWallpaper ->
                    if (isHighlighted) GlassStyle.highlightRimBrush else GlassStyle.brightRimBrush
                isHighlighted -> SolidColor(LightGlassTokens.Accent)
                else -> GlassStyle.lightRimBrush
            }
        }
        if (isHighlighted) return GlassStyle.highlightRimBrush
        if (!prismEnabled) return GlassStyle.rimBrush

        val coolEdge = if (adaptiveEnabled) {
            lerp(Color(0xFFA8E6FF), primaryTint, 0.30f)
        } else {
            Color(0xFFA8E6FF)
        }
        val warmEdge = if (adaptiveEnabled) {
            lerp(Color(0xFFFFD4EA), secondaryTint, 0.28f)
        } else {
            Color(0xFFFFD4EA)
        }
        return Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.84f),
                0.22f to coolEdge.copy(alpha = 0.56f),
                0.50f to Color.White.copy(alpha = 0.14f),
                0.78f to warmEdge.copy(alpha = 0.46f),
                1.00f to Color.White.copy(alpha = 0.64f)
            )
        )
    }
}

val LocalGlassPalette = staticCompositionLocalOf { WallpaperGlassPalette() }

/** Postęp przeciągania otwartej nakładki w dół (0..0.75); ekran główny zmniejsza o tyle blur pod nią. */

/**
 * Pędzel wypełnienia szkła zależy nie tylko od `glassFrost`, ale też od stylu i barwy ikon.
 * Jeden helper z kompletnym zestawem kluczy zamiast kopii `remember(...)` w każdym dialogu.
 */
@Composable
fun rememberGlassFillBrush(settings: LauncherSettings, palette: WallpaperGlassPalette): Brush =
    remember(
        settings.glassFrost,
        settings.iconStyle,
        settings.tintHue,
        settings.tintStrength,
        settings.tintFollowWallpaper,
        palette
    ) { palette.glassFillBrush(settings) }

@Composable
fun rememberWidgetBackdropColor(
    settings: LauncherSettings,
    palette: WallpaperGlassPalette,
    /** false = pod tym elementem nie rysujemy kopii tapety, np. kosz i pasek aktualizacji. */
    onCopy: Boolean = true
): Color {
    val copy = onCopy && LocalWallpaperRims.current?.clear == true
    return remember(
        copy,
        settings.glassDarkness,
        settings.iconStyle,
        settings.tintHue,
        settings.tintStrength,
        settings.tintFollowWallpaper,
        palette
    ) { palette.widgetBackdropColor(settings, copy) }
}

/**
 * Czysty, wektorowy połysk górnej i dolnej krawędzi szkła Płynne szkło (bez 1-pikselowego szumu,
 * dzięki czemu powierzchnia szkła nigdy nie wpada w efekt mory ani pulsowania podczas ruchu 3D).
 */
fun Modifier.liquidFrostGlassSurface(
    glassFrost: Float
): Modifier = if (ActiveTheme.isFlat || glassFrost == 0f) this else this.drawWithCache {
    val frost = glassFrost.coerceIn(0.06f, 0.45f)
    val innerTopHighlight = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Color.White.copy(alpha = (0.14f + frost * 0.24f).coerceAtMost(0.28f)),
            0.10f to Color.White.copy(alpha = (0.04f + frost * 0.08f).coerceAtMost(0.10f)),
            0.28f to Color.Transparent
        )
    )
    val innerBottomRim = Brush.verticalGradient(
        colorStops = arrayOf(
            0.78f to Color.Transparent,
            1.00f to Color.White.copy(alpha = (0.04f + frost * 0.09f).coerceAtMost(0.11f))
        )
    )
    onDrawBehind {
        drawRect(brush = innerTopHighlight)
        drawRect(brush = innerBottomRim)
    }
}

/**
 * Gruba, świetlista krawędź szyby w jasnym Szkle: światło zbiera się przy brzegu i miękko gaśnie do środka.
 * Musi stać za `clip(shape)`, który odcina zewnętrzną połowę obrysów. W innych motywach nic nie rysuje.
 * Poświata jest rysowana raz, do małej bitmapy, bo karta odświeża się przy każdym ruchu efektu 3D.
 */
fun Modifier.lightGlassEdge(shape: Shape, card: LauncherSettings? = null): Modifier =
    if (ActiveTheme.lightGlass == null || card?.isClearGlass == true) this else glassEdge(shape, light = true)

/** Ta sama krawędź dla okien w obu wersjach Szkła. W ciemnej światło jest słabsze i zbiera się w dwóch rogach. */
internal fun Modifier.glassEdge(shape: Shape, light: Boolean): Modifier = this.drawWithCache {
    if (size.minDimension < 1f) return@drawWithCache onDrawBehind { }
    val outline = shape.createOutline(size, layoutDirection, this)
    val reach = minOf(11.dp.toPx(), size.minDimension * 0.16f)
    val glint = if (light) Brush.linearGradient(
        0.00f to Color.White.copy(alpha = 0.050f),
        0.45f to Color.White.copy(alpha = 0.018f),
        0.70f to Color.White.copy(alpha = 0.014f),
        1.00f to Color.White.copy(alpha = 0.040f)
    ) else Brush.linearGradient(
        0.00f to Color.White.copy(alpha = 0.018f),
        0.35f to Color.White.copy(alpha = 0.005f),
        0.70f to Color.White.copy(alpha = 0.004f),
        1.00f to Color.White.copy(alpha = 0.014f)
    )
    val glow = ImageBitmap(
        (size.width * EDGE_SCALE).roundToInt().coerceAtLeast(1),
        (size.height * EDGE_SCALE).roundToInt().coerceAtLeast(1)
    )
    val canvas = androidx.compose.ui.graphics.Canvas(glow)
    canvas.scale(glow.width / size.width, glow.height / size.height)
    CanvasDrawScope().draw(this, layoutDirection, canvas, size) {
        repeat(EDGE_STEPS) { step ->
            drawOutline(outline, brush = glint, style = Stroke(width = 2f * reach * (step + 1) / EDGE_STEPS))
        }
    }
    val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
    onDrawBehind { drawImage(glow, dstSize = target) }
}

private const val EDGE_STEPS = 14
private const val EDGE_SCALE = 0.4f

/** Bit „policzone z obrazu”. Android wpisuje go do [WallpaperColors.getColorHints], ale samej stałej nie udostępnia. */
private const val HINT_FROM_BITMAP = 1 shl 2

internal fun wallpaperColorsToPalette(
    colors: WallpaperColors?,
    adaptiveEnabled: Boolean
): WallpaperGlassPalette {
    if (colors == null) {
        return WallpaperGlassPalette(adaptiveEnabled = adaptiveEnabled)
    }
    val pInt = colors.primaryColor.toArgb()
    val sInt = colors.secondaryColor?.toArgb() ?: colors.tertiaryColor?.toArgb() ?: pInt
    val primary = Color(pInt)
    val secondary = Color(sInt)

    val r = ((pInt shr 16) and 0xFF) / 255f
    val g = ((pInt shr 8) and 0xFF) / 255f
    val b = (pInt and 0xFF) / 255f
    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
    // Od Androida 12 system sam mierzy jasność całej tapety i jego zdanie rozstrzyga w obie strony. Główny kolor myli:
    // czarno-białe zdjęcie potrafi podać prawie biały, choć jest ciemne, i podpisy były czarne na czarnym.
    val hints = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) colors.colorHints else 0
    val systemMeasured = hints and (HINT_FROM_BITMAP or WallpaperColors.HINT_SUPPORTS_DARK_THEME) != 0
    val isLight = hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0 || !systemMeasured && luma > 0.66f

    return WallpaperGlassPalette(
        primaryTint = primary,
        secondaryTint = secondary,
        isLightWallpaper = isLight,
        adaptiveEnabled = adaptiveEnabled
    )
}

@Composable
fun rememberWallpaperGlassPalette(
    adaptiveEnabled: Boolean,
    readWallpaperColors: Boolean = adaptiveEnabled
): WallpaperGlassPalette {
    val context = LocalContext.current
    val shouldRead = adaptiveEnabled || readWallpaperColors
    var palette by remember(adaptiveEnabled, shouldRead) {
        mutableStateOf(WallpaperGlassPalette(adaptiveEnabled = adaptiveEnabled))
    }

    DisposableEffect(context, adaptiveEnabled, shouldRead) {
        if (!shouldRead) {
            palette = WallpaperGlassPalette(adaptiveEnabled = false)
            return@DisposableEffect onDispose {}
        }

        val wm = try {
            WallpaperManager.getInstance(context)
        } catch (_: Exception) {
            null
        }

        try {
            val initial = wm?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            palette = wallpaperColorsToPalette(initial, adaptiveEnabled = adaptiveEnabled)
        } catch (e: Exception) {
            Log.w("Nivert/Glass", "Nieoczekiwany błąd operacji", e)
        }

        val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if ((which and WallpaperManager.FLAG_SYSTEM) != 0) {
                palette = wallpaperColorsToPalette(colors, adaptiveEnabled = adaptiveEnabled)
            }
        }

        try {
            wm?.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.w("Nivert/Glass", "Nieoczekiwany błąd operacji", e)
        }

        onDispose {
            try {
                wm?.removeOnColorsChangedListener(listener)
            } catch (e: Exception) {
                Log.w("Nivert/Glass", "Nieoczekiwany błąd operacji", e)
            }
        }
    }

    // Powiadomienie o zmianie tapety potrafi nie dojść, gdy launcher jest w tle, więc po powrocie pytamy sami.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, context, adaptiveEnabled, shouldRead) {
        if (!shouldRead) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(AFTER_RETURN_MS)
            try {
                val colors = withContext(Dispatchers.IO) {
                    WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                }
                if (colors != null) palette = wallpaperColorsToPalette(colors, adaptiveEnabled = adaptiveEnabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Nivert/Glass", "Nie da się odczytać kolorów tapety", e)
            }
        }
    }

    return palette
}

object TodayDateHub {
    private val _currentDate = MutableStateFlow(LocalDate.now())
    val currentDate: StateFlow<LocalDate> = _currentDate.asStateFlow()

    fun refreshIfChanged() {
        val now = LocalDate.now()
        if (_currentDate.value != now) {
            _currentDate.value = now
        }
    }
}

/**
 * Haptyka Nivert na stałych systemu (szanuje ustawienie wibracji w Androidzie).
 * Na Androidzie 14+ używa dedykowanych efektów przełącznika i segmentu, starsze dostają
 * najbliższe odpowiedniki.
 */
class LiquidHaptics(private val view: View) {
    private fun perform(constant: Int) {
        view.performHapticFeedback(constant)
    }

    /** Lekkie stuknięcie: wejście w podstronę, akcja w wierszu. */
    fun tap() = perform(HapticFeedbackConstants.KEYBOARD_TAP)

    fun toggle(on: Boolean) = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    )

    /** Wybór opcji: segment, pozycja z listy. */
    fun segment() = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    )

    /** Drobny tik suwaka (co krok i na końcach zakresu). */
    fun tick() = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    )

    /** Zatwierdzenie (np. akcja z arkusza potwierdzenia, powrót gestem). */
    fun confirm() = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
    )
}

@Composable
fun rememberLiquidHaptics(): LiquidHaptics {
    val view = LocalView.current
    return remember(view) { LiquidHaptics(view) }
}

@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onDragStateChange: ((Boolean) -> Unit)? = null
) {
    val haptics = rememberLiquidHaptics()
    // Tik co 10% zakresu i na obu końcach.
    var lastTickBucket by remember { mutableIntStateOf(Int.MIN_VALUE) }
    val onValueChangeWithTicks: (Float) -> Unit = { v ->
        val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
        val bucket = (((v - valueRange.start) / span).coerceIn(0f, 1f) * 10f).roundToInt()
        if (lastTickBucket != Int.MIN_VALUE && bucket != lastTickBucket) haptics.tick()
        lastTickBucket = bucket
        onValueChange(v)
    }
    val currentOnValueChange by rememberUpdatedState(onValueChangeWithTicks)
    val currentOnDragStateChange by rememberUpdatedState(onDragStateChange)
    val currentRange by rememberUpdatedState(valueRange)
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }

    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .coerceIn(0f, 1f)
    if (!ActiveTheme.isFlat) {
        val fill = if (ActiveTheme.hasDarkInkGlass) {
            listOf(LightGlassTokens.Accent, LightGlassTokens.Accent)
        } else {
            listOf(Color(0xFFB5E8FF).copy(alpha = 0.72f), Color.White.copy(alpha = 0.94f))
        }
        val railColor = LiquidColors.ink(alpha = 0.14f)
        val railRim = LiquidColors.inkLine(alpha = 0.28f)
        GlassSliderBody(
            fraction = fraction,
            onFraction = { f ->
                currentOnValueChange(currentRange.start + f * (currentRange.endInclusive - currentRange.start))
            },
            modifier = modifier,
            onDragStateChange = onDragStateChange
        ) { track, thumbX ->
            val corner = CornerRadius(track.height / 2f)
            val line = 0.75.dp.toPx()
            drawRoundRect(railColor, track.topLeft, track.size, corner)
            drawRoundRect(
                railRim, track.topLeft + Offset(line / 2f, line / 2f), Size(track.width - line, track.height - line),
                corner, style = Stroke(line)
            )
            drawRoundRect(
                Brush.horizontalGradient(fill, endX = thumbX.coerceAtLeast(1f)),
                track.topLeft, Size(thumbX.coerceAtLeast(track.height), track.height), corner
            )
        }
        return
    }
    fun updateFromX(x: Float) {
        val f = (x / trackWidthPx).coerceIn(0f, 1f)
        val target = currentRange.start + f * (currentRange.endInclusive - currentRange.start)
        currentOnValueChange(target)
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .height(if (ActiveTheme.tonal != null) 44.dp else 34.dp)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset -> updateFromX(offset.x) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        currentOnDragStateChange?.invoke(true)
                        updateFromX(offset.x)
                    },
                    onDragEnd = {
                        isDragging = false
                        currentOnDragStateChange?.invoke(false)
                    },
                    onDragCancel = {
                        isDragging = false
                        currentOnDragStateChange?.invoke(false)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x)
                    }
                )
            }
    ) {
        val tonal = ActiveTheme.tonal
        if (tonal != null) {
            PaletteSliderTrack(colors = tonal, fraction = fraction, isDragging = isDragging)
            return@Box
        }
        val classic = ActiveTheme.classic
        if (classic != null) {
            ClassicSliderTrack(colors = classic, fraction = fraction)
            return@Box
        }
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val switchHaptics = rememberLiquidHaptics()
    val tonal = ActiveTheme.tonal
    if (tonal != null) {
        PaletteSwitch(
            colors = tonal,
            checked = checked,
            onToggle = {
                switchHaptics.toggle(!checked)
                onCheckedChange(!checked)
            },
            modifier = modifier
        )
        return
    }
    val classic = ActiveTheme.classic
    if (classic != null) {
        ClassicSwitch(
            colors = classic,
            checked = checked,
            onToggle = {
                switchHaptics.toggle(!checked)
                onCheckedChange(!checked)
            },
            modifier = modifier
        )
        return
    }
    // Zielone szkło: jeden przełącznik w całym launcherze.
    val onColor = if (ActiveTheme.hasDarkInkGlass) LightGlassTokens.SwitchOn else Color(0xFF34C759).copy(alpha = 0.86f)
    val offColor = LiquidColors.ink(alpha = if (ActiveTheme.hasDarkInkGlass) 0.24f else 0.16f)
    GlassSwitchBody(
        checked = checked,
        onToggle = {
            switchHaptics.toggle(!checked)
            onCheckedChange(!checked)
        },
        trackColor = { on -> if (on) onColor else offColor },
        trackRim = if (checked) GlassStyle.highlightRimBrush else GlassStyle.rimBrush,
        modifier = modifier
    )
}

/**
 * Wspólne kolory akcentów całego launchera (widżety, menu, edytory, ustawienia).
 * Wcześniej każdy plik miał własne odcienie (np. 7BE0FF / 8FD3FF, kilka czerwieni) — teraz jeden zestaw.
 */
object LiquidColors {
    private val isLight: Boolean get() = ActiveTheme.isLight
    private val fade: Float get() = ActiveTheme.fade

    /** Akcent motywu albo podany odcień, gdy motyw nie ma własnego. */
    fun accentOr(glassColor: Color): Color = ActiveTheme.accentOr(glassColor)

    /** Wypełnienia zaznaczeń, aktywne elementy. */
    val Accent: Color get() = accentOr(Color(0xFF7BE0FF))
    /** Obramowania zaznaczeń, akcentowe ikony. */
    val AccentLight: Color get() = accentOr(Color(0xFF9DE3FF))
    /** Tekst w kolorze akcentu na szkle. */
    val AccentText: Color get() = accentOr(Color(0xFFB3EAFF))
    val Success: Color get() = adapt(Color(0xFF4CE88A), LightSuccess)
    val SuccessLight: Color get() = adapt(Color(0xFF9BF6B0), LightSuccess)
    val Warning: Color get() = adapt(Color(0xFFFFB46E), LightWarning)
    val Danger: Color get() = ActiveTheme.tonal?.error ?: ActiveTheme.classic?.danger ?: adapt(Color(0xFFFF8A95), LightGlassTokens.Danger)
    val DangerStrong: Color get() = adapt(Color(0xFFFF6B7A), Color(0xFFD93025))
    val DangerLight: Color get() = adapt(Color(0xFFFFB2BA), Color(0xFFB3261E))
    val Lavender: Color get() = adapt(Color(0xFFC5B4FF), Color(0xFF5B45B0))

    /** Treść na pełnym tle w kolorze akcentu. */
    val OnAccent: Color get() = if (isLight) ActiveTheme.tonal?.onPrimary ?: Color.White else Color(0xFF0E1420)
    /** Akcent na elementach, które są ciemne w każdym motywie. */
    val AccentOnDark: Color get() = adapt(AccentLight, Color(0xFF9DE3FF))

    /** Tekst i ikony na kartach, w oknach i w ustawieniach: białe, a w jasnym motywie ciemne. */
    val Ink: Color get() = when {
        !isLight -> Color.White
        else -> ActiveTheme.tonal?.onSurface
            ?: if (ActiveTheme.lightGlass != null) LightGlassTokens.Ink else Color(0xFF1C1C1E)
    }

    fun ink(alpha: Float): Color = Ink.copy(alpha = if (isLight) lightInkAlpha(alpha) else fadedInkAlpha(alpha, fade))

    /** Obramowania: ciemna linia o tym samym kryciu co biała byłaby za ostra. */
    fun inkLine(alpha: Float): Color = Ink.copy(alpha = if (isLight) alpha * 0.35f else alpha)

    /** Pogoda w motywie „Klasyczny” leży na niebieskim gradiencie także w jasnej wersji. */
    val WeatherInk: Color get() = if (ActiveTheme.classic != null) Color.White else Ink
    fun weatherInk(alpha: Float): Color = if (ActiveTheme.classic != null) Color.White.copy(alpha = fadedInkAlpha(alpha, if (ActiveTheme.lightWallpaper) 1f - (ActiveTheme.classic?.cardOpacity ?: 1f) else 0f)) else ink(alpha)

    /** Podpisy leżące wprost na tapecie: liczy się jej jasność, a nie jasność motywu. */
    val WallpaperInk: Color get() = if (ActiveTheme.lightWallpaper) Color(0xFF17151F) else Color.White

    /** Tytuły leżące na tle pod oknami. W jasnym Szkle to tło jest jasne, gdy jasna jest tapeta. */
    val ScrimInk: Color get() = if (ActiveTheme.lightGlass?.hasLightScrim == true) WallpaperInk else Color.White

    /** Wgłębienie w karcie: ciemniejsze pole pod tekstem, które nie zjada kontrastu w jasnym motywie. */
    fun recess(alpha: Float): Color = if (isLight) Ink.copy(alpha = alpha * 0.3f) else Color.Black.copy(alpha = alpha)

    /** Kolor dla jednego miejsca, który w jasnym motywie potrzebuje ciemniejszego odpowiednika. */
    fun adapt(dark: Color, light: Color): Color = when {
        !isLight -> dark
        // Jasne kolory leżą na elementach ciemnych w każdym motywie.
        light.luminance() > 0.3f -> light
        else -> deepen(light, fade)
    }

    /** Prześwitująca jasna karta ciemnieje na ciemnej tapecie, więc kolorowe teksty też muszą. */
    internal fun deepen(color: Color, fade: Float): Color =
        if (fade <= 0f) color else lerp(color, Color.Black, (fade * 1.5f).coerceAtMost(1f))

    /** Prześwitująca ciemna karta jaśnieje na jasnej tapecie, więc przygaszone teksty rozjaśniamy. */
    internal fun fadedInkAlpha(alpha: Float, fade: Float): Float =
        if (alpha <= 0.45f || fade <= 0f) alpha else alpha + (1f - alpha) * (fade * 2.4f).coerceAtMost(1f)

    val LightSuccess = Color(0xFF1B7A38)
    val LightWarning = Color(0xFF955000)
    val LightPurple = Color(0xFF7A3FD0)

    /**
     * Przygaszony ciemny tekst na bieli ma mniejszy kontrast niż biały na czerni przy tym samym
     * kryciu, więc teksty podbijamy, a delikatne wypełnienia (do 30%) zostają bez zmian.
     */
    internal fun lightInkAlpha(alpha: Float): Float = when {
        alpha <= 0.30f -> alpha
        alpha <= 0.45f -> 0.30f + (alpha - 0.30f) / 0.15f * 0.36f
        else -> 0.66f + (alpha - 0.45f) / 0.55f * 0.34f
    }.coerceIn(0f, 1f)
}

enum class LiquidIconKind {
    FLASHLIGHT,
    SOUND_ON,
    SOUND_VIBRATE,
    SOUND_OFF,
    WIFI,
    BLUETOOTH,
    PLAY,
    PAUSE,
    PREV,
    NEXT,
    MUSIC_NOTE,
    SEARCH,
    CLOSE,
    PHONE,
    MESSAGE,
    GLOBE,
    CHECK,
    PLUS,
    REFRESH,
    SETTINGS,
    SPARKLES,
    FLAME,
    FOLDER,
    SORT_AZ,
    PIN,
    HOME,
    BELL,
    PERSON,
    CALENDAR,
    UPDATE,
    DOWNLOAD,
    EYE_OPEN,
    EYE_OFF,
    BACKSPACE,
    WIDGET_GRID,
    TRASH,
    WEATHER_CLOUD,
    COMPASS,
    LOCK,
    LAYERS,
    UPLOAD,
    MINUS,
    PENCIL,
    INFO,
    ARROW_UP,
    RESIZE,
    BRIEFCASE,
    MOON,
    PICTURE,
    WIND,
    DROP,
    SUNRISE,
    SUNSET,
    HOURGLASS,
    BOLT
}

@Composable
fun LiquidIcon(
    kind: LiquidIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = LiquidColors.Ink,
    strokeWidthDp: Dp = 1.75.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = strokeWidthDp.toPx()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (kind) {
            LiquidIconKind.FLASHLIGHT -> {
                val head = Path().apply {
                    moveTo(w * 0.28f, h * 0.16f)
                    lineTo(w * 0.72f, h * 0.16f)
                    lineTo(w * 0.62f, h * 0.42f)
                    lineTo(w * 0.62f, h * 0.84f)
                    lineTo(w * 0.38f, h * 0.84f)
                    lineTo(w * 0.38f, h * 0.42f)
                    close()
                }
                drawPath(head, tint, style = stroke)
                drawLine(tint, Offset(w * 0.34f, h * 0.30f), Offset(w * 0.66f, h * 0.30f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                drawCircle(tint, radius = sw * 0.85f, center = Offset(w * 0.50f, h * 0.56f))
            }

            LiquidIconKind.SOUND_ON -> {
                val spk = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f)
                    lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.20f)
                    lineTo(w * 0.54f, h * 0.80f)
                    lineTo(w * 0.34f, h * 0.62f)
                    lineTo(w * 0.16f, h * 0.62f)
                    close()
                }
                drawPath(spk, tint, style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.50f, h * 0.32f), Size(w * 0.24f, h * 0.36f), style = stroke)
                drawArc(tint, -48f, 96f, false, Offset(w * 0.56f, h * 0.20f), Size(w * 0.32f, h * 0.60f), style = stroke)
            }

            LiquidIconKind.SOUND_VIBRATE -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.32f, h * 0.18f),
                    size = Size(w * 0.36f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.16f, h * 0.32f), Offset(w * 0.16f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.32f), Offset(w * 0.84f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.SOUND_OFF -> {
                val spk = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f)
                    lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.20f)
                    lineTo(w * 0.54f, h * 0.80f)
                    lineTo(w * 0.34f, h * 0.62f)
                    lineTo(w * 0.16f, h * 0.62f)
                    close()
                }
                drawPath(spk, tint, style = stroke)
                drawLine(tint, Offset(w * 0.66f, h * 0.38f), Offset(w * 0.86f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.86f, h * 0.38f), Offset(w * 0.66f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.WIFI -> {
                drawArc(tint, 225f, 90f, false, Offset(w * 0.10f, h * 0.22f), Size(w * 0.80f, h * 0.80f), style = stroke)
                drawArc(tint, 225f, 90f, false, Offset(w * 0.24f, h * 0.38f), Size(w * 0.52f, h * 0.52f), style = stroke)
                drawArc(tint, 225f, 90f, false, Offset(w * 0.37f, h * 0.54f), Size(w * 0.26f, h * 0.26f), style = stroke)
                drawCircle(tint, radius = sw * 0.9f, center = Offset(w * 0.50f, h * 0.78f))
            }

            LiquidIconKind.BLUETOOTH -> {
                val p = Path().apply {
                    moveTo(w * 0.32f, h * 0.32f)
                    lineTo(w * 0.68f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.68f, h * 0.32f)
                    lineTo(w * 0.32f, h * 0.68f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.PLAY -> {
                val p = Path().apply {
                    moveTo(w * 0.30f, h * 0.20f)
                    lineTo(w * 0.80f, h * 0.50f)
                    lineTo(w * 0.30f, h * 0.80f)
                    close()
                }
                drawPath(p, tint)
            }

            LiquidIconKind.PAUSE -> {
                drawRoundRect(tint, Offset(w * 0.26f, h * 0.22f), Size(w * 0.16f, h * 0.56f), CornerRadius(w * 0.06f, w * 0.06f))
                drawRoundRect(tint, Offset(w * 0.58f, h * 0.22f), Size(w * 0.16f, h * 0.56f), CornerRadius(w * 0.06f, w * 0.06f))
            }

            LiquidIconKind.PREV -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                val p = Path().apply {
                    moveTo(w * 0.74f, h * 0.24f)
                    lineTo(w * 0.36f, h * 0.50f)
                    lineTo(w * 0.74f, h * 0.76f)
                    close()
                }
                drawPath(p, tint)
            }

            LiquidIconKind.NEXT -> {
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.24f)
                    lineTo(w * 0.64f, h * 0.50f)
                    lineTo(w * 0.26f, h * 0.76f)
                    close()
                }
                drawPath(p, tint)
            }

            LiquidIconKind.MUSIC_NOTE -> {
                val p = Path().apply {
                    moveTo(w * 0.38f, h * 0.72f)
                    lineTo(w * 0.38f, h * 0.24f)
                    lineTo(w * 0.76f, h * 0.16f)
                    lineTo(w * 0.76f, h * 0.64f)
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.29f, h * 0.74f), style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.67f, h * 0.66f), style = stroke)
            }

            LiquidIconKind.SEARCH -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.84f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.CLOSE -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.PHONE -> {
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.20f)
                    lineTo(w * 0.38f, h * 0.20f)
                    lineTo(w * 0.44f, h * 0.38f)
                    lineTo(w * 0.34f, h * 0.46f)
                    quadraticTo(w * 0.42f, h * 0.60f, w * 0.54f, h * 0.66f)
                    lineTo(w * 0.62f, h * 0.56f)
                    lineTo(w * 0.80f, h * 0.62f)
                    lineTo(w * 0.80f, h * 0.74f)
                    quadraticTo(w * 0.78f, h * 0.84f, w * 0.66f, h * 0.82f)
                    quadraticTo(w * 0.28f, h * 0.74f, w * 0.18f, h * 0.34f)
                    quadraticTo(w * 0.16f, h * 0.22f, w * 0.26f, h * 0.20f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.MESSAGE -> {
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.24f)
                    lineTo(w * 0.82f, h * 0.24f)
                    lineTo(w * 0.82f, h * 0.68f)
                    lineTo(w * 0.44f, h * 0.68f)
                    lineTo(w * 0.26f, h * 0.82f)
                    lineTo(w * 0.28f, h * 0.68f)
                    lineTo(w * 0.18f, h * 0.68f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.GLOBE -> {
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawOval(tint, topLeft = Offset(w * 0.34f, h * 0.16f), size = Size(w * 0.32f, h * 0.68f), style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeWidth = sw * 0.85f)
            }

            LiquidIconKind.CHECK -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.72f)
                    lineTo(w * 0.78f, h * 0.30f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.PLUS -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.REFRESH -> {
                drawArc(tint, 40f, 290f, false, Offset(w * 0.20f, h * 0.20f), Size(w * 0.60f, h * 0.60f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.82f, h * 0.26f)
                    lineTo(w * 0.68f, h * 0.36f)
                }
                drawPath(arrow, tint, style = stroke)
            }

            LiquidIconKind.SETTINGS -> {
                drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawCircle(tint, radius = w * 0.30f, center = Offset(w * 0.50f, h * 0.50f), style = Stroke(width = sw * 0.9f))
                for (i in 0 until 6) {
                    val rad = (i * 60.0) * PI / 180.0
                    val x1 = w * 0.50f + (cos(rad) * w * 0.30f).toFloat()
                    val y1 = h * 0.50f + (sin(rad) * h * 0.30f).toFloat()
                    val x2 = w * 0.50f + (cos(rad) * w * 0.40f).toFloat()
                    val y2 = h * 0.50f + (sin(rad) * h * 0.40f).toFloat()
                    drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }

            LiquidIconKind.SPARKLES -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    quadraticTo(w * 0.52f, h * 0.48f, w * 0.86f, h * 0.50f)
                    quadraticTo(w * 0.52f, h * 0.52f, w * 0.50f, h * 0.86f)
                    quadraticTo(w * 0.48f, h * 0.52f, w * 0.14f, h * 0.50f)
                    quadraticTo(w * 0.48f, h * 0.48f, w * 0.50f, h * 0.14f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.FLAME -> {
                // Dwa języki i wcięcie między nimi, bo jeden gładki kształt wyglądał jak kropla.
                val p = Path().apply {
                    moveTo(w * 0.47f, h * 0.10f)
                    cubicTo(w * 0.52f, h * 0.30f, w * 0.80f, h * 0.42f, w * 0.80f, h * 0.64f)
                    cubicTo(w * 0.80f, h * 0.82f, w * 0.67f, h * 0.91f, w * 0.50f, h * 0.91f)
                    cubicTo(w * 0.33f, h * 0.91f, w * 0.20f, h * 0.81f, w * 0.20f, h * 0.64f)
                    cubicTo(w * 0.20f, h * 0.52f, w * 0.25f, h * 0.44f, w * 0.31f, h * 0.36f)
                    cubicTo(w * 0.33f, h * 0.44f, w * 0.36f, h * 0.48f, w * 0.42f, h * 0.50f)
                    cubicTo(w * 0.38f, h * 0.36f, w * 0.40f, h * 0.20f, w * 0.47f, h * 0.10f)
                    close()
                    moveTo(w * 0.50f, h * 0.91f)
                    cubicTo(w * 0.36f, h * 0.84f, w * 0.40f, h * 0.70f, w * 0.52f, h * 0.60f)
                    cubicTo(w * 0.62f, h * 0.70f, w * 0.64f, h * 0.84f, w * 0.50f, h * 0.91f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.FOLDER -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.28f)
                    lineTo(w * 0.42f, h * 0.28f)
                    lineTo(w * 0.50f, h * 0.36f)
                    lineTo(w * 0.84f, h * 0.36f)
                    lineTo(w * 0.84f, h * 0.78f)
                    lineTo(w * 0.16f, h * 0.78f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.SORT_AZ -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.28f), Offset(w * 0.78f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.64f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.22f, h * 0.72f), Offset(w * 0.48f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.PIN -> {
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.50f, h * 0.38f), style = stroke)
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.84f)
                    quadraticTo(w * 0.24f, h * 0.58f, w * 0.24f, h * 0.40f)
                    quadraticTo(w * 0.24f, h * 0.16f, w * 0.50f, h * 0.16f)
                    quadraticTo(w * 0.76f, h * 0.16f, w * 0.76f, h * 0.40f)
                    quadraticTo(w * 0.76f, h * 0.58f, w * 0.50f, h * 0.84f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.HOME -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.48f)
                    moveTo(w * 0.26f, h * 0.44f)
                    lineTo(w * 0.26f, h * 0.82f)
                    lineTo(w * 0.74f, h * 0.82f)
                    lineTo(w * 0.74f, h * 0.44f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.BELL -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.68f)
                    lineTo(w * 0.76f, h * 0.68f)
                    lineTo(w * 0.70f, h * 0.44f)
                    quadraticTo(w * 0.68f, h * 0.20f, w * 0.50f, h * 0.20f)
                    quadraticTo(w * 0.32f, h * 0.20f, w * 0.30f, h * 0.44f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawArc(tint, 0f, 180f, false, Offset(w * 0.42f, h * 0.68f), Size(w * 0.16f, h * 0.14f), style = stroke)
            }

            LiquidIconKind.BRIEFCASE -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.34f), Size(w * 0.72f, h * 0.48f), CornerRadius(w * 0.09f), style = stroke)
                val p = Path().apply {
                    moveTo(w * 0.37f, h * 0.34f)
                    lineTo(w * 0.37f, h * 0.20f)
                    lineTo(w * 0.63f, h * 0.20f)
                    lineTo(w * 0.63f, h * 0.34f)
                    moveTo(w * 0.14f, h * 0.55f)
                    lineTo(w * 0.86f, h * 0.55f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.WIND -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.40f)
                    lineTo(w * 0.56f, h * 0.40f)
                    cubicTo(w * 0.74f, h * 0.40f, w * 0.74f, h * 0.16f, w * 0.57f, h * 0.17f)
                    cubicTo(w * 0.49f, h * 0.18f, w * 0.46f, h * 0.23f, w * 0.46f, h * 0.28f)
                    moveTo(w * 0.12f, h * 0.58f)
                    lineTo(w * 0.74f, h * 0.58f)
                    cubicTo(w * 0.92f, h * 0.58f, w * 0.92f, h * 0.84f, w * 0.74f, h * 0.83f)
                    cubicTo(w * 0.67f, h * 0.82f, w * 0.64f, h * 0.78f, w * 0.64f, h * 0.73f)
                    moveTo(w * 0.24f, h * 0.76f)
                    lineTo(w * 0.46f, h * 0.76f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.DROP -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    cubicTo(w * 0.60f, h * 0.30f, w * 0.80f, h * 0.44f, w * 0.80f, h * 0.60f)
                    cubicTo(w * 0.80f, h * 0.78f, w * 0.66f, h * 0.89f, w * 0.50f, h * 0.89f)
                    cubicTo(w * 0.34f, h * 0.89f, w * 0.20f, h * 0.78f, w * 0.20f, h * 0.60f)
                    cubicTo(w * 0.20f, h * 0.44f, w * 0.40f, h * 0.30f, w * 0.50f, h * 0.12f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            // Słońce nad horyzontem i strzałka, w którą stronę idzie.
            LiquidIconKind.SUNRISE, LiquidIconKind.SUNSET -> {
                val tip = if (kind == LiquidIconKind.SUNRISE) 0.12f else 0.38f
                val back = if (kind == LiquidIconKind.SUNRISE) 0.24f else 0.26f
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.82f)
                    lineTo(w * 0.88f, h * 0.82f)
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.50f, h * 0.38f)
                    moveTo(w * 0.38f, h * back)
                    lineTo(w * 0.50f, h * tip)
                    lineTo(w * 0.62f, h * back)
                    moveTo(w * 0.14f, h * 0.60f)
                    lineTo(w * 0.19f, h * 0.62f)
                    moveTo(w * 0.86f, h * 0.60f)
                    lineTo(w * 0.81f, h * 0.62f)
                }
                drawPath(p, tint, style = stroke)
                drawArc(tint, 180f, 180f, useCenter = false, topLeft = Offset(w * 0.30f, h * 0.60f), size = Size(w * 0.40f, h * 0.44f), style = stroke)
            }

            LiquidIconKind.HOURGLASS -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.13f)
                    lineTo(w * 0.76f, h * 0.13f)
                    moveTo(w * 0.24f, h * 0.87f)
                    lineTo(w * 0.76f, h * 0.87f)
                    moveTo(w * 0.31f, h * 0.13f)
                    cubicTo(w * 0.31f, h * 0.36f, w * 0.46f, h * 0.42f, w * 0.46f, h * 0.50f)
                    cubicTo(w * 0.46f, h * 0.58f, w * 0.31f, h * 0.64f, w * 0.31f, h * 0.87f)
                    moveTo(w * 0.69f, h * 0.13f)
                    cubicTo(w * 0.69f, h * 0.36f, w * 0.54f, h * 0.42f, w * 0.54f, h * 0.50f)
                    cubicTo(w * 0.54f, h * 0.58f, w * 0.69f, h * 0.64f, w * 0.69f, h * 0.87f)
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.BOLT -> {
                val p = Path().apply {
                    moveTo(w * 0.57f, h * 0.10f)
                    lineTo(w * 0.24f, h * 0.55f)
                    lineTo(w * 0.47f, h * 0.55f)
                    lineTo(w * 0.42f, h * 0.90f)
                    lineTo(w * 0.76f, h * 0.43f)
                    lineTo(w * 0.52f, h * 0.43f)
                    close()
                }
                drawPath(p, tint)
            }

            LiquidIconKind.MOON -> {
                val p = Path().apply {
                    moveTo(w * 0.42f, h * 0.17f)
                    cubicTo(w * 0.28f, h * 0.52f, w * 0.50f, h * 0.72f, w * 0.83f, h * 0.60f)
                    cubicTo(w * 0.72f, h * 0.88f, w * 0.36f, h * 0.92f, w * 0.20f, h * 0.68f)
                    cubicTo(w * 0.06f, h * 0.46f, w * 0.18f, h * 0.22f, w * 0.42f, h * 0.17f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.PICTURE -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.20f), Size(w * 0.72f, h * 0.60f), CornerRadius(w * 0.13f, w * 0.13f), style = stroke)
                drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.34f, h * 0.39f))
                val hill = Path().apply {
                    moveTo(w * 0.18f, h * 0.74f)
                    lineTo(w * 0.40f, h * 0.55f)
                    lineTo(w * 0.50f, h * 0.64f)
                    lineTo(w * 0.66f, h * 0.46f)
                    lineTo(w * 0.84f, h * 0.66f)
                }
                drawPath(hill, tint, style = stroke)
            }

            LiquidIconKind.PERSON -> {
                drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.34f), style = stroke)
                drawArc(tint, 180f, 180f, false, Offset(w * 0.20f, h * 0.56f), Size(w * 0.60f, h * 0.44f), style = stroke)
            }

            LiquidIconKind.CALENDAR -> {
                drawRoundRect(tint, Offset(w * 0.18f, h * 0.24f), Size(w * 0.64f, h * 0.58f), CornerRadius(w * 0.10f, w * 0.10f), style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.42f), Offset(w * 0.82f, h * 0.42f), strokeWidth = sw * 0.85f)
                drawLine(tint, Offset(w * 0.36f, h * 0.16f), Offset(w * 0.36f, h * 0.30f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.16f), Offset(w * 0.64f, h * 0.30f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.UPDATE -> {
                drawArc(tint, 35f, 285f, false, Offset(w * 0.18f, h * 0.18f), Size(w * 0.64f, h * 0.64f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.82f, h * 0.28f)
                    lineTo(w * 0.66f, h * 0.36f)
                }
                drawPath(arrow, tint, style = stroke)
            }

            LiquidIconKind.DOWNLOAD -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.66f), strokeWidth = sw, cap = StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(w * 0.32f, h * 0.50f)
                    lineTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.68f, h * 0.50f)
                }
                drawPath(arrow, tint, style = stroke)
                drawLine(tint, Offset(w * 0.22f, h * 0.82f), Offset(w * 0.78f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.EYE_OPEN -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.16f, w * 0.86f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.84f, w * 0.14f, h * 0.50f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
            }

            LiquidIconKind.EYE_OFF -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.18f, w * 0.86f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.82f, w * 0.14f, h * 0.50f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.65f), style = stroke)
                drawLine(tint, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.BACKSPACE -> {
                val p = Path().apply {
                    moveTo(w * 0.34f, h * 0.24f)
                    lineTo(w * 0.84f, h * 0.24f)
                    lineTo(w * 0.84f, h * 0.76f)
                    lineTo(w * 0.34f, h * 0.76f)
                    lineTo(w * 0.16f, h * 0.50f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.48f, h * 0.40f), Offset(w * 0.68f, h * 0.60f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.68f, h * 0.40f), Offset(w * 0.48f, h * 0.60f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
            }

            LiquidIconKind.WIDGET_GRID -> {
                val gap = w * 0.08f
                val cell = w * 0.32f
                val r = CornerRadius(w * 0.07f, w * 0.07f)
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.14f), Size(cell, cell), r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.14f + cell + gap, h * 0.14f), Size(cell, cell), r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.14f + cell + gap), Size(cell, cell), r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.14f + cell + gap, h * 0.14f + cell + gap), Size(cell, cell), r, style = stroke)
            }

            LiquidIconKind.TRASH -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.28f), Offset(w * 0.80f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.18f), Offset(w * 0.62f, h * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
                val body = Path().apply {
                    moveTo(w * 0.28f, h * 0.28f)
                    lineTo(w * 0.32f, h * 0.82f)
                    lineTo(w * 0.68f, h * 0.82f)
                    lineTo(w * 0.72f, h * 0.28f)
                }
                drawPath(body, tint, style = stroke)
                drawLine(tint, Offset(w * 0.43f, h * 0.44f), Offset(w * 0.44f, h * 0.68f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.57f, h * 0.44f), Offset(w * 0.56f, h * 0.68f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
            }

            LiquidIconKind.WEATHER_CLOUD -> {
                val p = Path().apply {
                    moveTo(w * 0.28f, h * 0.72f)
                    lineTo(w * 0.74f, h * 0.72f)
                    cubicTo(w * 0.88f, h * 0.72f, w * 0.88f, h * 0.48f, w * 0.70f, h * 0.48f)
                    cubicTo(w * 0.66f, h * 0.26f, w * 0.36f, h * 0.26f, w * 0.32f, h * 0.48f)
                    cubicTo(w * 0.14f, h * 0.48f, w * 0.14f, h * 0.72f, w * 0.28f, h * 0.72f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            LiquidIconKind.COMPASS -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val needle = Path().apply {
                    moveTo(w * 0.64f, h * 0.36f)
                    lineTo(w * 0.54f, h * 0.54f)
                    lineTo(w * 0.36f, h * 0.64f)
                    lineTo(w * 0.46f, h * 0.46f)
                    close()
                }
                drawPath(needle, tint, style = stroke)
            }
            LiquidIconKind.LOCK -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.24f, h * 0.46f),
                    size = Size(w * 0.52f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke
                )
                val shackle = Path().apply {
                    moveTo(w * 0.34f, h * 0.46f)
                    lineTo(w * 0.34f, h * 0.32f)
                    cubicTo(w * 0.34f, h * 0.14f, w * 0.66f, h * 0.14f, w * 0.66f, h * 0.32f)
                    lineTo(w * 0.66f, h * 0.46f)
                }
                drawPath(shackle, tint, style = stroke)
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.50f, h * 0.65f))
            }
            LiquidIconKind.LAYERS -> {
                val topLayer = Path().apply {
                    moveTo(w * 0.50f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.54f)
                    lineTo(w * 0.16f, h * 0.36f)
                    close()
                }
                drawPath(topLayer, tint, style = stroke)
                val midLayer = Path().apply {
                    moveTo(w * 0.18f, h * 0.54f)
                    lineTo(w * 0.50f, h * 0.70f)
                    lineTo(w * 0.82f, h * 0.54f)
                }
                drawPath(midLayer, tint, style = stroke)
                val botLayer = Path().apply {
                    moveTo(w * 0.18f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.84f)
                    lineTo(w * 0.82f, h * 0.68f)
                }
                drawPath(botLayer, tint, style = stroke)
            }
            LiquidIconKind.UPLOAD -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.66f), Offset(w * 0.50f, h * 0.22f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.38f), Offset(w * 0.50f, h * 0.20f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.68f, h * 0.38f), Offset(w * 0.50f, h * 0.20f), stroke.width, StrokeCap.Round)
                val tray = Path().apply {
                    moveTo(w * 0.20f, h * 0.68f)
                    lineTo(w * 0.20f, h * 0.82f)
                    lineTo(w * 0.80f, h * 0.82f)
                    lineTo(w * 0.80f, h * 0.68f)
                }
                drawPath(tray, tint, style = stroke)
            }

            LiquidIconKind.MINUS -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            LiquidIconKind.PENCIL -> {
                val body = Path().apply {
                    moveTo(w * 0.22f, h * 0.78f)
                    lineTo(w * 0.26f, h * 0.60f)
                    lineTo(w * 0.64f, h * 0.22f)
                    lineTo(w * 0.78f, h * 0.36f)
                    lineTo(w * 0.40f, h * 0.74f)
                    close()
                }
                drawPath(body, tint, style = stroke)
                drawLine(tint, Offset(w * 0.56f, h * 0.30f), Offset(w * 0.70f, h * 0.44f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
            }

            LiquidIconKind.INFO -> {
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.46f), Offset(w * 0.50f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = sw * 0.75f, center = Offset(w * 0.50f, h * 0.33f))
            }

            LiquidIconKind.ARROW_UP -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.80f), Offset(w * 0.50f, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.28f, h * 0.42f)
                    lineTo(w * 0.50f, h * 0.20f)
                    lineTo(w * 0.72f, h * 0.42f)
                }
                drawPath(head, tint, style = stroke)
            }

            LiquidIconKind.RESIZE -> {
                // Dwie strzałki po przekątnej (zmiana rozmiaru widżetu).
                drawLine(tint, Offset(w * 0.24f, h * 0.76f), Offset(w * 0.76f, h * 0.24f), strokeWidth = sw, cap = StrokeCap.Round)
                val tr = Path().apply {
                    moveTo(w * 0.52f, h * 0.24f)
                    lineTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.76f, h * 0.48f)
                }
                val bl = Path().apply {
                    moveTo(w * 0.24f, h * 0.52f)
                    lineTo(w * 0.24f, h * 0.76f)
                    lineTo(w * 0.48f, h * 0.76f)
                }
                drawPath(tr, tint, style = stroke)
                drawPath(bl, tint, style = stroke)
            }
        }
    }
}

@Composable
fun LiquidWeatherVectorIcon(
    weatherCode: Int?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LiquidColors.Ink,
    animated: Boolean = true
) {
    // Ikona ożywa po pokazaniu się i zaraz uspokaja: ruch bez końca rysowałby cały pulpit w każdej klatce.
    val live = remember { Animatable(0.5f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(animated, owner) {
        live.snapTo(0.5f)
        if (animated) owner.whileOnTop {
            live.snapTo(0.5f)
            live.animateTo(1f, tween(1800))
            live.animateTo(0f, tween(3600))
            live.animateTo(0.5f, tween(1800))
        }
    }

    Canvas(modifier = modifier.size(size)) {
        val phase = live.value
        val drift = (phase - 0.5f) * 0.04f
        val w = this.size.width
        val h = this.size.height
        val sw = (size.toPx() * 0.08f).coerceIn(1.3f.dp.toPx(), 2.2f.dp.toPx())
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun drawCloud(offsetY: Float, scale: Float = 1f) {
            val cx = w * (0.50f + drift)
            val baseY = h * (0.64f + offsetY)
            val p = Path().apply {
                moveTo(cx - w * 0.24f * scale, baseY)
                lineTo(cx + w * 0.26f * scale, baseY)
                cubicTo(
                    cx + w * 0.38f * scale, baseY,
                    cx + w * 0.38f * scale, baseY - h * 0.24f * scale,
                    cx + w * 0.20f * scale, baseY - h * 0.24f * scale
                )
                cubicTo(
                    cx + w * 0.16f * scale, baseY - h * 0.42f * scale,
                    cx - w * 0.12f * scale, baseY - h * 0.42f * scale,
                    cx - w * 0.16f * scale, baseY - h * 0.24f * scale
                )
                cubicTo(
                    cx - w * 0.34f * scale, baseY - h * 0.24f * scale,
                    cx - w * 0.36f * scale, baseY,
                    cx - w * 0.24f * scale, baseY
                )
                close()
            }
            drawPath(p, tint, style = stroke)
        }

        fun drawSun(center: Offset, radius: Float, rays: Boolean) {
            drawCircle(tint, radius = radius, center = center, style = stroke)
            if (rays) {
                val angleOffset = (phase - 0.5) * 14.0
                for (i in 0 until 8) {
                    val rad = (i * 45.0 + angleOffset) * PI / 180.0
                    val r1 = radius * 1.45f
                    val r2 = radius * 1.95f
                    drawLine(
                        tint,
                        Offset(center.x + (cos(rad) * r1).toFloat(), center.y + (sin(rad) * r1).toFloat()),
                        Offset(center.x + (cos(rad) * r2).toFloat(), center.y + (sin(rad) * r2).toFloat()),
                        strokeWidth = sw * 0.9f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        when (weatherCode) {
            0 -> drawSun(Offset(w * 0.50f, h * 0.50f), w * 0.19f, rays = true)

            1, 2, null -> {
                drawSun(Offset(w * 0.66f, h * 0.32f), w * 0.13f, rays = true)
                drawCloud(offsetY = 0.08f, scale = 0.92f)
            }

            3 -> drawCloud(offsetY = 0.04f, scale = 1.0f)

            45, 48 -> {
                drawCloud(offsetY = -0.06f, scale = 0.90f)
                drawLine(tint.copy(alpha = 0.8f), Offset(w * 0.22f, h * 0.72f), Offset(w * 0.78f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.6f), Offset(w * 0.30f, h * 0.84f), Offset(w * 0.70f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> {
                drawCloud(offsetY = -0.08f, scale = 0.92f)
                drawLine(tint, Offset(w * 0.34f, h * 0.68f), Offset(w * 0.28f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.52f, h * 0.68f), Offset(w * 0.46f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.70f, h * 0.68f), Offset(w * 0.64f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            71, 73, 75, 77, 85, 86 -> {
                drawCloud(offsetY = -0.08f, scale = 0.92f)
                drawCircle(tint, radius = sw * 0.85f, center = Offset(w * 0.34f, h * 0.76f))
                drawCircle(tint, radius = sw * 0.85f, center = Offset(w * 0.50f, h * 0.84f))
                drawCircle(tint, radius = sw * 0.85f, center = Offset(w * 0.66f, h * 0.76f))
            }

            95, 96, 99 -> {
                drawCloud(offsetY = -0.10f, scale = 0.92f)
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.58f)
                    lineTo(w * 0.42f, h * 0.74f)
                    lineTo(w * 0.54f, h * 0.74f)
                    lineTo(w * 0.44f, h * 0.90f)
                }
                drawPath(bolt, tint, style = stroke)
            }

            else -> {
                drawSun(Offset(w * 0.66f, h * 0.32f), w * 0.13f, rays = true)
                drawCloud(offsetY = 0.08f, scale = 0.92f)
            }
        }
    }
}


/** Gest Wstecz uchyla okno tylko trochę, resztę drogi robi po puszczeniu. */
private const val BACK_PULL = 0.3f

/** Małe okno zamknięte palcem jedzie jeszcze chwilę w dół, zamiast zniknąć w miejscu. */
private const val SMALL_EXIT_MS = 340

/** Ile menu wpływa z powrotem do ikony. */
internal const val MENU_BACK_MS = 260

@Composable
fun SwipeDownToDismissContainer(
    isVisible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    blurBehindDp: Dp = 0.dp,
    /** Menu, folder i inne małe okna: połowa ekranu byłaby dla nich za daleko. */
    small: Boolean = false,
    /** Duże okno wjeżdża od dołu i tam wraca, tą samą drogą, którą prowadzi je palec. */
    slides: Boolean = !small,
    /** Po zamknięciu gestem okno wraca na swoje miejsce, bo stamtąd wpływa z powrotem do ikony. */
    returnsToStart: Boolean = false,
    scrimAlpha: () -> Float = { 1f },
    /** O ile pikseli palec zsunął okno. */
    onPulled: ((Float) -> Unit)? = null,
    /** false = okno czeka gotowe, ale go nie widać: nie rysuje się, nie łapie dotyku i nie rusza pulpitu. */
    onScreen: () -> Boolean = { true },
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val glassPalette = LocalGlassPalette.current
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val offsetY = remember { Animatable(0f) }
    var heightPx by remember { mutableIntStateOf(0) }
    // Czytane dopiero w trakcie gestu i rysowania, więc zmiana rozmiaru niczego nie składa od nowa.
    fun distancePx(): Float = with(density) {
        PullRules.dismissDistance(heightPx.toDp().value, small).dp.toPx().coerceAtLeast(1f)
    }
    fun fade(offset: Float): Float = (offset / (distancePx() * 2f)).coerceIn(0f, 0.75f)

    // Część drogi poza ekran: 1 = okno schowane pod dolną krawędzią.
    val away = remember { Animatable(if (slides) 1f else 0f) }
    LaunchedEffect(isVisible) {
        if (isVisible) {
            offsetY.snapTo(0f)
            if (slides) away.animateTo(0f, spring(dampingRatio = 1f, stiffness = 420f))
        } else if (slides) {
            away.animateTo(1f, tween(SHEET_EXIT_MS, easing = LinearOutSlowInEasing))
        } else if (returnsToStart && offsetY.value != 0f) {
            offsetY.animateTo(0f, tween(MENU_BACK_MS))
        }
    }

    if (onPulled != null) {
        val latestOnPulled by rememberUpdatedState(onPulled)
        LaunchedEffect(Unit) { snapshotFlow { offsetY.value }.collect { latestOnPulled(it) } }
    }

    // Pulpit pod spodem wyostrza się i wraca do rozmiaru razem z palcem i z odjazdem okna.
    val motion = LocalOverlayMotion.current
    if (motion != null) {
        val key = remember { Any() }
        val latestVisible by rememberUpdatedState(isVisible)
        val latestOnScreen by rememberUpdatedState(onScreen)
        DisposableEffect(motion, isVisible) {
            if (isVisible) motion.opened(key)
            onDispose { motion.closed(key) }
        }
        LaunchedEffect(motion) {
            snapshotFlow {
                if (!latestOnScreen() || !motion.ownsHome(key)) null
                else if (latestVisible) fade(offsetY.value)
                else maxOf(fade(offsetY.value), away.value)
            }.collect { release -> if (release != null) motion.homeRelease = release }
        }
        LaunchedEffect(motion) {
            snapshotFlow { offsetY.value + away.value * heightPx }.collect { if (latestOnScreen()) motion.glassShift = it }
        }
        LaunchedEffect(motion, isVisible) {
            if (!isVisible) return@LaunchedEffect
            snapshotFlow { if (motion.isTop(key)) motion.back else null }
                .collect { back -> if (back != null) offsetY.snapTo(back * distancePx() * BACK_PULL) }
        }
    }

    fun finishGesture(velocityY: Float) {
        val current = offsetY.value
        if (current <= 0f) return
        val velocityDp = with(density) { velocityY.toDp().value }
        if (heightPx > 0 && PullRules.dismisses(current, distancePx(), velocityDp)) {
            keyboardController?.hide()
            if (!slides && !returnsToStart) scope.launch { offsetY.animateTo(current + distancePx() * 0.8f, tween(SMALL_EXIT_MS, easing = LinearOutSlowInEasing)) }
            latestOnDismiss()
        } else {
            scope.launch {
                offsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.82f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }

    val nestedScrollConnection = remember(density, small) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0f && offsetY.value > 0f) {
                    val newOffset = (offsetY.value + available.y).coerceAtLeast(0f)
                    val consumedY = newOffset - offsetY.value
                    scope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    val newOffset = (offsetY.value + available.y).coerceAtLeast(0f)
                    scope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offsetY.value > 0f) {
                    finishGesture(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (offsetY.value > 0f) {
                    finishGesture(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val draggableState = rememberDraggableState { delta ->
        if (delta > 0f || offsetY.value > 0f) {
            val newOffset = (offsetY.value + delta).coerceAtLeast(0f)
            scope.launch { offsetY.snapTo(newOffset) }
        }
    }

    val baseScrim = glassPalette.overlayScrimColor()
    val moves = remember<() -> Unit> { { offsetY.value; away.value } }

    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (onScreen()) placeable.place(0, 0) }
            }
            .fillMaxSize()
            .onSizeChanged { heightPx = it.height }
            .then(if (blurBehindDp > 0.5.dp) Modifier.blur(blurBehindDp) else Modifier)
            // Przy rysowaniu: jako tło składałoby okno od nowa w każdej klatce ruchu.
            .drawBehind {
                drawRect(baseScrim, alpha = ((1f - maxOf(fade(offsetY.value), away.value)) * scrimAlpha()).coerceIn(0f, 1f))
            }
            .nestedScroll(nestedScrollConnection)
            .draggable(
                state = draggableState,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity -> finishGesture(velocity) }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Bez przezroczystości: przenikające się okno i pulpit wyglądały jak błąd.
                    val drag = offsetY.value
                    translationY = drag + (size.height - drag) * away.value
                    val s = 1f - 0.04f * fade(drag)
                    scaleX = s
                    scaleY = s
                }
        ) {
            CompositionLocalProvider(LocalGlassMoves provides moves) { content() }
        }
    }
}

@Composable
fun LiquidHueSlider(
    hue: Float,
    onHueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnHueChange by rememberUpdatedState(onHueChange)
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }

    val fraction = (hue / 360f).coerceIn(0f, 1f)
    val thumbColor = remember(hue) { hueToAccentColor(hue, saturation = 0.78f, lightness = 0.66f) }
    val rainbowBrush = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color.hsl(0f, 0.80f, 0.64f),
                Color.hsl(60f, 0.80f, 0.64f),
                Color.hsl(120f, 0.72f, 0.62f),
                Color.hsl(180f, 0.78f, 0.62f),
                Color.hsl(240f, 0.78f, 0.68f),
                Color.hsl(300f, 0.78f, 0.66f),
                Color.hsl(360f, 0.80f, 0.64f)
            )
        )
    }

    if (!ActiveTheme.isFlat) {
        GlassSliderBody(
            fraction = fraction,
            onFraction = { currentOnHueChange(it * 360f) },
            modifier = modifier,
            solid = thumbColor,
            solidRim = 2f
        ) { track, _ ->
            val corner = CornerRadius(track.height / 2f)
            val line = 0.9.dp.toPx()
            drawRoundRect(rainbowBrush, track.topLeft, track.size, corner)
            drawRoundRect(
                Color.White.copy(alpha = 0.55f), track.topLeft + Offset(line / 2f, line / 2f),
                Size(track.width - line, track.height - line), corner, style = Stroke(line)
            )
        }
        return
    }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "hueThumbScale"
    )
    fun updateFromX(x: Float) {
        val f = (x / trackWidthPx).coerceIn(0f, 1f)
        currentOnHueChange(f * 360f)
    }

    BoxWithConstraints(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset -> updateFromX(offset.x) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        updateFromX(offset.x)
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x)
                    }
                )
            }
    ) {
        val thumbSize = 22.dp
        val travelDp = (maxWidth - thumbSize).coerceAtLeast(0.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(rainbowBrush)
                .border(0.9.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(50))
        )

        Box(
            modifier = Modifier
                .offset(x = travelDp * fraction)
                .size(thumbSize * thumbScale)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(thumbColor)
                .border(2.dp, Color.White, CircleShape)
        )
    }
}

/** Rozmycie pulpitu jest od Androida 12. Wcześniej ikony prześwitywałyby ostro przez okno i mieszały się z tekstem. */
internal fun Color.readableWithoutBlur(sdk: Int = Build.VERSION.SDK_INT): Color =
    if (sdk >= Build.VERSION_CODES.S) this else copy(alpha = maxOf(alpha, 0.94f))
