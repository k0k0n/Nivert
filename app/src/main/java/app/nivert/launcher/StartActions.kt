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
        val label = appsByPackage[pkg]?.label ?: str(R.string.locked_app)
        BiometricAuth.authenticate(
            context = context,
            title = label,
            subtitle = str(R.string.confirm_your_identity_to_open_the),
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
            subtitle = str(R.string.confirm_your_identity_to_use_the),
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
    val label = appsByPackage[pkg]?.label ?: str(R.string.app)
    val currentlyLocked = pkg in state.lockedPackages
    if (currentlyLocked) {
        BiometricAuth.authenticate(
            context = context,
            title = str(R.string.turn_off_lock, label),
            subtitle = str(R.string.confirm_your_identity_to_remove_biometrics),
            onSuccess = {
                launcherViewModel.toggleAppLock(pkg)
                LiquidToast.show(context, str(R.string.biometric_lock_removed, label), Toast.LENGTH_SHORT)
            }
        )
    } else {
        BiometricAuth.authenticate(
            context = context,
            title = str(R.string.lock, label),
            subtitle = str(R.string.confirm_your_identity_to_require_biometrics),
            onSuccess = {
                launcherViewModel.toggleAppLock(pkg)
                LiquidToast.show(context, str(R.string.biometric_lock_turned_on, label), Toast.LENGTH_SHORT)
            }
        )
    }
}

internal fun StartStage.handleToggleHideAndLock(pkg: String) {
    val label = appsByPackage[pkg]?.label ?: str(R.string.app)
    val isHidden = pkg in state.hiddenLockedPackages
    if (isHidden) {
        BiometricAuth.authenticate(
            context = context,
            title = str(R.string.unhide, label),
            subtitle = str(R.string.confirm_your_identity_to_take_it),
            onSuccess = {
                launcherViewModel.unhideApp(pkg)
                LiquidToast.show(context, str(R.string.app_unhidden_unlocked_in_the_library, label), Toast.LENGTH_SHORT)
            }
        )
    } else {
        BiometricAuth.authenticate(
            context = context,
            title = str(R.string.hide, label),
            subtitle = str(R.string.it_will_disappear_from_the_home),
            onSuccess = {
                launcherViewModel.hideAndLockApp(pkg, appsByPackage)
                expandedLibraryCategory = null
                LiquidToast.show(context, str(R.string.moved_to_the_locked_folder), Toast.LENGTH_SHORT)
            }
        )
    }
}

// Ukrycie bez blokady: bez biometrii, aplikację da się znaleźć w karcie „Ukryte” i w Search.
internal fun StartStage.handleToggleHideOnly(pkg: String) {
    val label = appsByPackage[pkg]?.label ?: str(R.string.app)
    if (pkg in state.hiddenAppPackages) {
        launcherViewModel.showApp(pkg)
        LiquidToast.show(context, str(R.string.is_back_in_the_library, label), Toast.LENGTH_SHORT)
    } else {
        launcherViewModel.hideApp(pkg, appsByPackage)
        LiquidToast.show(context, str(R.string.hidden_hidden_card_in_the_library, label), Toast.LENGTH_SHORT)
    }
    expandedLibraryCategory = null
}

/** Fałsz, gdy telefon nie ma takiego ekranu. Wtedy sam o tym mówi słowami [failure]. */
internal fun StartStage.openAppDetails(pkg: String, failure: Int = R.string.could_not_open_this_screen): Boolean {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", PinnedShortcuts.packageOf(pkg), null)
    )
    return openSystemActivity(context, intent, failure)
}

/** Skrótu nie da się odinstalować, można go tylko usunąć. */
internal fun removalLabel(pkg: String?): String =
    str(if (pkg != null && PinnedShortcuts.isKey(pkg)) R.string.remove_shortcut else R.string.uninstall_app)

internal fun StartStage.uninstallPackage(pkg: String) {
    if (PinnedShortcuts.isKey(pkg)) {
        val removed = PinnedShortcuts.remove(context, pkg)
        if (removed) launcherViewModel.reloadApps()
        LiquidToast.show(context, str(if (removed) R.string.shortcut_removed else R.string.shortcuts_need_default), Toast.LENGTH_SHORT)
        return
    }
    try {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        if (openAppDetails(pkg, failure = R.string.this_app_cant_be_uninstalled)) {
            LiquidToast.show(context, str(R.string.opened_app_info), Toast.LENGTH_SHORT)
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

internal fun StartStage.activateFocusProfile(profileId: String, byClock: Boolean = false) {
    val target = launcherViewModel.activateFocusProfile(profileId, byClock) ?: return
    scope.launch {
        if (pagerState.currentPage != 1) {
            pagerState.animateScrollToPage(1)
        }
    }
    if (!byClock) {
        LiquidToast.show(context, str(R.string.home_screen_mode_2, target.title), Toast.LENGTH_SHORT)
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
            detected.name != str(R.string.my_location) &&
            !detected.name.equals(curNow.settings.weatherCity, ignoreCase = true)
        if (cityChanged || dLat > 0.02 || dLon > 0.02) {
            val updatedSettings = curNow.settings.copy(
                weatherCity = if (detected.name != str(R.string.my_location)) detected.name else curNow.settings.weatherCity,
                weatherLat = detected.lat,
                weatherLon = detected.lon
            )
            updateState(curNow.copy(settings = updatedSettings))
            WeatherHub.refreshIfNeeded(updatedSettings, force = true)
            LocationCompassHub.refreshLocation(context, updatedSettings)
        }
    }
}
