package app.nivert.launcher

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Akcje ekranu głównego na aplikacjach: uruchamianie, blokady, ukrywanie, gesty i profile.

internal fun StartStage.executeGestureAction(action: GestureAction) {
    when (action) {
        GestureAction.SEARCH -> showSearch = true
        GestureAction.NOTIFICATIONS -> WidgetAppLauncher.expandNotificationShade(context)
        GestureAction.APP_LIBRARY -> scope.launch { pagerState.animateScrollToPage(homePageCount + 1) }
        GestureAction.TODAY_VIEW -> scope.launch { pagerState.animateScrollToPage(0) }
        GestureAction.SETTINGS -> showSettings = true
        GestureAction.NONE -> Unit
    }
}

private fun StartStage.recordSmartLaunch(pkg: String) {
    if (state.settings.smartSuggestionsEnabled) {
        scope.launch(Dispatchers.Default) { SmartSuggestionsHub.recordLaunch(context.applicationContext, pkg) }
    }
}

private fun StartStage.launchPackageDirectly(pkg: String) {
    onLaunchApp(pkg)
    ScreenTimeHub.recordLaunchToday(context, pkg)
    launcherViewModel.recordAppLaunch(pkg)
    recordSmartLaunch(pkg)
}

internal fun StartStage.launchTrackedApp(pkg: String, bypassLock: Boolean = false) {
    val needsLock = !bypassLock && (pkg in state.lockedPackages || pkg in state.hiddenLockedPackages)
    if (needsLock) {
        val label = appsByPackage[pkg]?.label ?: "Zablokowana aplikacja"
        BiometricAuth.authenticate(
            context = context,
            title = label,
            subtitle = "Potwierdź tożsamość, aby otworzyć aplikację",
            onSuccess = { launchPackageDirectly(pkg) }
        )
    } else {
        launchPackageDirectly(pkg)
    }
}

internal fun StartStage.launchShortcutWithLock(pkg: String, shortcut: AppShortcutItem) {
    val needsLock = pkg in state.lockedPackages || pkg in state.hiddenLockedPackages
    if (needsLock) {
        val label = appsByPackage[pkg]?.label ?: shortcut.label
        BiometricAuth.authenticate(
            context = context,
            title = label,
            subtitle = "Potwierdź tożsamość, aby uruchomić skrót",
            onSuccess = {
                launcherViewModel.recordAppLaunch(pkg)
                recordSmartLaunch(pkg)
                AppRepository.launchShortcut(context, shortcut)
            }
        )
    } else {
        launcherViewModel.recordAppLaunch(pkg)
        recordSmartLaunch(pkg)
        AppRepository.launchShortcut(context, shortcut)
    }
}

internal fun StartStage.handleToggleAppLock(pkg: String) {
    val label = appsByPackage[pkg]?.label ?: "Aplikacja"
    val currentlyLocked = pkg in state.lockedPackages
    if (currentlyLocked) {
        BiometricAuth.authenticate(
            context = context,
            title = "Wyłącz blokadę: $label",
            subtitle = "Potwierdź tożsamość, aby zdjąć biometrię",
            onSuccess = {
                launcherViewModel.toggleAppLock(pkg)
                LiquidToast.show(context, "Zdjęto blokadę biometrii: $label", Toast.LENGTH_SHORT)
            }
        )
    } else {
        BiometricAuth.authenticate(
            context = context,
            title = "Zablokuj: $label",
            subtitle = "Potwierdź tożsamość, aby wymagać biometrii",
            onSuccess = {
                launcherViewModel.toggleAppLock(pkg)
                LiquidToast.show(context, "Włączono blokadę biometrii: $label", Toast.LENGTH_SHORT)
            }
        )
    }
}

internal fun StartStage.handleToggleHideAndLock(pkg: String) {
    val label = appsByPackage[pkg]?.label ?: "Aplikacja"
    val isHidden = pkg in state.hiddenLockedPackages
    if (isHidden) {
        BiometricAuth.authenticate(
            context = context,
            title = "Odkryj: $label",
            subtitle = "Potwierdź tożsamość, aby wyjąć z folderu Zablokowane",
            onSuccess = {
                launcherViewModel.unhideApp(pkg)
                LiquidToast.show(context, "Odkryto aplikację: $label (odblokowana w Bibliotece)", Toast.LENGTH_SHORT)
            }
        )
    } else {
        BiometricAuth.authenticate(
            context = context,
            title = "Ukryj: $label",
            subtitle = "Zniknie z pulpitu i wyszukiwarki — trafi do folderu Zablokowane",
            onSuccess = {
                launcherViewModel.hideAndLockApp(pkg, appsByPackage)
                expandedLibraryCategory = null
                LiquidToast.show(context, "Przeniesiono do folderu Zablokowane", Toast.LENGTH_SHORT)
            }
        )
    }
}

// Ukrycie bez blokady: bez biometrii, aplikację da się znaleźć w karcie „Ukryte” i w Search.
internal fun StartStage.handleToggleHideOnly(pkg: String) {
    val label = appsByPackage[pkg]?.label ?: "Aplikacja"
    if (pkg in state.hiddenAppPackages) {
        launcherViewModel.showApp(pkg)
        LiquidToast.show(context, "$label wróciła do Biblioteki", Toast.LENGTH_SHORT)
    } else {
        launcherViewModel.hideApp(pkg, appsByPackage)
        LiquidToast.show(context, "Ukryto: $label (karta „Ukryte” w Bibliotece)", Toast.LENGTH_SHORT)
    }
    expandedLibraryCategory = null
}

internal fun StartStage.openAppDetails(pkg: String) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", pkg, null)
    )
    context.startActivity(intent)
}

internal fun StartStage.uninstallPackage(pkg: String) {
    try {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            openAppDetails(pkg)
            LiquidToast.show(context, "Otwarto informacje o aplikacji", Toast.LENGTH_SHORT)
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można odinstalować tej aplikacji", Toast.LENGTH_SHORT)
        }
    }
}

internal fun StartStage.handleAppSwipeUp(pkg: String) {
    val target = state.appCustomizations[pkg]?.swipeUpPackage
    if (target.isNullOrBlank()) return
    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    if (target == SWIPE_UP_FIRST_SHORTCUT) {
        scope.launch {
            val shortcuts = AppRepository.loadAppShortcuts(context, pkg)
            val first = shortcuts.firstOrNull()
            if (first != null) {
                launchShortcutWithLock(pkg, first)
            } else {
                val foundItem = state.items.find { it.isApp && it.packageName == pkg }
                hapticTarget = if (foundItem != null) {
                    HapticMenuTarget.HomeTarget(foundItem.id)
                } else {
                    HapticMenuTarget.DockTarget(pkg)
                }
            }
        }
    } else {
        launchTrackedApp(target)
    }
}

internal fun StartStage.activateFocusProfile(profileId: String, showToast: Boolean = true) {
    val target = launcherViewModel.activateFocusProfile(profileId) ?: return
    scope.launch {
        if (pagerState.currentPage != 1) {
            pagerState.animateScrollToPage(1)
        }
    }
    if (showToast) {
        LiquidToast.show(context, "Tryb pulpitu: ${target.name}", Toast.LENGTH_SHORT)
    }
}

internal fun StartStage.handleSearchSystemCommand(cmd: SearchSystemCommand) {
    when (cmd) {
        SearchSystemCommand.FLASHLIGHT -> QuickControlsHub.toggleTorch(context)
        SearchSystemCommand.WIFI -> QuickControlsHub.openInternetPanel(context)
        SearchSystemCommand.BLUETOOTH -> QuickControlsHub.openBluetoothSettings(context)
        SearchSystemCommand.RINGER -> QuickControlsHub.cycleRingerMode(context)
        SearchSystemCommand.BACKUP -> showExportBackupDialog = true
        SearchSystemCommand.PROFILE_NORMAL -> activateFocusProfile(FOCUS_PROFILE_NORMAL_ID)
        SearchSystemCommand.PROFILE_WORK -> activateFocusProfile(FOCUS_PROFILE_WORK_ID)
        SearchSystemCommand.PROFILE_PRIVATE -> activateFocusProfile(FOCUS_PROFILE_PRIVATE_ID)
        SearchSystemCommand.PROFILE_NIGHT -> activateFocusProfile(FOCUS_PROFILE_NIGHT_ID)
        SearchSystemCommand.SETTINGS -> showSettings = true
    }
}

internal fun StartStage.maybeRefreshAutoGpsWeather(force: Boolean = false) {
    val cur = state
    if (!cur.settings.autoGpsWeather) return
    val hasLocPerm = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!hasLocPerm) return
    val now = System.currentTimeMillis()
    if (!force && now - lastAutoGpsCheckMs < 15L * 60L * 1000L) return
    lastAutoGpsCheckMs = now
    scope.launch {
        val detected = WeatherHub.detectDeviceLocation(context) ?: return@launch
        val curNow = state
        val dLat = kotlin.math.abs(detected.lat - curNow.settings.weatherLat)
        val dLon = kotlin.math.abs(detected.lon - curNow.settings.weatherLon)
        val cityChanged = detected.name.isNotBlank() &&
            detected.name != "Moja lokalizacja" &&
            !detected.name.equals(curNow.settings.weatherCity, ignoreCase = true)
        if (cityChanged || dLat > 0.02 || dLon > 0.02) {
            val updatedSettings = curNow.settings.copy(
                weatherCity = if (detected.name != "Moja lokalizacja") detected.name else curNow.settings.weatherCity,
                weatherLat = detected.lat,
                weatherLon = detected.lon
            )
            updateState(curNow.copy(settings = updatedSettings))
            WeatherHub.refreshIfNeeded(updatedSettings, force = true)
            LocationCompassHub.refreshLocation(context, updatedSettings)
        }
    }
}
