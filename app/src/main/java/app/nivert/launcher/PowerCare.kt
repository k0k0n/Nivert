package app.nivert.launcher

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// Launcher żyje w pamięci cały czas, także pod innymi aplikacjami. LaunchedEffect zatrzymuje w tle tylko
// klatki, a nie delay(), więc każda powtarzana praca musi sama pilnować, czy launcher jest na wierzchu.

/** [block] działa tylko z launcherem na wierzchu: po wyjściu jest przerywany, po powrocie rusza od nowa. */
internal suspend fun LifecycleOwner.whileOnTop(block: suspend CoroutineScope.() -> Unit) =
    repeatOnLifecycle(Lifecycle.State.RESUMED, block)

/** Czy choć kawałek strony z kartą widać i nic jej nie przykrywa. Zmienia się w ruchu, więc czytać poza składaniem. */
internal val LocalPageSeen = staticCompositionLocalOf<() -> Boolean> { { true } }

/** Jak [whileOnTop], ale tylko dopóki widać stronę. Światło i krople płyną więc także podczas przesuwania. */
internal suspend fun LifecycleOwner.whileSeen(seen: () -> Boolean, block: suspend CoroutineScope.() -> Unit) = whileOnTop {
    snapshotFlow(seen).collectLatest { if (it) coroutineScope(block) }
}

/** Tyle czeka praca, której nie widać, żeby po powrocie na pulpit nie zabierać czasu pierwszym klatkom. */
internal const val AFTER_RETURN_MS = 450L

internal object LiveTicks {
    /** Słupkom korektora wystarcza 15 klatek na sekundę zamiast pełnego odświeżania ekranu. */
    const val EQUALIZER_FRAME_MS = 66L

    /** Zawijane po wspólnej wielokrotności okresów, żeby nie tracić dokładności. */
    fun equalizerAt(uptimeMs: Long): Float = (uptimeMs % 5_712_000L).toFloat()

    /** Co ile ms przesuwać światło w karcie, które całą drogę przechodzi w [wholeMs]: częściej i tak nie widać różnicy. */
    fun lightStep(wholeMs: Float, longest: Long): Long = (wholeMs / LIGHT_STEPS).toLong().coerceIn(125L, longest)

    private const val LIGHT_STEPS = 1_400f

    /** Pełna minuta to też granica minut każdej strefy, więc wystarczy zegar UTC. */
    fun untilNextMinute(nowMs: Long): Long = 60_000L - nowMs.mod(60_000L)

    /** Ile czekać, aż licznik sekund pokaże następną wartość. */
    fun untilNextSecond(elapsedMs: Long): Long = 1000L - elapsedMs.coerceAtLeast(0L) % 1000L

    /** Wysokość słupka (0..1) w chwili [ms]: tam i z powrotem co [halfPeriodMs], z przesunięciem [shift]. */
    fun bar(ms: Float, halfPeriodMs: Float, shift: Float): Float =
        abs((ms / halfPeriodMs + shift) % 2f - 1f)
}

/**
 * Czas w ms dla korektora muzyki. Stoi, gdy launcher jest w tle, strony nie widać, bateria jest oszczędzana albo animacje są wyłączone.
 * Gdy nikt nie dotyka ekranu, chodzi dwa razy rzadziej. Wszystkie korektory biorą ten sam czas, więc ruszają się w jednej klatce.
 */
@Composable
internal fun rememberEqualizerClock(): State<Float> {
    val clock = remember { mutableFloatStateOf(LiveTicks.equalizerAt(SystemClock.uptimeMillis())) }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val resting = LocalScreenResting.current
    val saving = LocalLightLook.current
    LaunchedEffect(owner, seen, saving) {
        if (!saving) owner.whileSeen(seen) {
            while (ValueAnimator.areAnimatorsEnabled()) {
                val frame = LiveTicks.EQUALIZER_FRAME_MS * if (resting()) 2 else 1
                delay(frame - SystemClock.uptimeMillis() % frame)
                clock.floatValue = LiveTicks.equalizerAt(SystemClock.uptimeMillis())
            }
        }
    }
    return clock
}

/** Lżejszy wygląd przy oszczędzaniu baterii ([LauncherSettings.lightOnBatterySaver]): znikają ruchy, które są tylko ozdobą. */
internal val LocalLightLook = staticCompositionLocalOf { false }

/** Systemowe oszczędzanie baterii. */
@Composable
internal fun rememberPowerSaveMode(): State<Boolean> {
    val context = LocalContext.current.applicationContext
    val power = remember(context) { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    val saving = remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                saving.value = power?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return saving
}

/** Kiedy efekt 3D ma się poruszyć. Drżenie ręki nie wystarcza, inaczej ekran rysowałby się bez przerwy. */
internal object TiltRest {
    const val WAKE = 0.03f
    const val SETTLE = 0.004f

    /**
     * Czujnik co 33 ms, a wygładzanie co klatkę aż do 120 Hz: przy 60 zmianach na szybszym ekranie ruch szarpie.
     * Bateria na tym nie traci w spoczynku, bo pętla śpi, gdy telefon leży.
     */
    const val SENSOR_PERIOD_US = 33_000
    const val MIN_FRAME_SEC = 0.006f

    fun shouldWake(targetX: Float, targetY: Float, shownX: Float, shownY: Float): Boolean =
        abs(targetX - shownX) > WAKE || abs(targetY - shownY) > WAKE

    fun isSettled(targetX: Float, targetY: Float, shownX: Float, shownY: Float): Boolean =
        abs(targetX - shownX) < SETTLE && abs(targetY - shownY) < SETTLE
}

/**
 * Położenie elementu na ekranie, liczone dopiero wtedy, gdy ktoś o nie zapyta (np. menu po przytrzymaniu).
 * Zapisywanie go przy każdej zmianie pozycji kosztowałoby klatki podczas przewijania stron.
 */
@Stable
internal class LayoutAnchor {
    private var coordinates: LayoutCoordinates? = null
    val modifier: Modifier = Modifier.onPlaced { coordinates = it }
    val now: LayoutCoordinates? get() = coordinates?.takeIf { it.isAttached }
    fun toRoot(local: Offset): Offset? = coordinates?.takeIf { it.isAttached }?.localToRoot(local)
    /** Całe pole, także to, co wystaje poza ekran albo jest przycięte. */
    val place: Rect? get() = coordinates?.takeIf { it.isAttached }?.let {
        Rect(it.localToRoot(Offset.Zero), it.localToRoot(Offset(it.size.width.toFloat(), it.size.height.toFloat())))
    }
    val bounds: Rect? get() = coordinates?.takeIf { it.isAttached }?.boundsInRoot()
}

@Composable
internal fun rememberLayoutAnchor(): LayoutAnchor = remember { LayoutAnchor() }
