package app.nivert.launcher

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Limity przy imporcie kopii zapasowej. Bez nich zbyt duży albo spreparowany plik
 * (np. „bomba ZIP”, która po rozpakowaniu ma gigabajty) mógł wyczerpać pamięć i zamknąć launcher.
 * Czysty Kotlin — testowane w BackupLimitsTest.
 */
object BackupLimits {
    /** Największy plik .nivertbackup, jaki w ogóle wczytujemy. */
    const val MAX_BACKUP_FILE_BYTES: Long = 64L * 1024 * 1024
    /** Największy pojedynczy plik wewnątrz kopii (state.json, ikona, zdjęcie). */
    const val MAX_ENTRY_BYTES: Long = 24L * 1024 * 1024
    /** Łączny rozmiar wszystkich rozpakowanych plików. */
    const val MAX_TOTAL_UNPACKED_BYTES: Long = 128L * 1024 * 1024
    /** Tyle miejsca w kopii dostają zdjęcia z ramki, czyli zwykle ponad 200 zdjęć. */
    const val MAX_PHOTO_BYTES: Long = 40L * 1024 * 1024
    /** Najwięcej plików w kopii. */
    const val MAX_ENTRIES: Int = 2_000

    /** Czyta cały strumień albo zwraca null, gdy ma więcej niż [maxBytes]. Nie zamyka strumienia. */
    fun readLimited(input: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
