package app.nivert.launcher

import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import android.media.AudioManager
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.util.Locale

data class WidgetExtras(
    val hasCalendarAccess: Boolean = false,
    val checklist: List<ChecklistItem> = emptyList(),
    val onRequestCalendarPermission: () -> Unit = {},
    val onRefreshCalendar: () -> Unit = {},
    val onToggleChecklistItem: (String) -> Unit = {},
    val onOpenChecklistEditor: () -> Unit = {},
    val photoFiles: List<String> = emptyList(),
    val photoAutoRotate: Boolean = true,
    val onPickPhotoWidgetImages: () -> Unit = {},
    val stepGoal: Int = 8000,
    val habits: List<HabitItem> = emptyList(),
    val countdowns: List<CountdownItem> = emptyList(),
    val quickContacts: List<QuickContactEntry> = emptyList(),
    val onRequestBluetoothPermission: () -> Unit = {},
    val onRefreshBluetoothBattery: () -> Unit = {},
    val onRequestActivityPermission: () -> Unit = {},
    val onTapHabit: (String) -> Unit = {},
    val onDecrementHabit: (String) -> Unit = {},
    val onOpenHabitsEditor: () -> Unit = {},
    val onOpenQuickContactsEditor: () -> Unit = {},
    val onOpenSearchFromWidget: () -> Unit = {},
    val onRefreshSystemMonitor: () -> Unit = {},
    /** Dotknięty widżet pogody rośnie w kartę. [Rect] to jego miejsce na ekranie. */
    val onOpenWeather: (Rect?) -> Unit = {}
)

object DesktopCalculatorState {
    var expression by mutableStateOf("")
    var lastResult by mutableStateOf("0")

    fun input(token: String) {
        when (token) {
            "C" -> {
                expression = ""
                lastResult = "0"
            }
            "⌫" -> {
                if (expression.isNotEmpty()) {
                    expression = expression.dropLast(1)
                    val eval = MathEvaluator.evaluate(expression)
                    lastResult = eval ?: if (expression.isEmpty()) "0" else expression
                }
            }
            "=" -> {
                val eval = MathEvaluator.evaluate(expression)
                if (eval != null) {
                    lastResult = eval
                    expression = eval
                }
            }
            else -> {
                val ops = setOf("+", "−", "×", "÷")
                if (token in ops && expression.isEmpty()) {
                    if (lastResult != "0") {
                        expression = lastResult + token
                    }
                    return
                }
                if (token in ops && expression.isNotEmpty() && expression.last().toString() in ops) {
                    expression = expression.dropLast(1) + token
                } else if (token == "." && '.' in expression.takeLastWhile { it.isDigit() || it == '.' }) {
                    return // Druga kropka w tej samej liczbie psuła całe działanie.
                } else {
                    expression += token
                }
                val eval = MathEvaluator.evaluate(expression)
                if (eval != null) {
                    lastResult = eval
                } else if (expression.all { it.isDigit() || it == '.' || it == ',' }) {
                    lastResult = expression
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MusicSmallWidget(
    media: MediaPlaybackData,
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
            .combinedClickable(
                enabled = !isEditMode,
                onClick = {
                    if (!hasNotificationAccess) {
                        onOpenNotificationSettings()
                    } else {
                        MediaHub.openPlayerApp(context, onLaunchApp)
                    }
                },
                onLongClick = onLongClick
            )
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
                    Image(
                        bitmap = media.artBitmap,
                        contentDescription = media.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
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
                MarqueeText(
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
fun MusicWideWidget(
    media: MediaPlaybackData,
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
            .combinedClickable(
                enabled = !isEditMode,
                onClick = {
                    if (!hasNotificationAccess) {
                        onOpenNotificationSettings()
                    } else {
                        MediaHub.openPlayerApp(context, onLaunchApp)
                    }
                },
                onLongClick = onLongClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(LiquidColors.ink(alpha = 0.14f))
                .border(1.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(18.dp))
        ) {
            if (media.artBitmap != null) {
                Image(
                    bitmap = media.artBitmap,
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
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
                        color = LiquidColors.ink(alpha = 0.80f),
                        fontSize = 10.sp,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold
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

            if (hasNotificationAccess && media.durationMs > 0L) {
                var livePosMs by remember(media.positionMs, media.positionUpdateElapsedMs, media.isPlaying) {
                    mutableLongStateOf(media.positionMs)
                }
                val positionOwner = LocalLifecycleOwner.current
                LaunchedEffect(media.positionMs, media.positionUpdateElapsedMs, media.isPlaying, isLiveActive) {
                    livePosMs = media.positionMs
                    if (media.isPlaying && isLiveActive) positionOwner.whileOnTop {
                        while (true) {
                            val delta = (SystemClock.elapsedRealtime() - media.positionUpdateElapsedMs).coerceAtLeast(0L)
                            livePosMs = (media.positionMs + delta).coerceIn(0L, media.durationMs)
                            delay(1000L)
                        }
                    }
                }
                val prog = (livePosMs.toFloat() / media.durationMs.toFloat()).coerceIn(0f, 1f)
                val barColor = ActiveTheme.tonal?.primary
                    ?: media.ambientColor1?.takeIf { !ActiveTheme.hasDarkInkGlass }?.let { Color(it) }
                    ?: LiquidColors.AccentLight
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.16f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(prog.coerceAtLeast(0.02f))
                            .clip(RoundedCornerShape(50))
                            .background(barColor)
                    )
                }
            }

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
    val expression = DesktopCalculatorState.expression
    val display = DesktopCalculatorState.lastResult

    val keypadRows = remember {
        listOf(
            listOf("7", "8", "9", "÷"),
            listOf("4", "5", "6", "×"),
            listOf("1", "2", "3", "−"),
            listOf("0", ".", "=", "+")
        )
    }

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
                    color = LiquidColors.ink(alpha = 0.50f),
                    fontSize = 9.sp,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = expression.ifEmpty { "0" },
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
                    overflow = TextOverflow.Ellipsis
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
                        text = "⌫",
                        accent = true,
                        enabled = !isEditMode,
                        onClick = { DesktopCalculatorState.input("⌫") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(10.dp))
                        .clickable(enabled = !isEditMode) {
                            ClipboardHelper.copyText(context, str(R.string.calculator_result), display)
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
                                text = keyLabel,
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = if (isOp) FontWeight.Bold else FontWeight.Medium
                            )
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
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(LiquidColors.ink(alpha = if (accent) 0.18f else 0.10f))
            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = LiquidColors.Ink,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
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
    // Przy więcej niż 3 pozycjach trzecią linię zajmuje „+N więcej”, żeby nic nie znikało bez śladu.
    val maxVisible = if (checklist.size > 3) 2 else 3
    val hiddenCount = (checklist.size - maxVisible).coerceAtLeast(0)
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
                color = LiquidColors.ink(alpha = 0.82f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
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
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .then(openEditorModifier)
                    .padding(top = 4.dp)
            ) {
                checklist.take(maxVisible).forEach { item ->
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
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(
                                    if (item.isDone) LiquidColors.ink(alpha = 0.85f)
                                    else Color.Transparent
                                )
                                .border(1.dp, LiquidColors.inkLine(alpha = 0.72f), CircleShape)
                        ) {
                            if (item.isDone) {
                                LiquidIcon(
                                    kind = LiquidIconKind.CHECK,
                                    size = 10.dp,
                                    tint = LiquidColors.adapt(Color(0xFF141822), Color.White),
                                    strokeWidthDp = 2.1.dp
                                )
                            }
                        }
                        MarqueeText(
                            text = item.text,
                            color = LiquidColors.ink(alpha = if (item.isDone) 0.48f else 0.94f),
                            fontSize = 11.sp,
                            textDecoration = if (item.isDone) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalendarEventsWideWidget(
    events: List<CalendarEventItem>,
    hasCalendarAccess: Boolean,
    isEditMode: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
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
            .combinedClickable(
                enabled = !isEditMode,
                onClick = {
                    if (!hasCalendarAccess) {
                        onRequestPermission()
                    } else {
                        CalendarHub.openCalendarApp(context)
                    }
                },
                onLongClick = onLongClick
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = str(R.string.calendar, todayLabel),
                color = LiquidColors.ink(alpha = 0.82f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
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
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 6.dp)
            ) {
                events.take(3).forEach { ev ->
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

@Composable
fun TimerSmallWidget(
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val timer by TimerHub.state.collectAsState()
    val rawProgress = when (timer.mode) {
        TimerMode.STOPWATCH -> ((timer.elapsedSeconds % 60).toFloat() / 60f)
        else -> if (timer.totalSeconds > 0) {
            (timer.remainingSeconds.toFloat() / timer.totalSeconds.toFloat()).coerceIn(0f, 1f)
        } else 0f
    }
    val progress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 260),
        label = "timerRingSweep"
    )
    val displaySec = if (timer.mode == TimerMode.STOPWATCH) timer.elapsedSeconds else timer.remainingSeconds
    val timeFormatted = TimerHub.clock(displaySec)
    val ringColor = when {
        timer.isFinished -> LiquidColors.Danger
        timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> LiquidColors.Success
        timer.mode == TimerMode.POMODORO -> LiquidColors.adapt(Color(0xFFFF9B7A), LiquidColors.LightWarning)
        timer.mode == TimerMode.STOPWATCH -> LiquidColors.Accent
        else -> LiquidColors.Ink
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(1f)
                .padding(2.dp)
                .clickable(enabled = !isEditMode) { TimerHub.toggleStartPause(context) }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 5.5.dp.toPx()
                drawRingTrack(strokePx, alpha = 0.18f)
                drawArc(
                    color = ringColor.copy(alpha = if (timer.isRunning) 0.98f else 0.78f),
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = timeFormatted,
                    color = LiquidColors.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = when {
                        timer.isFinished -> str(R.string.done_2)
                        timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> str(R.string.break_label)
                        timer.isRunning -> str(R.string.pause)
                        else -> str(R.string.start)
                    },
                    color = ringColor.copy(alpha = 0.80f),
                    fontSize = 9.sp
                )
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
            TimerMiniChip("↺", !isEditMode, Modifier.weight(0.70f)) { TimerHub.reset(context) }
        }
    }
}

@Composable
private fun TimerMiniChip(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(LiquidColors.ink(alpha = 0.15f))
            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.36f), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = LiquidColors.Ink,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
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
fun ChecklistEditorOverlay(
    checklist: List<ChecklistItem>,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onAddItem: (String) -> Unit,
    onToggleItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onClearCompleted: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val surface = rememberWindowSurface(settings)

    fun submitNew() {
        val cleaned = inputText.trim()
        if (cleaned.isNotEmpty()) {
            onAddItem(cleaned)
            inputText = ""
        }
    }

    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 18.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(28.dp, settings, surface)
                .keepsTaps()
                .padding(18.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = str(R.string.checklist_and_notes),
                    color = LiquidColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                CloseCircle(onDismiss)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .border(1.dp, GlassStyle.rimBrush, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = str(R.string.add_a_task_or_note),
                            color = LiquidColors.ink(alpha = 0.54f),
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 14.sp),
                        cursorBrush = SolidColor(LiquidColors.Ink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitNew() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(LiquidColors.ink(alpha = 0.24f))
                        .border(0.9.dp, LiquidColors.inkLine(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable { submitNew() }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(text = str(R.string.add), color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (checklist.isEmpty()) {
                Text(
                    text = str(R.string.the_list_is_empty_type_your),
                    color = LiquidColors.ink(alpha = 0.80f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 310.dp)
                ) {
                    items(checklist, key = { it.id }) { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.ink(alpha = if (item.isDone) 0.06f else 0.12f))
                                .clickable { onToggleItem(item.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (item.isDone) LiquidColors.Ink
                                        else Color.Transparent
                                    )
                                    .border(1.2.dp, LiquidColors.inkLine(alpha = 0.78f), CircleShape)
                            ) {
                                if (item.isDone) {
                                    LiquidIcon(
                                        kind = LiquidIconKind.CHECK,
                                        size = 12.dp,
                                        tint = LiquidColors.adapt(Color(0xFF141822), Color.White),
                                        strokeWidthDp = 2.2.dp
                                    )
                                }
                            }
                            Text(
                                text = item.text,
                                color = LiquidColors.ink(alpha = if (item.isDone) 0.50f else 0.96f),
                                fontSize = 14.sp,
                                textDecoration = if (item.isDone) TextDecoration.LineThrough else TextDecoration.None,
                                modifier = Modifier.weight(1f)
                            )
                            LiquidIcon(
                                kind = LiquidIconKind.CLOSE,
                                size = 15.dp,
                                tint = LiquidColors.Danger,
                                strokeWidthDp = 2.dp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onDeleteItem(item.id) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (checklist.any { it.isDone }) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.ink(alpha = 0.12f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .clickable { onClearCompleted() }
                        .padding(vertical = 9.dp)
                ) {
                    Text(
                        text = str(R.string.clear_completed),
                        color = LiquidColors.ink(alpha = 0.90f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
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
