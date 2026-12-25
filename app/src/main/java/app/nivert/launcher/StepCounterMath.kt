package app.nivert.launcher

import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Stan licznika kroków zapisywany między odczytami czujnika TYPE_STEP_COUNTER.
 *
 * Czujnik podaje sumę kroków od uruchomienia telefonu, więc „dzisiaj” = suma − [baseline].
 * [lastTotal] pozwala wykryć restart telefonu (suma spada poniżej poprzedniego odczytu).
 */
data class StepCounterState(
    val day: String,
    val baseline: Long,
    val lastTotal: Long,
    val stepsToday: Int
)

object StepCounterMath {
    /**
     * Wylicza nowy stan po odczycie [totalSinceBoot] w dniu [today] (format ISO, np. "2026-12-20").
     *
     * - Nowy dzień albo brak poprzedniego stanu → liczymy od zera od bieżącego odczytu.
     * - Restart telefonu w tym samym dniu → przesuwamy bazę tak, żeby zachować kroki zliczone przed restartem.
     */
    fun next(previous: StepCounterState?, today: String, totalSinceBoot: Long): StepCounterState {
        if (previous == null || previous.day != today) {
            return StepCounterState(day = today, baseline = totalSinceBoot, lastTotal = totalSinceBoot, stepsToday = 0)
        }
        // Po restarcie licznik startuje od zera, więc dzisiaj = kroki sprzed restartu + bieżący odczyt.
        val rebooted = totalSinceBoot < previous.lastTotal
        val baseline = if (rebooted) -previous.stepsToday.toLong() else previous.baseline
        val steps = (totalSinceBoot - baseline).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        return StepCounterState(day = today, baseline = baseline, lastTotal = totalSinceBoot, stepsToday = steps)
    }
}

/** Kroki jednego dnia. [steps] = null oznacza, że z tego dnia nie ma zapisu. */
data class StepDay(val day: LocalDate, val steps: Int?)

/** Ostatnie siedem dni razem z dzisiejszym. */
data class StepWeek(val days: List<StepDay>) {
    val total: Int get() = days.sumOf { it.steps ?: 0 }

    /** Dzisiaj jeszcze trwa i zaniżałoby średnią, więc liczy się tylko wtedy, gdy nie ma innych dni. */
    val average: Int
        get() {
            val finished = days.dropLast(1).mapNotNull { it.steps }.ifEmpty { days.mapNotNull { it.steps } }
            return if (finished.isEmpty()) 0 else finished.average().roundToInt()
        }

    fun reached(goal: Int): Int = days.count { (it.steps ?: 0) >= goal }
}

/** Kroki z minionych dni, zapisane w jednej linijce ustawień: „2026-12-20=8123;2026-12-21=…”. */
object StepHistory {
    private const val KEEP_DAYS = 60L

    fun read(text: String?): Map<LocalDate, Int> = text.orEmpty().split(';').mapNotNull { part ->
        val (day, steps) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        val at = runCatching { LocalDate.parse(day) }.getOrNull() ?: return@mapNotNull null
        at to (steps.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null)
    }.toMap()

    fun write(days: Map<LocalDate, Int>): String = days.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" }

    fun with(days: Map<LocalDate, Int>, day: LocalDate, steps: Int): Map<LocalDate, Int> {
        val all = days + (day to steps)
        val oldest = all.keys.max().minusDays(KEEP_DAYS)
        return all.filterKeys { it > oldest }
    }

    fun week(days: Map<LocalDate, Int>, today: LocalDate, stepsToday: Int): StepWeek =
        StepWeek((6L downTo 0L).map { back -> today.minusDays(back).let { StepDay(it, if (back == 0L) stepsToday else days[it]) } })
}
