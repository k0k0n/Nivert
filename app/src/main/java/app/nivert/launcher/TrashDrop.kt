package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val TRASH_GLASS_RED = Color(0xFFB3261E).copy(alpha = 0.80f)

/** Kosz pod paskiem stanu, widoczny tylko w trakcie przeciągania. */
@Composable
internal fun TrashDropPill(
    drag: HomeDockDrag,
    settings: LauncherSettings,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val dragging = drag.anyDragging
    val over = dragging && drag.overTrash
    LaunchedEffect(over) { if (over) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }

    AnimatedVisibility(
        visible = dragging,
        enter = fadeIn(tween(160)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { -it },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it },
        modifier = modifier.statusBarsPadding().padding(top = 4.dp)
    ) {
        val palette = LocalGlassPalette.current
        val fill = rememberGlassFillBrush(settings, palette)
        val backdrop = rememberWidgetBackdropColor(settings, palette, onCopy = false)
        val rim = remember(settings.prismGlassEnabled, palette) { palette.prismaticRimBrush(settings.prismGlassEnabled) }
        val shape = RoundedCornerShape(50)
        val scale by animateFloatAsState(
            targetValue = if (over) 1.10f else 1f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
            label = "trashScale"
        )
        // Przez szkło kosza widać załamaną ikonę. Czerwień jest wtedy ciemniejsza, żeby biały napis został czytelny.
        val glass = LocalLiquidLens.current && lensSupported()
        val full = if (glass) TRASH_GLASS_RED else Color(0xFFD93025)
        val red by animateColorAsState(
            targetValue = if (over) full else full.copy(alpha = 0f),
            animationSpec = tween(140),
            label = "trashColor"
        )
        val ink = if (over) Color.White else LiquidColors.Ink
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .onGloballyPositioned { drag.trashBounds = it.boundsInRoot() }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape)
                .background(backdrop)
                .background(fill)
                .background(red)
                .lightGlassEdge(shape)
                .border(1.dp, rim, shape)
                .heightIn(min = 48.dp)
                .padding(horizontal = 18.dp)
        ) {
            LiquidIcon(kind = LiquidIconKind.TRASH, size = 18.dp, tint = ink)
            Text(str(R.string.remove_from_home_screen_2), color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Czyta stan przeciągania we własnym zakresie, żeby jego początek nie składał całego pulpitu od nowa. */
@Composable
internal fun WhileDragging(drag: HomeDockDrag, content: @Composable (dragging: Boolean) -> Unit) {
    content(drag.anyDragging)
}
