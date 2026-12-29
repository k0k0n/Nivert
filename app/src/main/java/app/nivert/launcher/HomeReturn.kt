package app.nivert.launcher

import android.animation.ValueAnimator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import kotlin.math.hypot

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
    val alpha: Float get() {
        // Po odblokowaniu każdy kafelek pojawia się sam, więc całość tylko łagodzi pierwszą klatkę.
        val at = if (rising) (progress * 4f).coerceAtMost(1f) else progress
        return at * at * (3f - 2f * at)
    }

    /** Zestaw, który teraz działa: wybrany w ustawieniach, o ile telefon ma do niego warunki. */
    var motion by mutableStateOf(HomeMotion.CALM)

    /** Strony ruszają się kafelkami albo wodą, więc nie maleją i nie gasną w całości. */
    val movesTiles: Boolean get() = motion == HomeMotion.DROP || motion != HomeMotion.CALM && motionAllowed()

    private var asleep by mutableStateOf(false)

    /** Pulpit wchodzi kafelek po kafelku, tak samo po odblokowaniu i po powrocie z aplikacji. */
    private val rising: Boolean get() = motion != HomeMotion.CALM && motionAllowed()

    private val duration: Float get() = when {
        !rising -> DURATION_MS
        else -> (if (motion == HomeMotion.DROP) DROP_MS else RISE_MS) * (if (asleep) 1f else AWAY_PACE)
    }

    /** Ile najdłużej czekać, aż nic nie zasłania pulpitu, i chwila na ostatnie klatki tego, co z niego schodzi. */
    private val coveredMs: Float get() = if (asleep) COVERED_MS else AWAY_COVERED_MS
    private val settleMs: Float get() = if (asleep) SETTLE_MS else 0f

    /** Jak daleko doszedł krąg po kropli. 1 to koniec. */
    val drop: Float get() =
        if (motion != HomeMotion.DROP || !rising || progress >= 1f) 1f else 1f - (1f - progress) * (1f - progress * 0.55f)

    /**
     * Jak bardzo widać kafelek o środku w ([x], [y]), w ułamkach ekranu, którego wysokość to [aspect] szerokości.
     * Kaskada idzie od dołu do góry, a kropla odsłania to, do czego doszedł krąg.
     */
    fun reveal(x: Float, y: Float, aspect: Float): Float {
        if (!rising || progress >= 1f) return 1f
        if (motion == HomeMotion.DROP) {
            val far = hypot(x - 0.5f, (y - DROP_Y) * aspect) / dropReach(1f, aspect)
            val left = 1f - ((drop - far * 0.86f) / 0.14f).coerceIn(0f, 1f)
            return 1f - left * left
        }
        val left = 1f - ((progress * RISE_MS - (1f - y.coerceIn(0f, 1f)) * RISE_SPREAD_MS) / (RISE_MS - RISE_SPREAD_MS)).coerceIn(0f, 1f)
        return 1f - left * left * left
    }

    /** Dock stoi zawsze w tym samym miejscu. */
    val dock: Float get() = reveal(0.5f, 0.92f, 2f)

    /** Czy pulpit naprawdę widać. Po odblokowaniu system przez chwilę zsuwa z niego jeszcze ekran blokady. */
    var uncovered: () -> Boolean = { true }
    private var waited = 0f

    /**
     * [asleep]: wyszliśmy, bo zgasł ekran, a nie do innej aplikacji. Pamiętane aż do wejścia, bo pod ekranem blokady
     * aktywność potrafi na moment ruszyć i znów stanąć.
     */
    fun onLeave(asleep: Boolean = false) {
        this.asleep = asleep || (this.asleep && isPending)
        progress = 0f
        waited = 0f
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
                val step = (now - last) / 1_000_000f
                last = now
                // Inaczej ruch skończyłby się pod ekranem blokady. Limit, żeby pulpit nigdy nie został pusty.
                if (rising && waited < coveredMs + settleMs) {
                    if (waited < coveredMs && uncovered()) waited = coveredMs
                    waited += step.coerceIn(0f, MAX_STEP_MS)
                    if (waited < coveredMs + settleMs) continue
                }
                progress = advance(progress, step, duration)
            }
        } finally {
            // Przerwane wejście nie może zostawić przygaszonego pulpitu.
            progress = 1f
        }
    }

    companion object {
        const val DURATION_MS = 320f
        const val MAX_STEP_MS = 24f
        /** Najdłuższe czekanie, aż zniknie ekran blokady, i chwila na jego ostatnie klatki. */
        const val COVERED_MS = 1_200f
        const val SETTLE_MS = 100f
        /** Zwijana aplikacja odsłania pulpit od razu, więc czekamy krótko i ruch jest szybszy: wraca się tu wiele razy na godzinę. */
        const val AWAY_COVERED_MS = 180f
        const val AWAY_PACE = 0.66f
        const val RISE_MS = 700f
        const val RISE_SPREAD_MS = 320f
        const val DROP_MS = 950f

        /** Pierwsze klatki po powrocie bywają długie: ruch wtedy zwalnia, zamiast przeskoczyć. */
        fun advance(progress: Float, frameMs: Float, duration: Float = DURATION_MS): Float =
            (progress + frameMs.coerceIn(0f, MAX_STEP_MS) / duration).coerceAtMost(1f)
    }
}

/** Kto wyłączył animacje w Androidzie, dostaje spokojny pulpit. */
internal fun motionAllowed(): Boolean = ValueAnimator.areAnimatorsEnabled()
