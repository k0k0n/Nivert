package app.nivert.launcher

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class OtaStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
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
    val downloadedApkPath: String? = null
)

object OtaHub {
    private const val PREFS_NAME = "nivert_ota_prefs"
    private const val KEY_LAST_CHECK = "ota_last_check_ms"
    private const val KEY_LAST_NOTIFIED_TAG = "ota_last_notified_tag"
    private const val KEY_LAST_NOTIFIED_READY_TAG = "ota_last_notified_ready_tag"
    private const val KEY_AUTO_DOWNLOAD = "ota_auto_download"
    private const val KEY_DOWNLOADED_TAG = "ota_downloaded_tag"
    private const val KEY_DOWNLOADED_SHA256 = "ota_downloaded_sha256"
    private const val LOG_TAG = "OtaHub"
    private const val MIN_APK_BYTES = 100_000L
    /** Publiczne repo z wydaniami. Odczyt bez konta, więc GitHub liczy zapytania na adres sieci (60 na godzinę). */
    private const val REPO = "k0k0n/nivert"
    const val PROJECT_PAGE = "https://github.com/$REPO"
    private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val NOTIF_CHANNEL_ID = "nivert_ota_updates_v2"
    private const val NOTIF_ID = 2301
    const val EXTRA_RUN_UPDATE = "extra_run_update"

    private val otaScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(OtaUiState())
    val state: StateFlow<OtaUiState> = _state.asStateFlow()

    fun hasPostNotificationsPermission(context: Context): Boolean {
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

    fun isAutoDownloadEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_DOWNLOAD, true)

    fun setAutoDownloadEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DOWNLOAD, enabled)
            .apply()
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
            message = "Anulowano — kliknij, aby sprawdzić ponownie"
        ) }
    }

    /** Dotknięcie banera lub powiadomienia: instaluje pobrany APK albo pobiera i instaluje nową wersję. */
    fun runAvailableUpdate(context: Context) {
        when (_state.value.status) {
            OtaStatus.READY_TO_INSTALL -> installDownloadedApk(context)
            OtaStatus.UPDATE_AVAILABLE -> startDownloadAndInstall(context, autoLaunchInstaller = true)
            OtaStatus.DOWNLOADING, OtaStatus.CHECKING -> Unit
            // Proces wystartował od nowa i nie zna jeszcze wydania: sprawdzamy, baner pokaże się sam.
            else -> startCheckForUpdate(context, silent = false)
        }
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
        if (!hasPostNotificationsPermission(context)) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (readyToInstall) KEY_LAST_NOTIFIED_READY_TAG else KEY_LAST_NOTIFIED_TAG
        if (prefs.getString(key, "") == release.tagName) return

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                "Aktualizacje Nivert",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Powiadomienia o nowych wersjach launchera Nivert"
            }
            nm.createNotificationChannel(channel)

            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_RUN_UPDATE, true)
            }
            val pi = PendingIntent.getActivity(
                context,
                NOTIF_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val titleText = "Aktualizacja gotowa"
            val bodyText = if (readyToInstall) {
                "Dotknij, aby zainstalować v${release.versionName}"
            } else {
                "Dotknij, aby pobrać i zainstalować v${release.versionName}"
            }

            val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(titleText)
                .setContentText(bodyText)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()

            nm.notify(NOTIF_ID, notif)
            prefs.edit().putString(key, release.tagName).apply()
        } catch (e: Exception) {
            Log.w("Nivert/OTA", "postSystemUpdateNotification: błąd pominięty", e)
        }
    }

    fun checkSilentlyIfDue(context: Context) {
        val appCtx = context.applicationContext
        refreshInstalledVersion(appCtx)
        if (activeJob?.isActive == true) return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        startCheckForUpdate(appCtx, silent = true)
    }

    fun startCheckForUpdate(context: Context, silent: Boolean = false) {
        val appCtx = context.applicationContext
        if (activeJob?.isActive == true && _state.value.status == OtaStatus.DOWNLOADING) return
        activeJob?.cancel()
        activeJob = otaScope.launch {
            checkForUpdateInternal(appCtx, silent)
        }
    }

    fun startDownloadAndInstall(context: Context, autoLaunchInstaller: Boolean = true) {
        val appCtx = context.applicationContext
        if (activeJob?.isActive == true && _state.value.status == OtaStatus.DOWNLOADING) return
        activeJob?.cancel()
        activeJob = otaScope.launch {
            downloadAndInstallInternal(appCtx, autoLaunchInstaller = autoLaunchInstaller)
        }
    }

    private suspend fun checkForUpdateInternal(context: Context, silent: Boolean) {
        val (curName, curCode) = getInstalledVersion(context)

        if (!silent) {
            _state.update { it.copy(
                status = OtaStatus.CHECKING,
                currentVersionName = curName,
                currentVersionCode = curCode,
                message = "Sprawdzanie GitHub Releases..."
            ) }
        }

        val result = try {
            withTimeout(20_000L) {
                withContext(Dispatchers.IO) {
                    fetchLatestRelease()
                }
            }
        } catch (_: TimeoutCancellationException) {
            Result.failure(Exception("Przekroczono czas połączenia (20s) — spróbuj ponownie"))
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
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()

        result.fold(
            onSuccess = { release ->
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
                            message = "Gotowa do instalacji: v${release.versionName} (build ${release.versionCode})"
                        )
                        postSystemUpdateNotification(context, release, readyToInstall = true)
                    } else {
                        _state.value = OtaUiState(
                            status = OtaStatus.UPDATE_AVAILABLE,
                            currentVersionName = curName,
                            currentVersionCode = curCode,
                            availableRelease = release,
                            message = "Dostępna nowa wersja: v${release.versionName} (build ${release.versionCode})"
                        )
                        if (isAutoDownloadEnabled(context) && isOnUnmeteredNetwork(context)) {
                            downloadAndInstallInternal(context, autoLaunchInstaller = false)
                        } else {
                            postSystemUpdateNotification(context, release, readyToInstall = false)
                        }
                    }
                } else if (!silent) {
                    _state.value = OtaUiState(
                        status = OtaStatus.UP_TO_DATE,
                        currentVersionName = curName,
                        currentVersionCode = curCode,
                        availableRelease = release,
                        message = "Masz najnowszą wersję (v$curName, build $curCode)"
                    )
                }
            },
            onFailure = { err ->
                if (!silent) {
                    _state.update { it.copy(
                        status = OtaStatus.ERROR,
                        currentVersionName = curName,
                        currentVersionCode = curCode,
                        message = err.message ?: "Błąd sprawdzania aktualizacji"
                    ) }
                }
            }
        )
    }

    private suspend fun downloadAndInstallInternal(
        context: Context,
        autoLaunchInstaller: Boolean = true
    ) {
        val release = _state.value.availableRelease ?: return

        _state.update { it.copy(
            status = OtaStatus.DOWNLOADING,
            downloadProgress = 0f,
            message = "Pobieranie ${release.assetName}..."
        ) }

        val downloadResult = try {
            withContext(Dispatchers.IO) {
                downloadAssetApk(context, release) { progress ->
                    _state.update { it.copy(
                        downloadProgress = progress,
                        message = "Pobieranie v${release.versionName}... ${(progress * 100).toInt()}%"
                    ) }
                }
            }
        } catch (e: CancellationException) {
            if (_state.value.status == OtaStatus.DOWNLOADING) {
                _state.update { it.copy(
                    status = OtaStatus.UPDATE_AVAILABLE,
                    downloadProgress = 0f,
                    message = "Pobieranie anulowane"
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
                    message = if (autoLaunchInstaller) {
                        "Pobrano v${release.versionName} — otwieram instalator"
                    } else {
                        "Pobrano w tle v${release.versionName} — gotowe do instalacji"
                    }
                ) }
                if (autoLaunchInstaller) {
                    withContext(Dispatchers.Main) {
                        installDownloadedApk(context)
                    }
                } else {
                    postSystemUpdateNotification(context, release, readyToInstall = true)
                }
            },
            onFailure = { err ->
                if (!autoLaunchInstaller) {
                    _state.update { it.copy(
                        status = OtaStatus.UPDATE_AVAILABLE,
                        downloadProgress = 0f,
                        message = "Dostępna nowa wersja: v${release.versionName} (dotknij, aby pobrać)"
                    ) }
                    postSystemUpdateNotification(context, release, readyToInstall = false)
                } else {
                    _state.update { it.copy(
                        status = OtaStatus.ERROR,
                        message = err.message ?: "Błąd pobierania APK"
                    ) }
                }
            }
        )
    }

    fun installDownloadedApk(context: Context) {
        val path = _state.value.downloadedApkPath ?: return
        val apkFile = File(path)
        if (!apkFile.exists()) {
            LiquidToast.show(context, "Brak pobranego pliku APK — pobierz ponownie", Toast.LENGTH_SHORT)
            return
        }

        if (!context.packageManager.canRequestPackageInstalls()) {
            LiquidToast.show(
                context,
                "Włącz „Zezwalaj z tego źródła” dla Nivert, a potem wróć i kliknij Zainstaluj",
                Toast.LENGTH_LONG
            )
            try {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
            } catch (e: Exception) {
                Log.w("Nivert/OTA", "installDownloadedApk: błąd pominięty", e)
            }
            return
        }

        try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            LiquidToast.show(context, "Nie można uruchomić instalatora: ${e.message}", Toast.LENGTH_LONG)
        }
    }

    private fun fetchLatestRelease(): Result<OtaReleaseInfo> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://api.github.com/repos/$REPO/releases/latest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "Nivert-Updater")
                setRequestProperty("Cache-Control", "no-cache")
            }

            val code = conn.responseCode
            if (code == 403 || code == 429) {
                return Result.failure(Exception("GitHub chwilowo ogranicza liczbę zapytań. Spróbuj za godzinę."))
            }
            if (code == 404) return Result.failure(Exception("Nie ma jeszcze żadnego wydania"))
            if (code !in 200..299) {
                return Result.failure(Exception("GitHub API zwrócił kod $code"))
            }

            val rawJson = conn.inputStream.bufferedReader().use { it.readText() }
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
                return Result.failure(Exception("Najnowszy Release ($tagName) nie zawiera pliku .apk"))
            }

            val parsedCode = OtaReleaseParsing.parseVersionCode(tagName, body)
            val parsedName = OtaReleaseParsing.parseVersionName(tagName, body)
            val parsedChangelog = parseChangelog("v$parsedName", body)

            Result.success(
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
        } catch (e: Exception) {
            Result.failure(Exception("Błąd połączenia: ${e.message ?: "brak sieci"}"))
        } finally {
            conn?.disconnect()
        }
    }

    private fun downloadAssetApk(
        context: Context,
        release: OtaReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(release.assetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "Nivert-Updater")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return Result.failure(Exception("Błąd pobierania z GitHub (kod $code)"))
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
                        output.write(buffer, 0, read)
                        sha256.update(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            if (pct - lastReported >= 0.02f || pct >= 1f) {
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
                return Result.failure(Exception("Pobrany plik APK ma zły rozmiar (${partFile.length()} zamiast $expectedSize B)"))
            }
            val expectedSha = release.assetSha256
            if (expectedSha != null) {
                val actualSha = sha256.digest().toLowerHex()
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    partFile.delete()
                    Log.w(LOG_TAG, "SHA-256 mismatch: expected=$expectedSha actual=$actualSha")
                    return Result.failure(Exception("Suma kontrolna APK się nie zgadza — plik odrzucony"))
                }
            } else {
                Log.i(LOG_TAG, "Release ${release.tagName} nie podaje sumy SHA-256 — pomijam weryfikację")
            }

            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }

            if (!outFile.exists() || outFile.length() < MIN_APK_BYTES) {
                return Result.failure(Exception("Pobrany plik APK jest niekompletny"))
            }
            onProgress(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(Exception("Błąd pobierania: ${e.message ?: "przerwane połączenie"}"))
        } finally {
            conn?.disconnect()
        }
    }

    private fun ByteArray.toLowerHex(): String =
        joinToString(separator = "") { b -> "%02x".format(b.toInt() and 0xFF) }
}

@Composable
fun WhatsNewOverlay(
    changelog: ReleaseChangelog,
    isPendingUpdate: Boolean,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onInstallUpdate: (() -> Unit)? = null
) {
    val glassPalette = LocalGlassPalette.current
    val fill = rememberGlassFillBrush(settings, glassPalette)
    val surface = rememberWindowSurface(settings, densityBoost = 0.06f)

    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .windowGlass(30.dp, settings, surface)
                .keepsTaps()
                .padding(20.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPendingUpdate) "Dostępna aktualizacja" else "Co nowego w Nivert",
                        color = LiquidColors.Ink,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Wersja ${changelog.versionLabel}",
                        color = ActiveTheme.accentOr(Color(0xFF8FE3FF)),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                CloseCircle(onDismiss, size = 32.dp, icon = 13.dp)
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                if (changelog.added.isNotEmpty()) {
                    ChangelogSectionCard(
                        title = "DODANO",
                        accent = LiquidColors.SuccessLight,
                        items = changelog.added
                    )
                }
                if (changelog.updated.isNotEmpty()) {
                    ChangelogSectionCard(
                        title = "ZAKTUALIZOWANO",
                        accent = LiquidColors.Accent,
                        items = changelog.updated
                    )
                }
                if (changelog.fixed.isNotEmpty()) {
                    ChangelogSectionCard(
                        title = "NAPRAWIONO",
                        accent = LiquidColors.adapt(Color(0xFFFFC978), LiquidColors.LightWarning),
                        items = changelog.fixed
                    )
                }
                if (changelog.isEmpty) {
                    Text(
                        text = "Nowa wersja Nivert gotowa do użycia.",
                        color = LiquidColors.ink(alpha = 0.80f),
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (isPendingUpdate && onInstallUpdate != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LiquidColors.ink(alpha = 0.24f))
                        .border(1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                        .clickable {
                            onDismiss()
                            onInstallUpdate()
                        }
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = "Pobierz i zainstaluj ${changelog.versionLabel}",
                        color = LiquidColors.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LiquidColors.ink(alpha = 0.20f))
                        .border(1.dp, LiquidColors.inkLine(alpha = 0.50f), RoundedCornerShape(16.dp))
                        .clickable { onDismiss() }
                        .padding(vertical = 11.dp)
                ) {
                    Text(
                        text = "Gotowe",
                        color = LiquidColors.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ChangelogSectionCard(
    title: String,
    accent: Color,
    items: List<String>
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = 0.08f))
            .border(0.8.dp, accent.copy(alpha = 0.36f), RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        Text(
            text = title,
            color = accent,
            fontSize = 10.sp,
            letterSpacing = 1.1.sp,
            fontWeight = FontWeight.Bold
        )
        items.forEach { entry ->
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = entry,
                    color = LiquidColors.ink(alpha = 0.90f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
