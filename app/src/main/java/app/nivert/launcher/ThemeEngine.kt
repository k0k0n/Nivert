package app.nivert.launcher

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

// Silnik motywów. Zasady:
//  - Szkło to stan domyślny: ActiveTheme.isFlat == false i gałęzie pozostałych motywów są pomijane.
//    Jasne Szkło dokłada tylko WallpaperGlassPalette.lightGlass; null = dotychczasowe ciemne szkło.
//  - Inny motyw niczego nie nadpisuje w zapisanych ustawieniach. Do rysowania służy kopia z
//    forRendering(); zapisujemy wyłącznie oryginał (state.settings).
//  - Kolory niesie paleta (WallpaperGlassPalette.tonal / .classic), więc istniejące klucze remember(palette) działają.

const val DEFAULT_CARD_OPACITY = 0.85f
const val MIN_CARD_OPACITY = 0.70f

/** Kolory i kształt motywu „Paleta”. */
@Immutable
data class PaletteTokens(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val error: Color,
    val onError: Color,
    val surface: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val cardRadiusDp: Float = DEFAULT_CARD_RADIUS,
    val isLight: Boolean = false,
    /** Krycie kart leżących na tapecie. Okna, menu i ustawienia są zawsze pełne. */
    val cardOpacity: Float = 1f
) {
    /** Tło okrągłej ikony: w ciemnej wersji kontener odrobinę ciemniejszy niż karta akcentowa. */
    val iconContainer: Color get() = if (isLight) primaryContainer else lerp(primaryContainer, Color.Black, 0.12f)

    /** Okna i menu. */
    val card: Color get() = if (isLight) surfaceContainer else surfaceContainerHigh

    /** Te same kolory dla elementów na tapecie. */
    val desktopCard: Color get() = card.copy(alpha = cardOpacity)
    val desktopAccentCard: Color get() = accentCard.copy(alpha = cardOpacity)

    /**
     * Kontener akcentowy pod zwykłymi napisami. Telefon może podać w jasnej palecie ciemny kolor, a w ciemnej jasny
     * (szara paleta systemu), a wtedy napisy zlewałyby się z kartą.
     */
    val accentCard: Color
        get() {
            var card = primaryContainer
            if (!isLight && card.luminance() <= 0.17f) return card
            repeat(6) {
                if (isLight && card.luminance() < 0.5f) card = lerp(card, Color.White, 0.3f)
                if (!isLight && card.luminance() > 0.07f) card = lerp(card, Color.Black, 0.3f)
            }
            return card
        }
    val searchBar: Color get() = surfaceContainerHigh.copy(alpha = cardOpacity)
    val iconGlyph: Color get() = onPrimaryContainer

    companion object {
        const val DEFAULT_CARD_RADIUS = 28f
        const val MIN_CARD_RADIUS = 12f
        const val MAX_CARD_RADIUS = 36f

        /** Bazowa paleta Material 3 (fiolet), gdy kolory z tapety są wyłączone. */
        val Baseline = PaletteTokens(
            primary = Color(0xFFD0BCFF),
            onPrimary = Color(0xFF381E72),
            primaryContainer = Color(0xFF4F378B),
            onPrimaryContainer = Color(0xFFEADDFF),
            secondaryContainer = Color(0xFF4A4458),
            onSecondaryContainer = Color(0xFFE8DEF8),
            tertiary = Color(0xFFEFB8C8),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            surface = Color(0xFF141218),
            surfaceContainer = Color(0xFF211F26),
            surfaceContainerHigh = Color(0xFF2B2930),
            surfaceContainerHighest = Color(0xFF36343B),
            onSurface = Color(0xFFE6E0E9),
            onSurfaceVariant = Color(0xFFCAC4D0),
            outline = Color(0xFF938F99)
        )

        val BaselineLight = PaletteTokens(
            primary = Color(0xFF6750A4),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD6C4FF),
            onPrimaryContainer = Color(0xFF3B2577),
            secondaryContainer = Color(0xFFE8DEF8),
            onSecondaryContainer = Color(0xFF1D192B),
            tertiary = Color(0xFF7D5260),
            error = Color(0xFFB3261E),
            onError = Color.White,
            surface = Color(0xFFFEF7FF),
            surfaceContainer = Color(0xFFF3EDF7),
            surfaceContainerHigh = Color(0xFFECE6F0),
            surfaceContainerHighest = Color(0xFFE6E0E9),
            onSurface = Color(0xFF1D1B20),
            onSurfaceVariant = Color(0xFF49454F),
            outline = Color(0xFF79747E),
            isLight = true
        )

        /** Androidy bez kolorów systemowych (10 i 11): paleta z odcienia dominującego koloru tapety. */
        fun fromSeed(seed: Color, light: Boolean = false): PaletteTokens {
            val hsl = rgbToHsl(seed)
            val hue = hsl[0]
            // Szara tapeta zostaje spokojna, a jaskrawa nie robi neonowych powierzchni.
            val chroma = (hsl[1] / 0.45f).coerceIn(0.15f, 1f)
            fun tone(saturation: Float, lightness: Float, hueShift: Float = 0f) = Color.hsl(
                hue = (hue + hueShift) % 360f,
                saturation = saturation * chroma,
                lightness = lightness
            )
            if (light) {
                return BaselineLight.copy(
                    primary = tone(0.55f, 0.28f),
                    primaryContainer = tone(0.75f, 0.84f),
                    onPrimaryContainer = tone(0.60f, 0.20f),
                    secondaryContainer = tone(0.40f, 0.91f),
                    onSecondaryContainer = tone(0.30f, 0.14f),
                    tertiary = tone(0.45f, 0.32f, hueShift = 60f),
                    surface = tone(0.50f, 0.98f),
                    surfaceContainer = tone(0.35f, 0.95f),
                    surfaceContainerHigh = tone(0.28f, 0.92f),
                    surfaceContainerHighest = tone(0.22f, 0.89f),
                    onSurface = tone(0.12f, 0.11f),
                    onSurfaceVariant = tone(0.10f, 0.28f),
                    outline = tone(0.06f, 0.46f)
                )
            }
            return Baseline.copy(
                primary = tone(0.80f, 0.84f),
                onPrimary = tone(0.55f, 0.18f),
                primaryContainer = tone(0.42f, 0.30f),
                onPrimaryContainer = tone(0.80f, 0.92f),
                secondaryContainer = tone(0.16f, 0.29f),
                onSecondaryContainer = tone(0.35f, 0.91f),
                tertiary = tone(0.60f, 0.83f, hueShift = 60f),
                surface = tone(0.14f, 0.08f),
                surfaceContainer = tone(0.11f, 0.135f),
                surfaceContainerHigh = tone(0.09f, 0.175f),
                surfaceContainerHighest = tone(0.08f, 0.22f),
                onSurface = tone(0.16f, 0.90f),
                onSurfaceVariant = tone(0.12f, 0.79f),
                outline = tone(0.06f, 0.58f)
            )
        }

        fun fromScheme(scheme: ColorScheme, light: Boolean = false): PaletteTokens = PaletteTokens(
            primary = scheme.primary,
            onPrimary = scheme.onPrimary,
            // Systemowy jasny kontener jest tak blady, że ginie na jasnej tapecie.
            primaryContainer = if (light) lerp(scheme.primaryContainer, scheme.primary, 0.14f) else scheme.primaryContainer,
            onPrimaryContainer = scheme.onPrimaryContainer,
            secondaryContainer = scheme.secondaryContainer,
            onSecondaryContainer = scheme.onSecondaryContainer,
            tertiary = scheme.tertiary,
            error = scheme.error,
            onError = scheme.onError,
            surface = scheme.surface,
            surfaceContainer = scheme.surfaceContainer,
            surfaceContainerHigh = scheme.surfaceContainerHigh,
            surfaceContainerHighest = scheme.surfaceContainerHighest,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant,
            outline = scheme.outline,
            isLight = light
        )
    }
}

/** Kolory motywu „Klasyczny”: matowe karty bez szkła. */
@Immutable
data class ClassicTokens(
    /** Krycie kart i docka na tapecie. Okna i menu są zawsze pełne. */
    val cardOpacity: Float = 1f,
    /** Rozmycie pulpitu pod otwartymi oknami. */
    val blurBehind: Boolean = true,
    val isLight: Boolean = false,
    val lightWallpaper: Boolean = false
) {
    private fun pick(dark: Long, light: Long): Color = Color(if (isLight) light else dark)

    val accent = pick(0xFF4DA3FF, 0xFF0A63D8)
    val danger = pick(0xFFFF7A72, 0xFFC9251C)
    val success = pick(0xFF30D158, 0xFF34C759)
    val badge = Color(0xFFFF3B30)
    val page = pick(0xFF000000, 0xFFF2F2F7)
    /** Tor przełącznika segmentowego i jego zaznaczenie. */
    val segmentTrack = pick(0xFF2C2C2E, 0xFFE3E3E8)
    val segmentIndicator = pick(0xFF636366, 0xFFFFFFFF)
    val group = pick(0xFF1C1C1E, 0xFFFFFFFF)
    val elevated = pick(0xFF2C2C2E, 0xFFF9F9FB)
    val fill = pick(0xFF39393D, 0xFFD8D8DD)
    val separator = pick(0xFF48484A, 0xFFC6C6C8)
    val card = group.copy(alpha = cardOpacity)
    val dock = pick(0xFF2C2C2E, 0xFFF2F2F7).copy(alpha = cardOpacity)
    val folder = pick(0xFF48484A, 0xFFD1D1D6).copy(alpha = cardOpacity)
    /** Na jasnej tapecie prześwitujący błękit by zbladł, a tekst jest biały. */
    val weatherColors: List<Color> = WeatherColors.map {
        val shade = if (lightWallpaper) (1f - cardOpacity) * 1.2f else 0f
        lerp(it, Color.Black, shade).copy(alpha = cardOpacity)
    }
    val weather: Brush = Brush.verticalGradient(weatherColors)

    companion object {
        const val CARD_RADIUS = 22f
        val WeatherColors = listOf(Color(0xFF1A4F98), Color(0xFF2B69AD))
    }
}

/**
 * Jasna wersja Szkła: mleczne szkło z ciemnym tekstem na każdej tapecie. Na ciemnej jest gęstsze,
 * bo inaczej ciemny tekst ginąłby na przebijającym tle. Tak samo wyglądają karty, okna, menu i ustawienia.
 */
@Immutable
data class LightGlassTokens(
    /** Szkło karty bez połysku, który dochodzi na wierzchu. */
    val card: Color,
    val lightWallpaper: Boolean
) {
    /** Zapas kontrastu dla kolorowych i przygaszonych tekstów, bo tapeta pod szkłem jest ostra. */
    val fade: Float get() = if (lightWallpaper) 0.20f else 0.24f

    /** Tło pod oknami: jasna mgła na jasnej tapecie, zwykłe przyciemnienie na ciemnej. */
    val hasLightScrim: Boolean get() = lightWallpaper

    companion object {
        val Base = Color(0xFFF6F7FF)
        val Sheet = Color(0xFFEFF0FB)
        val Scrim = Color(0xFFE2E2F6)
        val Ink = Color(0xFF17151F)
        val Accent = Color(0xFF00466A)
        val Danger = Color(0xFF9C1228)
        val SwitchOn = Color(0xFF0A7398)

        fun of(settings: LauncherSettings, lightWallpaper: Boolean, wallpaper: Color) = LightGlassTokens(
            card = Base.copy(
                alpha = if (lightWallpaper) {
                    0.24f + 0.30f * settings.glassClarity
                } else {
                    // Średnia tapety bywa szara, a pod kartą i tak trafia się czerń, więc gęstość spada tylko trochę.
                    0.60f + 0.12f * settings.glassClarity - 0.08f * brightness(wallpaper)
                }
            ),
            lightWallpaper = lightWallpaper
        )

        /** Krycie stron Dzisiaj i Biblioteka od góry do dołu. Ciemny tekst ma być czytelny także na ciemnej tapecie. */
        fun sidePage(overPhoto: Boolean): List<Color> =
            // Nad własnym zdjęciem karty mają już jasne szkło, więc strona może przepuszczać więcej.
            (if (overPhoto) listOf(0.62f, 0.60f, 0.62f) else listOf(0.86f, 0.80f, 0.88f)).map { Sheet.copy(alpha = it) }

        /** Okna, menu i ustawienia: to samo szkło, tylko gęstsze, bo mają dużo tekstu nad pulpitem. */
        fun window(settings: LauncherSettings, lightWallpaper: Boolean, wallpaper: Color, boost: Float): Color =
            Sheet.copy(
                alpha = if (lightWallpaper) {
                    0.38f + 0.28f * settings.glassClarity + boost
                } else {
                    0.66f + 0.14f * settings.glassClarity - 0.08f * brightness(wallpaper) + boost
                }
            )

        private fun brightness(color: Color): Float = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    }
}

/**
 * Bieżący motyw dla miejsc bez dostępu do palety (stałe kolory, modyfikatory).
 * To stan Compose: odczyt w kompozycji lub przy rysowaniu odświeża się po zmianie motywu.
 */
object ActiveTheme {
    var tonal by mutableStateOf<PaletteTokens?>(null)
        internal set
    var classic by mutableStateOf<ClassicTokens?>(null)
        internal set

    /** Jasna wersja Szkła; null w ciemnej i w pozostałych motywach. */
    var lightGlass by mutableStateOf<LightGlassTokens?>(null)
        internal set

    /** Jasna tapeta: podpisy ikon leżące wprost na niej mogą być ciemne. */
    var lightWallpaper by mutableStateOf(false)
        internal set

    /** Szkło kart leży na kopii zdjęcia z launchera, a nie na samej tapecie. */
    var glassOverPhoto by mutableStateOf(false)
        internal set

    /** Czy treść jest ciemna: tak jest w jasnej wersji każdego motywu. */
    val isLight: Boolean get() = tonal?.isLight ?: classic?.isLight ?: hasDarkInkGlass

    /** Jasne Szkło: ciemny tekst na mlecznej karcie. */
    val hasDarkInkGlass: Boolean get() = lightGlass != null

    /** Motyw bez szkła: wyłącza szron i obwódki. Efekt 3D zostaje osobnym wyborem. */
    val isFlat: Boolean get() = tonal != null || classic != null

    /** O ile tapeta osłabia kontrast kart: ciemne karty na jasnej, jasne na ciemnej. 0 = wcale. */
    val fade: Float
        get() = lightGlass?.fade
            ?: when {
                // Nietknięte zdjęcie bywa miejscami jasne, więc opisy też muszą być prawie białe.
                !isFlat && glassOverPhoto -> 0.5f
                isLight == lightWallpaper -> 0f
                // Ciemne Szkło na jasnej tapecie: przygaszone opisy muszą być prawie białe.
                !isFlat -> 0.5f
                else -> 1f - (tonal?.cardOpacity ?: classic?.cardOpacity ?: 1f)
            }

    /** Kolor akcentu motywu albo dotychczasowy odcień Płynne szkło. */
    fun accentOr(glassColor: Color): Color =
        (tonal?.primary ?: classic?.accent)?.let { if (isLight) LiquidColors.deepen(it, fade) else it }
            ?: if (hasDarkInkGlass) LightGlassTokens.Accent else glassColor

    fun cardRadiusOr(glassRadiusDp: Float): Float = when {
        classic != null -> ClassicTokens.CARD_RADIUS
        else -> tonal?.cardRadiusDp ?: glassRadiusDp
    }
}

/** Czy styl i kształt ikon ustala motyw, a nie wybór wybrany w ustawieniach ikon. */
val LauncherSettings.hasThemedIcons: Boolean
    get() = themeStyle != ThemeStyle.GLASS && themeIconsEnabled

/** Styl, dla którego trzeba wczytać warianty ikon. */
val LauncherSettings.effectiveIconStyle: IconStyle
    get() = when {
        !hasThemedIcons -> iconStyle
        themeStyle == ThemeStyle.PALETTE -> IconStyle.TINTED
        else -> IconStyle.COLOR
    }

/**
 * Ustawienia do rysowania w bieżącym motywie. Nigdy ich nie zapisuj: wybory użytkownika dla
 * Płynne szkło (styl i kształt ikon, pryzmat) mają wrócić po przełączeniu motywu z powrotem.
 */
fun LauncherSettings.forRendering(): LauncherSettings = when (themeStyle) {
    ThemeStyle.GLASS -> this
    ThemeStyle.PALETTE -> copy(
        prismGlassEnabled = false,
        iconStyle = effectiveIconStyle,
        iconShape = if (hasThemedIcons) IconShapeOption.ROUND else iconShape,
        tintStrength = if (hasThemedIcons) 1f else tintStrength
    )
    ThemeStyle.CLASSIC -> copy(
        prismGlassEnabled = false,
        iconStyle = effectiveIconStyle,
        iconShape = if (hasThemedIcons) IconShapeOption.ROUNDED else iconShape
    )
}

/** Wybór jasnej wersji jest wspólny dla wszystkich motywów. */
fun LauncherSettings.wantsLightTheme(systemIsDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.LIGHT -> true
    ThemeMode.DARK -> false
    ThemeMode.SYSTEM -> !systemIsDark
}

/**
 * Przezroczyste szkło pokazuje samo zdjęcie, więc to ono wybiera kolor napisów. Na ciemniejszym zdjęciu ciemny tekst
 * wymagałby mleka na karcie, dlatego „Jak system” daje wtedy białe napisy także w dzień.
 */
internal fun LauncherSettings.photoWantsWhiteInk(ownPhoto: Boolean, lightWallpaper: Boolean): Boolean =
    themeStyle == ThemeStyle.GLASS && themeMode == ThemeMode.SYSTEM && ownPhoto && !lightWallpaper

private fun paletteTokensFor(
    context: Context,
    settings: LauncherSettings,
    wallpaper: WallpaperGlassPalette,
    light: Boolean
): PaletteTokens {
    val base = when {
        !settings.paletteFromWallpaper -> if (light) PaletteTokens.BaselineLight else PaletteTokens.Baseline
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> try {
            PaletteTokens.fromScheme(
                if (light) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context),
                light
            )
        } catch (e: Exception) {
            Log.w("Nivert/Theme", "Brak kolorów systemowych, używam koloru tapety", e)
            PaletteTokens.fromSeed(wallpaper.primaryTint, light)
        }
        else -> PaletteTokens.fromSeed(wallpaper.primaryTint, light)
    }
    return base.copy(cardRadiusDp = settings.paletteCardRadius, cardOpacity = settings.cardOpacity)
}

/** Dokłada kolory motywu do palety tapety i ustawia [ActiveTheme]. Wołane raz, w StartScreen. */
@Composable
fun rememberThemedPalette(
    wallpaper: WallpaperGlassPalette,
    settings: LauncherSettings,
    /** Szkło leży na zdjęciu wybranym w Nivert. */
    ownPhoto: Boolean = false
): WallpaperGlassPalette {
    val context = LocalContext.current
    // Po zmianie tapety system podmienia zasoby kolorów i zgłasza nową konfigurację.
    val configuration = LocalConfiguration.current
    val themed = remember(
        wallpaper,
        configuration,
        settings.themeStyle,
        settings.themeMode,
        settings.paletteFromWallpaper,
        settings.paletteCardRadius,
        settings.classicBlurEnabled,
        settings.cardOpacity,
        settings.glassDarkness,
        ownPhoto
    ) {
        val systemIsDark =
            configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val light = settings.wantsLightTheme(systemIsDark) && !settings.photoWantsWhiteInk(ownPhoto, wallpaper.isLightWallpaper)
        when (settings.themeStyle) {
            ThemeStyle.GLASS -> if (light) {
                wallpaper.copy(lightGlass = LightGlassTokens.of(settings, wallpaper.isLightWallpaper, wallpaper.primaryTint))
            } else {
                wallpaper
            }
            ThemeStyle.PALETTE -> wallpaper.copy(tonal = paletteTokensFor(context, settings, wallpaper, light))
            ThemeStyle.CLASSIC -> wallpaper.copy(
                classic = ClassicTokens(
                    cardOpacity = settings.cardOpacity,
                    blurBehind = settings.classicBlurEnabled,
                    isLight = light,
                    lightWallpaper = wallpaper.isLightWallpaper
                )
            )
        }
    }
    SideEffect {
        ActiveTheme.tonal = themed.tonal
        ActiveTheme.classic = themed.classic
        ActiveTheme.lightGlass = themed.lightGlass
        ActiveTheme.lightWallpaper = themed.isLightWallpaper
    }
    return themed
}
