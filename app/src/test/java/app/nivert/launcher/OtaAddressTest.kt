package app.nivert.launcher

import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

/** Aktualizacja pochodzi tylko z serwerów GitHuba, także po przekierowaniu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pl")
class OtaAddressTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val usual = OtaHub.openDownload
    private val visited = mutableListOf<String>()
    private val file = ByteArray(200_000) { 7 }

    @After fun clean() { OtaHub.openDownload = usual }

    private fun download(start: String, redirects: Map<String, String>): Result<java.io.File> {
        OtaHub.openDownload = { url ->
            visited += url.toString()
            object : HttpURLConnection(url) {
                private val next = redirects[url.toString()]
                override fun getResponseCode(): Int {
                    assertFalse("system nie może przekierować sam", instanceFollowRedirects)
                    return if (next != null) 302 else 200
                }
                override fun getHeaderField(name: String?) = if (name == "Location") next else null
                override fun getInputStream() = file.inputStream()
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
            }
        }
        return OtaHub.downloadAssetApk(context, OtaReleaseInfo("v9.0-b999", "9.0", 999L, start, "Nivert.apk", 200_000L)) {}
    }

    @Test fun onlyGitHubOverHttps() {
        val good = listOf(
            "https://github.com/k0k0n/Nivert/releases/download/v1/Nivert.apk", "https://GitHub.com:443/a",
            "https://objects.githubusercontent.com/a?b=c", "https://release-assets.githubusercontent.com/a"
        )
        val bad = listOf(
            "http://github.com/a", "https://github.com:8443/a", "https://github.com@example.com/a", "https://x@github.com/a",
            "https://github.com.example.com/a", "https://example.com/github.com", "https://raw.githubusercontent.com/a", "ftp://github.com/a"
        )
        good.forEach { assertTrue(it, OtaAddress.isAllowed(URL(it))) }
        bad.forEach { assertFalse(it, OtaAddress.isAllowed(URL(it))) }
    }

    @Test fun redirectInsideGitHubWorks() {
        val end = "https://release-assets.githubusercontent.com/plik?podpis=1"
        val got = download("https://github.com/a", mapOf("https://github.com/a" to "/b", "https://github.com/b" to end))
        assertEquals(file.size.toLong(), got.getOrThrow().length())
        assertEquals(listOf("https://github.com/a", "https://github.com/b", end), visited)
    }

    @Test fun redirectOutsideIsNeverOpened() {
        for (away in listOf("https://example.com/Nivert.apk", "http://github.com/Nivert.apk")) {
            visited.clear()
            assertTrue(download("https://github.com/a", mapOf("https://github.com/a" to away)).isFailure)
            assertEquals(listOf("https://github.com/a"), visited)
        }
        visited.clear()
        assertTrue(download("https://example.com/a", emptyMap()).isFailure)
        assertEquals(emptyList<String>(), visited)
    }

    @Test fun endlessRedirectStops() {
        assertTrue(download("https://github.com/a", mapOf("https://github.com/a" to "https://github.com/a")).isFailure)
        assertEquals(OtaAddress.MAX_HOPS + 1, visited.size)
    }

    @Test fun manifestUsesTheNetworkRules() {
        val info = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        val res = info.javaClass.getField("networkSecurityConfigRes").getInt(info)
        assertEquals(R.xml.network_security_config, res)
        val xml = context.resources.getXml(res)
        while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (xml.name == "base-config" && xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) {
                assertFalse(xml.getAttributeBooleanValue(null, "cleartextTrafficPermitted", true))
            }
        }
    }
}
