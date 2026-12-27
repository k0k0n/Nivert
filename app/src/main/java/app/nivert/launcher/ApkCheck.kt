package app.nivert.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/** Czy pobrany plik to na pewno Nivert: ten sam pakiet, wersja nie starsza od zapowiedzianej i ten sam podpis. */
internal object ApkCheck {
    /**
     * Android 10 czyta podpis z pliku tylko przy starej fladze. Z samą nową oddaje go pustego
     * i dobra aktualizacja wyglądałaby na podrobioną.
     */
    @Suppress("DEPRECATION")
    private const val FLAGS = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES

    /** Opis kłopotu albo null, gdy wszystko się zgadza. */
    @SuppressLint("PackageManagerGetSignatures") // Porównujemy wszystkie podpisy, a nie pierwszy z brzegu.
    fun problem(context: Context, file: File, versionCode: Long): String? {
        val pm = context.packageManager
        val found = pm.getPackageArchiveInfo(file.path, FLAGS)
        val ours = signers(pm.getPackageInfo(context.packageName, FLAGS))
        return when {
            found == null || found.packageName != context.packageName -> str(R.string.the_apk_is_not_nivert)
            found.longVersionCode < versionCode -> str(R.string.the_apk_is_too_old)
            ours.isEmpty() || signers(found) != ours -> str(R.string.the_apk_signature_does_not_match)
            else -> null
        }
    }

    private fun signers(info: PackageInfo): Set<String> {
        val sha = MessageDigest.getInstance("SHA-256")
        return info.signingInfo?.apkContentsSigners.orEmpty()
            .mapTo(mutableSetOf()) { one -> sha.digest(one.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xFF) } }
    }
}
