package app.nivert.launcher

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationPreviewItem(
    val title: String,
    val text: String,
    val postTime: Long
)

data class LiveTileData(
    val count: Int = 0,
    val title: String = "",
    val text: String = "",
    val recentMessages: List<NotificationPreviewItem> = emptyList(),
    /** Niektórych powiadomień system nie pozwala usunąć. */
    val canClear: Boolean = true
)

object NotificationHub {
    private val _notifications = MutableStateFlow<Map<String, LiveTileData>>(emptyMap())
    val notifications: StateFlow<Map<String, LiveTileData>> = _notifications.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    /** Znika od razu, a lista z systemu i tak przychodzi chwilę później. */
    internal fun forget(packageName: String) {
        _notifications.value = _notifications.value - packageName
    }

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
        if (!connected) {
            _notifications.value = emptyMap()
        }
    }

    fun updateFromStatusBarNotifications(list: Array<StatusBarNotification>?) {
        if (list == null) {
            _notifications.value = emptyMap()
            return
        }
        val grouped = mutableMapOf<String, MutableList<StatusBarNotification>>()
        for (sbn in list) {
            val flags = sbn.notification.flags
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            if (isGroupSummary || isOngoing) continue
            grouped.getOrPut(sbn.packageName) { mutableListOf() }.add(sbn)
        }

        // Najświeższa aplikacja pierwsza: widżet pokazuje tylko dwie.
        val newestFirst = grouped.entries.sortedByDescending { (_, items) -> items.maxOf { it.postTime } }.associate { it.toPair() }
        val mapped = newestFirst.mapValues { (_, items) ->
            val sorted = items.sortedByDescending { it.postTime }
            val previews = sorted.mapNotNull { sbn ->
                val ex = sbn.notification.extras
                val t = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val bigTxt = ex?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
                val rawTxt = ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val msg = bigTxt.ifEmpty { rawTxt }
                if (t.isEmpty() && msg.isEmpty()) null
                else NotificationPreviewItem(title = t, text = msg, postTime = sbn.postTime)
            }.distinctBy { "${it.title}|${it.text}" }.take(2)

            val latest = previews.firstOrNull()
            LiveTileData(
                count = items.size,
                title = latest?.title.orEmpty(),
                text = latest?.text.orEmpty(),
                recentMessages = previews,
                canClear = items.any { it.isClearable }
            )
        }
        _notifications.value = mapped
    }

    fun isPermissionGranted(context: Context): Boolean =
        // Dokładne porównanie nazwy pakietu zamiast `contains` na surowym ciągu z ustawień
        // (np. „app.nivert.launcher.debug” nie może dawać fałszywego trafienia).
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
}

class NivertNotificationListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var refreshPending = false
    private var lastRefreshMs = -REFRESH_GAP_MS
    /** Coś się zmieniło, gdy pulpitu nie było widać. */
    private var missed = false
    private var connected = false
    private val refresh = Runnable {
        refreshPending = false
        refreshNotifications()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        running = WeakReference(this)
        NotificationHub.setConnected(true)
        LiquidIslandHub.attachListener(this)
        requestRefresh()
        MediaHub.bind(applicationContext)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        connected = false
        if (running?.get() === this) running = null
        handler.removeCallbacks(refresh)
        refreshPending = false
        NotificationHub.setConnected(false)
        LiquidIslandHub.attachListener(null)
        LiquidIslandHub.clear()
        MediaHub.unbind()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        if (sbn != null) LiquidIslandHub.onPosted(sbn, rankingMap, packageName)
        requestRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) LiquidIslandHub.onRemoved(sbn.key)
        requestRefresh()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        super.onDestroy()
    }

    /** Pierwsza zmiana od razu, a seria (pobieranie, nawigacja) najwyżej raz na [REFRESH_GAP_MS]. */
    private fun requestRefresh() {
        if (!LauncherShown.isShown) {
            missed = true
            return
        }
        if (refreshPending) return
        refreshPending = true
        val wait = lastRefreshMs + REFRESH_GAP_MS - SystemClock.uptimeMillis()
        if (wait <= 0L) refresh.run() else handler.postDelayed(refresh, wait)
    }

    private fun refreshNotifications() {
        lastRefreshMs = SystemClock.uptimeMillis()
        missed = false
        // Lista przychodzi z systemu razem z obrazkami, więc jej odczyt nie może zabierać klatek pulpitowi.
        reader.execute {
            val active = try {
                activeNotifications
            } catch (e: Exception) {
                Log.w("Nivert/Notif", "Nieoczekiwany błąd operacji", e)
                return@execute
            }
            handler.post {
                if (!connected) return@post
                try {
                    NotificationHub.updateFromStatusBarNotifications(active)
                    LiquidIslandHub.updateFromStatusBarNotifications(active, packageName)
                } catch (e: Exception) {
                    Log.w("Nivert/Notif", "Nieoczekiwany błąd operacji", e)
                }
            }
        }
    }

    companion object {
        private const val REFRESH_GAP_MS = 500L
        private val reader by lazy { Executors.newSingleThreadExecutor() }
        private var running: WeakReference<NivertNotificationListener>? = null

        /** Usuwa wszystkie powiadomienia aplikacji, także z systemowej szuflady. */
        fun clear(packageName: String) {
            val listener = running?.get() ?: return
            NotificationHub.forget(packageName)
            reader.execute {
                try {
                    val keys = listener.activeNotifications.orEmpty().filter { it.packageName == packageName && it.isClearable }.map { it.key }
                    if (keys.isNotEmpty()) listener.cancelNotifications(keys.toTypedArray())
                } catch (e: Exception) {
                    Log.w("Nivert/Notif", "Nie udało się usunąć powiadomień", e)
                }
                listener.handler.post { listener.requestRefresh() }
            }
        }

        /** Pulpit znów widać. */
        fun catchUp() {
            running?.get()?.let { if (it.missed) it.requestRefresh() }
        }
    }
}
