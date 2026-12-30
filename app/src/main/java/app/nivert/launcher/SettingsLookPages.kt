package app.nivert.launcher

import android.os.Build
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// Ustawienia: jak wygląda i jak się rusza pulpit.

@Composable
internal fun LookPage(dialogState: SettingsDialogState, actions: SettingsDialogActions, onNavigate: (SettingsRoute) -> Unit) {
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

    SettingsGroup(header = str(R.string.brightness), footer = str(R.string.follow_system_switches_the_theme_together)) {
        SettingsSegmentedRow(
            options = ThemeMode.entries.map { it.label },
            selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
            onSelect = { index -> onUpdateSettings(settings.copy(themeMode = ThemeMode.entries[index])) }
        )
    }
    if (settings.themeStyle == ThemeStyle.GLASS) {
        GlassGroup(settings, onUpdateSettings)
        if (lensSupported() && settings.liquidLensEnabled) WallpaperLensGroup(settings, actions)
        SettingsGroup(footer = str(R.string.presets_explained)) {
            SettingsNavRow(
                label = str(R.string.presets),
                value = currentPresetName(settings, dialogState.customPresets),
                onClick = { onNavigate(SettingsRoute.PRESETS) }
            )
        }
    } else {
        FlatThemeGroup(settings, onUpdateSettings)
    }
    if (lensSupported()) WallpaperDepthGroup(settings, actions)
}

/** Motywy bez szkła: krycie kart i to, co ma tylko jeden z nich. */
@Composable
private fun FlatThemeGroup(settings: LauncherSettings, onUpdateSettings: (LauncherSettings) -> Unit) {
    SettingsGroup(header = str(R.string.only_in_this_theme), footer = str(R.string.opacity_applies_to_widgets_the_dock).trim()) {
        SettingsSliderRow(
            label = str(R.string.card_opacity),
            valueText = { "${(it * 100).roundToInt()}%" },
            value = settings.cardOpacity,
            valueRange = MIN_CARD_OPACITY..1f,
            onValueChange = { onUpdateSettings(settings.copy(cardOpacity = (it * 100).roundToInt() / 100f)) }
        )
        if (settings.themeStyle == ThemeStyle.PALETTE) {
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
        } else {
            SettingsToggleRow(
                label = str(R.string.blurred_background_under_windows),
                checked = settings.classicBlurEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(classicBlurEnabled = it)) }
            )
        }
    }
}

@Composable
private fun GlassGroup(settings: LauncherSettings, onUpdateSettings: (LauncherSettings) -> Unit) {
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
        if (lensSupported()) {
            SettingsToggleRow(
                label = str(R.string.lens),
                subtitle = str(R.string.the_edges_of_the_glass_bend),
                checked = settings.liquidLensEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(liquidLensEnabled = it)) }
            )
        }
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

/** Tapeta z głębią. Potrzebuje zdjęcia wybranego w Nivert, bo tapety systemu launcher nie może odczytać. */
@Composable
internal fun WallpaperDepthGroup(settings: LauncherSettings, actions: SettingsDialogActions) {
    val status by DepthWallpaper.status.collectAsStateWithLifecycle()
    val isLight = settings.isLight(rememberPowerSaveMode().value)
    val mode = settings.wallpaperDepth
    val now = status
    SettingsGroup(
        header = str(R.string.wallpaper_depth),
        footer = when {
            mode == WallpaperDepth.STILL -> mode.about
            isLight || !motionAllowed() -> str(R.string.wallpaper_depth_paused)
            now is DepthWallpaper.Status.NeedsPhoto -> str(R.string.wallpaper_depth_needs_photo)
            now is DepthWallpaper.Status.Preparing -> str(R.string.wallpaper_depth_preparing)
            mode == WallpaperDepth.FULL && now is DepthWallpaper.Status.Ready && now.photo.front == null -> str(R.string.wallpaper_depth_no_subject)
            else -> mode.about
        }
    ) {
        SettingsSegmentedRow(
            options = WallpaperDepth.entries.map { it.label },
            selectedIndex = mode.ordinal,
            onSelect = { index -> actions.onUpdateSettings(settings.copy(wallpaperDepth = WallpaperDepth.entries[index])) }
        )
        if (mode != WallpaperDepth.STILL) {
            SettingsNavRow(
                label = str(R.string.wallpaper_photo),
                value = str(if (now is DepthWallpaper.Status.NeedsPhoto) R.string.choose else R.string.change),
                onClick = actions.onPickGlassWallpaper
            )
        }
    }
    if (mode != WallpaperDepth.STILL && now is DepthWallpaper.Status.Ready) {
        val context = LocalContext.current
        var onLock by remember { mutableStateOf(LockWallpaper.onLock(context)) }
        LifecycleResumeEffect(Unit) {
            onLock = LockWallpaper.onLock(context)
            onPauseOrDispose {}
        }
        SettingsGroup(
            footer = str(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) R.string.lock_wallpaper_how else R.string.lock_wallpaper_how_both)
        ) {
            SettingsNavRow(
                label = str(R.string.lock_wallpaper),
                value = str(if (onLock) R.string.lock_wallpaper_on else R.string.lock_wallpaper_set),
                onClick = { LockWallpaper.openPreview(context) }
            )
        }
    }
}

@Composable
internal fun PresetsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    var showSavePreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val builtInPresets = remember { builtInAppearancePresets() }
    val currentName = currentPresetName(settings, dialogState.customPresets)

    SettingsGroup(footer = str(R.string.presets_explained)) {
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
internal fun IconsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions, onNavigate: (SettingsRoute) -> Unit) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    val glassPalette = LocalGlassPalette.current
    val pack = dialogState.installedIconPacks.firstOrNull { it.packageName == settings.iconPackPackage }

    SettingsGroup {
        SettingsNavRow(
            label = str(R.string.icon_pack),
            value = pack?.label ?: str(R.string.system),
            onClick = { onNavigate(SettingsRoute.PACKS) }
        )
    }

    if (settings.themeStyle != ThemeStyle.GLASS) {
        SettingsGroup(footer = if (settings.hasThemedIcons) str(R.string.icon_style_and_shape_are_now) else str(R.string.icons_you_set_by_hand_keep)) {
            SettingsToggleRow(
                label = str(R.string.change_icons_with_the_theme),
                subtitle = str(if (settings.themeStyle == ThemeStyle.PALETTE) R.string.round_in_palette_colours else R.string.rounded_squares_in_full_colour),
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

    val gridOptions = listOf(4, 5)
    SettingsGroup(header = str(R.string.grid_layout), footer = strCount(R.plurals.grid_size, settings.gridCols)) {
        SettingsSegmentedRow(
            options = gridOptions.map { "$it×6" },
            selectedIndex = gridOptions.indexOf(settings.gridCols).coerceAtLeast(0),
            onSelect = { index -> onUpdateSettings(settings.copy(gridCols = gridOptions[index])) }
        )
        SettingsToggleRow(
            label = str(R.string.labels_under_icons),
            checked = settings.showLabels,
            onCheckedChange = { onUpdateSettings(settings.copy(showLabels = it)) }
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
internal fun PacksPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val onUpdateSettings = actions.onUpdateSettings
    val packs = dialogState.installedIconPacks
    SettingsGroup(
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
}
