package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Karta minutnika: światło cofa się razem z czasem, a na końcu gaśnie. Stoper zapala ją od nowa co minutę.

internal object TimerLevel {
    /** Jaka część karty świeci. [leftMs] do końca odliczania, [elapsedMs] na stoperze. */
    fun of(state: TimerState, leftMs: Long, elapsedMs: Long): Float = when {
        state.isFinished -> 0f
        state.mode == TimerMode.STOPWATCH -> (elapsedMs % 60_000L) / 60_000f
        state.totalSeconds <= 0 -> 0f
        // Tyle światła, ile minut: przy godzinie świeci cała karta.
        state.mode == TimerMode.TIMER -> of(state.totalSeconds / 60f) * (leftMs / (state.totalSeconds * 1000f)).coerceIn(0f, 1f)
        else -> (leftMs / (state.totalSeconds * 1000f)).coerceIn(0f, 1f)
    }

    const val FULL_MIN = 60

    /** Do kwadransa sięga połowa karty, bo krótkie czasy ustawia się najczęściej i najdokładniej. */
    fun of(minutes: Float): Float = sqrt((minutes / FULL_MIN).coerceIn(0f, 1f))

    fun minutes(level: Float): Int = (level * level * FULL_MIN).roundToInt().coerceIn(1, FULL_MIN)
}

/** Kolor światła i napisu stanu: przerwa zielona, praca ciepła, zwykłe odliczanie w kolorze motywu. */
internal fun timerColor(timer: TimerState): Color = when {
    timer.isFinished -> LiquidColors.Danger
    timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> LiquidColors.Success
    timer.mode == TimerMode.POMODORO -> LiquidColors.adapt(Color(0xFFFF9B7A), LiquidColors.LightWarning)
    else -> ActiveTheme.tonal?.primary ?: LIGHT_BLUE
}

internal val LIGHT_BLUE = Color(0xFF35AEFF)

/** Stoper przechodzi całą kartę w minutę, więc przy rzadszych krokach krawędź by skakała. */
private const val WATCH_TICK_MS = 50L
private const val SAVING_TICK_MS = 1000L

@Composable
internal fun Modifier.timerInLight(corner: Dp, active: Boolean): Modifier {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    // Poziom pod palcem. Null, gdy nikt nie nastawia.
    var pour by remember { mutableStateOf<Float?>(null) }
    val timer by TimerHub.state.collectAsStateWithLifecycle()
    var level by remember { mutableFloatStateOf(TimerHub.level()) }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val saving = LocalLightLook.current
    // Przy odliczaniu stan zmienia się co sekundę, a poziom i tak czyta czas sam.
    val isWatch = timer.mode == TimerMode.STOPWATCH
    val still = if (timer.isRunning) null else timer
    LaunchedEffect(still, isWatch, active, saving, owner, seen, pour != null) {
        if (pour != null) return@LaunchedEffect
        if (!active) {
            level = TimerHub.level()
            return@LaunchedEffect
        }
        owner.whileSeen(seen) {
            while (true) {
                // Dodana minuta, reset albo nowa minuta stopera: światło dochodzi na miejsce, zamiast przeskoczyć.
                if (abs(TimerHub.level() - level) > 0.02f) glideTo(level, { TimerHub.level() }) { level = it }
                level = TimerHub.level()
                if (still != null) break
                delay(if (saving) SAVING_TICK_MS else if (isWatch) WATCH_TICK_MS else {
                    // Długie odliczanie przesuwa światło ledwo co: po godzinie zostaje z tego ułamek rysowania.
                    val state = TimerHub.state.value
                    val road = if (state.mode == TimerMode.TIMER) TimerLevel.of(state.totalSeconds / 60f) else 1f
                    LiveTicks.lightStep(state.totalSeconds * 1000f / road.coerceAtLeast(0.01f), SAVING_TICK_MS)
                })
            }
        }
    }
    val light = rememberCardLight(corner, alive = timer.isRunning || pour != null, active, track = timer.mode) { pour ?: level }
    val held by animateFloatAsState(if (pour != null) 1f else 0f, tween(180), label = "timerHeld")
    val color = timerColor(timer)
    val canSet = active && timer.mode == TimerMode.TIMER && !timer.isRunning && !timer.isFinished
    return this
        .cardLight(light, color) { if (canSet) lightKnob(light, color, held) }
        .lightDrag(
            light, canSet,
            start = { level },
            onMove = { at ->
                pour = at.coerceAtLeast(TimerLevel.of(1f))
                val minutes = TimerLevel.minutes(at)
                if (minutes * 60 != TimerHub.state.value.remainingSeconds) {
                    haptics.tick()
                    TimerHub.setMinutes(context, minutes)
                }
            },
            onEnd = {
                pour?.let { level = it }
                pour = null
            }
        )
}
