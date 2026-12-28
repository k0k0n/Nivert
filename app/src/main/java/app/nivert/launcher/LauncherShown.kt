package app.nivert.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Czy pulpit widać. Powiadomienia i odtwarzacz muzyki zgłaszają zmiany przez cały dzień, a każda kosztuje odczyt
 * z systemu. Pod inną aplikacją i przy zgaszonym ekranie tylko zapamiętują, że coś się zmieniło, i nadrabiają to raz.
 */
internal object LauncherShown {
    private val shown = MutableStateFlow(false)
    val isShown: Boolean get() = shown.value

    /** Czeka, aż pulpit będzie widać, najwyżej [limitMs]. */
    suspend fun await(limitMs: Long = Long.MAX_VALUE) {
        if (!isShown) withTimeoutOrNull(limitMs) { shown.first { it } }
    }

    fun show() {
        if (isShown) return
        shown.value = true
        NivertNotificationListener.catchUp()
        MediaHub.catchUp()
    }

    fun hide() {
        shown.value = false
    }
}
