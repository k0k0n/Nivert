package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Postęp wypływania menu: 0 = kropla na ikonie, 1 = całe menu. Null w motywach, które otwierają je po staremu. */
internal val LocalMenuFlow = compositionLocalOf<State<Float>?> { null }

/** Geometria kropli, z której robi się menu. Bez Compose UI, żeby dało się ją sprawdzić testem. */
internal object MenuFlowRules {
    private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** Kropla najpierw rozlewa się na boki w nagłówek, a dopiero potem spływa w dół listą. */
    fun sideways(p: Float): Float = smooth(p / 0.62f)
    fun down(p: Float): Float = smooth((p - 0.12f) / 0.88f)

    /** Pod koniec ruchu lista odrywa się od nagłówka. */
    fun split(p: Float): Float = smooth((p - 0.6f) / 0.4f)

    /** Jak daleko dojechała pozycja, która stoi [down] wysokości listy od góry. */
    fun arrived(p: Float, down: Float): Float = smooth((p - 0.34f - 0.34f * down.coerceIn(0f, 1f)) / 0.32f)

    fun shape(p: Float, drop: Rect, full: Size): Rect {
        val x = sideways(p)
        val y = down(p)
        return Rect(
            drop.left * (1f - x),
            drop.top * (1f - x),
            drop.right + (full.width - drop.right) * x,
            drop.bottom + (full.height - drop.bottom) * y
        )
    }

    /**
     * Sama ikona w dotkniętym polu, gdy nie znamy jej dokładnie: w wierszu listy stoi po lewej,
     * w polu z podpisem u góry, a w pozostałych na środku.
     */
    fun iconIn(slot: Rect): Rect {
        val side = minOf(slot.width, slot.height)
        val center = when {
            slot.width > slot.height * 2.2f -> Offset(slot.left + side / 2f, slot.center.y)
            slot.height > slot.width * 1.12f -> Offset(slot.center.x, slot.top + side * 0.46f)
            else -> slot.center
        }
        val half = side * 0.35f
        return Rect(center.x - half, center.y - half, center.x + half, center.y + half)
    }
}

/**
 * Menu wypływa z przytrzymanej ikony i do niej wraca. Ikona w nagłówku startuje dokładnie na tej z pulpitu,
 * a dookoła niej rozlewa się szkło. Gotowe menu nie ma żadnej warstwy ani przycięcia.
 */
@Stable
internal class MenuFlow(private val progress: State<Float>, private val from: Rect?, private val isIcon: Boolean, private val iconSide: Float) {
    private var menu: LayoutCoordinates? = null
    private var top by mutableStateOf(Offset.Zero)
    private var drop by mutableStateOf<Rect?>(null)
    private val path = Path()

    /** Nagłówek i lista przejmują szkło, gdy kropla się rozdziela. */
    val settled: Float get() = MenuFlowRules.split(progress.value)

    /** Szkło kropli, zanim rozdzieli się na nagłówek i listę. */
    fun glass(): HomeGlass? {
        val p = progress.value
        val base = menu?.takeIf { it.isAttached } ?: return null
        val press = minOf(MenuFlowRules.sideways(p) * 3f, 1f - MenuFlowRules.split(p))
        if (press <= 0.01f) return null
        val full = Size(base.size.width.toFloat(), base.size.height.toFloat())
        val r = MenuFlowRules.shape(p, start(full, iconSide), full)
        val shown = Rect(base.localToRoot(r.topLeft), base.localToRoot(r.bottomRight))
        if (r.width <= 1f || shown.width <= 1f) return null
        return HomeGlass(shown, corner(r, p, iconSide / 48f) * shown.width / r.width, press)
    }

    /** Kropla na ekranie w tej chwili. Null, gdy menu jest już całe. */
    fun visible(): Rect? {
        val p = progress.value
        if (p >= 0.999f) return null
        val base = menu?.takeIf { it.isAttached } ?: return null
        val full = Size(base.size.width.toFloat(), base.size.height.toFloat())
        val r = MenuFlowRules.shape(p, start(full, iconSide), full)
        return Rect(base.localToRoot(r.topLeft), base.localToRoot(r.bottomRight))
    }

    /** Ikona nagłówka, czyli miejsce, z którego rośnie kropla. */
    val iconModifier: Modifier = Modifier.onPlaced { icon ->
        val base = menu?.takeIf { it.isAttached } ?: return@onPlaced
        drop = base.localBoundingBoxOf(icon, clipBounds = false)
    }

    /** Karta z listą odrywa się od nagłówka jak druga kropla. */
    val listModifier: Modifier = Modifier.graphicsLayer {
        translationY = -10.dp.toPx() * (1f - MenuFlowRules.split(progress.value))
    }

    private fun start(size: Size, side: Float): Rect =
        drop ?: Rect(Offset(size.width / 2f - side / 2f, 14f), Size(side, side))

    fun modifier(rim: Brush): Modifier = Modifier
        .onPlaced { at ->
            top = at.positionInRoot()
        }
        .graphicsLayer {
            val p = progress.value
            if (p == 1f || size.width <= 0f) return@graphicsLayer
            val icon = start(size, 48.dp.toPx())
            if (p > 1f) {
                // Sprężyna przeskakuje cel: całe menu na chwilę rośnie z miejsca, z którego wypłynęło.
                transformOrigin = TransformOrigin((icon.center.x / size.width).coerceIn(0f, 1f), (icon.center.y / size.height).coerceIn(0f, 1f))
                scaleX = 1f + (p - 1f) * OVERSHOOT
                scaleY = scaleX
                return@graphicsLayer
            }
            val target = from ?: return@graphicsLayer
            transformOrigin = TransformOrigin(icon.center.x / size.width, icon.center.y / size.height)
            val rest = top + icon.center
            // Ten sam rytm co kształt, więc kropla nigdy nie wychodzi dalej niż ikona i gotowe menu.
            translationX = (target.center.x - rest.x) * (1f - MenuFlowRules.sideways(p))
            translationY = (target.center.y - rest.y) * (1f - MenuFlowRules.down(p))
            if (isIcon) {
                val s = 1f + ((target.width / icon.width).coerceIn(0.7f, 1.6f) - 1f) * (1f - MenuFlowRules.sideways(p))
                scaleX = s
                scaleY = s
            }
        }
        .drawWithContent {
            val p = progress.value
            if (p >= 0.999f) {
                drawContent()
                return@drawWithContent
            }
            val r = MenuFlowRules.shape(p, start(size, 48.dp.toPx()), size)
            val corner = corner(r, p, 1.dp.toPx())
            path.rewind()
            path.addRoundRect(RoundRect(r, CornerRadius(corner)))
            clipPath(path) { this@drawWithContent.drawContent() }
            val line = 1.25.dp.toPx()
            drawRoundRect(
                rim, r.topLeft + Offset(line / 2f, line / 2f), Size(r.width - line, r.height - line),
                CornerRadius(corner), style = Stroke(line), alpha = (1f - MenuFlowRules.split(p) * 5f).coerceIn(0f, 1f)
            )
        }
        // Pod warstwami, żeby położenie ikony nie zawierało trwającego ruchu.
        .onPlaced { menu = it }

    private fun corner(r: Rect, p: Float, dp: Float): Float =
        minOf((16f + 9f * p.coerceIn(0f, 1f)) * dp, r.width / 2f, r.height / 2f)
}

private const val OVERSHOOT = 0.45f

/** Pozycje listy dojeżdżają jedna po drugiej, od góry. Gotowe menu stoi bez ruchu. */
@Composable
internal fun Modifier.arrivesInMenu(): Modifier {
    val flow = LocalMenuFlow.current ?: return this
    val top = remember { floatArrayOf(0f) }
    return onPlaced { top[0] = it.positionInParent().y }.graphicsLayer {
        val come = MenuFlowRules.arrived(flow.value, top[0] / 400.dp.toPx())
        translationY = (1f - come) * 26.dp.toPx()
        alpha = come
    }
}

@Composable
internal fun rememberMenuFlow(config: HapticMenuConfig): MenuFlow? {
    val progress = LocalMenuFlow.current ?: return null
    val isIcon = config.app != null || config.folderApps.isNotEmpty()
    val iconSide = with(LocalDensity.current) { 48.dp.toPx() }
    return remember(progress, config.anchorBounds, isIcon, iconSide) {
        val slot = config.anchorBounds
        val icon = when {
            slot == null -> null
            isIcon -> AppReturnTargets.iconIn(slot) ?: MenuFlowRules.iconIn(slot)
            else -> slot
        }
        MenuFlow(progress, icon, isIcon, iconSide)
    }
}
