package app.nivert.launcher

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Czy strona stoi dokładnie na swoim miejscu. Tolerancja to ułamek piksela z zaokrągleń. */
internal val PagerState.isAligned: Boolean get() = abs(currentPageOffsetFraction) < 0.002f

/**
 * Dosuwa stronę, która została w pół drogi, bo coś przerwało przewijanie z kodu.
 * Przewijanie palcem kończy się samo, a trzymanie palca liczy się jako trwający ruch.
 */
@Composable
internal fun KeepPagerAligned(pagerState: PagerState) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(pagerState) {
        snapshotFlow { !pagerState.isScrollInProgress && !pagerState.isAligned }.collectLatest { stuck ->
            if (stuck) {
                delay(100L)
                // Osobno, bo start animacji zmienia obserwowany stan i przerwałby sam siebie.
                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage) }
            }
        }
    }
}

/** Ile pikseli zostało do ostatniej strony. */
internal val PagerState.leftToLastPage: Float
    get() = (pageCount - 1 - currentPage - currentPageOffsetFraction) * (layoutInfo.pageSize + layoutInfo.pageSpacing)

/** Ile z ruchu palca [move] trzeba zatrzymać, żeby strony nie minęły ostatniej. Do przejechania zostało [left] pikseli. */
internal fun pastLastPage(move: Float, left: Float): Float = (move + left.coerceAtLeast(0f)).coerceAtMost(0f)

/**
 * Strony kończą się na ostatniej. Compose dolicza za nią odstęp między stronami: palec odciągał ekran o te kilkanaście
 * punktów, układ cofał go na miejsce i tak w kółko, więc ekran drgał przez cały ruch. Na pulpicie zajmuje się tym
 * [EdgePull], a ta wersja jest dla ruchu zaczętego poza stronami.
 */
@Composable
internal fun Modifier.stopAtLastPage(pagerState: PagerState): Modifier {
    val connection = remember(pagerState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.x >= 0f) return Offset.Zero
                return Offset(pastLastPage(available.x, pagerState.leftToLastPage), 0f)
            }
        }
    }
    return nestedScroll(connection)
}
