package app.nivert.launcher

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal object PageMotion {
    /** Sprężyna bez odbicia, strona dojeżdża przez ok. 0,3 s. */
    const val STIFFNESS = 220f

    /** Najszybsze machnięcie, w dp na sekundę. Z pełną prędkością palca strona przeskakiwała w kilka klatek. */
    const val MAX_FLING = 2400f

    fun fling(velocity: Float, maxPx: Float): Float = velocity.coerceIn(-maxPx, maxPx)
}

/** Dojazd strony po puszczeniu palca: ten sam próg zmiany strony co zawsze, tylko spokojniejszy koniec ruchu. */
@Composable
internal fun rememberCalmPageFling(state: PagerState): TargetedFlingBehavior {
    val snap = PagerDefaults.flingBehavior(
        state = state,
        snapPositionalThreshold = 0.28f,
        snapAnimationSpec = spring(dampingRatio = 1f, stiffness = PageMotion.STIFFNESS)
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
