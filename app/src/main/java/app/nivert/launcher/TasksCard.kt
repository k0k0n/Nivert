package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDateTime
import java.util.UUID

// Otwarta lista zadań: pisanie, odhaczanie, terminy i przypomnienia.

@Composable
internal fun ColumnScope.TasksCard(tasks: List<ChecklistItem>, onChange: (List<ChecklistItem>) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    val now = rememberMinute().toLocalDateTime()
    var typed by remember { mutableStateOf("") }
    // Zadanie z rozwiniętym terminem. Świeżo dopisane rozwija się samo.
    var open by remember { mutableStateOf<String?>(null) }
    val shown = rememberTaskOrder(tasks, hold = open != null)
    val list = rememberLazyListState()
    var canNotify by remember { mutableStateOf(TimerAlarm.canNotify(context)) }
    LifecycleResumeEffect(Unit) {
        canNotify = TimerAlarm.canNotify(context)
        onPauseOrDispose {}
    }

    fun change(id: String, how: (ChecklistItem) -> ChecklistItem) = onChange(tasks.map { if (it.id == id) how(it) else it })
    fun setDue(id: String, due: TaskDue?) {
        haptics.segment()
        if (due?.minute != null && tasks.find { it.id == id }?.due?.minute == null) TimerAlarm.askToNotify(context)
        change(id) { it.copy(due = due) }
    }
    fun add() {
        val text = typed.trim()
        if (text.isEmpty()) return
        val task = ChecklistItem(UUID.randomUUID().toString(), text)
        onChange(listOf(task) + tasks)
        typed = ""
        open = task.id
    }
    LaunchedEffect(open) { if (open != null && shown.firstOrNull()?.id == open) list.animateScrollToItem(0) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(str(R.string.checklist_and_notes), color = LiquidColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        CloseCircle(onClose)
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.13f))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (typed.isEmpty()) Text(str(R.string.add_a_task_or_note), color = LiquidColors.ink(alpha = 0.60f), fontSize = 14.sp, maxLines = 1)
            BasicTextField(
                value = typed,
                onValueChange = { typed = it },
                singleLine = true,
                textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 14.sp),
                cursorBrush = SolidColor(LiquidColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.24f))
                .clickable(role = Role.Button) { add() }
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) { Text(str(R.string.add), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
    Spacer(Modifier.height(12.dp))

    if (tasks.isEmpty()) {
        Text(str(R.string.the_list_is_empty_type_your), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, modifier = Modifier.padding(vertical = 18.dp))
    } else {
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(shown, key = { it.id }) { task ->
                TaskRow(
                    task = task,
                    now = now,
                    isOpen = open == task.id,
                    canNotify = canNotify,
                    onToggle = {
                        haptics.toggle(!task.isDone)
                        change(task.id) { it.copy(isDone = !it.isDone) }
                        if (open == task.id) open = null
                    },
                    onOpen = {
                        haptics.tap()
                        open = if (open == task.id) null else task.id
                    },
                    onDelete = {
                        if (open == task.id) open = null
                        onChange(tasks.filterNot { it.id == task.id })
                    },
                    onDue = { setDue(task.id, it) },
                    modifier = Modifier.animateItem(fadeInSpec = tween(160), placementSpec = tween(260), fadeOutSpec = tween(120))
                )
            }
        }
    }
    if (tasks.any { it.isDone }) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.clear_completed)) { onChange(tasks.filterNot { it.isDone }) } }
    }
}

@Composable
private fun TaskRow(
    task: ChecklistItem,
    now: LocalDateTime,
    isOpen: Boolean,
    canNotify: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onDue: (TaskDue?) -> Unit,
    modifier: Modifier = Modifier
) {
    val body by animateColorAsState(LiquidColors.ink(alpha = if (task.isDone) 0.06f else 0.12f), tween(160), label = "taskBody")
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(body)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Checkbox, onClick = onToggle)
                .heightIn(min = 46.dp)
                .padding(start = 12.dp, end = 4.dp)
        ) {
            TaskCheck(task.isDone, size = 20)
            Column(Modifier.weight(1f).padding(start = 11.dp, end = 6.dp, top = 7.dp, bottom = 7.dp)) {
                Text(
                    text = task.text,
                    color = LiquidColors.ink(alpha = if (task.isDone) 0.50f else 1f),
                    fontSize = 14.sp, lineHeight = 18.sp,
                    textDecoration = if (task.isDone) TextDecoration.LineThrough else null
                )
                val due = task.due
                if (due != null && !task.isDone) Text(
                    text = TaskRules.words(due, now.toLocalDate()),
                    color = if (due.isLate(now)) LiquidColors.Danger else LiquidColors.ink(alpha = 0.76f),
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
                )
            }
            if (!task.isDone) CardIcon(LiquidIconKind.CALENDAR, str(R.string.set_deadline), if (task.due != null || isOpen) 1f else 0.62f, onOpen)
            CardIcon(LiquidIconKind.CLOSE, str(R.string.delete_task), 0.62f, onDelete)
        }
        AnimatedVisibility(
            visible = isOpen && !task.isDone,
            enter = expandVertically(tween(220)) + fadeIn(tween(160, delayMillis = 60)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(100))
        ) {
            DueEditor(task.due, now, canNotify, onDue, Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp))
        }
    }
}

@Composable
internal fun TaskCheck(isDone: Boolean, size: Int, isLate: Boolean = false) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .background(if (isDone) LiquidColors.Ink else Color.Transparent, CircleShape)
            .border(1.2.dp, if (isLate) LiquidColors.Danger else LiquidColors.inkLine(alpha = 0.78f), CircleShape)
    ) {
        if (isDone) LiquidIcon(LiquidIconKind.CHECK, size = (size * 0.62f).dp, tint = LiquidColors.adapt(Color(0xFF141822), Color.White), strokeWidthDp = 2.2.dp)
    }
}

@Composable
internal fun CardIcon(kind: LiquidIconKind, spoken: String, alpha: Float = 1f, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken }
    ) { LiquidIcon(kind, size = 16.dp, tint = LiquidColors.ink(alpha = alpha), strokeWidthDp = 2.dp) }
}
