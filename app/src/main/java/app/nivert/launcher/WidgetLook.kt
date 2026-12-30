package app.nivert.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Wspólny wygląd widżetów: tytuł, stuknięcie w kartę i małe znaki.

/** Tytuł karty. Liczony przy każdym użyciu: zapamiętany trzymałby kolory motywu z chwili startu. */
internal val WidgetTitleStyle: TextStyle get() = TextStyle(
    color = LiquidColors.ink(alpha = 0.84f),
    fontSize = 12.sp,
    fontWeight = FontWeight.SemiBold,
    shadow = GlassStyle.labelShadow
)

/** Stuknięcie w całą kartę. Zwykłe podświetlenie to ciemny prostokąt, który nie trafia w jej zaokrąglone rogi. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.cardClick(enabled: Boolean, onLongClick: () -> Unit, onClick: () -> Unit): Modifier =
    combinedClickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick, onLongClick = onLongClick)

/** Znak i liczba w jednym kolorze. Emoji wyglądały na każdym telefonie inaczej. */
@Composable
internal fun IconFact(icon: LiquidIconKind, text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Medium, iconSize: Dp = 13.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        LiquidIcon(icon, size = iconSize, tint = color, strokeWidthDp = 1.4.dp)
        Text(text, style = TextStyle(color = color, fontSize = size, fontWeight = weight, shadow = GlassStyle.labelShadow), maxLines = 1)
    }
}

/** Kółko nawyku: puste, częściowo pełne albo odhaczone. */
@Composable
internal fun HabitMark(fraction: Float, isDone: Boolean) {
    val ink = LiquidColors.ink(alpha = 0.62f)
    val green = LiquidColors.Success
    val check = LiquidColors.adapt(Color(0xFF10301D), Color.White)
    Canvas(Modifier.size(14.dp)) {
        val line = 1.6.dp.toPx()
        val r = (size.minDimension - line) / 2f
        if (isDone) {
            drawCircle(green)
            val tick = Path().apply {
                moveTo(size.width * 0.29f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.67f)
                lineTo(size.width * 0.72f, size.height * 0.36f)
            }
            drawPath(tick, check, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
            return@Canvas
        }
        drawCircle(ink, r, style = Stroke(line))
        if (fraction > 0f) drawArc(
            green, -90f, 360f * fraction.coerceIn(0f, 1f), useCenter = false,
            topLeft = Offset(line / 2f, line / 2f), size = Size(r * 2f, r * 2f), style = Stroke(line * 1.35f, cap = StrokeCap.Round)
        )
    }
}
