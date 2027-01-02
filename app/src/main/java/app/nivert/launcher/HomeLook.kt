package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Motyw i ikony prosto z pulpitu. Nad panelem widać prawdziwy pulpit, więc każdą zmianę ogląda się od razu na nim. */
@Composable
internal fun StartStage.HomeLookWindow() {
    AnimatedVisibility(
        visible = showHomeLook && !anyOverlayOpen,
        enter = slideInVertically(spring(dampingRatio = 0.68f, stiffness = 320f)) { it },
        exit = slideOutVertically(tween(190)) { it } + fadeOut(tween(190))
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .silentClick { showHomeLook = false }
        ) {
            HomeLookPanel(
                settings = state.settings,
                onChange = { change ->
                    launcherViewModel.updateSettings(change)
                    // Ikony podskakują od palca, więc widać, że to one się zmieniły.
                    dockDrag.ripple = TileRipple(dockDrag.pointer, null, 2.4f, pushes = false)
                },
                onMore = {
                    settingsOpenAppearance = true
                    showSettings = true
                },
                onClose = { showHomeLook = false }
            )
        }
    }
}

/** Co można wybrać dla ikon: w Palecie i Klasycznym pierwsze są ikony zgodne z motywem (null). */
internal fun iconChoices(settings: LauncherSettings): List<IconStyle?> =
    if (settings.themeStyle == ThemeStyle.GLASS) IconStyle.entries else listOf(null) + IconStyle.entries

internal fun LauncherSettings.withIcons(style: IconStyle?): LauncherSettings = when {
    style == null -> copy(themeIconsEnabled = true)
    themeStyle == ThemeStyle.GLASS -> copy(iconStyle = style)
    else -> copy(iconStyle = style, themeIconsEnabled = false)
}

@Composable
internal fun HomeLookPanel(
    settings: LauncherSettings,
    onChange: ((LauncherSettings) -> LauncherSettings) -> Unit,
    onMore: () -> Unit,
    onClose: () -> Unit
) {
    val haptics = rememberLiquidHaptics()
    val light = ActiveTheme.isLight
    val tonal = LocalGlassPalette.current.tonal ?: if (light) PaletteTokens.BaselineLight else PaletteTokens.Baseline
    val look = settings.forRendering()
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .navigationBarsPadding()
            .padding(10.dp)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.66f).dp)
            // Pulpit pod panelem zostaje ostry, więc bez tego ikony przebijałyby przez napisy.
            .background(if (light) Color(0xB3FFFFFF) else Color(0xA60E141D), RoundedCornerShape(30.dp))
            .windowGlass(30.dp, look, rememberWindowSurface(look, densityBoost = 0.34f), register = false, dense = true)
            .keepsTaps()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(str(R.string.theme), color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            CloseCircle(onClose, size = 36.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ThemeStyle.entries.forEach { style ->
                ThemePreviewCard(
                    style = style,
                    tonalColors = tonal,
                    light = light,
                    selected = settings.themeStyle == style,
                    onClick = {
                        if (settings.themeStyle != style) {
                            haptics.confirm()
                            onChange { it.copy(themeStyle = style) }
                        }
                    },
                    modifier = Modifier.weight(1f).semantics { selected = settings.themeStyle == style },
                    low = true
                )
            }
        }
        Text(str(R.string.icons_on_home), color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        val tint = LocalGlassPalette.current.effectiveIconTintColor(settings.copy(iconStyle = IconStyle.TINTED))
        val chosen = if (settings.hasThemedIcons) null else settings.iconStyle
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            iconChoices(settings).forEach { style ->
                IconChoice(
                    label = style?.label ?: str(R.string.icons_like_theme),
                    style = style,
                    theme = settings.themeStyle,
                    tint = tint,
                    selected = chosen == style,
                    modifier = Modifier.weight(1f)
                ) {
                    if (chosen != style) {
                        haptics.confirm()
                        onChange { it.withIcons(style) }
                    }
                }
            }
        }
        if (chosen == IconStyle.TINTED) {
            SettingsToggleRow(
                label = str(R.string.colour_from_wallpaper),
                checked = settings.tintFollowWallpaper,
                onCheckedChange = { on -> onChange { it.copy(tintFollowWallpaper = on) } }
            )
            if (!settings.tintFollowWallpaper) {
                val hue = rememberHeldValue(settings.tintHue) { value -> onChange { it.copy(tintHue = value) } }
                LiquidHueSlider(hue = hue.local ?: settings.tintHue, onHueChange = hue::move)
            }
        }
        Text(
            text = str(R.string.more_look_settings),
            color = SettingsTokens.Accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onMore)
                .padding(vertical = 12.dp)
        )
    }
}

@Composable
private fun IconChoice(label: String, style: IconStyle?, theme: ThemeStyle, tint: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(shape)
            .background(if (selected) LiquidColors.ink(alpha = 0.16f) else Color.Transparent)
            .border(1.6.dp, if (selected) SettingsTokens.Accent else Color.Transparent, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 2.dp, vertical = 9.dp)
    ) {
        IconSample(style, theme, tint)
        Text(label, color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Próbka ma stałe kolory: w pamięci są tylko ikony wybranego stylu, więc z prawdziwych wszystkie próbki byłyby takie same. */
@Composable
private fun IconSample(style: IconStyle?, theme: ThemeStyle, tint: Color) {
    val round = style == null && theme == ThemeStyle.PALETTE
    val shape = RoundedCornerShape(if (round) 50 else 30)
    val (fill, glyph) = when (style ?: if (round) IconStyle.TINTED else IconStyle.COLOR) {
        IconStyle.COLOR -> Brush.verticalGradient(listOf(Color(0xFFFF8A5C), Color(0xFFE0447A))) to Color.White
        IconStyle.DARK -> Brush.verticalGradient(listOf(Color(0xFF32363F), Color(0xFF14161B))) to Color(0xFFFF7A78)
        IconStyle.GLASS -> Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x26FFFFFF))) to Color.White
        IconStyle.TINTED -> SolidColor(lerp(if (tint.luminance() < 0.3f) Color.White else Color(0xFF14161B), tint, 0.22f)) to tint
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(42.dp)
            .clip(shape)
            .background(Color(0xFF5C7C99))
            .background(fill)
            .border(1.dp, Color.White.copy(alpha = if (style == IconStyle.GLASS) 0.8f else 0.22f), shape)
    ) {
        LiquidIcon(LiquidIconKind.MUSIC_NOTE, size = 20.dp, tint = glyph)
    }
}
