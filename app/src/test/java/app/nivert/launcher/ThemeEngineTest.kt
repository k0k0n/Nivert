package app.nivert.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeEngineTest {
    private fun contrast(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /** Szara paleta systemu ma w ciemnej wersji jasny kontener. Karta pogody i wyspa były wtedy jasne pod białym napisem. */
    @Test
    fun accentCardStaysDarkInTheGreyPalette() {
        val grey = PaletteTokens.Baseline.copy(primaryContainer = Color(0xFFD4D4D4), onPrimaryContainer = Color.Black)
        assertTrue(contrast(Color.White, grey.accentCard) >= 7f)
        assertTrue(contrast(Color.White, grey.copy(cardOpacity = DEFAULT_CARD_OPACITY).desktopAccentCard.compositeOver(Color.White)) >= 4.5f)
        assertEquals("zwykłe kolory bez zmian", PaletteTokens.Baseline.primaryContainer, PaletteTokens.Baseline.accentCard)
        assertEquals(PaletteTokens.BaselineLight.primaryContainer, PaletteTokens.BaselineLight.accentCard)
    }

    @Test
    fun liquidGlassIsDefaultAndPassesSettingsThrough() {
        val settings = LauncherSettings(iconStyle = IconStyle.DARK, depth3DMode = Depth3DMode.SUBTLE)
        assertEquals(ThemeStyle.GLASS, settings.themeStyle)
        assertSame(settings, settings.forRendering())
        assertEquals(IconStyle.DARK, settings.effectiveIconStyle)
        assertFalse(settings.hasThemedIcons)
        assertEquals(Color(0xFF7BE0FF), LiquidColors.Accent)
        assertEquals(Color(0xFFFF8A95), LiquidColors.Danger)
    }

    @Test
    fun paletteRendersThemedIconsWithoutTouchingSavedChoices() {
        val saved = LauncherSettings(
            themeStyle = ThemeStyle.PALETTE,
            iconStyle = IconStyle.GLASS,
            iconShape = IconShapeOption.SQUARE,
            depth3DMode = Depth3DMode.STRONG
        )
        val drawn = saved.forRendering()
        assertEquals(Depth3DMode.STRONG, drawn.depth3DMode)
        assertFalse(drawn.prismGlassEnabled)
        assertEquals(IconStyle.TINTED, drawn.iconStyle)
        assertEquals(IconShapeOption.ROUND, drawn.iconShape)
        // Powrót do Płynne szkło oddaje dokładnie poprzedni wygląd.
        assertEquals(saved.copy(themeStyle = ThemeStyle.GLASS), saved.copy(themeStyle = ThemeStyle.GLASS).forRendering())
        assertEquals(IconStyle.GLASS, saved.iconStyle)
    }

    @Test
    fun paletteKeepsUserIconsWhenThemedIconsAreOff() {
        val drawn = LauncherSettings(
            themeStyle = ThemeStyle.PALETTE,
            themeIconsEnabled = false,
            iconStyle = IconStyle.COLOR,
            iconShape = IconShapeOption.SQUIRCLE
        ).forRendering()
        assertEquals(IconStyle.COLOR, drawn.iconStyle)
        assertEquals(IconShapeOption.SQUIRCLE, drawn.iconShape)
        assertEquals(Depth3DMode.STRONG, drawn.depth3DMode)
    }

    @Test
    fun classicUsesFullColorRoundedIconsAndKeepsSavedChoices() {
        val saved = LauncherSettings(
            themeStyle = ThemeStyle.CLASSIC,
            iconStyle = IconStyle.TINTED,
            iconShape = IconShapeOption.TEARDROP
        )
        val drawn = saved.forRendering()
        assertEquals(IconStyle.COLOR, drawn.iconStyle)
        assertEquals(IconShapeOption.ROUNDED, drawn.iconShape)
        assertEquals(Depth3DMode.STRONG, drawn.depth3DMode)
        assertEquals(IconStyle.TINTED, saved.copy(themeIconsEnabled = false).forRendering().iconStyle)
        assertEquals(IconStyle.TINTED, saved.copy(themeStyle = ThemeStyle.GLASS).forRendering().iconStyle)
    }

    @Test
    fun classicStaysReadableEvenOnWhiteWallpaper() {
        val t = ClassicTokens(cardOpacity = MIN_CARD_OPACITY)
        listOf(t.card, t.dock).forEach { surface ->
            assertTrue(contrast(Color.White, surface.compositeOver(Color.White)) >= 4.5f)
        }
        ClassicTokens.WeatherColors.forEach { assertTrue(contrast(Color.White, it) >= 4.5f) }
        listOf(t.accent, t.danger).forEach { assertTrue(contrast(it, t.elevated) >= 4.5f) }
    }

    @Test
    fun lightVersionFollowsTheChoiceInEveryTheme() {
        val light = LauncherSettings(themeMode = ThemeMode.LIGHT)
        assertEquals(true, light.wantsLightTheme(systemIsDark = true))
        assertEquals(false, light.copy(themeMode = ThemeMode.DARK).wantsLightTheme(systemIsDark = false))
        assertEquals(true, light.copy(themeStyle = ThemeStyle.CLASSIC).wantsLightTheme(systemIsDark = true))
        val system = light.copy(themeStyle = ThemeStyle.PALETTE, themeMode = ThemeMode.SYSTEM)
        assertEquals(true, system.wantsLightTheme(systemIsDark = false))
        assertEquals(false, system.wantsLightTheme(systemIsDark = true))
        // Bez wyboru w ustawieniach motyw idzie za systemem.
        val untouched = LauncherSettings(themeStyle = ThemeStyle.CLASSIC)
        assertEquals(true, untouched.wantsLightTheme(systemIsDark = false))
        assertEquals(false, untouched.wantsLightTheme(systemIsDark = true))
    }

    @Test
    fun lightGlassStaysReadableOnAnyWallpaper() {
        val grays = listOf(0f, 0.15f, 0.35f, 0.5f, 0.64f).map { false to Color(it, it, it) } +
            listOf(0.6f, 0.8f, 1f).map { true to Color(it, it, it) }
        listOf(0f, 0.4f, 1f).forEach { clarity ->
            val settings = LauncherSettings().withGlassClarity(clarity)
            grays.forEach { (lightWallpaper, wallpaper) ->
                val glass = LightGlassTokens.of(settings, lightWallpaper, wallpaper)
                ActiveTheme.lightGlass = glass
                ActiveTheme.lightWallpaper = lightWallpaper
                try {
                    val palette = WallpaperGlassPalette(primaryTint = wallpaper, isLightWallpaper = lightWallpaper, lightGlass = glass)
                    // Bez połysku, który kartę tylko rozjaśnia: gorszy przypadek dla ciemnego tekstu.
                    val card = palette.widgetBackdropColor(settings).compositeOver(wallpaper)
                    val name = "$clarity $wallpaper"
                    assertEquals(LightGlassTokens.Ink, LiquidColors.Ink)
                    assertTrue("tekst $name", contrast(LiquidColors.Ink, card) >= 4.5f)
                    assertTrue("opis $name", contrast(LiquidColors.ink(0.62f).compositeOver(card), card) >= 3f)
                    assertTrue("akcent $name", contrast(LiquidColors.AccentText, card) >= 3f)
                    // Okna, np. wyszukiwarka i ustawienia: ten sam kolor tekstu co na kartach.
                    val window = palette.overlaySurfaceColor(settings).compositeOver(wallpaper)
                    assertTrue("okno $name", contrast(LiquidColors.Ink, window) >= 4.5f)
                    assertTrue("opis w oknie $name", contrast(LiquidColors.ink(0.62f).compositeOver(window), window) >= 3f)
                } finally {
                    ActiveTheme.lightGlass = null
                    ActiveTheme.lightWallpaper = false
                }
            }
        }
    }

    @Test
    fun lightGlassLetsWallpaperThroughMoreThanMat() {
        val settings = LauncherSettings()
        listOf(false to Color(0xFF1B2A55), true to Color(0xFFCDBCFF)).forEach { (lightWallpaper, wallpaper) ->
            assertTrue(LightGlassTokens.of(settings, lightWallpaper, wallpaper).card.alpha <= if (lightWallpaper) 0.45f else 0.66f)
            // Okna nie mogą być białą taflą.
            val window = LightGlassTokens.window(settings, lightWallpaper, wallpaper, 0.06f)
            assertTrue(window.alpha <= if (lightWallpaper) 0.72f else 0.80f)
        }
    }

    @Test
    fun darkGlassKeepsDarkCards() {
        // Ciemne szkło rysuje się tak jak dotąd.
        val dark = WallpaperGlassPalette().widgetBackdropColor(LauncherSettings())
        assertTrue(dark.luminance() < 0.1f)
    }

    @Test
    fun darkGlassStaysClearOnLightWallpaperAndShadesOnlyItsText() {
        val card = WallpaperGlassPalette(primaryTint = Color.White, isLightWallpaper = true).widgetBackdropColor(LauncherSettings())
        assertTrue("szkło ma zostać przezroczyste: ${card.alpha}", card.alpha <= 0.45f)
        fun needed(light: Boolean = false, flat: Boolean = false, wallpaper: Boolean = true, copy: Boolean = false) =
            InkShade.needed(light, flat, wallpaper, copy)
        assertTrue(needed())
        assertFalse("jasny motyw ma ciemny tekst", needed(light = true))
        assertTrue("jasny motyw nad kopią ciemnego zdjęcia", needed(light = true, wallpaper = false, copy = true))
        assertFalse("bez kopii karta sama jest jasna", needed(light = true, wallpaper = false))
        assertFalse("Paleta i Klasyczny mają kryjące karty", needed(flat = true))
        assertFalse("ciemna tapeta", needed(wallpaper = false))
        assertTrue("czyste szkło pokazuje nietknięte zdjęcie", needed(wallpaper = false, copy = true))
        assertFalse("Paleta nad zdjęciem", needed(flat = true, copy = true))
    }

    @Test
    fun ownDarkPhotoPicksWhiteInkOnlyWhenTheThemeIsAutomatic() {
        val auto = LauncherSettings()
        assertTrue(auto.photoWantsWhiteInk(ownPhoto = true, lightWallpaper = false))
        assertFalse("jasne zdjęcie", auto.photoWantsWhiteInk(ownPhoto = true, lightWallpaper = true))
        assertFalse("zwykła tapeta", auto.photoWantsWhiteInk(ownPhoto = false, lightWallpaper = false))
        assertFalse("wybór użytkownika", auto.copy(themeMode = ThemeMode.LIGHT).photoWantsWhiteInk(true, false))
        assertFalse("inny motyw", auto.copy(themeStyle = ThemeStyle.PALETTE).photoWantsWhiteInk(true, false))
    }

    @Test
    fun sidePagesOverPhotoStayReadableOnBlack() {
        LightGlassTokens.sidePage(overPhoto = true).forEach {
            assertTrue(contrast(LightGlassTokens.Ink, it.compositeOver(Color.Black)) >= 4.5f)
        }
    }

    @Test
    fun textGlowIsAPlainShadowOnlyWhereContrastNeedsIt() {
        try {
            ActiveTheme.lightWallpaper = false
            assertEquals(null, InkShade.shadow)
            ActiveTheme.lightGlass = LightGlassTokens.of(LauncherSettings(), false, Color(0xFF8A6A48))
            assertEquals("bez zdjęcia karta sama jest jasna", null, InkShade.shadow)
            ActiveTheme.glassOverPhoto = true
            assertTrue(InkShade.shadow!!.color.luminance() > 0.9f)
            assertEquals(InkShade.shadow, GlassStyle.labelShadow)
        } finally {
            ActiveTheme.lightGlass = null
            ActiveTheme.glassOverPhoto = false
        }
    }

    @Test
    fun labelsFollowTheWallpaperNotTheTheme() {
        try {
            ActiveTheme.lightWallpaper = true
            assertTrue(contrast(LiquidColors.WallpaperInk, Color(0.66f, 0.66f, 0.66f)) >= 4.5f)
            ActiveTheme.lightWallpaper = false
            assertEquals(Color.White, LiquidColors.WallpaperInk)
        } finally {
            ActiveTheme.lightWallpaper = false
        }
    }

    @Test
    fun defaultOpacityKeepsTextReadableOnOppositeWallpaper() {
        val fade = 1f - DEFAULT_CARD_OPACITY
        // Ciemna karta na białej tapecie: biały i przygaszony (0,62) tekst.
        val dark = PaletteTokens.Baseline.copy(cardOpacity = DEFAULT_CARD_OPACITY)
        val darkCard = dark.desktopCard.compositeOver(Color.White)
        val dimmed = Color.White.copy(alpha = LiquidColors.fadedInkAlpha(0.62f, fade)).compositeOver(darkCard)
        assertTrue(contrast(Color.White, darkCard) >= 7f)
        assertTrue(contrast(dimmed, darkCard) >= 4.5f)
        assertTrue(contrast(Color.White, dark.desktopAccentCard.compositeOver(Color.White)) >= 4.5f)
        ClassicTokens(cardOpacity = DEFAULT_CARD_OPACITY, lightWallpaper = true).weatherColors.forEach {
            assertTrue(contrast(Color.White, it.compositeOver(Color.White)) >= 4.5f)
        }
        // Jasna karta na czarnej tapecie: kolorowe teksty.
        val light = PaletteTokens.BaselineLight.copy(cardOpacity = DEFAULT_CARD_OPACITY)
        val lightCard = light.desktopCard.compositeOver(Color.Black)
        listOf(light.primary, LiquidColors.LightSuccess, LiquidColors.LightWarning, LiquidColors.LightPurple).forEach {
            assertTrue(contrast(LiquidColors.deepen(it, fade), lightCard) >= 4.5f)
        }
        // Przy pełnym kryciu nic się nie zmienia.
        assertEquals(0.62f, LiquidColors.fadedInkAlpha(0.62f, 0f))
        assertEquals(light.primary, LiquidColors.deepen(light.primary, 0f))
    }

    @Test
    fun lightThemesKeepTextReadable() {
        val ink = Color(0xFF1C1C1E)
        val classic = ClassicTokens(cardOpacity = MIN_CARD_OPACITY, isLight = true)
        // Najgorszy przypadek: przezroczysta karta na czarnej tapecie.
        listOf(classic.card, classic.dock).forEach {
            assertTrue(contrast(ink, it.compositeOver(Color.Black)) >= 4.5f)
        }
        val seeds = listOf(Color(0xFF2E7D32), Color(0xFFFFEB3B), Color(0xFF1565C0), Color(0xFFE53935), Color(0xFF808080))
        val palettes = seeds.map { PaletteTokens.fromSeed(it, light = true) } + PaletteTokens.BaselineLight
        val statusColors = listOf(LiquidColors.LightSuccess, LiquidColors.LightWarning, LiquidColors.LightPurple)
        palettes.forEach { p ->
            assertTrue(contrast(p.onSurface, p.card) >= 7f)
            assertTrue(contrast(p.onSurface, p.primaryContainer) >= 7f)
            assertTrue(contrast(p.onSurfaceVariant, p.card) >= 4.5f)
            assertTrue(contrast(p.primary, p.card) >= 4.5f)
            assertTrue(contrast(p.onPrimary, p.primary) >= 4.5f)
            assertTrue(contrast(p.onPrimaryContainer, p.primaryContainer) >= 4.5f)
            // Przygaszony podpis z widżetów (krycie 0,62 w ciemnym motywie).
            val dimmed = p.onSurface.copy(alpha = LiquidColors.lightInkAlpha(0.62f)).compositeOver(p.card)
            assertTrue(contrast(dimmed, p.card) >= 4.5f)
            statusColors.forEach { assertTrue(contrast(it, p.card) >= 4.5f) }
        }
        listOf(classic.accent, classic.danger).forEach { accent ->
            listOf(classic.group, classic.page, classic.elevated).forEach { assertTrue(contrast(accent, it) >= 4.5f) }
        }
    }

    @Test
    fun palettesStayReadableForAnyWallpaperColor() {
        val seeds = (0 until 360 step 15).flatMap { hue ->
            listOf(Color.hsl(hue.toFloat(), 1f, 0.5f), Color.hsl(hue.toFloat(), 0.2f, 0.4f))
        } + listOf(Color.Black, Color.White, Color.Gray)
        (seeds.map { it to PaletteTokens.fromSeed(it) } + (Color.Unspecified to PaletteTokens.Baseline)).forEach { (seed, t) ->
            assertTrue("tekst na karcie, $seed", contrast(t.onSurface, t.surfaceContainerHigh) >= 7f)
            assertTrue("opis na karcie, $seed", contrast(t.onSurfaceVariant, t.surfaceContainerHigh) >= 4.5f)
            assertTrue("bialy na kontenerze, $seed", contrast(Color.White, t.primaryContainer) >= 4.5f)
            assertTrue("akcent na karcie, $seed", contrast(t.primary, t.surfaceContainerHigh) >= 4.5f)
            assertTrue("tekst na akcencie, $seed", contrast(t.onPrimary, t.primary) >= 4.5f)
            assertTrue("glif ikony, $seed", contrast(t.iconGlyph, t.iconContainer) >= 4.5f)
        }
    }
}
