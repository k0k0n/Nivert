package app.nivert.launcher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos

// Ustawienia: animacje pulpitu z ruchomym podglądem.

@Composable
internal fun MotionPage(settings: LauncherSettings, onUpdateSettings: (LauncherSettings) -> Unit) {
    val powerSaving = rememberPowerSaveMode().value
    val chosen = settings.homeMotion
    SettingsGroup(
        header = str(R.string.home_motion),
        footer = when {
            !motionAllowed() -> str(R.string.not_working_animations_are_turned_off)
            chosen != HomeMotion.CALM && settings.isLight(powerSaving) -> str(R.string.motion_off_battery_saver)
            else -> chosen.about
        }
    ) {
        SettingsCustomRow { MotionPreview(chosen) }
        HomeMotion.entries.forEach { option ->
            SettingsCheckRow(
                label = option.label,
                selected = option == chosen,
                onClick = { onUpdateSettings(settings.copy(homeMotion = option)) }
            )
        }
    }
    SettingsGroup {
        SettingsToggleRow(
            label = str(R.string.scroll_long_texts),
            subtitle = str(if (motionAllowed()) R.string.widgets_and_island else R.string.not_working_animations_are_turned_off),
            checked = settings.marqueeTextEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(marqueeTextEnabled = it)) }
        )
        SettingsToggleRow(
            label = str(R.string.lighter_on_battery_saver),
            subtitle = str(R.string.lighter_on_battery_saver_what),
            checked = settings.lightOnBatterySaver,
            onCheckedChange = { onUpdateSettings(settings.copy(lightOnBatterySaver = it)) }
        )
    }
}

/** Mały pulpit: najpierw zmiana strony, potem odblokowanie, w kółko. Liczy to samo co prawdziwy pulpit. */
@Composable
private fun MotionPreview(motion: HomeMotion) {
    val moves = motionAllowed()
    val time = if (moves) {
        rememberInfiniteTransition(label = "motionPreview").animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing)), label = "time")
    } else {
        remember { mutableStateOf(0f) }
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(16.dp))
    ) {
        drawRect(Brush.linearGradient(listOf(Color(0xFF35608C), Color(0xFFB8845A), Color(0xFF4B3A6B))))
        val t = time.value
        val swipe = smooth((t - 0.10f) / 0.26f)
        if (t < 0.56f) {
            previewPage(motion, FIRST, -swipe, 1f)
            previewPage(motion, SECOND, 1f - swipe, 1f)
        } else {
            val up = ((t - 0.62f) / 0.24f).coerceIn(0f, 1f)
            previewPage(motion, SECOND, 0f, up)
        }
    }
}

/** Kafelki w siatce 4×3: kolumna, rząd, szerokość. */
private val FIRST = listOf(Triple(0, 0, 2), Triple(2, 0, 1), Triple(3, 0, 1), Triple(0, 1, 1), Triple(1, 1, 1), Triple(2, 1, 2), Triple(0, 2, 1), Triple(1, 2, 1), Triple(2, 2, 1), Triple(3, 2, 1))
private val SECOND = listOf(Triple(0, 0, 1), Triple(1, 0, 1), Triple(2, 0, 1), Triple(3, 0, 1), Triple(0, 1, 4), Triple(0, 2, 1), Triple(1, 2, 1), Triple(2, 2, 2))

/** [offset] jak w pagerze: 0 na środku, 1 po prawej. [up]: jak daleko zaszło odblokowanie. */
private fun DrawScope.previewPage(motion: HomeMotion, tiles: List<Triple<Int, Int, Int>>, offset: Float, up: Float) {
    if (abs(offset) >= 1f) return
    val tile = 34.dp.toPx()
    val gap = 12.dp.toPx()
    val left = (size.width - tile * 4 - gap * 3) / 2f
    val top = (size.height - tile * 3 - gap * 2) / 2f
    for ((col, row, span) in tiles) {
        val rect = Rect(Offset(left + col * (tile + gap), top + row * (tile + gap)), Size(tile * span + gap * (span - 1), tile))
        val x = (col + span / 2f) / 4f
        val y = (row + 0.5f) / 3f
        var scaleX = 1f
        var scaleY = 1f
        var shift = Offset(offset * size.width, 0f)
        var alpha = 1f
        when (motion) {
            HomeMotion.CASCADE -> TileMotion.cascade(offset, x).let {
                scaleX = 1f - 0.55f * it; scaleY = scaleX; alpha = 1f - it; shift += Offset(0f, it * tile * 0.5f)
            }
            HomeMotion.DOMINO -> if (offset != 0f) TileMotion.row(offset, y).let { shift = Offset(it * size.width, 0f); alpha = 1f - 0.55f * abs(it) }
            HomeMotion.ACCORDION -> if (offset != 0f) {
                shift = Offset(TileMotion.column(offset, x) * size.width, 0f)
                val pull = TileMotion.pulled(offset, x)
                scaleX = 1f + TileMotion.STRETCH_X * pull; scaleY = 1f - TileMotion.STRETCH_Y * pull
            }
            else -> Unit
        }
        if (up < 1f) {
            val delay = if (motion == HomeMotion.ACCORDION) abs(x - 0.5f) * 1.2f else 1f - y
            val shown = if (motion == HomeMotion.CALM) up else smooth(up * 1.6f - 0.6f * delay)
            alpha *= shown
            when (motion) {
                HomeMotion.CASCADE -> shift += Offset(0f, (1f - shown) * tile)
                HomeMotion.DOMINO -> scaleY = cos(Math.toRadians((1f - shown) * 80.0)).toFloat()
                HomeMotion.ACCORDION -> shift += Offset((0.5f - x) * size.width * 0.9f * (1f - TileMotion.opened(shown)), 0f)
                HomeMotion.CALM -> Unit
            }
        }
        if (alpha <= 0.01f || scaleX <= 0.02f) continue
        val drawn = Size(rect.width * scaleX, rect.height * scaleY)
        drawRoundRect(
            Color.White.copy(alpha = (if (span > 1) 0.42f else 0.86f) * alpha),
            rect.center + shift - Offset(drawn.width / 2f, drawn.height / 2f), drawn, CornerRadius(9.dp.toPx() * minOf(scaleX, scaleY))
        )
    }
}
