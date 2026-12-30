package app.nivert.launcher

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

@Composable
internal fun StartStage.SettingsWindow() {
    val hasNotificationAccess = rememberNotificationAccess()
    val isOnTop = overlays.isTopmost(StartOverlay.Settings::class)
    AnimatedVisibility(
        visible = showSettings,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showSettings,
            onDismiss = { showSettings = false },
            blurBehindDp = menuBlur(covered = showSettings && !isOnTop)
        ) {
        LauncherSettingsDialog(
            openAppearanceFirst = settingsOpenAppearance,
            openUpdates = settingsOpenUpdates,
            onUpdatesOpened = { settingsOpenUpdates = false },
            isOnTop = isOnTop,
            dialogState = SettingsDialogState(
                settings = state.settings,
                currentPageIndex = currentHomePageIndex(),
                pageCount = state.pageCount.coerceAtLeast(1),
                hasNotificationAccess = hasNotificationAccess,
                hasPostNotificationsAccess = hasPostNotificationsAccess,
                hasContactsAccess = hasContactsAccess,
                hasCalendarAccess = hasCalendarAccess,
                hiddenFromHomeCount = state.hiddenFromHomePackages.size,
                lockedAppsCount = state.lockedPackages.size,
                hiddenLockedAppsCount = state.hiddenLockedPackages.size,
                hiddenAppsCount = state.hiddenAppPackages.size,
                installedIconPacks = installedIconPacks,
                customPresets = state.customPresets,
                focusProfiles = state.focusProfiles,
                activeProfileId = state.activeProfileId,
                autoProfileScheduleEnabled = state.autoProfileScheduleEnabled,
                hasPreMigrationBackup = hasPreMigrationBackup,
                autoBackupStatus = autoBackupStatus,
                isRunningAutoBackup = isRunningAutoBackup,
                isSettingWallpaper = launcherViewModel.isSettingWallpaper.value
            ),
            actions = SettingsDialogActions(
                onDismiss = { showSettings = false },
                onUpdateSettings = { newSettings ->
                    val cur = state
                    val updated = if (newSettings.gridCols != cur.settings.gridCols) {
                        TileGridEngine.reflowForGridCols(cur, newSettings.gridCols).copy(settings = newSettings)
                    } else {
                        cur.copy(settings = newSettings)
                    }
                    updateState(updated)
                },
                onKeepOnlyFirstPage = { keepOnlyFirstPageAndSync() },
                onClearCurrentPage = { clearPageAndSync(currentHomePageIndex()) },
                onDeleteCurrentPage = { deletePageAndSync(currentHomePageIndex()) },
                onCompactLayout = {
                    val updated = TileGridEngine.compactLayout(state)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, str(R.string.gaps_on_the_home_screen_closed), Toast.LENGTH_SHORT)
                },
                onSortByUsage = {
                    val updated = TileGridEngine.sortByUsage(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, str(R.string.sorted_most_used_first), Toast.LENGTH_SHORT)
                },
                onGroupByCategory = {
                    val updated = TileGridEngine.groupByCategory(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, str(R.string.apps_grouped_by_topic), Toast.LENGTH_SHORT)
                },
                onSortAlphabetically = {
                    val updated = TileGridEngine.sortAlphabetically(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, str(R.string.sorted_alphabetically_a_z), Toast.LENGTH_SHORT)
                },
                onSearchCity = { query -> setWeatherCity(query) },
                onDetectGps = {
                    launchers.location.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                },
                onOpenGuide = {
                    showSettings = false
                    Guide.start(context)
                },
                onOpenTour = { startTour() },
                onOpenHomeSettings = {
                    openSystemActivity(context, Intent(Settings.ACTION_HOME_SETTINGS))
                },
                onOpenNotificationSettings = {
                    openSystemActivity(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onRequestContactsAccess = {
                    if (hasContactsAccess) {
                        LiquidToast.show(context, str(R.string.contacts_in_search_are_already_on), Toast.LENGTH_SHORT)
                    } else {
                        launchers.contacts.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
                onRequestCalendarAccess = {
                    if (hasCalendarAccess) {
                        scope.launch { CalendarHub.refreshEvents(context) }
                        LiquidToast.show(context, str(R.string.calendar_events_refreshed), Toast.LENGTH_SHORT)
                    } else {
                        launchers.calendar.launch(Manifest.permission.READ_CALENDAR)
                    }
                },
                onRestoreHiddenApps = {
                    launcherViewModel.restoreAllHiddenApps(appsByPackage)
                    LiquidToast.show(context, str(R.string.all_shortcuts_restored_to_the_home), Toast.LENGTH_SHORT)
                },
                onRequestPostNotifications = { askForNotifications() },
                onOpenWhatsNew = { whatsNewChangelog = OtaHub.getInstalledChangelog(context) },
                onExportBackup = {
                    showSettings = false
                    showExportBackupDialog = true
                },
                onImportBackup = {
                    launchers.importBackup.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onApplyPreset = { preset ->
                    launcherViewModel.applyAppearancePreset(preset)
                    LiquidToast.show(context, str(R.string.preset_applied, preset.title), Toast.LENGTH_SHORT)
                },
                onSaveCustomPreset = { name ->
                    launcherViewModel.saveCustomPreset(name)
                    LiquidToast.show(context, str(R.string.preset_saved, name), Toast.LENGTH_SHORT)
                },
                onDeleteCustomPreset = { presetId ->
                    launcherViewModel.deleteCustomPreset(presetId)
                    LiquidToast.show(context, str(R.string.preset_removed), Toast.LENGTH_SHORT)
                },
                onPickPhotoWidgetImages = {
                    launchers.widgetPhotos.launch(ONLY_PHOTOS)
                },
                onPickWallpaper = { launchers.wallpaper.launch("image/*") },
                onWallpaperOnLock = { launcherViewModel.putWallpaperOnLock(it) },
                onPickPhotoFolder = { launchers.photoFolder.launch(PhotoFolder.CAMERA) },
                onUseAlbum = {
                    state.settings.photoWidgetFolder?.let { tree ->
                        launcherViewModel.updateSettings { it.copy(photoWidgetFolder = null) }
                        PhotoFolder.giveUpAccess(context, tree)
                    }
                },
                onRemovePhoto = { name ->
                    launcherViewModel.updateSettings { it.copy(photoWidgetFiles = it.photoWidgetFiles - name) }
                    PhotoWidgetHub.deletePhotos(context, listOf(name))
                },
                onClearPhotoWidgetAlbum = {
                    PhotoWidgetHub.deletePhotos(context, state.settings.photoWidgetFiles)
                    launcherViewModel.updateSettings { it.copy(photoWidgetFiles = emptyList()) }
                    LiquidToast.show(context, str(R.string.photo_album_cleared), Toast.LENGTH_SHORT)
                },
                onSelectFocusProfile = { pid -> activateFocusProfile(pid) },
                onEditFocusProfile = { prof -> editingFocusProfileId = prof.id },
                onToggleAutoProfileSchedule = { enabled ->
                    launcherViewModel.setAutoProfileSchedule(enabled)
                    LiquidToast.show(
                        context,
                        if (enabled) str(R.string.profile_schedule_on) else str(R.string.profile_schedule_off),
                        Toast.LENGTH_SHORT
                    )
                },
                onRestorePreMigrationBackup = {
                    val restored = launcherViewModel.consumePreMigrationBackupState()
                    if (restored != null) {
                        applyRestoredBackup(restored, assetsCount = 0)
                    } else {
                        LiquidToast.show(
                            context,
                            str(R.string.could_not_read_the_save_from),
                            Toast.LENGTH_LONG
                        )
                    }
                },
                onDiscardPreMigrationBackup = {
                    launcherViewModel.discardPreMigrationBackup()
                    LiquidToast.show(context, str(R.string.old_copy_from_before_the_migration), Toast.LENGTH_SHORT)
                },
                onToggleAutoBackup = { enabled ->
                    if (enabled && !autoBackupStatus.hasFolder) {
                        enableAutoBackupAfterFolderPick = true
                        launchers.backupFolder.launch(null)
                    } else {
                        launcherViewModel.setAutoBackupEnabled(enabled) { updated ->
                            LiquidToast.show(
                                context,
                                if (updated.enabled) str(R.string.automatic_backup_every_7_days_on) else str(R.string.automatic_backup_off),
                                Toast.LENGTH_SHORT
                            )
                        }
                    }
                },
                onPickAutoBackupFolder = {
                    enableAutoBackupAfterFolderPick = false
                    launchers.backupFolder.launch(null)
                },
                onRunAutoBackupNow = {
                    launcherViewModel.runAutoBackupNow { result ->
                        val msg = when (result) {
                            is AutoBackupRunResult.Success -> str(R.string.backup_saved, result.fileName)
                            is AutoBackupRunResult.Failure -> str(R.string.backup_error, result.reason)
                        }
                        LiquidToast.show(context, msg, Toast.LENGTH_LONG)
                    }
                }
            )
        )
        }
    }
}

/** Miasto wpisane z ręki: w Ustawieniach i w przewodniku. */
internal fun StartStage.setWeatherCity(query: String) {
    scope.launch {
        val found = WeatherHub.searchCity(query)
        if (found != null) {
            val newSettings = state.settings.copy(weatherCity = found.name, weatherLat = found.lat, weatherLon = found.lon)
            updateState(state.copy(settings = newSettings))
            WeatherHub.refreshIfNeeded(newSettings, force = true)
            LiquidToast.show(context, str(R.string.set_2, found.name), Toast.LENGTH_SHORT)
        } else {
            LiquidToast.show(context, str(R.string.city_not_found), Toast.LENGTH_SHORT)
        }
    }
}
