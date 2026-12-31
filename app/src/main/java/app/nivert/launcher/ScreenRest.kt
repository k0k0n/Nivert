package app.nivert.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Czy od [REST_MS] nikt nie dotyka pulpitu. Ruch, który jest tylko ozdobą, wtedy zasypia albo zwalnia:
 * telefon trzymany w ręce ciągle lekko się kołysze i bez tego rysował cały ekran bez przerwy.
 */
internal class ScreenRest {
    var resting by mutableStateOf(false)
        private set

    /** Dotyk i powrót na pulpit budzą od razu. Działa tylko z launcherem na wierzchu. */
    suspend fun watch(owner: LifecycleOwner, fingerOnScreen: () -> Boolean) = owner.whileOnTop {
        snapshotFlow(fingerOnScreen).collectLatest { down ->
            resting = false
            if (down) return@collectLatest
            delay(REST_MS)
            resting = true
        }
    }

    companion object {
        const val REST_MS = 6_000L

        /** Tyle szkło pogody czeka przed następną klatką, gdy nikt nie dotyka ekranu: wychodzi z tego ok. 30 klatek na sekundę. */
        const val SLOW_WAIT_MS = 24L
    }
}

/** Czytać poza składaniem, bo zmienia się w trakcie patrzenia na pulpit. */
internal val LocalScreenResting = staticCompositionLocalOf<() -> Boolean> { { false } }
