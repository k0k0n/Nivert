package app.nivert.launcher

import android.animation.ValueAnimator
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/** Czy długie teksty mogą się teraz przewijać (ustawienie, brak trybu edycji i otwartych nakładek). */
val LocalMarqueeActive = compositionLocalOf { false }

/** Zmienia się przy każdym powrocie na pulpit: długie teksty przewijają się wtedy od nowa. */
val LocalMarqueeRound = compositionLocalOf { 0 }

/** Po tylu przejściach tekst staje, żeby nie rysować ekranu bez końca. */
private const val MARQUEE_PASSES = 3

/** Tyle miejsca nad i pod literami zajmuje ich poświata. */
private val GLOW = 8.dp

/** Rysuje o [GLOW] wyżej i niżej, a w układzie zajmuje tyle co sam napis. */
private fun Modifier.glowRoom(): Modifier = layout { measurable, constraints ->
    val room = GLOW.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = 2 * room))
    layout(placeable.width, (placeable.height - 2 * room).coerceAtLeast(0)) { placeable.place(0, -room) }
}

/**
 * Jedna linia tekstu, która przewija się w bok, gdy się nie mieści. Krótki tekst stoi w miejscu.
 * Poza ekranem (sąsiednie strony pulpitu), przy wyłączonych animacjach systemowych i przy nieaktywnym
 * [LocalMarqueeActive] to zwykły tekst z wielokropkiem, więc nic nie animuje się w tle.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textDecoration: TextDecoration? = null,
    style: TextStyle = LocalTextStyle.current
) {
    var onScreen by remember { mutableStateOf(false) }
    var boxWidth by remember { mutableIntStateOf(0) }
    var textWidth by remember { mutableIntStateOf(0) }
    var cut by remember { mutableStateOf(false) }
    // basicMarquee celowo ignoruje systemową skalę animacji, więc sprawdzamy ją sami.
    val active = LocalMarqueeActive.current && onScreen && ValueAnimator.areAnimatorsEnabled()
    // Przewijanie przycina do ramki napisu, a z nim poświatę za literami. Tekst, który się mieści, nie ma go wcale.
    val scrolls = active && (cut || textWidth > boxWidth)

    val scrolling = if (scrolls) {
        Modifier
            .glowRoom()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val edge = 12.dp.toPx().coerceAtMost(size.width)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width - edge,
                        endX = size.width
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
            .basicMarquee(
                iterations = MARQUEE_PASSES,
                animationMode = MarqueeAnimationMode.Immediately,
                repeatDelayMillis = 3_000,
                initialDelayMillis = 1_500,
                velocity = 32.dp
            )
            .padding(vertical = GLOW)
    } else {
        Modifier
    }

    // Nowy tekst (np. następny utwór) zaczyna od początku. Krótkich nie ma po co składać od nowa przy powrocie.
    key(text, if (scrolls) LocalMarqueeRound.current else 0) {
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            textDecoration = textDecoration,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = {
                textWidth = it.size.width
                cut = it.isLineEllipsized(0)
            },
            modifier = modifier
                .onSizeChanged { boxWidth = it.width }
                .onGloballyPositioned { coords ->
                    val visible = coords.isAttached && coords.boundsInWindow().width > 0f
                    if (visible != onScreen) onScreen = visible
                }
                .then(scrolling)
        )
    }
}

/** Cyfry w jednym wierszu: wielkości [most], a w węższej karcie mniejsze, żeby żadna nie została ucięta. */
@Composable
internal fun FittingDigits(text: String, most: TextUnit, weight: FontWeight, color: Color = LiquidColors.Ink) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = most, fontWeight = weight)
    // Szerokość liczona z samych zer, więc wielkość nie skacze co sekundę.
    val model = text.map { if (it.isDigit()) '0' else it }.joinToString("")
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val wide = remember(model, style, LocalDensity.current) { measurer.measure(model, style, maxLines = 1).size.width }
        val fit = (constraints.maxWidth * 0.98f / wide.coerceAtLeast(1)).coerceAtMost(1f)
        Text(text = text, color = color, fontSize = most * fit, fontWeight = weight, maxLines = 1, softWrap = false)
    }
}
