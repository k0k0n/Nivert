package app.nivert.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

data class AutoBackupStatus(
    val enabled: Boolean = false,
    val folderUri: String? = null,
    val folderDisplayName: String = "",
    val lastBackupEpochMs: Long = 0L,
    val lastBackupFileName: String = "",
    val lastError: String = ""
) {
    val hasFolder: Boolean get() = !folderUri.isNullOrBlank()
}

sealed interface AutoBackupRunResult {
    data class Success(val fileName: String, val prunedCount: Int) : AutoBackupRunResult
    data class Failure(val reason: String) : AutoBackupRunResult
}

/**
 * Zarządza konfiguracją, harmonogramem (WorkManager) i zapisem cotygodniowych kopii
 * zapasowych `.nivertbackup` do wybranego przez użytkownika folderu SAF.
 */
object AutoBackupManager {
    private const val TAG = "Nivert/AutoBackup"
    private const val PREFS_NAME = "nivert_auto_backup_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_FOLDER_URI = "folder_uri"
    private const val KEY_FOLDER_NAME = "folder_name"
    private const val KEY_LAST_EPOCH = "last_backup_epoch"
    private const val KEY_LAST_FILE = "last_backup_file"
    private const val KEY_LAST_ERROR = "last_error"
    private const val UNIQUE_WORK_NAME = "nivert_auto_backup_weekly"

    fun loadStatus(context: Context): AutoBackupStatus {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AutoBackupStatus(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            folderUri = prefs.getString(KEY_FOLDER_URI, null)?.takeIf { it.isNotBlank() },
            folderDisplayName = prefs.getString(KEY_FOLDER_NAME, "").orEmpty(),
            lastBackupEpochMs = prefs.getLong(KEY_LAST_EPOCH, 0L),
            lastBackupFileName = prefs.getString(KEY_LAST_FILE, "").orEmpty(),
            lastError = prefs.getString(KEY_LAST_ERROR, "").orEmpty()
        )
    }

    fun saveFolder(
        context: Context,
        treeUri: Uri,
        enableAfterPick: Boolean
    ): AutoBackupStatus {
        val appCtx = context.applicationContext
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appCtx.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się utrwalić uprawnień folderu SAF", e)
        }

        val displayName = try {
            DocumentFile.fromTreeUri(appCtx, treeUri)?.name?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się odczytać nazwy folderu SAF", e)
            null
        } ?: treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { str(R.string.selected_folder) } ?: str(R.string.selected_folder)

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val shouldEnable = enableAfterPick || prefs.getBoolean(KEY_ENABLED, false)
        prefs.edit()
            .putString(KEY_FOLDER_URI, treeUri.toString())
            .putString(KEY_FOLDER_NAME, displayName)
            .putBoolean(KEY_ENABLED, shouldEnable)
            .putString(KEY_LAST_ERROR, "")
            .apply()

        syncSchedule(appCtx, shouldEnable)
        return loadStatus(appCtx)
    }

    fun setEnabled(context: Context, enabled: Boolean): AutoBackupStatus {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasFolder = !prefs.getString(KEY_FOLDER_URI, null).isNullOrBlank()
        val effective = enabled && hasFolder
        prefs.edit()
            .putBoolean(KEY_ENABLED, effective)
            .apply()
        syncSchedule(appCtx, effective)
        return loadStatus(appCtx)
    }

    fun syncSchedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(
            AutoBackupPolicy.DEFAULT_INTERVAL_DAYS.toLong(),
            TimeUnit.DAYS
        )
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun performBackup(
        context: Context,
        explicitState: LauncherState? = null
    ): AutoBackupRunResult {
        val appCtx = context.applicationContext
        val status = loadStatus(appCtx)
        val uriStr = status.folderUri
            ?: return recordFailure(appCtx, str(R.string.no_destination_folder_selected))

        val state = explicitState ?: TileStorage.loadState(appCtx)
            ?: return recordFailure(appCtx, str(R.string.no_saved_layout_to_back_up))

        val treeUri = try {
            Uri.parse(uriStr)
        } catch (e: Exception) {
            Log.w(TAG, "Nieprawidłowy URI folderu kopii", e)
            return recordFailure(appCtx, str(R.string.invalid_folder_address))
        }

        val dir = try {
            DocumentFile.fromTreeUri(appCtx, treeUri)
        } catch (e: Exception) {
            Log.w(TAG, "Brak dostępu do folderu kopii", e)
            null
        }
        if (dir == null || !dir.exists() || !dir.canWrite()) {
            return recordFailure(appCtx, str(R.string.no_permission_to_write_to_the))
        }

        val payload = try {
            EncryptedBackupManager.createBackupBytes(appCtx, state, password = "")
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się spakować kopii zapasowej", e)
            return recordFailure(appCtx, str(R.string.could_not_pack_the_backup))
        }

        val fileName = AutoBackupPolicy.buildFileName(LocalDateTime.now())
        val existingSameName = dir.findFile(fileName)
        if (existingSameName != null) {
            existingSameName.delete()
        }
        // Własny typ MIME zapobiega dopisywaniu „.bin” przez dostawcę plików Androida.
        val targetDoc = dir.createFile("application/x-nivert-backup", fileName)
            ?: return recordFailure(appCtx, str(R.string.could_not_create_a_file_in))
        val savedName = targetDoc.name?.takeIf { it.isNotBlank() } ?: fileName

        try {
            val stream = appCtx.contentResolver.openOutputStream(targetDoc.uri)
                ?: throw IllegalStateException("openOutputStream zwróciło null")
            stream.use { out ->
                out.write(payload)
                out.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się zapisać pliku $savedName", e)
            try {
                targetDoc.delete()
            } catch (delErr: Exception) {
                Log.w(TAG, "Nie udało się usunąć niepełnego pliku $savedName", delErr)
            }
            return recordFailure(appCtx, str(R.string.could_not_write_the_backup_file))
        }

        val pruned = pruneOldBackups(dir)
        val now = System.currentTimeMillis()
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_EPOCH, now)
            .putString(KEY_LAST_FILE, savedName)
            .putString(KEY_LAST_ERROR, "")
            .apply()

        return AutoBackupRunResult.Success(fileName = savedName, prunedCount = pruned)
    }

    private fun pruneOldBackups(dir: DocumentFile): Int {
        val children = try {
            dir.listFiles().toList()
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się wylistować folderu podczas rotacji kopii", e)
            return 0
        }
        val toRemove = AutoBackupPolicy.filesToPrune(
            existingNames = children.mapNotNull { it.name },
            maxKept = AutoBackupPolicy.MAX_KEPT_BACKUPS
        ).toSet()
        if (toRemove.isEmpty()) return 0

        var deleted = 0
        children.forEach { doc ->
            val n = doc.name
            if (n != null && n in toRemove) {
                try {
                    if (doc.delete()) deleted++
                } catch (e: Exception) {
                    Log.w(TAG, "Nie udało się usunąć starej kopii $n", e)
                }
            }
        }
        return deleted
    }

    private fun recordFailure(context: Context, reason: String): AutoBackupRunResult.Failure {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_ERROR, reason)
            .apply()
        return AutoBackupRunResult.Failure(reason)
    }
}
