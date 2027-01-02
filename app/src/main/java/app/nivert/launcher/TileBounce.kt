package app.nivert.launcher

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Jedna sprężyna. Wartość czytają tylko warstwy, a po uspokojeniu nic już nie działa. */
@Stable
internal class Springy(private val scope: CoroutineScope, start: Float = 0f) {
    var value by mutableFloatStateOf(start)
        private set
    private var speed = 0f
    private var job: Job? = null

    fun set(to: Float) {
        job?.cancel()
        value = to
        speed = 0f
    }

    /** [kick] dokłada prędkość do tej, którą sprężyna już ma. */
    fun to(target: Float, spec: AnimationSpec<Float>, kick: Float = 0f, after: Long = 0L, then: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            if (after > 0L) delay(after)
            animate(value, target, speed + kick, spec) { now, v ->
                value = now
                speed = v
            }
            speed = 0f
            then?.invoke()
        }
    }
}

internal object BounceRules {
    /** Fala biegnie od palca: im dalej stoi element, tym później podskoczy. */
    fun delayMs(distanceDp: Float): Long = (distanceDp * 0.34f).toLong().coerceIn(0L, 260L)

    /** Odepchnięcie sąsiadów przez odłożony element, w dp na sekundę. Dalej niż [RIPPLE_REACH] nic nie czuć. */
    fun push(from: Offset, to: Offset): Offset {
        val way = to - from
        val far = way.getDistance()
        if (far < 1f || far > RIPPLE_REACH) return Offset.Zero
        return way / far * (190f * (1f - far / RIPPLE_REACH))
    }

    const val RIPPLE_REACH = 260f
    const val ENTER = 2.9f
    const val LEAVE = -1.7f
    const val LAND = -2.6f

    /** Karta jest duża, więc to samo ugięcie wyglądałoby na niej jak galareta. */
    fun amount(isWidget: Boolean): Float = if (isWidget) 0.42f else 1f
}

/** Ruch jednego elementu pulpitu: dojazd na nowe pole, ugięcie, przechył pod palcem i plakietki edycji. */
@Stable
internal class TileBounce(scope: CoroutineScope, badges: Boolean) {
    private val left = Springy(scope)
    private var from by mutableStateOf(Offset.Zero)
    private val pushX = Springy(scope)
    private val pushY = Springy(scope)
    private val squash = Springy(scope)
    private val lean = Springy(scope)
    val badge = Springy(scope, if (badges) 1f else 0f)
    /** 1 = ikona zebrana pod palec razem z innymi. */
    val gathered = Springy(scope)

    private var cell: Pair<Int, Int>? = null
    private var carried = Offset.Zero
    private var wasParked = false
    /** O ile ikona była ostatnio narysowana obok swojego pola jako część stosiku. */
    var packed = Offset.Zero

    val shift: Offset get() = from * left.value + Offset(pushX.value, pushY.value)
    val stretchX: Float get() = 1f + squash.value * 1.3f
    val stretchY: Float get() = 1f - squash.value * 0.7f
    val tilt: Float get() = lean.value

    /** Element ma nowe pole albo puścił go palec. Rysuje się dalej tam, gdzie był, i stamtąd dojeżdża. */
    fun at(col: Int, row: Int, stepX: Float, stepY: Float, drag: Offset, isHeld: Boolean, moves: Boolean, parkedAt: Offset? = null) {
        val was = cell
        val now = col to row
        cell = now
        if (isHeld) {
            if (parkedAt == null) {
                if (from != Offset.Zero) rest()
            } else if (!wasParked && packed != Offset.Zero && moves) {
                // Palec puścił stosik: ikony spod spodu dojeżdżają razem z pierwszą.
                from = packed - parkedAt
                left.set(1f)
                left.to(0f, MOVE)
            }
            wasParked = parkedAt != null
            carried = drag
            return
        }
        wasParked = false
        // Miejsce w stosiku zna tylko warstwa, bo ikona jedzie tam bez składania od nowa.
        var jump = if (packed != Offset.Zero) packed else carried
        packed = Offset.Zero
        carried = Offset.Zero
        if (was != null && was != now) jump += Offset((was.first - col) * stepX, (was.second - row) * stepY)
        if (jump == Offset.Zero) return
        if (!moves) return rest()
        from = from * left.value + jump
        left.set(1f)
        left.to(0f, MOVE)
    }

    private fun rest() {
        left.set(0f)
        from = Offset.Zero
    }

    fun kick(speed: Float, after: Long = 0L) = squash.to(0f, JELLY, speed, after)

    fun push(speed: Offset, after: Long) {
        if (speed == Offset.Zero) return
        pushX.to(0f, PUSH, speed.x, after)
        pushY.to(0f, PUSH, speed.y, after)
    }

    /** Ikona przechyla się w stronę ruchu i wraca, gdy palec stanie. */
    fun leanTo(dx: Float) {
        val target = (dx * 1.1f).coerceIn(-MAX_LEAN, MAX_LEAN)
        lean.to(target, tween(70)) { lean.to(0f, LEAN) }
    }

    fun straighten() = lean.to(0f, LEAN)

    companion object {
        const val MAX_LEAN = 9f
        val MOVE = spring<Float>(dampingRatio = 0.62f, stiffness = 260f)
        private val PUSH = spring<Float>(dampingRatio = 0.5f, stiffness = 240f)
        private val JELLY = spring(dampingRatio = 0.38f, stiffness = 380f, visibilityThreshold = 0.001f)
        private val LEAN = spring(dampingRatio = 0.45f, stiffness = 260f, visibilityThreshold = 0.05f)
        val BADGE = spring(dampingRatio = 0.5f, stiffness = 420f, visibilityThreshold = 0.005f)
        val GATHER = spring(dampingRatio = 0.68f, stiffness = 300f, visibilityThreshold = 0.002f)
    }
}

@Composable
internal fun rememberTileBounce(badges: Boolean): TileBounce {
    val scope = rememberCoroutineScope()
    return remember { TileBounce(scope, badges) }
}

/** Miejsce na ekranie, od którego rozchodzi się fala. [lifted] to element, który ją wywołał. */
internal data class TileRipple(val at: Offset, val lifted: String?, val speed: Float, val pushes: Boolean)

/**
 * Pasek edycji ściska siatkę. Układ zmienia się raz, a różnicę widać jako ruch samych warstw,
 * bo mierzenie całego pulpitu w każdej klatce zacinałoby wejście w edycję.
 */
@Stable
internal class GridSqueeze(scope: CoroutineScope) {
    private val left = Springy(scope)
    private var oldTop = 0f
    private var oldStep = 0f
    private var top = 0f
    private var step = 0f
    private var edited: Boolean? = null

    /** Wołane przy układaniu siatki, zanim jej elementy odczytają swój ruch. */
    fun placed(top: Float, step: Float, isEdited: Boolean, moves: Boolean) {
        if (edited != null && edited != isEdited && moves && this.step > 0f) {
            oldTop = this.top
            oldStep = this.step
            left.set(1f)
            left.to(0f, TileBounce.MOVE)
        }
        this.top = top
        this.step = step
        edited = isEdited
    }

    /** O ile pikseli środek elementu jest jeszcze od swojego miejsca. */
    fun shift(row: Int, rows: Int): Float {
        val p = left.value
        if (p == 0f) return 0f
        return p * (oldTop - top + (row + rows / 2f) * (oldStep - step))
    }

    fun tall(): Float {
        val p = left.value
        return if (p == 0f || step <= 0f) 1f else 1f + p * (oldStep / step - 1f)
    }
}
