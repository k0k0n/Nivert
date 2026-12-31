package app.nivert.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

// Gałka na dole świetlnej krawędzi. Złapana palcem przesuwa światło w lewo i w prawo.

private val GRAB = 30.dp

/** [held] od 0 do 1: złapana gałka jest większa. */
internal fun DrawScope.lightKnob(light: CardLight, color: Color, held: Float) {
    val c = light.knob(size.width / density, size.height / density) * density
    val r = (4.4f + 2.2f * held).dp.toPx()
    if (ActiveTheme.isFlat) {
        drawCircle(color, r, c)
    } else {
        val darkInk = ActiveTheme.isLight
        val core = if (darkInk) Glow.deep(Glow.tint(color, darkInk = true)) else Color.White
        val glow = r * (2.1f + 0.7f * held)
        drawCircle(Brush.radialGradient(listOf(core.copy(alpha = 0.42f + 0.18f * held), core.copy(alpha = 0f)), c, glow), glow, c)
        drawCircle(core, r, c)
    }
}

/** [start] i [onMove] mówią, jaka część karty świeci, od 0 do 1. [onEnd] dostaje null, gdy ruch przerwano. */
@Composable
internal fun Modifier.lightDrag(
    light: CardLight, enabled: Boolean, start: () -> Float, onMove: (Float) -> Unit, onEnd: (Float?) -> Unit
): Modifier {
    if (!enabled) return this
    val haptics = rememberLiquidHaptics()
    val density = LocalDensity.current.density
    val latestStart by rememberUpdatedState(start)
    val latestMove by rememberUpdatedState(onMove)
    val latestEnd by rememberUpdatedState(onEnd)
    // Przy samym boku ekranu gest wstecz zabrałby gałkę spod palca, więc pasek na jej wysokości należy do karty.
    return systemGestureExclusion { Rect(0f, it.size.height - density * 42f, it.size.width.toFloat(), it.size.height.toFloat()) }.pointerInput(light) {
        awaitEachGesture {
            // Wcześniej niż przyciski i gesty pulpitu, ale zwykłe stuknięcie i ruch w górę zostają dla nich.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val wide = size.width / density
            if ((down.position - light.knob(wide, size.height / density) * density).getDistance() > GRAB.toPx()) return@awaitEachGesture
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
                        if (abs(moved.x) < abs(moved.y)) break
                        grabbedAt = change.position.x
                        haptics.tap()
                    }
                    now = (from + Glow.seek((change.position.x - (grabbedAt ?: 0f)) / density, light.start(), wide)).coerceIn(0f, 1f)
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
