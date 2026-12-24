package app.nivert.launcher

import androidx.annotation.StringRes
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

// Inteligentne sugestie liczone w całości na telefonie.
// Czysta logika bez Androida: zdarzenia uruchomień + bieżący kontekst → ranking aplikacji.

/** Jedno uruchomienie aplikacji z launchera wraz z kontekstem z tej chwili. */
data class LaunchEvent(
    val packageName: String,
    val timestampMs: Long,
    /** Minuta doby w strefie lokalnej (0..1439), zapisana w chwili uruchomienia. */
    val minuteOfDay: Int,
    /** Dzień tygodnia 1..7 (poniedziałek = 1), jak w java.time. */
    val dayOfWeek: Int,
    val headphones: Boolean = false,
    val charging: Boolean = false,
    /** Aplikacja uruchomiona tuż wcześniej (w oknie [SmartSuggestions.SEQUENCE_WINDOW_MS]). */
    val previousPackage: String? = null
)

/** Kontekst „teraz”, dla którego liczymy sugestie. */
data class SuggestionContext(
    val nowMs: Long,
    val minuteOfDay: Int,
    val dayOfWeek: Int,
    val headphones: Boolean = false,
    val charging: Boolean = false
)

enum class SuggestionReason(@StringRes private val labelRes: Int) {
    AFTER_APP(R.string.usually_next),
    HEADPHONES(R.string.headphones_connected),
    CHARGING(R.string.while_charging),
    TIME_OF_DAY(R.string.around_this_time),
    FREQUENT(R.string.often_used);

    val label: String get() = str(labelRes)
}

data class ScoredSuggestion(
    val packageName: String,
    val score: Double,
    val reason: SuggestionReason
)

object SmartSuggestions {
    const val MAX_EVENTS = 800
    const val SEQUENCE_WINDOW_MS = 10 * 60 * 1000L
    private const val HALF_LIFE_DAYS = 14.0
    private const val TIME_SIGMA_HOURS = 1.25
    private const val DAY_MS = 24 * 60 * 60 * 1000.0
    /** Poniżej tylu zdarzeń ranking uzupełniamy licznikami użycia (zimny start). */
    const val MIN_EVENTS_FOR_MODEL = 8

    /** Dopisuje zdarzenie (z poprzednią aplikacją, jeśli była niedawno) i przycina historię. */
    fun record(events: List<LaunchEvent>, event: LaunchEvent, maxEvents: Int = MAX_EVENTS): List<LaunchEvent> {
        val last = events.lastOrNull()
        val withPrev = if (
            event.previousPackage == null &&
            last != null &&
            last.packageName != event.packageName &&
            event.timestampMs - last.timestampMs in 0..SEQUENCE_WINDOW_MS
        ) {
            event.copy(previousPackage = last.packageName)
        } else {
            event
        }
        val combined = events + withPrev
        return if (combined.size > maxEvents) combined.takeLast(maxEvents) else combined
    }

    /** Odległość na tarczy zegara w godzinach (0..12). */
    fun circularHourDistance(minuteA: Int, minuteB: Int): Double {
        val d = abs(minuteA - minuteB) % 1440
        return min(d, 1440 - d) / 60.0
    }

    private fun isWeekend(dayOfWeek: Int) = dayOfWeek == 6 || dayOfWeek == 7

    /**
     * Ranking: dla każdej aplikacji sumujemy jej uruchomienia ważone
     * świeżością (półokres 14 dni) × podobieństwem pory dnia (gauss, σ = 1,25 h) ×
     * zgodnością typu dnia (roboczy/weekend) × zgodnością kontekstu (słuchawki, ładowanie).
     * Osobno liczymy sekwencje („po aplikacji X zwykle otwierasz Y”), jeśli X uruchomiono przed chwilą.
     */
    fun rank(
        events: List<LaunchEvent>,
        context: SuggestionContext,
        candidates: Set<String>,
        excluded: Set<String> = emptySet(),
        fallbackUsage: Map<String, Int> = emptyMap(),
        limit: Int = 4
    ): List<ScoredSuggestion> {
        if (limit <= 0) return emptyList()
        val allowed = candidates - excluded
        val lastEvent = events.lastOrNull()
        val recentPrev = lastEvent?.takeIf { context.nowMs - it.timestampMs in 0..SEQUENCE_WINDOW_MS }?.packageName

        class Acc {
            var total = 0.0
            var time = 0.0
            var sequence = 0.0
            var headphones = 0.0
            var charging = 0.0
            var weightSum = 0.0
        }
        val acc = HashMap<String, Acc>()
        val nowWeekend = isWeekend(context.dayOfWeek)

        for (e in events) {
            if (e.packageName !in allowed) continue
            val ageDays = ((context.nowMs - e.timestampMs) / DAY_MS).coerceAtLeast(0.0)
            val decay = 0.5.pow(ageDays / HALF_LIFE_DAYS)
            val hours = circularHourDistance(e.minuteOfDay, context.minuteOfDay)
            val timeSim = exp(-(hours * hours) / (2 * TIME_SIGMA_HOURS * TIME_SIGMA_HOURS))
            val dayMatch = if (isWeekend(e.dayOfWeek) == nowWeekend) 1.0 else 0.55
            val headphonesFactor = when {
                context.headphones && e.headphones -> 1.9
                context.headphones -> 0.85
                e.headphones -> 0.6
                else -> 1.0
            }
            val chargingFactor = when {
                context.charging && e.charging -> 1.35
                context.charging -> 0.95
                e.charging -> 0.85
                else -> 1.0
            }
            val base = decay * dayMatch * headphonesFactor * chargingFactor
            val a = acc.getOrPut(e.packageName) { Acc() }
            val timePart = base * timeSim
            val freqPart = base * 0.22
            a.time += timePart
            a.total += timePart + freqPart
            a.weightSum += decay
            if (e.headphones) a.headphones += decay
            if (e.charging) a.charging += decay
            if (recentPrev != null && e.previousPackage == recentPrev && e.packageName != recentPrev) {
                val seq = decay * 1.6
                a.sequence += seq
                a.total += seq
            }
        }

        val modelReady = events.size >= MIN_EVENTS_FOR_MODEL
        val scored = acc.mapNotNull { (pkg, a) ->
            if (a.total <= 0.0) return@mapNotNull null
            val reason = when {
                a.sequence > a.total * 0.4 -> SuggestionReason.AFTER_APP
                context.headphones && a.weightSum > 0 && a.headphones / a.weightSum > 0.5 -> SuggestionReason.HEADPHONES
                context.charging && a.weightSum > 0 && a.charging / a.weightSum > 0.6 -> SuggestionReason.CHARGING
                a.time > a.total * 0.55 -> SuggestionReason.TIME_OF_DAY
                else -> SuggestionReason.FREQUENT
            }
            ScoredSuggestion(pkg, a.total, reason)
        }.sortedWith(compareByDescending<ScoredSuggestion> { it.score }.thenBy { it.packageName })

        val primary = if (modelReady) scored.take(limit) else scored.take(limit / 2)
        if (primary.size >= limit) return primary

        // Zimny start / mało danych: dopełnij najczęściej używanymi.
        val taken = primary.map { it.packageName }.toMutableSet()
        val usageFill = fallbackUsage.entries
            .filter { it.key in allowed && it.value > 0 && it.key !in taken }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { ScoredSuggestion(it.key, 0.0, SuggestionReason.FREQUENT) }
        val modelFill = scored.filter { it.packageName !in taken }
        // Przy małej historii liczniki użycia są pewniejsze niż model, więc idą pierwsze.
        val rest = if (modelReady) modelFill + usageFill else usageFill + modelFill
        val out = primary.toMutableList()
        for (s in rest) {
            if (out.size >= limit) break
            if (taken.add(s.packageName)) out.add(s)
        }
        return out
    }

    // ---- Zapis: jedna linia na zdarzenie, pola rozdzielone tabulatorem. ----

    fun encode(events: List<LaunchEvent>): String = buildString {
        for (e in events) {
            append(e.timestampMs).append('\t')
            append(e.minuteOfDay).append('\t')
            append(e.dayOfWeek).append('\t')
            append((if (e.headphones) 1 else 0) or (if (e.charging) 2 else 0)).append('\t')
            append(e.packageName).append('\t')
            append(e.previousPackage.orEmpty()).append('\n')
        }
    }

    fun decode(raw: String?): List<LaunchEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 5) return@mapNotNull null
            val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
            val minute = parts[1].toIntOrNull()?.takeIf { it in 0..1439 } ?: return@mapNotNull null
            val dow = parts[2].toIntOrNull()?.takeIf { it in 1..7 } ?: return@mapNotNull null
            val flags = parts[3].toIntOrNull() ?: 0
            val pkg = parts[4].takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LaunchEvent(
                packageName = pkg,
                timestampMs = ts,
                minuteOfDay = minute,
                dayOfWeek = dow,
                headphones = (flags and 1) != 0,
                charging = (flags and 2) != 0,
                previousPackage = parts.getOrNull(5)?.takeIf { it.isNotBlank() }
            )
        }.toList().takeLast(MAX_EVENTS)
    }
}
