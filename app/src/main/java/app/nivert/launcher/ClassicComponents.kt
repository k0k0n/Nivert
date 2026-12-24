package app.nivert.launcher

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Kontrolki motywu „Klasyczny”: płaskie, bez szkła, obwódek i połysku.

@Composable
internal fun ClassicSwitch(
    colors: ClassicTokens,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val thumbX by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "classicSwitchThumb"
    )
    val track by animateColorAsState(if (checked) colors.success else colors.fill, label = "classicSwitchTrack")
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(RoundedCornerShape(50))
            .background(track)
            .silentClick(onToggle)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbX)
                .size(27.dp)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/** Cienka ścieżka i biały uchwyt. Gesty obsługuje GlassSlider. */
@Composable
internal fun ClassicSliderTrack(colors: ClassicTokens, fraction: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val trackHeight = 4.dp.toPx()
        val thumbRadius = 13.dp.toPx()
        val top = (size.height - trackHeight) / 2f
        val centerX = thumbRadius + (size.width - thumbRadius * 2f) * fraction
        val radius = CornerRadius(trackHeight / 2f)
        drawRoundRect(colors.fill, Offset(0f, top), Size(size.width, trackHeight), radius)
        drawRoundRect(colors.accent, Offset(0f, top), Size(centerX, trackHeight), radius)
        drawCircle(
            Color.Black.copy(alpha = 0.22f),
            thumbRadius + 1.dp.toPx(),
            Offset(centerX, size.height / 2f + 1.5.dp.toPx())
        )
        drawCircle(Color.White, thumbRadius, Offset(centerX, size.height / 2f))
    }
}

/**
 * Linia nad wierszem menu. Leży tuż nad jego górną krawędzią, więc w pierwszym wierszu
 * ucina ją zaokrąglenie karty i wiersze nie muszą wiedzieć, który jest pierwszy.
 */
internal fun Modifier.rowSeparator(color: Color): Modifier = drawBehind {
    val stroke = 0.7.dp.toPx()
    drawRect(color, Offset(0f, -stroke), Size(size.width, stroke))
}
