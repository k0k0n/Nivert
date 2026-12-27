package app.nivert.launcher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BackupCryptoTest {
    private val payload = "PK\u0003\u0004 przykładowa kopia".toByteArray(Charsets.UTF_8)

    @Test
    fun roundTrip() {
        val enc = BackupCrypto.encrypt(payload, "tajne-haslo")
        assertTrue(BackupCrypto.isEncryptedContainer(enc))
        assertArrayEquals(payload, BackupCrypto.decryptOrNull(enc, "tajne-haslo"))
    }

    /** Pliki zapisane poza aplikacją w formacie wersji 7.9.25 i starszych. Muszą się otwierać już zawsze. */
    @Test
    fun oldBackupsStillOpen() {
        val old = "PK\u0003\u0004 stara kopia".toByteArray(Charsets.UTF_8)
        val composed = Base64.getDecoder().decode("TFFCSzAxAQIDBAUGBwgJCgsMDQ4PEGVmZ2hpamtsbW5vcESr1qvIrWBISZyRrbisUAcD522L7Ygb6jq9pqZBX1wN")
        val decomposed = Base64.getDecoder().decode("TFFCSzAxAgMEBQYHCAkKCwwNDg8QEWZnaGlqa2xtbm9wcbp1UKOqpXDHqJMx3ZIE24Ypn+N7TfOnK3JHb91I4N3Y")
        assertTrue(BackupCrypto.isEncryptedContainer(composed))
        assertArrayEquals(old, BackupCrypto.decryptOrNull(composed, NFC))
        assertArrayEquals("hasło z innej klawiatury", old, BackupCrypto.decryptOrNull(composed, NFD))
        assertArrayEquals("bardzo stare hasło bez ujednolicenia", old, BackupCrypto.decryptOrNull(decomposed, NFD))
        assertNull(BackupCrypto.decryptOrNull(composed, "inne"))
    }

    @Test
    fun newBackupsUseTheStrongerFormat() {
        val enc = BackupCrypto.encrypt(payload, NFD)
        assertEquals("LQBK02", String(enc, 0, 6, Charsets.US_ASCII))
        assertArrayEquals(payload, BackupCrypto.decryptOrNull(enc, NFC))
        // Nagłówek też jest chroniony, a nowej kopii nie da się podać za starą.
        for (at in listOf(5, 6, 22)) {
            val changed = enc.copyOf().also { it[at] = if (at == 5) '1'.code.toByte() else (it[at].toInt() xor 1).toByte() }
            assertNull("bajt $at", BackupCrypto.decryptOrNull(changed, NFC))
        }
    }

    private companion object {
        const val NFC = "za\u017c\u00f3\u0142\u0107"
        const val NFD = "zaz\u0307o\u0301\u0142c\u0301"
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
