package app.nivert.launcher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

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
        onDismiss = onDismiss
    ) {
        // Stała wysokość środka: okno nie skacze, gdy listę zmian zastępuje pierścień.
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

@Composable
private fun UpdateProgress(ota: OtaUiState) {
    val downloading = ota.status == OtaStatus.DOWNLOADING
    val shown by animateFloatAsState(ota.downloadProgress, tween(250, easing = LinearEasing), label = "updateRing")
    val accent = ActiveTheme.accentOr(Color(0xFF8FE3FF))
    val turn = if (downloading) null else rememberInfiniteTransition(label = "updateWait")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "updateTurn")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(168.dp)) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = turn?.value ?: 0f }) {
                val stroke = 12.dp.toPx()
                val at = Offset(stroke / 2f, stroke / 2f)
                val arc = Size(size.width - stroke, size.height - stroke)
                drawRingTrack(stroke, alpha = 0.16f, topLeft = at, arcSize = arc)
                val sweep = if (downloading) 360f * shown else 90f
                if (sweep > 0f) drawArc(accent, -90f, sweep, false, at, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            if (downloading) Text(
                text = "${(ota.downloadProgress * 100).toInt()}%",
                color = LiquidColors.Ink,
                fontSize = 36.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(18.dp))
        val total = ota.availableRelease?.assetSizeBytes ?: 0L
        Text(
            text = when {
                downloading && total > 0L -> str(R.string.downloaded_of, megabytes((total * ota.downloadProgress).toLong()), megabytes(total))
                downloading -> str(R.string.downloading_3)
                ota.status == OtaStatus.INSTALLING -> str(R.string.nivert_will_disappear_for_a_moment)
                else -> str(R.string.this_will_take_a_moment)
            },
            color = LiquidColors.ink(alpha = 0.85f),
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

/** Lista „Co nowego” zainstalowanej wersji. */
@Composable
fun WhatsNewOverlay(changelog: ReleaseChangelog, settings: LauncherSettings, onDismiss: () -> Unit) {
    NewsFrame(str(R.string.whats_new_in_nivert), str(R.string.version_2, changelog.versionLabel), settings, onDismiss) {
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
    content: @Composable ColumnScope.() -> Unit
) {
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
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, color = LiquidColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = subtitle,
                        color = ActiveTheme.accentOr(Color(0xFF8FE3FF)),
                        fontSize = 12.sp,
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

@Composable
internal fun WideButton(label: String, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(LiquidColors.ink(alpha = if (strong) 0.24f else 0.12f))
            .border(1.dp, LiquidColors.inkLine(alpha = if (strong) 0.65f else 0.35f), shape)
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
