package app.nivert.launcher

import android.graphics.ColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Brzeg kropli na kartach i przyciskach, które leżą w oknie albo na przewijanej liście: w Ustawieniach i w edycji
// Biblioteki. Wygina się wąski pas przy krawędzi. W oknie także środek karty jest z ostrej tapety: rozmyty gryzł się
// z ostrym brzegiem. Wszystkie karty rysuje jedna warstwa pod treścią, a gdy nic się nie rusza, nic nie jest rysowane od nowa.

/** Na tyle wąski, żeby kończył się przed ikonami i tekstem wierszy (16 dp od krawędzi). */
private val DROP_DEPTH = 14.dp

/** Gdzie karty zgłaszają swój brzeg. Null = zwykła obwódka. */
internal val LocalGlassDrops = staticCompositionLocalOf<GlassDrops?> { null }

/** [inWindow] = karty w oknie, gdzie także ich środek jest kopią tapety. */
@Stable
internal class GlassDrops(private val pen: RimPen, veil: Color, private val inWindow: Boolean, private val moves: () -> Unit) {
    val rims = WallpaperRims()
    private val host = CardOnScreen()

    /** Brzeg ma ton okna. Bez tego jasna tapeta świeciłaby wokół ciemnych kart. */
    private val tone: ColorFilter = PorterDuffColorFilter(veil.toArgb(), PorterDuff.Mode.SRC_ATOP)

    /** Warstwa z brzegami. Ma stać pod treścią, ale nad przewijaniem. */
    fun under(modifier: Modifier): Modifier = modifier
        .onGloballyPositioned { host.moved(it) }
        .drawBehind {
            moves()
            val at = host.read() ?: return@drawBehind
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
            val shown = Rect(at.origin * at.scale, size * at.scale)
            clipRect {
                onScreen(at) { rims.draw(this, pen, pen.takeIf { inWindow }, 1f, if (inWindow) 1f else 0f, tone, shown) }
            }
        }
}

/** Null, gdy nie ma czego wyginać: inny motyw, tapeta systemowa albo starszy telefon. */
@Composable
private fun rememberGlassDrops(veil: Color, inWindow: Boolean): GlassDrops? {
    val pen = LocalWallpaperRims.current?.let { if (inWindow) it.windowPen else it.pagePen }
    val moves = LocalGlassMoves.current
    return remember(pen, veil, inWindow, moves) { pen?.let { GlassDrops(it, veil, inWindow, moves) } }
}

/** Treść z brzegami kropli. Modyfikator podany do [content] zakłada się tam, gdzie mają być rysowane. */
@Composable
internal fun WithGlassDrops(veil: Color, inWindow: Boolean, content: @Composable (Modifier) -> Unit) {
    val drops = rememberGlassDrops(veil, inWindow)
    CompositionLocalProvider(LocalGlassDrops provides drops) { content(drops?.under(Modifier) ?: Modifier) }
}

/** Karta albo przycisk z brzegiem kropli. Dla kółka i pigułki wystarczy duży [corner], bo i tak jest przycinany. */
@Composable
internal fun Modifier.glassDrop(corner: Dp, depth: Dp = DROP_DEPTH, layer: Int = 0): Modifier =
    wallpaperRim(corner, depth = depth, layer = layer, water = true, rims = LocalGlassDrops.current?.rims)

/** Rogi przycisku, który ma być okrągły. */
internal val ROUND = 100.dp
