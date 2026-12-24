package app.nivert.launcher

import android.util.Log
import android.content.ClipData
import android.content.ClipboardManager
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLog {
    private const val PREFS_NAME = "nivert_crash_log_prefs"
    private const val KEY_LAST_CRASH = "last_crash_trace"

    @Volatile
    private var installed = false

    @SuppressLint("ApplySharedPref")
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
                val pkgInfo = try {
                    appCtx.packageManager.getPackageInfo(appCtx.packageName, 0)
                } catch (_: Exception) {
                    null
                }
                val verName = pkgInfo?.versionName ?: "?"
                val header = "Nivert v$verName | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) | $ts | Thread: ${thread.name}\n"
                val report = (header + sw.toString()).take(4500)
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, report)
                    .commit()
            } catch (_: Exception) {
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun getLastCrash(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CRASH, null)
            ?.takeIf { it.isNotBlank() }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LAST_CRASH)
            .apply()
    }

    fun copyToClipboard(context: Context, text: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Nivert CrashLog", text))
        } catch (e: Exception) {
            Log.w("Nivert/CrashLog", "Nieoczekiwany błąd operacji", e)
        }
    }
}
