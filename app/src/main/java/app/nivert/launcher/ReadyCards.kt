package app.nivert.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchScope
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.layout.PrefetchRequest
import androidx.compose.foundation.lazy.layout.PrefetchRequestScope
import androidx.compose.foundation.lazy.layout.PrefetchScheduler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LocalPinnableContainer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Karty Biblioteki składają się wszystkie w chwili spokoju, a nie w klatce, w której wjeżdżają na ekran.
 * Rząd to kilkanaście ikon, więc składany w trakcie przewijania szarpał. Kart jest kilkanaście, nie setki.
 *
 * Własna kolejka, bo systemowa pomija elementy cięższe niż jedna klatka i ponawia próby bez końca.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class ReadyCards : LazyGridPrefetchStrategy, PrefetchScheduler {
    private val waiting = ArrayDeque<PrefetchRequest>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val handles = ArrayList<LazyLayoutPrefetchState.PrefetchHandle>()
    private var prepared = 0

    override val prefetchScheduler: PrefetchScheduler get() = this

    override fun schedulePrefetch(prefetchRequest: PrefetchRequest) {
        waiting.addLast(prefetchRequest)
        wake.trySend(Unit)
    }

    /** Jedna karta naraz i tylko wtedy, gdy nic się nie rusza. Bez kart w kolejce śpi. */
    suspend fun prepare(isBusy: () -> Boolean) {
        for (signal in wake) while (waiting.isNotEmpty()) {
            snapshotFlow(isBusy).first { !it }
            delay(CARD_GAP_MS)
            if (isBusy()) continue
            val request = waiting.removeFirstOrNull() ?: break
            with(request) { NoRush.execute() }
        }
    }

    /** Karty spoza ekranu zostały puszczone, więc przy następnym przewinięciu trzeba je przygotować od nowa. */
    fun forget() {
        prepared = 0
    }

    override fun LazyGridPrefetchScope.onScroll(delta: Float, layoutInfo: LazyGridLayoutInfo) = Unit

    override fun LazyGridPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyGridLayoutInfo) {
        val last = layoutInfo.visibleItemsInfo.lastOrNull() ?: return
        val total = layoutInfo.totalItemsCount
        if (total == prepared) return
        prepared = total
        // Złożone karty trzyma już [KeepCard], więc stare zgłoszenia nie są potrzebne.
        handles.forEach { it.cancel() }
        handles.clear()
        waiting.clear()
        val columns = layoutInfo.visibleItemsInfo.maxOf { it.column } + 1
        for (line in last.row + 1..(total - 1) / columns) handles += scheduleLinePrefetch(line)
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit

    private object NoRush : PrefetchRequestScope {
        override fun availableTimeNanos(): Long = Long.MAX_VALUE
    }

    private companion object {
        const val CARD_GAP_MS = 60L
    }
}

/**
 * Raz złożona karta zostaje, także gdy wyjedzie z ekranu, więc powrót do niej nic nie kosztuje.
 * Na czas przeciągania puszcza, bo wtedy karty zmieniają miejsca z animacją i muszą być tylko te z ekranu.
 */
@Composable
internal fun KeepCard(enabled: () -> Boolean) {
    val container = LocalPinnableContainer.current
    val keep = enabled()
    DisposableEffect(container, keep) {
        val pin = if (keep) container?.pin() else null
        onDispose { pin?.release() }
    }
}

/**
 * Treść jako jeden gotowy obraz. Ikona jest przycinana do kształtu, który karta graficzna liczyła od nowa dla każdej
 * z ponad 50 ikon w każdej klatce przewijania. Teraz robi to raz, a potem tylko przesuwa obraz.
 */
internal fun Modifier.iconPicture(): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
