package app.nivert.launcher

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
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
