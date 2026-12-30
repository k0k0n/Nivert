package app.nivert.launcher

import androidx.lifecycle.compose.LifecycleResumeEffect
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Ustawienia: aktualizacje, prywatność, kopia i pomoc.

@Composable
internal fun UpdatesPage(
    actions: SettingsDialogActions,
    otaState: OtaUiState,
    hasPostNotificationsAccess: Boolean
) {
    val context = LocalContext.current
    var autoCheck by remember { mutableStateOf(OtaHub.isAutoCheckEnabled(context)) }
    var autoDownload by remember { mutableStateOf(OtaHub.isAutoDownloadEnabled(context)) }
    var autoInstall by remember { mutableStateOf(OtaHub.isAutoInstallEnabled(context)) }

    UpdateCard(otaState)
    val waiting = otaState.availableRelease?.takeIf { otaState.hasUpdate }
    if (waiting != null && !waiting.changelog.isEmpty) {
        SettingsGroup(header = str(R.string.whats_new)) {
            SettingsCustomRow { ChangeSections(waiting.changelog) }
        }
    }

    SettingsGroup {
        SettingsToggleRow(
            label = str(R.string.check_in_the_background),
            checked = autoCheck,
            onCheckedChange = { enabled ->
                autoCheck = enabled
                OtaHub.setAutoCheckEnabled(context, enabled)
            }
        )
        SettingsToggleRow(
            label = str(R.string.download_over_wifi),
            subtitle = str(R.string.only_on_unmetered_networks),
            checked = autoDownload,
            onCheckedChange = { enabled ->
                autoDownload = enabled
                OtaHub.setAutoDownloadEnabled(context, enabled)
            }
        )
        SettingsToggleRow(
            label = str(R.string.install_when_screen_is_off),
            subtitle = str(R.string.without_asking_while_phone_rests),
            checked = autoInstall,
            onCheckedChange = { enabled ->
                autoInstall = enabled
                OtaHub.setAutoInstallEnabled(context, enabled)
            }
        )
    }

    // Zgody widać tylko wtedy, gdy ich brakuje.
    var mayInstall by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    LifecycleResumeEffect(Unit) {
        mayInstall = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    if (!hasPostNotificationsAccess || !mayInstall) {
        SettingsGroup {
            if (!hasPostNotificationsAccess) {
                SettingsActionRow(
                    label = str(R.string.turn_on_update_notifications),
                    onClick = actions.onRequestPostNotifications
                )
            }
            if (!mayInstall) {
                SettingsActionRow(
                    label = str(R.string.allow_installing_updates),
                    onClick = {
                        openSystemActivity(
                            context,
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    }
                )
            }
        }
    }

    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(
            label = str(R.string.whats_new),
            icon = LiquidIconKind.SPARKLES,
            iconColor = SettingsTokens.Purple,
            onClick = actions.onOpenWhatsNew
        )
        SettingsNavRow(
            label = str(R.string.report_a_bug),
            icon = LiquidIconKind.MESSAGE,
            iconColor = SettingsTokens.Orange,
            onClick = { SystemActions.openPage(context, OtaHub.PROJECT_PAGE + "/issues/new/choose") }
        )
        SettingsNavRow(
            label = str(R.string.source_code_and_licence),
            icon = LiquidIconKind.GLOBE,
            iconColor = SettingsTokens.Blue,
            onClick = { SystemActions.openPage(context, OtaHub.PROJECT_PAGE) }
        )
    }
}

@Composable
internal fun PrivacyPage(dialogState: SettingsDialogState) {
    SettingsGroup(
        footer = str(R.string.hold_an_app_icon_and_choose)
    ) {
        SettingsValueRow(label = str(R.string.require_biometrics), value = dialogState.lockedAppsCount.toString())
        SettingsValueRow(label = str(R.string.hidden), value = dialogState.hiddenAppsCount.toString())
        SettingsValueRow(label = str(R.string.locked), value = dialogState.hiddenLockedAppsCount.toString())
    }
}

@Composable
internal fun BackupPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val confirm = LocalSettingsConfirm.current
    SettingsGroup(
        header = str(R.string.full_backup_nivertbackup),
        footer = str(R.string.packs_your_layout_dock_folders_profiles),
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsActionRow(
            label = str(R.string.export_backup),
            icon = LiquidIconKind.UPLOAD,
            iconColor = SettingsTokens.Green,
            onClick = actions.onExportBackup
        )
        SettingsActionRow(
            label = str(R.string.import_backup),
            icon = LiquidIconKind.DOWNLOAD,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onImportBackup
        )
    }

    if (dialogState.hasPreMigrationBackup) {
        SettingsGroup(header = str(R.string.save_from_before_the_update)) {
            SettingsActionRow(
                label = str(R.string.restore_the_save_from_before_the),
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.restore_the_layout_from_before_the),
                            message = str(R.string.it_will_replace_the_current_layout),
                            confirmLabel = str(R.string.restore),
                            onConfirm = actions.onRestorePreMigrationBackup
                        )
                    )
                }
            )
            SettingsActionRow(
                label = str(R.string.delete_old_copy),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.delete_the_save_from_before_the),
                            confirmLabel = str(R.string.delete_copy),
                            onConfirm = actions.onDiscardPreMigrationBackup
                        )
                    )
                }
            )
        }
    }

    val status = dialogState.autoBackupStatus
    val lastLabel = remember(status.lastBackupEpochMs) {
        if (status.lastBackupEpochMs <= 0L) {
            str(R.string.not_done_yet)
        } else {
            Instant.ofEpochMilli(status.lastBackupEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
                .format(DateTimeFormatter.ofPattern(AppText.datePattern("dd.MM.yyyy") + " " + AppText.timePattern(), AppText.locale))
        }
    }
    SettingsGroup(
        header = str(R.string.automatic_backup),
        footer = str(R.string.saves_a_nivertbackup_file_in_the, AutoBackupPolicy.MAX_KEPT_BACKUPS)
    ) {
        SettingsToggleRow(
            label = str(R.string.every_week),
            checked = status.enabled,
            onCheckedChange = actions.onToggleAutoBackup
        )
        SettingsValueRow(label = "Folder", value = if (status.hasFolder) status.folderDisplayName else str(R.string.not_selected))
        SettingsValueRow(label = str(R.string.last_backup), value = lastLabel)
        if (status.lastError.isNotBlank()) {
            SettingsValueRow(label = str(R.string.last_error), value = status.lastError, valueColor = LiquidColors.adapt(Color(0xFFFFB74D), LiquidColors.LightWarning))
        }
        SettingsActionRow(
            label = if (status.hasFolder) str(R.string.change_folder) else str(R.string.choose_folder),
            onClick = actions.onPickAutoBackupFolder
        )
        if (status.hasFolder) {
            SettingsActionRow(
                label = if (dialogState.isRunningAutoBackup) str(R.string.saving_backup) else str(R.string.back_up_now),
                enabled = !dialogState.isRunningAutoBackup,
                onClick = actions.onRunAutoBackupNow
            )
        }
    }
}

@Composable
internal fun HelpPage(actions: SettingsDialogActions, onNavigate: (SettingsRoute) -> Unit) {
    val context = LocalContext.current
    val hasCrash = remember { !CrashLog.getLastCrash(context).isNullOrBlank() }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(label = str(R.string.guide), icon = LiquidIconKind.COMPASS, onClick = actions.onOpenGuide)
        SettingsNavRow(label = str(R.string.tour), icon = LiquidIconKind.PIN, onClick = actions.onOpenTour)
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsNavRow(label = str(R.string.default_launcher), icon = LiquidIconKind.HOME, onClick = actions.onOpenHomeSettings)
        SettingsPageRow(SettingsRoute.DIAGNOSTICS, onNavigate, if (hasCrash) str(R.string.n1_report) else null)
    }
}

@Composable
internal fun DiagnosticsPage() {
    val context = LocalContext.current
    var crashText by remember { mutableStateOf(CrashLog.getLastCrash(context)) }
    val text = crashText
    if (text.isNullOrBlank()) {
        SettingsGroup(footer = str(R.string.if_the_launcher_crashes_a_report)) {
            SettingsValueRow(label = str(R.string.error_reports), value = str(R.string.none))
        }
        return
    }
    SettingsGroup(header = str(R.string.last_error_report)) {
        SettingsCustomRow {
            Text(
                text = text.take(480),
                color = LiquidColors.adapt(Color(0xFFFFD0D5), LiquidColors.DangerLight),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 10,
                overflow = TextOverflow.Ellipsis
            )
        }
        SettingsActionRow(
            label = str(R.string.copy_log),
            onClick = {
                CrashLog.copyToClipboard(context, text)
                LiquidToast.show(context, str(R.string.error_report_copied), Toast.LENGTH_SHORT)
            }
        )
        SettingsActionRow(
            label = str(R.string.clear),
            danger = true,
            onClick = {
                CrashLog.clear(context)
                crashText = null
            }
        )
    }
}
