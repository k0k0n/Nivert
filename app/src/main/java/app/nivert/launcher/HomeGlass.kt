package app.nivert.launcher

import android.graphics.RenderEffect as AndroidEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

// Szklane okna nad pulpitem: wyszukiwarka, rozwinięta wyspa i okna z [windowGlass]. Każde wygina pulpit tylko na swoim brzegu,
// a samo szkło stoi spokojnie. Pulpit ma zawsze jeden efekt, w którym mieszczą się najwyżej trzy szkła.

/**
 * Szkło w tej chwili: [rect] i [corner] w pikselach ekranu, [press] to siła wygięcia 0..1.
 * [clear] to okno przejrzyste: pulpit jest pod nim mniej rozmyty, a brzeg grubszy i jaśniejszy.
 */
internal class HomeGlass(val rect: Rect, val corner: Float, val press: Float, val clear: Boolean = true)

/** Pod przejrzystym oknem zostaje tyle rozmycia pulpitu. Przy pełnym rozmyciu nie ma już czego wyginać. */
private const val CLEAR_BLUR = 0.62f

/** Miejsce okna, które samo jeździ po ekranie, a pulpit ma za nim nadążać. */
@Stable
internal class GlassPane {
    private var place: LayoutCoordinates? = null

    // Każdy zapis odświeża pulpit, także gdy okno tylko się przesunęło i ma ten sam rozmiar.
    private var shape by mutableStateOf<RoundRect?>(null, neverEqualPolicy())

    /** Dla zwykłej karty: szkłem jest cały element. */
    fun card(cornerPx: Float): Modifier = Modifier.onGloballyPositioned {
        place = it
        shape = RoundRect(0f, 0f, it.size.width.toFloat(), it.size.height.toFloat(), CornerRadius(cornerPx))
    }

    /** [within] to widoczna część okna na ekranie: szkło nie może wystawać poza przyciętą treść. */
    fun glass(press: Float, clear: Boolean = true, within: Rect? = null): HomeGlass? {
        val local = shape ?: return null
        if (press <= 0.01f) return null
        val at = place?.takeIf { it.isAttached } ?: return null
        val whole = Rect(at.localToRoot(Offset(local.left, local.top)), at.localToRoot(Offset(local.right, local.bottom)))
        val rect = if (within == null) whole else whole.intersect(within)
        if (local.width <= 1f || rect.width <= 1f || rect.height <= 1f) return null
        val corner = minOf(local.topLeftCornerRadius.x * whole.width / local.width, rect.minDimension / 2f)
        return HomeGlass(rect, corner, press.coerceAtMost(1f), clear)
    }
}

/** Efekt pulpitu: zwykłe rozmycie, a pod oknami także wygięcie na brzegu szkła. Bez okna nie płaci za soczewkę. */
internal fun GraphicsLayerScope.homeEffect(blurPx: Float, scale: Float, glasses: List<HomeGlass>): RenderEffect? {
    val lens = if (glasses.isNotEmpty() && lensSupported()) WindowLens.shader else null
    val clear = if (lens == null) 0f else glasses.maxOf { if (it.clear) it.press else 0f }
    val radius = blurPx * (1f - (1f - CLEAR_BLUR) * clear)
    val blur = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
    if (lens == null || !lensSupported()) return blur
    lens.setFloatUniform("dp", density)
    lens.setFloatUniform("light", if (ActiveTheme.hasDarkInkGlass) 1f else 0f)
    repeat(WindowPanes.MAX) { i ->
        val g = glasses.getOrNull(i)
        val r = g?.let { SearchFlowRules.inHome(it.rect, size, scale) } ?: Rect.Zero
        val half = minOf(r.width, r.height) / 2f
        lens.setFloatUniform("g$i", r.center.x, r.center.y, r.width / 2f, r.height / 2f)
        lens.setFloatUniform(
            "k$i",
            if (g == null) 0f else (g.corner / scale).coerceIn(1f, half.coerceAtLeast(1f)),
            if (g == null) 0f else (if (g.clear) 40.dp else 20.dp).toPx() * g.press,
            if (g?.clear == true) 0.8f * g.press else 0f,
            g?.press ?: 0f
        )
    }
    val glass = AndroidEffect.createRuntimeShaderEffect(lens, "content")
    return (if (blur == null) glass else AndroidEffect.createChainEffect(glass, blur.asAndroidRenderEffect())).asComposeRenderEffect()
}
