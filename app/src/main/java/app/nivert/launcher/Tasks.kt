package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Termin zadania. [minute] to godzina przypomnienia liczona od północy. Null = sam dzień, bez przypomnienia. */
data class TaskDue(val day: LocalDate, val minute: Int? = null) {
    val at: LocalDateTime get() = if (minute == null) day.plusDays(1).atStartOfDay() else day.atTime(minute / 60, minute % 60)

    fun isLate(now: LocalDateTime): Boolean = at <= now
}

internal object TaskRules {
    /** Najpierw zadania z najbliższym terminem, potem bez terminu, a zrobione na końcu. */
    fun sorted(list: List<ChecklistItem>): List<ChecklistItem> = list.sortedWith(
        compareBy<ChecklistItem> { it.isDone }.thenBy { it.due == null || it.isDone }.thenBy { if (it.isDone) null else it.due?.at }
    )

    /** Zadania w kolejności [ids]. Nowych tam jeszcze nie ma, więc stają na początku. */
    fun inOrder(list: List<ChecklistItem>, ids: List<String>): List<ChecklistItem> {
        val place = ids.withIndex().associate { (i, id) -> id to i }
        return list.sortedBy { place[it.id] ?: -1 }
    }

    /** „Jutro 18:00”, a dalej niż jutro „wt., 29 gru 18:00”. */
    fun words(due: TaskDue, today: LocalDate): String = listOfNotNull(
        when (due.day) {
            today -> str(R.string.today)
            today.plusDays(1) -> str(R.string.tomorrow)
            today.minusDays(1) -> str(R.string.yesterday)
            else -> due.day.format(DateTimeFormatter.ofPattern(AppText.datePattern("EEE, d MMM"), AppText.locale))
        },
        due.minute?.let { clockText(it) }
    ).joinToString(" ")

    /** Na widżecie jest mało miejsca, więc dzisiejsze zadanie z godziną pokazuje samą godzinę. */
    fun shortWords(due: TaskDue, today: LocalDate): String =
        if (due.day == today && due.minute != null) clockText(due.minute) else words(due.copy(minute = null), today)
}

/**
 * Kolejność zadań na ekranie. Odhaczone nie ucieka spod palca, tylko chwilę stoi na swoim miejscu i dopiero wtedy schodzi na koniec.
 * [hold] zatrzymuje układ, gdy ktoś właśnie ustawia termin.
 */
@Composable
internal fun rememberTaskOrder(list: List<ChecklistItem>, hold: Boolean = false): List<ChecklistItem> {
    var order by remember { mutableStateOf(TaskRules.sorted(list).map { it.id }) }
    LaunchedEffect(list, hold) {
        if (hold) return@LaunchedEffect
        delay(REST_MS)
        order = TaskRules.sorted(list).map { it.id }
    }
    return remember(list, order) { TaskRules.inOrder(list, order) }
}

private const val REST_MS = 1_200L
