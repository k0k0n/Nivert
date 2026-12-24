package app.nivert.launcher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Okna systemu, które oddają wynik: zgody, wybór plików i podpinanie widżetów. */
internal class StartLaunchers(
    val location: ActivityResultLauncher<String>,
    val contacts: ActivityResultLauncher<String>,
    val calendar: ActivityResultLauncher<String>,
    val notifications: ActivityResultLauncher<String>,
    val bluetooth: ActivityResultLauncher<String>,
    val steps: ActivityResultLauncher<String>,
    val exportBackup: ActivityResultLauncher<String>,
    val importBackup: ActivityResultLauncher<Array<String>>,
    val backupFolder: ActivityResultLauncher<Uri?>,
    val iconPhoto: ActivityResultLauncher<String>,
    val wallpaper: ActivityResultLauncher<String>,
    val widgetPhotos: ActivityResultLauncher<String>,
    val bindWidget: ActivityResultLauncher<Intent>
)

@Composable
internal fun StartStage.rememberStartLaunchers(): StartLaunchers {
    val location = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                val city = WeatherHub.detectDeviceLocation(context)
                if (city != null) {
                    val newSettings = state.settings.copy(
                        weatherCity = city.name,
                        weatherLat = city.lat,
                        weatherLon = city.lon
                    )
                    updateState(state.copy(settings = newSettings))
                    WeatherHub.refreshIfNeeded(newSettings, force = true)
                    LiquidToast.show(context, "Pogoda ustawiona: ${city.name}", Toast.LENGTH_SHORT)
                } else {
                    LiquidToast.show(context, "Nie udało się odczytać lokalizacji", Toast.LENGTH_SHORT)
                }
            }
        } else {
            LiquidToast.show(context, "Brak zgody na lokalizację — wpisz miasto ręcznie", Toast.LENGTH_SHORT)
        }
    }

    val contacts = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsAccess = granted || ContactsRepository.hasPermission(context)
        if (hasContactsAccess) {
            LiquidToast.show(context, "Kontakty w wyszukiwarce włączone", Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, "Brak zgody na kontakty", Toast.LENGTH_SHORT)
        }
    }

    val calendar = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCalendarAccess = granted || CalendarHub.hasPermission(context)
        if (hasCalendarAccess) {
            scope.launch { CalendarHub.refreshEvents(context) }
            LiquidToast.show(context, "Kalendarz połączony", Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, "Brak zgody na Kalendarz", Toast.LENGTH_SHORT)
        }
    }

    val notifications = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostNotificationsAccess = granted || OtaHub.hasPostNotificationsPermission(context)
        if (hasPostNotificationsAccess) {
            LiquidToast.show(context, "Powiadomienia o aktualizacjach OTA włączone", Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, "Włącz powiadomienia Nivert w ustawieniach Androida", Toast.LENGTH_LONG)
        }
    }

    val bluetooth = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || BluetoothBatteryHub.hasPermission(context)) {
            BluetoothBatteryHub.refresh(context)
            LiquidToast.show(context, "Bateria urządzeń Bluetooth włączona", Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, "Brak zgody na odczyt urządzeń Bluetooth", Toast.LENGTH_SHORT)
        }
    }

    val steps = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || StepCounterHub.hasPermission(context)) {
            StepCounterHub.start(context)
            LiquidToast.show(context, "Krokomierz włączony", Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, "Brak zgody na czujnik aktywności fizycznej", Toast.LENGTH_SHORT)
        }
    }

    val exportBackup = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshot = state
        val pwd = pendingExportPassword
        pendingExportPassword = ""
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val payload = EncryptedBackupManager.createBackupBytes(context, snapshot, pwd)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload)
                        out.flush()
                    }
                    true
                } catch (e: Exception) {
                    Log.w("StartScreen", "Nie udało się zapisać kopii zapasowej", e)
                    false
                }
            }
            val msg = when {
                ok && pwd.isNotBlank() -> "Zapisano zaszyfrowaną kopię AES-256 (.nivertbackup)"
                ok -> "Zapisano pełną kopię (.nivertbackup)"
                else -> "Nie udało się zapisać kopii zapasowej"
            }
            LiquidToast.show(context, msg, Toast.LENGTH_LONG)
        }
    }

    val importBackup = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val rawBytes = withContext(Dispatchers.IO) {
                try {
                    // null także wtedy, gdy plik przekracza limit — nie wczytujemy dowolnie dużych plików do pamięci.
                    context.contentResolver.openInputStream(uri)?.use {
                        BackupLimits.readLimited(it, BackupLimits.MAX_BACKUP_FILE_BYTES)
                    }
                } catch (e: Exception) {
                    Log.w("StartScreen", "Nie udało się odczytać pliku kopii", e)
                    null
                }
            }
            if (rawBytes == null || rawBytes.isEmpty()) {
                LiquidToast.show(context, "Nie można odczytać pliku kopii (uszkodzony albo większy niż 64 MB)", Toast.LENGTH_LONG)
                return@launch
            }
            val res = withContext(Dispatchers.IO) {
                EncryptedBackupManager.importBackupBytes(context, rawBytes, password = null, installedApps = apps)
            }
            when (res) {
                is BackupImportResult.Success -> applyRestoredBackup(res.state, res.restoredAssetsCount)
                BackupImportResult.PasswordRequired -> {
                    importPasswordError = null
                    pendingEncryptedImportBytes = rawBytes
                }
                BackupImportResult.WrongPassword,
                BackupImportResult.InvalidFile -> {
                    LiquidToast.show(context, "Nieprawidłowy plik kopii zapasowej Nivert", Toast.LENGTH_LONG)
                }
            }
        }
    }

    val backupFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val enableAfter = enableAutoBackupAfterFolderPick
        enableAutoBackupAfterFolderPick = false
        if (uri == null) return@rememberLauncherForActivityResult
        launcherViewModel.configureAutoBackupFolder(uri, enableImmediately = enableAfter) { updated ->
            val msg = if (updated.enabled) {
                "Automatyczna kopia (co 7 dni) → ${updated.folderDisplayName}"
            } else {
                "Wybrano folder kopii: ${updated.folderDisplayName}"
            }
            LiquidToast.show(context, msg, Toast.LENGTH_LONG)
        }
    }

    val iconPhoto = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        val targetPkg = customizingAppPkg ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val savedFile = IconPackManager.saveCustomIconFromUri(context, targetPkg, uri)
            if (savedFile != null) {
                val curState = state
                val existing = curState.appCustomizations[targetPkg] ?: AppCustomization()
                IconPackManager.deleteCustomIconFile(context, existing.customIconFileName)
                val updatedCust = existing.copy(
                    iconPackPackage = null,
                    iconDrawableName = null,
                    customIconFileName = savedFile
                )
                val newMap = curState.appCustomizations.toMutableMap().apply {
                    put(targetPkg, updatedCust)
                }
                updateState(curState.copy(appCustomizations = newMap))
                LiquidToast.show(context, "Ustawiono własną ikonę z galerii", Toast.LENGTH_SHORT)
            } else {
                LiquidToast.show(context, "Nie udało się wczytać wybranego obrazu", Toast.LENGTH_SHORT)
            }
        }
    }

    val wallpaper = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@rememberLauncherForActivityResult
        scope.launch {
            val screen = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            val done = WallpaperCopy.set(context, uri, screen.width(), screen.height())
            LiquidToast.show(
                context,
                if (done) "Ustawiono tapetę" else "Nie udało się ustawić tej tapety",
                Toast.LENGTH_SHORT
            )
        }
    }
    val widgetPhotos = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val savedNames = PhotoWidgetHub.savePhotosFromUris(context, uris)
            if (savedNames.isNotEmpty()) {
                val cur = state
                val merged = (cur.settings.photoWidgetFiles + savedNames).distinct().takeLast(12)
                updateState(cur.copy(settings = cur.settings.copy(photoWidgetFiles = merged)))
                LiquidToast.show(
                    context,
                    "Dodano ${savedNames.size} zdjęć do widżetu Ramka Zdjęć",
                    Toast.LENGTH_SHORT
                )
            } else {
                LiquidToast.show(context, "Nie udało się wczytać zdjęć", Toast.LENGTH_SHORT)
            }
        }
    }

    val bindWidget = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val req = pendingNativeWidget ?: return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            proceedToConfigureOrCommit(req)
        } else {
            pendingNativeWidget = null
            NativeWidgetHostManager.deleteWidgetId(context, req.appWidgetId)
            LiquidToast.show(context, "Anulowano dodawanie widżetu", Toast.LENGTH_SHORT)
        }
    }

    return StartLaunchers(
        location, contacts, calendar, notifications, bluetooth,
        steps, exportBackup, importBackup, backupFolder, iconPhoto,
        wallpaper, widgetPhotos, bindWidget
    )
}
