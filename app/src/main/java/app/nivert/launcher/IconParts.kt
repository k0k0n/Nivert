package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue

// Wspólne części ikon na pulpicie i w docku.

/** Podpis pod ikoną, prosto na tapecie. */
@Composable
internal fun IconLabel(text: String) {
    Text(
        text = text,
        style = TextStyle(
            color = LiquidColors.WallpaperInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            shadow = GlassStyle.wallpaperShadow
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp)
    )
}

/** Znaczek w rogu ikony, pod którą kryje się cały folder. */
@Composable
internal fun CoverFolderMark(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .offset(x = 2.dp, y = 2.dp)
            .size(18.dp)
            .clip(CircleShape)
            .background(Color(0xFF141926).copy(alpha = 0.88f))
            .border(0.9.dp, Color.White.copy(alpha = 0.72f), CircleShape)
    ) {
        LiquidIcon(LiquidIconKind.LAYERS, size = 10.dp, tint = Color.White)
    }
}

/** Przesunięcie w górę po ikonie. Nowe [keys] zaczynają rozpoznawanie od nowa. */
internal fun Modifier.swipeUp(vararg keys: Any?, onSwipe: () -> Unit): Modifier = pointerInput(*keys) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val start = down.position
        val thresholdPx = 38.dp.toPx()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            // Zużyty ruch = ikona jest już przeciągana.
            if (!change.pressed || change.isConsumed) break
            val dx = change.position.x - start.x
            val dy = change.position.y - start.y
            if (dy < -thresholdPx && (-dy) > dx.absoluteValue * 1.45f) {
                change.consume()
                onSwipe()
                break
            }
        }
    }
}
