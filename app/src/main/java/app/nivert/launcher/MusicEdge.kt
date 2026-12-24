package app.nivert.launcher

import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Brzeg karty jako droga od środka góry, zgodnie z ruchem wskazówek. [size] i [corner] w pikselach, [inset] do środka. */
internal class EdgeTrack(size: Size, corner: Float, private val inset: Float) {
    private val wide = (size.width - 2f * inset).coerceAtLeast(1f)
    private val tall = (size.height - 2f * inset).coerceAtLeast(1f)
    private val round = (corner - inset).coerceIn(0f, minOf(wide, tall) / 2f)
    private val flat = wide - 2f * round
    private val upright = tall - 2f * round
    private val arc = (PI / 2.0).toFloat() * round
    val length: Float = 2f * flat + 2f * upright + 4f * arc

    /** Miejsce po przejściu [fraction] drogi i kierunek ruchu w tym miejscu. */
    fun at(fraction: Float): Pair<Offset, Offset> {
        var left = fraction.coerceIn(0f, 1f) * length
        val right = inset + wide
        val bottom = inset + tall
        fun line(from: Offset, way: Offset, long: Float): Pair<Offset, Offset>? =
            if (left <= long) from + way * left to way else { left -= long; null }
        fun turn(centre: Offset, startDeg: Float): Pair<Offset, Offset>? {
            if (left > arc) { left -= arc; return null }
            val a = startDeg * (PI / 180.0).toFloat() + if (round > 0f) left / round else 0f
            return centre + Offset(cos(a), sin(a)) * round to Offset(-sin(a), cos(a))
        }
        return line(Offset(inset + wide / 2f, inset), Offset(1f, 0f), flat / 2f)
            ?: turn(Offset(right - round, inset + round), -90f)
            ?: line(Offset(right, inset + round), Offset(0f, 1f), upright)
            ?: turn(Offset(right - round, bottom - round), 0f)
            ?: line(Offset(right - round, bottom), Offset(-1f, 0f), flat)
            ?: turn(Offset(inset + round, bottom - round), 90f)
            ?: line(Offset(inset, bottom - round), Offset(0f, -1f), upright)
            ?: turn(Offset(inset + round, inset + round), 180f)
            ?: (Offset(inset + round, inset) + Offset(1f, 0f) * left.coerceAtMost(flat / 2f) to Offset(1f, 0f))
    }

    /** Miejsce na brzegu najbliżej palca. */
    fun nearest(point: Offset): Float =
        (0..STEPS).minBy { (at(it / STEPS.toFloat()).first - point).getDistanceSquared() } / STEPS.toFloat()

    fun path(): Path = Path().apply {
        moveTo(inset + wide / 2f, inset)
        for (i in 1..STEPS) at(i / STEPS.toFloat()).first.let { lineTo(it.x, it.y) }
    }

    companion object {
        private const val STEPS = 360

        /**
         * Nowe miejsce w utworze, gdy palec jest przy [under]. Początek i koniec leżą w tym samym punkcie karty,
         * więc przejechanie przez niego zatrzymuje się na końcu, zamiast przeskoczyć na początek.
         */
        fun drag(now: Float, under: Float): Float {
            var step = under - now.mod(1f)
            if (step > 0.5f) step -= 1f
            if (step < -0.5f) step += 1f
            return now + step
        }
    }
}

/** Miejsce w utworze wspólne dla linii na brzegu i napisów w karcie. */
@Stable
internal class MusicEdge {
    /** Czytana tylko przy rysowaniu, więc ruch linii nie składa widżetu od nowa. */
    var fraction by mutableFloatStateOf(0f)

    /** Miejsce pod palcem. Null, gdy nikt nie przewija. */
    var scrub by mutableStateOf<Float?>(null)

    /** Zmienia się tylko przy złapaniu i puszczeniu, więc samo przeciąganie nie składa karty od nowa. */
    val isHeld by derivedStateOf { scrub != null }

    val shown: Float get() = scrub?.coerceIn(0f, 1f) ?: fraction
}

internal object MusicTime {
    fun text(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, s / 3600, s / 60 % 60, s % 60)
        else "%d:%02d".format(java.util.Locale.US, s / 60, s % 60)
    }
}

private const val TICK_MS = 125L
private const val SAVING_TICK_MS = 1000L

@Composable
internal fun rememberMusicEdge(media: MediaPlaybackData, active: Boolean): MusicEdge {
    val edge = remember { MusicEdge() }
    val owner = LocalLifecycleOwner.current
    val saving by rememberPowerSaveMode()
    fun now(): Float {
        if (media.durationMs <= 0L) return 0f
        val passed = if (media.isPlaying) ((SystemClock.elapsedRealtime() - media.positionUpdateElapsedMs) * media.speed).toLong().coerceAtLeast(0L) else 0L
        return ((media.positionMs + passed).toFloat() / media.durationMs).coerceIn(0f, 1f)
    }
    LaunchedEffect(media.positionMs, media.positionUpdateElapsedMs, media.durationMs, media.isPlaying, media.speed, active, saving, owner) {
        if (!active) {
            edge.fraction = now()
            return@LaunchedEffect
        }
        owner.whileOnTop {
            // Nowy utwór albo przewinięcie: linia dojeżdża spokojnie, zamiast przeskoczyć.
            val goal = now()
            if (abs(goal - edge.fraction) > 0.01f) animate(edge.fraction, goal, animationSpec = tween(600)) { v, _ -> edge.fraction = v }
            edge.fraction = now()
            while (media.isPlaying && media.durationMs > 0L) {
                delay(if (saving) SAVING_TICK_MS else TICK_MS)
                edge.fraction = now()
            }
        }
    }
    return edge
}

private val EDGE_INSET = 5.5.dp
private val GRAB = 28.dp

/** Postęp utworu na brzegu karty. Kroplę na końcu linii można złapać i przewinąć utwór. */
@Composable
internal fun Modifier.musicOnEdge(edge: MusicEdge, media: MediaPlaybackData, corner: Dp, enabled: Boolean): Modifier {
    if (media.durationMs <= 0L) return this
    val haptics = rememberLiquidHaptics()
    val latest by rememberUpdatedState(media)
    val color = ActiveTheme.tonal?.primary
        ?: media.ambientColor1?.takeIf { !ActiveTheme.hasDarkInkGlass }?.let { Color(it) }
        ?: LiquidColors.AccentLight
    val strength by animateFloatAsState(if (media.isPlaying) 1f else 0.6f, tween(300), label = "musicEdge")
    val held by animateFloatAsState(if (edge.isHeld) 1f else 0f, tween(180), label = "musicHeld")
    val flat = ActiveTheme.isFlat
    return this
        .drawWithCache {
            val track = EdgeTrack(size, corner.toPx(), EDGE_INSET.toPx())
            val measure = PathMeasure().apply { setPath(track.path(), false) }
            val done = Path()
            onDrawBehind {
                val at = edge.shown
                done.reset()
                measure.getSegment(0f, measure.length * at, done, true)
                val thick = (2.6f + 0.9f * held).dp.toPx()
                // Cień oddziela linię od tapety w podobnym kolorze.
                if (!flat) drawPath(done, Color.Black, alpha = 0.22f * strength, style = Stroke(thick + 1.6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(done, color, alpha = strength, style = Stroke(thick, cap = StrokeCap.Round))
                val head = track.at(at).first
                val r = (4.2f + 2.2f * held).dp.toPx()
                if (!flat) drawCircle(Color.Black, r + 0.8.dp.toPx(), head, alpha = 0.22f * strength)
                drawCircle(if (flat) color else lerp(color, Color.White, 0.45f), r, head, alpha = if (flat) 1f else strength)
                if (!flat) drawCircle(Color.White, r * 0.34f, head - Offset(r * 0.30f, r * 0.34f), alpha = 0.9f * strength)
            }
        }
        .then(
            if (!enabled || !media.canSeek) Modifier else Modifier.pointerInput(corner) {
                awaitEachGesture {
                    // Wcześniej niż przyciski i przewijanie stron, ale zwykłe stuknięcie zostaje dla nich.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val track = EdgeTrack(size.toSize(), corner.toPx(), EDGE_INSET.toPx())
                    val (head, way) = track.at(edge.shown)
                    if ((down.position - head).getDistance() > GRAB.toPx()) return@awaitEachGesture
                    var place = edge.shown
                    var grabbed = false
                    var finished = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (!grabbed) {
                                if (!change.pressed) break
                                val moved = change.position - down.position
                                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                                // Ruch w poprzek brzegu to przewijanie stron, a wzdłuż niego przewijanie utworu.
                                val along = abs(moved.x * way.x + moved.y * way.y)
                                if (along < moved.getDistance() * 0.7f) break
                                grabbed = true
                                haptics.tap()
                            }
                            place = EdgeTrack.drag(place, track.nearest(change.position)).coerceIn(-0.45f, 1.45f)
                            edge.scrub = place
                            change.consume()
                            if (!change.pressed) { finished = true; break }
                        }
                    } finally {
                        if (finished) {
                            edge.fraction = place.coerceIn(0f, 1f)
                            MediaHub.seekTo((edge.fraction * latest.durationMs).toLong())
                        }
                        edge.scrub = null
                    }
                }
            }
        )
}
