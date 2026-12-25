package app.nivert.launcher

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun StartScreenProWidgetOverlays(
    showHabitsEditor: Boolean,
    showQuickContactsEditor: Boolean,
    habits: List<HabitItem>,
    countdowns: List<CountdownItem>,
    stepGoal: Int,
    quickContacts: List<QuickContactEntry>,
    hasContactsAccess: Boolean,
    settings: LauncherSettings,
    onDismissHabitsEditor: () -> Unit,
    onSaveHabitsAndGoal: (List<HabitItem>, List<CountdownItem>, Int) -> Unit,
    onDismissQuickContactsEditor: () -> Unit,
    onRequestContactsAccess: () -> Unit,
    onSaveQuickContacts: (List<QuickContactEntry>) -> Unit
) {
    AnimatedVisibility(
        visible = showHabitsEditor,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showHabitsEditor,
            onDismiss = onDismissHabitsEditor
        ) {
            HabitsCountdownEditorDialog(
                habits = habits,
                countdowns = countdowns,
                stepGoal = stepGoal,
                settings = settings,
                onDismiss = onDismissHabitsEditor,
                onSave = onSaveHabitsAndGoal
            )
        }
    }

    AnimatedVisibility(
        visible = showQuickContactsEditor,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showQuickContactsEditor,
            onDismiss = onDismissQuickContactsEditor
        ) {
            QuickContactsEditorDialog(
                initialContacts = quickContacts,
                hasContactsAccess = hasContactsAccess,
                settings = settings,
                onRequestContactsAccess = onRequestContactsAccess,
                onDismiss = onDismissQuickContactsEditor,
                onSave = onSaveQuickContacts
            )
        }
    }
}

private fun parseFlexibleDateIso(raw: String): String? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    val patterns = listOf(
        "yyyy-MM-dd",
        "dd.MM.yyyy",
        "d.M.yyyy",
        "dd-MM-yyyy",
        "d-M-yyyy",
        "dd/MM/yyyy",
        "d/M/yyyy"
    )
    for (pat in patterns) {
        try {
            val parsed = LocalDate.parse(clean, DateTimeFormatter.ofPattern(pat))
            return parsed.toString()
        } catch (_: Exception) {
        }
    }
    return null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitsCountdownEditorDialog(
    habits: List<HabitItem>,
    countdowns: List<CountdownItem>,
    stepGoal: Int,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSave: (List<HabitItem>, List<CountdownItem>, Int) -> Unit
) {
    val surface = rememberWindowSurface(settings, densityBoost = 0.08f)

    var editedHabits by remember { mutableStateOf(habits) }
    var editedCountdowns by remember { mutableStateOf(countdowns) }
    var editedGoal by remember { mutableIntStateOf(stepGoal.coerceIn(2000, 30000)) }
    var newHabitText by remember { mutableStateOf("") }
    var newCdTitle by remember { mutableStateOf("") }
    var newCdDate by remember { mutableStateOf(LocalDate.now().plusDays(14).toString()) }
    var dateError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    // Szkło jest przezroczyste, więc pod kalendarzem edytor gaśnie. Inaczej liczby i napisy leżałyby na sobie.
    val shown by animateFloatAsState(if (showDatePicker) 0f else 1f, tween(140), label = "editorUnderPicker")

    WindowFrame(onDismiss, PaddingValues(horizontal = 16.dp, vertical = 16.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .graphicsLayer { alpha = shown }
                .windowGlass(28.dp, settings, surface)
                .keepsTaps()
                .padding(18.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(str(R.string.countdown_habits_and_step_goal), color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                CloseCircle(onDismiss, size = 28.dp, icon = 12.dp)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(str(R.string.daily_step_goal), color = LiquidColors.ink(alpha = 0.56f), fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.ink(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(LiquidColors.ink(alpha = 0.16f))
                            .clickable { editedGoal = (editedGoal - 1000).coerceAtLeast(2000) }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("−1000", color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    Text(strCount(R.plurals.steps, editedGoal), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(LiquidColors.ink(alpha = 0.16f))
                            .clickable { editedGoal = (editedGoal + 1000).coerceAtMost(30000) }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("+1000", color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }

                Text(str(R.string.count_down_to_a_date), color = LiquidColors.ink(alpha = 0.56f), fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                editedCountdowns.forEach { cd ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.ink(alpha = 0.08f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cd.title, color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(cd.targetDateIso, color = LiquidColors.AccentLight, fontSize = 11.sp)
                        }
                        LiquidIcon(
                            kind = LiquidIconKind.CLOSE,
                            size = 16.dp,
                            tint = LiquidColors.Danger,
                            strokeWidthDp = 2.dp,
                            modifier = Modifier.clickable { editedCountdowns = editedCountdowns.filterNot { it.id == cd.id } }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.ink(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        if (newCdTitle.isEmpty()) Text(str(R.string.event_e_g_holiday), color = LiquidColors.ink(alpha = 0.45f), fontSize = 12.sp)
                        BasicTextField(
                            value = newCdTitle,
                            onValueChange = { newCdTitle = it.take(28) },
                            singleLine = true,
                            textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.5.sp),
                            cursorBrush = SolidColor(LiquidColors.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val displayDateLabel = remember(newCdDate) {
                        val parsed = parseFlexibleDateIso(newCdDate)?.let {
                            try { LocalDate.parse(it) } catch (_: Exception) { null }
                        }
                        parsed?.format(DateTimeFormatter.ofPattern(AppText.datePattern("dd.MM.yyyy"), AppText.locale)) ?: str(R.string.choose_a_date)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.Accent.copy(alpha = 0.18f))
                            .border(0.9.dp, LiquidColors.AccentLight.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable {
                                dateError = null
                                showDatePicker = true
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        LiquidIcon(LiquidIconKind.CALENDAR, size = 14.dp, tint = LiquidColors.AccentText)
                        Text(
                            text = displayDateLabel,
                            color = LiquidColors.Ink,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7L to str(R.string.n7_days), 30L to str(R.string.n30_days), 90L to str(R.string.n90_days)).forEach { (d, lbl) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(LiquidColors.ink(alpha = 0.10f))
                                .clickable { newCdDate = LocalDate.now().plusDays(d).toString() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) { Text(lbl, color = LiquidColors.ink(alpha = 0.85f), fontSize = 11.sp) }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.Accent.copy(alpha = 0.24f))
                            .border(0.8.dp, LiquidColors.AccentLight, RoundedCornerShape(50))
                            .clickable {
                                val t = newCdTitle.trim()
                                val iso = parseFlexibleDateIso(newCdDate)
                                when {
                                    t.isEmpty() -> dateError = str(R.string.enter_an_event_name_e_g)
                                    iso == null -> dateError = str(R.string.invalid_date_try_24_12_2026)
                                    else -> {
                                        editedCountdowns = editedCountdowns + CountdownItem(UUID.randomUUID().toString(), t, iso)
                                        newCdTitle = ""
                                        dateError = null
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) { Text(str(R.string.add_date), color = LiquidColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
                if (!dateError.isNullOrBlank()) {
                    Text(
                        text = dateError ?: "",
                        color = LiquidColors.Danger,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(str(R.string.daily_habits_max_5), color = LiquidColors.ink(alpha = 0.56f), fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                editedHabits.forEach { h ->
                    HabitGoalEditorCard(
                        habit = h,
                        onChange = { changed ->
                            editedHabits = editedHabits.map { if (it.id == h.id) HabitProgress.sanitize(changed) else it }
                        },
                        onDelete = { editedHabits = editedHabits.filterNot { it.id == h.id } }
                    )
                }
                if (editedHabits.size < 5) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(LiquidColors.ink(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            if (newHabitText.isEmpty()) Text(str(R.string.new_habit_e_g_no_sugar), color = LiquidColors.ink(alpha = 0.45f), fontSize = 12.sp)
                            BasicTextField(
                                value = newHabitText,
                                onValueChange = { newHabitText = it.take(24) },
                                singleLine = true,
                                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.5.sp),
                                cursorBrush = SolidColor(LiquidColors.Ink),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(LiquidColors.ink(alpha = 0.22f))
                                .clickable {
                                    val clean = newHabitText.trim()
                                    if (clean.isNotEmpty()) {
                                        editedHabits = editedHabits + HabitItem(UUID.randomUUID().toString(), clean)
                                        newHabitText = ""
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) { Text(str(R.string.add), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.24f))
                    .border(1.1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable {
                        var finalCountdowns = editedCountdowns
                        val pendingTitle = newCdTitle.trim()
                        if (pendingTitle.isNotEmpty()) {
                            val iso = parseFlexibleDateIso(newCdDate)
                            if (iso == null) {
                                dateError = str(R.string.invalid_date_try_24_12_2026)
                                return@clickable
                            }
                            finalCountdowns = finalCountdowns + CountdownItem(UUID.randomUUID().toString(), pendingTitle, iso)
                        }
                        var finalHabits = editedHabits
                        val pendingHabit = newHabitText.trim()
                        if (pendingHabit.isNotEmpty() && finalHabits.size < 5) {
                            finalHabits = finalHabits + HabitItem(UUID.randomUUID().toString(), pendingHabit)
                        }
                        onSave(finalHabits, finalCountdowns, editedGoal)
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(str(R.string.save_changes), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (showDatePicker) {
            val initDate = remember(newCdDate) {
                parseFlexibleDateIso(newCdDate)?.let {
                    try { LocalDate.parse(it) } catch (_: Exception) { null }
                } ?: LocalDate.now().plusDays(14)
            }
            LiquidDatePickerDialog(
                initialDate = initDate,
                settings = settings,
                onDismiss = { showDatePicker = false },
                onSelectDate = { picked ->
                    newCdDate = picked.toString()
                    dateError = null
                    showDatePicker = false
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiquidDatePickerDialog(
    initialDate: LocalDate,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSelectDate: (LocalDate) -> Unit
) {
    val surface = rememberWindowSurface(settings, densityBoost = 0.14f)
    val shape = RoundedCornerShape(26.dp)

    var selectedDate by remember { mutableStateOf(initialDate) }
    var displayedMonth by remember { mutableStateOf(YearMonth.from(initialDate)) }
    val today by TodayDateHub.currentDate.collectAsState()
    val regionContext = LocalContext.current
    val weekStart = remember { Region.firstDay(Region.locale(regionContext)) }
    val plLocale = remember { AppText.locale }
    val monthTitle = remember(displayedMonth) {
        displayedMonth.atDay(1)
            .format(DateTimeFormatter.ofPattern(AppText.datePattern("LLLL yyyy"), plLocale))
            .replaceFirstChar { it.uppercase() }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .silentClick(onDismiss)
            .padding(horizontal = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(26.dp, settings, surface)
                .keepsTaps()
                .padding(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .clickable { displayedMonth = displayedMonth.minusMonths(1) }
                ) {
                    Text("‹", color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(monthTitle, color = LiquidColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = selectedDate.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMM yyyy"), plLocale)),
                        color = LiquidColors.AccentText,
                        fontSize = 11.sp
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .clickable { displayedMonth = displayedMonth.plusMonths(1) }
                ) {
                    Text("›", color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(
                    str(R.string.today) to today,
                    str(R.string.n7_days) to today.plusDays(7),
                    str(R.string.n30_days) to today.plusDays(30),
                    str(R.string.in_a_year) to today.plusYears(1)
                ).forEach { (lbl, dt) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.ink(alpha = 0.11f))
                            .border(0.7.dp, LiquidColors.inkLine(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable {
                                selectedDate = dt
                                displayedMonth = YearMonth.from(dt)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(lbl, color = LiquidColors.ink(alpha = 0.90f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MonthGrid.names(weekStart).forEach { wd ->
                    Text(
                        text = wd,
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            val firstDowOffset = MonthGrid.offset(displayedMonth, weekStart)
            val daysInMonth = displayedMonth.lengthOfMonth()
            val rowsCount = (((firstDowOffset + daysInMonth + 6) / 7)).coerceIn(4, 6)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                for (r in 0 until rowsCount) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until 7) {
                            val dayNum = r * 7 + c - firstDowOffset + 1
                            val inMonth = dayNum in 1..daysInMonth
                            val cellDate = if (inMonth) displayedMonth.atDay(dayNum) else null
                            val isSelected = cellDate == selectedDate
                            val isToday = cellDate == today
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> LiquidColors.Accent
                                            isToday -> LiquidColors.ink(alpha = 0.18f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = if (isToday && !isSelected) 0.9.dp else 0.dp,
                                        color = if (isToday && !isSelected) LiquidColors.AccentLight else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .then(
                                        if (cellDate != null) {
                                            Modifier.clickable { selectedDate = cellDate }
                                        } else Modifier
                                    )
                            ) {
                                if (inMonth) {
                                    Text(
                                        text = dayNum.toString(),
                                        color = if (isSelected) LiquidColors.OnAccent else LiquidColors.Ink,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.ink(alpha = 0.12f))
                        .clickable { onDismiss() }
                        .padding(vertical = 10.dp)
                ) {
                    Text(str(R.string.cancel), color = LiquidColors.ink(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1.3f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.Accent.copy(alpha = 0.30f))
                        .border(1.dp, LiquidColors.AccentLight, RoundedCornerShape(14.dp))
                        .clickable { onSelectDate(selectedDate) }
                        .padding(vertical = 10.dp)
                ) {
                    Text(str(R.string.choose_a_date), color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun QuickContactsEditorDialog(
    initialContacts: List<QuickContactEntry>,
    hasContactsAccess: Boolean,
    settings: LauncherSettings,
    onRequestContactsAccess: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (List<QuickContactEntry>) -> Unit
) {
    val context = LocalContext.current
    val surface = rememberWindowSurface(settings, densityBoost = 0.08f)

    var pinned by remember { mutableStateOf(initialContacts) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var manualName by remember { mutableStateOf("") }
    var manualPhone by remember { mutableStateOf("") }

    LaunchedEffect(searchQuery, hasContactsAccess) {
        if (hasContactsAccess && searchQuery.trim().length >= 2) {
            searchResults = ContactsRepository.searchContacts(context, searchQuery.trim(), limit = 6)
        } else {
            searchResults = emptyList()
        }
    }

    WindowFrame(onDismiss, PaddingValues(horizontal = 16.dp, vertical = 16.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.80f)
                .windowGlass(28.dp, settings, surface)
                .keepsTaps()
                .padding(18.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(str(R.string.quick_contacts_4, pinned.size), color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                CloseCircle(onDismiss, size = 28.dp, icon = 12.dp)
            }

            Spacer(modifier = Modifier.height(10.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                pinned.forEach { entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.ink(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.phone, color = LiquidColors.ink(alpha = 0.65f), fontSize = 11.sp)
                        }
                        LiquidIcon(
                            kind = LiquidIconKind.CLOSE,
                            size = 16.dp,
                            tint = LiquidColors.Danger,
                            strokeWidthDp = 2.dp,
                            modifier = Modifier.clickable { pinned = pinned.filterNot { it.id == entry.id } }
                        )
                    }
                }

                if (pinned.size < 4) {
                    if (hasContactsAccess) {
                        LiquidSearchField(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = str(R.string.search_phone_contacts)
                        )
                        searchResults.forEach { c ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LiquidColors.Accent.copy(alpha = 0.14f))
                                    .clickable {
                                        if (pinned.size < 4 && pinned.none { it.phone == c.phoneNumber }) {
                                            pinned = pinned + QuickContactEntry(UUID.randomUUID().toString(), c.name, c.phoneNumber)
                                            searchQuery = ""
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(c.phoneNumber, color = LiquidColors.ink(alpha = 0.65f), fontSize = 11.sp)
                                }
                                Text(str(R.string.add_2), color = LiquidColors.AccentText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.ink(alpha = 0.14f))
                                .clickable { onRequestContactsAccess() }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(str(R.string.allow_access_to_phone_contacts), color = LiquidColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    Text(str(R.string.or_add_manually), color = LiquidColors.ink(alpha = 0.52f), fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(LiquidColors.ink(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            if (manualName.isEmpty()) Text(str(R.string.name), color = LiquidColors.ink(alpha = 0.45f), fontSize = 12.sp)
                            BasicTextField(
                                value = manualName,
                                onValueChange = { manualName = it.take(24) },
                                singleLine = true,
                                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.5.sp),
                                cursorBrush = SolidColor(LiquidColors.Ink),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(LiquidColors.ink(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            if (manualPhone.isEmpty()) Text(str(R.string.phone_no), color = LiquidColors.ink(alpha = 0.45f), fontSize = 12.sp)
                            BasicTextField(
                                value = manualPhone,
                                onValueChange = { manualPhone = it.take(20) },
                                singleLine = true,
                                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.5.sp),
                                cursorBrush = SolidColor(LiquidColors.Ink),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.ink(alpha = 0.16f))
                            .clickable {
                                val n = manualName.trim()
                                val p = manualPhone.trim()
                                if (n.isNotEmpty() && p.isNotEmpty() && pinned.size < 4) {
                                    pinned = pinned + QuickContactEntry(UUID.randomUUID().toString(), n, p)
                                    manualName = ""
                                    manualPhone = ""
                                }
                            }
                            .padding(vertical = 8.dp)
                    ) { Text(str(R.string.add_number), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.24f))
                    .border(1.1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable { onSave(pinned) }
                    .padding(vertical = 12.dp)
            ) {
                Text(str(R.string.save_contacts), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Szablony celu w edytorze nawyku: etykieta → (cel, krok, jednostka). */
private val habitGoalTemplates = listOf(
    R.string.check_off to HabitProgress.Preset(target = 1, step = 1, unit = ""),
    R.string.n8_glasses to HabitProgress.Preset(target = 8, step = 1, unit = "szkl."),
    R.string.n30_min to HabitProgress.Preset(target = 30, step = 10, unit = "min"),
    R.string.n20_pages to HabitProgress.Preset(target = 20, step = 5, unit = "str.")
)

/**
 * Karta jednego nawyku w edytorze: nazwa, seria, cel dzienny, krok jednego dotknięcia i jednostka.
 * Cel 1 oznacza zwykłe odhaczanie — wtedy krok i jednostka są ukryte.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitGoalEditorCard(
    habit: HabitItem,
    onChange: (HabitItem) -> Unit,
    onDelete: () -> Unit
) {
    val isCounter = habit.target > 1
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LiquidColors.ink(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = str(R.string.streak, habit.shownTitle, habit.streak),
                color = LiquidColors.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onDelete() }
            ) {
                LiquidIcon(kind = LiquidIconKind.CLOSE, size = 16.dp, tint = LiquidColors.Danger, strokeWidthDp = 2.dp)
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            habitGoalTemplates.forEach { (label, preset) ->
                val selected = habit.target == preset.target && (preset.target == 1 || habit.unit == preset.unit)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) LiquidColors.Success.copy(alpha = 0.26f)
                            else LiquidColors.ink(alpha = 0.10f)
                        )
                        .clickable {
                            onChange(habit.copy(target = preset.target, step = preset.step, unit = preset.unit))
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) { Text(str(label), color = LiquidColors.ink(alpha = 0.9f), fontSize = 11.sp) }
            }
        }

        HabitNumberStepper(
            label = str(R.string.daily_goal),
            value = habit.target,
            valueText = if (habit.target <= 1) str(R.string.check_off_value) else "${habit.target} ${habitUnit(habit.unit)}".trim(),
            onChange = { onChange(habit.copy(target = it)) },
            bigStep = if (habit.target >= 10) 5 else 1
        )

        if (isCounter) {
            HabitNumberStepper(
                label = str(R.string.one_tap),
                value = habit.step,
                valueText = "+${habit.step} ${habitUnit(habit.unit)}".trim(),
                onChange = { onChange(habit.copy(step = it.coerceAtMost(habit.target))) },
                bigStep = if (habit.step >= 10) 5 else 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(str(R.string.unit), color = LiquidColors.ink(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .width(110.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LiquidColors.ink(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    if (habit.unit.isEmpty()) Text(str(R.string.e_g_glasses), color = LiquidColors.ink(alpha = 0.45f), fontSize = 12.sp)
                    BasicTextField(
                        value = habitUnit(habit.unit),
                        onValueChange = { onChange(habit.copy(unit = it.take(HabitProgress.MAX_UNIT_LENGTH))) },
                        singleLine = true,
                        textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.5.sp),
                        cursorBrush = SolidColor(LiquidColors.Ink),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun HabitNumberStepper(
    label: String,
    value: Int,
    valueText: String,
    onChange: (Int) -> Unit,
    bigStep: Int
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, color = LiquidColors.ink(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.16f))
                .clickable { onChange((value - bigStep).coerceAtLeast(1)) }
        ) { Text("−", color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        Text(
            text = valueText,
            maxLines = 1,
            color = LiquidColors.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(70.dp)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.16f))
                .clickable { onChange((value + bigStep).coerceAtMost(HabitProgress.MAX_TARGET)) }
        ) { Text("+", color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
}
