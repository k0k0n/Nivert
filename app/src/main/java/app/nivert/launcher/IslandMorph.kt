package app.nivert.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

// Wyspa na ekranie: ruch i wymiary liczy IslandDrop, tutaj powstaje z nich jeden wspólny kształt.
// Klatki są czytane w fazie układu i rysowania, więc nie wywołują rekompozycji.

/** Rozmiar, w którym rysowana jest przelatująca ikona (największy z używanych na karcie). */
private val ISLAND_FLYING_ICON = 48.dp

/** Ile poniżej wyspy nadal ją łapie palec: jej góra bywa w pasku stanu, a tam dotyk zabiera system. */
internal val ISLAND_TOUCH_BELOW = 14.dp

/** Zapas tła na cień i na kształt odsuwany palcem w górę. */
private val BACKDROP_ABOVE = 60.dp
private val BACKDROP_BELOW = 26.dp

/** Droga, po której odsuwany element całkiem znika. */
internal val ISLAND_DISMISS_DISTANCE = 110.dp

/** Rozmycie pulpitu i zasłona idą w tempie karty (sprężyny w [IslandDrop]). */
internal const val ISLAND_OPEN_MS = 225
internal const val ISLAND_CLOSE_MS = 180

/** Wygląd wyspy. Kształt z przodu zasłania ten z tyłu, także przy przezroczystym [fill]. */
internal class IslandSkin(
    val fill: Color,
    /** Krycie całości razem z cieniem i obrysem. */
    val opacity: Float,
    /** Kolor rozwiniętej karty: na szkle gęstszy, bo ma więcej tekstu. */
    val openFill: Color = fill,
    /** Połysk od góry. */
    val sheen: Color = Color.Transparent,
    val rim: List<Pair<Float, Color>> = emptyList()
)

@Stable
internal class IslandMotion {
    val drop = IslandDrop()

    /** Rośnie co klatkę: odczyt podpina układ i rysowanie pod ruch. */
    var frame by mutableIntStateOf(0)
        private set
    var restart by mutableIntStateOf(0)
        private set

    /** Karta ma swoje miejsce w drzewie: rozwinięta albo jeszcze się zwija. */
    var cardVisible by mutableStateOf(false)
        private set

    /** Karta stoi: jej własna ikona zastępuje tę przelatującą. */
    var cardSettled by mutableStateOf(false)
        private set
    var fromBubble by mutableStateOf(false)
        private set
    var bubbleVisible by mutableStateOf(false)
        private set
    var hidden by mutableStateOf(true)
        private set

    private fun publish(moving: Boolean) {
        cardVisible = drop.cardVisible
        cardSettled = !moving && drop.open.value > 0.98f
        fromBubble = drop.fromBubble
        bubbleVisible = drop.bubble.value > 0.002f
        hidden = drop.hidden
        frame++
    }

    suspend fun run(visible: Boolean, expanded: Boolean, hasBubble: Boolean, fromBubble: Boolean) {
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f) {
            // Animacje wyłączone w systemie: od razu stan końcowy.
            var left = 1500
            while (left-- > 0 && drop.step(0.016f, visible, expanded, hasBubble, fromBubble)) Unit
            publish(moving = false)
            return
        }
        var last = withFrameNanos { it }
        do {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f) / scale
            last = now
            val moving = drop.step(dt.coerceAtMost(0.05f), visible, expanded, hasBubble, fromBubble)
            publish(moving)
        } while (moving || dt == 0f)
    }

    /** Po odsunięciu palcem następna aktywność wyrasta od nowa. */
    fun restartAppear() {
        drop.reset()
        publish(moving = true)
        restart++
    }

    fun restartBubble() {
        drop.bubble.reset()
        publish(moving = true)
        restart++
    }
}

/** Zapamiętuje, gdzie w swojej warstwie leży ikona, żeby mogła przelecieć między wyspą a kartą. */
@Stable
internal class IslandIconAnchor {
    private var root: LayoutCoordinates? = null
    var bounds by mutableStateOf<Rect?>(null)
        private set

    val rootModifier: Modifier = Modifier.onPlaced { root = it }
    val iconModifier: Modifier = Modifier.onPlaced { icon ->
        val parent = root
        if (parent != null && parent.isAttached && icon.isAttached) {
            bounds = Rect(
                parent.localPositionOf(icon, Offset.Zero),
                Size(icon.size.width.toFloat(), icon.size.height.toFloat())
            )
        }
    }
}

/** Ścieżki bieżącej klatki, wspólne dla tła i przycinania treści. */
private class IslandShapes {
    val pill = Path()
    val bubble = Path()
    var pillShift = Offset.Zero
    var bubbleShift = Offset.Zero
    var pillAlpha = 1f
    var bubbleAlpha = 1f

    /** Pozycje warstw z treścią, żeby przyciąć je w układzie całej wyspy. */
    val origins = Array(4) { Offset.Zero }

    fun trace(path: Path, blob: IslandBlob, shift: Offset) {
        path.rewind()
        if (blob.isVisible) path.addRoundRect(outline(blob, shift))
    }

    fun outline(blob: IslandBlob, shift: Offset): RoundRect {
        val left = blob.centerX - blob.width / 2f + shift.x
        val top = blob.top + shift.y
        val radius = CornerRadius(minOf(blob.radius, blob.width / 2f, blob.height / 2f))
        return RoundRect(left, top, left + blob.width, top + blob.height, radius)
    }
}

private fun DrawScope.drawIsland(shapes: IslandShapes, drop: IslandDrop, skin: IslandSkin) {
    val rimWidth = 1.6.dp.toPx()
    // Od tyłu do przodu: rośnie zawsze ten z przodu.
    fun each(block: (Path, IslandBlob, Offset, Float) -> Unit) {
        val pill = { if (!shapes.pill.isEmpty) block(shapes.pill, drop.pill, shapes.pillShift, shapes.pillAlpha) }
        val bubble = { if (!shapes.bubble.isEmpty) block(shapes.bubble, drop.bubbleBlob, shapes.bubbleShift, shapes.bubbleAlpha) }
        if (drop.fromBubble) { pill(); bubble() } else { bubble(); pill() }
    }
    // Cień z kilku miękkich obrysów, wspólny dla obu kształtów.
    translate(top = 3.dp.toPx()) {
        each { path, _, _, alpha ->
            for (step in 1..6) {
                drawPath(path, Color.Black, 0.022f * alpha, Stroke(width = step * 3.dp.toPx(), join = StrokeJoin.Round))
            }
        }
    }
    val fill = lerp(skin.fill, skin.openFill, islandRamp(drop.fall.value, 0f, 0.6f))
    each { path, blob, shift, alpha ->
        if (skin.rim.isNotEmpty()) {
            val from = Offset(blob.centerX - blob.width / 2f, blob.top) + shift
            val brush = Brush.linearGradient(
                colorStops = skin.rim.toTypedArray(),
                start = from,
                end = from + Offset(blob.width, blob.height)
            )
            drawPath(path, brush, alpha, Stroke(width = rimWidth, join = StrokeJoin.Round))
        }
        // Src zastępuje to, co pod spodem: przez szkło nie widać cienia, wnętrza obrysu ani kształtu z tyłu.
        drawPath(path, fill, alpha, blendMode = BlendMode.Src)
    }
    if (skin.sheen.alpha > 0f) {
        // Wspólny kawałek dostaje połysk tylko raz.
        val front = if (drop.fromBubble) shapes.bubble else shapes.pill
        each { path, blob, shift, alpha ->
            val top = blob.top + shift.y
            val brush = Brush.verticalGradient(listOf(skin.sheen, Color.Transparent), top, top + blob.height)
            if (path === front || front.isEmpty) drawPath(path, brush, alpha)
            else clipPath(front, ClipOp.Difference) { drawPath(path, brush, alpha) }
        }
    }
}

@Composable
internal fun IslandMorph(
    motion: IslandMotion,
    visible: Boolean,
    expanded: Boolean,
    hasBubble: Boolean,
    /** Karta pokazuje aktywność z małej bańki, więc z niej wyrasta i do niej wraca. */
    cardFromBubble: Boolean,
    pressed: Boolean,
    /** Aktywność w wyspie i na karcie jest ta sama: ikona przelatuje, zamiast się przenikać. */
    shareIcon: Boolean,
    pillHeight: Dp,
    skin: IslandSkin,
    pillDrag: () -> Offset,
    bubbleDrag: () -> Offset,
    pillGestures: Modifier,
    bubbleGestures: Modifier,
    compact: @Composable (iconModifier: Modifier) -> Unit,
    card: @Composable (iconModifier: Modifier) -> Unit,
    sharedIcon: @Composable (size: Dp) -> Unit,
    bubble: @Composable (iconModifier: Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(visible, expanded, hasBubble, cardFromBubble, motion.restart) {
        motion.run(visible, expanded, hasBubble, cardFromBubble)
    }
    val press by animateFloatAsState(
        if (pressed) 1.06f else 1f,
        spring(dampingRatio = 0.65f, stiffness = 320f),
        label = "islandPress"
    )
    if (!visible && motion.hidden) return

    val drop = motion.drop
    val shapes = remember { IslandShapes() }
    // Zmieniany w układzie, czytany w rysowaniu: treść pigułki może zmienić szerokość bez ruchu sprężyn.
    val redraw = remember { mutableIntStateOf(0) }
    val redrawCount = remember { intArrayOf(0) }
    val compactAnchor = remember { IslandIconAnchor() }
    val bubbleAnchor = remember { IslandIconAnchor() }
    val cardAnchor = remember { IslandIconAnchor() }
    val cardInTree = expanded || motion.cardVisible
    val iconFlies = cardInTree && !motion.cardSettled && shareIcon
    val invisible = Modifier.graphicsLayer { alpha = 0f }

    // [cover] to kształt z przodu: ikona bańki nie może wystawać na pigułkę, zza której się wysuwa.
    fun clipTo(index: Int, cover: () -> Path? = { null }, path: () -> Path): Modifier = Modifier.drawWithContent {
        redraw.intValue
        val origin = shapes.origins[index]
        translate(-origin.x, -origin.y) {
            clipPath(path()) {
                val content = { translate(origin.x, origin.y) { this@drawWithContent.drawContent() } }
                val front = cover()?.takeUnless { it.isEmpty }
                if (front == null) content() else clipPath(front, ClipOp.Difference) { content() }
            }
        }
    }

    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        motion.frame
                        alpha = islandMix(skin.opacity, max(skin.opacity, 0.98f), islandRamp(drop.fall.value, 0f, 0.6f))
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawBehind {
                        redraw.intValue
                        translate(top = BACKDROP_ABOVE.toPx()) { drawIsland(shapes, drop, skin) }
                    }
            )
            Box(modifier = bubbleGestures.then(clipTo(1, cover = { shapes.pill.takeUnless { drop.fromBubble } }) { shapes.bubble })) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            motion.frame
                            alpha = shapes.bubbleAlpha
                            scaleX = drop.bubbleScale
                            scaleY = drop.bubbleScale
                            // Środek kółka; niżej jest już tylko zapas na dotyk.
                            transformOrigin = TransformOrigin(0.5f, pillHeight / (pillHeight + ISLAND_TOUCH_BELOW) / 2f)
                        }
                        .then(bubbleAnchor.rootModifier)
                ) {
                    if (hasBubble || motion.bubbleVisible) {
                        // Karta wyrosła z bańki: jej ikona jest teraz w locie albo na karcie.
                        val away = cardInTree && (cardFromBubble || motion.fromBubble)
                        bubble(bubbleAnchor.iconModifier.then(if (away) invisible else Modifier))
                    }
                }
            }
            Box(modifier = pillGestures.then(clipTo(2) { shapes.pill })) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            motion.frame
                            alpha = drop.compactAlpha * shapes.pillAlpha
                            scaleX = press
                            scaleY = press
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                        .then(compactAnchor.rootModifier)
                ) {
                    if (!motion.cardSettled) {
                        val away = iconFlies && !motion.fromBubble
                        compact(compactAnchor.iconModifier.then(if (away) invisible else Modifier))
                    }
                }
            }
            Box(modifier = clipTo(3) { if (drop.fromBubble) shapes.bubble else shapes.pill }) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            motion.frame
                            alpha = drop.cardAlpha
                            // Treść rośnie razem z kartą, więc brzeg nie ucina napisów.
                            val body = if (drop.fromBubble) drop.bubbleBlob else drop.pill
                            val grown = if (size.width > 0f) (body.width / size.width).coerceIn(0.3f, 1f) else 1f
                            scaleX = grown
                            scaleY = grown
                            translationX = body.centerX - (shapes.origins[3].x + size.width / 2f)
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                        .then(cardAnchor.rootModifier)
                        .then(if (expanded) Modifier else Modifier.blockTouches())
                ) {
                    if (cardInTree) card(cardAnchor.iconModifier.then(if (iconFlies) invisible else Modifier))
                }
            }
            Box {
                if (iconFlies) sharedIcon(ISLAND_FLYING_ICON)
            }
        }
    ) { measurables, constraints ->
        motion.frame
        val pill = pillHeight.roundToPx()
        val touch = pill + ISLAND_TOUCH_BELOW.roundToPx()
        val cardWidth = (constraints.maxWidth - 20.dp.roundToPx()).coerceAtLeast(0)
        val compactPlaceable = measurables[2].measure(Constraints(maxWidth = cardWidth, minHeight = touch, maxHeight = touch))
        val bubblePlaceable = measurables[1].measure(Constraints.fixed(pill, touch))
        val cardPlaceable = measurables[3].measure(
            Constraints(minWidth = cardWidth, maxWidth = cardWidth, maxHeight = constraints.maxHeight)
        )
        val icon = measurables[4].measure(Constraints())

        val dimens = IslandDimens(
            dp = density,
            screenWidth = constraints.maxWidth.toFloat(),
            pillWidth = max(compactPlaceable.width, pill) * press,
            pillHeight = pill.toFloat(),
            cardWidth = cardWidth.toFloat(),
            cardHeight = max(cardPlaceable.height, pill).toFloat()
        )
        drop.layout(dimens)
        val body = drop.pill
        val bubbleBody = drop.bubbleBlob
        val limit = ISLAND_DISMISS_DISTANCE.toPx()
        // Karty nie da się odsunąć, więc przesunięcie dotyczy tylko zwiniętej wyspy.
        shapes.pillShift = if (cardInTree) Offset.Zero else pillDrag()
        shapes.bubbleShift = if (cardInTree) Offset.Zero else bubbleDrag()
        shapes.pillAlpha = drop.pillAlpha * (1f - (shapes.pillShift.getDistance() / limit).coerceIn(0f, 1f))
        shapes.bubbleAlpha = drop.bubbleAlpha * (1f - (shapes.bubbleShift.getDistance() / limit).coerceIn(0f, 1f))
        shapes.trace(shapes.pill, body, shapes.pillShift)
        shapes.trace(shapes.bubble, bubbleBody, shapes.bubbleShift)
        redraw.intValue = ++redrawCount[0]

        val above = BACKDROP_ABOVE.roundToPx()
        val shapeRoom = if (cardInTree) max(cardPlaceable.height, pill) + pill else pill
        val backdrop = measurables[0].measure(
            Constraints.fixed(constraints.maxWidth, above + shapeRoom + BACKDROP_BELOW.roundToPx())
        )

        val fall = drop.fall.value
        val open = drop.open.value
        // Ikona trzyma się lewej krawędzi kształtu i rośnie razem z nią.
        val source = if (drop.fromBubble) bubbleAnchor.bounds else compactAnchor.bounds
        val end = cardAnchor.bounds
        val start = source ?: end
        val carrier = if (drop.fromBubble) bubbleBody else body

        layout(constraints.maxWidth, if (cardInTree) max(cardPlaceable.height, touch) else touch) {
            fun put(index: Int, x: Int, y: Int, place: (Int, Int) -> Unit) {
                shapes.origins[index] = Offset(x.toFloat(), y.toFloat())
                place(x, y)
            }
            backdrop.place(0, -above)
            val bubbleX = (bubbleBody.centerX - pill / 2f + shapes.bubbleShift.x).roundToInt()
            put(1, bubbleX, shapes.bubbleShift.y.roundToInt()) { x, y -> bubblePlaceable.place(x, y) }
            val compactCenter = if (cardInTree) body.centerX else body.centerX + shapes.pillShift.x
            put(2, (compactCenter - compactPlaceable.width / 2f).roundToInt(), shapes.pillShift.y.roundToInt()) { x, y ->
                compactPlaceable.place(x, y)
            }
            val cardX = (constraints.maxWidth - cardPlaceable.width) / 2
            put(3, cardX, 0) { x, y -> cardPlaceable.place(x, y) }

            if (icon.width > 0 && start != null && end != null && carrier.isVisible) {
                val along = islandRamp(fall * 0.4f + open * 0.6f, 0f, 1f)
                val y = islandMix(start.center.y, end.center.y, islandRamp(fall, 0f, 1f))
                val inside = carrier.centerX - carrier.width / 2f + islandMix(start.center.x, end.center.x, along)
                val x = islandMix(inside, cardX + end.center.x, islandSmooth(open, 0.6f, 1f))
                // Rysowana w docelowym rozmiarze i pomniejszana, żeby okładka na karcie była ostra.
                val scale = islandMix(start.width, end.width, along) / icon.width
                icon.placeWithLayer(0, 0) {
                    translationX = x - icon.width * scale / 2f
                    translationY = y - icon.height * scale / 2f
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/** Karta zwija się jeszcze chwilę po decyzji: w tym czasie jej przyciski nie mogą zadziałać drugi raz. */
private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
