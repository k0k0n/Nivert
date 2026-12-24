package app.nivert.launcher

import android.content.ComponentName
import android.content.Intent
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.Process
import android.os.RemoteException
import android.os.UserHandle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect

// Powrót z aplikacji na pulpit: gdzie ma wylądować zwijana aplikacja i jak wchodzi pulpit.

/** Ikony widoczne na pulpicie i w docku, do których system może zwinąć zamykaną aplikację. */
internal object AppReturnTargets {
    private class Target(val packages: List<String>, val bounds: () -> Rect?)

    private val targets = LinkedHashMap<Any, Target>()

    fun put(key: Any, packages: List<String>, bounds: () -> Rect?) {
        targets[key] = Target(packages, bounds)
    }

    fun remove(key: Any) {
        targets.remove(key)
    }

    /** Sama ikona ma pierwszeństwo przed folderem, w którym leży aplikacja. Ikony z innych stron odpadają. */
    fun find(packageName: String, screenWidth: Float, screenHeight: Float): Rect? =
        targets.values
            .filter { packageName in it.packages }
            .sortedBy { it.packages.size }
            .firstNotNullOfOrNull { target ->
                target.bounds()?.takeIf {
                    it.width > 1f && it.height > 1f &&
                        it.center.x in 0f..screenWidth && it.center.y in 0f..screenHeight
                }
            }

    /** Dokładna ikona w przytrzymanym polu (pole ma też podpis i odstępy). */
    fun iconIn(slot: Rect): Rect? =
        targets.values
            .mapNotNull { it.bounds() }
            .filter { it.width > 1f && it.height > 1f && slot.contains(it.center) }
            .minByOrNull { it.width * it.height }
}

/** Zgłasza ikonę do [AppReturnTargets]; zwrócony modyfikator trzeba założyć na samą ikonę, bez podpisu. */
@Composable
internal fun rememberAppReturnTarget(packages: List<String>): Modifier {
    val anchor = rememberLayoutAnchor()
    DisposableEffect(anchor, packages) {
        AppReturnTargets.put(anchor, packages) { anchor.bounds }
        onDispose { AppReturnTargets.remove(anchor) }
    }
    return anchor.modifier
}

/**
 * Systemowa umowa dla obcych launcherów (Android 11+): przy geście powrotu system pyta w intencji Home,
 * gdzie leży ikona zamykanej aplikacji. Bez odpowiedzi zwija ją do środka ekranu.
 */
internal object GestureNavContract {
    private const val EXTRA_CONTRACT = "gesture_nav_contract_v1"
    private const val EXTRA_ICON_POSITION = "gesture_nav_contract_icon_position"
    private const val EXTRA_CALLBACK = "android.intent.extra.REMOTE_CALLBACK"

    @Suppress("DEPRECATION")
    fun reply(intent: Intent, findIcon: (String) -> Rect?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val extras = intent.getBundleExtra(EXTRA_CONTRACT) ?: return
            intent.removeExtra(EXTRA_CONTRACT)
            val component = extras.getParcelable<ComponentName>(Intent.EXTRA_COMPONENT_NAME) ?: return
            val user = extras.getParcelable<UserHandle>(Intent.EXTRA_USER)
            val callback = extras.getParcelable<Message>(EXTRA_CALLBACK) ?: return
            val replyTo = callback.replyTo ?: return
            // Launcher nie pokazuje aplikacji z profilu służbowego, więc nie ma dla nich ikony.
            if (user != null && user != Process.myUserHandle()) return
            val icon = findIcon(component.packageName) ?: return
            val answer = Message.obtain()
            answer.copyFrom(callback)
            answer.data = Bundle().apply {
                putParcelable(EXTRA_ICON_POSITION, RectF(icon.left, icon.top, icon.right, icon.bottom))
            }
            replyTo.send(answer)
        } catch (_: RemoteException) {
            // System zdążył zakończyć animację.
        } catch (_: RuntimeException) {
            // Producent zmienił format umowy: zostaje domyślna animacja systemu.
        }
    }
}

/**
 * Wejście pulpitu po powrocie. Stan początkowy ustawia się już przy wychodzeniu, więc pierwsza narysowana
 * klatka jest częścią ruchu, a nie gotowym pulpitem, który dopiero potem gaśnie.
 */
class HomeEntrance {
    private var progress by mutableFloatStateOf(1f)

    /** Rośnie, gdy pulpit znów jest widoczny. */
    var round by mutableIntStateOf(0)
        private set

    /** Od wyjścia z launchera do końca wejścia. */
    val isPending: Boolean get() = progress < 1f

    /** Samo przenikanie, łagodne na obu końcach. Skala dokładała drugi ruch do zwijanej właśnie aplikacji. */
    val alpha: Float get() = progress * progress * (3f - 2f * progress)

    fun onLeave() {
        progress = 0f
    }

    fun onReturn() {
        round += 1
    }

    suspend fun play() {
        if (!isPending) return
        try {
            var last = withFrameNanos { it }
            while (progress < 1f) {
                val now = withFrameNanos { it }
                progress = advance(progress, (now - last) / 1_000_000f)
                last = now
            }
        } finally {
            // Przerwane wejście nie może zostawić przygaszonego pulpitu.
            progress = 1f
        }
    }

    companion object {
        const val DURATION_MS = 320f
        const val MAX_STEP_MS = 24f

        /** Pierwsze klatki po powrocie bywają długie: ruch wtedy zwalnia, zamiast przeskoczyć. */
        fun advance(progress: Float, frameMs: Float): Float =
            (progress + frameMs.coerceIn(0f, MAX_STEP_MS) / DURATION_MS).coerceAtMost(1f)
    }
}
