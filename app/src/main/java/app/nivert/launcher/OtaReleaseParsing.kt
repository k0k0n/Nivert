package app.nivert.launcher

data class ReleaseChangelog(
    val versionLabel: String,
    val added: List<String> = emptyList(),
    val updated: List<String> = emptyList(),
    val fixed: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = added.isEmpty() && updated.isEmpty() && fixed.isEmpty()
}

/**
 * Parsowanie opisu wydania z GitHub Releases: wersja, changelog i suma SHA-256 zasobu.
 * Czysty Kotlin bez Androida — testowane w OtaReleaseParsingTest.
 */
object OtaReleaseParsing {
    /** Opis wydania ma najpierw polską listę zmian, a pod tym nagłówkiem angielską. */
    private const val ENGLISH_HEADER = "## English"

    /** Część opisu w języku aplikacji. Starsze wydania mają tylko polską i wtedy zostaje polska. */
    fun notesFor(polish: Boolean, body: String): String {
        val lines = body.lines()
        val split = lines.indexOfFirst { it.trim() == ENGLISH_HEADER }
        return when {
            split < 0 -> body
            polish -> lines.take(split).joinToString("\n")
            else -> lines.drop(split + 1).joinToString("\n")
        }
    }

    fun parseChangelog(versionLabel: String, body: String): ReleaseChangelog {
        val added = mutableListOf<String>()
        val updated = mutableListOf<String>()
        val fixed = mutableListOf<String>()

        var section = "added"
        body.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val lower = line.lowercase()
            when {
                lower.startsWith("### dodano") || lower.startsWith("## dodano") || lower.startsWith("dodano:") || lower.startsWith("### added") -> {
                    section = "added"
                    return@forEach
                }
                lower.startsWith("### zaktualizowano") || lower.startsWith("## zaktualizowano") || lower.startsWith("zaktualizowano:") || lower.startsWith("### updated") || lower.startsWith("### changed") -> {
                    section = "updated"
                    return@forEach
                }
                lower.startsWith("### naprawiono") || lower.startsWith("## naprawiono") || lower.startsWith("naprawiono:") || lower.startsWith("### fixed") -> {
                    section = "fixed"
                    return@forEach
                }
                lower.startsWith("versionname:") || lower.startsWith("versioncode:") -> {
                    return@forEach
                }
            }

            val cleanedBullet = line
                .removePrefix("- ")
                .removePrefix("* ")
                .removePrefix("• ")
                .trim()
            if (cleanedBullet.isBlank()) return@forEach

            when {
                cleanedBullet.startsWith("[+]") || cleanedBullet.startsWith("Dodano:") ->
                    added.add(cleanedBullet.removePrefix("[+]").removePrefix("Dodano:").trim())
                cleanedBullet.startsWith("[~]") || cleanedBullet.startsWith("Zaktualizowano:") ->
                    updated.add(cleanedBullet.removePrefix("[~]").removePrefix("Zaktualizowano:").trim())
                cleanedBullet.startsWith("[!]") || cleanedBullet.startsWith("Naprawiono:") ->
                    fixed.add(cleanedBullet.removePrefix("[!]").removePrefix("Naprawiono:").trim())
                section == "updated" -> updated.add(cleanedBullet)
                section == "fixed" -> fixed.add(cleanedBullet)
                else -> added.add(cleanedBullet)
            }
        }

        return ReleaseChangelog(
            versionLabel = versionLabel,
            added = added,
            updated = updated,
            fixed = fixed
        )
    }

    /** Pole `digest` z GitHub ma postać "sha256:<hex>". Zwraca sam hex albo null. */
    fun parseSha256Digest(raw: String): String? {
        val hex = raw.trim().takeIf { it.startsWith("sha256:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.lowercase()
            ?: return null
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    fun parseVersionCode(tag: String, body: String): Long {
        Regex("versionCode\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        Regex("-b(\\d+)", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        return 0L
    }

    fun parseVersionName(tag: String, body: String): String {
        Regex("versionName\\s*[:=]\\s*([0-9]+(?:\\.[0-9]+)*)", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.getOrNull(1)?.let { return it }
        val cleanedTag = tag.removePrefix("v").removePrefix("V").substringBefore("-b").trim()
        return cleanedTag.ifEmpty { tag }
    }

    fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
