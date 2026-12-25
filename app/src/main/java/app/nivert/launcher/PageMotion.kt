package app.nivert.launcher

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal object PageMotion {
    /** Sprężyna bez odbicia, strona dojeżdża przez ok. 0,3 s. */
    const val STIFFNESS = 220f

    /**
     * Tyle pikseli przed celem ruch się kończy. Domyślnie to 0,01 px: strona już stała, a przez kolejne pół sekundy
     * pierwsze stuknięcie tylko zatrzymywało niewidoczny ruch.
     */
    const val STOP_PX = 1f

    /** Najszybsze machnięcie, w dp na sekundę. Z pełną prędkością palca strona przeskakiwała w kilka klatek. */
    const val MAX_FLING = 2400f

    fun fling(velocity: Float, maxPx: Float): Float = velocity.coerceIn(-maxPx, maxPx)
}

/**
 * Stuknięcie w przycisk na stronie, która jeszcze dojeżdża. Pager zabiera wtedy dotyk, żeby zatrzymać ruch, i zwykłe
 * `clickable` nic nie dostaje. Ruch palca dalej przewija strony.
 */
internal fun Modifier.tapWhileSettling(onTap: () -> Unit): Modifier = composed {
    val latest by rememberUpdatedState(onTap)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Niezabrany dotyk obsłuży samo `clickable`.
            if (!down.isConsumed) return@awaitEachGesture
            while (true) {
                val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                if (!finger.pressed) return@awaitEachGesture latest()
            }
        }
    }
}

/** Dojazd strony po puszczeniu palca: ten sam próg zmiany strony co zawsze, tylko spokojniejszy koniec ruchu. */
@Composable
internal fun rememberCalmPageFling(state: PagerState): TargetedFlingBehavior {
    val snap = PagerDefaults.flingBehavior(
        state = state,
        snapPositionalThreshold = 0.28f,
        snapAnimationSpec = spring(dampingRatio = 1f, stiffness = PageMotion.STIFFNESS, visibilityThreshold = PageMotion.STOP_PX)
    )
    val maxPx = with(LocalDensity.current) { PageMotion.MAX_FLING.dp.toPx() }
    return remember(snap, maxPx) {
        object : TargetedFlingBehavior {
            override suspend fun ScrollScope.performFling(
                initialVelocity: Float,
                onRemainingDistanceUpdated: (Float) -> Unit
            ): Float = with(snap) { performFling(PageMotion.fling(initialVelocity, maxPx), onRemainingDistanceUpdated) }
        }
    }
}
