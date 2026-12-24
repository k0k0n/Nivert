package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Klocki ustawień (grupy, wiersze, nawigacja) zbudowane z TEGO SAMEGO materiału
// Płynne szkło co widżety, Dock i Search: pędzel wypełnienia, szron, obwódka pryzmatu i połysk 3D
// pochodzą z LauncherSettings, więc suwaki szkła zmieniają też wygląd ustawień.

/** Materiał szkła dla grup ustawień — liczony raz w [LauncherSettingsDialog] z bieżących ustawień. */
@Immutable
data class SettingsGlass(
    val groupFill: Brush,
    val groupRim: Brush,
    val frost: Float
)

val LocalSettingsGlass = staticCompositionLocalOf<SettingsGlass?> { null }

object SettingsTokens {
    val GroupCorner = 24.dp
    private val DefaultGroupShape = RoundedCornerShape(GroupCorner)
    private val ClassicGroupShape = RoundedCornerShape(12.dp)
    val GroupShape: RoundedCornerShape get() = if (ActiveTheme.classic != null) ClassicGroupShape else DefaultGroupShape
    val RowMinHeight = 50.dp
    val LabelSize = 16.sp
    val Secondary: Color get() = LiquidColors.ink(alpha = 0.66f)
    val Header: Color get() = LiquidColors.ink(alpha = 0.64f)
    val Separator: Color get() = ActiveTheme.classic?.separator ?: LiquidColors.ink(alpha = 0.14f)
    val Accent: Color get() = LiquidColors.Accent
    /** Pod potwierdzeniem nie ma rozmycia, więc tło jest prawie pełne, w tonacji tekstu motywu. */
    val ConfirmBackdrop: Color get() = (if (ActiveTheme.isLight) LightGlassTokens.Sheet else Color(0xFF141826)).copy(alpha = 0.92f)
    val Danger: Color get() = LiquidColors.Danger

    /** Wcięcie linii między wierszami: od tekstu (16 + ikona 30 + odstęp 14). */
    val IconInset = 60.dp
    val TextInset = 16.dp

    // Kolory kafelków ikon — jedna paleta dla całych ustawień.
    val Blue = Color(0xFF0A84FF)
    val Orange = Color(0xFFFF9F0A)
    val Teal = Color(0xFF40C8E0)
    val Indigo = Color(0xFF5E5CE6)
    val Green = Color(0xFF30D158)
    val Purple = Color(0xFFBF5AF2)
    val Pink = Color(0xFFFF375F)
    val Red = Color(0xFFFF453A)
    val Gray = Color(0xFF8E8E93)
}

/** Szklana powierzchnia grupy: wypełnienie, obwódka i brzeg kropli, tak jak karty widżetów. */
@Composable
internal fun Modifier.settingsGlassSurface(glass: SettingsGlass?, shape: Shape, corner: Dp = SettingsTokens.GroupCorner): Modifier =
    glassDrop(corner).then(Modifier.settingsGlassBody(glass, shape))

private fun Modifier.settingsGlassBody(glass: SettingsGlass?, shape: Shape): Modifier {
    ActiveTheme.tonal?.let { return this.clip(shape).background(it.surfaceContainer) }
    ActiveTheme.classic?.let { return this.clip(shape).background(it.group) }
    if (glass != null && !ActiveTheme.hasDarkInkGlass) return this.clip(shape).background(DARK_GROUP).border(0.8.dp, glass.groupRim, shape)
    return if (glass == null) {
        this.clip(shape).background(LiquidColors.ink(alpha = 0.10f))
    } else {
        this.clip(shape)
            .background(Color.White.copy(alpha = 0.12f))
            .background(glass.groupFill)
            .liquidFrostGlassSurface(glass.frost)
            .border(0.8.dp, glass.groupRim, shape)
    }
}

/**
 * Grupa wierszy (inset grouped). Linie między wierszami rysuje sama grupa — wiersze nie muszą
 * wiedzieć, który jest ostatni. Każdy wiersz musi być jednym elementem układu.
 */
@Composable
fun SettingsGroup(
    header: String? = null,
    footer: String? = null,
    separatorInset: Dp = SettingsTokens.TextInset,
    content: @Composable () -> Unit
) {
    val glass = LocalSettingsGlass.current
    // Pozycje linii zapisywane przy rozmieszczaniu i czytane przy rysowaniu (ta sama klatka).
    val dividerYs = remember { mutableListOf<Int>() }
    // „Paleta”: każdy wiersz to osobna karta z odstępem 3 dp zamiast linii.
    val tonal = ActiveTheme.tonal
    val rowSpans = remember { mutableListOf<IntRange>() }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (header != null) {
            Text(
                text = if (tonal != null) header else header.uppercase(),
                color = tonal?.primary ?: SettingsTokens.Header,
                fontSize = if (tonal != null) 14.sp else 12.5.sp,
                fontWeight = if (tonal != null) FontWeight.Medium else null,
                letterSpacing = if (tonal != null) 0.1.sp else 0.4.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 7.dp)
            )
        }
        Layout(
            content = content,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (tonal != null) {
                        Modifier.clip(SettingsTokens.GroupShape)
                    } else {
                        Modifier.settingsGlassSurface(glass, SettingsTokens.GroupShape)
                    }
                )
                .drawWithContent {
                    if (tonal != null) {
                        // Zewnętrzne rogi (24 dp) robi clip grupy, wewnętrzne mają 6 dp.
                        val radius = CornerRadius(6.dp.toPx())
                        rowSpans.forEach { span ->
                            drawRoundRect(
                                color = tonal.surfaceContainer,
                                topLeft = Offset(0f, span.first.toFloat()),
                                size = Size(size.width, (span.last - span.first).toFloat()),
                                cornerRadius = radius
                            )
                        }
                        drawContent()
                        return@drawWithContent
                    }
                    drawContent()
                    val startX = separatorInset.toPx()
                    val stroke = 0.6.dp.toPx()
                    dividerYs.forEach { y ->
                        drawLine(
                            color = SettingsTokens.Separator,
                            start = Offset(startX, y.toFloat()),
                            end = Offset(size.width, y.toFloat()),
                            strokeWidth = stroke
                        )
                    }
                }
        ) { measurables, constraints ->
            val childConstraints = constraints.copy(minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val width = constraints.maxWidth
            val gap = if (tonal != null) 3.dp.roundToPx() else 0
            val visibleRows = placeables.count { it.height > 0 }
            val height = (placeables.sumOf { it.height } + gap * (visibleRows - 1).coerceAtLeast(0))
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(width, height) {
                dividerYs.clear()
                rowSpans.clear()
                var y = 0
                placeables.forEachIndexed { index, placeable ->
                    placeable.placeRelative(0, y)
                    if (placeable.height > 0) rowSpans.add(y..(y + placeable.height))
                    y += placeable.height
                    if (placeable.height > 0) y += gap
                    if (index < placeables.lastIndex && placeable.height > 0) dividerYs.add(y)
                }
            }
        }
        if (footer != null) {
            Text(
                text = footer,
                color = SettingsTokens.Header,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp)
            )
        }
    }
}

@Composable
fun SettingsIconTile(
    icon: LiquidIconKind,
    @Suppress("UNUSED_PARAMETER") color: Color = LiquidColors.Ink,
    size: Dp = 30.dp
) {
    // Ikony jak w systemowych ustawieniach Androida: monochromatyczny glif bez kolorowego kafelka.
    // Duży wariant (karta wersji) dostaje szklane kółko, żeby nie wisiał w powietrzu.
    // `color` zostaje w sygnaturze dla zgodności wywołań, ale nie barwi już ikony.
    if (size >= 44.dp) {
        val glass = LocalSettingsGlass.current
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .settingsGlassSurface(glass, CircleShape, ROUND)
        ) {
            LiquidIcon(kind = icon, size = size * 0.5f, tint = LiquidColors.Ink, strokeWidthDp = 1.8.dp)
        }
    } else {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            LiquidIcon(
                kind = icon,
                size = size * 0.8f,
                tint = LiquidColors.ink(alpha = 0.92f),
                strokeWidthDp = 1.8.dp
            )
        }
    }
}

@Composable
fun SettingsChevron(
    color: Color = LiquidColors.ink(alpha = 0.42f),
    pointsLeft: Boolean = false,
    modifier: Modifier = Modifier.size(width = 8.dp, height = 14.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        val tipX = if (pointsLeft) stroke / 2 else w - stroke / 2
        val baseX = if (pointsLeft) w - stroke / 2 else stroke / 2
        drawLine(color, Offset(baseX, stroke / 2), Offset(tipX, h / 2), stroke, StrokeCap.Round)
        drawLine(color, Offset(tipX, h / 2), Offset(baseX, h - stroke / 2), stroke, StrokeCap.Round)
    }
}

/** Wspólna podstawa wiersza: wysokość min. 50 dp, podświetlenie przy dotyku, opcjonalny kafelek ikony. */
@Composable
private fun SettingsRowBase(
    icon: LiquidIconKind?,
    iconColor: Color,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SettingsTokens.RowMinHeight)
            .background(if (pressed) LiquidColors.ink(alpha = 0.10f) else Color.Transparent)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(start = 16.dp, end = 14.dp, top = 7.dp, bottom = 7.dp)
    ) {
        if (icon != null) {
            SettingsIconTile(icon, iconColor)
            Spacer(modifier = Modifier.width(2.dp))
        }
        content()
    }
}

@Composable
private fun RowScope.SettingsLabels(label: String, subtitle: String?, labelColor: Color = LiquidColors.Ink) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = labelColor,
            fontSize = SettingsTokens.LabelSize,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = SettingsTokens.Secondary,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Wiersz przechodzący dalej: ikona, nazwa, wartość szarym tekstem, plakietka i strzałka ›. */
@Composable
fun SettingsNavRow(
    label: String,
    onClick: () -> Unit,
    icon: LiquidIconKind? = null,
    iconColor: Color = SettingsTokens.Gray,
    value: String? = null,
    subtitle: String? = null,
    badge: Int = 0
) {
    val haptics = rememberLiquidHaptics()
    SettingsRowBase(icon = icon, iconColor = iconColor, onClick = { haptics.tap(); onClick() }) {
        SettingsLabels(label, subtitle)
        if (badge > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                    .clip(CircleShape)
                    .background(SettingsTokens.Red)
                    .padding(horizontal = 6.dp)
            ) {
                Text(text = badge.toString(), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                color = SettingsTokens.Secondary,
                fontSize = SettingsTokens.LabelSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
        SettingsChevron()
    }
}

@Composable
fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: LiquidIconKind? = null,
    iconColor: Color = SettingsTokens.Gray,
    subtitle: String? = null
) {
    val haptics = rememberLiquidHaptics()
    SettingsRowBase(icon = icon, iconColor = iconColor, onClick = { haptics.toggle(!checked); onCheckedChange(!checked) }) {
        SettingsLabels(label, subtitle)
        GlassSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Akcja jako wiersz: niebieski tekst, a niszcząca — czerwony. */
@Composable
fun SettingsActionRow(
    label: String,
    onClick: () -> Unit,
    icon: LiquidIconKind? = null,
    iconColor: Color = SettingsTokens.Gray,
    danger: Boolean = false,
    enabled: Boolean = true,
    subtitle: String? = null
) {
    val color = when {
        !enabled -> LiquidColors.ink(alpha = 0.40f)
        danger -> SettingsTokens.Danger
        else -> SettingsTokens.Accent
    }
    val haptics = rememberLiquidHaptics()
    SettingsRowBase(icon = icon, iconColor = iconColor, onClick = { haptics.tap(); onClick() }, enabled = enabled) {
        SettingsLabels(label, subtitle, labelColor = color)
    }
}

/** Opcja z listy wyboru: ✓ przy wybranej. */
@Composable
fun SettingsCheckRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null
) {
    val haptics = rememberLiquidHaptics()
    SettingsRowBase(icon = null, iconColor = Color.Transparent, onClick = { haptics.segment(); onClick() }) {
        if (leading != null) leading()
        SettingsLabels(label, subtitle)
        if (selected) {
            LiquidIcon(kind = LiquidIconKind.CHECK, size = 18.dp, tint = SettingsTokens.Accent, strokeWidthDp = 2.4.dp)
        }
    }
}

/** Tryb pulpitu: dotknięcie włącza, a ołówek otwiera ustawienia. Obok nazwy jest napisane, co tryb zmienia. */
@Composable
internal fun SettingsModeRow(
    label: String,
    subtitle: String,
    icon: LiquidIconKind,
    selected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit
) {
    val haptics = rememberLiquidHaptics()
    val edit = str(R.string.edit_mode_of, label)
    SettingsRowBase(icon = icon, iconColor = SettingsTokens.Gray, onClick = { haptics.segment(); onSelect() }) {
        SettingsLabels(label, subtitle, labelColor = if (selected) SettingsTokens.Accent else LiquidColors.Ink)
        if (selected) {
            LiquidIcon(kind = LiquidIconKind.CHECK, size = 18.dp, tint = SettingsTokens.Accent, strokeWidthDp = 2.4.dp)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .glassDrop(ROUND, depth = ICON_RIM, layer = 1)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.10f))
                .clickable(onClickLabel = edit, role = Role.Button) { haptics.tap(); onEdit() }
                .semantics { contentDescription = edit }
        ) {
            LiquidIcon(kind = LiquidIconKind.PENCIL, size = 17.dp, tint = LiquidColors.ink(alpha = 0.90f))
        }
    }
}

/** Wiersz tylko do odczytu: nazwa i wartość. */
@Composable
fun SettingsValueRow(
    label: String,
    value: String,
    icon: LiquidIconKind? = null,
    iconColor: Color = SettingsTokens.Gray,
    valueColor: Color = SettingsTokens.Secondary
) {
    SettingsRowBase(icon = icon, iconColor = iconColor, onClick = null) {
        SettingsLabels(label, null)
        Text(
            text = value,
            color = valueColor,
            fontSize = SettingsTokens.LabelSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(max = 190.dp)
        )
    }
}

@Composable
fun SettingsSliderRow(
    label: String,
    valueText: (Float) -> String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    /** Wartość pod palcem, w każdej klatce: tylko do podglądu obok suwaka. */
    onPreview: (Float) -> Unit = {},
    onValueChange: (Float) -> Unit
) {
    val held = rememberHeldValue(value, onValueChange)
    val shown = held.local ?: value
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(text = label, color = LiquidColors.Ink, fontSize = SettingsTokens.LabelSize, modifier = Modifier.weight(1f))
            Text(text = valueText(shown), color = SettingsTokens.Secondary, fontSize = SettingsTokens.LabelSize)
        }
        GlassSlider(
            value = shown,
            onValueChange = {
                held.move(it)
                onPreview(it)
            },
            valueRange = valueRange,
            onDragStateChange = held::drag
        )
    }
}

/**
 * Przełącznik segmentowy na szkle:
 * ciemny tor i jasna szklana kapsułka, która sprężyście przesuwa się pod wybraną opcję.
 * Dla 2–4 krótkich, wzajemnie wykluczających się opcji; dłuższe listy zostają jako ✓.
 */
@Composable
fun SettingsSegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    label: String? = null
) {
    if (options.isEmpty()) return
    val haptics = rememberLiquidHaptics()
    val tonal = ActiveTheme.tonal
    val classic = ActiveTheme.classic
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = if (label != null) 12.dp else 10.dp, bottom = 10.dp)
    ) {
        if (label != null) {
            Text(text = label, color = LiquidColors.Ink, fontSize = SettingsTokens.LabelSize)
        }
        if (!ActiveTheme.isFlat) {
            GlassSegments(options = options, selectedIndex = safeIndex, onSelect = onSelect)
            return@Column
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(50))
                .background(tonal?.surfaceContainerHighest ?: classic?.segmentTrack ?: LiquidColors.ink(alpha = if (ActiveTheme.hasDarkInkGlass) 0.12f else 0.08f))
                .border(
                    0.6.dp,
                    if (ActiveTheme.isFlat) Color.Transparent else LiquidColors.inkLine(alpha = 0.10f),
                    RoundedCornerShape(50)
                )
                .padding(2.dp)
        ) {
            val segmentWidth = maxWidth / options.size
            val indicatorOffset by animateDpAsState(
                targetValue = segmentWidth * safeIndex,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
                label = "segmentIndicator"
            )
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (tonal != null) {
                            SolidColor(tonal.primary)
                        } else if (classic != null) {
                            SolidColor(classic.segmentIndicator)
                        } else if (ActiveTheme.hasDarkInkGlass) {
                            SolidColor(Color.White)
                        } else {
                            Brush.verticalGradient(
                                listOf(LiquidColors.ink(alpha = 0.30f), LiquidColors.ink(alpha = 0.18f))
                            )
                        }
                    )
                    .border(
                        0.6.dp,
                        if (ActiveTheme.isFlat) Color.Transparent else LiquidColors.inkLine(alpha = 0.32f),
                        RoundedCornerShape(50)
                    )
            )
            Row(modifier = Modifier.fillMaxSize()) {
                options.forEachIndexed { index, option ->
                    val selected = index == safeIndex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!selected) {
                                    haptics.segment()
                                    onSelect(index)
                                }
                            }
                    ) {
                        Text(
                            text = option,
                            color = when {
                                selected -> tonal?.onPrimary ?: LiquidColors.Ink
                                else -> LiquidColors.ink(alpha = 0.66f)
                            },
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Segmenty w Płynnym szkle: ciemny tor, a wybraną opcję zaznacza kropla, którą można przeciągnąć. */
@Composable
internal fun GlassSegments(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val haptics = rememberLiquidHaptics()
    val darkInk = ActiveTheme.hasDarkInkGlass
    GlassDropGroup(
        count = options.size,
        selected = selectedIndex,
        onSelect = onSelect,
        style = DropStyle(
            fill = if (darkInk) Color.White else LiquidColors.ink(alpha = 0.25f),
            rim = LiquidColors.inkLine(alpha = if (darkInk) 0.32f else 0.70f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(LiquidColors.ink(alpha = if (darkInk) 0.12f else 0.08f), RoundedCornerShape(50))
            .border(0.6.dp, LiquidColors.inkLine(alpha = 0.10f), RoundedCornerShape(50))
            .padding(2.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, option ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .dropItem(index)
                        .clip(RoundedCornerShape(50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (index != selectedIndex) {
                                haptics.segment()
                                onSelect(index)
                            }
                        }
                ) {
                    Text(
                        text = option,
                        color = if (index == shown) LiquidColors.Ink else LiquidColors.ink(alpha = 0.66f),
                        fontSize = 13.5.sp,
                        fontWeight = if (index == shown) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}

/** Pole tekstowe jako wiersz grupy (miasto, repozytorium, token, nazwa presetu). */
@Composable
fun SettingsTextFieldRow(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SettingsTokens.RowMinHeight)
            .padding(start = 16.dp, end = 14.dp)
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = LiquidColors.ink(alpha = 0.45f),
                    fontSize = SettingsTokens.LabelSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = visualTransformation,
                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = SettingsTokens.LabelSize),
                cursorBrush = SolidColor(LiquidColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
                keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (trailing != null) trailing()
    }
}

/** Dowolna treść w grupie (pasek profili, kształty ikon, podgląd szkła, log błędu). */
@Composable
fun SettingsCustomRow(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        content = content
    )
}

/** Szklana pigułka (przycisk powrotu, „Gotowe”). */
@Composable
fun SettingsGlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val glass = LocalSettingsGlass.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .heightIn(min = 40.dp)
            .settingsGlassSurface(glass, RoundedCornerShape(50), ROUND)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        content = content
    )
}

/** Okrągły szklany przycisk z samym chevronem (powrót). */
@Composable
fun SettingsGlassBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberLiquidHaptics()
    val glass = LocalSettingsGlass.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(42.dp)
            .settingsGlassSurface(glass, CircleShape, ROUND)
            .clickable { haptics.tap(); onClick() }
    ) {
        SettingsChevron(
            color = LiquidColors.Ink,
            pointsLeft = true,
            modifier = Modifier
                .padding(end = 2.dp)
                .size(width = 10.dp, height = 17.dp)
        )
    }
}

// ---- Potwierdzenie akcji (arkusz od dołu) ----

data class SettingsConfirmRequest(
    val title: String,
    val message: String? = null,
    val confirmLabel: String,
    val destructive: Boolean = true,
    val onConfirm: () -> Unit
)

/** Pokazuje arkusz potwierdzenia; domyślnie (poza ustawieniami) wykonuje akcję od razu. */
val LocalSettingsConfirm = staticCompositionLocalOf<(SettingsConfirmRequest) -> Unit> { { it.onConfirm() } }

@Composable
fun SettingsConfirmSheet(
    request: SettingsConfirmRequest?,
    onDismiss: () -> Unit
) {
    // Ostatnia prośba zostaje w pamięci na czas animacji zamykania (zwykły schowek, nie stan Compose).
    val lastRequest = remember { arrayOfNulls<SettingsConfirmRequest>(1) }
    if (request != null) lastRequest[0] = request
    val glass = LocalSettingsGlass.current
    val confirmHaptics = rememberLiquidHaptics()

    AnimatedVisibility(
        visible = request != null,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(160))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.40f))
                .silentClick(onDismiss)
        )
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = request != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140))
        ) {
            val req = lastRequest[0] ?: return@AnimatedVisibility
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SettingsTokens.ConfirmBackdrop, SettingsTokens.GroupShape)
                        .settingsGlassSurface(glass, SettingsTokens.GroupShape)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = req.title,
                            color = LiquidColors.ink(alpha = 0.86f),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        if (!req.message.isNullOrBlank()) {
                            Text(
                                text = req.message,
                                color = SettingsTokens.Secondary,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.6.dp)
                            .background(SettingsTokens.Separator)
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable {
                                confirmHaptics.confirm()
                                onDismiss()
                                req.onConfirm()
                            }
                    ) {
                        Text(
                            text = req.confirmLabel,
                            color = if (req.destructive) SettingsTokens.Danger else SettingsTokens.Accent,
                            fontSize = 18.sp
                        )
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .background(SettingsTokens.ConfirmBackdrop, SettingsTokens.GroupShape)
                        .settingsGlassSurface(glass, SettingsTokens.GroupShape)
                        .clickable(onClick = onDismiss)
                ) {
                    Text(text = str(R.string.cancel), color = SettingsTokens.Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
