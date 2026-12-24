package app.nivert.launcher

import android.graphics.Paint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Gałka suwaków i włączników w motywie Płynne szkło. Spoczywa jako zwykłe białe kółko, a pod palcem rośnie
 * i robi się przejrzystą kroplą, przez którą widać (od Androida 13 wygięty) tor. Po puszczeniu wraca.
 */
internal object ThumbRules {
    /** Najdalej o tyle dp ogon kropli może zostać za palcem. */
    const val MAX_TAIL = 14f

    /** Lewy i prawy brzeg gałki. Ogon ciągnie się za ruchem, a cała kropla nie wychodzi poza tor. */
    fun edges(lead: Float, tail: Float, half: Float, maxTail: Float, width: Float): Pair<Float, Float> {
        val behind = (tail - lead).coerceIn(-maxTail, maxTail)
        val from = minOf(lead, lead + behind) - half
        val to = maxOf(lead, lead + behind) + half
        val shift = when {
            to - from >= width || from < 0f -> -from
            to > width -> width - to
            else -> 0f
        }
        return from + shift to to + shift
    }

    /** Włącznik zmienia stan, gdy środek gałki minie połowę drogi. */
    fun isOn(center: Float, off: Float, on: Float): Boolean = center > (off + on) / 2f
}

/** Wciśnięcie gałki: 0 = białe kółko, 1 = szklana kropla. Zmiana [settled] bez palca daje krótki błysk szkła. */
@Composable
private fun rememberThumbPress(held: Boolean, settled: Any?): Animatable<Float, AnimationVector1D> {
    val press = remember { Animatable(0f) }
    val last = remember { arrayOf(settled) }
    LaunchedEffect(held, settled) {
        val changed = last[0] != settled
        last[0] = settled
        if (held) {
            press.animateTo(1f, spring(0.6f, 700f))
        } else {
            if (changed && press.value < 0.8f) press.animateTo(0.85f, spring(1f, 1800f))
            if (press.value != 0f) press.animateTo(0f, spring(0.7f, 320f))
        }
    }
    return press
}

/** Tor pod gałką. Efekt istnieje tylko wtedy, gdy gałka jest wciśnięta. */
@Composable
private fun Modifier.underThumb(press: () -> Float, thumb: Density.(Size) -> Rect): Modifier {
    val lensOn = LocalLiquidLens.current
    if (!lensOn) return this
    return graphicsLayer {
        val p = press().coerceIn(0f, 1f)
        val lens = if (p > 0.01f) DropLens.shared else null
        renderEffect = if (lens != null && lensSupported()) lens.effect(thumb(size), p, this, bend = 4.5.dp, zoom = 0.3f) else null
    }
}

private fun DrawScope.drawGlassThumb(r: Rect, press: Float, solid: Color, solidRim: Float, shadow: Paint) {
    val p = press.coerceIn(0f, 1f)
    val corner = CornerRadius(minOf(r.width, r.height) / 2f)
    val outline = Path().apply { addRoundRect(RoundRect(r, corner)) }
    // Cień tylko na zewnątrz: przez przejrzystą kroplę byłoby go widać jako szarą plamę.
    clipPath(outline, ClipOp.Difference) {
        shadow.color = android.graphics.Color.TRANSPARENT
        shadow.setShadowLayer((3.dp + 4.dp * p).toPx(), 0f, (1.dp + 1.5.dp * p).toPx(), Color.Black.copy(alpha = 0.34f).toArgb())
        shadow.color = android.graphics.Color.BLACK
        drawContext.canvas.nativeCanvas.drawRoundRect(r.left, r.top, r.right, r.bottom, corner.x, corner.y, shadow)
    }
    drawRoundRect(solid.copy(alpha = 1f - 0.88f * p), r.topLeft, r.size, corner)
    if (p > 0f) {
        drawRoundRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.34f * p),
                0.45f to Color.White.copy(alpha = 0.04f * p),
                1f to Color.White.copy(alpha = 0.16f * p),
                startY = r.top, endY = r.bottom
            ),
            r.topLeft, r.size, corner
        )
    }
    val line = solidRim.dp.toPx() * (1f - p) + 1.3.dp.toPx() * p
    drawRoundRect(
        brush = Brush.linearGradient(
            0f to Color.White,
            0.5f to Color.White.copy(alpha = 1f - 0.5f * p),
            1f to Color.White.copy(alpha = 1f - 0.1f * p),
            start = r.topLeft, end = r.bottomRight
        ),
        topLeft = r.topLeft + Offset(line / 2f, line / 2f),
        size = Size(r.width - line, r.height - line),
        cornerRadius = corner,
        style = Stroke(line)
    )
}

@Composable
private fun rememberShadowPaint(): Paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

/** Suwak z szklaną gałką. [rail] rysuje tor w polu, które dostaje, do podanego położenia gałki. */
@Composable
internal fun GlassSliderBody(
    fraction: Float,
    onFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    solid: Color = Color.White,
    solidRim: Float = 1.1f,
    onDragStateChange: ((Boolean) -> Unit)? = null,
    rail: DrawScope.(track: Rect, thumbX: Float) -> Unit
) {
    val currentOnFraction by rememberUpdatedState(onFraction)
    val currentOnDragState by rememberUpdatedState(onDragStateChange)
    val currentFraction by rememberUpdatedState(fraction)
    var dragging by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    val held = dragging || touched
    val press = rememberThumbPress(held, Unit)
    val lead by animateFloatAsState(fraction, if (held) snap() else spring(0.9f, 900f), label = "sliderLead")
    val tail by animateFloatAsState(fraction, spring(0.9f, 480f), label = "sliderTail")
    val shadow = rememberShadowPaint()

    fun Density.thumb(size: Size): Rect {
        val p = press.value
        val rest = 11.dp.toPx()
        val travel = size.width - rest * 2f
        val (from, to) = ThumbRules.edges(
            lead = rest + travel * lead,
            tail = rest + travel * tail,
            half = rest + 6.dp.toPx() * p,
            maxTail = ThumbRules.MAX_TAIL.dp.toPx() * p.coerceIn(0f, 1f),
            width = size.width
        )
        val half = (rest + 2.5.dp.toPx() * p) * DropRules.squeeze(to - from, (rest + 6.dp.toPx() * p) * 2f)
        return Rect(from, size.height / 2f - half, to, size.height / 2f + half)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { at ->
                        // Sama gałka ożywa od razu, dotknięcie toru dopiero przesuwa ją po puszczeniu.
                        if (abs(at.x - size.width * currentFraction) < 24.dp.toPx()) {
                            touched = true
                            try { tryAwaitRelease() } finally { touched = false }
                        }
                    },
                    onTap = { at -> currentOnFraction((at.x / size.width).coerceIn(0f, 1f)) }
                )
            }
            .pointerInput(Unit) {
                fun end() {
                    dragging = false
                    currentOnDragState?.invoke(false)
                }
                detectHorizontalDragGestures(
                    onDragStart = { at ->
                        dragging = true
                        currentOnDragState?.invoke(true)
                        currentOnFraction((at.x / size.width).coerceIn(0f, 1f))
                    },
                    onDragEnd = ::end,
                    onDragCancel = ::end,
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        currentOnFraction((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize().underThumb({ press.value }) { thumb(it) }) {
            val half = (4.dp + 1.dp * press.value).toPx()
            rail(Rect(0f, size.height / 2f - half, size.width, size.height / 2f + half), thumb(size).center.x)
        }
        Canvas(Modifier.fillMaxSize()) {
            drawGlassThumb(thumb(size), press.value, solid, solidRim, shadow)
        }
    }
}

/** Włącznik z szklaną gałką: stuknięcie przelewa ją na drugą stronę, można ją też złapać i przesunąć. */
@Composable
internal fun GlassSwitchBody(
    checked: Boolean,
    onToggle: () -> Unit,
    trackColor: (Boolean) -> Color,
    trackRim: Brush,
    modifier: Modifier = Modifier
) {
    val haptics = rememberLiquidHaptics()
    val density = LocalDensity.current.density
    val currentOnToggle by rememberUpdatedState(onToggle)
    val currentChecked by rememberUpdatedState(checked)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Środek gałki w dp, gdy prowadzi ją palec.
    var dragAt by remember { mutableFloatStateOf(Float.NaN) }
    val dragging = !dragAt.isNaN()
    val shown = if (dragging) ThumbRules.isOn(dragAt, SWITCH_OFF, SWITCH_ON) else checked
    val press = rememberThumbPress(pressed || dragging, checked)
    val target = if (dragging) dragAt.coerceIn(SWITCH_OFF, SWITCH_ON) else if (checked) SWITCH_ON else SWITCH_OFF
    val fast = spring<Float>(0.8f, if (dragging) 2600f else 700f)
    val slow = spring<Float>(0.8f, if (dragging) 1100f else 300f)
    val left by animateFloatAsState(target, if (shown) slow else fast, label = "switchLeft")
    val right by animateFloatAsState(target, if (shown) fast else slow, label = "switchRight")
    val color by animateColorAsState(trackColor(shown), label = "switchTrack")
    val shadow = rememberShadowPaint()

    // Pole rysowania jest większe od toru, bo uniesiona kropla wystaje poza niego.
    fun Density.thumb(size: Size): Rect {
        val p = press.value
        val x0 = size.width / 2f - (SWITCH_W / 2f).dp.toPx()
        val halfW = (13.5f + 4.5f * p).dp.toPx()
        val from = x0 + minOf(left, right).dp.toPx() - halfW
        val to = x0 + maxOf(left, right).dp.toPx() + halfW
        val halfH = (13.5f + 4f * p).dp.toPx() * DropRules.squeeze(to - from, halfW * 2f)
        return Rect(from, size.height / 2f - halfH, to, size.height / 2f + halfH)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(SWITCH_W.dp, SWITCH_H.dp)
            .toggleable(value = checked, interactionSource = interaction, indication = null, role = Role.Switch) { currentOnToggle() }
            .draggable(
                state = rememberDraggableState { delta ->
                    val before = ThumbRules.isOn(dragAt, SWITCH_OFF, SWITCH_ON)
                    dragAt += delta / density
                    if (ThumbRules.isOn(dragAt, SWITCH_OFF, SWITCH_ON) != before) haptics.segment()
                },
                orientation = Orientation.Horizontal,
                onDragStarted = { dragAt = if (currentChecked) SWITCH_ON else SWITCH_OFF },
                onDragStopped = {
                    val on = ThumbRules.isOn(dragAt, SWITCH_OFF, SWITCH_ON)
                    dragAt = Float.NaN
                    if (on != currentChecked) currentOnToggle()
                }
            )
    ) {
        val field = Modifier.requiredSize((SWITCH_W + 20f).dp, (SWITCH_H + 16f).dp)
        Canvas(field.underThumb({ press.value }) { thumb(it) }) {
            val track = Size(SWITCH_W.dp.toPx(), SWITCH_H.dp.toPx())
            val at = Offset((size.width - track.width) / 2f, (size.height - track.height) / 2f)
            val line = 1.dp.toPx()
            drawRoundRect(color, at, track, CornerRadius(track.height / 2f))
            drawRoundRect(
                trackRim, at + Offset(line / 2f, line / 2f), Size(track.width - line, track.height - line),
                CornerRadius(track.height / 2f), style = Stroke(line)
            )
        }
        Canvas(field) { drawGlassThumb(thumb(size), press.value, Color.White, 0.9f, shadow) }
    }
}

private const val SWITCH_W = 51f
private const val SWITCH_H = 31f
/** Środek gałki po obu stronach toru. */
private const val SWITCH_OFF = 15.5f
private const val SWITCH_ON = 35.5f
