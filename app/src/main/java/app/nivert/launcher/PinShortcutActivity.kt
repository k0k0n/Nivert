package app.nivert.launcher

import android.content.pm.LauncherApps
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** System otwiera to okno, gdy inna aplikacja prosi o skrót na pulpicie. Bez niego przeglądarka mówi, że launcher tego nie umie. */
class PinShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Inna aplikacja nie może podłożyć swojego okna pod palec na przycisku.
        window.decorView.filterTouchesWhenObscured = true
        val request = try {
            getSystemService(LauncherApps::class.java)?.getPinItemRequest(intent)
        } catch (e: Exception) {
            Log.w("Nivert/Skroty", "Nieczytelna prośba o skrót", e)
            null
        }
        val info = request?.takeIf { it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT && it.isValid }?.shortcutInfo
        if (request == null || info == null) return finish()

        val label = PinnedShortcuts.label(info)
        val owner = try {
            packageManager.getApplicationInfo(info.`package`, 0).loadLabel(packageManager).toString()
        } catch (_: Exception) {
            info.`package`
        }
        val drawable = PinnedShortcuts.icon(this, info) ?: packageManager.defaultActivityIcon
        val icon = IconRendering.color(drawable, ICON_PX).asImageBitmap()
        setContent {
            PinShortcutCard(label, owner, icon, onCancel = ::finish) {
                val done = try {
                    request.isValid && request.accept()
                } catch (e: IllegalStateException) {
                    Log.w("Nivert/Skroty", "Prośba o skrót wygasła", e)
                    false
                }
                if (done) PinnedShortcuts.putOnHome(applicationContext, PinnedShortcuts.key(info.`package`, info.id))
                LiquidToast.show(this, if (done) str(R.string.shortcut_added, label) else str(R.string.shortcut_not_added), Toast.LENGTH_SHORT)
                finish()
            }
        }
    }

    private companion object {
        const val ICON_PX = 192
    }
}

/** Okno leży na cudzej aplikacji, więc ma spokojne kolory telefonu, a nie szkło z tapetą. */
@Composable
internal fun PinShortcutCard(label: String, owner: String, icon: ImageBitmap, onCancel: () -> Unit, onAdd: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ink = if (dark) Color.White else Color(0xFF17151F)
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = onCancel).navigationBarsPadding().padding(12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(if (dark) Color(0xFF1C1C21) else Color(0xFFF6F5FA))
                .clickable(interactionSource = null, indication = null) {}
                .padding(24.dp)
        ) {
            Text(str(R.string.add_shortcut_question), color = ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Image(icon, contentDescription = null, modifier = Modifier.padding(top = 22.dp).size(72.dp).clip(RoundedCornerShape(20.dp)))
            Text(label, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
            Text(str(R.string.shortcut_from, owner), color = ink.copy(alpha = 0.68f), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 26.dp).fillMaxWidth()) {
                PinButton(str(R.string.cancel), ink, ink.copy(alpha = 0.10f), Modifier.weight(1f), onCancel)
                PinButton(str(R.string.add), if (dark) Color(0xFF17151F) else Color.White, if (dark) Color.White else Color(0xFF17151F), Modifier.weight(1f), onAdd)
            }
        }
    }
}

@Composable
private fun PinButton(text: String, ink: Color, fill: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(RoundedCornerShape(26.dp)).background(fill).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp)
    ) { Text(text, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}
