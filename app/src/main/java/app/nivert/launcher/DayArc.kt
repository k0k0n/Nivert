package app.nivert.launcher

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.cos

// Oś dnia: cała doba na jednej linii, po której idzie słońce. Światło w karcie kończy się pod słońcem.

internal const val DAY_MINUTES = 1440

/** Wschód i zachód w minutach od północy. Mogą wyjść poza dobę, gdy prognoza jest z innej strefy niż telefon. */
data class SunTimes(val rise: Int, val set: Int)

/**
 * Droga słońca. Tak jak na niebie, w południe jest najwyżej, a horyzont przecina dokładnie o wschodzie i zachodzie.
 * Bez [sun] liczy się [alwaysDay]: dzień albo noc polarna, a gdy i tego nie wiadomo, zwykły dzień od 6 do 18.
 */
internal class DayArc(sun: SunTimes?, alwaysDay: Boolean? = null) {
    private val noon = if (sun != null) (sun.rise + sun.set) / 2f else DAY_MINUTES / 2f
    private val cut = cos(PI.toFloat() * (sun?.let { it.set - it.rise } ?: when (alwaysDay) { null -> DAY_MINUTES / 2; true -> DAY_MINUTES; false -> 0 }) / DAY_MINUTES)

    /** Jaka część wysokości linii leży nad horyzontem. Latem większa, zimą mniejsza, ale łagodniej niż naprawdę, żeby zmieściły się napisy. */
    val above: Float = 0.5f - cut / 2f * SEASON

    /** Wysokość nad horyzontem w częściach całej linii, pod nim ujemna. */
    fun height(minute: Float): Float {
        val raw = cos((minute - noon) * 2f * PI.toFloat() / DAY_MINUTES) - cut
        return if (raw >= 0f) bend(raw, 1f - cut, above) else -bend(-raw, 1f + cut, 1f - above)
    }

    /** 0 w dzień, 1 w nocy. O świcie i zmierzchu przechodzi płynnie. */
    fun night(minute: Float): Float = (0.5f - height(minute) / DUSK).coerceIn(0f, 1f)

    /** Ściska albo rozciąga jedną stronę horyzontu. Nachylenie przy samym horyzoncie jest po obu stronach to samo, więc linia się nie łamie. */
    private fun bend(raw: Float, most: Float, tall: Float): Float {
        if (most <= 0.0001f) return 0f
        val k = (most / (2f * tall) - 1f) / most
        return raw / 2f / (1f + k * raw)
    }

    private companion object {
        const val SEASON = 0.45f
        const val DUSK = 0.16f
    }
}

/** Miejsce linii w karcie o wymiarach w dp. Nad nią jest miejsce na dwa wiersze napisów. */
internal class ArcPlace(private val arc: DayArc, private val wide: Float, high: Float) {
    private val tall = (high - HEAD - FOOT).coerceAtLeast(24f)
    val horizon: Float = HEAD + arc.above * tall

    fun x(minute: Float): Float = SIDE + minute / DAY_MINUTES * (wide - 2f * SIDE)
    fun y(minute: Float): Float = horizon - arc.height(minute) * tall
    fun minute(x: Float): Float = ((x - SIDE) / (wide - 2f * SIDE).coerceAtLeast(1f) * DAY_MINUTES).coerceIn(0f, DAY_MINUTES - 1f)

    companion object {
        const val HEAD = 66f
        private const val FOOT = 18f
        private const val SIDE = 16f
    }
}

/** Wydarzenie na osi: od i do w minutach od północy dzisiejszego dnia. */
internal data class ArcEvent(val title: String, val from: Int, val to: Int)

/** Najbliższe wydarzenie. [left] to minuty do początku, a w trakcie do końca. */
internal data class ArcNext(val event: ArcEvent, val running: Boolean, val left: Int)

internal object DayPlan {
    /** Dzisiejsze wydarzenia z godziną. Te z wczoraj zaczynają się o północy, a te do jutra na niej kończą. */
    fun onArc(events: List<CalendarEventItem>, today: LocalDate, zone: ZoneId): List<ArcEvent> = events.mapNotNull { e ->
        if (e.isAllDay) return@mapNotNull null
        fun minute(ms: Long): Int {
            val at = Instant.ofEpochMilli(ms).atZone(zone)
            val day = at.toLocalDate()
            return if (day < today) 0 else if (day > today) DAY_MINUTES else at.hour * 60 + at.minute
        }
        val from = minute(e.startMs)
        val to = minute(maxOf(e.startMs, e.endMs))
        if (from >= DAY_MINUTES || to <= 0) null else ArcEvent(e.title, from, to)
    }.sortedBy { it.from }

    /** To, co trwa, a gdy nic nie trwa, to, co zaczyna się najwcześniej. Z kilku trwających ważniejsze jest ostatnio zaczęte. */
    fun next(events: List<ArcEvent>, now: Int): ArcNext? =
        events.lastOrNull { now in it.from until it.to }?.let { ArcNext(it, running = true, left = it.to - now) }
            ?: events.firstOrNull { it.from >= now }?.let { ArcNext(it, running = false, left = it.from - now) }

    /** Wydarzenie pod palcem. Krótkie łapie się też z małym zapasem, bo na osi ma tylko kilka pikseli. */
    fun under(events: List<ArcEvent>, minute: Int): ArcEvent? =
        events.lastOrNull { minute in it.from until it.to }
            ?: events.filter { it.to - it.from < REACH * 2 }.minByOrNull { gap(it, minute) }?.takeIf { gap(it, minute) <= REACH }

    private fun gap(e: ArcEvent, minute: Int) = if (minute < e.from) e.from - minute else (minute - e.to).coerceAtLeast(0)

    /** Palec wskazuje co pięć minut, bo dokładniej i tak nie trafi. */
    fun snapped(minute: Float): Int = ((minute / STEP + 0.5f).toInt() * STEP).coerceIn(0, DAY_MINUTES - 1)

    /** Godziny, w których trzeba parasola, po jednym znaku na dwie. */
    fun rain(chance: (hour: Int) -> Int?): List<Int> {
        val wet = (0 until 24).filter { (chance(it) ?: 0) >= WET }
        val marks = mutableListOf<Int>()
        for (h in wet) if (marks.isEmpty() || h - marks.last() >= 2) marks += h
        return marks
    }

    private const val REACH = 15
    private const val STEP = 5
    private const val WET = 50
}

/** O ile minut zegar w mieście z prognozy wyprzedza zegar w telefonie. */
internal fun WeatherData.ahead(phone: ZoneOffset): Int = offsetS?.let { (it - phone.totalSeconds) / 60 } ?: 0

/** Prognoza na godzinę najbliższą tej minucie dzisiejszego dnia w telefonie. Null, gdy pobrane dni jej nie obejmują. */
internal fun WeatherData.at(today: LocalDate, minute: Int, phone: ZoneOffset): HourPoint? {
    val since = firstDay?.let { today.toEpochDay() - it.toEpochDay() } ?: 0L
    val all = since * DAY_MINUTES + minute + ahead(phone) + 30
    val day = Math.floorDiv(all, DAY_MINUTES.toLong()).toInt()
    val hour = Math.floorMod(all, DAY_MINUTES.toLong()).toInt() / 60
    return hours.firstOrNull { it.day == day && it.hour == hour }
}

internal fun WeatherData.dayArc(today: LocalDate, phone: ZoneOffset): DayArc {
    val times = sun?.let { SunTimes(it.rise - ahead(phone), it.set - ahead(phone)) }
    if (times != null) return DayArc(times)
    val light = hours.filter { it.day == 0 }.map { it.isDay }.distinct()
    return DayArc(null, light.singleOrNull())
}

/** „2026-06-21T04:14” i „2026-06-21T21:01” z serwera. W dzień i noc polarną serwer podaje godziny bez sensu, wtedy null. */
internal fun sunTimes(rise: String?, set: String?): SunTimes? {
    val from = runCatching { LocalDateTime.parse(rise) }.getOrNull() ?: return null
    val to = runCatching { LocalDateTime.parse(set) }.getOrNull() ?: return null
    val length = Duration.between(from, to).toMinutes().toInt()
    if (length !in 1 until DAY_MINUTES - 1) return null
    val start = from.hour * 60 + from.minute
    return SunTimes(start, start + length)
}
