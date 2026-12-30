package app.nivert.launcher

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.security.MessageDigest

enum class OtaStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    INSTALLING,
    ERROR
}

data class OtaReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Long,
    val assetUrl: String,
    val assetName: String,
    val assetSizeBytes: Long,
    /** SHA-256 (hex, małe litery) z pola `digest` zasobu w GitHub Releases; null, jeśli GitHub go nie podał. */
    val assetSha256: String? = null,
    val rawNotes: String = "",
    val changelog: ReleaseChangelog = ReleaseChangelog(versionName)
)

data class OtaUiState(
    val status: OtaStatus = OtaStatus.IDLE,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    val availableRelease: OtaReleaseInfo? = null,
    val downloadProgress: Float = 0f,
    val message: String = "",
    val downloadedApkPath: String? = null,
    /** Dlaczego gotowa aktualizacja się nie zainstalowała. */
    val installNote: String = ""
) {
    /** Jest co pokazać w oknie aktualizacji. */
    val hasUpdate: Boolean
        get() = availableRelease != null && status in UPDATE_IN_PROGRESS
}

private val UPDATE_IN_PROGRESS =
    setOf(OtaStatus.UPDATE_AVAILABLE, OtaStatus.DOWNLOADING, OtaStatus.READY_TO_INSTALL, OtaStatus.INSTALLING)

/** Skąd wolno pobrać aktualizację: tylko HTTPS i tylko serwery, z których GitHub wydaje pliki wydań. */
internal object OtaAddress {
    val REDIRECTS = setOf(301, 302, 303, 307, 308)
    const val MAX_HOPS = 5

    private val hosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    fun isAllowed(url: URL): Boolean =
        url.protocol == "https" && url.userInfo == null && (url.port == -1 || url.port == 443) && url.host.lowercase(Locale.ROOT) in hosts
}

object OtaHub {
    private const val PREFS_NAME = "nivert_ota_prefs"
    private const val KEY_LAST_CHECK = "ota_last_check_ms"
    private const val KEY_NOTIFIED_AT = "ota_notified_at"
    private const val KEY_NOTIFIED_AT_TAG = "ota_notified_at_tag"
    private const val KEY_LAST_NOTIFIED_TAG = "ota_last_notified_tag"
    private const val KEY_LAST_NOTIFIED_READY_TAG = "ota_last_notified_ready_tag"
    private const val KEY_AUTO_CHECK = "ota_auto_check"
    private const val KEY_AUTO_DOWNLOAD = "ota_auto_download"
    private const val KEY_AUTO_INSTALL = "ota_auto_install"
    private const val KEY_ATTEMPTED_TAG = "ota_attempted_tag"
    private const val KEY_DOWNLOADED_TAG = "ota_downloaded_tag"
    private const val KEY_DOWNLOADED_SHA256 = "ota_downloaded_sha256"
    private const val LOG_TAG = "OtaHub"
    private const val MIN_APK_BYTES = 100_000L

    /** Nivert waży kilka MB. Większego pliku nie zapisujemy, nawet gdy GitHub nie poda rozmiaru. */
    @VisibleForTesting
    internal const val MAX_APK_BYTES = 80L * 1024 * 1024
    /** Publiczne repo z wydaniami. Odczyt bez konta, więc GitHub liczy zapytania na adres sieci (60 na godzinę). */
    private const val REPO = "k0k0n/nivert"
    const val PROJECT_PAGE = "https://github.com/$REPO"
    /** W jednej sieci może być wiele telefonów, a GitHub liczy im zapytania wspólnie. */
    const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    /** Nieudane sprawdzenie, np. bez sieci, nie może czekać na następne tak długo jak udane. */
    private const val RETRY_MS = 30L * 60L * 1000L
    private const val KEY_RELEASE_ETAG = "ota_release_etag"
    private const val KEY_RELEASE_JSON = "ota_release_json"
    private const val NOTIF_CHANNEL_ID = "nivert_ota_updates_v2"
    private const val NOTIF_ID = 2301
    const val EXTRA_RUN_UPDATE = "extra_run_update"
    const val EXTRA_SHOW_NEWS = "extra_show_news"
    /** Tyle powiadomienie ma czasu dla siebie, zanim aktualizacja zainstaluje się bez pytania. */
    @VisibleForTesting
    internal const val ALONE_AFTER_MS = 6L * 60L * 60L * 1000L
    private const val EXTRA_FROM_BUILD = "extra_from_build"
    private const val KEY_UPDATING_FROM = "ota_updating_from"
    /** Bez odpowiedzi systemu w tym czasie przycisk wraca, żeby dało się spróbować jeszcze raz. */
    private const val INSTALL_ANSWER_MS = 45_000L

    private val otaScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    /** Ktoś czeka przy oknie aktualizacji, więc po pobraniu od razu instalujemy. Zamknięte okno to odwołuje. */
    private var installWhenDownloaded = false
    private var waitsForPermission = false

    /** Instalacja ruszyła sama przy zgaszonym ekranie: nie otwiera żadnych okien, najwyżej zostawia powiadomienie. */
    private var unattended = false
    private var installJob: Job? = null

    /** Trwa zapis pliku do sesji. Koniec znaczy, że system ma już całą wersję albo jej odmówił. */
    private var handover: CompletableJob? = null

    @VisibleForTesting
    internal var installThread: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    internal var openDownload: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }

    @VisibleForTesting
    internal var latestReleaseUrl = "https://api.github.com/repos/$REPO/releases/latest"

    private val _state = MutableStateFlow(OtaUiState())
    val state: StateFlow<OtaUiState> = _state.asStateFlow()

    @VisibleForTesting
    internal fun show(state: OtaUiState) {
        _state.value = state
    }

    /** Czy powiadomienie o wydaniu naprawdę się pokaże: zgoda, przełącznik aplikacji i jej kanał. */
    fun canNotify(context: Context): Boolean {
        if (!hasNotificationsPermission(context)) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(NOTIF_CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun hasNotificationsPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Auto-pobieranie w tle tylko przez sieć bez limitu (Wi-Fi/Ethernet), żeby nie zużywać pakietu danych. */
    private fun isOnUnmeteredNetwork(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    private fun willDownloadAlone(context: Context): Boolean = isAutoDownloadEnabled(context) && isOnUnmeteredNetwork(context)

    /** Czy zaglądać na GitHub samemu. Wyłączone = tylko przycisk na ekranie aktualizacji. */
    fun isAutoCheckEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        UpdateCheckJob.schedule(context)
    }

    fun isAutoDownloadEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_DOWNLOAD, true)

    fun setAutoDownloadEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DOWNLOAD, enabled)
            .apply()
    }

    /** Instalacja bez pytania, gdy telefon leży ze zgaszonym ekranem. Od Androida 12 system na to pozwala. */
    fun isAutoInstallEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_INSTALL, true)

    fun setAutoInstallEnabled(context: Context, enabled: Boolean) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_INSTALL, enabled).apply()

    /** Pobrana wersja mówi o sobie powiadomieniem. Kto go nie stuknie, dostanie ją sam po kilku godzinach, przy zgaszonym ekranie. */
    @VisibleForTesting
    internal fun onReady(context: Context, release: OtaReleaseInfo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val inUse = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        // Raz na wersję: nieudanej instalacji nie powtarzamy w kółko, tylko czeka na palec.
        val alone = isAutoInstallEnabled(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            prefs.getString(KEY_ATTEMPTED_TAG, "") != release.tagName && context.packageManager.canRequestPackageInstalls()
        postSystemUpdateNotification(context, release, readyToInstall = true)
        if (!alone) return
        val left = noticeLeft(context, prefs, release)
        if (inUse || left > 0L) {
            Log.i(LOG_TAG, "${release.tagName} czeka na zgaszony ekran, najwcześniej za ${left / 60_000L} min")
            UpdateCheckJob.lookAgainSoon(context, left)
        } else {
            prefs.edit().putString(KEY_ATTEMPTED_TAG, release.tagName).apply()
            installDownloadedApk(context, alone = true)
        }
    }

    /** Ile jeszcze powiadomienie czeka na palec. Bez zgody na powiadomienia nie ma na co czekać. */
    private fun noticeLeft(context: Context, prefs: SharedPreferences, release: OtaReleaseInfo): Long {
        if (!canNotify(context) || prefs.getString(KEY_NOTIFIED_AT_TAG, "") != release.tagName) return 0L
        val passed = System.currentTimeMillis() - prefs.getLong(KEY_NOTIFIED_AT, 0L)
        // Zegar cofnięty ręcznie nie może wstrzymać aktualizacji na dłużej.
        return if (passed in 0 until ALONE_AFTER_MS) ALONE_AFTER_MS - passed else 0L
    }

    /** Pobrana wersja sprawdza, czy ekran już zgasł. Nie pyta przy tym GitHuba. */
    internal fun installIfScreenIsOff(context: Context, onDone: () -> Unit) {
        val now = _state.value
        val release = now.availableRelease
        if (now.status != OtaStatus.READY_TO_INSTALL || release == null) return checkSilentlyIfDue(context, onDone = onDone)
        onReady(context, release)
        afterHandover(onDone)
    }

    /** Zadanie w tle kończy się dopiero po oddaniu pliku systemowi: bez niego telefon może uśpić zapis w połowie. */
    private fun afterHandover(onDone: () -> Unit) {
        handover?.invokeOnCompletion { onDone() } ?: onDone()
    }

    private fun getCachedApkForTag(context: Context, release: OtaReleaseInfo): File? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_DOWNLOADED_TAG, "") != release.tagName) return null
        val expectedSha = release.assetSha256
        if (expectedSha != null && prefs.getString(KEY_DOWNLOADED_SHA256, null) != expectedSha) return null
        val file = File(File(context.cacheDir, "ota"), "Nivert-update.apk")
        return if (file.exists() && file.length() >= MIN_APK_BYTES) file else null
    }

    fun getInstalledVersion(context: Context): Pair<String, Long> {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val vName = info.versionName ?: BuildConfig.VERSION_NAME
            val vCode = PackageInfoCompat.getLongVersionCode(info)
            vName to vCode
        } catch (e: Exception) {
            Log.w("Nivert/OTA", "getInstalledVersion: błąd pominięty", e)
            BuildConfig.VERSION_NAME to BuildConfig.VERSION_CODE.toLong()
        }
    }

    fun refreshInstalledVersion(context: Context) {
        val (vName, vCode) = getInstalledVersion(context)
        val jobGone = activeJob?.isActive != true
        _state.update { cur ->
            val unstuckStatus = if (jobGone && (cur.status == OtaStatus.CHECKING || cur.status == OtaStatus.DOWNLOADING)) {
                OtaStatus.IDLE
            } else {
                cur.status
            }
            val unstuckMsg = if (unstuckStatus != cur.status) "" else cur.message
            cur.copy(
                status = unstuckStatus,
                message = unstuckMsg,
                currentVersionName = vName,
                currentVersionCode = vCode
            )
        }
    }

    fun cancelActiveOperation(context: Context) {
        activeJob?.cancel()
        activeJob = null
        val (curName, curCode) = getInstalledVersion(context)
        val hasRel = (_state.value.availableRelease?.versionCode ?: Long.MIN_VALUE) > curCode
        _state.update { it.copy(
            status = if (hasRel) OtaStatus.UPDATE_AVAILABLE else OtaStatus.IDLE,
            downloadProgress = 0f,
            currentVersionName = curName,
            currentVersionCode = curCode,
            message = str(R.string.cancelled_tap_to_check_again)
        ) }
    }

    /** „Aktualizuj” z banera, powiadomienia lub okna: instaluje pobrany APK albo najpierw go pobiera. */
    fun runAvailableUpdate(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        when (_state.value.status) {
            OtaStatus.READY_TO_INSTALL -> installDownloadedApk(context)
            OtaStatus.UPDATE_AVAILABLE -> startDownloadAndInstall(context)
            OtaStatus.DOWNLOADING -> installWhenDownloaded = true
            OtaStatus.CHECKING, OtaStatus.INSTALLING -> Unit
            // Nieudane pobieranie zna już wydanie, więc próbuje od razu jeszcze raz.
            OtaStatus.ERROR ->
                if ((_state.value.availableRelease?.versionCode ?: 0L) > _state.value.currentVersionCode) startDownloadAndInstall(context)
                else startCheckForUpdate(context)
            // Proces wystartował od nowa i nie zna jeszcze wydania: najpierw sprawdzamy, a potem od razu instalujemy,
            // bo o to ktoś właśnie poprosił, stukając powiadomienie.
            else -> {
                startCheckForUpdate(context, silent = false)
                installWhenDownloaded = true
            }
        }
    }

    /** Zamknięte okno: pobieranie leci dalej w tle, ale launcher nie zniknie nikomu spod palca, żeby się zainstalować. */
    fun onUpdateWindowClosed() {
        installWhenDownloaded = false
        waitsForPermission = false
    }

    /** Aktywność wznowiona po aktualizacji ma dalej intencję ze starego powiadomienia. */
    fun asksForUpdate(intent: Intent?): Boolean = asks(intent, EXTRA_RUN_UPDATE)

    /** „Co nowego?” w powiadomieniu: otwiera stronę z listą zmian, a decyzja zostaje na niej. */
    fun asksForNews(intent: Intent?): Boolean = asks(intent, EXTRA_SHOW_NEWS)

    private fun asks(intent: Intent?, what: String): Boolean {
        if (intent?.getBooleanExtra(what, false) != true) return false
        val current = BuildConfig.VERSION_CODE.toLong()
        return intent.getLongExtra(EXTRA_FROM_BUILD, current) == current
    }

    /** Pierwszy start po aktualizacji: sprząta pobrany plik i powiadomienie. O zmianach mówiło już ono, więc żadne okno się nie otwiera. */
    fun finishedUpdate(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val from = prefs.getLong(KEY_UPDATING_FROM, 0L)
        if (from == 0L || getInstalledVersion(context).second <= from) return
        prefs.edit().remove(KEY_UPDATING_FROM).remove(KEY_DOWNLOADED_TAG).remove(KEY_DOWNLOADED_SHA256).apply()
        File(context.cacheDir, "ota").deleteRecursively()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIF_ID)
    }

    /**
     * Lista „Co nowego” dla zainstalowanej wersji. Treść leży w `res/raw/changelog.md` — ten sam plik
     * workflow GitHub Actions wkleja do opisu wydania, więc aplikacja i GitHub pokazują to samo.
     */
    fun getInstalledChangelog(context: Context): ReleaseChangelog {
        val (curName, _) = getInstalledVersion(context)
        val body = try {
            context.resources.openRawResource(R.raw.changelog).bufferedReader().use { it.readText() }
        } catch (e: Resources.NotFoundException) {
            Log.w(LOG_TAG, "Brak res/raw/changelog.md", e)
            ""
        } catch (e: IOException) {
            Log.w(LOG_TAG, "Nie udało się odczytać changelog.md", e)
            ""
        }
        return OtaReleaseParsing.parseChangelog("v$curName", body)
    }

    fun parseChangelog(versionLabel: String, body: String): ReleaseChangelog =
        OtaReleaseParsing.parseChangelog(versionLabel, body)

    private fun postSystemUpdateNotification(
        context: Context,
        release: OtaReleaseInfo,
        readyToInstall: Boolean = false
    ) {
        if (!canNotify(context)) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (readyToInstall) KEY_LAST_NOTIFIED_READY_TAG else KEY_LAST_NOTIFIED_TAG
        if (prefs.getString(key, "") == release.tagName) return

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                str(R.string.nivert_updates),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = str(R.string.notifications_about_new_versions_of_the)
            }
            nm.createNotificationChannel(channel)

            fun opens(what: String, code: Int) = PendingIntent.getActivity(
                context,
                code,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(what, true)
                    putExtra(EXTRA_FROM_BUILD, BuildConfig.VERSION_CODE.toLong())
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val update = opens(EXTRA_RUN_UPDATE, NOTIF_ID)

            val titleText = str(R.string.new_version_nivert, release.versionName)
            val bodyText = if (readyToInstall) {
                str(R.string.downloaded_tap_to_install)
            } else {
                str(R.string.tap_to_download_and_install) + if (release.assetSizeBytes > 0L) " • ${megabytes(release.assetSizeBytes)}" else ""
            }

            val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(titleText)
                .setContentText(bodyText)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(update)
                .addAction(0, str(R.string.whats_new_question), opens(EXTRA_SHOW_NEWS, NOTIF_ID + 1))
                .setAutoCancel(true)
                // „Pobrana” zastępuje „jest nowa” po cichu.
                .setOnlyAlertOnce(true)
                .build()

            nm.notify(NOTIF_ID, notif)
            prefs.edit().putString(key, release.tagName).apply()
            if (prefs.getString(KEY_NOTIFIED_AT_TAG, "") != release.tagName) {
                prefs.edit().putString(KEY_NOTIFIED_AT_TAG, release.tagName).putLong(KEY_NOTIFIED_AT, System.currentTimeMillis()).apply()
            }
        } catch (e: Exception) {
            Log.w("Nivert/OTA", "postSystemUpdateNotification: błąd pominięty", e)
        }
    }

    fun checkSilentlyIfDue(context: Context, minAgeMs: Long = CHECK_INTERVAL_MS, onDone: () -> Unit = {}) {
        val appCtx = context.applicationContext
        refreshInstalledVersion(appCtx)
        if (activeJob?.isActive == true || _state.value.status == OtaStatus.INSTALLING) return afterHandover(onDone)
        if (!isAutoCheckEnabled(appCtx)) return onDone()
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        // Zegar cofnięty ręcznie nie może wstrzymać sprawdzania.
        val due = System.currentTimeMillis() - lastCheck !in 0 until minAgeMs
        if (due) startCheckForUpdate(appCtx, silent = true)
        // Po restarcie launchera albo powrocie na Wi-Fi bierzemy się za znaną już wersję, bez pytania GitHuba.
        else if (_state.value.status == OtaStatus.IDLE || _state.value.status == OtaStatus.UPDATE_AVAILABLE && willDownloadAlone(appCtx)) {
            activeJob = otaScope.launch {
                val known = withContext(Dispatchers.IO) { knownRelease(prefs) } ?: return@launch
                onRelease(appCtx, known, silent = true)
            }
        } else return onDone()
        activeJob?.invokeOnCompletion { afterHandover(onDone) } ?: onDone()
    }

    fun startCheckForUpdate(context: Context, silent: Boolean = false) {
        val appCtx = context.applicationContext
        if (activeJob?.isActive == true && _state.value.status == OtaStatus.DOWNLOADING) return
        if (_state.value.status == OtaStatus.INSTALLING) return
        activeJob?.cancel()
        activeJob = otaScope.launch {
            checkForUpdateInternal(appCtx, silent)
        }
    }

    private fun startDownloadAndInstall(context: Context) {
        val appCtx = context.applicationContext
        installWhenDownloaded = true
        if (activeJob?.isActive == true && _state.value.status == OtaStatus.DOWNLOADING) return
        activeJob?.cancel()
        activeJob = otaScope.launch { downloadInternal(appCtx) }
    }

    private suspend fun checkForUpdateInternal(context: Context, silent: Boolean) {
        val (curName, curCode) = getInstalledVersion(context)

        if (!silent) {
            _state.update { it.copy(
                status = OtaStatus.CHECKING,
                currentVersionName = curName,
                currentVersionCode = curCode,
                message = str(R.string.checking_github_releases)
            ) }
        }

        val result = try {
            withTimeout(20_000L) {
                withContext(Dispatchers.IO) {
                    fetchLatestRelease(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
                }
            }
        } catch (_: TimeoutCancellationException) {
            Result.failure(Exception(str(R.string.connection_timed_out_20s_try_again)))
        } catch (e: CancellationException) {
            if (!silent && _state.value.status == OtaStatus.CHECKING) {
                _state.update { it.copy(
                    status = OtaStatus.IDLE,
                    message = ""
                ) }
            }
            throw e
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis() - if (result.isSuccess) 0L else CHECK_INTERVAL_MS - RETRY_MS)
            .apply()

        result.fold(
            onSuccess = { release -> onRelease(context, release, silent) },
            onFailure = { err ->
                if (!silent) {
                    installWhenDownloaded = false
                    _state.update { it.copy(
                        status = OtaStatus.ERROR,
                        currentVersionName = curName,
                        currentVersionCode = curCode,
                        message = err.message ?: str(R.string.could_not_check_for_updates)
                    ) }
                }
            }
        )
    }

    private suspend fun onRelease(context: Context, release: OtaReleaseInfo, silent: Boolean) {
        val (curName, curCode) = getInstalledVersion(context)
        val isNewer = release.versionCode > curCode ||
            (release.versionCode == 0L && OtaReleaseParsing.compareSemver(release.versionName, curName) > 0)

        if (isNewer) {
            val cachedApk = getCachedApkForTag(context, release)
            if (cachedApk != null) {
                _state.value = OtaUiState(
                    status = OtaStatus.READY_TO_INSTALL,
                    currentVersionName = curName,
                    currentVersionCode = curCode,
                    availableRelease = release,
                    downloadProgress = 1f,
                    downloadedApkPath = cachedApk.absolutePath,
                    message = str(R.string.ready_to_install_v_build, release.versionName, release.versionCode)
                )
                if (installWhenDownloaded) installDownloadedApk(context) else onReady(context, release)
            } else {
                _state.value = OtaUiState(
                    status = OtaStatus.UPDATE_AVAILABLE,
                    currentVersionName = curName,
                    currentVersionCode = curCode,
                    availableRelease = release,
                    message = str(R.string.new_version_available_v_build, release.versionName, release.versionCode)
                )
                if (installWhenDownloaded || willDownloadAlone(context)) {
                    downloadInternal(context)
                } else {
                    postSystemUpdateNotification(context, release, readyToInstall = false)
                }
            }
        } else if (!silent) {
            installWhenDownloaded = false
            _state.value = OtaUiState(
                status = OtaStatus.UP_TO_DATE,
                currentVersionName = curName,
                currentVersionCode = curCode,
                availableRelease = release,
                message = str(R.string.you_have_the_latest_version_v, curName, curCode)
            )
        }
    }

    private suspend fun downloadInternal(context: Context) {
        val release = _state.value.availableRelease ?: return

        _state.update { it.copy(
            status = OtaStatus.DOWNLOADING,
            downloadProgress = 0f,
            message = str(R.string.downloading, release.assetName)
        ) }

        val downloadResult = try {
            withContext(Dispatchers.IO) {
                downloadAssetApk(context, release) { progress ->
                    _state.update { it.copy(
                        downloadProgress = progress,
                        message = str(R.string.downloading_v, release.versionName, (progress * 100).toInt())
                    ) }
                }
            }
        } catch (e: CancellationException) {
            if (_state.value.status == OtaStatus.DOWNLOADING) {
                _state.update { it.copy(
                    status = OtaStatus.UPDATE_AVAILABLE,
                    downloadProgress = 0f,
                    message = str(R.string.download_cancelled)
                ) }
            }
            throw e
        }

        downloadResult.fold(
            onSuccess = { apkFile ->
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_DOWNLOADED_TAG, release.tagName)
                    .putString(KEY_DOWNLOADED_SHA256, release.assetSha256)
                    .apply()
                _state.update { it.copy(
                    status = OtaStatus.READY_TO_INSTALL,
                    downloadProgress = 1f,
                    downloadedApkPath = apkFile.absolutePath,
                    installNote = "",
                    message = str(R.string.ready_to_install_v, release.versionName)
                ) }
                if (installWhenDownloaded) {
                    withContext(Dispatchers.Main) {
                        installDownloadedApk(context)
                    }
                } else {
                    withContext(Dispatchers.Main) { onReady(context, release) }
                }
            },
            onFailure = { err ->
                if (!installWhenDownloaded) {
                    _state.update { it.copy(
                        status = OtaStatus.UPDATE_AVAILABLE,
                        downloadProgress = 0f,
                        message = str(R.string.new_version_available_v_tap_to, release.versionName)
                    ) }
                    postSystemUpdateNotification(context, release, readyToInstall = false)
                } else {
                    _state.update { it.copy(
                        status = OtaStatus.ERROR,
                        message = err.message ?: str(R.string.could_not_download_the_apk)
                    ) }
                }
            }
        )
    }

    fun installDownloadedApk(context: Context, alone: Boolean = false) {
        val appCtx = context.applicationContext
        unattended = alone
        installWhenDownloaded = false
        waitsForPermission = false
        if (_state.value.status == OtaStatus.INSTALLING) return
        val apkFile = _state.value.downloadedApkPath?.let(::File)
        if (apkFile == null || !apkFile.exists()) {
            // System czyści pamięć podręczną, gdy brakuje miejsca.
            if (alone) {
                // Nikt o to teraz nie prosił, więc pobierze się przy następnym sprawdzeniu na Wi-Fi.
                unattended = false
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_ATTEMPTED_TAG).apply()
                _state.update { it.copy(status = OtaStatus.UPDATE_AVAILABLE, downloadProgress = 0f, downloadedApkPath = null) }
                return
            }
            startDownloadAndInstall(appCtx)
            return
        }
        if (!appCtx.packageManager.canRequestPackageInstalls()) {
            askForInstallPermission(context)
            return
        }

        _state.update { it.copy(status = OtaStatus.INSTALLING, installNote = "", message = str(R.string.installing)) }
        installJob?.cancel()
        val given = Job()
        handover = given
        installJob = otaScope.launch {
            try {
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putLong(KEY_UPDATING_FROM, getInstalledVersion(appCtx).second)
                    .apply()
                withContext(installThread) { UpdateInstaller.install(appCtx, apkFile) }
                given.complete()
                delay(INSTALL_ANSWER_MS)
                onInstallStopped(str(R.string.the_system_did_not_finish_the), maybeBlocked = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, "sesja instalacji odmówiona", e)
                onSessionRefused(appCtx)
            }
        }
        installJob?.invokeOnCompletion { given.complete() }
    }

    private fun askForInstallPermission(context: Context) {
        waitsForPermission = true
        _state.update { it.copy(installNote = str(R.string.turn_on_allow_from_this_source)) }
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: ActivityNotFoundException) {
            Log.w(LOG_TAG, "brak ekranu zgody na instalowanie", e)
        }
    }

    /** Powrót z ustawień systemu ze świeżą zgodą. */
    fun continueAfterPermission(context: Context) {
        if (!waitsForPermission || !context.packageManager.canRequestPackageInstalls()) return
        installDownloadedApk(context)
    }

    /** Nikt nie patrzy: zamiast okna systemu zostaje powiadomienie „pobrana, zainstaluj”. */
    private fun leaveForLater(context: Context, why: String): Boolean {
        if (!unattended) return false
        unattended = false
        onInstallStopped(why)
        // Mogło zostać odrzucone przed nieudaną próbą, a teraz naprawdę czeka na palec.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_LAST_NOTIFIED_READY_TAG).apply()
        _state.value.availableRelease?.let { postSystemUpdateNotification(context, it, readyToInstall = true) }
        return true
    }

    internal fun onInstallNeedsConfirmation(context: Context, question: Intent?) {
        if (leaveForLater(context, "")) return
        if (question == null) return onSessionRefused(context)
        _state.update { it.copy(message = str(R.string.confirm_the_update_in_the_system)) }
        try {
            context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w(LOG_TAG, "brak okienka z potwierdzeniem", e)
            onSessionRefused(context)
        }
    }

    /**
     * [maybeBlocked]: mogła to zatrzymać Automatyczna blokada Samsunga. System nie mówi tego aplikacji wprost,
     * więc na tych telefonach dopisujemy, gdzie ją sprawdzić.
     */
    internal fun onInstallStopped(why: String, maybeBlocked: Boolean = false) {
        val samsung = maybeBlocked && Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val note = if (samsung) why + "\n" + str(R.string.samsung_auto_blocker) else why
        _state.update {
            if (it.status != OtaStatus.INSTALLING) it
            else it.copy(status = OtaStatus.READY_TO_INSTALL, installNote = note, message = why)
        }
    }

    /** Niektóre nakładki producentów blokują sesje. Wtedy zostaje zwykły instalator, który sam powie, co mu nie pasuje. */
    internal fun onSessionRefused(context: Context) {
        if (_state.value.status != OtaStatus.INSTALLING) return
        if (leaveForLater(context, "")) return
        onInstallStopped(str(R.string.finish_in_the_system_installer), maybeBlocked = true)
        val apkFile = _state.value.downloadedApkPath?.let(::File) ?: return
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: ActivityNotFoundException) {
            Log.w(LOG_TAG, "brak instalatora", e)
            LiquidToast.show(context, str(R.string.could_not_open_the_installer), Toast.LENGTH_LONG)
        }
    }

    /** Ostatnia odpowiedź GitHuba. Trzymamy całą, bo lista zmian zależy od języka, a ten można przełączyć. */
    private fun knownRelease(prefs: SharedPreferences): OtaReleaseInfo? {
        val json = prefs.getString(KEY_RELEASE_JSON, null) ?: return null
        return try {
            parseRelease(json).getOrNull()
        } catch (e: JSONException) {
            Log.w(LOG_TAG, "zapisane wydanie jest uszkodzone", e)
            null
        }
    }

    @VisibleForTesting
    internal fun fetchLatestRelease(prefs: SharedPreferences): Result<OtaReleaseInfo> {
        var conn: HttpURLConnection? = null
        return try {
            val known = knownRelease(prefs)
            val etag = prefs.getString(KEY_RELEASE_ETAG, null).takeIf { known != null }
            val url = URL(latestReleaseUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "Nivert-Updater")
                if (etag != null) setRequestProperty("If-None-Match", etag)
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && known != null) return Result.success(known)
            if (code == 403 || code == 429) {
                return Result.failure(Exception(str(R.string.github_is_limiting_requests_for_now)))
            }
            if (code == 404) return Result.failure(Exception(str(R.string.there_is_no_release_yet)))
            if (code !in 200..299) {
                return Result.failure(Exception(str(R.string.github_api_returned_code, code)))
            }

            val rawJson = BackupLimits.readText(conn.inputStream, BackupLimits.MAX_ANSWER_BYTES)
            parseRelease(rawJson).onSuccess {
                prefs.edit().putString(KEY_RELEASE_ETAG, conn.getHeaderField("ETag")).putString(KEY_RELEASE_JSON, rawJson).apply()
            }
        } catch (e: Exception) {
            Result.failure(Exception(str(R.string.connection_error, e.message ?: str(R.string.no_network))))
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseRelease(rawJson: String): Result<OtaReleaseInfo> {
        val json = JSONObject(rawJson)
        val tagName = json.optString("tag_name", "").trim()
        val body = json.optString("body", "")
        val assets = json.optJSONArray("assets")

        var assetUrl = ""
        var assetName = ""
        var assetSize = 0L
        var assetSha256: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    assetUrl = asset.optString("browser_download_url", "")
                    assetName = name
                    assetSize = asset.optLong("size", 0L)
                    assetSha256 = OtaReleaseParsing.parseSha256Digest(asset.optString("digest", ""))
                    break
                }
            }
        }

        if (assetUrl.isBlank()) {
            return Result.failure(Exception(str(R.string.the_latest_release_has_no_apk, tagName)))
        }

        val parsedCode = OtaReleaseParsing.parseVersionCode(tagName, body)
        val parsedName = OtaReleaseParsing.parseVersionName(tagName, body)
        val parsedChangelog = parseChangelog("v$parsedName", OtaReleaseParsing.notesFor(AppText.isPolish, body))

        return Result.success(
            OtaReleaseInfo(
                tagName = tagName,
                versionName = parsedName,
                versionCode = parsedCode,
                assetUrl = assetUrl,
                assetName = assetName,
                assetSizeBytes = assetSize,
                assetSha256 = assetSha256,
                rawNotes = body,
                changelog = parsedChangelog
            )
        )
    }

    @VisibleForTesting
    internal fun downloadAssetApk(
        context: Context,
        release: OtaReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> {
        var conn: HttpURLConnection? = null
        return try {
            var url = URL(release.assetUrl)
            var hops = 0
            var code: Int
            while (true) {
                // Każdy przystanek osobno: przekierowanie nie może wyprowadzić pobierania poza GitHuba.
                if (!OtaAddress.isAllowed(url)) return Result.failure(Exception(str(R.string.the_update_leads_to_an_unknown)))
                conn = openDownload(url).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "Nivert-Updater")
                }
                code = conn.responseCode
                val next = conn.getHeaderField("Location")
                if (code !in OtaAddress.REDIRECTS || next.isNullOrBlank() || hops++ >= OtaAddress.MAX_HOPS) break
                conn.disconnect()
                url = URL(url, next)
            }
            if (code !in 200..299) {
                return Result.failure(Exception(str(R.string.download_from_github_failed_code, code)))
            }

            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.assetSizeBytes
            val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
            val partFile = File(otaDir, "Nivert-update.apk.part")
            val outFile = File(otaDir, "Nivert-update.apk")
            if (partFile.exists()) partFile.delete()

            val sha256 = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastReported = -1f
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (downloaded + read > MAX_APK_BYTES) {
                            partFile.delete()
                            return Result.failure(Exception(str(R.string.the_apk_is_too_large)))
                        }
                        output.write(buffer, 0, read)
                        sha256.update(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            if (pct - lastReported >= 0.01f || pct >= 1f) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }

            val expectedSize = release.assetSizeBytes
            if (expectedSize > 0L && partFile.length() != expectedSize) {
                partFile.delete()
                return Result.failure(Exception(str(R.string.the_downloaded_apk_has_the_wrong, partFile.length(), expectedSize)))
            }
            val expectedSha = release.assetSha256
            if (expectedSha != null) {
                val actualSha = sha256.digest().toLowerHex()
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    partFile.delete()
                    Log.w(LOG_TAG, "SHA-256 mismatch: expected=$expectedSha actual=$actualSha")
                    return Result.failure(Exception(str(R.string.the_apk_checksum_does_not_match)))
                }
            } else {
                Log.i(LOG_TAG, "Release ${release.tagName} nie podaje sumy SHA-256, zostaje sprawdzenie podpisu")
            }
            if (partFile.length() < MIN_APK_BYTES) {
                partFile.delete()
                return Result.failure(Exception(str(R.string.the_downloaded_apk_is_incomplete)))
            }
            val problem = ApkCheck.problem(context, partFile, release.versionCode)
            if (problem != null) {
                partFile.delete()
                Log.w(LOG_TAG, "plik odrzucony: $problem")
                return Result.failure(Exception(problem))
            }

            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }

            if (!outFile.exists() || outFile.length() < MIN_APK_BYTES) {
                return Result.failure(Exception(str(R.string.the_downloaded_apk_is_incomplete)))
            }
            onProgress(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(Exception(str(R.string.download_error, e.message ?: str(R.string.connection_interrupted))))
        } finally {
            conn?.disconnect()
        }
    }

    private fun ByteArray.toLowerHex(): String =
        joinToString(separator = "") { b -> "%02x".format(b.toInt() and 0xFF) }
}
