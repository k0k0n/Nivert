package app.nivert.launcher

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.ZoneId

/** Czekające przypomnienie. [atMs] może być późniejsze niż termin [dueMs], gdy ktoś odłożył je o godzinę. */
@Serializable
internal data class TaskAlarm(val id: String, val text: String, val dueMs: Long, val atMs: Long = dueMs)

/**
 * Przypomnienia o zadaniach. Budzik systemu czeka zawsze na jedno, najbliższe, a cała lista leży na dysku,
 * bo o tej porze launchera może nie być w pamięci.
 */
internal object TaskReminders {
    private const val CHANNEL_ID = "nivert_tasks"
    private const val PREFS_NAME = "nivert_tasks"
    private const val KEY_WAITING = "waiting"
    private const val KEY_DONE = "done"
    private const val ALARM_ID = 4_220
    private const val EXTRA_OPEN = "extra_open_tasks"
    const val EXTRA_TASK = "extra_task"
    const val ACTION_RING = "app.nivert.launcher.TASK_RING"
    const val ACTION_DONE = "app.nivert.launcher.TASK_DONE"
    const val ACTION_LATER = "app.nivert.launcher.TASK_LATER"
    private const val HOUR_MS = 3_600_000L

    private val _done = MutableStateFlow<Set<String>>(emptySet())
    /** Zadania odhaczone w powiadomieniu, których lista jeszcze nie zna. */
    val done: StateFlow<Set<String>> = _done.asStateFlow()

    /**
     * Co ma jeszcze zadzwonić. Termin, który już minął, zostaje tylko wtedy, gdy czekał wcześniej:
     * nie zdążył zadzwonić albo ktoś go odłożył. Dzięki temu nic nie dzwoni dwa razy.
     */
    fun plan(tasks: List<ChecklistItem>, waiting: List<TaskAlarm>, nowMs: Long, zone: ZoneId): List<TaskAlarm> = tasks.mapNotNull { task ->
        val due = task.due?.takeIf { it.minute != null && !task.isDone } ?: return@mapNotNull null
        val dueMs = due.at.atZone(zone).toInstant().toEpochMilli()
        waiting.find { it.id == task.id && it.dueMs == dueMs }?.copy(text = task.text)
            ?: if (dueMs > nowMs) TaskAlarm(task.id, task.text, dueMs) else null
    }

    suspend fun sync(context: Context, tasks: List<ChecklistItem>) = withContext(Dispatchers.IO) {
        synchronized(this@TaskReminders) {
            _done.value = prefs(context).getStringSet(KEY_DONE, null).orEmpty().toSet()
            val waiting = waiting(context)
            val next = plan(tasks, waiting, System.currentTimeMillis(), ZoneId.systemDefault())
            val open = tasks.filter { !it.isDone }.map { it.id }.toSet()
            val manager = context.getSystemService(NotificationManager::class.java)
            // Odhaczone albo usunięte w launcherze: jego powiadomienie też już niepotrzebne.
            manager?.activeNotifications?.filter { it.tag?.startsWith(TAG) == true && it.tag.removePrefix(TAG) !in open }?.forEach { manager.cancel(it.tag, it.id) }
            ringDue(context, next)
        }
    }

    /** Pokazuje wszystko, na co już pora, a na resztę nastawia budzik. */
    private fun ringDue(context: Context, all: List<TaskAlarm>) {
        val (due, later) = all.partition { it.atMs <= System.currentTimeMillis() }
        prefs(context).edit().putString(KEY_WAITING, Json.encodeToString(later)).apply()
        due.forEach { notify(context, it) }
        val alarm = send(context, ACTION_RING, "", ALARM_ID)
        val next = later.minOfOrNull { it.atMs }
        if (next == null) context.getSystemService(AlarmManager::class.java)?.cancel(alarm)
        else TimerAlarm.wakeAt(context, AlarmManager.RTC_WAKEUP, next, alarm)
    }

    fun receive(context: Context, intent: Intent) {
        synchronized(this) {
            val id = intent.getStringExtra(EXTRA_TASK).orEmpty()
            when (intent.action) {
                ACTION_RING -> ringDue(context, waiting(context))
                ACTION_DONE -> {
                    hush(context, id)
                    val all = prefs(context).getStringSet(KEY_DONE, null).orEmpty() + id
                    prefs(context).edit().putStringSet(KEY_DONE, all).apply()
                    _done.value = all
                }
                ACTION_LATER -> {
                    hush(context, id)
                    val alarm = TaskAlarm(
                        id, intent.getStringExtra(EXTRA_TEXT).orEmpty(), intent.getLongExtra(EXTRA_DUE, 0L), System.currentTimeMillis() + HOUR_MS
                    )
                    ringDue(context, waiting(context).filter { it.id != id } + alarm)
                }
            }
        }
    }

    /** Lista już wie o odhaczonych. */
    fun forgetDone(context: Context, ids: Set<String>) {
        synchronized(this) {
            val left = prefs(context).getStringSet(KEY_DONE, null).orEmpty() - ids
            prefs(context).edit().putStringSet(KEY_DONE, left).apply()
            _done.value = left
        }
    }

    fun asksForTasks(intent: Intent?): Boolean = intent?.getBooleanExtra(EXTRA_OPEN, false) == true

    @SuppressLint("MissingPermission")
    private fun notify(context: Context, alarm: TaskAlarm) {
        if (!TimerAlarm.canNotify(context)) return
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, str(R.string.block_tasks), NotificationManager.IMPORTANCE_HIGH))
            val number = alarm.id.hashCode()
            val open = PendingIntent.getActivity(
                context, ALARM_ID,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_OPEN, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.notify(
                TAG + alarm.id, ALARM_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle(alarm.text)
                    .setWhen(alarm.dueMs)
                    .setShowWhen(true)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(open)
                    .addAction(0, str(R.string.done), send(context, ACTION_DONE, alarm.id, number))
                    .addAction(0, str(R.string.in_an_hour), send(context, ACTION_LATER, alarm.id, number, alarm))
                    .setAutoCancel(true)
                    .build()
            )
        } catch (e: Exception) {
            Log.w("Nivert/Tasks", "Nie udało się pokazać przypomnienia", e)
        }
    }

    private fun hush(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(TAG + id, ALARM_ID)
    }

    private fun send(context: Context, action: String, id: String, number: Int, alarm: TaskAlarm? = null): PendingIntent = PendingIntent.getBroadcast(
        context, number,
        Intent(context, TaskReceiver::class.java).setAction(action).putExtra(EXTRA_TASK, id).apply {
            if (alarm != null) putExtra(EXTRA_TEXT, alarm.text).putExtra(EXTRA_DUE, alarm.dueMs)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    internal fun waiting(context: Context): List<TaskAlarm> =
        prefs(context).getString(KEY_WAITING, null)?.let { runCatching { Json.decodeFromString<List<TaskAlarm>>(it) }.getOrNull() }.orEmpty()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private const val TAG = "task:"
    private const val EXTRA_TEXT = "extra_text"
    private const val EXTRA_DUE = "extra_due"
}

class TaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TaskReminders.receive(context.applicationContext, intent)
    }
}
