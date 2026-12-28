package app.nivert.launcher

import androidx.compose.runtime.staticCompositionLocalOf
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
    /** Czy po tej stronie, w którą jedziemy, jest zwykła strona pulpitu, a nie Dzisiaj albo Biblioteka. */
    private val beside: (offset: Float) -> Boolean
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
    fun slide(y: Float): Float = offset().let { if (inRows(it)) ((if (beside(it)) row(it, y) else ahead(it, y)) - it) * step() else 0f }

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

        /**
         * To samo obok Dzisiaj i Biblioteki, które jadą w całości. Rzędy są zawsze dalej od środka niż ich strona,
         * im niżej, tym dalej, więc nie wjeżdżają na sąsiednią.
         */
        fun ahead(offset: Float, y: Float): Float = (offset * (1f + 1.1f * y.coerceIn(0f, 1f))).coerceIn(-1f, 1f)
    }
}

/** Null = zwykły ruch: na podglądzie stron, w edycji i przy domyślnych animacjach. */
internal val LocalTileMotion = staticCompositionLocalOf<TileMotion?> { null }
