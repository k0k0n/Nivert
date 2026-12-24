package app.nivert.launcher

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Strony pulpitu mają nad sobą tylko tapetę, więc znikają dłużej niż treść w oknie. */
internal val PAGE_FADE = 44.dp
private val WINDOW_FADE = 28.dp

/** Krycie na drodze od krawędzi (0) w głąb listy (1): miękki start i koniec, bez widocznej granicy. */
internal fun fadeAlpha(at: Float): Float {
    val t = at.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Lista łagodnie znika przy krawędzi zamiast być ucięta. Góra pojawia się dopiero po przewinięciu, dół znika na końcu.
 * Wygaszana jest sama treść (DstIn w osobnej warstwie), więc działa na tapecie i na szkle bez dodatkowego tła.
 * Dajemy przed `verticalScroll`, żeby gradient stał w miejscu. Ustawienia mają własne `scrollFadeEdges`.
 */
@Composable
internal fun Modifier.scrollFade(state: ScrollState, top: Dp = WINDOW_FADE, bottom: Dp = WINDOW_FADE): Modifier =
    scrollFade(
        state, top, bottom,
        { state.value.toFloat() },
        // Na Androidzie 10 lista ustawień z wygaszanym dołem była na emulatorze pusta (przyczyna nieznana), więc tam tylko góra.
        { if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q) (state.maxValue - state.value).toFloat() else 0f }
    )

@Composable
internal fun Modifier.scrollFade(state: LazyListState, top: Dp = WINDOW_FADE, bottom: Dp = WINDOW_FADE): Modifier =
    scrollFade(state, top, bottom, { state.hiddenAbove() }, { state.hiddenBelow() })

@Composable
internal fun Modifier.scrollFade(state: LazyGridState, top: Dp = WINDOW_FADE, bottom: Dp = WINDOW_FADE): Modifier =
    scrollFade(state, top, bottom, { state.hiddenAbove() }, { state.hiddenBelow() })

/** Ile pikseli listy jest schowane nad ekranem i pod nim. Poza pierwszym i ostatnim elementem po prostu „dużo”. */
internal fun LazyListState.hiddenAbove(): Float =
    if (firstVisibleItemIndex > 0) Float.MAX_VALUE else firstVisibleItemScrollOffset.toFloat()

internal fun LazyListState.hiddenBelow(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull()
    return when {
        last == null -> 0f
        last.index < info.totalItemsCount - 1 -> Float.MAX_VALUE
        else -> (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat()
    }
}

internal fun LazyGridState.hiddenAbove(): Float =
    if (firstVisibleItemIndex > 0) Float.MAX_VALUE else firstVisibleItemScrollOffset.toFloat()

internal fun LazyGridState.hiddenBelow(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull()
    return when {
        last == null -> 0f
        last.index < info.totalItemsCount - 1 -> Float.MAX_VALUE
        else -> (last.offset.y + last.size.height + info.afterContentPadding - info.viewportEndOffset).toFloat()
    }
}

/** Strona sięga pod pasek nawigacji, więc dół znika już nad nim: przy trzech przyciskach treść nie miesza się z ikonami. */
@Composable
internal fun pageBottomFade(): Dp =
    PAGE_FADE + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
private fun Modifier.scrollFade(
    key: Any,
    topHeight: Dp,
    bottomHeight: Dp,
    hiddenAbove: () -> Float,
    hiddenBelow: () -> Float
): Modifier {
    val density = LocalDensity.current
    val topPx = with(density) { topHeight.toPx() }
    val bottomPx = with(density) { bottomHeight.toPx() }
    // Po pierwszych kilkudziesięciu pikselach wartość stoi na 1, więc dalsze przewijanie niczego nie rysuje od nowa.
    val top by remember(key, topPx) { derivedStateOf { (hiddenAbove() / topPx).coerceIn(0f, 1f) } }
    val bottom by remember(key, bottomPx) { derivedStateOf { (hiddenBelow() / bottomPx).coerceIn(0f, 1f) } }
    return this
        .graphicsLayer {
            // Osobna warstwa kosztuje, więc tylko wtedy, gdy jest co wygaszać.
            compositingStrategy = if (top > 0f || bottom > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithContent {
            drawContent()
            if (top > 0f) {
                drawRect(fadeBrush(top, from = 0f, to = topPx), size = Size(size.width, topPx), blendMode = BlendMode.DstIn)
            }
            if (bottom > 0f) {
                drawRect(
                    fadeBrush(bottom, from = size.height, to = size.height - bottomPx),
                    topLeft = Offset(0f, size.height - bottomPx),
                    size = Size(size.width, bottomPx),
                    blendMode = BlendMode.DstIn
                )
            }
        }
}

private const val FADE_STEPS = 8

/** [from] to krawędź listy, [to] miejsce, od którego treść jest już w pełni widoczna. */
internal fun fadeBrush(strength: Float, from: Float, to: Float): Brush {
    val colors = List(FADE_STEPS + 1) { step ->
        Color.Black.copy(alpha = 1f - strength * (1f - fadeAlpha(step / FADE_STEPS.toFloat())))
    }
    return if (from <= to) Brush.verticalGradient(colors, startY = from, endY = to)
    else Brush.verticalGradient(colors.reversed(), startY = to, endY = from)
}
