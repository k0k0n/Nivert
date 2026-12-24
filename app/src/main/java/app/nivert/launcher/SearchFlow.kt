package app.nivert.launcher

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

internal object SearchFlowRules {
    /** Status bar i odstęp nad kartą, żeby schowana nie wystawała. */
    private const val ABOVE = 72f

    /** Ile karta jest jeszcze nad swoim miejscem, w tej samej jednostce co [height]. */
    fun above(p: Float, height: Float, density: Float): Float = -(height + ABOVE * density) * (1f - p)

    /** Gasnąca karta znika, zanim pulpit się wyostrzy, żeby jej ikony nie mieszały się z ikonami pod spodem. */
    fun fadeAlpha(p: Float): Float = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)

    /** Tyle spokoju na pulpicie, zanim okno zacznie się przygotowywać. Mieści się w tym animacja powrotu z aplikacji. */
    const val QUIET_MS = 900L

    enum class Preparation { IN_USE, WAIT, QUIET }

    fun preparation(onScreen: Boolean, busy: Boolean): Preparation = when {
        onScreen -> Preparation.IN_USE
        busy -> Preparation.WAIT
        else -> Preparation.QUIET
    }

    /** Miejsce szkła w warstwie pulpitu, która jest pomniejszona względem środka ekranu. */
    fun inHome(glass: Rect, home: Size, scale: Float): Rect {
        if (scale <= 0f) return glass
        fun x(v: Float) = home.width / 2f + (v - home.width / 2f) / scale
        fun y(v: Float) = home.height / 2f + (v - home.height / 2f) / scale
        return Rect(x(glass.left), y(glass.top), x(glass.right), y(glass.bottom))
    }
}

/**
 * Wyszukiwarka zjeżdżająca z góry za palcem. Sama karta nie zmienia kształtu ani się nie kołysze:
 * w Płynnym szkle tylko pulpit lekko wygina się pod jej brzegiem.
 */
@Stable
internal class SearchFlow(private val pull: SearchPull) {
    private var card: LayoutCoordinates? = null
    private var cardSize by mutableStateOf(Size.Zero)

    val cardModifier: Modifier = Modifier
        .onGloballyPositioned {
            card = it
            cardSize = Size(it.size.width.toFloat(), it.size.height.toFloat())
        }
        .graphicsLayer {
            // Zamknięta przeciągnięciem w dół znika w miejscu.
            if (pull.fading) alpha = SearchFlowRules.fadeAlpha(pull.progress)
            else translationY = SearchFlowRules.above(pull.progress, size.height, density)
        }

    /** Karta na ekranie, a null, gdy wyszukiwarki nie widać. */
    fun glass(density: Density): HomeGlass? = with(density) {
        val shown = pull.progress
        if (shown <= 0.01f || cardSize.minDimension <= 0f) return null
        val at = card?.takeIf { it.isAttached } ?: return null
        val shift = if (pull.fading) 0f else SearchFlowRules.above(shown, cardSize.height, this.density)
        val rect = Rect(at.localToRoot(Offset.Zero), at.localToRoot(Offset(cardSize.width, cardSize.height))).translate(0f, shift)
        if (rect.bottom <= 0f) return null
        HomeGlass(rect, corner = 28.dp.toPx(), press = if (pull.fading) SearchFlowRules.fadeAlpha(shown) else 1f, clear = false)
    }
}
