package app.nivert.launcher

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Czyste reguły nazewnictwa, harmonogramu i rotacji plików automatycznej kopii zapasowej.
 * Zero zależności Androida — testowane na JVM w `AutoBackupPolicyTest`.
 */
object AutoBackupPolicy {
    const val FILE_PREFIX = "Nivert-auto-"
    const val FILE_SUFFIX = ".nivertbackup"
    const val MAX_KEPT_BACKUPS = 3
    const val DEFAULT_INTERVAL_DAYS = 7

    private val FILE_TIMESTAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)

    fun buildFileName(timestamp: LocalDateTime): String =
        "$FILE_PREFIX${timestamp.format(FILE_TIMESTAMP_FMT)}$FILE_SUFFIX"

    fun isAutoBackupFileName(name: String): Boolean {
        if (!name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX)) return false
        val core = name.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX)
        return core.length >= 13 && core[8] == '-'
    }

    /**
     * Zwraca nazwy starszych plików automatycznej kopii do usunięcia, aby w folderze zostało
     * maksymalnie [maxKept] najnowszych plików. Nigdy nie rusza plików ręcznych ani obcych.
     */
    fun filesToPrune(
        existingNames: List<String>,
        maxKept: Int = MAX_KEPT_BACKUPS
    ): List<String> {
        val safeKeep = maxKept.coerceAtLeast(1)
        val autoFiles = existingNames
            .filter(::isAutoBackupFileName)
            .distinct()
            .sortedDescending()
        if (autoFiles.size <= safeKeep) return emptyList()
        return autoFiles.drop(safeKeep)
    }

    fun isBackupDue(
        lastSuccessEpochMs: Long,
        nowEpochMs: Long,
        intervalDays: Int = DEFAULT_INTERVAL_DAYS
    ): Boolean {
        if (lastSuccessEpochMs <= 0L) return true
        val intervalMs = intervalDays.coerceAtLeast(1).toLong() * 24L * 60L * 60L * 1000L
        return (nowEpochMs - lastSuccessEpochMs) >= intervalMs
    }
}
