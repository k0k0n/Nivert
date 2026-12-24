package app.nivert.launcher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private val payload = "PK\u0003\u0004 przykładowa kopia".toByteArray(Charsets.UTF_8)

    @Test
    fun roundTrip() {
        val enc = BackupCrypto.encrypt(payload, "tajne-haslo")
        assertTrue(BackupCrypto.isEncryptedContainer(enc))
        assertArrayEquals(payload, BackupCrypto.decryptOrNull(enc, "tajne-haslo"))
    }

    @Test
    fun wrongPasswordReturnsNull() {
        val enc = BackupCrypto.encrypt(payload, "dobre")
        assertNull(BackupCrypto.decryptOrNull(enc, "zle"))
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        val enc = BackupCrypto.encrypt(payload, "haslo")
        enc[enc.size - 1] = (enc[enc.size - 1].toInt() xor 0x01).toByte()
        assertNull(BackupCrypto.decryptOrNull(enc, "haslo"))
    }

    @Test
    fun eachEncryptionUsesFreshSaltAndIv() {
        val a = BackupCrypto.encrypt(payload, "haslo")
        val b = BackupCrypto.encrypt(payload, "haslo")
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun plainZipIsNotTreatedAsEncrypted() {
        assertFalse(BackupCrypto.isEncryptedContainer(payload))
        assertNull(BackupCrypto.decryptOrNull(payload, "haslo"))
    }
}
