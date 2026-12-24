package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AutoBackupPolicyTest {

    @Test
    fun buildsSortableTimestampedFilename() {
        val ts = LocalDateTime.of(2026, 12, 21, 8, 5)
        val name = AutoBackupPolicy.buildFileName(ts)
        assertEquals("Nivert-auto-20261221-0805.nivertbackup", name)
        assertTrue(AutoBackupPolicy.isAutoBackupFileName(name))
    }

    @Test
    fun ignoresManualBackupsAndUnrelatedFiles() {
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("Nivert-backup-20261221.nivertbackup"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("notatki.txt"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("Nivert-auto-.nivertbackup"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("Nivert-auto-20261221-0805.json"))
    }

    @Test
    fun prunesOnlyOldestAutoBackupsBeyondLimit() {
        val files = listOf(
            "Nivert-auto-20261201-0900.nivertbackup",
            "Nivert-auto-20261208-0900.nivertbackup",
            "Nivert-auto-20261215-0900.nivertbackup",
            "Nivert-auto-20261221-0900.nivertbackup",
            "Nivert-auto-20261222-0900.nivertbackup",
            "Nivert-manual-20261101.nivertbackup",
            "moje_zdjecie.jpg"
        )
        val pruned = AutoBackupPolicy.filesToPrune(files, maxKept = 3)
        assertEquals(
            listOf(
                "Nivert-auto-20261208-0900.nivertbackup",
                "Nivert-auto-20261201-0900.nivertbackup"
            ),
            pruned
        )
    }

    @Test
    fun doesNotPruneWhenWithinLimit() {
        val files = listOf(
            "Nivert-auto-20261215-0900.nivertbackup",
            "Nivert-auto-20261221-0900.nivertbackup"
        )
        assertTrue(AutoBackupPolicy.filesToPrune(files, maxKept = 3).isEmpty())
    }

    @Test
    fun backupDueWhenNeverRunOrIntervalElapsed() {
        val dayMs = 24L * 60L * 60L * 1000L
        assertTrue(AutoBackupPolicy.isBackupDue(0L, 10_000L, intervalDays = 7))
        assertFalse(AutoBackupPolicy.isBackupDue(10_000L, 10_000L + 6 * dayMs, intervalDays = 7))
        assertTrue(AutoBackupPolicy.isBackupDue(10_000L, 10_000L + 7 * dayMs, intervalDays = 7))
    }

    @Test
    fun handlesDuplicateFilenamesSafely() {
        val files = listOf(
            "Nivert-auto-20261221-0900.nivertbackup",
            "Nivert-auto-20261221-0900.nivertbackup",
            "Nivert-auto-20261215-0900.nivertbackup"
        )
        assertTrue(AutoBackupPolicy.filesToPrune(files, maxKept = 2).isEmpty())
    }
}
