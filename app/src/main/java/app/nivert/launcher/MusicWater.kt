package app.nivert.launcher

import android.os.SystemClock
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs

// Karta muzyki jak szklanka: utwór płynie, a woda w kolorze okładki się podnosi.

/** Miejsce w utworze wspólne dla wody i napisów w karcie. */
@Stable
internal class MusicPlace {
    /** Czytane tylko przy rysowaniu, więc podnosząca się woda nie składa widżetu od nowa. */
    var fraction by mutableFloatStateOf(0f)

    /** Miejsce pod palcem. Null, gdy nikt nie przewija. */
    var scrub by mutableStateOf<Float?>(null)

    /** Zmienia się tylko przy złapaniu i puszczeniu. */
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
internal fun rememberMusicPlace(media: MediaPlaybackData, active: Boolean): MusicPlace {
    val place = remember { MusicPlace() }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val saving by rememberPowerSaveMode()
    fun now(): Float {
        if (media.durationMs <= 0L) return 0f
        val passed = if (media.isPlaying) ((SystemClock.elapsedRealtime() - media.positionUpdateElapsedMs) * media.speed).toLong().coerceAtLeast(0L) else 0L
        return ((media.positionMs + passed).toFloat() / media.durationMs).coerceIn(0f, 1f)
    }
    LaunchedEffect(media.positionMs, media.positionUpdateElapsedMs, media.durationMs, media.isPlaying, media.speed, active, saving, owner, seen) {
        if (!active) {
            place.fraction = now()
            return@LaunchedEffect
        }
        owner.whileSeen(seen) {
            // Nowy utwór albo przewinięcie: woda opada lub wzbiera spokojnie, zamiast przeskoczyć.
            if (abs(now() - place.fraction) > 0.01f) glideTo(place.fraction, { now() }) { place.fraction = it }
            place.fraction = now()
            while (media.isPlaying && media.durationMs > 0L) {
                delay(if (saving) SAVING_TICK_MS else TICK_MS)
                place.fraction = now()
            }
        }
    }
    return place
}

private val GRAB = 30.dp
private const val MUSIC_FLOW = 0.62f

/** Woda w karcie muzyki. Kroplę pływającą przy prawym brzegu można złapać i przewinąć utwór w górę lub w dół. */
@Composable
internal fun Modifier.musicInWater(place: MusicPlace, media: MediaPlaybackData, corner: Dp, enabled: Boolean, active: Boolean): Modifier {
    if (media.durationMs <= 0L) return this
    val haptics = rememberLiquidHaptics()
    val latest by rememberUpdatedState(media)
    val flat = ActiveTheme.isFlat
    val cover = ActiveTheme.tonal?.primary ?: media.ambientColor1?.let { Color(it) } ?: LiquidColors.AccentLight
    val held by animateFloatAsState(if (place.isHeld) 1f else 0f, tween(180), label = "waterHeld")
    // Przewinięcie zatrzymanego utworu też porusza wodą.
    val water = rememberCardWater(corner, if (media.isPlaying) MUSIC_FLOW else 0f, active, held = place.isHeld) { place.shown }
    return this
        .cardWater(water, cover) {
            if (!media.canSeek) return@cardWater
            val c = water.shore(size.width / density, size.height / density) * density
            val r = (4.4f + 2.2f * held).dp.toPx()
            if (flat) {
                drawCircle(cover, r, c)
            } else {
                drawCircle(Color.White, r, c, alpha = 0.30f + 0.30f * held)
                drawCircle(Color.White, r, c, alpha = 0.90f, style = Stroke(1.1.dp.toPx()))
                drawCircle(Color.White, r * 0.30f, c - Offset(r * 0.30f, r * 0.34f))
            }
        }
        .then(
            if (!enabled || !media.canSeek) Modifier else Modifier.pointerInput(corner) {
                awaitEachGesture {
                    // Wcześniej niż przyciski i gesty pulpitu, ale zwykłe stuknięcie i ruch w bok zostają dla nich.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val high = size.height / density
                    if ((down.position - water.shore(size.width / density, high) * density).getDistance() > GRAB.toPx()) return@awaitEachGesture
                    val start = place.shown
                    var grabbedAt: Float? = null
                    var finished = false
                    var now = start
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (grabbedAt == null) {
                                if (!change.pressed || change.isConsumed) break
                                val moved = change.position - down.position
                                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                                if (abs(moved.y) < abs(moved.x)) break
                                grabbedAt = change.position.y
                                haptics.tap()
                            }
                            now = (start + Waves.seek(((grabbedAt ?: 0f) - change.position.y) / density, high)).coerceIn(0f, 1f)
                            place.scrub = now
                            change.consume()
                            if (!change.pressed) { finished = true; break }
                        }
                    } finally {
                        if (finished) {
                            place.fraction = now
                            MediaHub.seekTo((now * latest.durationMs).toLong())
                        }
                        place.scrub = null
                    }
                }
            }
        )
}
