package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Wspólne części okien: rama, kolor karty i krzyżyk.

/** Kolor karty okna. [densityBoost] zagęszcza go tam, gdzie jest dużo drobnego tekstu. */
@Composable
internal fun rememberWindowSurface(settings: LauncherSettings, densityBoost: Float = 0f): Color {
    val palette = LocalGlassPalette.current
    return remember(settings.glassDarkness, palette) { palette.overlaySurfaceColor(settings, densityBoost) }
}

/** Rama na cały ekran: okno stoi pośrodku, a stuknięcie obok je zamyka. Karta w środku potrzebuje [keepsTaps]. */
@Composable
internal fun WindowFrame(
    onDismiss: () -> Unit,
    padding: PaddingValues,
    /** Okna z polem tekstowym podjeżdżają nad klawiaturę. */
    aboveKeyboard: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .silentClick(onDismiss)
            .statusBarsPadding()
            .navigationBarsPadding()
            .then(if (aboveKeyboard) Modifier.imePadding() else Modifier)
            .padding(padding),
        content = content
    )
}

/** Stuknięcie w kartę nie przechodzi do ramy, która zamyka okno. */
@Composable
internal fun Modifier.keepsTaps(): Modifier = silentClick {}

@Composable
internal fun Modifier.silentClick(onClick: () -> Unit): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClick = onClick
)

@Composable
internal fun CloseCircle(onClick: () -> Unit, size: Dp = 30.dp, icon: Dp = 13.dp) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(LiquidColors.ink(alpha = 0.16f))
            .clickable { onClick() }
    ) {
        LiquidIcon(LiquidIconKind.CLOSE, size = icon)
    }
}
