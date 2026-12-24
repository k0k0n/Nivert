package app.nivert.launcher

import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle

/**
 * Miękka poświata za literami: białe napisy odcinają się od jasnej tapety, a ciemne od ciemnego zdjęcia pod szkłem.
 * Samo szkło zostaje przezroczyste, więc nad własnym zdjęciem poświata jest zawsze.
 *
 * To zwykły cień tekstu, a nie warstwa z rozmytą kopią treści. System kasuje zawartość takich warstw w tle
 * i po powrocie karta była pusta, a do tego każda rozmywała się od nowa w każdej klatce ruchu.
 */
internal object InkShade {
    fun needed(lightTheme: Boolean, flat: Boolean, lightWallpaper: Boolean, copy: Boolean): Boolean =
        !flat && (copy || !lightTheme && lightWallpaper)

    private val dark = Shadow(Color.Black.copy(alpha = 0.90f), Offset(0f, 1f), blurRadius = 12f)
    private val light = Shadow(Color.White.copy(alpha = 0.95f), Offset.Zero, blurRadius = 14f)

    /** Null, gdy kontrast wystarcza bez poświaty. */
    val shadow: Shadow?
        get() = if (needed(ActiveTheme.isLight, ActiveTheme.isFlat, ActiveTheme.lightWallpaper, ActiveTheme.glassOverPhoto)) {
            if (ActiveTheme.isLight) light else dark
        } else {
            null
        }
}

/** Napisy w środku dostają poświatę, jeśli jej potrzebują. Tekst z własnym cieniem bierze ją z [GlassStyle.labelShadow]. */
@Composable
internal fun InkShaded(content: @Composable () -> Unit) = ProvideTextStyle(TextStyle(shadow = InkShade.shadow), content)
