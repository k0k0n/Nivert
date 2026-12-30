package app.nivert.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

// Kropla pływająca na wodzie przy prawym brzegu karty. Złapana palcem podnosi i opuszcza wodę.

private val GRAB = 30.dp

/** [held] od 0 do 1: złapana kropla jest większa. */
internal fun DrawScope.waterDrop(water: CardWater, color: Color, held: Float) {
    val c = water.shore(size.width / density, size.height / density) * density
    val r = (4.4f + 2.2f * held).dp.toPx()
    if (ActiveTheme.isFlat) {
        drawCircle(color, r, c)
    } else {
        drawCircle(Color.White, r, c, alpha = 0.30f + 0.30f * held)
        drawCircle(Color.White, r, c, alpha = 0.90f, style = Stroke(1.1.dp.toPx()))
        drawCircle(Color.White, r * 0.30f, c - Offset(r * 0.30f, r * 0.34f))
    }
}

/** [start] i [onMove] mówią, jak pełna jest szklanka, od 0 do 1. [onEnd] dostaje null, gdy ruch przerwano. */
@Composable
internal fun Modifier.waterDrag(
    water: CardWater, corner: Dp, enabled: Boolean, start: () -> Float, onMove: (Float) -> Unit, onEnd: (Float?) -> Unit, dry: Boolean = false
): Modifier {
    if (!enabled) return this
    val haptics = rememberLiquidHaptics()
    val latestStart by rememberUpdatedState(start)
    val latestMove by rememberUpdatedState(onMove)
    val latestEnd by rememberUpdatedState(onEnd)
    return pointerInput(corner, water) {
        awaitEachGesture {
            // Wcześniej niż przyciski i gesty pulpitu, ale zwykłe stuknięcie i ruch w bok zostają dla nich.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val high = size.height / density
            if ((down.position - water.shore(size.width / density, high) * density).getDistance() > GRAB.toPx()) return@awaitEachGesture
            val from = latestStart()
            var grabbedAt: Float? = null
            var finished = false
            var now = from
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (grabbedAt == null) {
                        if (!change.pressed || change.isConsumed) break
                        val moved = change.position - down.position
                        if (moved.getDistance() < viewConfiguration.touchSlop) continue
                        if (abs(moved.y) < abs(moved.x)) break
                        grabbedAt = change.position.y
                        haptics.tap()
                    }
                    now = (from + Waves.seek(((grabbedAt ?: 0f) - change.position.y) / density, high, dry)).coerceIn(0f, 1f)
                    latestMove(now)
                    change.consume()
                    if (!change.pressed) { finished = true; break }
                }
            } finally {
                if (grabbedAt != null) latestEnd(if (finished) now else null)
            }
        }
    }
}
