package app.nivert.launcher

// Liquid Island — logika bez Androida: które trwające powiadomienia są „żywą aktywnością”
// (połączenie, nawigacja, minutnik/stoper, postęp), jak je ułożyć i jak formatować czas.
// Muzyka przychodzi osobno z MediaHub (sesje multimediów), więc powiadomienia MediaStyle są pomijane.

enum class IslandKind(val priority: Int) {
    /** Nowe powiadomienie (wiadomość) pokazane na chwilę na wyspie, z odpowiedzią i akcjami. */
    MESSAGE(-1),
    CALL(0),
    NAVIGATION(1),
    TIMER(2),
    PROGRESS(3),
    MEDIA(4)
}

/** Fakty wyciągnięte z powiadomienia (bez typów Androida, żeby dało się je testować). */
data class NotificationFacts(
    val key: String,
    val packageName: String,
    val category: String? = null,
    val ongoing: Boolean = false,
    val foregroundService: Boolean = false,
    val groupSummary: Boolean = false,
    val title: String = "",
    val text: String = "",
    val subText: String = "",
    val progress: Int = 0,
    val progressMax: Int = 0,
    val progressIndeterminate: Boolean = false,
    val usesChronometer: Boolean = false,
    val chronometerCountDown: Boolean = false,
    val whenMs: Long = 0L,
    val postTimeMs: Long = 0L,
    val isMediaStyle: Boolean = false
)

data class IslandActivity(
    val key: String,
    val packageName: String,
    val kind: IslandKind,
    val title: String,
    val subtitle: String = "",
    /** 0..1 albo null, gdy brak paska postępu. */
    val progress: Float? = null,
    val indeterminate: Boolean = false,
    /** Czas odniesienia stopera/minutnika (System.currentTimeMillis), null = bez licznika. */
    val chronometerBaseMs: Long? = null,
    val countDown: Boolean = false,
    val isPlaying: Boolean = false,
    val postTimeMs: Long = 0L
)

object LiquidIslandRules {
    // Stałe kategorii z android.app.Notification (wartości tekstowe, stabilne od API 21/31).
    const val CATEGORY_CALL = "call"
    const val CATEGORY_NAVIGATION = "navigation"
    const val CATEGORY_STOPWATCH = "stopwatch"
    const val CATEGORY_TRANSPORT = "transport"
    const val CATEGORY_ALARM = "alarm"

    /** Ile wstrzymana muzyka zostaje jeszcze na wyspie. */
    const val MEDIA_PAUSED_GRACE_MS = 3 * 60 * 1000L

    fun classify(f: NotificationFacts, ownPackage: String): IslandActivity? {
        if (f.groupSummary || f.packageName == ownPackage) return null
        if (f.isMediaStyle || f.category == CATEGORY_TRANSPORT) return null
        val persistent = f.ongoing || f.foregroundService
        val title = f.title.ifBlank { f.text }.trim()
        val subtitle = (if (f.title.isBlank()) f.subText else f.text.ifBlank { f.subText }).trim()
        val chronoBase = f.whenMs.takeIf { f.usesChronometer && it > 0L }

        val kind = when {
            f.category == CATEGORY_CALL && persistent -> IslandKind.CALL
            f.category == CATEGORY_NAVIGATION && persistent -> IslandKind.NAVIGATION
            f.category == CATEGORY_STOPWATCH && persistent -> IslandKind.TIMER
            f.usesChronometer && persistent && f.category != CATEGORY_ALARM -> IslandKind.TIMER
            persistent && (f.progressMax > 0 || f.progressIndeterminate) -> IslandKind.PROGRESS
            else -> return null
        }
        val progress = if (f.progressMax > 0 && !f.progressIndeterminate) {
            (f.progress.toFloat() / f.progressMax).coerceIn(0f, 1f)
        } else {
            null
        }
        return IslandActivity(
            key = f.key,
            packageName = f.packageName,
            kind = kind,
            title = title,
            subtitle = if (subtitle == title) "" else subtitle,
            progress = progress,
            indeterminate = f.progressIndeterminate,
            chronometerBaseMs = chronoBase,
            countDown = f.chronometerCountDown,
            postTimeMs = f.postTimeMs
        )
    }

    fun shouldShowMedia(
        hasSession: Boolean,
        title: String,
        isPlaying: Boolean,
        lastPlayingAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (!hasSession || title.isBlank()) return false
        return isPlaying || (lastPlayingAtMs > 0L && nowMs - lastPlayingAtMs in 0..MEDIA_PAUSED_GRACE_MS)
    }

    /**
     * Kolejność: połączenie > nawigacja > minutnik > postęp > muzyka, w obrębie rodzaju najnowsze.
     * Jedna aktywność danego rodzaju na aplikację (np. kilka pobierań z jednego sklepu = jedno).
     */
    fun arrange(activities: List<IslandActivity>): List<IslandActivity> =
        activities
            .sortedWith(compareBy<IslandActivity> { it.kind.priority }.thenByDescending { it.postTimeMs })
            .distinctBy { it.packageName to it.kind }

    /**
     * Po czym pamiętamy odsuniętą aktywność: rodzaj + aplikacja. Nie klucz ani tytuł, bo wtedy
     * odsunięta muzyka wracałaby przy każdym utworze, a pobieranie przy każdym kolejnym pliku.
     */
    fun dismissId(activity: IslandActivity): String = "${activity.kind.name}|${activity.packageName}"

    fun withoutDismissed(activities: List<IslandActivity>, dismissed: Set<String>): List<IslandActivity> =
        if (dismissed.isEmpty()) activities else activities.filterNot { dismissId(it) in dismissed }

    /**
     * Zapomina odsunięcia aktywności, które się skończyły, żeby następna (nowe połączenie, nowy minutnik)
     * znów się pokazała. Muzyka z [keepMedia] zostaje: między utworami sesja potrafi na moment zniknąć.
     */
    fun pruneDismissed(dismissed: Set<String>, present: Set<String>, keepMedia: Boolean): Set<String> =
        dismissed.filterTo(HashSet()) {
            it in present || (keepMedia && it.startsWith("${IslandKind.MEDIA.name}|"))
        }

    /** „4:05”, „1:02:09”; ujemne liczone jako 0. */
    fun formatDuration(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Tekst licznika: stoper liczy od bazy w górę, minutnik do bazy w dół. */
    /**
     * Czy wyspa musi co sekundę sprawdzać czas: licznik, karta z paskiem postępu, wstrzymana muzyka, która za chwilę zniknie ([lingers]),
     * albo powiadomienie, które ma się pokazać lub schować ([waits]).
     */
    fun needsClock(activities: List<IslandActivity>, lingers: Boolean, expanded: Boolean, waits: Boolean): Boolean =
        waits || expanded || lingers || activities.any { it.chronometerBaseMs != null }

    fun chronometerText(activity: IslandActivity, nowMs: Long): String? {
        val base = activity.chronometerBaseMs ?: return null
        return if (activity.countDown) formatDuration(base - nowMs) else formatDuration(nowMs - base)
    }
}

/** Fakty o świeżo opublikowanym powiadomieniu i jego randze (ważność, tryb Nie przeszkadzać). */
data class IncomingFacts(
    val packageName: String,
    val ongoing: Boolean = false,
    val clearable: Boolean = true,
    val groupSummary: Boolean = false,
    val category: String? = null,
    /** Ważność kanału jak NotificationManager.IMPORTANCE_* (3 = domyślna, 4 = wysoka). */
    val importance: Int = IncomingRules.IMPORTANCE_DEFAULT,
    val matchesInterruptionFilter: Boolean = true,
    val suspended: Boolean = false,
    /** Aktualizacja istniejącego powiadomienia (ten sam klucz). */
    val isUpdate: Boolean = false,
    val onlyAlertOnce: Boolean = false,
    val title: String = "",
    val text: String = ""
)

/**
 * Kiedy wyspa ustępuje systemowi i kiedy pokazuje nowe powiadomienie.
 * Android nie pozwala wyciszyć cudzych dymków (heads-up), więc przy powiadomieniu o wysokiej
 * ważności wyspa chowa się na czas dymka, a potem na chwilę pokazuje je u siebie — interaktywnie.
 */
object IncomingRules {
    const val IMPORTANCE_DEFAULT = 3
    const val IMPORTANCE_HIGH = 4
    /** Ile trwa systemowy dymek (z zapasem); w tym czasie wyspa jest schowana. */
    const val HEADS_UP_HOLD_MS = 5_500L
    /** Ile nowe powiadomienie wisi na wyspie, jeśli go nie dotkniesz. */
    const val VISIBLE_MS = 9_000L

    private val skippedCategories = setOf(
        "call", "navigation", "transport", "progress", "service", "status", "sys", "alarm", "stopwatch"
    )

    /** Czy powiadomienie w ogóle sygnalizuje (dźwięk/dymek), a nie tylko cicho się aktualizuje. */
    fun alerts(f: IncomingFacts): Boolean =
        f.matchesInterruptionFilter &&
            !f.suspended &&
            !f.groupSummary &&
            !(f.isUpdate && f.onlyAlertOnce) &&
            f.importance >= IMPORTANCE_DEFAULT

    /** Czy system pokaże dymek u góry ekranu (wtedy wyspa ustępuje). */
    fun showsHeadsUp(f: IncomingFacts): Boolean = alerts(f) && f.importance >= IMPORTANCE_HIGH

    /** Czy pokazać je na wyspie jako wiadomość z akcjami. */
    fun shouldSurface(f: IncomingFacts, ownPackage: String): Boolean =
        alerts(f) &&
            f.packageName != ownPackage &&
            !f.ongoing &&
            f.clearable &&
            f.category !in skippedCategories &&
            (f.title.isNotBlank() || f.text.isNotBlank())

    /** Od kiedy wyspa może pokazać powiadomienie (po systemowym dymku). */
    fun surfaceFrom(postTimeMs: Long, headsUp: Boolean): Long =
        if (headsUp) postTimeMs + HEADS_UP_HOLD_MS else postTimeMs

    /** Czy powiadomienie jest teraz na wyspie: po dymku i przez [VISIBLE_MS], albo dopóki jest rozwinięte. */
    fun isSurfaced(surfaceFromMs: Long, nowMs: Long, expanded: Boolean): Boolean =
        nowMs >= surfaceFromMs && (expanded || nowMs < surfaceFromMs + VISIBLE_MS)
}
