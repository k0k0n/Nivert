package app.nivert.launcher

import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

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

    private val dark = Shadow(Color.Black, Offset(0f, 1f), blurRadius = 7f)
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

/** Pusta część pierścienia. Nad jasną tapetą biała ginęła, więc dostaje ciemną obwódkę w tych samych miejscach co napisy. */
internal fun DrawScope.drawRingTrack(strokePx: Float, alpha: Float, topLeft: Offset = Offset.Zero, arcSize: Size = size) {
    fun ring(color: Color, width: Float) =
        drawArc(color, -90f, 360f, false, topLeft, arcSize, style = Stroke(width, cap = StrokeCap.Round))
    if (!ActiveTheme.isLight && InkShade.shadow != null) ring(Color.Black.copy(alpha = 0.26f), strokePx + 1.5.dp.toPx())
    ring(LiquidColors.ink(alpha = alpha), strokePx)
}
