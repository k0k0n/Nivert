package app.nivert.launcher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class BackupLimitsTest {
    @Test
    fun readsStreamWithinLimit() {
        val data = ByteArray(40_000) { (it % 251).toByte() }
        assertArrayEquals(data, BackupLimits.readLimited(ByteArrayInputStream(data), 40_000))
    }

    @Test
    fun rejectsStreamOverLimit() {
        val data = ByteArray(40_001)
        assertNull(BackupLimits.readLimited(ByteArrayInputStream(data), 40_000))
    }

    @Test
    fun emptyStreamIsEmptyArray() {
        assertArrayEquals(ByteArray(0), BackupLimits.readLimited(ByteArrayInputStream(ByteArray(0)), 10))
    }
}
