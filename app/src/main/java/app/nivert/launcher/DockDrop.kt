package app.nivert.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Kropla pod miejscem, w które wpadnie ikona. Przepływa między miejscami, więc widać, gdzie wyląduje. */
@Composable
internal fun Modifier.dockDrop(index: Int?, geometry: () -> DockGeometry?, iconSize: Dp, iconCorner: Dp): Modifier {
    var last by remember { mutableIntStateOf(0) }
    if (index != null) last = index
    val fresh = remember { booleanArrayOf(true) }
    val shown by animateFloatAsState(
        if (index != null) 1f else 0f,
        spring(if (index != null) 0.62f else 1f, if (index != null) 420f else 700f),
        label = "dockDrop"
    )
    // Pierwsza kropla rośnie od razu na miejscu, dopiero następne przepływają.
    val moving = !fresh[0]
    val lead by animateFloatAsState(last.toFloat(), if (moving) spring(0.8f, 620f) else snap(), label = "dockDropLead")
    val tail by animateFloatAsState(last.toFloat(), if (moving) spring(0.8f, 260f) else snap(), label = "dockDropTail")
    LaunchedEffect(index != null) { fresh[0] = index == null }
    val ink = LiquidColors.Ink
    return drawBehind {
        if (shown <= 0.01f) return@drawBehind
        val at = geometry() ?: return@drawBehind
        val x0 = at.center(0) + at.step * minOf(lead, tail)
        val x1 = at.center(0) + at.step * maxOf(lead, tail)
        val half = (iconSize.toPx() / 2f + 5.dp.toPx()) * shown
        val halfH = half * DropRules.squeeze(x1 - x0 + half * 2f, half * 2f)
        val r = Rect(x0 - half, size.height / 2f - halfH, x1 + half, size.height / 2f + halfH)
        val round = CornerRadius((iconCorner + 5.dp).toPx().coerceAtMost(halfH))
        val a = shown.coerceIn(0f, 1f)
        drawRoundRect(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.30f * a), Color.White.copy(alpha = 0.10f * a)),
                startY = r.top, endY = r.bottom
            ),
            r.topLeft, r.size, round
        )
        val line = 1.2.dp.toPx()
        drawRoundRect(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.95f * a),
                0.5f to ink.copy(alpha = 0.25f * a),
                1f to Color.White.copy(alpha = 0.75f * a),
                start = r.topLeft, end = r.bottomRight
            ),
            r.topLeft + Offset(line / 2f, line / 2f), Size(r.width - line, r.height - line), round, style = Stroke(line)
        )
    }
}
