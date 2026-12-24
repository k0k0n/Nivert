package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Wartość pod palcem. Suwak idzie za nią od razu, a ustawienia zapisują się dopiero po puszczeniu albo gdy palec
 * na chwilę stanie: każdy zapis składa od nowa cały pulpit, więc robiony przy każdym ruchu zacinał suwak.
 */
@Stable
internal class HeldValue(private val commit: (Float) -> Unit) {
    var local by mutableStateOf<Float?>(null)
        private set
    var dragging by mutableStateOf(false)
        private set
    private var pending = false

    fun move(value: Float) {
        local = value
        pending = true
    }

    fun drag(active: Boolean) {
        dragging = active
        if (!active) flush()
    }

    fun flush() {
        if (!pending) return
        pending = false
        local?.let(commit)
    }

    /** Zapisana wartość wróciła, więc suwak znowu pokazuje ją, a nie palec. */
    fun release() {
        if (!dragging && !pending) local = null
    }

    companion object {
        const val PAUSE_MS = 140L
        const val RETURN_MS = 400L
    }
}

@Composable
internal fun rememberHeldValue(value: Float, onCommit: (Float) -> Unit): HeldValue {
    val latest by rememberUpdatedState(onCommit)
    val held = remember { HeldValue { latest(it) } }
    LaunchedEffect(held.local) {
        if (held.local == null) return@LaunchedEffect
        delay(HeldValue.PAUSE_MS)
        held.flush()
        // Zapis mógł zaokrąglić do tej samej wartości i wtedy nic by nie wróciło.
        delay(HeldValue.RETURN_MS)
        held.release()
    }
    LaunchedEffect(value) { held.release() }
    DisposableEffect(held) { onDispose { held.flush() } }
    return held
}
