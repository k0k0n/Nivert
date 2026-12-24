package app.nivert.launcher

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

/** Krótki komunikat. W launcherze jest kartą motywu, a gdy na wierzchu jest co innego, pokazuje go Android. */
object LiquidToast {
    internal class Message(val text: String, val duration: Int) {
        val since: Long = System.nanoTime()
    }

    /** Komunikat na ekranie launchera. */
    internal var current by mutableStateOf<Message?>(null)
        private set

    @Volatile private var onScreen = false
    private var system: Toast? = null

    fun show(context: Context, message: String, duration: Int = Toast.LENGTH_SHORT) {
        if (onScreen) current = Message(message, duration) else showSystem(context, message, duration)
    }

    internal fun hide(message: Message) {
        if (current === message) current = null
    }

    internal fun launcherShown() {
        onScreen = true
    }

    /** Komunikat pokazany tuż przed przejściem do innego ekranu trzeba dokończyć tam. */
    internal fun launcherHidden(context: Context) {
        onScreen = false
        val message = current ?: return
        current = null
        if (System.nanoTime() - message.since < UNREAD_NS) showSystem(context, message.text, message.duration)
    }

    private fun showSystem(context: Context, message: String, duration: Int) {
        try {
            system?.cancel()
            system = Toast.makeText(context.applicationContext, message, duration).also { it.show() }
        } catch (e: Exception) {
            Log.w("Nivert/Glass", "Nieoczekiwany błąd operacji", e)
        }
    }

    private const val UNREAD_NS = 1_200_000_000L
}

/** Miejsce na komunikat nad dockiem albo nad klawiaturą. Nie łapie dotyku. */
@Composable
internal fun ToastHost(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LifecycleResumeEffect(context) {
        LiquidToast.launcherShown()
        onPauseOrDispose { LiquidToast.launcherHidden(context) }
    }
    val message = LiquidToast.current
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val time = if (message.duration == Toast.LENGTH_LONG) 3500L else 2200L
        delay(accessibility?.calculateRecommendedTimeoutMillis(time, containsText = true) ?: time)
        LiquidToast.hide(message)
    }
    // Nad przyciskiem „Szukaj”, a w Palecie nad wyższym dockiem.
    val aboveDock = if (LocalGlassPalette.current.tonal != null) 160.dp else 136.dp
    val last = remember { arrayOfNulls<LiquidToast.Message>(1) }
    if (message != null) last[0] = message

    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(260)),
        modifier = modifier
            .windowInsetsPadding(
                WindowInsets.navigationBars.add(WindowInsets(bottom = aboveDock))
                    .union(WindowInsets.ime.add(WindowInsets(bottom = 16.dp)))
            )
            .padding(horizontal = 24.dp)
    ) {
        Text(
            text = last[0]?.text.orEmpty(),
            color = LiquidColors.Ink,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .windowGlass(22.dp, settings, rememberWindowSurface(settings), register = false, dense = true)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 20.dp, vertical = 13.dp)
        )
    }
}
