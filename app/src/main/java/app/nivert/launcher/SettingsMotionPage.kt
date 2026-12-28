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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

// Ustawienia: animacje pulpitu z ruchomym podglądem.

/** Kropla tylko tam, gdzie telefon ma szkło z shaderem. Bez tapety w szkle opis mówi, czego brakuje. */
@Composable
internal fun MotionPage(settings: LauncherSettings, onUpdateSettings: (LauncherSettings) -> Unit) {
    val photo by WallpaperCopy.photo.collectAsStateWithLifecycle()
    val powerSaving = rememberPowerSaveMode().value
    val waterReady = photo != null && settings.wallpaperLensEnabled && settings.wantsLens(powerSaving)
    val options = HomeMotion.entries.filter { it != HomeMotion.DROP || lensSupported() }
    val chosen = settings.homeMotion.takeIf { it in options } ?: HomeMotion.CASCADE
    SettingsGroup(
        header = str(R.string.home_motion),
        footer = when {
            !motionAllowed() -> str(R.string.not_working_animations_are_turned_off)
            chosen != HomeMotion.CALM && settings.isLight(powerSaving) -> str(R.string.motion_off_battery_saver)
            chosen == HomeMotion.DROP && !waterReady -> str(R.string.motion_drop_needs_glass)
            else -> chosen.about
        }
    ) {
        SettingsCustomRow { MotionPreview(chosen) }
        options.forEach { option ->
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
            if (motion == HomeMotion.DROP && swipe > 0f && swipe < 1f) {
                val spill = PageDrop.spill(0, swipe, false, 0.6f, size)
                val water = Path().apply { addOval(Rect(spill.center, spill.radius)) }
                clipPath(water, ClipOp.Difference) { previewPage(HomeMotion.CALM, FIRST, 0f, 1f) }
                clipPath(water) { previewPage(HomeMotion.CALM, SECOND, 0f, 1f) }
                drawCircle(Color.White.copy(alpha = 0.7f * (1f - swipe)), spill.radius, spill.center, style = Stroke(5.dp.toPx()))
            } else {
                previewPage(motion, FIRST, -swipe, 1f)
                previewPage(motion, SECOND, 1f - swipe, 1f)
            }
        } else {
            val up = ((t - 0.62f) / 0.24f).coerceIn(0f, 1f)
            previewPage(motion, SECOND, 0f, up)
            if (motion == HomeMotion.DROP && up > 0f && up < 1f) {
                drawCircle(
                    Color.White.copy(alpha = 0.6f * (1f - up)), radius = up * hypot(size.width / 2f, size.height), style = Stroke(5.dp.toPx()),
                    center = Offset(size.width / 2f, size.height * DROP_Y)
                )
            }
        }
    }
}

/** Kafelki w siatce 4×3: kolumna, rząd, szerokość. */
private val FIRST = listOf(Triple(0, 0, 2), Triple(2, 0, 1), Triple(3, 0, 1), Triple(0, 1, 1), Triple(1, 1, 1), Triple(2, 1, 2), Triple(0, 2, 1), Triple(1, 2, 1), Triple(2, 2, 1), Triple(3, 2, 1))
private val SECOND = listOf(Triple(0, 0, 1), Triple(1, 0, 1), Triple(2, 0, 1), Triple(3, 0, 1), Triple(0, 1, 4), Triple(0, 2, 1), Triple(1, 2, 1), Triple(2, 2, 2))

private fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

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
            HomeMotion.DOMINO -> if (offset != 0f) shift = Offset(TileMotion.row(offset, y) * size.width, 0f)
            else -> Unit
        }
        if (up < 1f) {
            val delay = if (motion == HomeMotion.DROP) hypot(x - 0.5f, y - DROP_Y) else 1f - y
            val shown = if (motion == HomeMotion.CALM) up else smooth(up * 1.6f - 0.6f * delay)
            alpha *= shown
            when (motion) {
                HomeMotion.CASCADE -> shift += Offset(0f, (1f - shown) * tile)
                HomeMotion.DOMINO -> scaleY = cos(Math.toRadians((1f - shown) * 80.0)).toFloat()
                HomeMotion.DROP -> { scaleX = 0.75f + 0.25f * shown; scaleY = scaleX }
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
