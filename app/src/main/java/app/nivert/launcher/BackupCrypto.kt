package app.nivert.launcher

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Szyfrowanie plików .nivertbackup: AES-256-GCM, klucz z hasła przez PBKDF2-HMAC-SHA256.
 *
 * Format (bez zmian względem v3.9.1, więc stare kopie nadal się otwierają):
 * MAGIC "LQBK01" (6 B) | sól (16 B) | IV (12 B) | szyfrogram z tagiem GCM.
 *
 * Czysty Kotlin + javax.crypto — testowane w BackupCryptoTest.
 */
object BackupCrypto {
    private val MAGIC = "LQBK01".toByteArray(Charsets.US_ASCII)
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private const val PBKDF2_ITERATIONS = 65_536
    private const val KEY_BITS = 256

    private val headerSize = MAGIC.size + SALT_LEN + IV_LEN

    fun isEncryptedContainer(bytes: ByteArray): Boolean {
        if (bytes.size < headerSize + TAG_BYTES) return false
        return MAGIC.indices.all { bytes[it] == MAGIC[it] }
    }

    fun encrypt(plain: ByteArray, password: String, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plain)

        return ByteArrayOutputStream(headerSize + ciphertext.size).apply {
            write(MAGIC)
            write(salt)
            write(iv)
            write(ciphertext)
        }.toByteArray()
    }

    /** Zwraca odszyfrowane dane albo null przy złym haśle, uszkodzonym pliku lub złym formacie. */
    fun decryptOrNull(container: ByteArray, password: String): ByteArray? {
        if (!isEncryptedContainer(container)) return null
        return try {
            val salt = container.copyOfRange(MAGIC.size, MAGIC.size + SALT_LEN)
            val iv = container.copyOfRange(MAGIC.size + SALT_LEN, headerSize)
            val cipherBytes = container.copyOfRange(headerSize, container.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: java.security.GeneralSecurityException) {
            // AEADBadTagException (złe hasło / zmienione bajty) i pokrewne.
            null
        }
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        try {
            val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
