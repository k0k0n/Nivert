package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OtaReleaseParsingTest {
    @Test
    fun compareSemver_handlesDifferentLengthsAndNumbers() {
        assertTrue(OtaReleaseParsing.compareSemver("3.10.0", "3.9.1") > 0)
        assertTrue(OtaReleaseParsing.compareSemver("3.9", "3.9.1") < 0)
        assertEquals(0, OtaReleaseParsing.compareSemver("3.9.0", "3.9"))
    }

    @Test
    fun versionCode_prefersBodyOverTag() {
        assertEquals(49L, OtaReleaseParsing.parseVersionCode("v3.9.2-b50", "versionCode: 49"))
        assertEquals(50L, OtaReleaseParsing.parseVersionCode("v3.9.2-b50", "brak"))
        assertEquals(0L, OtaReleaseParsing.parseVersionCode("v3.9.2", ""))
    }

    @Test
    fun versionName_fromBodyOrTag() {
        assertEquals("3.9.2", OtaReleaseParsing.parseVersionName("v3.9.2-b50", ""))
        assertEquals("4.0.0", OtaReleaseParsing.parseVersionName("v3.9.2-b50", "versionName = 4.0.0"))
    }

    @Test
    fun sha256Digest_acceptsOnlyValidSha256() {
        val hex = "2151b604e3429bff440b9fbc03eb3617bc2603cda96c95b9bb05277f9ddba255"
        assertEquals(hex, OtaReleaseParsing.parseSha256Digest("sha256:$hex"))
        assertEquals(hex, OtaReleaseParsing.parseSha256Digest("SHA256:${hex.uppercase()}"))
        assertNull(OtaReleaseParsing.parseSha256Digest(""))
        assertNull(OtaReleaseParsing.parseSha256Digest("md5:abc"))
        assertNull(OtaReleaseParsing.parseSha256Digest("sha256:1234"))
    }

    @Test
    fun changelog_sectionsAndMarkers() {
        val body = """
            versionName: 3.9.2
            versionCode: 49
            ### Dodano
            - Nowy widżet
            ### Naprawiono
            - Krokomierz po restarcie
            * [~] Szybsze ikony
        """.trimIndent()
        val log = OtaReleaseParsing.parseChangelog("v3.9.2", body)
        assertEquals(listOf("Nowy widżet"), log.added)
        assertEquals(listOf("Krokomierz po restarcie"), log.fixed)
        assertEquals(listOf("Szybsze ikony"), log.updated)
    }

    /** Plik z listą zmian musi dać się sparsować — inaczej „Co nowego” i opis wydania będą puste. */
    @Test
    fun bundledChangelogFileParses() {
        val file = File("src/main/res/raw/changelog.md")
        assertTrue("Brak pliku ${file.absolutePath}", file.exists())
        val log = OtaReleaseParsing.parseChangelog("v-test", file.readText())
        assertTrue(!log.isEmpty)
        assertTrue((log.added + log.updated + log.fixed).none { it.startsWith("#") || it.startsWith("-") })
    }
}
