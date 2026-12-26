package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Lista „Co nowego” zainstalowanej wersji. [isFresh] = sama się otworzyła zaraz po aktualizacji.
 * [onAskForNotifications] = nikt jeszcze nie zaproponował powiadomień o kolejnych wersjach.
 */
@Composable
fun WhatsNewOverlay(
    changelog: ReleaseChangelog,
    settings: LauncherSettings,
    isFresh: Boolean = false,
    onAskForNotifications: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    NewsFrame(str(if (isFresh) R.string.nivert_has_been_updated else R.string.whats_new_in_nivert), str(R.string.version_2, changelog.versionLabel.removePrefix("v")), settings, onDismiss) {
        ChangeList(changelog, Modifier.weight(1f, fill = false))
        Spacer(Modifier.height(16.dp))
        if (onAskForNotifications != null) {
            WideButton(str(R.string.turn_on_update_notifications), Modifier.fillMaxWidth(), onClick = onAskForNotifications)
            Spacer(Modifier.height(8.dp))
        }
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
    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(max = 580.dp).widgetGlass(settings).keepsTaps()) {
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
internal fun WideButton(label: String, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit) {
    val shape = CircleShape
    // Główny przycisk ma być widać od razu: na ciemnym szkle biały, na jasnym niebieski jak w Nivertype.
    val light = ActiveTheme.isLight
    val fill = if (!primary) LiquidColors.ink(alpha = if (strong) 0.26f else 0.13f) else if (light) Color(0xFF007AFF) else Color.White.copy(alpha = 0.92f)
    val ink = if (!primary) LiquidColors.ink(alpha = if (enabled) 1f else 0.45f) else if (light) Color.White else Color(0xFF111111)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(fill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp)
    ) {
        Text(
            text = label,
            color = ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ChangeList(changelog: ReleaseChangelog, modifier: Modifier = Modifier) {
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
