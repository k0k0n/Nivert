package app.nivert.launcher

import android.view.View
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// Zestaw Kropla przy zmianie strony: strony stoją w miejscu, a spod palca rozlewa się woda, w której jest już następna.

/** Woda na tę klatkę. [low] to strona po lewej z dwóch, które teraz widać, a [entering] ta, która wchodzi. */
internal class Spill(val low: Int, val entering: Int, val grown: Float, val center: Offset, val radius: Float, val wave: Float, val phase: Float)

@Stable
internal class PageDrop(private val stage: StartStage, private val view: View) {
    private var last = Float.NaN
    private var low = -1
    private var fromRight = false
    private var touchY = 0.5f
    private var shaped: Spill? = null
    private val path = Path()

    /** Null, gdy strona stoi, wybrany jest inny zestaw albo palec niesie ikonę między stronami. */
    fun now(screen: Size): Spill? = with(stage) {
        val at = pagerState.currentPage + pagerState.currentPageOffsetFraction
        val moving = homeEntrance.motion == HomeMotion.DROP && !isEditMode && !dockDrag.active && motionAllowed()
        val left = floor(at).toInt()
        val passed = at - left
        if (!moving || passed < STILL || passed > 1f - STILL || screen.minDimension < 1f) {
            last = at
            low = -1
            return null
        }
        if (left != low) {
            // Strona i wysokość zapamiętane na cały ruch, żeby woda nie przeskoczyła, gdy palec zawróci.
            fromRight = if (last.isNaN()) pagerState.settledPage > left else last > at
            touchY = (dockDrag.pointer.y / screen.height).coerceIn(0.2f, 0.8f)
            low = left
        }
        last = at
        spill(left, passed, fromRight, touchY, screen)
    }

    fun screen(): Size = view.rootView.let { Size(it.width.toFloat(), it.height.toFloat()) }

    /** Kształt wody w pikselach ekranu. */
    fun shape(spill: Spill): Path {
        val before = shaped
        if (before == null || before.radius != spill.radius || before.center != spill.center || before.phase != spill.phase) {
            path.rewind()
            for (i in 0 until POINTS) {
                val angle = (i * 2.0 * PI / POINTS).toFloat()
                val r = spill.radius * swell(angle, spill.wave, spill.phase)
                val x = spill.center.x + cos(angle) * r
                val y = spill.center.y + sin(angle) * r
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            shaped = spill
        }
        return path
    }

    companion object {
        const val STILL = 0.002f
        private const val POINTS = 144

        /** Brzeg wody nie jest równym kołem. Ten sam wzór ma shader, który wygina pod nim obraz. */
        fun swell(angle: Float, wave: Float, phase: Float): Float =
            1f + wave * (0.60f * sin(angle * 3f + phase) + 0.40f * sin(angle * 5f - phase * 1.7f))

        fun spill(low: Int, passed: Float, fromRight: Boolean, touchY: Float, screen: Size): Spill {
            val done = ((if (fromRight) 1f - passed else passed) / 0.97f).coerceAtMost(1f)
            val center = Offset(if (fromRight) 0f else screen.width, screen.height * touchY)
            val wave = 0.11f * (1f - done)
            val reach = hypot(screen.width, maxOf(center.y, screen.height - center.y)) * 1.04f
            return Spill(low, if (fromRight) low else low + 1, done, center, reach * (0.35f * done + 0.65f * done * done), wave, done * 7f)
        }
    }
}

/** Która woda przycina szkło kart na tej stronie. */
internal class SpillCut(val page: () -> Int, val drop: PageDrop) {
    fun of(screen: Size): Spill? = drop.now(screen)?.takeIf { page() == it.low || page() == it.low + 1 }
    fun op(spill: Spill): ClipOp = if (page() == spill.entering) ClipOp.Intersect else ClipOp.Difference
}

internal val LocalSpillCut = staticCompositionLocalOf<SpillCut?> { null }

/** Widać tylko to, co jest w wodzie, albo tylko to, co obok niej. */
@Composable
internal fun Modifier.cutBySpill(cut: SpillCut?): Modifier {
    if (cut == null) return this
    val place = remember { LayoutAnchor() }
    return this.then(place.modifier).drawWithContent {
        val spill = cut.of(cut.drop.screen())
        val root = if (spill == null) null else place.toRoot(Offset.Zero)
        if (spill == null || root == null) drawContent() else translate(-root.x, -root.y) {
            clipPath(cut.drop.shape(spill), cut.op(spill)) { translate(root.x, root.y) { this@drawWithContent.drawContent() } }
        }
    }
}

/** Strona stoi w miejscu, choć lista stron jedzie. Wchodząca podpływa z bliska, a stara opada w głąb. */
@Composable
internal fun Modifier.underWater(stage: StartStage, page: Int, cut: SpillCut?): Modifier {
    if (cut == null) return this
    return graphicsLayer {
        val spill = cut.of(cut.drop.screen()) ?: return@graphicsLayer
        val info = stage.pagerState.layoutInfo
        val at = stage.pagerState.currentPage + stage.pagerState.currentPageOffsetFraction
        translationX = (at - page) * (info.pageSize + info.pageSpacing)
    }.cutBySpill(cut).graphicsLayer {
        val spill = cut.of(cut.drop.screen()) ?: return@graphicsLayer
        val left = 1f - spill.grown
        val zoom = if (page == spill.entering) 1f + 0.12f * left * left else 1f - 0.10f * spill.grown
        scaleX = zoom
        scaleY = zoom
    }
}
