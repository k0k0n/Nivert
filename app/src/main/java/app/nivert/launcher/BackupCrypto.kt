package app.nivert.launcher

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Szyfrowanie plików .nivertbackup: AES-256-GCM, klucz z hasła przez PBKDF2-HMAC-SHA256.
 *
 * Format: MAGIC (6 B) | sól (16 B) | IV (12 B) | szyfrogram z tagiem GCM.
 * - `LQBK02`, zapisywany od 7.9.26: 600 000 iteracji, hasło w postaci NFC, a nagłówek jest objęty tagiem GCM.
 * - `LQBK01`, tylko do odczytu: 65 536 iteracji, hasło tak, jak podała je klawiatura, nagłówek bez ochrony.
 *
 * Czysty Kotlin + javax.crypto — testowane w BackupCryptoTest.
 */
object BackupCrypto {
    private val MAGIC = "LQBK02".toByteArray(Charsets.US_ASCII)
    private val OLD_MAGIC = "LQBK01".toByteArray(Charsets.US_ASCII)
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private const val ITERATIONS = 600_000
    private const val OLD_ITERATIONS = 65_536
    private const val KEY_BITS = 256

    private val headerSize = MAGIC.size + SALT_LEN + IV_LEN

    fun isEncryptedContainer(bytes: ByteArray): Boolean = bytes.hasMagic(MAGIC) || bytes.hasMagic(OLD_MAGIC)

    private fun ByteArray.hasMagic(magic: ByteArray): Boolean =
        size >= headerSize + TAG_BYTES && magic.indices.all { this[it] == magic[it] }

    fun encrypt(plain: ByteArray, password: String, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val header = MAGIC + salt + iv
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(normal(password), salt, ITERATIONS), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    /** Zwraca odszyfrowane dane albo null przy złym haśle, uszkodzonym pliku lub złym formacie. */
    fun decryptOrNull(container: ByteArray, password: String): ByteArray? = when {
        container.hasMagic(MAGIC) -> open(container, normal(password), ITERATIONS, signedHeader = true)
        // Stare kopie zapisywały hasło bez ujednolicenia, więc próbujemy obu postaci.
        container.hasMagic(OLD_MAGIC) -> setOf(normal(password), password)
            .firstNotNullOfOrNull { open(container, it, OLD_ITERATIONS, signedHeader = false) }
        else -> null
    }

    /** „ó” to jeden znak albo „o” z kreską, zależnie od klawiatury. Hasło ma działać na każdym telefonie. */
    private fun normal(password: String): String = Normalizer.normalize(password, Normalizer.Form.NFC)

    private fun open(container: ByteArray, password: String, iterations: Int, signedHeader: Boolean): ByteArray? = try {
        val salt = container.copyOfRange(MAGIC.size, MAGIC.size + SALT_LEN)
        val iv = container.copyOfRange(MAGIC.size + SALT_LEN, headerSize)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        if (signedHeader) cipher.updateAAD(container, 0, headerSize)
        cipher.doFinal(container, headerSize, container.size - headerSize)
    } catch (_: GeneralSecurityException) {
        // AEADBadTagException (złe hasło / zmienione bajty) i pokrewne.
        null
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        try {
            val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
