package app.nivert.launcher

import java.text.DecimalFormatSymbols
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import android.media.AudioManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.abs
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter

data class WidgetExtras(
    val hasCalendarAccess: Boolean = false,
    val checklist: List<ChecklistItem> = emptyList(),
    val onRequestCalendarPermission: () -> Unit = {},
    val onRefreshCalendar: () -> Unit = {},
    val onToggleChecklistItem: (String) -> Unit = {},
    val photoFiles: List<String> = emptyList(),
    val photoFolder: Boolean = false,
    val photoAutoRotate: Boolean = true,
    val photoSeconds: Int = PhotoPace.DEFAULT,
    val photoChange: PhotoChange = PhotoChange.DROP,
    val onPickPhotoWidgetImages: () -> Unit = {},
    val stepGoal: Int = 8000,
    /** Własny limit czasu przed ekranem w minutach. 0 = bez limitu. */
    val screenLimitMin: Int = 0,
    val habits: List<HabitItem> = emptyList(),
    val countdowns: List<CountdownItem> = emptyList(),
    val quickContacts: List<QuickContactEntry> = emptyList(),
    val onRequestBluetoothPermission: () -> Unit = {},
    val onRequestActivityPermission: () -> Unit = {},
    val onTapHabit: (String) -> Unit = {},
    val onDecrementHabit: (String) -> Unit = {},
    val onOpenHabitsEditor: () -> Unit = {},
    val onOpenQuickContactsEditor: () -> Unit = {},
    val currencies: List<String> = emptyList(),
    /** Aplikacja, od której przyszło powiadomienie. */
    val appOf: (String) -> AppInfo? = { null },
    /** Dotknięty widżet rośnie w kartę. [Rect] to jego miejsce na ekranie. */
    val onOpenCard: (CardKind, Rect?) -> Unit = { _, _ -> },
    val onOpenPhoto: (String, PhotoTurn, Rect?) -> Unit = { _, _, _ -> }
)

object DesktopCalculatorState {
    var expression by mutableStateOf("")
    var lastResult by mutableStateOf("0")

    /** Po „=” następna cyfra zaczyna nowe działanie, a znak liczy dalej od wyniku. */
    private var isCounted = false

    fun input(token: String) {
        val fresh = isCounted
        isCounted = false
        when (token) {
            "C" -> {
                expression = ""
                lastResult = "0"
            }
            "⌫" -> if (expression.isNotEmpty()) {
                expression = expression.dropLast(1)
                lastResult = MathEvaluator.evaluate(expression) ?: expression.ifEmpty { "0" }
            }
            "=" -> MathEvaluator.evaluate(expression)?.let {
                lastResult = it
                expression = it
                isCounted = true
            }
            else -> type(token, fresh)
        }
    }

    private fun type(token: String, fresh: Boolean) {
        val last = expression.lastOrNull()?.toString()
        if (token in OPS) {
            if (expression.isEmpty()) {
                if (lastResult != "0") expression = lastResult + token
                return
            }
            expression = (if (last in OPS) expression.dropLast(1) else expression) + token
        } else if (token == "%") {
            if (last?.single()?.isDigit() != true) return
            expression += token
        } else {
            if (fresh) expression = ""
            // Druga kropka w tej samej liczbie i cyfra tuż po procencie psują całe działanie.
            else if (last == "%" || token == "." && '.' in expression.takeLastWhile { it.isDigit() || it == '.' }) return
            expression += token
        }
        val counted = MathEvaluator.evaluate(expression)
        if (counted != null) lastResult = counted
        else if (expression.all { it.isDigit() || it == '.' }) lastResult = expression
    }

    private val OPS = setOf("+", "−", "×", "÷")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicSmallWidget(
    media: MediaPlaybackData,
    place: MusicPlace,
    change: PhotoChange,
    hasNotificationAccess: Boolean,
    isEditMode: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) {
                if (hasNotificationAccess) MediaHub.openPlayerApp(context, onLaunchApp) else onOpenNotificationSettings()
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiquidColors.ink(alpha = 0.16f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.35f), RoundedCornerShape(12.dp))
            ) {
                if (media.artBitmap != null) {
                    MusicCover(media.artBitmap, media.title, change)
                } else {
                    LiquidIcon(LiquidIconKind.MUSIC_NOTE, size = 19.dp, tint = LiquidColors.Ink)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                MarqueeText(
                    text = when {
                        !hasNotificationAccess -> str(R.string.music)
                        media.title.isNotBlank() -> media.title
                        else -> str(R.string.music)
                    },
                    color = LiquidColors.Ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (place.isHeld) MusicTimeText(media, place) else MarqueeText(
                    text = when {
                        !hasNotificationAccess -> str(R.string.allow_access)
                        media.artist.isNotBlank() -> media.artist
                        else -> str(R.string.tap_to_open)
                    },
                    color = LiquidColors.ink(alpha = 0.68f),
                    fontSize = 10.sp
                )
            }
        }

        if (!hasNotificationAccess) {
            Text(
                text = str(R.string.tap_to_connect_to_the_player),
                color = LiquidColors.ink(alpha = 0.80f),
                fontSize = 11.sp,
                maxLines = 2
            )
        } else {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                MediaButtons(media.isPlaying, enabled = !isEditMode, onLaunchApp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicWideWidget(
    media: MediaPlaybackData,
    place: MusicPlace,
    change: PhotoChange,
    hasNotificationAccess: Boolean,
    isEditMode: Boolean,
    onLaunchApp: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onLongClick: () -> Unit,
    isLiveActive: Boolean = true
) {
    val context = LocalContext.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) {
                if (hasNotificationAccess) MediaHub.openPlayerApp(context, onLaunchApp) else onOpenNotificationSettings()
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .coverBeside(MUSIC_BUTTONS_WIDE)
                .onSizeChanged { place.coverPx = it.width }
                .clip(RoundedCornerShape(18.dp))
                .background(LiquidColors.ink(alpha = 0.14f))
                .border(1.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(18.dp))
        ) {
            if (media.artBitmap != null) {
                MusicCover(media.artBitmap, media.title, change)
            } else {
                LiquidIcon(LiquidIconKind.MUSIC_NOTE, size = 32.dp, tint = LiquidColors.Ink)
            }
        }

        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (media.isPlaying) str(R.string.now_playing) else str(R.string.player),
                        style = WidgetTitleStyle
                    )
                    if (media.isPlaying && isLiveActive) {
                        LiveMusicEqualizer()
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                MarqueeText(
                    text = when {
                        !hasNotificationAccess -> str(R.string.connect_to_the_player)
                        media.title.isNotBlank() -> media.title
                        else -> str(R.string.nothing_is_playing)
                    },
                    color = LiquidColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                MarqueeText(
                    text = when {
                        !hasNotificationAccess -> str(R.string.tap_to_allow_access)
                        media.artist.isNotBlank() -> media.artist
                        else -> str(R.string.tap_the_cover_to_start)
                    },
                    color = LiquidColors.ink(alpha = 0.72f),
                    fontSize = 12.sp
                )
            }

            if (hasNotificationAccess && media.durationMs > 0L) MusicTimeText(media, place)

            if (hasNotificationAccess) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MediaButtons(media.isPlaying, enabled = !isEditMode, onLaunchApp)
                }
            }
        }
    }
}

/** Okładka zmienia się z utworem tym samym efektem co zdjęcia w ramce. */
@Composable
private fun MusicCover(art: ImageBitmap, title: String, change: PhotoChange) =
    PhotoDrop(art, title, from = { null }, Modifier.fillMaxSize(), change, isSame = CoverMatch::same)

/** Odtwarzacze wysyłają tę samą okładkę po kilka razy, także w innym rozmiarze. */
internal object CoverMatch {
    private const val SIDE = 8
    private const val CLOSE = 7

    fun same(a: ImageBitmap, b: ImageBitmap): Boolean {
        val one = tiny(a)
        val two = tiny(b)
        var sum = 0
        for (i in one.indices) for (shift in intArrayOf(0, 8, 16)) sum += abs((one[i] shr shift and 0xFF) - (two[i] shr shift and 0xFF))
        return sum / (one.size * 3) < CLOSE
    }

    private fun tiny(image: ImageBitmap): IntArray {
        val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), SIDE, SIDE, true)
        return IntArray(SIDE * SIDE).also { small.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
    }
}

/** Trzy przyciski z odstępami. Tyle miejsca musi zostać obok okładki, także na węższej siatce. */
private val MUSIC_BUTTONS_WIDE = 122.dp

/** Okładka na całą wysokość karty, chyba że obok zabrakłoby [room] razem z odstępem. */
internal fun Modifier.coverBeside(room: Dp): Modifier = layout { measurable, constraints ->
    val side = minOf(constraints.maxHeight, constraints.maxWidth - (room + 14.dp).roundToPx()).coerceAtLeast(0)
    val cover = measurable.measure(Constraints.fixed(side, side))
    layout(side, side) { cover.place(0, 0) }
}

/** Czas utworu, a podczas przewijania miejsce pod palcem. */
@Composable
private fun MusicTimeText(media: MediaPlaybackData, place: MusicPlace) {
    val now by remember(place, media.durationMs) {
        derivedStateOf { MusicTime.text((place.shown * media.durationMs).toLong()) }
    }
    val held = place.isHeld
    Text(
        text = "$now / ${MusicTime.text(media.durationMs)}",
        color = if (held) LiquidColors.Ink else LiquidColors.ink(alpha = 0.72f),
        fontSize = 11.sp,
        fontWeight = if (held) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1
    )
}

/** Poprzedni, graj i następny. Rozstawia je wiersz, w którym stoją. */
@Composable
private fun MediaButtons(isPlaying: Boolean, enabled: Boolean, onLaunchApp: (String) -> Unit) {
    val context = LocalContext.current
    MediaGlassButton(
        icon = LiquidIconKind.PREV,
        enabled = enabled,
        onClick = { MediaHub.skipPrevious() }
    )
    MediaGlassButton(
        icon = if (isPlaying) LiquidIconKind.PAUSE else LiquidIconKind.PLAY,
        highlighted = isPlaying,
        enabled = enabled,
        onClick = { MediaHub.togglePlayPause(context, onLaunchApp) }
    )
    MediaGlassButton(
        icon = LiquidIconKind.NEXT,
        enabled = enabled,
        onClick = { MediaHub.skipNext() }
    )
}

@Composable
private fun MediaGlassButton(
    icon: LiquidIconKind,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val tonal = ActiveTheme.tonal
    if (tonal != null) {
        // „Paleta”: wypełniony akcentem tylko główny przycisk, pozostałe bez tła.
        val isMain = icon == LiquidIconKind.PLAY || icon == LiquidIconKind.PAUSE
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(if (isMain) 12.dp else 17.dp))
                .background(if (isMain) tonal.primary else Color.Transparent)
                .clickable(enabled = enabled) { onClick() }
        ) {
            LiquidIcon(kind = icon, size = 16.dp, tint = if (isMain) tonal.onPrimary else tonal.onSurface)
        }
        return
    }
    if (ActiveTheme.classic != null) {
        // Klasyczny: same glify, bez tła i obwódki.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled) { onClick() }
        ) {
            LiquidIcon(kind = icon, size = 20.dp, tint = LiquidColors.Ink)
        }
        return
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(
                if (highlighted) LiquidColors.ink(alpha = 0.30f)
                else LiquidColors.ink(alpha = 0.14f)
            )
            .border(
                width = 0.85.dp,
                color = if (highlighted) LiquidColors.inkLine(alpha = 0.85f)
                else LiquidColors.inkLine(alpha = 0.36f),
                shape = CircleShape
            )
            .clickable(enabled = enabled) { onClick() }
    ) {
        LiquidIcon(
            kind = icon,
            size = 15.dp,
            tint = LiquidColors.Ink
        )
    }
}

@Composable
fun CalculatorWideWidget(
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val copied = str(R.string.calculator_result)
    val expression = DesktopCalculatorState.expression
    // W działaniu stoi zawsze kropka, a na klawiszu i w wyniku znak z języka aplikacji.
    val point = remember { DecimalFormatSymbols.getInstance(AppText.locale).decimalSeparator }
    val display = DesktopCalculatorState.lastResult.replace('.', point)

    val keypadRows = remember {
        listOf(
            listOf("7", "8", "9", "÷"),
            listOf("4", "5", "6", "×"),
            listOf("1", "2", "3", "−"),
            listOf("0", ".", "=", "+")
        )
    }

    BoxWithConstraints {
    val isLow = maxHeight < with(LocalDensity.current) { 78.sp.toDp() } + 40.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Left: result display & utility buttons
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
        ) {
            Column {
                Text(
                    text = str(R.string.calculator),
                    style = WidgetTitleStyle
                )
                Text(
                    text = expression.ifEmpty { "0" }.replace('.', point),
                    color = LiquidColors.ink(alpha = 0.65f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = display,
                    style = TextStyle(
                        color = LiquidColors.Ink,
                        fontSize = if (display.length > 8) 20.sp else 26.sp,
                        fontWeight = FontWeight.Light,
                        shadow = GlassStyle.labelShadow
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isEditMode) Modifier else Modifier.silentClick { ClipboardHelper.copyText(context, copied, display) }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CalcMiniKey(
                        text = "C",
                        accent = true,
                        enabled = !isEditMode,
                        onClick = { DesktopCalculatorState.input("C") },
                        modifier = Modifier.weight(1f)
                    )
                    CalcMiniKey(
                        text = "",
                        icon = LiquidIconKind.BACKSPACE,
                        accent = true,
                        enabled = !isEditMode,
                        onClick = { DesktopCalculatorState.input("⌫") },
                        modifier = Modifier.weight(1f)
                    )
                    CalcMiniKey(
                        text = "%",
                        accent = true,
                        enabled = !isEditMode,
                        onClick = { DesktopCalculatorState.input("%") },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Na niskiej karcie kopiuje samo stuknięcie w wynik.
                if (!isLow) Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(10.dp))
                        .clickable(enabled = !isEditMode) {
                            ClipboardHelper.copyText(context, copied, display)
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = str(R.string.copy),
                        color = LiquidColors.Ink,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Right: 4x4 tactile glass keypad
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
        ) {
            keypadRows.forEach { rowKeys ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    rowKeys.forEach { keyLabel ->
                        val isOp = keyLabel in setOf("÷", "×", "−", "+", "=")
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        keyLabel == "=" -> LiquidColors.ink(alpha = 0.30f)
                                        isOp -> LiquidColors.ink(alpha = 0.20f)
                                        else -> LiquidColors.ink(alpha = 0.10f)
                                    }
                                )
                                .border(
                                    0.7.dp,
                                    LiquidColors.inkLine(alpha = if (isOp) 0.45f else 0.22f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable(enabled = !isEditMode) {
                                    DesktopCalculatorState.input(keyLabel)
                                }
                        ) {
                            Text(
                                text = if (keyLabel == ".") point.toString() else keyLabel,
                                color = LiquidColors.Ink,
                                fontSize = 15.sp,
                                fontWeight = if (isOp) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun CalcMiniKey(
    text: String,
    accent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: LiquidIconKind? = null
) {
    val spoken = if (icon == null) text else str(R.string.delete_last)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .semantics { contentDescription = spoken }
            .clip(RoundedCornerShape(10.dp))
            .background(LiquidColors.ink(alpha = if (accent) 0.18f else 0.10f))
            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = LiquidColors.Ink,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (icon != null) LiquidIcon(icon, size = 14.dp, tint = LiquidColors.Ink)
    }
}

private val WIDGET_ROW_GAP = 5.dp

/** Ile wierszy listy mieści się w widżecie. Wysoki pokazuje ich więcej, zamiast zostawiać puste miejsce. */
@Composable
private fun BoxWithConstraintsScope.widgetRows(): Int {
    val row = with(LocalDensity.current) { 16.sp.toDp() } + 10.dp
    return ((maxHeight + WIDGET_ROW_GAP) / (row + WIDGET_ROW_GAP)).toInt().coerceAtLeast(1)
}

@Composable
fun NotesChecklistWidget(
    checklist: List<ChecklistItem>,
    isWide: Boolean,
    isEditMode: Boolean,
    onToggleItem: (String) -> Unit,
    onOpenEditor: () -> Unit
) {
    val pendingCount = checklist.count { !it.isDone }
    val shown = rememberTaskOrder(checklist)
    val now = rememberMinute().toLocalDateTime()
    // Cały nagłówek i wolne miejsce pod listą otwierają edytor — wcześniej działał tylko ＋ 22 dp,
    // a reszta widżetu połykała dotyk (kontener ma pusty onClick).
    val openEditorModifier = Modifier.clickable(
        enabled = !isEditMode,
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onOpenEditor
    )

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(openEditorModifier)
        ) {
            Text(
                text = if (isWide) str(R.string.notes_and_checklist, pendingCount) else str(R.string.checklist),
                style = WidgetTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Sam znak ＋ jest tylko ozdobą: dotyk łapie cały wiersz nagłówka.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(LiquidColors.ink(alpha = 0.20f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.48f), CircleShape)
            ) {
                LiquidIcon(LiquidIconKind.PLUS, size = 12.dp, strokeWidthDp = 2.dp, tint = LiquidColors.Ink)
            }
        }

        if (checklist.isEmpty()) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(enabled = !isEditMode) { onOpenEditor() }
            ) {
                Text(
                    text = str(R.string.tap_to_add_a_task_or),
                    color = LiquidColors.ink(alpha = 0.62f),
                    fontSize = 11.sp
                )
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .then(openEditorModifier)
                    .padding(top = 4.dp)
            ) {
                // Gdy pozycji jest więcej, niż się mieści, ostatnią linię zajmuje „+N więcej”, żeby nic nie znikało bez śladu.
                val fits = widgetRows()
                val maxVisible = if (checklist.size > fits) fits - 1 else fits
                val hiddenCount = (checklist.size - maxVisible).coerceAtLeast(0)
                Column(verticalArrangement = Arrangement.spacedBy(WIDGET_ROW_GAP)) {
                    shown.take(maxVisible).forEach { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LiquidColors.ink(alpha = if (item.isDone) 0.05f else 0.11f))
                                .clickable(enabled = !isEditMode) { onToggleItem(item.id) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            val due = item.due.takeIf { !item.isDone }
                            val isLate = due?.isLate(now) == true
                            TaskCheck(item.isDone, size = 15, isLate = isLate)
                            MarqueeText(
                                text = item.text,
                                color = LiquidColors.ink(alpha = if (item.isDone) 0.48f else 0.94f),
                                fontSize = 11.sp,
                                textDecoration = if (item.isDone) TextDecoration.LineThrough else TextDecoration.None,
                                modifier = Modifier.weight(1f)
                            )
                            // W małym widżecie data zabrałaby miejsce nazwie, więc zostaje sama godzina.
                            if (due != null && (isWide || due.day == now.toLocalDate() && due.minute != null)) Text(
                                text = TaskRules.shortWords(due, now.toLocalDate()),
                                color = if (isLate) LiquidColors.Danger else LiquidColors.ink(alpha = 0.72f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    if (hiddenCount > 0) {
                        Text(
                            text = str(R.string.more, hiddenCount),
                            color = LiquidColors.ink(alpha = 0.66f),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp, top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalendarEventsWideWidget(
    events: List<CalendarEventItem>,
    hasCalendarAccess: Boolean,
    isEditMode: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val plLocale = remember { AppText.locale }
    val today by TodayDateHub.currentDate.collectAsState()
    val todayLabel = remember(today) {
        today.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMM"), plLocale))
            .replaceFirstChar { it.uppercase(plLocale) }
    }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .cardClick(!isEditMode, onLongClick) { if (hasCalendarAccess) onOpen() else onRequestPermission() }
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = str(R.string.calendar, todayLabel),
                style = WidgetTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hasCalendarAccess) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isEditMode) { onRefresh() }
                ) {
                    LiquidIcon(LiquidIconKind.REFRESH, size = 14.dp, tint = LiquidColors.ink(alpha = 0.82f))
                }
            }
        }

        if (!hasCalendarAccess) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Text(
                    text = str(R.string.tap_to_show_your_calendar_events),
                    color = LiquidColors.ink(alpha = 0.86f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else if (events.isEmpty()) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Text(
                    text = str(R.string.no_events_planned_in_the_next),
                    color = LiquidColors.ink(alpha = 0.62f),
                    fontSize = 12.sp
                )
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 6.dp)
            ) {
                val fits = widgetRows()
                Column(verticalArrangement = Arrangement.spacedBy(WIDGET_ROW_GAP)) {
                    events.take(fits).forEach { ev ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LiquidColors.ink(alpha = if (ev.isToday) 0.14f else 0.08f))
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 3.dp, height = 16.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (ev.isToday) LiquidColors.Ink
                                        else LiquidColors.ink(alpha = 0.45f)
                                    )
                            )
                            MarqueeText(
                                text = ev.title,
                                color = LiquidColors.Ink,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = ev.timeLabel,
                                color = LiquidColors.ink(alpha = 0.72f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TimerSmallWidget(
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val timer by TimerHub.state.collectAsState()
    val displaySec = if (timer.mode == TimerMode.STOPWATCH) timer.elapsedSeconds else timer.remainingSeconds
    val timeFormatted = TimerHub.clock(displaySec)
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (isEditMode) Modifier else Modifier.silentClick { TimerHub.toggleStartPause(context) })
        ) {
            Text(
                text = timeFormatted,
                color = LiquidColors.Ink,
                fontSize = if (timeFormatted.length > 5) 28.sp else 42.sp,
                fontWeight = FontWeight.Light,
                maxLines = 1
            )
            when {
                timer.isFinished -> Text(str(R.string.done_2), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> Text(str(R.string.break_label), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                else -> TimerSwitch(timer.isRunning, size = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TimerMiniChip(
                label = when (timer.mode) {
                    TimerMode.TIMER -> str(R.string.min)
                    TimerMode.STOPWATCH -> str(R.string.stop)
                    TimerMode.POMODORO -> str(R.string.pom)
                },
                enabled = !isEditMode,
                modifier = Modifier.weight(1.05f)
            ) { TimerHub.cycleMode(context) }
            if (timer.mode == TimerMode.TIMER) {
                TimerMiniChip("+1m", !isEditMode, Modifier.weight(0.95f)) { TimerHub.addSeconds(context, 60) }
            } else if (timer.mode == TimerMode.POMODORO) {
                TimerMiniChip(if (timer.pomodoroIsBreak) "25m" else "5m", !isEditMode, Modifier.weight(0.95f)) {
                    TimerHub.togglePomodoroPhase(context)
                }
            }
            TimerMiniChip("", !isEditMode, Modifier.weight(0.70f), LiquidIconKind.REFRESH) { TimerHub.reset(context) }
        }
    }
}

@Composable
private fun TimerMiniChip(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    icon: LiquidIconKind? = null,
    onClick: () -> Unit
) {
    val spoken = if (icon == null) label else str(R.string.reset_timer)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .semantics { contentDescription = spoken }
            .clip(RoundedCornerShape(8.dp))
            .background(LiquidColors.ink(alpha = 0.15f))
            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.36f), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 3.dp)
    ) {
        // Pusty napis pilnuje, żeby przycisk ze znakiem był tak samo wysoki.
        Text(
            text = label,
            color = LiquidColors.Ink,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        if (icon != null) LiquidIcon(icon, size = 12.dp, tint = LiquidColors.Ink)
    }
}

@Composable
fun ControlsSmallWidget(
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val isTorchOn by QuickControlsHub.isTorchOn.collectAsState()
    val ringerMode by QuickControlsHub.ringerMode.collectAsState()
    val wifiOn by QuickControlsHub.wifiOn.collectAsState()
    val bluetoothOn by QuickControlsHub.bluetoothOn.collectAsState()

    LaunchedEffect(Unit) {
        QuickControlsHub.init(context)
    }

    val (soundIcon, soundLabel, soundActive) = when (ringerMode) {
        AudioManager.RINGER_MODE_VIBRATE -> Triple(LiquidIconKind.SOUND_VIBRATE, str(R.string.vibr), false)
        AudioManager.RINGER_MODE_SILENT -> Triple(LiquidIconKind.SOUND_OFF, str(R.string.silent), false)
        else -> Triple(LiquidIconKind.SOUND_ON, str(R.string.sound), true)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            QuickControlTile(
                icon = LiquidIconKind.FLASHLIGHT,
                label = if (isTorchOn) str(R.string.on) else str(R.string.torch),
                active = isTorchOn,
                enabled = !isEditMode,
                onClick = { QuickControlsHub.toggleTorch(context) },
                modifier = Modifier.weight(1f)
            )
            QuickControlTile(
                icon = soundIcon,
                label = soundLabel,
                active = soundActive,
                enabled = !isEditMode,
                onClick = { QuickControlsHub.cycleRingerMode(context) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            QuickControlTile(
                icon = LiquidIconKind.WIFI,
                label = "Wi-Fi",
                active = wifiOn,
                enabled = !isEditMode,
                onClick = { QuickControlsHub.openInternetPanel(context) },
                modifier = Modifier.weight(1f)
            )
            QuickControlTile(
                icon = LiquidIconKind.BLUETOOTH,
                label = "BT",
                active = bluetoothOn,
                enabled = !isEditMode,
                onClick = { QuickControlsHub.openBluetoothSettings(context) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickControlTile(
    icon: LiquidIconKind,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (active) LiquidColors.ink(alpha = 0.32f)
                else LiquidColors.ink(alpha = 0.11f)
            )
            .border(
                width = if (active) 1.15.dp else 0.8.dp,
                color = if (active) LiquidColors.inkLine(alpha = 0.92f)
                else LiquidColors.inkLine(alpha = 0.30f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(4.dp)
    ) {
        LiquidIcon(
            kind = icon,
            size = 17.dp,
            tint = if (active) LiquidColors.Ink else LiquidColors.ink(alpha = 0.88f)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = LiquidColors.ink(alpha = if (active) 1f else 0.82f),
            fontSize = 9.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}


@Composable
private fun LiveMusicEqualizer() {
    val clock = rememberEqualizerClock()
    val color = LiquidColors.accentOr(Color(0xFF8BE8FF))
    Canvas(modifier = Modifier.size(width = 10.6.dp, height = 10.dp)) {
        val ms = clock.value
        val bar = 2.2.dp.toPx()
        val levels = floatArrayOf(
            0.25f + 0.75f * LiveTicks.bar(ms, 420f, 0f),
            0.30f + 0.60f * LiveTicks.bar(ms, 340f, 1f),
            0.40f + 0.55f * LiveTicks.bar(ms, 480f, 0.4f)
        )
        levels.forEachIndexed { i, level ->
            val h = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (bar + 2.dp.toPx()), size.height - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2f)
            )
        }
    }
}
