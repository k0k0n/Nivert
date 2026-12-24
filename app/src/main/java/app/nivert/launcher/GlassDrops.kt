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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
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

/** Miejsce okna na ekranie. Liczone od samego okna, a nie od ekranu, więc wysuwanie i podstrony go nie zmieniają. */
@Stable
internal class DropFrame(val inWindow: Boolean) {
    var window: LayoutCoordinates? = null
    /** Obszar stron. Sama strona wjeżdża z boku, a szkło ma od razu pokazywać to, co będzie pod nim na końcu. */
    var area: LayoutCoordinates? = null
}

@Stable
internal class GlassDrops(private val pen: RimPen, veil: Color, private val frame: DropFrame, private val onPage: Boolean) {
    val rims = WallpaperRims()
    private var host: LayoutCoordinates? = null

    /** Brzeg ma ton okna. Bez tego jasna tapeta świeciłaby wokół ciemnych kart. */
    private val tone: ColorFilter = PorterDuffColorFilter(veil.toArgb(), PorterDuff.Mode.SRC_ATOP)

    /** Warstwa z brzegami. Ma stać pod treścią, ale nad przewijaniem. */
    fun under(modifier: Modifier): Modifier = modifier
        .onGloballyPositioned { host = it; rims.moved() }
        .drawBehind {
            val at = host?.takeIf { it.isAttached } ?: return@drawBehind
            val window = frame.window?.takeIf { it.isAttached } ?: return@drawBehind
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
            val from = window.localPositionOf(frame.area?.takeIf { onPage && it.isAttached } ?: at, Offset.Zero)
            val shown = Rect(from, size)
            clipRect {
                inset(-from.x, -from.y, size.width + from.x - window.size.width, size.height + from.y - window.size.height) {
                    rims.draw(this, pen, pen.takeIf { frame.inWindow }, 1f, if (frame.inWindow) 1f else 0f, tone, shown) { card -> at.localBoundingBoxOf(card, clipBounds = false).translate(from) }
                }
            }
        }
}

/** Null, gdy nie ma czego wyginać: inny motyw, tapeta systemowa albo starszy telefon. */
@Composable
private fun rememberGlassDrops(veil: Color, frame: DropFrame, onPage: Boolean): GlassDrops? {
    val pen = LocalWallpaperRims.current?.let { if (frame.inWindow) it.windowPen else it.pagePen }
    return remember(pen, veil, frame, onPage) { pen?.let { GlassDrops(it, veil, frame, onPage) } }
}

/** Treść z brzegami kropli. Modyfikator podany do [content] zakłada się tam, gdzie mają być rysowane. [onPage] = treść jeździ razem ze stroną. */
@Composable
internal fun WithGlassDrops(veil: Color, frame: DropFrame, onPage: Boolean = false, content: @Composable (Modifier) -> Unit) {
    val drops = rememberGlassDrops(veil, frame, onPage)
    CompositionLocalProvider(LocalGlassDrops provides drops) { content(drops?.under(Modifier) ?: Modifier) }
}

/** Karta albo przycisk z brzegiem kropli. Dla kółka i pigułki wystarczy duży [corner], bo i tak jest przycinany. */
@Composable
internal fun Modifier.glassDrop(corner: Dp, depth: Dp = DROP_DEPTH, layer: Int = 0): Modifier =
    wallpaperRim(corner, depth = depth, layer = layer, water = true, rims = LocalGlassDrops.current?.rims)

/** Rogi przycisku, który ma być okrągły. */
internal val ROUND = 100.dp
