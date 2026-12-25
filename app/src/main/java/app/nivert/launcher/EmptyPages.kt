package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

// Strona, z której zniknęła ostatnia rzecz, znika sama. Czeka, aż ktoś skończy układać pulpit.

private const val EMPTY_PAGE_REST_MS = 350L

/**
 * Stałe nazwy stron. Numer strony spada, gdy zniknie któraś przed nią, a nazwa zostaje,
 * więc widżety na niej nie składają się od nowa i nie mrugają.
 */
internal class PageNames {
    private var names by mutableStateOf(emptyList<Int>())
    private var dropped = 0

    operator fun get(page: Int): Int = names.getOrElse(page) { it + dropped }

    fun drop(gone: Collection<Int>, pageCount: Int) {
        names = (0 until maxOf(pageCount, names.size)).filter { it !in gone }.map { get(it) }
        dropped += gone.size
    }
}

/** Nikt nie układa pulpitu, nic go nie zasłania i nie ma już czego cofać. */
private fun StartStage.isHomeAtRest(): Boolean =
    !fingerOnScreen && !isLoading && !isEditMode && !isTodayEditMode && !dockDrag.anyDragging &&
        homeRemoval == null && pendingNativeWidget == null && !anyOverlayOpen

@Composable
internal fun StartStage.DropEmptyPages() {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(keptPage) {
        val kept = keptPage ?: return@LaunchedEffect
        var visited = false
        // Biblioteka i Widok Dzisiaj się nie liczą: tam idzie się po coś, co ma trafić na nową stronę.
        snapshotFlow { visibleHomePages.getOrNull(pagerState.settledPage - 1) to state.items.any { it.page == kept } }
            .first { (page, used) ->
                if (page == kept) visited = true
                used || (visited && page != null && page != kept)
            }
        if (keptPage == kept) keptPage = null // Mogła w tej samej chwili dostać nowy numer.
    }
    LaunchedEffect(lifecycle) {
        snapshotFlow { if (isHomeAtRest()) TileGridEngine.emptyPages(state) - setOfNotNull(keptPage) else emptyList() }
            .collectLatest { gone ->
                if (gone.isEmpty()) return@collectLatest
                delay(EMPTY_PAGE_REST_MS)
                snapshotFlow { pagerState.isScrollInProgress }.first { !it }
                val refuge = refugeFrom(gone)
                if (refuge != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    pagerState.animateScrollToPage(refuge)
                }
                dropPages(gone)
            }
    }
}

/** Najbliższa strona, która zostaje, najpierw w lewo. Null, gdy oglądana strona nie znika albo nie ma dokąd pójść. */
private fun StartStage.refugeFrom(gone: List<Int>): Int? {
    val at = pagerState.currentPage - 1
    if (visibleHomePages.getOrNull(at) !in gone) return null
    val stays = visibleHomePages.indices.filter { visibleHomePages[it] !in gone }
    return (stays.lastOrNull { it < at } ?: stays.firstOrNull())?.plus(1)
}

/** Zdejmuje puste strony tak, żeby na ekranie została ta sama strona co przed chwilą. */
private fun StartStage.dropPages(pages: List<Int>) {
    val gone = TileGridEngine.emptyPages(state).filter { it in pages }
    if (gone.isEmpty()) return
    val at = refugeFrom(gone) ?: pagerState.currentPage
    val seen = visibleHomePages.getOrNull(at - 1)
    val onLibrary = at >= appLibraryPageIndex
    fun moved(page: Int) = page - gone.count { it < page }

    pageNames.drop(gone, state.pageCount)
    updateState(TileGridEngine.dropEmptyPages(state, gone))
    keptPage = keptPage?.let(::moved)
    pagerState.requestScrollToPage(
        when {
            at == 0 -> 0
            onLibrary -> appLibraryPageIndex
            else -> visibleHomePages.indexOf(seen?.let(::moved)).coerceAtLeast(0) + 1
        }
    )
}
