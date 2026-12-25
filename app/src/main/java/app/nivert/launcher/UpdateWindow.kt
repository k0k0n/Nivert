package app.nivert.launcher

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** „12,4 MB”. */
internal fun megabytes(bytes: Long): String = String.format(AppText.locale, "%.1f MB", bytes / 1_048_576.0)

/** Cała aktualizacja w jednym oknie: co się zmieniło, pobieranie i instalacja. */
@Composable
internal fun UpdateOverlay(
    ota: OtaUiState,
    settings: LauncherSettings,
    /** null = powiadomienia już działają albo propozycja była wcześniej. */
    onAskForNotifications: (() -> Unit)?,
    onRun: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPage: () -> Unit,
    onDismiss: () -> Unit
) {
    val release = ota.availableRelease
    val busy = ota.status == OtaStatus.DOWNLOADING || ota.status == OtaStatus.INSTALLING || ota.status == OtaStatus.CHECKING
    NewsFrame(
        title = when (ota.status) {
            OtaStatus.CHECKING, OtaStatus.IDLE -> str(R.string.looking_for_updates)
            OtaStatus.DOWNLOADING -> str(R.string.downloading_update)
            OtaStatus.INSTALLING -> str(R.string.installing_update)
            OtaStatus.UP_TO_DATE -> str(R.string.you_have_the_latest_version)
            OtaStatus.ERROR -> str(R.string.something_went_wrong)
            OtaStatus.UPDATE_AVAILABLE, OtaStatus.READY_TO_INSTALL -> str(R.string.update_available)
        },
        subtitle = when {
            ota.status == OtaStatus.UP_TO_DATE || release == null -> str(R.string.version_2, ota.currentVersionName)
            release.assetSizeBytes > 0L -> str(R.string.version_3, release.versionName, megabytes(release.assetSizeBytes))
            else -> str(R.string.version_2, release.versionName)
        },
        settings = settings,
        onDismiss = onDismiss,
        behind = {
            AnimatedVisibility(busy, Modifier.matchParentSize(), enter = fadeIn(tween(320)), exit = fadeOut(tween(240))) { UpdateWater(ota) }
        }
    ) {
        // Stała wysokość środka: okno nie skacze, gdy listę zmian zastępuje woda.
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(320.dp)) {
            when {
                busy -> UpdateProgress(ota)
                ota.status == OtaStatus.ERROR -> Text(
                    text = ota.message,
                    color = LiquidColors.ink(alpha = 0.85f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                release != null -> ChangeList(release.changelog, Modifier.fillMaxSize())
            }
        }
        if (ota.installNote.isNotEmpty() && ota.status == OtaStatus.READY_TO_INSTALL) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = ota.installNote,
                color = LiquidColors.ink(alpha = 0.85f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (onAskForNotifications != null) {
            Spacer(Modifier.height(12.dp))
            WideButton(str(R.string.turn_on_update_notifications), Modifier.fillMaxWidth(), onClick = onAskForNotifications)
        }
        Spacer(Modifier.height(if (onAskForNotifications != null) 10.dp else 16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (ota.status) {
                OtaStatus.UPDATE_AVAILABLE, OtaStatus.READY_TO_INSTALL -> {
                    WideButton("GitHub", Modifier.weight(1f), onClick = onOpenPage)
                    WideButton(
                        if (ota.status == OtaStatus.READY_TO_INSTALL) str(R.string.install_2) else str(R.string.download_and_install),
                        Modifier.weight(1.7f), strong = true, onClick = onRun
                    )
                }
                OtaStatus.DOWNLOADING -> {
                    WideButton(str(R.string.cancel), Modifier.weight(1f), onClick = onCancelDownload)
                    WideButton(str(R.string.download_in_background), Modifier.weight(1.7f), strong = true, onClick = onDismiss)
                }
                OtaStatus.ERROR -> {
                    WideButton(str(R.string.close), Modifier.weight(1f), onClick = onDismiss)
                    WideButton(str(R.string.try_again), Modifier.weight(1.7f), strong = true, onClick = onRun)
                }
                else -> WideButton(str(R.string.close), Modifier.weight(1f), onClick = onDismiss)
            }
        }
    }
}

/** Woda pod całym oknem podnosi się razem z pobieraniem, a przy instalacji szklanka jest pełna. */
@Composable
private fun UpdateWater(ota: OtaUiState) {
    val level by animateFloatAsState(
        when (ota.status) {
            OtaStatus.DOWNLOADING -> ota.downloadProgress
            OtaStatus.CHECKING, OtaStatus.IDLE -> CHECKING_LEVEL
            else -> 1f
        },
        tween(700, easing = LinearOutSlowInEasing), label = "updateWater"
    )
    val water = rememberCardWater(CARD_CORNER, UPDATE_FLOW, active = true) { level }
    Box(Modifier.fillMaxSize().cardWater(water, ActiveTheme.tonal?.primary ?: WATER_BLUE))
}

/** Tak spokojnie jak w minutniku. */
private const val UPDATE_FLOW = 0.42f
private const val CHECKING_LEVEL = 0.12f

@Composable
private fun UpdateProgress(ota: OtaUiState) {
    val downloading = ota.status == OtaStatus.DOWNLOADING
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (downloading) {
            Text(
                text = "${(ota.downloadProgress * 100).toInt()}%",
                color = LiquidColors.Ink,
                fontSize = 64.sp,
                fontWeight = FontWeight.Light
            )
            Spacer(Modifier.height(6.dp))
        }
        val total = ota.availableRelease?.assetSizeBytes ?: 0L
        Text(
            text = when {
                downloading && total > 0L -> str(R.string.downloaded_of, megabytes((total * ota.downloadProgress).toLong()), megabytes(total))
                downloading -> str(R.string.downloading_3)
                ota.status == OtaStatus.INSTALLING -> str(R.string.nivert_will_disappear_for_a_moment)
                else -> str(R.string.this_will_take_a_moment)
            },
            color = LiquidColors.ink(alpha = 0.92f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}

/** Lista „Co nowego” zainstalowanej wersji. [isFresh] = sama się otworzyła zaraz po aktualizacji. */
@Composable
fun WhatsNewOverlay(changelog: ReleaseChangelog, settings: LauncherSettings, isFresh: Boolean = false, onDismiss: () -> Unit) {
    NewsFrame(str(if (isFresh) R.string.nivert_has_been_updated else R.string.whats_new_in_nivert), str(R.string.version_2, changelog.versionLabel.removePrefix("v")), settings, onDismiss) {
        ChangeList(changelog, Modifier.weight(1f, fill = false))
        Spacer(Modifier.height(16.dp))
        WideButton(str(R.string.done), Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

@Composable
private fun NewsFrame(
    title: String,
    subtitle: String,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    behind: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(max = 580.dp).widgetGlass(settings).keepsTaps()) {
            behind()
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = title, color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = subtitle,
                            color = LiquidColors.ink(alpha = 0.72f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    CloseCircle(onDismiss, size = 32.dp, icon = 13.dp)
                }
                Spacer(modifier = Modifier.height(14.dp))
                content()
            }
        }
    }
}

@Composable
internal fun WideButton(label: String, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = CircleShape
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(LiquidColors.ink(alpha = if (strong) 0.26f else 0.13f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp)
    ) {
        Text(
            text = label,
            color = LiquidColors.ink(alpha = if (enabled) 1f else 0.45f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChangeList(changelog: ReleaseChangelog, modifier: Modifier = Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState())
    ) {
        ChangelogSectionCard(str(R.string.added), LiquidColors.SuccessLight, changelog.added)
        ChangelogSectionCard(str(R.string.updated), LiquidColors.Accent, changelog.updated)
        ChangelogSectionCard(str(R.string.fixed), LiquidColors.adapt(Color(0xFFFFC978), LiquidColors.LightWarning), changelog.fixed)
        if (changelog.isEmpty) {
            Text(text = str(R.string.this_version_has_no_change_notes), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun ChangelogSectionCard(
    title: String,
    accent: Color,
    items: List<String>
) {
    if (items.isEmpty()) return
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Text(
            text = title,
            color = accent,
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold
        )
        items.forEach { entry ->
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = entry,
                    color = LiquidColors.ink(alpha = 0.90f),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
