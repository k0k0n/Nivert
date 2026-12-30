package app.nivert.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tylko zdjęcia, bez filmów. */
internal val ONLY_PHOTOS = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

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
    val widgetPhotos: ActivityResultLauncher<PickVisualMediaRequest>,
    val photoFolder: ActivityResultLauncher<Uri?>,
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
                    LiquidToast.show(context, str(R.string.weather_set, city.name), Toast.LENGTH_SHORT)
                } else {
                    LiquidToast.show(context, str(R.string.could_not_read_your_location), Toast.LENGTH_SHORT)
                }
            }
        } else {
            LiquidToast.show(context, str(R.string.no_location_permission_enter_the_city), Toast.LENGTH_SHORT)
        }
    }

    val contacts = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsAccess = granted || ContactsRepository.hasPermission(context)
        if (hasContactsAccess) {
            LiquidToast.show(context, str(R.string.contacts_in_search_turned_on), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.no_permission_for_contacts), Toast.LENGTH_SHORT)
        }
    }

    val calendar = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCalendarAccess = granted || CalendarHub.hasPermission(context)
        if (hasCalendarAccess) {
            scope.launch { CalendarHub.refreshEvents(context) }
            LiquidToast.show(context, str(R.string.calendar_connected), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.no_permission_for_the_calendar), Toast.LENGTH_SHORT)
        }
    }

    val notifications = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostNotificationsAccess = OtaHub.canNotify(context)
        val notAsked = !granted && SystemClock.elapsedRealtime() - askedForNotificationsAt < NO_QUESTION_MS
        if (notAsked || granted && !hasPostNotificationsAccess) {
            SystemActions.openNotificationSettings(context)
        } else if (hasPostNotificationsAccess) {
            LiquidToast.show(context, str(R.string.update_notifications_turned_on), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.turn_on_nivert_notifications_in_android), Toast.LENGTH_LONG)
        }
    }

    val bluetooth = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || BluetoothBatteryHub.hasPermission(context)) {
            BluetoothBatteryHub.refresh(context)
            LiquidToast.show(context, str(R.string.bluetooth_device_battery_turned_on), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.no_permission_to_read_bluetooth_devices), Toast.LENGTH_SHORT)
        }
    }

    val steps = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || StepCounterHub.hasPermission(context)) {
            StepCounterHub.start(context)
            LiquidToast.show(context, str(R.string.step_counter_turned_on), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.no_permission_for_the_activity_sensor), Toast.LENGTH_SHORT)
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
                ok && pwd.isNotBlank() -> str(R.string.encrypted_aes_256_backup_saved_nivertbackup)
                ok -> str(R.string.full_backup_saved_nivertbackup)
                else -> str(R.string.could_not_save_the_backup)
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
                LiquidToast.show(context, str(R.string.could_not_read_the_backup_file), Toast.LENGTH_LONG)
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
                    LiquidToast.show(context, str(R.string.not_a_valid_nivert_backup_file), Toast.LENGTH_LONG)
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
                str(R.string.automatic_backup_every_7_days, updated.folderDisplayName)
            } else {
                str(R.string.backup_folder_selected, updated.folderDisplayName)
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
                LiquidToast.show(context, str(R.string.custom_icon_from_gallery_set), Toast.LENGTH_SHORT)
            } else {
                LiquidToast.show(context, str(R.string.could_not_load_the_selected_picture), Toast.LENGTH_SHORT)
            }
        }
    }

    val wallpaper = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@rememberLauncherForActivityResult
        val screen = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        // Szkło włącza się samo przy pierwszym zdjęciu i w przewodniku. Przy następnych zostaje tak, jak ustawiono.
        val inGlass = settings.wantsLens(powerSaving = false) && (Guide.step.value != null || !WallpaperCopy.saved(context))
        launcherViewModel.putWallpaperInGlass(uri, screen.width(), screen.height(), inGlass)
    }
    // Systemowy wybór zdjęć pokazuje też albumy z chmury, jeśli telefon ma ją podłączoną, a nie prosi o żadną zgodę.
    val widgetPhotos = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val savedNames = PhotoWidgetHub.savePhotosFromUris(context, uris)
            if (savedNames.isNotEmpty()) {
                val cur = state
                val merged = (cur.settings.photoWidgetFiles + savedNames).distinct()
                updateState(cur.copy(settings = cur.settings.copy(photoWidgetFiles = merged)))
                LiquidToast.show(
                    context,
                    strCount(R.plurals.photos_added, savedNames.size),
                    Toast.LENGTH_SHORT
                )
            } else {
                LiquidToast.show(context, str(R.string.could_not_load_the_photos), Toast.LENGTH_SHORT)
            }
        }
    }

    val photoFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val before = state.settings.photoWidgetFolder
        PhotoFolder.keepAccess(context, uri)
        if (before != null && before != uri.toString()) PhotoFolder.giveUpAccess(context, before)
        launcherViewModel.updateSettings { it.copy(photoWidgetFolder = uri.toString()) }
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
            LiquidToast.show(context, str(R.string.adding_the_widget_was_cancelled), Toast.LENGTH_SHORT)
        }
    }

    return StartLaunchers(
        location, contacts, calendar, notifications, bluetooth,
        steps, exportBackup, importBackup, backupFolder, iconPhoto,
        wallpaper, widgetPhotos, photoFolder, bindWidget
    )
}

/** Szybciej nikt nie odpowie na pytanie systemu. */
private const val NO_QUESTION_MS = 500L

/** Pyta o powiadomienia, a gdy zgoda jest, tylko są wyłączone, otwiera ich ustawienia. */
internal fun StartStage.askForNotifications() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !OtaHub.hasNotificationsPermission(context)) {
        askedForNotificationsAt = SystemClock.elapsedRealtime()
        launchers.notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        SystemActions.openNotificationSettings(context)
    }
}
