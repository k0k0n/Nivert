package app.nivert.launcher

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates

// Szkło jedzie po tapecie, a tapeta stoi. Każda karta z kopią tapety, która rysuje się razem ze swoją stroną albo oknem,
// bierze stąd swoje prawdziwe miejsce na ekranie. Inaczej kawałek tapety przykleja się do karty i jedzie razem z nią.

/**
 * Ruch okna, w którym leży karta. Wywołane przy rysowaniu odświeża szkło w każdej klatce, gdy okno jedzie za palcem:
 * samo przesunięcie warstwy niczego nie rysuje od nowa.
 */
internal val LocalGlassMoves = staticCompositionLocalOf<() -> Unit> { {} }

/** [origin] to lewy górny róg karty, a [screen] rozmiar ekranu. Oba w pikselach karty, a [scale] mówi, o ile karta jest na ekranie zmniejszona. */
internal class Spot(val origin: Offset, val screen: Size, val scale: Float)

@Stable
internal class CardOnScreen {
    private var at: LayoutCoordinates? = null
    private var moves by mutableIntStateOf(0)

    fun moved(to: LayoutCoordinates) {
        at = to
        moves++
    }

    /** Null, gdy karty jeszcze nie ma. */
    fun read(): Spot? {
        moves
        val card = at?.takeIf { it.isAttached && it.size.width > 0 } ?: return null
        val root = card.localToRoot(Offset.Zero)
        val scale = (card.localToRoot(Offset(card.size.width.toFloat(), 0f)) - root).getDistance() / card.size.width
        if (scale < 0.01f) return null
        val screen = card.findRootCoordinates().size
        return Spot(root / scale, Size(screen.width / scale, screen.height / scale), scale)
    }

    /** Miejsce karty w pikselach ekranu. */
    fun frame(): Rect? = read()?.let { spot -> at?.let { Rect(spot.origin * spot.scale, Size(it.size.width * spot.scale, it.size.height * spot.scale)) } }
}

/** Rysuje w pikselach całego ekranu, choć sama warstwa jest przesunięta i zmniejszona. */
internal inline fun DrawScope.onScreen(spot: Spot, crossinline draw: DrawScope.() -> Unit) {
    val root = spot.origin * spot.scale
    val screen = spot.screen * spot.scale
    scale(1f / spot.scale, pivot = Offset.Zero) {
        inset(-root.x, -root.y, size.width + root.x - screen.width, size.height + root.y - screen.height) { draw() }
    }
}
