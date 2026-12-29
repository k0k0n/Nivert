package app.nivert.launcher

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Ruch kafelków na jednej stronie pulpitu: kaskada przy zmianie strony i wejście po odblokowaniu.
 * Czytać tylko podczas rysowania, żeby ruch nie składał ekranu od nowa.
 */
internal class TileMotion(
    private val entrance: HomeEntrance,
    val width: () -> Float,
    val height: () -> Float,
    /** Gdzie jest strona: 0 na środku, 1 cała po prawej, -1 cała po lewej. */
    private val offset: () -> Float,
    /** O ile pikseli odjeżdża strona przy zmianie o jedną. */
    private val step: () -> Float,
    /** Dzisiaj i Biblioteka w domino: strona stoi w miejscu, a jadą same karty, bo jej brzeg ucinałby rzędy. */
    private val pinned: () -> Boolean = { false },
    private val spring: AccordionSpring? = null
) {
    /** Kaskada wynurza kafelki z dołu. W domino wstają, a w harmonijce rozjeżdżają się na boki. */
    val rise: Float get() = if (entrance.motion == HomeMotion.CASCADE) 1f else 0f

    val turns: Boolean get() = entrance.motion == HomeMotion.DOMINO
    private val folds: Boolean get() = entrance.motion == HomeMotion.ACCORDION

    /** Każdy kafelek ma własny ruch w bok, inny niż jego strona. */
    private fun apart(at: Float) = (turns || folds) && at != 0f && abs(at) < 1f && motionAllowed()

    private fun placed(at: Float, x: Float, y: Float) = if (folds) column(at, x) else row(at, y)

    /** O ile pikseli kafelek wyprzedza swoją stronę albo zostaje za nią: w domino rzędami, w harmonijce kolumnami. */
    fun slide(x: Float, y: Float): Float {
        val at = offset()
        val moved = if (apart(at)) (placed(at, x, y) - if (pinned()) 0f else at) * step() else 0f
        return moved - swing(x) * SWING * (1f + 1.2f * x) * width()
    }

    /** O ile pikseli cofnąć stronę, żeby stała w miejscu. */
    fun hold(): Float = offset().let { if (pinned() && apart(it)) -it * step() else 0f }

    /** Harmonijka: jak daleko od swojego miejsca jest kafelek, gdy pulpit dopiero się rozkłada od środka. */
    fun unfold(x: Float, risen: Float): Float =
        if (folds && risen < 1f) (0.5f - x) * width() * 0.9f * (1f - opened(risen)) else 0f

    private fun swing(x: Float): Float = if (folds && spring != null) spring.at(x) else 0f

    /** Kafelek w ruchu rozciąga się w bok i robi się niższy, jak guma. 0 = zwykły kształt. */
    fun stretch(x: Float): Float {
        if (!folds) return 0f
        val at = offset()
        return (if (apart(at)) pulled(at, x) else 0f) + 0.25f * abs(swing(x))
    }

    /** W domino kafelki lekko gasną z dala od swojego miejsca, więc w połowie ruchu nie ma tłoku. */
    fun faded(y: Float): Float = offset().let { if (turns && apart(it)) DOMINO_FADE * abs(row(it, y)) else 0f }

    /** Po odblokowaniu domino wstaje od dołu. */
    fun tilt(risen: Float): Float = if (turns) (1f - risen) * 80f else 0f

    /** Jak bardzo wynurzony jest kafelek o środku w ([x], [y]), w ułamkach strony. */
    fun risen(x: Float, y: Float): Float = entrance.reveal(x, y)

    /**
     * Kaskada: jak bardzo zniknął kafelek stojący na szerokości [x] swojej strony (0 lewy brzeg, 1 prawy).
     * Najpierw znika kolumna przy krawędzi, za którą strona wychodzi, a wchodząca wraca w odwrotnej kolejności.
     */
    fun gone(x: Float): Float = if (entrance.motion == HomeMotion.CASCADE && motionAllowed()) cascade(offset(), x) else 0f

    companion object {
        fun cascade(offset: Float, x: Float): Float {
            val side = (if (offset < 0f) x else 1f - x).coerceIn(0f, 1f)
            return (abs(offset) * 1.7f - 0.7f * side).coerceIn(0f, 1f)
        }

        /** Gdzie jest rząd na wysokości [y], gdy strona jest w [offset]. Dolne ruszają pierwsze, a obie strony trzymają odstęp. */
        fun row(offset: Float, y: Float): Float {
            val passed = if (offset < 0f) -offset else 1f - offset
            val late = (passed * 1.45f - 0.45f * (1f - y.coerceIn(0f, 1f))).coerceIn(0f, 1f)
            // Pół na pół ze stałą prędkością: rzędy trzymają wtedy prawie równy odstęp przez cały ruch.
            val moved = 0.5f * late + 0.5f * smooth(late)
            return if (offset < 0f) -moved else 1f - moved
        }

        /**
         * Jak daleko w swoim ruchu jest kolumna [x]. Obie strony to jeden rząd kolumn: pierwsza rusza ta, która
         * jest najdalej z przodu, więc odstępy najpierw rosną, a kafelki nigdy na siebie nie wjeżdżają.
         */
        private fun late(offset: Float, x: Float): Float {
            val passed = if (offset < 0f) -offset else 1f - offset
            val place = (x.coerceIn(0f, 1f) + if (offset < 0f) 0f else 1f) / 2f
            return (passed * 2.1f - 1.1f * place).coerceIn(0f, 1f)
        }

        /** Harmonijka: gdzie jest kolumna [x], gdy strona jest w [offset]. */
        fun column(offset: Float, x: Float): Float = smooth(late(offset, x)).let { if (offset < 0f) -it else 1f - it }

        fun pulled(offset: Float, x: Float): Float = sin(PI.toFloat() * late(offset, x)).coerceAtLeast(0f)

        /** Rozkładanie lekko przelatuje za cel i wraca. */
        fun opened(risen: Float): Float = risen + 1.9f * risen * risen * (1f - risen)

        const val STRETCH_X = 0.20f
        const val STRETCH_Y = 0.16f
        private const val DOMINO_FADE = 0.55f
        private const val SWING = 0.055f
    }
}

internal fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/**
 * Harmonijka po dojechaniu strony: kolumny przelatują kawałek za swoje miejsce i wracają, jedna po drugiej.
 * Liczy się tylko w trakcie ruchu i chwilę po nim, a gdy nic się nie rusza, nie ma żadnej pracy.
 */
@Stable
internal class AccordionSpring {
    private val times = FloatArray(SIZE)
    private val values = FloatArray(SIZE)
    private var newest = 0
    private var speed = 0f
    private var forward = true
    private var frame by mutableIntStateOf(0)

    /** Rusza się jeszcze cokolwiek, także kolumny z opóźnieniem. */
    var active by mutableStateOf(false)
        private set

    fun at(x: Float): Float {
        if (!active) return 0f
        frame
        val wanted = times[newest] - DELAY_MS * (if (forward) x else 1f - x).coerceIn(0f, 1f)
        for (back in 0 until SIZE) {
            val i = (newest - back + SIZE) % SIZE
            if (times[i] <= wanted) return values[i]
        }
        return 0f
    }

    /** Jedna klatka. [pages] to prędkość w stronach na sekundę, 0 gdy stronę trzyma palec. */
    fun step(ms: Float, pages: Float) {
        val dt = ms.coerceIn(0f, 32f) / 1000f
        if (abs(pages) > 0.05f) forward = pages > 0f
        val now = values[newest]
        speed += (pages * PUSH - now * PULL - speed * DAMP) * dt
        val next = (now + speed * dt).coerceIn(-1f, 1f)
        val time = times[newest] + dt * 1000f
        newest = (newest + 1) % SIZE
        times[newest] = time
        values[newest] = next
        active = true
        frame++
    }

    val calm: Boolean get() = abs(speed) < 0.06f && values.all { abs(it) < 0.006f }

    fun rest() {
        times.fill(0f)
        values.fill(0f)
        speed = 0f
        active = false
    }

    /** Pilnuje stron, dopóki wybrana jest harmonijka. */
    suspend fun follow(pager: PagerState) = coroutineScope {
        var held = false
        launch {
            pager.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) held = true
                if (it is DragInteraction.Stop || it is DragInteraction.Cancel) held = false
            }
        }
        try {
            snapshotFlow { pager.isScrollInProgress }.collect { moving ->
                if (!moving || !motionAllowed()) return@collect
                var last = withFrameNanos { it }
                var place = pager.currentPage + pager.currentPageOffsetFraction
                while (pager.isScrollInProgress || !calm) {
                    val now = withFrameNanos { it }
                    val at = pager.currentPage + pager.currentPageOffsetFraction
                    val ms = (now - last) / 1_000_000f
                    if (ms > 0f) step(ms, if (held) 0f else ((at - place) / ms * 1000f).coerceIn(-6f, 6f))
                    last = now
                    place = at
                }
                rest()
            }
        } finally {
            rest()
        }
    }

    private companion object {
        /** Klatek w pamięci: przy 120 Hz to ponad 0,3 s, a ostatnia kolumna spóźnia się o [DELAY_MS]. */
        const val SIZE = 40
        const val DELAY_MS = 130f
        const val PUSH = 60f
        const val PULL = 260f
        const val DAMP = 11f
    }
}

/** Null = zwykły ruch: na podglądzie stron, w edycji i przy domyślnych animacjach. */
internal val LocalTileMotion = staticCompositionLocalOf<TileMotion?> { null }

/**
 * Karta na Dzisiaj albo w Bibliotece: rusza się tak samo jak kafelek na pulpicie. [x] to środek karty w ułamku szerokości
 * strony, a wysokość bierze się z ekranu, bo te strony się przewijają.
 */
@Composable
internal fun MotionSlot(x: Float, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val motion = LocalTileMotion.current.takeIf { enabled }
    val pageFade = LocalRimFade.current
    val anchor = rememberLayoutAnchor()
    val half = remember { floatArrayOf(0f) }
    val y: () -> Float = remember(motion) {
        { (anchor.toRoot(Offset(0f, half[0]))?.y ?: 0f) / (motion?.height?.invoke() ?: 1f).coerceAtLeast(1f) }
    }
    val risen: () -> Float = remember(motion, x) { { motion?.risen(x, y()) ?: 1f } }
    val turn: () -> Offset = remember(motion, x) {
        if (motion?.turns != true) ({ Offset.Zero }) else ({ Offset(motion.tilt(risen()), 0f) })
    }
    val fade: () -> Float = remember(motion, pageFade, x) {
        if (motion == null) pageFade else ({ pageFade() * risen() * (1f - motion.gone(x)) * (1f - motion.faded(y())) })
    }
    Box(modifier.then(anchor.modifier), propagateMinConstraints = true) {
        Box(
            propagateMinConstraints = true,
            modifier = Modifier.graphicsLayer {
                half[0] = size.height / 2f
                if (motion == null) return@graphicsLayer
                val up = risen()
                val gone = motion.gone(x)
                val pull = motion.stretch(x)
                translationX = motion.slide(x, y()) + motion.unfold(x, up)
                translationY = ((1f - up) * motion.rise + 0.5f * gone) * TILE_RISE.toPx()
                rotationX = motion.tilt(up)
                cameraDistance = TURN_CAMERA
                val scale = (0.75f + 0.25f * up) * (1f - 0.55f * gone)
                scaleX = scale * (1f + TileMotion.STRETCH_X * pull)
                scaleY = scale * (1f - TileMotion.STRETCH_Y * pull)
                alpha = up * (1f - gone) * (1f - motion.faded(y()))
            }
        ) {
            CompositionLocalProvider(LocalRimFade provides fade, LocalRimTurn provides turn) { content() }
        }
    }
}
