package app.nivert.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs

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
    private val pinned: () -> Boolean = { false }
) {
    /** W kropli ikony wypływają z bliska, a w kaskadzie jadą z głębi. */
    val rise: Float get() = when (entrance.motion) {
        HomeMotion.DROP -> -0.25f
        HomeMotion.DOMINO -> 0f
        else -> 1f
    }

    val turns: Boolean get() = entrance.motion == HomeMotion.DOMINO

    private fun inRows(at: Float) = turns && at != 0f && abs(at) < 1f && motionAllowed()

    /** Domino: rzędy jadą jeden po drugim. O ile pikseli kafelek wyprzedza swoją stronę albo zostaje za nią. */
    fun slide(y: Float): Float = offset().let { if (inRows(it)) (row(it, y) - if (pinned()) 0f else it) * step() else 0f }

    /** O ile pikseli cofnąć stronę, żeby stała w miejscu. */
    fun hold(): Float = offset().let { if (pinned() && inRows(it)) -it * step() else 0f }

    /** Po odblokowaniu domino wstaje od dołu. */
    fun tilt(risen: Float): Float = if (turns) (1f - risen) * 80f else 0f

    /** Jak bardzo wynurzony jest kafelek o środku w ([x], [y]), w ułamkach strony. */
    fun risen(x: Float, y: Float): Float = entrance.reveal(x, y, height() / width().coerceAtLeast(1f))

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
            val late = (passed * 1.55f - 0.55f * (1f - y.coerceIn(0f, 1f))).coerceIn(0f, 1f)
            val moved = late * late * (3f - 2f * late)
            return if (offset < 0f) -moved else 1f - moved
        }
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
        if (motion == null) pageFade else ({ pageFade() * risen() * (1f - motion.gone(x)) })
    }
    Box(modifier.then(anchor.modifier), propagateMinConstraints = true) {
        Box(
            propagateMinConstraints = true,
            modifier = Modifier.graphicsLayer {
                half[0] = size.height / 2f
                if (motion == null) return@graphicsLayer
                val up = risen()
                val gone = motion.gone(x)
                translationX = motion.slide(y())
                translationY = ((1f - up) * motion.rise + 0.5f * gone) * TILE_RISE.toPx()
                rotationX = motion.tilt(up)
                cameraDistance = TURN_CAMERA
                scaleX = (0.75f + 0.25f * up) * (1f - 0.55f * gone)
                scaleY = scaleX
                alpha = up * (1f - gone)
            }
        ) {
            CompositionLocalProvider(LocalRimFade provides fade, LocalRimTurn provides turn) { content() }
        }
    }
}
