package app.nivert.launcher

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Na stronie Dzisiaj cały ekran jest jedną szybą z pogodą. Leży na kartach, ale pod napisami.
 * Własna warstwa, żeby spływające krople nie rysowały od nowa szkła wszystkich kart.
 */
@Composable
internal fun StartStage.TodayWeather(scenery: StartScenery) {
    // Bez tapety w szkle karty nie zgłaszają swojego miejsca i pogoda leżałaby na nich podwójnie.
    if (!settings.weatherOnToday || scenery.rimPen == null) return
    val weather by WeatherHub.weather.collectAsStateWithLifecycle()
    val target = remember(weather) { GlassWeather.now(weather) }
    val pen = rememberWeatherPen(scenery.rimPen.photo) ?: return
    val here by remember(pagerState) { derivedStateOf { pagerState.settledPage == 0 && !pagerState.isScrollInProgress } }
    val time by rememberGlassTime(moving = target.moves && here && !isTodayEditMode && !anyOverlayOpen, endless = false)
    if (target.isEmpty) return
    val cards = remember { Path() }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Karty rozjeżdżają się każda osobno, więc szyba z pogodą znika, zanim zdążą spod niej wyjść.
                val quick = if (homeEntrance.movesTiles && homeEntrance.motion != HomeMotion.DROP) 4f else 1f
                val near = (1f - (pagerState.currentPage + pagerState.currentPageOffsetFraction) * quick).coerceIn(0f, 1f)
                alpha = near * homeEntrance.alpha * homeShown(this@TodayWeather, scenery) *
                    (1f - maxOf(scenery.blur.value, scenery.islandBlur.value, scenery.rimEditing.value))
            }
            .drawBehind {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
                cards.rewind()
                for ((place, corner) in scenery.rims.withWeather) {
                    place.frame()?.let { cards.addRoundRect(RoundRect(it, CornerRadius(corner.toPx()))) }
                }
                clipPath(cards, ClipOp.Difference) {
                    pen.draw(this, Rect(Offset.Zero, size), 0f, Offset.Zero, size, 1f, time, target, 1f)
                }
            }
    )
}
