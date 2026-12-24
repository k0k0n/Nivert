package app.nivert.launcher

import java.time.LocalDate

/**
 * Dzienny nawyk z postępem liczonym w krokach (np. 8 szklanek wody, 30 minut czytania).
 *
 * - [target] — ile jednostek dziennie to „zrobione” (1 = zwykłe odhaczenie, jak dawniej).
 * - [step] — o ile rośnie postęp po jednym dotknięciu w widżecie.
 * - [unit] — krótka etykieta jednostki (np. „szkl.”, „min”, „str.”), może być pusta.
 * - [progress] liczy się tylko w dniu [progressDate]; następnego dnia startuje od zera.
 *
 * Plik nie zależy od Androida, więc logikę testuje `HabitProgressTest` na JVM.
 */
data class HabitItem(
    val id: String,
    val title: String,
    val streak: Int = 0,
    val lastCompletedDate: String = "",
    val target: Int = 1,
    val step: Int = 1,
    val unit: String = "",
    val progress: Int = 0,
    val progressDate: String = ""
)

object HabitProgress {
    const val MAX_TARGET = 999
    const val MAX_UNIT_LENGTH = 8

    /** Gotowe ustawienia dla domyślnych nawyków (też migracja zapisów sprzed wersji z postępem). */
    data class Preset(val target: Int, val step: Int, val unit: String)

    val defaultPresets: Map<String, Preset> = mapOf(
        "habit_water" to Preset(target = 8, step = 1, unit = "szkl."),
        "habit_workout" to Preset(target = 30, step = 10, unit = "min"),
        "habit_read" to Preset(target = 20, step = 5, unit = "str.")
    )

    /** Przycina wartości do sensownych granic (dane z dysku albo z edytora). */
    fun sanitize(h: HabitItem): HabitItem {
        val target = h.target.coerceIn(1, MAX_TARGET)
        val step = h.step.coerceIn(1, target)
        return h.copy(
            streak = h.streak.coerceAtLeast(0),
            target = target,
            step = step,
            unit = h.unit.trim().take(MAX_UNIT_LENGTH),
            progress = h.progress.coerceIn(0, target)
        )
    }

    /** Dzisiejszy postęp. Stary zapis (odhaczone bez licznika) liczy się jako pełny cel. */
    fun progressToday(h: HabitItem, today: LocalDate): Int {
        val iso = today.toString()
        val target = h.target.coerceAtLeast(1)
        return when {
            h.progressDate == iso -> h.progress.coerceIn(0, target)
            h.lastCompletedDate == iso -> target
            else -> 0
        }
    }

    fun isDoneToday(h: HabitItem, today: LocalDate): Boolean =
        progressToday(h, today) >= h.target.coerceAtLeast(1)

    /** Seria widoczna dziś: przepada, gdy wczoraj i dziś nic nie zrobiono. */
    fun visibleStreak(h: HabitItem, today: LocalDate): Int {
        val last = h.lastCompletedDate
        return if (last == today.toString() || last == today.minusDays(1).toString()) h.streak else 0
    }

    /** Tekst postępu do widżetu, np. „3/8 szkl.”. Dla nawyków typu odhacz — pusty. */
    fun progressLabel(h: HabitItem, today: LocalDate): String {
        if (h.target <= 1) return ""
        val base = "${progressToday(h, today)}/${h.target}"
        return if (h.unit.isBlank()) base else "$base ${habitUnit(h.unit)}"
    }

    /**
     * Jedno dotknięcie w widżecie.
     * - nawyk 1×: przełącza zrobione/niezrobione (jak dawniej),
     * - nawyk z celem: dodaje [HabitItem.step], aż do celu (dalej nic nie robi — cofanie to [decrement]).
     */
    fun tap(h: HabitItem, today: LocalDate): HabitItem {
        val target = h.target.coerceAtLeast(1)
        if (target == 1) {
            return if (isDoneToday(h, today)) decrement(h, today) else increment(h, today)
        }
        return increment(h, today)
    }

    fun increment(h: HabitItem, today: LocalDate): HabitItem {
        val target = h.target.coerceAtLeast(1)
        val before = progressToday(h, today)
        if (before >= target) return h
        val after = (before + h.step.coerceAtLeast(1)).coerceAtMost(target)
        val updated = h.copy(progress = after, progressDate = today.toString())
        return if (after >= target) markCompleted(updated, today) else updated
    }

    fun decrement(h: HabitItem, today: LocalDate): HabitItem {
        val target = h.target.coerceAtLeast(1)
        val before = progressToday(h, today)
        if (before <= 0) return h
        val after = (before - h.step.coerceAtLeast(1)).coerceAtLeast(0)
        val updated = h.copy(progress = after, progressDate = today.toString())
        return if (before >= target && after < target) unmarkCompleted(updated, today) else updated
    }

    private fun markCompleted(h: HabitItem, today: LocalDate): HabitItem {
        val todayIso = today.toString()
        if (h.lastCompletedDate == todayIso) return h
        val yesterdayIso = today.minusDays(1).toString()
        val nextStreak = if (h.lastCompletedDate == yesterdayIso) h.streak + 1 else 1
        return h.copy(lastCompletedDate = todayIso, streak = nextStreak)
    }

    /**
     * Cofa dzisiejsze ukończenie. Jeśli seria trwa dalej, ostatnim dniem zostaje wczoraj —
     * dzięki temu ponowne ukończenie dziś ją kontynuuje, zamiast zaczynać od 1.
     */
    private fun unmarkCompleted(h: HabitItem, today: LocalDate): HabitItem {
        if (h.lastCompletedDate != today.toString()) return h
        val remaining = (h.streak - 1).coerceAtLeast(0)
        return h.copy(
            streak = remaining,
            lastCompletedDate = if (remaining > 0) today.minusDays(1).toString() else ""
        )
    }
}
