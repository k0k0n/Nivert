package app.nivert.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import java.text.Collator
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Pasek liter z boku listy A–Z i szklana lupa pod palcem. Lupa naprawdę powiększa listę: jej kawałek rysuje się
// drugi raz przez soczewkę. Bez palca na pasku nie ma ani soczewki, ani dodatkowej warstwy.

internal val LETTER_RAIL_WIDTH = 32.dp
private val SLOT_MAX = 16.dp
private val LABEL_MIN = 11.dp
private val BUBBLE = 76.dp
private val BUBBLE_GAP = 14.dp

internal object LetterRules {
    /** Pozycja nagłówka każdej litery na liście: nagłówek, potem jego aplikacje. */
    fun starts(groupSizes: List<Int>): List<Int> = groupSizes.runningFold(0) { at, size -> at + size + 1 }.dropLast(1)

    fun slot(height: Float, count: Int, max: Float): Float = if (count <= 0) 0f else (height / count).coerceIn(0f, max)

    fun letterAt(y: Float, slot: Float, count: Int): Int =
        if (slot <= 0f || count <= 0) 0 else floor(y / slot).toInt().coerceIn(0, count - 1)

    /** Co którą literę podpisać, gdy miejsca jest mało (klawiatura, niski ekran). Palec i tak trafia we wszystkie. */
    fun labelStep(slot: Float, min: Float): Int = if (slot <= 0f) 1 else ceil(min / slot).toInt().coerceAtLeast(1)

    /** Która litera jest teraz na górze listy. */
    fun current(starts: List<Int>, firstVisible: Int): Int = starts.indexOfLast { it <= firstVisible }.coerceAtLeast(0)

    /** Litery po polsku (Ł po L, a nie po Z), a znaki i cyfry na końcu. */
    fun <T> sorted(groups: Map<String, List<T>>): List<Pair<String, List<T>>> {
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))
        return groups.toList().sortedWith { a, b ->
            if ((a.first == "#") != (b.first == "#")) (if (a.first == "#") 1 else -1)
            else collator.compare(a.first, b.first)
        }
    }
}

@Stable
internal class LetterRailState {
    /** Lupa we współrzędnych listy. Null, gdy nikt nie trzyma paska. */
    var bubble by mutableStateOf<Rect?>(null)
    val press = Animatable(0f)
    var held by mutableStateOf(false)
    var letter by mutableIntStateOf(0)

    /** Wysokość litery zamrożona pod palcem: chowająca się klawiatura nie może przesuwać liter w trakcie ruchu. */
    var slot by mutableFloatStateOf(0f)
}

@Composable
internal fun rememberLetterRail(): LetterRailState {
    val rail = remember { LetterRailState() }
    LaunchedEffect(rail) {
        snapshotFlow { rail.held }.collect { held ->
            if (held) {
                rail.press.animateTo(1f, tween(140))
            } else if (rail.bubble != null) {
                rail.press.animateTo(0f, tween(160))
                rail.bubble = null
            }
        }
    }
    return rail
}

/** Powiększa listę pod lupą. Dodatkowo rysuje się tylko kwadrat lupy, a nie cała lista. */
@Composable
internal fun Modifier.underLetterLens(rail: LetterRailState): Modifier {
    val lens = if (LocalLiquidLens.current && lensSupported()) DropLens.shared else null
    if (lens == null) return this
    val list = rememberGraphicsLayer()
    val spot = rememberGraphicsLayer()
    val circle = remember { Path() }
    return drawWithContent {
        val at = rail.bubble
        val press = rail.press.value
        if (at == null || press <= 0.01f || !lensSupported()) {
            drawContent()
            return@drawWithContent
        }
        list.record { this@drawWithContent.drawContent() }
        // Wiersze są półprzezroczyste, więc pod lupą nie może zostać ich pierwszy, nieruchomy obraz.
        circle.rewind()
        circle.addOval(at)
        clipPath(circle, ClipOp.Difference) { drawLayer(list) }
        val left = floor(at.left) - 1f
        val top = floor(at.top) - 1f
        val side = ceil(at.width) + 3f
        spot.record(IntSize(side.roundToInt(), side.roundToInt())) {
            translate(-left, -top) { drawLayer(list) }
        }
        spot.renderEffect = lens.effect(
            at.translate(-left, -top), press, this, bend = 14.dp, zoom = 0.22f, depth = 20.dp
        )
        spot.topLeft = IntOffset(left.toInt(), top.toInt())
        clipPath(circle) { drawLayer(spot) }
    }
}

/** Szkło lupy z dużą literą, takie samo jak w oknach. Leży nad listą i nie łapie dotyku. */
@Composable
internal fun LetterBubble(rail: LetterRailState, letters: List<String>, settings: LauncherSettings, modifier: Modifier = Modifier) {
    if (rail.bubble == null) return
    val palette = LocalGlassPalette.current
    val clear = LocalLiquidLens.current && lensSupported()
    val surface = remember(settings.glassDarkness, palette, clear) {
        // Bez soczewki lista pod lupą zostaje ostra i mieszałaby się z literą.
        palette.overlaySurfaceColor(settings).let { if (clear) it else it.copy(alpha = maxOf(it.alpha, 0.88f)) }
    }
    val density = LocalDensity.current
    val style = remember(density) {
        TextStyle(fontSize = with(density) { 40.dp.toSp() }, fontWeight = FontWeight.SemiBold)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .offset { rail.bubble?.topLeft?.round() ?: IntOffset.Zero }
            .size(BUBBLE)
            .wallpaperRim(BUBBLE / 2) { rail.press.value }
            .graphicsLayer { alpha = rail.press.value }
            .windowGlass(BUBBLE / 2, settings, surface, register = false, flatShine = false)
    ) {
        Text(text = letters.getOrNull(rail.letter).orEmpty(), color = LiquidColors.Ink, style = style)
    }
}

/** Pasek liter. Złapany przewija listę do litery pod palcem i pokazuje lupę obok. */
@Composable
internal fun LetterRail(
    rail: LetterRailState,
    letters: List<String>,
    starts: List<Int>,
    list: LazyListState,
    /** Lewy górny róg paska we współrzędnych listy. */
    origin: () -> Offset,
    onGrab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberLiquidHaptics()
    val currentStarts by rememberUpdatedState(starts)
    val currentOrigin by rememberUpdatedState(origin)
    val currentOnGrab by rememberUpdatedState(onGrab)
    val shown by remember(list, starts) { derivedStateOf { LetterRules.current(starts, list.firstVisibleItemIndex) } }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    val style = remember(density) {
        TextStyle(fontSize = with(density) { 10.5.dp.toSp() }, fontWeight = FontWeight.SemiBold)
    }
    val ink = LiquidColors.Ink
    // Ostatnia wybrana litera czeka na klatkę, więc szybki ruch palca nie układa listy kilka razy na klatkę.
    LaunchedEffect(rail, list) {
        snapshotFlow { if (rail.held) rail.letter else -1 }.collect { letter ->
            currentStarts.getOrNull(letter)?.let { list.scrollToItem(it) }
        }
    }
    Spacer(
        modifier
            .width(LETTER_RAIL_WIDTH)
            .fillMaxHeight()
            // Tuż przy krawędzi system czeka na gest „wstecz”.
            .systemGestureExclusion()
            .semantics {
                contentDescription = str(R.string.letters)
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..(letters.size - 1).coerceAtLeast(1).toFloat(), (letters.size - 2).coerceAtLeast(0))
                setProgress { value ->
                    val target = starts.getOrNull(value.roundToInt()) ?: return@setProgress false
                    list.requestScrollToItem(target)
                    true
                }
            }
            .pointerInput(rail, letters.size) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slot = LetterRules.slot(size.height.toFloat(), letters.size, SLOT_MAX.toPx())
                    if (down.position.y > slot * letters.size + 12.dp.toPx()) return@awaitEachGesture
                    down.consume()
                    fun follow(y: Float) {
                        val next = LetterRules.letterAt(y, slot, letters.size)
                        if (next != rail.letter || !rail.held) haptics.segment()
                        rail.letter = next
                        val side = BUBBLE.toPx()
                        val from = currentOrigin()
                        val right = from.x - BUBBLE_GAP.toPx()
                        val middle = from.y + y.coerceIn(slot / 2f, slot * letters.size)
                        val bubbleTop = (middle - side / 2f).coerceAtLeast(from.y)
                        rail.bubble = Rect(right - side, bubbleTop, right, bubbleTop + side)
                    }
                    rail.slot = slot
                    follow(down.position.y)
                    rail.held = true
                    currentOnGrab()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            follow(change.position.y)
                            change.consume()
                        }
                    } finally {
                        rail.held = false
                    }
                }
            }
            .drawBehind {
                drawLetters(rail, letters, shown, measurer, style, ink)
            }
    )
}

private fun DrawScope.drawLetters(
    rail: LetterRailState,
    letters: List<String>,
    shown: Int,
    measurer: TextMeasurer,
    style: TextStyle,
    ink: Color
) {
    val free = LetterRules.slot(size.height, letters.size, SLOT_MAX.toPx())
    val press = rail.press.value
    // Po puszczeniu litery wracają do swojej wysokości razem z gasnącą lupą.
    val slot = if (rail.held) rail.slot else free + (rail.slot - free) * (if (rail.slot > 0f) press else 0f)
    val step = LetterRules.labelStep(slot, LABEL_MIN.toPx())
    val active = if (rail.held) rail.letter else shown
    if (press > 0.01f) {
        val pill = 20.dp.toPx()
        drawRoundRect(
            color = ink.copy(alpha = 0.12f * press),
            topLeft = Offset((size.width - pill) / 2f, -6.dp.toPx()),
            size = Size(pill, slot * letters.size + 12.dp.toPx()),
            cornerRadius = CornerRadius(pill / 2f)
        )
    }
    letters.forEachIndexed { index, letter ->
        val on = index == active
        val middle = Offset(size.width / 2f, slot * (index + 0.5f))
        if (index % step != 0) {
            // Bez podpisu zostaje kropka, żeby było widać, że coś tam jest.
            if (index % step == step / 2) drawCircle(ink.copy(alpha = if (on) 1f else 0.40f), 1.2.dp.toPx(), middle)
            return@forEachIndexed
        }
        val text = measurer.measure(letter, style)
        drawText(
            text,
            color = ink,
            topLeft = middle - Offset(text.size.width / 2f, text.size.height / 2f),
            alpha = if (on) 1f else 0.62f
        )
    }
}
