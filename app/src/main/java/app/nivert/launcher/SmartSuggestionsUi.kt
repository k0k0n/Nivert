package app.nivert.launcher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Widok inteligentnych sugestii: rząd ikon używany w Search i na stronie Dziś.

/** Nagłówek z powodem najwyższej sugestii, np. „SUGESTIE · O TEJ PORZE”. */
private fun suggestionsHeader(suggestions: List<Pair<AppInfo, SuggestionReason>>): String {
    val reason = suggestions.firstOrNull()?.second
    return if (reason == null || reason == SuggestionReason.FREQUENT) str(R.string.suggestions_2)
    else str(R.string.suggestions_3, reason.label.uppercase())
}

@Composable
fun SmartSuggestionsRow(
    suggestions: List<Pair<AppInfo, SuggestionReason>>,
    settings: LauncherSettings,
    onLaunchApp: (String) -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 52.dp,
    showHeader: Boolean = true
) {
    if (suggestions.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        if (showHeader) {
            Text(
                text = suggestionsHeader(suggestions),
                color = LiquidColors.ink(alpha = 0.55f),
                fontSize = 9.5.sp,
                letterSpacing = 1.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            suggestions.take(4).forEach { (app, _) ->
                SuggestionIcon(app = app, settings = settings, iconSize = iconSize, onClick = { onLaunchApp(app.packageName) })
            }
            // Puste miejsca, żeby 2–3 ikony nie rozjeżdżały się na całą szerokość.
            repeat((4 - suggestions.size).coerceAtLeast(0)) {
                Spacer(modifier = Modifier.width(iconSize + 12.dp))
            }
        }
    }
}

@Composable
private fun SuggestionIcon(
    app: AppInfo,
    settings: LauncherSettings,
    iconSize: Dp,
    onClick: () -> Unit
) {
    val interaction = remember(app.packageName) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "suggestionPress"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(iconSize + 12.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        LiquidIconSquircle(
            app = app,
            fallbackLabel = app.label,
            size = iconSize,
            settings = settings,
            showBadge = false,
            lightweight = true,
            modifier = Modifier.size(iconSize)
        )
        if (settings.showLabels) {
            Text(
                text = app.label,
                color = LiquidColors.ink(alpha = 0.92f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
    }
}

internal val SUGGESTIONS_CORNER = 26.dp

/** Karta sugestii na stronie Dziś (szkło jak pozostałe widżety). */
@Composable
fun SmartSuggestionsCard(
    suggestions: List<Pair<AppInfo, SuggestionReason>>,
    settings: LauncherSettings,
    onLaunchApp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (suggestions.isEmpty()) return
    val glassPalette = LocalGlassPalette.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }
    val shape = RoundedCornerShape(SUGGESTIONS_CORNER)
    InkShaded {
        SmartSuggestionsRow(
            suggestions = suggestions,
            settings = settings,
            onLaunchApp = onLaunchApp,
            modifier = modifier
                .clip(shape)
                .background(backdrop)
                .background(fill)
                .lightGlassEdge(shape, glass)
                .border(1.1.dp, rim, shape)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        )
    }
}
