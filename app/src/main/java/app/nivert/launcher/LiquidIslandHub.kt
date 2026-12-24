package app.nivert.launcher

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Akcja z powiadomienia pokazywana w rozwiniętej wyspie (bez pól tekstowych typu „Odpowiedz”). */
data class IslandAction(val title: String, val intent: PendingIntent)

/** Nowe powiadomienie pokazywane na wyspie (z odpowiedzią i akcjami). */
data class IncomingNotification(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postTimeMs: Long,
    /** Od kiedy wolno je pokazać (po systemowym dymku). */
    val surfaceFromMs: Long,
    val clearable: Boolean,
    val replyLabel: String?,
    val contentIntent: PendingIntent?,
    val replyAction: Notification.Action?,
    val actions: List<IslandAction>
)

/**
 * Żywe aktywności z powiadomień (zasilane przez NivertNotificationListener).
 * PendingIntenty trzymamy obok modelu, żeby model został czysty i testowalny.
 */
object LiquidIslandHub {
    private val _activities = MutableStateFlow<List<IslandActivity>>(emptyList())
    val activities: StateFlow<List<IslandActivity>> = _activities.asStateFlow()

    @Volatile private var contentIntents: Map<String, PendingIntent> = emptyMap()
    @Volatile private var actionsByKey: Map<String, List<IslandAction>> = emptyMap()

    /** Do kiedy (System.currentTimeMillis) trwa systemowy dymek — wyspa jest wtedy schowana. */
    private val _headsUpUntil = MutableStateFlow(0L)
    val headsUpUntil: StateFlow<Long> = _headsUpUntil.asStateFlow()

    private val _incoming = MutableStateFlow<IncomingNotification?>(null)
    val incoming: StateFlow<IncomingNotification?> = _incoming.asStateFlow()

    @Volatile private var knownKeys: Set<String> = emptySet()
    @Volatile private var listenerRef: WeakReference<NotificationListenerService>? = null

    fun attachListener(service: NotificationListenerService?) {
        listenerRef = service?.let { WeakReference(it) }
    }

    fun clear() {
        _activities.value = emptyList()
        contentIntents = emptyMap()
        actionsByKey = emptyMap()
        _incoming.value = null
        knownKeys = emptySet()
    }

    /**
     * Wywoływane dla każdego nowego/zaktualizowanego powiadomienia, zanim odświeżymy listę.
     * Ustala, czy system pokaże dymek (wyspa ustępuje) i czy pokazać je potem na wyspie.
     */
    fun onPosted(sbn: StatusBarNotification, ranking: NotificationListenerService.RankingMap?, ownPackage: String) {
        try {
            val n = sbn.notification
            val ex = n.extras
            val r = NotificationListenerService.Ranking()
            val hasRanking = ranking?.getRanking(sbn.key, r) == true
            val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = (ex?.getCharSequence(Notification.EXTRA_TEXT) ?: ex?.getCharSequence(Notification.EXTRA_BIG_TEXT))
                ?.toString()?.trim().orEmpty()
            val facts = IncomingFacts(
                packageName = sbn.packageName,
                ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0,
                clearable = sbn.isClearable,
                groupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
                category = n.category,
                importance = if (hasRanking) r.importance else IncomingRules.IMPORTANCE_DEFAULT,
                matchesInterruptionFilter = !hasRanking || r.matchesInterruptionFilter(),
                suspended = hasRanking && r.isSuspended,
                isUpdate = sbn.key in knownKeys,
                onlyAlertOnce = (n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
                title = title,
                text = text
            )
            // Lista odświeża się z opóźnieniem, więc drugi wpis z serii musi już być rozpoznany jako zmiana.
            knownKeys = knownKeys + sbn.key
            val now = System.currentTimeMillis()
            val headsUp = IncomingRules.showsHeadsUp(facts)
            if (headsUp) {
                _headsUpUntil.value = maxOf(_headsUpUntil.value, now + IncomingRules.HEADS_UP_HOLD_MS)
            }
            if (!IncomingRules.shouldSurface(facts, ownPackage)) return

            val replyAction = n.actions?.firstOrNull { a ->
                a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true
            }
            val otherActions = n.actions
                ?.filter { it.actionIntent != null && it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }
                ?.take(2)
                ?.map { IslandAction(it.title.toString(), it.actionIntent) }
                .orEmpty()
            _incoming.value = IncomingNotification(
                key = sbn.key,
                packageName = sbn.packageName,
                title = title,
                text = text,
                postTimeMs = now,
                surfaceFromMs = IncomingRules.surfaceFrom(now, headsUp),
                clearable = sbn.isClearable,
                replyLabel = replyAction?.title?.toString()?.takeIf { it.isNotBlank() },
                contentIntent = n.contentIntent,
                replyAction = replyAction,
                actions = otherActions
            )
        } catch (e: Exception) {
            Log.w("Nivert/Island", "Nie udało się odczytać nowego powiadomienia", e)
        }
    }

    /** Zdjęte powiadomienie, które wróci, jest znowu nowe. */
    fun onRemoved(key: String) {
        knownKeys = knownKeys - key
    }

    /** Wyspa skończyła z powiadomieniem (minął czas, odpowiedź, odrzucenie). */
    fun consumeIncoming(key: String) {
        if (_incoming.value?.key == key) _incoming.value = null
    }

    /** Odpowiedź tekstem przez RemoteInput (jak z systemowego powiadomienia). */
    fun reply(context: Context, incoming: IncomingNotification, message: String): Boolean {
        val action = incoming.replyAction ?: return false
        val inputs = action.remoteInputs ?: return false
        if (message.isBlank()) return false
        return try {
            val intent = Intent()
            val results = Bundle()
            inputs.forEach { results.putCharSequence(it.resultKey, message) }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            action.actionIntent.send(context, 0, intent)
            consumeIncoming(incoming.key)
            true
        } catch (e: Exception) {
            Log.w("Nivert/Island", "Nie udało się wysłać odpowiedzi", e)
            false
        }
    }

    /** Odrzuca powiadomienie także z systemowej szuflady. */
    fun dismiss(incoming: IncomingNotification): Boolean {
        consumeIncoming(incoming.key)
        val listener = listenerRef?.get() ?: return false
        return try {
            listener.cancelNotification(incoming.key)
            true
        } catch (e: Exception) {
            Log.w("Nivert/Island", "Nie udało się odrzucić powiadomienia", e)
            false
        }
    }

    fun openIncoming(context: Context, incoming: IncomingNotification, fallbackLaunch: (String) -> Unit) {
        consumeIncoming(incoming.key)
        val pi = incoming.contentIntent
        if (pi == null || !send(context, pi)) fallbackLaunch(incoming.packageName)
    }

    fun updateFromStatusBarNotifications(list: Array<StatusBarNotification>?, ownPackage: String) {
        if (list == null) {
            clear()
            return
        }
        val found = mutableListOf<IslandActivity>()
        val intents = HashMap<String, PendingIntent>()
        val actions = HashMap<String, List<IslandAction>>()
        for (sbn in list) {
            val activity = try {
                LiquidIslandRules.classify(factsOf(sbn), ownPackage)
            } catch (e: Exception) {
                Log.w("Nivert/Island", "Nie udało się odczytać powiadomienia", e)
                null
            } ?: continue
            found += activity
            sbn.notification.contentIntent?.let { intents[activity.key] = it }
            val acts = sbn.notification.actions
                ?.filter { it.actionIntent != null && it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }
                ?.take(3)
                ?.map { IslandAction(it.title.toString(), it.actionIntent) }
                .orEmpty()
            if (acts.isNotEmpty()) actions[activity.key] = acts
        }
        contentIntents = intents
        actionsByKey = actions
        knownKeys = list.mapTo(HashSet()) { it.key }
        // Powiadomienie zniknęło (przeczytane gdzie indziej, odrzucone w szufladzie) — zdejmij z wyspy.
        _incoming.value?.let { inc -> if (inc.key !in knownKeys) _incoming.value = null }
        _activities.value = LiquidIslandRules.arrange(found)
    }

    fun actionsFor(key: String): List<IslandAction> = actionsByKey[key].orEmpty()

    /** Otwiera aktywność jak stuknięcie w powiadomienie; bez intencji — przez zwykłe uruchomienie aplikacji. */
    fun open(context: Context, activity: IslandActivity, fallbackLaunch: (String) -> Unit) {
        val pi = contentIntents[activity.key]
        if (pi == null || !send(context, pi)) fallbackLaunch(activity.packageName)
    }

    fun runAction(context: Context, action: IslandAction): Boolean = send(context, action.intent)

    fun runIncomingAction(context: Context, incoming: IncomingNotification, action: IslandAction): Boolean {
        consumeIncoming(incoming.key)
        return send(context, action.intent)
    }

    private fun send(context: Context, pi: PendingIntent): Boolean = try {
        // Android 14+: launcher jest na wierzchu, więc wyraźnie pozwala intencji innej aplikacji otworzyć ekran.
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }
        pi.send(context, 0, null, null, null, null, options)
        true
    } catch (e: PendingIntent.CanceledException) {
        false
    } catch (e: Exception) {
        Log.w("Nivert/Island", "Nie udało się wysłać intencji", e)
        false
    }

    private fun factsOf(sbn: StatusBarNotification): NotificationFacts {
        val n = sbn.notification
        val ex = n.extras
        val template = ex?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        val isMedia = template.contains("MediaStyle") || ex?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        return NotificationFacts(
            key = sbn.key,
            packageName = sbn.packageName,
            category = n.category,
            ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0,
            foregroundService = (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            groupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            subText = ex?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(),
            progress = ex?.getInt(Notification.EXTRA_PROGRESS, 0) ?: 0,
            progressMax = ex?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0,
            progressIndeterminate = ex?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) == true,
            usesChronometer = ex?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) == true,
            chronometerCountDown = ex?.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false) == true,
            whenMs = n.`when`,
            postTimeMs = sbn.postTime,
            isMediaStyle = isMedia
        )
    }
}
