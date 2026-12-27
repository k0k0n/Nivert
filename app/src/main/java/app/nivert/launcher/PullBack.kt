package app.nivert.launcher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Dociągnięcie za koniec listy. Systemowe rozciąganie gięło tylko samą listę, a brzegi kart rysują się osobną warstwą
// nad tapetą, więc ikony odjeżdżały w dół, a ramki stały. Tutaj cała strona idzie za palcem razem ze szkłem.

internal object PullBackRules {
    /** Najdalej, choćby palec ciągnął przez cały ekran. */
    val LIMIT = 72.dp

    /** W bok, za pierwszą i ostatnią stroną: tylko lekkie ugięcie na znak, że dalej nic nie ma. */
    val EDGE_LIMIT = 44.dp

    /** Jaką część drogi palca strona pokonuje na samym początku. */
    private const val EASE = 0.5f

    /** Położenie strony po ruchu palca o [delta] za końcem listy: im dalej od spoczynku, tym ciężej. */
    fun drag(at: Float, delta: Float, limit: Float): Float {
        val room = 1f - (abs(at) / limit).coerceAtMost(1f)
        // Powrót w stronę spoczynku nie stawia oporu.
        val ease = if (at * delta < 0f) 1f else EASE * room
        return (at + delta * ease).coerceIn(-limit, limit)
    }

    /** Ile z ruchu [delta] zabiera najpierw powrót wychylonej strony. Reszta przewija listę. */
    fun giveBack(at: Float, delta: Float): Float = when {
        at > 0f && delta < 0f -> maxOf(delta, -at)
        at < 0f && delta > 0f -> minOf(delta, -at)
        else -> 0f
    }
}

/** Wychylenie strony i jej powrót. */
private class PullBack(private val limit: Float, private val scope: CoroutineScope) : NestedScrollConnection {
    var at by mutableFloatStateOf(0f)
        private set
    private var back: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val taken = PullBackRules.giveBack(at, available.y)
        if (taken != 0f) {
            back?.cancel()
            at += taken
        }
        return Offset(0f, taken)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
        back?.cancel()
        at = PullBackRules.drag(at, available.y, limit)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (at == 0f) return Velocity.Zero
        settle()
        return available
    }

    /** Rozpędzona lista, która dojechała do końca, trąca stronę i ta od razu wraca. */
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (available.y != 0f) settle(available.y * BUMP)
        return available
    }

    fun settle(speed: Float = 0f) {
        back?.cancel()
        back = scope.launch {
            animate(at, 0f, speed, spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> at = value.coerceIn(-limit, limit) }
        }
    }

    private companion object {
        const val BUMP = 0.35f
    }
}

/**
 * Strona, którą można lekko dociągnąć za koniec jej listy. Listy w środku muszą mieć wyłączone systemowe rozciąganie.
 * Przesunięcie jest zwykłym ułożeniem, więc brzegi kart dowiadują się o nim tak samo jak o przewijaniu.
 */
@Composable
internal fun Modifier.pullBack(): Modifier {
    val limit = with(LocalDensity.current) { PullBackRules.LIMIT.toPx() }
    val scope = rememberCoroutineScope()
    val pull = remember(limit, scope) { PullBack(limit, scope) }
    return this
        .nestedScroll(pull)
        // Lista potrafi zniknąć pod palcem (przejście na A–Z), więc powrót pilnuje też samo puszczenie ekranu.
        .pointerInput(pull) {
            awaitEachGesture {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
                if (pull.at != 0f) pull.settle()
            }
        }
        .layout { measurable, constraints ->
            val page = measurable.measure(constraints)
            layout(page.width, page.height) { page.place(0, pull.at.roundToInt()) }
        }
}

/**
 * Ugięcie w bok na końcach pulpitu: za Widokiem Dzisiaj i za Biblioteką. Słucha ruchu stron ([listen]), a przesuwa
 * tylko zawartość skrajnej strony ([shift]). Gdyby jechały same strony, palec mierzyłby drogę od uciekającego punktu.
 */
internal class EdgePull(private val pagerState: PagerState, private val limit: Float, private val scope: CoroutineScope) : NestedScrollConnection {
    var at by mutableFloatStateOf(0f)
        private set
    private var back: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val taken = PullBackRules.giveBack(at, available.x)
        if (taken != 0f) {
            back?.cancel()
            at += taken
        }
        val past = pastLastPage(available.x - taken, pagerState.leftToLastPage)
        if (past != 0f) pull(past)
        return Offset(taken + past, 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
        pull(available.x)
        return Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (at == 0f) return Velocity.Zero
        settle()
        return Velocity(available.x, 0f)
    }

    private fun pull(delta: Float) {
        back?.cancel()
        at = PullBackRules.drag(at, delta, limit)
    }

    fun settle() {
        back?.cancel()
        back = scope.launch {
            animate(at, 0f, 0f, spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> at = value }
        }
    }
}

@Composable
internal fun rememberEdgePull(pagerState: PagerState): EdgePull {
    val limit = with(LocalDensity.current) { PullBackRules.EDGE_LIMIT.toPx() }
    val scope = rememberCoroutineScope()
    return remember(pagerState, limit, scope) { EdgePull(pagerState, limit, scope) }
}

/** Na strony: zbiera ruch palca, dla którego nie ma już strony. */
internal fun Modifier.listen(pull: EdgePull): Modifier = nestedScroll(pull).pointerInput(pull) {
    awaitEachGesture {
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
        } while (event.changes.any { it.pressed })
        if (pull.at != 0f) pull.settle()
    }
}

/** Na zawartość skrajnej strony. Zwykłe ułożenie, więc szkło jedzie razem z nią. */
internal fun Modifier.shift(pull: EdgePull): Modifier = layout { measurable, constraints ->
    val page = measurable.measure(constraints)
    layout(page.width, page.height) { page.place(pull.at.roundToInt(), 0) }
}
