package app.nivert.launcher

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Miejsce tylko na klawiaturę, której używa to okno. Gdy otwierało się prosto z wyszukiwarki, system zgłaszał na koniec
 * jej klawiaturę jeszcze raz jako całą, choć już jej nie było: karta Ustawień kurczyła się do połowy i rosła z powrotem.
 */
@Composable
internal fun Modifier.ownKeyboardPadding(ime: WindowInsets = WindowInsets.ime): Modifier {
    val density = LocalDensity.current
    val own = remember(ime) { OwnKeyboard(ime) }
    LaunchedEffect(own, density) {
        // Po wyjściu z pola miejsce zostaje, dopóki klawiatura nie zjedzie, żeby okno nie skakało.
        snapshotFlow { own.focused to (ime.getBottom(density) == 0) }.collect { (focused, gone) ->
            if (focused) own.used = true else if (gone) own.used = false
        }
    }
    return onFocusChanged { own.focused = it.hasFocus }.windowInsetsPadding(own)
}

private class OwnKeyboard(private val ime: WindowInsets) : WindowInsets {
    var focused by mutableStateOf(false)
    var used by mutableStateOf(false)

    override fun getBottom(density: Density) = if (used) ime.getBottom(density) else 0
    override fun getTop(density: Density) = 0
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
}
