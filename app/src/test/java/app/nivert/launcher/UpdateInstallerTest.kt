package app.nivert.launcher

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File
import kotlin.coroutines.CoroutineContext

/** Instalacja aktualizacji od przycisku do odpowiedzi systemu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 36], qualifiers = "pl")
class UpdateInstallerTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val installer get() = context.packageManager.packageInstaller
    private val release = OtaReleaseInfo("v9.0-b999", "9.0", 999L, "", "Nivert.apk", 200_000L)

    @Before fun start() {
        // Zapis w tle ścigał się z testem.
        OtaHub.installThread = Dispatchers.Unconfined
        val apk = File(context.cacheDir, "ota").apply { mkdirs() }.resolve("Nivert-update.apk")
        apk.writeBytes(ByteArray(200_000) { 7 })
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        OtaHub.show(OtaUiState(OtaStatus.READY_TO_INSTALL, availableRelease = release, downloadedApkPath = apk.path))
    }

    @After fun clean() {
        OtaHub.onInstallStopped("koniec testu")
        OtaHub.show(OtaUiState())
        OtaHub.installThread = Dispatchers.IO
    }

    private fun answer(status: Int, question: Intent? = null) = UpdateInstallReceiver().onReceive(
        context,
        Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(Intent.EXTRA_INTENT, question)
    )

    private fun install() {
        OtaHub.installDownloadedApk(context)
        assertEquals(ShadowLog.getLogsForTag("OtaHub").toString(), OtaStatus.INSTALLING, OtaHub.state.value.status)
        assertEquals(1, installer.mySessions.size)
    }

    @Test fun sessionUpdatesNivertItself() {
        install()
        assertEquals(context.packageName, installer.mySessions.single().appPackageName)
        assertNull("osobny ekran instalatora", shadowOf(context).nextStartedActivity)
    }

    @Test fun systemQuestionIsShown() {
        install()
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("pytanie.systemu"))
        assertEquals("pytanie.systemu", shadowOf(context).nextStartedActivity.action)
        answer(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        assertEquals("Instalacja anulowana", OtaHub.state.value.installNote)
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test fun samsungHintsAtAutoBlocker() {
        val hint = context.getString(R.string.samsung_auto_blocker)
        org.robolectric.shadows.ShadowBuild.setManufacturer("samsung")
        install()
        answer(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertTrue(OtaHub.state.value.installNote.endsWith(hint))
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        install()
        answer(PackageInstaller.STATUS_FAILURE_STORAGE)
        assertTrue("brak miejsca to nie blokada", hint !in OtaHub.state.value.installNote)
    }

    @Test fun refusedSessionFallsBackToTheInstaller() {
        org.robolectric.shadows.ShadowBuild.setManufacturer("samsung")
        install()
        answer(PackageInstaller.STATUS_FAILURE)
        assertEquals(Intent.ACTION_VIEW, shadowOf(context).nextStartedActivity.action)
        assertTrue(OtaHub.state.value.installNote.endsWith(context.getString(R.string.samsung_auto_blocker)))
        assertEquals(OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
    }

    @Test fun installContinuesAfterPermission() {
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        OtaHub.installDownloadedApk(context)
        assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, shadowOf(context).nextStartedActivity.action)
        OtaHub.continueAfterPermission(context)
        assertEquals("bez zgody nic nie rusza", OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        OtaHub.continueAfterPermission(context)
        assertEquals(1, installer.mySessions.size)
    }

    @Test fun unattendedInstallOpensNoWindows() {
        for (reply in listOf(PackageInstaller.STATUS_PENDING_USER_ACTION, PackageInstaller.STATUS_FAILURE)) {
            OtaHub.installDownloadedApk(context, alone = true)
            assertEquals(OtaStatus.INSTALLING, OtaHub.state.value.status)
            answer(reply, Intent("pytanie.systemu"))
            assertNull("nikt nie patrzy, więc bez okien", shadowOf(context).nextStartedActivity)
            assertEquals(OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        }
    }

    @Config(sdk = [36], qualifiers = "pl")
    @Test fun readyUpdateWaitsForTheScreenToGoOff() {
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        val notes = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val ready = OtaHub.state.value.availableRelease!!
        assertTrue("domyślnie włączone", OtaHub.isAutoInstallEnabled(context))
        power.setIsInteractive(true)
        OtaHub.onReady(context, ready)
        assertEquals(OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        val note = notes.allNotifications.single()
        assertEquals("Nowa wersja Nivert ${ready.versionName}", note.extras.getString(android.app.Notification.EXTRA_TITLE))
        assertEquals("Co nowego?", note.actions.single().title.toString())
        val news = shadowOf(note.actions.single().actionIntent).savedIntent
        val install = shadowOf(note.contentIntent).savedIntent
        assertTrue(OtaHub.asksForNews(news) && !OtaHub.asksForUpdate(news))
        assertTrue(OtaHub.asksForUpdate(install) && !OtaHub.asksForNews(install))
        val waiting = context.getSystemService(JobScheduler::class.java).allPendingJobs.single()
        assertEquals("zagląda bez pytania GitHuba", false, waiting.isPeriodic)
        assertTrue("najpierw czas dla powiadomienia: ${waiting.minLatencyMillis}", waiting.minLatencyMillis in OtaHub.ALONE_AFTER_MS - 60_000L..OtaHub.ALONE_AFTER_MS)
        power.setIsInteractive(false)
        OtaHub.installIfScreenIsOff(context) {}
        assertEquals("powiadomienie dopiero przyszło", OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        context.getSharedPreferences("nivert_ota_prefs", 0).edit().putLong("ota_notified_at", System.currentTimeMillis() - OtaHub.ALONE_AFTER_MS).commit()
        var done = false
        OtaHub.installIfScreenIsOff(context) { done = true }
        assertTrue(done)
        assertEquals(OtaStatus.INSTALLING, OtaHub.state.value.status)
        OtaHub.onInstallStopped("nie wyszło")
        OtaHub.onReady(context, ready)
        assertEquals("druga próba czeka na palec", OtaStatus.READY_TO_INSTALL, OtaHub.state.value.status)
        assertEquals(1, notes.size())
    }

    /** Zapis do sesji, który rusza dopiero po [run]. */
    private class SlowDisk : CoroutineDispatcher() {
        private val waiting = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val busy get() = waiting.isNotEmpty()
        override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        fun run() { while (true) (waiting.poll() ?: break).run() }
    }

    private fun until(what: String, ready: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ready()) {
            assertTrue("nie doczekałem się: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun screenOff() = shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)

    @Config(sdk = [36], qualifiers = "pl")
    @Test fun jobWaitsUntilTheSystemHasTheFile() {
        val disk = SlowDisk()
        OtaHub.installThread = disk
        screenOff()
        var done = 0
        OtaHub.installIfScreenIsOff(context) { done++ }
        until("zapis") { disk.busy }
        assertEquals("zapis jeszcze trwa", 0, done)
        // Drugie zadanie w tym samym czasie też czeka.
        OtaHub.checkSilentlyIfDue(context) { done++ }
        assertEquals(0, done)
        disk.run()
        until("koniec zadań") { done == 2 }
        assertEquals("bez czekania na odpowiedź systemu", OtaStatus.INSTALLING, OtaHub.state.value.status)
        assertEquals(1, installer.mySessions.size)
    }

    @Config(sdk = [36], qualifiers = "pl")
    @Test fun periodicCheckWaitsForTheInstallToo() {
        context.getSharedPreferences("nivert_ota_prefs", 0).edit()
            .putLong("ota_last_check_ms", System.currentTimeMillis())
            .putString("ota_downloaded_tag", "v9.0-b999")
            .putString("ota_release_json", """{"tag_name":"v9.0-b999","body":"","assets":[{"name":"Nivert.apk","browser_download_url":"https://github.com/a","size":200000}]}""")
            .commit()
        val disk = SlowDisk()
        OtaHub.installThread = disk
        OtaHub.show(OtaUiState())
        screenOff()
        var done = false
        OtaHub.checkSilentlyIfDue(context) { done = true }
        until("zapis") { disk.busy }
        assertFalse(done)
        disk.run()
        until("koniec zadania") { done }
        assertEquals(1, installer.mySessions.size)
    }

    @Config(sdk = [36], qualifiers = "pl")
    @Test fun failedInstallEndsTheJob() {
        OtaHub.installThread = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = throw IllegalStateException("dysk")
        }
        screenOff()
        var done = false
        OtaHub.installIfScreenIsOff(context) { done = true }
        until("koniec zadania") { done }
    }

    @Config(sdk = [36], qualifiers = "pl")
    @Test fun missingFileIsNotDownloadedBehindYourBack() {
        File(OtaHub.state.value.downloadedApkPath!!).delete()
        screenOff()
        var done = false
        OtaHub.installIfScreenIsOff(context) { done = true }
        assertTrue(done)
        assertEquals("czeka na Wi-Fi", OtaStatus.UPDATE_AVAILABLE, OtaHub.state.value.status)
        assertEquals(0, installer.mySessions.size)
    }

    @Test fun checksEverySixHoursAndIsScheduledOnce() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        repeat(2) { UpdateCheckJob.schedule(context) }
        assertEquals(6 * 3_600_000L, scheduler.allPendingJobs.single().intervalMillis)
    }

    @Test fun turningChecksOffStopsTheWaitingUpdateToo() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        UpdateCheckJob.schedule(context)
        UpdateCheckJob.lookAgainSoon(context)
        assertEquals(2, scheduler.allPendingJobs.size)
        OtaHub.setAutoCheckEnabled(context, false)
        assertEquals(0, scheduler.allPendingJobs.size)
        OtaHub.setAutoCheckEnabled(context, true)
        assertEquals(1, scheduler.allPendingJobs.size)
    }

    @Test fun recentCheckEndsTheJobAtOnce() {
        context.getSharedPreferences("nivert_ota_prefs", 0).edit().putLong("ota_last_check_ms", System.currentTimeMillis()).commit()
        var done = 0
        OtaHub.checkSilentlyIfDue(context) { done++ }
        assertEquals(1, done)
    }

    @Test fun oldNotificationDoesNotAskAgainAfterUpdate() {
        fun tap(build: Long) = Intent().putExtra(OtaHub.EXTRA_RUN_UPDATE, true).putExtra("extra_from_build", build)
        assertTrue(OtaHub.asksForUpdate(tap(BuildConfig.VERSION_CODE.toLong())))
        assertFalse(OtaHub.asksForUpdate(tap(BuildConfig.VERSION_CODE - 1L)))
        assertFalse(OtaHub.asksForUpdate(Intent()))
    }
}
