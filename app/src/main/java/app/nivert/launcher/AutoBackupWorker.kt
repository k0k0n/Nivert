package app.nivert.launcher

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Zadanie w tle (WorkManager) zapisujące raz na tydzień plik `.nivertbackup`
 * w wybranym folderze użytkownika i rotujące najstarsze kopie automatyczne.
 */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val status = AutoBackupManager.loadStatus(applicationContext)
        if (!status.enabled || !status.hasFolder) {
            return Result.success()
        }
        if (!AutoBackupPolicy.isBackupDue(status.lastBackupEpochMs, System.currentTimeMillis())) {
            return Result.success()
        }

        return when (val run = AutoBackupManager.performBackup(applicationContext)) {
            is AutoBackupRunResult.Success -> {
                Log.i("Nivert/AutoBackup", "Zapisano kopię automatyczną: ${run.fileName} (usunięto starych: ${run.prunedCount})")
                Result.success()
            }
            is AutoBackupRunResult.Failure -> {
                Log.w("Nivert/AutoBackup", "Automatyczna kopia nie powiodła się: ${run.reason}")
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            }
        }
    }
}
