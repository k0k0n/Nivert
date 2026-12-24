package app.nivert.launcher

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
