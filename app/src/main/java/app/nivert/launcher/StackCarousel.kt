package app.nivert.launcher

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Geometria stosu widżetów. `offset` to położenie karty względem przedniej: 0 = przednia, 1 = następna
 * (leży pod spodem i wystaje o `peek`), -1 = poprzednia (wysunięta w górę, poza stos).
 */
internal object StackCarousel {
    private const val BACK_SCALE_X = 0.92f
    private const val BACK_SCALE_Y = 0.98f
    private const val EXIT_SCALE = 0.96f

    fun scaleX(offset: Float): Float =
        if (offset >= 0f) mix(1f, BACK_SCALE_X, offset.coerceAtMost(1f))
        else mix(1f, EXIT_SCALE, (-offset).coerceAtMost(1f))

    fun scaleY(offset: Float): Float =
        if (offset >= 0f) mix(1f, BACK_SCALE_Y, offset.coerceAtMost(1f))
        else mix(1f, EXIT_SCALE, (-offset).coerceAtMost(1f))

    /** Szkło karty. Pierwsza pod spodem ma je zawsze, bo jej wystający brzeg pokazuje, że to stos. Głębsze nic nie kosztują. */
    fun glass(offset: Float): Float = when {
        offset <= -0.999f -> 0f
        offset <= 1f -> 1f
        else -> ((2f - offset) * 5f).coerceIn(0f, 1f)
    }

    /** Światło karty: na samym wystającym brzegu byłoby pasem gołego koloru, więc pojawia się dopiero, gdy przednia ruszy. */
    fun light(offset: Float): Float = when {
        offset <= -0.999f || offset >= 0.999f -> 0f
        offset <= 0f -> 1f
        else -> ((1f - offset) * 5f).coerceAtMost(1f)
    }

    /** Docelowe przesunięcie karty względem ramki stosu: tylna stoi w miejscu, przednia wyjeżdża w górę. */
    fun shiftY(offset: Float, height: Float, peek: Float): Float =
        if (offset >= 0f) peek * offset.coerceAtMost(1f) else offset * height

    /** Prostokąt karty na ekranie, w układzie ramki stosu (skalowanie względem środka dolnej krawędzi). */
    fun cardRect(offset: Float, size: Size, peek: Float): Rect {
        val halfWidth = size.width * scaleX(offset) / 2f
        val bottom = size.height + shiftY(offset, size.height, peek)
        return Rect(
            left = size.width / 2f - halfWidth,
            top = bottom - size.height * scaleY(offset),
            right = size.width / 2f + halfWidth,
            bottom = bottom
        )
    }

    /** Przednia karta na ekranie, policzona z [own], czyli z karty pod nią. [scale] to powiększenie całego pulpitu. */
    fun coverOnScreen(own: Rect, offset: Float, peek: Float, scale: Float): Rect {
        val size = Size(own.width / scaleX(offset), own.height / scaleY(offset))
        val bottom = own.bottom - shiftY(offset, size.height, peek * scale)
        return cardRect(offset - 1f, size, peek * scale).translate(own.center.x - size.width / 2f, bottom - size.height)
    }

    /** Prostokąt karty leżącej bezpośrednio na karcie `offset`, we współrzędnych rysowania tej karty. */
    fun coverRect(offset: Float, size: Size, peek: Float): Rect {
        val own = cardRect(offset, size, peek)
        val cover = cardRect(offset - 1f, size, peek)
        val sx = scaleX(offset)
        val sy = scaleY(offset)
        return Rect(
            left = (cover.left - own.left) / sx,
            top = (cover.top - own.top) / sy,
            right = (cover.right - own.left) / sx,
            bottom = (cover.bottom - own.top) / sy
        )
    }

    private fun mix(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
}

/** Szerokość cienia pod przednią kartą, w dp. */
private const val SHADOW_STEPS = 5

/**
 * Karta w pionowym stosie. Przednia karta przesuwa się z palcem, a następna leży pod nią nieruchomo
 * i jest od razu w pełni widoczna wszędzie tam, gdzie przednia ją odsłoniła. Obszar pod przednią kartą
 * jest wycinany jej dokładnym kształtem, bo szkło jest przezroczyste i treści by się nakładały.
 *
 * [contactShadow] to cień rzucany przez przednią kartę na tę pod spodem, a [backTint] odróżnia ją odcieniem
 * (dla motywów z pełnymi kartami w jednym kolorze). Karty się stykają, więc tapeta między nimi nie prześwituje.
 *
 * [offset] jest czytany dopiero przy rysowaniu, więc przewijanie nie wywołuje rekompozycji.
 */
internal fun Modifier.stackCarouselCard(
    offset: () -> Float,
    peek: Dp,
    coverCornerRadius: Dp,
    contactShadow: Float = 0f,
    backTint: Color = Color.Transparent
): Modifier = this
    .graphicsLayer {
        val o = offset()
        // Pager sam układa strony jedna pod drugą (o * height), więc odejmujemy to przesunięcie.
        translationY = StackCarousel.shiftY(o, size.height, peek.toPx()) - o * size.height
        scaleX = StackCarousel.scaleX(o)
        scaleY = StackCarousel.scaleY(o)
        transformOrigin = TransformOrigin(0.5f, 1f)
        alpha = if (o >= 2f || o <= -1f) 0f else 1f
        compositingStrategy = if (o > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        val o = offset()
        if (o > 0f && o < 2f) {
            val cover = StackCarousel.coverRect(o, size, peek.toPx())
            // Miękki cień pod krawędzią odjeżdżającej karty; w spoczynku znika.
            val lift = (1f - o).coerceIn(0f, 1f)
            val shadowAlpha = 0.30f * (4f * lift * (1f - lift)).coerceIn(0f, 1f)
            if (shadowAlpha > 0.01f) {
                val depth = 22.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = shadowAlpha), Color.Transparent),
                        startY = cover.bottom,
                        endY = cover.bottom + depth
                    ),
                    blendMode = BlendMode.SrcAtop
                )
            }
            if (backTint.alpha > 0f) {
                drawRect(backTint.copy(alpha = backTint.alpha * o.coerceAtMost(1f)), blendMode = BlendMode.SrcAtop)
            }
            // Kształt przedniej karty powiększony o `grow`; cień i wycięcie idą dokładnie po jej krawędzi.
            fun drawCover(grow: Float, color: Color, blendMode: BlendMode) {
                val radius = (coverCornerRadius.toPx() + grow).coerceAtLeast(0f)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(cover.left - grow, cover.top - grow),
                    size = Size(cover.width + grow * 2f, cover.height + grow * 2f),
                    cornerRadius = CornerRadius(
                        radius * StackCarousel.scaleX(o - 1f) / StackCarousel.scaleX(o),
                        radius * StackCarousel.scaleY(o - 1f) / StackCarousel.scaleY(o)
                    ),
                    blendMode = blendMode
                )
            }
            if (contactShadow > 0f) {
                // Cień zanika tuż przed dojechaniem karty na wierzch, żeby nic nie przeskoczyło.
                val strength = contactShadow * (o * 6f).coerceAtMost(1f)
                for (step in SHADOW_STEPS downTo 1) {
                    drawCover(step.dp.toPx(), Color.Black.copy(alpha = strength / SHADOW_STEPS), BlendMode.SrcAtop)
                }
            }
            // Pełne karty zachodzą na siebie o włos, żeby wygładzona krawędź nie przepuszczała tapety.
            drawCover(if (contactShadow > 0f) -0.5.dp.toPx() else 0f, Color.Black, BlendMode.DstOut)
        }
    }
