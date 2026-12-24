package app.nivert.launcher

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

@Composable
internal fun StartStage.SettingsWindow() {
    val hasNotificationAccess = rememberNotificationAccess()
    AnimatedVisibility(
        visible = showSettings,
        enter = sheetEnter,
        exit = sheetExit
    ) {
        SwipeDownToDismissContainer(
            isVisible = showSettings,
            onDismiss = { showSettings = false }
        ) {
        LauncherSettingsDialog(
            openAppearanceFirst = settingsOpenAppearance,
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
                isRunningAutoBackup = isRunningAutoBackup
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
                    LiquidToast.show(context, "Domknięto luki na pulpicie", Toast.LENGTH_SHORT)
                },
                onSortByUsage = {
                    val updated = TileGridEngine.sortByUsage(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, "Posortowano: najczęściej używane", Toast.LENGTH_SHORT)
                },
                onGroupByCategory = {
                    val updated = TileGridEngine.groupByCategory(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, "Zgrupowano aplikacje tematycznie", Toast.LENGTH_SHORT)
                },
                onSortAlphabetically = {
                    val updated = TileGridEngine.sortAlphabetically(state, appsByPackage)
                    updateState(updated)
                    scope.launch { pagerState.animateScrollToPage(1) }
                    LiquidToast.show(context, "Posortowano alfabetycznie A–Z", Toast.LENGTH_SHORT)
                },
                onSearchCity = { query ->
                    scope.launch {
                        val found = WeatherHub.searchCity(query)
                        if (found != null) {
                            val newSettings = state.settings.copy(
                                weatherCity = found.name,
                                weatherLat = found.lat,
                                weatherLon = found.lon
                            )
                            updateState(state.copy(settings = newSettings))
                            WeatherHub.refreshIfNeeded(newSettings, force = true)
                            LiquidToast.show(context, "Ustawiono: ${found.name}", Toast.LENGTH_SHORT)
                        } else {
                            LiquidToast.show(context, "Nie znaleziono miasta", Toast.LENGTH_SHORT)
                        }
                    }
                },
                onDetectGps = {
                    launchers.location.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                },
                onOpenHomeSettings = {
                    context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                },
                onOpenNotificationSettings = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onRequestContactsAccess = {
                    if (hasContactsAccess) {
                        LiquidToast.show(context, "Kontakty w wyszukiwarce są już włączone", Toast.LENGTH_SHORT)
                    } else {
                        launchers.contacts.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
                onRequestCalendarAccess = {
                    if (hasCalendarAccess) {
                        scope.launch { CalendarHub.refreshEvents(context) }
                        LiquidToast.show(context, "Odświeżono wydarzenia z Kalendarza", Toast.LENGTH_SHORT)
                    } else {
                        launchers.calendar.launch(Manifest.permission.READ_CALENDAR)
                    }
                },
                onRestoreHiddenApps = {
                    launcherViewModel.restoreAllHiddenApps(appsByPackage)
                    LiquidToast.show(context, "Przywrócono wszystkie skróty na pulpit", Toast.LENGTH_SHORT)
                },
                onRequestPostNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        launchers.notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        hasPostNotificationsAccess = true
                    }
                },
                onOpenWhatsNew = {
                    val curOta = OtaHub.state.value
                    val rel = curOta.availableRelease
                    if (rel != null && (curOta.status == OtaStatus.UPDATE_AVAILABLE || curOta.status == OtaStatus.READY_TO_INSTALL)) {
                        whatsNewChangelog = rel.changelog
                        whatsNewIsPendingUpdate = true
                    } else {
                        whatsNewChangelog = OtaHub.getInstalledChangelog(context)
                        whatsNewIsPendingUpdate = false
                    }
                },
                onExportBackup = {
                    showSettings = false
                    showExportBackupDialog = true
                },
                onImportBackup = {
                    launchers.importBackup.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onApplyPreset = { preset ->
                    launcherViewModel.applyAppearancePreset(preset)
                    LiquidToast.show(context, "Zastosowano preset: ${preset.name}", Toast.LENGTH_SHORT)
                },
                onSaveCustomPreset = { name ->
                    launcherViewModel.saveCustomPreset(name)
                    LiquidToast.show(context, "Zapisano preset: $name", Toast.LENGTH_SHORT)
                },
                onDeleteCustomPreset = { presetId ->
                    launcherViewModel.deleteCustomPreset(presetId)
                    LiquidToast.show(context, "Usunięto preset", Toast.LENGTH_SHORT)
                },
                onPickPhotoWidgetImages = {
                    launchers.widgetPhotos.launch("image/*")
                },
                onPickGlassWallpaper = { launchers.wallpaper.launch("image/*") },
                onClearPhotoWidgetAlbum = {
                    PhotoWidgetHub.deletePhotos(context, state.settings.photoWidgetFiles)
                    launcherViewModel.updateSettings { it.copy(photoWidgetFiles = emptyList()) }
                    LiquidToast.show(context, "Wyczyszczono album zdjęć", Toast.LENGTH_SHORT)
                },
                onSelectFocusProfile = { pid -> activateFocusProfile(pid) },
                onEditFocusProfile = { prof -> editingFocusProfileId = prof.id },
                onToggleAutoProfileSchedule = { enabled ->
                    launcherViewModel.setAutoProfileSchedule(enabled)
                    LiquidToast.show(
                        context,
                        if (enabled) "Harmonogram profili włączony" else "Harmonogram profili wyłączony",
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
                            "Nie udało się odczytać zapisu sprzed aktualizacji",
                            Toast.LENGTH_LONG
                        )
                    }
                },
                onDiscardPreMigrationBackup = {
                    launcherViewModel.discardPreMigrationBackup()
                    LiquidToast.show(context, "Usunięto starą kopię sprzed migracji", Toast.LENGTH_SHORT)
                },
                onToggleAutoBackup = { enabled ->
                    if (enabled && !autoBackupStatus.hasFolder) {
                        enableAutoBackupAfterFolderPick = true
                        launchers.backupFolder.launch(null)
                    } else {
                        launcherViewModel.setAutoBackupEnabled(enabled) { updated ->
                            LiquidToast.show(
                                context,
                                if (updated.enabled) "Automatyczna kopia co 7 dni: WŁ." else "Automatyczna kopia: WYŁ.",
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
                            is AutoBackupRunResult.Success -> "Zapisano kopię: ${result.fileName}"
                            is AutoBackupRunResult.Failure -> "Błąd kopii: ${result.reason}"
                        }
                        LiquidToast.show(context, msg, Toast.LENGTH_LONG)
                    }
                }
            )
        )
        }
    }
}
