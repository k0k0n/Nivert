package app.nivert.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Koniec odliczania pilnowany przez system. Sam launcher przy zgaszonym ekranie śpi, a czasem w ogóle go nie ma,
 * więc jego własny licznik spóźniałby się albo nie zadzwonił wcale.
 */
internal object TimerAlarm {
    private const val CHANNEL_ID = "nivert_timer"
    private const val NOTIFICATION_ID = 4210
    private const val PREFS_NAME = "nivert_timer"

    fun set(context: Context, endElapsedMs: Long, state: TimerState) {
        prefs(context).edit()
            .putLong("end", endElapsedMs)
            .putInt("boot", bootCount(context))
            .putString("mode", state.mode.name)
            .putInt("total", state.totalSeconds)
            .putBoolean("break", state.pomodoroIsBreak)
            .putInt("sessions", state.pomodoroSessions)
            .apply()
        wakeAt(context, AlarmManager.ELAPSED_REALTIME_WAKEUP, endElapsedMs, pending(context))
    }

    /** Co do sekundy, jeśli system na to pozwala, a jak nie, to najbliżej, jak się da. */
    fun wakeAt(context: Context, clock: Int, atMs: Long, pending: PendingIntent) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(clock, atMs, pending)
            } else {
                alarms.setAndAllowWhileIdle(clock, atMs, pending)
            }
        } catch (e: SecurityException) {
            Log.w("Nivert/Timer", "System nie przyjął dokładnego alarmu", e)
            alarms.setAndAllowWhileIdle(clock, atMs, pending)
        }
    }

    fun cancel(context: Context) {
        prefs(context).edit().clear().apply()
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context))
    }

    /** Odliczanie zapisane przed zamknięciem launchera przez system: koniec i stan. Po restarcie telefonu już nieważne. */
    fun saved(context: Context): Pair<Long, TimerState>? {
        val p = prefs(context)
        val end = p.getLong("end", 0L)
        if (end <= 0L || p.getInt("boot", -1) != bootCount(context)) return null
        val mode = TimerMode.entries.firstOrNull { it.name == p.getString("mode", null) } ?: return null
        return end to TimerState(
            mode = mode,
            totalSeconds = p.getInt("total", 300),
            remainingSeconds = secondsLeft(end, SystemClock.elapsedRealtime()),
            pomodoroIsBreak = p.getBoolean("break", false),
            pomodoroSessions = p.getInt("sessions", 0)
        )
    }

    fun secondsLeft(endMs: Long, nowMs: Long): Int = ((endMs - nowMs + 999L) / 1000L).toInt().coerceAtLeast(0)

    /** Bez zgody na powiadomienia minutnik ma tylko wibrację, a przypomnienie nie przyjdzie, więc pytamy przy pierwszym użyciu. */
    fun askToNotify(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || canNotify(context)) return
        (context as? Activity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_ID)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun ring(context: Context, message: String) {
        if (!canNotify(context)) return
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, str(R.string.timer), NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                    )
                }
            )
            val open = PendingIntent.getActivity(
                context, NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(message)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
            )
        } catch (e: Exception) {
            Log.w("Nivert/Timer", "Nie udało się pokazać powiadomienia", e)
        }
    }

    fun hush(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun bootCount(context: Context): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, TimerReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimerHub.onAlarm(context.applicationContext)
    }
}
