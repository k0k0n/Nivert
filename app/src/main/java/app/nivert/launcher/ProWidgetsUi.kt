package app.nivert.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

// Styl liczony przy każdym użyciu: zapamiętany trzymałby kolory motywu z chwili startu.
private val ProHeaderStyle: TextStyle get() = TextStyle(
    color = LiquidColors.ink(alpha = 0.84f),
    fontSize = 10.sp,
    letterSpacing = 1.05.sp,
    fontWeight = FontWeight.Bold,
    shadow = GlassStyle.labelShadow
)

private val ProAccentHeaderStyle: TextStyle get() = TextStyle(
    color = LiquidColors.AccentText,
    fontSize = 10.5.sp,
    fontWeight = FontWeight.SemiBold,
    shadow = GlassStyle.labelShadow
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BluetoothBatteryWideWidget(
    snapshot: BluetoothBatterySnapshot,
    isEditMode: Boolean,
    onRequestBtPermission: () -> Unit,
    onRefresh: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (!snapshot.hasBluetoothPermission) onRequestBtPermission()
                            else onRefresh()
                        },
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = str(R.string.device_batteries), style = ProHeaderStyle)
            Text(
                text = listOfNotNull(
                    if (snapshot.phoneTempC > 0f) Degrees.precise(snapshot.phoneTempC) else null,
                    batteryNote(snapshot.phoneLevel, snapshot.isCharging, snapshot.fullInMin) ?: str(R.string.phone)
                ).joinToString(" • "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                style = TextStyle(
                    color = LiquidColors.ink(alpha = 0.86f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    shadow = GlassStyle.labelShadow
                )
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                MiniRingGauge(
                    percent = snapshot.phoneLevel,
                    label = str(R.string.phone),
                    accent = if (snapshot.isCharging) LiquidColors.Success else if (snapshot.phoneLevel <= 20) LiquidColors.Danger else LiquidColors.Accent,
                    size = 62.dp
                )

                if (!snapshot.hasBluetoothPermission) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(LiquidColors.ink(alpha = 0.12f))
                            .border(0.75.dp, LiquidColors.inkLine(alpha = 0.28f), RoundedCornerShape(16.dp))
                            .clickable(enabled = !isEditMode) { onRequestBtPermission() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(str(R.string.allow_bluetooth_access), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(str(R.string.shows_the_battery_of_headphones_and), color = LiquidColors.ink(alpha = 0.76f), fontSize = 10.sp)
                    }
                } else if (snapshot.devices.isEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).padding(start = 12.dp)
                    ) {
                        LiquidIcon(LiquidIconKind.BLUETOOTH, size = 22.dp, tint = LiquidColors.ink(alpha = 0.78f))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = str(R.string.no_bluetooth_devices_connected),
                            style = TextStyle(color = LiquidColors.ink(alpha = 0.85f), fontSize = 11.5.sp, shadow = GlassStyle.labelShadow)
                        )
                        Text(
                            text = str(R.string.tap_to_refresh),
                            style = TextStyle(color = LiquidColors.ink(alpha = 0.65f), fontSize = 10.sp, shadow = GlassStyle.labelShadow)
                        )
                    }
                } else {
                    snapshot.devices.take(3).forEach { dev ->
                        val pct = dev.level.coerceIn(0, 100)
                        val col = when {
                            dev.level < 0 -> LiquidColors.ink(alpha = 0.65f)
                            pct <= 20 -> LiquidColors.Danger
                            pct <= 45 -> LiquidColors.adapt(Color(0xFFFFCE6B), LiquidColors.LightWarning)
                            else -> LiquidColors.Success
                        }
                        MiniRingGauge(
                            percent = if (dev.level >= 0) pct else 100,
                            centerTextOverride = if (dev.level >= 0) "$pct%" else "BT",
                            label = dev.name,
                            accent = col,
                            size = 62.dp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StepsActivityWidget(
    snapshot: StepCounterSnapshot,
    goal: Int,
    isWide: Boolean,
    isEditMode: Boolean,
    onRequestActivityPermission: () -> Unit,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val safeGoal = goal.coerceAtLeast(1000)
    val context = LocalContext.current
    val region = remember { Region.locale(context) }
    val progress = (snapshot.stepsToday.toFloat() / safeGoal.toFloat()).coerceIn(0f, 1f)
    val pct = (progress * 100f).toInt().coerceIn(0, 100)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (!snapshot.hasPermission) onRequestActivityPermission()
                            else onOpen()
                        },
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        if (!snapshot.hasPermission) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = str(R.string.step_counter),
                    style = TextStyle(color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = str(R.string.tap_to_allow_the_step_sensor),
                    style = TextStyle(color = LiquidColors.AccentText, fontSize = 11.sp, textAlign = TextAlign.Center, shadow = GlassStyle.labelShadow)
                )
            }
        } else if (!isWide) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = str(R.string.steps), style = ProHeaderStyle)
                    Text(text = "$pct%", style = ProAccentHeaderStyle)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    MiniRingGauge(
                        percent = pct,
                        centerTextOverride = "${snapshot.stepsToday}",
                        label = "",
                        accent = LiquidColors.Success,
                        size = 76.dp,
                        showLabel = false
                    )
                }
                Text(
                    text = "${Region.distance(snapshot.distanceKm, region, 1)} • ${snapshot.kcal} kcal",
                    style = TextStyle(
                        color = LiquidColors.ink(alpha = 0.88f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = GlassStyle.labelShadow
                    ),
                    maxLines = 1
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = str(R.string.activity_today), style = ProHeaderStyle)
                    Text(text = str(R.string.goal, safeGoal), style = ProAccentHeaderStyle)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MiniRingGauge(
                            percent = pct,
                            centerTextOverride = "$pct%",
                            label = "",
                            accent = LiquidColors.Success,
                            size = 76.dp,
                            showLabel = false
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = strCount(R.plurals.steps, snapshot.stepsToday),
                                style = TextStyle(
                                    color = LiquidColors.Ink,
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.Light,
                                    shadow = GlassStyle.labelShadow
                                ),
                                maxLines = 1
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "📍 ${Region.distance(snapshot.distanceKm, region, 2)}",
                                    style = TextStyle(color = LiquidColors.ink(alpha = 0.90f), fontSize = 12.sp, shadow = GlassStyle.labelShadow)
                                )
                                Text(
                                    text = "🔥 ${snapshot.kcal} kcal",
                                    style = TextStyle(color = LiquidColors.adapt(Color(0xFFFFC478), LiquidColors.LightWarning), fontSize = 12.sp, fontWeight = FontWeight.Medium, shadow = GlassStyle.labelShadow)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HabitsCountdownWidget(
    habits: List<HabitItem>,
    countdowns: List<CountdownItem>,
    isWide: Boolean,
    isEditMode: Boolean,
    onTapHabit: (String) -> Unit,
    onDecrementHabit: (String) -> Unit,
    onOpenEditor: () -> Unit,
    onLongClick: () -> Unit
) {
    val today by TodayDateHub.currentDate.collectAsState()
    val nextCountdown = remember(countdowns, today) {
        val parsed = countdowns.mapNotNull { cd ->
            try {
                val target = LocalDate.parse(cd.targetDateIso)
                val days = ChronoUnit.DAYS.between(today, target)
                cd to days
            } catch (_: Exception) {
                null
            }
        }
        // Prefer upcoming (>= 0 days), otherwise closest past event
        parsed.filter { it.second >= 0L }.minByOrNull { it.second }
            ?: parsed.maxByOrNull { it.second }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenEditor,
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (isWide) str(R.string.countdown_and_habits) else str(R.string.habits_and_dates),
                style = ProHeaderStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 4.dp)
            )
            if (!isEditMode) {
                Text(
                    text = str(R.string.edit),
                    style = ProAccentHeaderStyle,
                    modifier = Modifier.clickable { onOpenEditor() }
                )
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (nextCountdown != null) {
                val (cd, days) = nextCountdown
                val daysLabel = when {
                    days > 0L -> str(R.string.in_d, days)
                    days == 0L -> str(R.string.today_2)
                    else -> str(R.string.d_ago, -days)
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(LiquidColors.Accent.copy(alpha = 0.22f))
                        .border(0.85.dp, LiquidColors.AccentText.copy(alpha = 0.55f), RoundedCornerShape(11.dp))
                        .clickable(enabled = !isEditMode) { onOpenEditor() }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    MarqueeText(
                        text = "⏳ ${cd.title}",
                        style = TextStyle(
                            color = LiquidColors.Ink,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            shadow = GlassStyle.labelShadow
                        ),
                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                    )
                    Text(
                        text = daysLabel,
                        style = TextStyle(
                            color = LiquidColors.accentOr(Color(0xFFD0F3FF)),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            shadow = GlassStyle.labelShadow
                        )
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LiquidColors.ink(alpha = 0.09f))
                        .border(0.65.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(10.dp))
                        .clickable(enabled = !isEditMode) { onOpenEditor() }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = str(R.string.set_a_countdown),
                        style = TextStyle(
                            color = LiquidColors.AccentText,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            shadow = GlassStyle.labelShadow
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val maxHabits = if (isWide) 3 else 3
            val shownHabits = habits.take(maxHabits)
            if (shownHabits.isEmpty()) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    Text(
                        text = str(R.string.tap_edit_to_add_habits),
                        style = TextStyle(color = LiquidColors.ink(alpha = 0.72f), fontSize = 11.sp, shadow = GlassStyle.labelShadow)
                    )
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    shownHabits.forEach { habit ->
                        val target = habit.target.coerceAtLeast(1)
                        val progress = HabitProgress.progressToday(habit, today)
                        val doneToday = progress >= target
                        val isCounter = target > 1
                        val fraction = (progress.toFloat() / target).coerceIn(0f, 1f)
                        val streak = HabitProgress.visibleStreak(habit, today)
                        val progressText = when {
                            !isCounter -> ""
                            isWide -> HabitProgress.progressLabel(habit, today)
                            else -> "$progress/$target"
                        }
                        val rowShape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(rowShape)
                                .background(
                                    if (doneToday) LiquidColors.Success.copy(alpha = 0.24f)
                                    else LiquidColors.ink(alpha = 0.11f)
                                )
                                .border(
                                    width = 0.6.dp,
                                    color = if (doneToday) LiquidColors.Success.copy(alpha = 0.50f) else LiquidColors.inkLine(alpha = 0.18f),
                                    shape = rowShape
                                )
                                .clickable(enabled = !isEditMode) { onTapHabit(habit.id) }
                        ) {
                            // Pasek postępu w tle wiersza (np. 3 z 8 szklanek).
                            if (isCounter && !doneToday && fraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(fraction)
                                        .background(LiquidColors.Success.copy(alpha = 0.20f))
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 8.dp, end = if (isCounter && progress > 0) 0.dp else 8.dp)
                            ) {
                                Text(
                                    text = when {
                                        doneToday -> "✓"
                                        progress > 0 -> "◐"
                                        else -> "○"
                                    },
                                    color = if (doneToday || progress > 0) LiquidColors.Success else LiquidColors.ink(alpha = 0.80f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                MarqueeText(
                                    text = habit.shownTitle,
                                    style = TextStyle(
                                        color = LiquidColors.Ink,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        shadow = GlassStyle.labelShadow
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                if (progressText.isNotEmpty()) {
                                    Text(
                                        text = progressText,
                                        style = TextStyle(
                                            color = if (doneToday) LiquidColors.adapt(Color(0xFFB8F5CF), LiquidColors.LightSuccess) else LiquidColors.ink(alpha = 0.86f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            shadow = GlassStyle.labelShadow
                                        ),
                                        maxLines = 1
                                    )
                                }
                                if (streak > 0 && (isWide || !isCounter)) {
                                    Text(
                                        text = "🔥$streak",
                                        style = TextStyle(
                                            color = LiquidColors.adapt(Color(0xFFFFC478), LiquidColors.LightWarning),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            shadow = GlassStyle.labelShadow
                                        )
                                    )
                                }
                                // „−” cofa jeden krok (pomyłkowe dotknięcie).
                                if (isCounter && progress > 0) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .width(28.dp)
                                            .clickable(enabled = !isEditMode) { onDecrementHabit(habit.id) }
                                    ) {
                                        LiquidIcon(
                                            kind = LiquidIconKind.MINUS,
                                            size = 16.dp,
                                            tint = LiquidColors.ink(alpha = 0.90f),
                                            strokeWidthDp = 2.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CurrencyWidget(
    isWide: Boolean,
    isEditMode: Boolean,
    onOpenSearch: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val home = remember { CurrencyHub.home(context) }
    var rates by remember { mutableStateOf(CurrencyHub.cached(context)) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        // Launcher potrafi działać tygodniami, więc kursy sprawdzamy przy każdym powrocie na pulpit.
        owner.whileOnTop {
            delay(AFTER_RETURN_MS)
            rates = CurrencyHub.refreshIfNeeded(context)
        }
    }

    val codes = remember(home, isWide) { CurrencyHub.shownCodes(home, if (isWide) 5 else 3) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenSearch,
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = str(R.string.currency_rates),
                style = ProHeaderStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(text = rates.date?.let(CurrencyHub::dateLabel) ?: "Offline", style = ProAccentHeaderStyle)
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isWide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                codes.forEach { code ->
                    val quote = CurrencyHub.quote(code, home, rates)
                    val title = if (quote != null && quote.per > 1) "${quote.per} $code" else code
                    val price = quote?.let { CurrencyHub.format(it.value) } ?: "–"
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.ink(alpha = 0.11f))
                            .border(0.75.dp, LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = title,
                            style = TextStyle(color = LiquidColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.Bold, shadow = GlassStyle.labelShadow)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = price,
                            style = TextStyle(color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow),
                            maxLines = 1
                        )
                        Text(
                            text = home,
                            style = TextStyle(color = LiquidColors.ink(alpha = 0.65f), fontSize = 9.sp)
                        )
                    }
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                codes.forEach { code ->
                    val quote = CurrencyHub.quote(code, home, rates)
                    val title = if (quote != null && quote.per > 1) "${quote.per} $code" else code
                    val price = quote?.let { CurrencyHub.format(it.value) } ?: "–"
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.ink(alpha = 0.11f))
                            .border(0.65.dp, LiquidColors.inkLine(alpha = 0.22f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = title,
                            style = TextStyle(color = LiquidColors.AccentText, fontSize = 12.sp, fontWeight = FontWeight.Bold, shadow = GlassStyle.labelShadow)
                        )
                        Text(
                            text = if (quote == null) price else "$price ${if (home == "PLN") "zł" else home}",
                            style = TextStyle(color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickContactsWideWidget(
    contacts: List<QuickContactEntry>,
    isEditMode: Boolean,
    onOpenEditor: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenEditor,
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = str(R.string.quick_contacts), style = ProHeaderStyle)
            if (!isEditMode) {
                Text(
                    text = str(R.string.edit),
                    style = ProAccentHeaderStyle,
                    modifier = Modifier.clickable { onOpenEditor() }
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 6.dp)
        ) {
            if (contacts.isEmpty()) {
                Text(
                    text = str(R.string.tap_to_pin_up_to_4),
                    style = TextStyle(
                        color = LiquidColors.ink(alpha = 0.84f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        shadow = GlassStyle.labelShadow
                    )
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    contacts.take(4).forEach { entry ->
                        val initials = remember(entry.name) {
                            entry.name.split(' ')
                                .filter { it.isNotBlank() }
                                .take(2)
                                .joinToString("") { it.first().uppercase() }
                                .ifBlank { "?" }
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(72.dp)
                        ) {
                            Box {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(LiquidColors.ink(alpha = 0.18f))
                                        .border(1.1.dp, LiquidColors.inkLine(alpha = 0.50f), CircleShape)
                                        .clickable(enabled = !isEditMode) {
                                            SystemActions.dialNumber(context, entry.phone)
                                        }
                                ) {
                                    Text(
                                        text = initials,
                                        style = TextStyle(color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, shadow = GlassStyle.labelShadow)
                                    )
                                }
                                if (!isEditMode) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(21.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF2B6EF2))
                                            .border(0.9.dp, Color.White, CircleShape)
                                            .clickable { SystemActions.sendSms(context, entry.phone) }
                                    ) {
                                        LiquidIcon(LiquidIconKind.MESSAGE, size = 10.dp, tint = LiquidColors.Ink)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            MarqueeText(
                                text = entry.name.substringBefore(' '),
                                style = TextStyle(color = LiquidColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium, shadow = GlassStyle.labelShadow)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SystemMonitorWidget(
    snapshot: SystemMonitorSnapshot,
    isWide: Boolean,
    isEditMode: Boolean,
    isLiveActive: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    LaunchedEffect(owner, seen, isLiveActive, isEditMode) {
        if (isLiveActive && !isEditMode) owner.whileSeen(seen) {
            delay(AFTER_RETURN_MS)
            SystemMonitorHub.watch(context)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!isEditMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpen,
                        onLongClick = onLongClick
                    )
                } else Modifier
            )
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "SYSTEM", style = ProHeaderStyle)
            Text(
                text = if (snapshot.ramIsLow) str(R.string.memory_is_low) else snapshot.networkLabel,
                style = if (snapshot.ramIsLow) ProAccentHeaderStyle.copy(color = LiquidColors.Danger) else ProAccentHeaderStyle,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
        }

        if (!isWide) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MiniRingGauge(
                        percent = snapshot.ramUsedPercent,
                        label = "RAM",
                        accent = LiquidColors.Accent,
                        size = 62.dp
                    )
                    MiniRingGauge(
                        percent = snapshot.storageUsedPercent,
                        label = str(R.string.disk),
                        accent = LiquidColors.adapt(Color(0xFFC29BFF), LiquidColors.LightPurple),
                        size = 62.dp
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiquidColors.recess(alpha = 0.24f))
                    .border(0.6.dp, LiquidColors.inkLine(alpha = 0.20f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = str(R.string.gb_free, "%.0f".format(Locale.US, snapshot.storageFreeGb)),
                    style = TextStyle(color = LiquidColors.ink(alpha = 0.92f), fontSize = 10.sp, fontWeight = FontWeight.Medium, shadow = GlassStyle.labelShadow)
                )
                Text(
                    text = Degrees.precise(snapshot.batteryTempC),
                    style = TextStyle(
                        color = if (snapshot.batteryTempC >= 40f) LiquidColors.Danger else LiquidColors.SuccessLight,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = GlassStyle.labelShadow
                    )
                )
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MiniRingGauge(
                        percent = snapshot.ramUsedPercent,
                        label = "RAM (${"%.1f".format(Locale.US, snapshot.ramAvailGb)} GB)",
                        accent = LiquidColors.Accent,
                        size = 64.dp
                    )
                    MiniRingGauge(
                        percent = snapshot.storageUsedPercent,
                        label = str(R.string.gb_free, "%.0f".format(Locale.US, snapshot.storageFreeGb)),
                        accent = LiquidColors.adapt(Color(0xFFC29BFF), LiquidColors.LightPurple),
                        size = 64.dp
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.recess(alpha = 0.26f))
                            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = Degrees.precise(snapshot.batteryTempC),
                            style = TextStyle(
                                color = if (snapshot.batteryTempC >= 40f) LiquidColors.Danger else LiquidColors.SuccessLight,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                shadow = GlassStyle.labelShadow
                            )
                        )
                        Text(
                            text = str(R.string.battery_temp),
                            style = TextStyle(color = LiquidColors.ink(alpha = 0.78f), fontSize = 9.5.sp, shadow = GlassStyle.labelShadow)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniRingGauge(
    percent: Int,
    label: String,
    accent: Color,
    size: Dp,
    centerTextOverride: String? = null,
    showLabel: Boolean = true
) {
    val clamped = percent.coerceIn(0, 100)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 5.5.dp.toPx()
                val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
                val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                drawRingTrack(strokePx, alpha = 0.18f, topLeft, arcSize)
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * (clamped / 100f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
            Text(
                text = centerTextOverride ?: "$clamped%",
                style = TextStyle(
                    color = LiquidColors.Ink,
                    fontSize = if (size >= 70.dp) 15.sp else 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = GlassStyle.labelShadow
                ),
                maxLines = 1
            )
        }
        if (showLabel && label.isNotBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = label,
                style = TextStyle(
                    color = LiquidColors.ink(alpha = 0.90f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    shadow = GlassStyle.labelShadow
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
