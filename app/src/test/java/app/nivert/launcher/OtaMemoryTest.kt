package app.nivert.launcher

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Co Nivert pamięta o ostatnim wydaniu, żeby nie pobierać go z GitHuba drugi raz. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class OtaMemoryTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val prefs get() = context.getSharedPreferences("nivert_ota_prefs", Context.MODE_PRIVATE)
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String?>())
    private var code = 0
    private val usual = OtaHub.latestReleaseUrl
    private lateinit var server: ServerSocket

    private fun release(build: Int) =
        """{"tag_name":"v9.0-b$build","body":"### Added\\n- News","assets":[{"name":"Nivert.apk","browser_download_url":"https://example.com/Nivert.apk","size":200000}]}"""

    /** Najmniejszy serwer, który zna ETag. */
    private fun answer(call: Socket) {
        val lines = call.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
        val tag = lines.firstOrNull { it.startsWith("If-None-Match:", ignoreCase = true) }?.substringAfter(": ")
        asked += tag
        val status = if (code != 0) code else if (tag == "\"one\"") 304 else 200
        val body = if (status == 200) release(999) else ""
        call.getOutputStream().write("HTTP/1.1 $status X\r\nETag: \"one\"\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
    }

    @Before fun start() {
        server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) try { server.accept().use(::answer) } catch (_: IOException) { }
        }
        OtaHub.latestReleaseUrl = "http://127.0.0.1:${server.localPort}/"
        OtaHub.show(OtaUiState())
    }

    @After fun stop() {
        server.close()
        OtaHub.latestReleaseUrl = usual
        OtaHub.show(OtaUiState())
    }

    @Test fun unchangedReleaseIsNotDownloadedTwice() {
        val first = OtaHub.fetchLatestRelease(prefs).getOrThrow()
        val second = OtaHub.fetchLatestRelease(prefs).getOrThrow()
        assertEquals(listOf(null, "\"one\""), asked)
        assertEquals(999L, first.versionCode)
        assertEquals(first, second)
    }

    @Test fun damagedMemoryAsksForTheWholeRelease() {
        prefs.edit().putString("ota_release_etag", "\"one\"").putString("ota_release_json", "{").commit()
        assertEquals(999L, OtaHub.fetchLatestRelease(prefs).getOrThrow().versionCode)
        assertEquals(listOf<String?>(null), asked)
    }

    @Test fun limitDoesNotForgetTheRelease() {
        OtaHub.fetchLatestRelease(prefs)
        code = 403
        assertTrue(OtaHub.fetchLatestRelease(prefs).isFailure)
        code = 0
        assertEquals(999L, OtaHub.fetchLatestRelease(prefs).getOrThrow().versionCode)
        assertEquals("\"one\"", asked.last())
    }

    private fun silently() {
        var done = false
        OtaHub.checkSilentlyIfDue(context) { done = true }
        val until = System.currentTimeMillis() + 10_000
        while (!done && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("sprawdzanie się nie skończyło", done)
    }

    @Test fun restartRemembersTheUpdateWithoutAsking() {
        OtaHub.setAutoDownloadEnabled(context, false)
        silently()
        assertEquals(OtaStatus.UPDATE_AVAILABLE, OtaHub.state.value.status)
        OtaHub.show(OtaUiState())
        silently()
        assertEquals(OtaStatus.UPDATE_AVAILABLE, OtaHub.state.value.status)
        assertEquals("drugi raz bez sieci", 1, asked.size)
    }

    @Test fun failedCheckIsRepeatedInHalfAnHour() {
        code = 500
        silently()
        val waits = prefs.getLong("ota_last_check_ms", 0L) + OtaHub.CHECK_INTERVAL_MS - System.currentTimeMillis()
        assertTrue("$waits", waits in 25 * 60_000L..30 * 60_000L)
    }
}
