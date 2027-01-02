package app.nivert.launcher

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Kontrolki, które w motywie „Paleta” mają inny kształt niż w „Płynnym szkle”.

/** Wysokość paska wyszukiwania pod dockiem i odstęp nad nim. */
internal val MATERIAL_SEARCH_BAR_HEIGHT = 54.dp
internal val MATERIAL_SEARCH_BAR_GAP = 8.dp

/** Pełny pasek „Szukaj” pod dockiem: stuknięcie otwiera Search, przytrzymanie menu ekranu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PaletteSearchBar(
    colors: PaletteTokens,
    enabled: Boolean,
    onOpenSearch: () -> Unit,
    onOpenScreenMenu: (Rect?) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val anchor = rememberLayoutAnchor()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = MATERIAL_SEARCH_BAR_GAP)
            .fillMaxWidth()
            .height(MATERIAL_SEARCH_BAR_HEIGHT)
            .then(anchor.modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(50))
            .background(colors.searchBar)
            .combinedClickable(
                enabled = enabled,
                onClickLabel = str(R.string.search),
                onLongClickLabel = str(R.string.screen_menu),
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenScreenMenu(anchor.bounds)
                },
                onClick = onOpenSearch
            )
            .padding(horizontal = 20.dp)
    ) {
        LiquidIcon(kind = LiquidIconKind.SEARCH, size = 20.dp, tint = colors.primary, strokeWidthDp = 2.dp)
        Text(text = str(R.string.search), color = colors.onSurfaceVariant, fontSize = 16.sp)
    }
}

@Composable
internal fun PaletteSwitch(
    colors: PaletteTokens,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)
    val thumbSize by animateDpAsState(if (checked) 24.dp else 16.dp, motion, label = "m3SwitchThumb")
    val thumbCenter by animateDpAsState(if (checked) 36.dp else 16.dp, motion, label = "m3SwitchCenter")
    val track by animateColorAsState(
        if (checked) colors.primary else colors.surfaceContainerHighest,
        label = "m3SwitchTrack"
    )
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(RoundedCornerShape(50))
            .background(track)
            .then(if (checked) Modifier else Modifier.border(2.dp, colors.outline, RoundedCornerShape(50)))
            .silentClick(onToggle)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbCenter - thumbSize / 2)
                .size(thumbSize)
                .clip(CircleShape)
                .background(if (checked) colors.onPrimary else colors.outline)
        )
    }
}

/** Wygląd suwaka M3: gruba ścieżka z przerwą wokół pionowego uchwytu. Gesty obsługuje GlassSlider. */
@Composable
internal fun PaletteSliderTrack(colors: PaletteTokens, fraction: Float, isDragging: Boolean) {
    val handleWidth by animateDpAsState(if (isDragging) 2.dp else 4.dp, label = "m3SliderHandle")
    Canvas(modifier = Modifier.fillMaxSize()) {
        val trackHeight = 16.dp.toPx()
        val handle = handleWidth.toPx()
        val gap = 6.dp.toPx()
        val top = (size.height - trackHeight) / 2f
        val center = handle / 2f + (size.width - handle) * fraction
        val radius = CornerRadius(trackHeight / 2f)
        val activeWidth = center - handle / 2f - gap
        if (activeWidth > 0f) {
            drawRoundRect(colors.primary, Offset(0f, top), Size(activeWidth, trackHeight), radius)
        }
        val inactiveStart = center + handle / 2f + gap
        if (inactiveStart < size.width) {
            drawRoundRect(
                colors.secondaryContainer,
                Offset(inactiveStart, top),
                Size(size.width - inactiveStart, trackHeight),
                radius
            )
        }
        drawRoundRect(
            colors.primary,
            Offset(center - handle / 2f, 0f),
            Size(handle, size.height),
            CornerRadius(handle / 2f)
        )
    }
}

/** Karta wyboru motywu z miniaturą pulpitu. Kolory miniatury są stałe, żeby pokazać wszystkie motywy naraz. */
@Composable
internal fun ThemePreviewCard(
    style: ThemeStyle,
    tonalColors: PaletteTokens,
    light: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Kolory podpisu i zaznaczenia: przewodnik stoi na ciemnym tle w każdym motywie. */
    ink: Color = LiquidColors.Ink,
    accent: Color = SettingsTokens.Accent,
    /** Niska karta do panelu na pulpicie, pod którym ma być widać jak najwięcej ikon. */
    low: Boolean = false
) {
    val isGlass = style == ThemeStyle.GLASS
    val isPalette = style == ThemeStyle.PALETTE
    val classic = remember(light) { ClassicTokens(isLight = light) }
    val glassCard = Color.White.copy(alpha = if (light) 0.66f else 0.22f)
    val card = when (style) {
        ThemeStyle.GLASS -> glassCard
        ThemeStyle.PALETTE -> tonalColors.card
        ThemeStyle.CLASSIC -> classic.group
    }
    val accentCard: Brush = when (style) {
        ThemeStyle.GLASS -> SolidColor(glassCard)
        ThemeStyle.PALETTE -> SolidColor(tonalColors.accentCard)
        ThemeStyle.CLASSIC -> classic.weather
    }
    val dock = if (style == ThemeStyle.CLASSIC) classic.dock else card
    val cardShape = RoundedCornerShape(if (isPalette) 11.dp else 9.dp)
    val glassBorder = if (isGlass) Color.White.copy(alpha = 0.45f) else Color.Transparent
    val iconShape = if (isPalette) CircleShape else RoundedCornerShape(5.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = if (selected) 2.dp else 0.8.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.20f),
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 10.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(if (low) 6.dp else 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (low) 84.dp else 138.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(listOf(Color(0xFF5A35C8), Color(0xFF146A78), Color(0xFF8E3565)))
                )
                .padding(if (low) 8.dp else 9.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(if (low) 24.dp else 38.dp)) {
                listOf(accentCard, SolidColor(card)).forEach { brush ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(cardShape)
                            .background(brush)
                            .border(0.8.dp, glassBorder, cardShape)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                val appColors = listOf(Color(0xFF2FA866), Color(0xFFE0568A), Color(0xFF2B7DE9))
                appColors.forEach { color ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(if (low) 14.dp else 20.dp)
                            .clip(iconShape)
                            .background(if (isPalette) tonalColors.iconContainer else color)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (low) 5.dp else 7.dp)
                                .clip(CircleShape)
                                .background(if (isPalette) tonalColors.iconGlyph else Color.White)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (low) 14.dp else if (isPalette) 18.dp else 26.dp)
                    .clip(if (isPalette) RoundedCornerShape(50) else cardShape)
                    .background(dock)
                    .border(0.8.dp, glassBorder, if (isPalette) RoundedCornerShape(50) else cardShape)
            )
        }
        Text(
            text = style.label,
            color = ink,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
        if (!low) Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(20.dp)
                .border(2.dp, if (selected) accent else ink.copy(alpha = 0.40f), CircleShape)
        ) {
            if (selected) Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(accent))
        }
    }
}
