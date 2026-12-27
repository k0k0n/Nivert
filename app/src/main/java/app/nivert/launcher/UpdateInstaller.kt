package app.nivert.launcher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException

private const val TAG = "Nivert/OTA"

/**
 * Instalacja przez sesję systemu, a nie przez osobny ekran instalatora. Od Androida 12 aplikacja może w ten sposób
 * zaktualizować samą siebie bez pytania; gdy system chce potwierdzenia, pokazuje małe okienko nad pulpitem.
 */
internal object UpdateInstaller {
    /** Zapisuje plik do sesji i oddaje go systemowi. Wynik przychodzi do [UpdateInstallReceiver]. */
    @Throws(IOException::class)
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        // Porzucone próby trzymałyby kopię pliku na dysku.
        installer.mySessions.forEach { old ->
            try {
                installer.abandonSession(old.sessionId)
            } catch (e: SecurityException) {
                Log.w(TAG, "sesja ${old.sessionId} już nie jest nasza", e)
            }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("Nivert.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val answer = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, UpdateInstallReceiver::class.java),
                    // System dopisuje do odpowiedzi wynik, więc nie może być niezmienna.
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                )
                session.commit(answer.intentSender)
            }
        } catch (e: Exception) {
            try {
                installer.abandonSession(id)
            } catch (gone: SecurityException) {
                Log.w(TAG, "sesja $id zamknięta wcześniej", gone)
            }
            throw e
        }
    }
}

/** Odpowiedź systemu na instalację. Po udanej aktualizacji proces jest już nowy, więc nie ma tu nic do zrobienia. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(TAG, "instalacja: stan $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                OtaHub.onInstallNeedsConfirmation(context, question)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> OtaHub.onInstallStopped(str(R.string.installation_cancelled), maybeBlocked = true)
            PackageInstaller.STATUS_FAILURE_STORAGE -> OtaHub.onInstallStopped(str(R.string.not_enough_space_on_the_phone))
            else -> OtaHub.onSessionRefused(context)
        }
    }
}
