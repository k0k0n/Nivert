package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.abs

// Karta minutnika jak szklanka: czas ucieka razem z wodą, a na końcu jest pusta. Stoper napełnia ją co minutę.

internal object TimerLevel {
    /** Jak pełna jest szklanka. [leftMs] do końca odliczania, [elapsedMs] na stoperze. */
    fun of(state: TimerState, leftMs: Long, elapsedMs: Long): Float = when {
        state.isFinished -> 0f
        state.mode == TimerMode.STOPWATCH -> (elapsedMs % 60_000L) / 60_000f
        state.totalSeconds <= 0 -> 0f
        else -> (leftMs / (state.totalSeconds * 1000f)).coerceIn(0f, 1f)
    }
}

/** Kolor wody i napisu stanu: przerwa zielona, praca ciepła, zwykłe odliczanie w kolorze motywu. */
internal fun timerColor(timer: TimerState): Color = when {
    timer.isFinished -> LiquidColors.Danger
    timer.mode == TimerMode.POMODORO && timer.pomodoroIsBreak -> LiquidColors.Success
    timer.mode == TimerMode.POMODORO -> LiquidColors.adapt(Color(0xFFFF9B7A), LiquidColors.LightWarning)
    else -> ActiveTheme.tonal?.primary ?: WATER_BLUE
}

internal val WATER_BLUE = Color(0xFF35AEFF)

/** Spokojniej niż muzyka, bo minutnik bywa na ekranie długo. */
private const val TIMER_FLOW = 0.42f
private const val TICK_MS = 125L
private const val SAVING_TICK_MS = 1000L

@Composable
internal fun Modifier.timerInWater(corner: Dp, active: Boolean): Modifier {
    val timer by TimerHub.state.collectAsStateWithLifecycle()
    var level by remember { mutableFloatStateOf(TimerHub.level()) }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val saving by rememberPowerSaveMode()
    // Przy odliczaniu stan zmienia się co sekundę, a poziom i tak czyta czas sam.
    val still = if (timer.isRunning) null else timer
    LaunchedEffect(still, active, saving, owner, seen) {
        if (!active) {
            level = TimerHub.level()
            return@LaunchedEffect
        }
        owner.whileSeen(seen) {
            while (true) {
                // Dodana minuta, reset albo nowa minuta stopera: woda dochodzi do poziomu, zamiast przeskoczyć.
                if (abs(TimerHub.level() - level) > 0.02f) glideTo(level, { TimerHub.level() }) { level = it }
                level = TimerHub.level()
                if (still != null) break
                delay(if (saving) SAVING_TICK_MS else TICK_MS)
            }
        }
    }
    val water = rememberCardWater(corner, if (timer.isRunning) TIMER_FLOW else 0f, active, dry = true) { level }
    return cardWater(water, timerColor(timer))
}
