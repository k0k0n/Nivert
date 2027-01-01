package app.nivert.launcher

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs

// Karta muzyki: utwór płynie, a światło w kolorze okładki przechodzi przez szkło.

/** Miejsce w utworze wspólne dla światła i napisów w karcie. */
@Stable
internal class MusicPlace {
    /** Czytane tylko przy rysowaniu, więc przesuwające się światło nie składa widżetu od nowa. */
    var fraction by mutableFloatStateOf(0f)

    /** Miejsce pod palcem. Null, gdy nikt nie przewija. */
    var scrub by mutableStateOf<Float?>(null)

    /** Zmienia się tylko przy złapaniu i puszczeniu. */
    val isHeld by derivedStateOf { scrub != null }

    /** Szerokość dużej okładki w pikselach. Zakryłaby światło, więc wychodzi ono dopiero zza niej. */
    var coverPx by mutableIntStateOf(0)

    val shown: Float get() = scrub?.coerceIn(0f, 1f) ?: fraction
}

internal object MusicTime {
    fun text(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, s / 3600, s / 60 % 60, s % 60)
        else "%d:%02d".format(java.util.Locale.US, s / 60, s % 60)
    }
}

/** Napis z czasem zmienia się co sekundę i nie może się spóźniać. */
private const val LONGEST_TICK_MS = 500L
private const val SAVING_TICK_MS = 1000L

@Composable
internal fun rememberMusicPlace(media: MediaPlaybackData, active: Boolean): MusicPlace {
    val place = remember { MusicPlace() }
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    val saving = LocalLightLook.current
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
            // Nowy utwór albo przewinięcie: światło spokojnie dochodzi na miejsce, zamiast przeskoczyć.
            if (abs(now() - place.fraction) > 0.01f) glideTo(place.fraction, { now() }) { place.fraction = it }
            place.fraction = now()
            while (media.isPlaying && media.durationMs > 0L) {
                delay(if (saving) SAVING_TICK_MS else LiveTicks.lightStep(media.durationMs / media.speed.coerceAtLeast(0.1f), LONGEST_TICK_MS))
                place.fraction = now()
            }
        }
    }
    return place
}

private const val CARD_PAD = 14f
private const val BESIDE_COVER = 5f

/** Światło w karcie muzyki. Gałkę na jego krawędzi można złapać i przewinąć utwór w lewo lub w prawo. */
@Composable
internal fun Modifier.musicInLight(place: MusicPlace, media: MediaPlaybackData, corner: Dp, enabled: Boolean, active: Boolean): Modifier {
    if (media.durationMs <= 0L) return this
    val latest by rememberUpdatedState(media)
    val cover = ActiveTheme.tonal?.primary ?: media.ambientColor1?.let { Color(it) } ?: LiquidColors.AccentLight
    val held by animateFloatAsState(if (place.isHeld) 1f else 0f, tween(180), label = "lightHeld")
    val density = LocalDensity.current.density
    val light = rememberCardLight(
        corner, alive = media.isPlaying || place.isHeld, active, track = media.title to media.artist,
        start = { if (place.coverPx == 0) 0f else CARD_PAD + place.coverPx / density + BESIDE_COVER }
    ) { place.shown }
    return this
        .cardLight(light, cover) { if (media.canSeek) lightKnob(light, cover, held) }
        .lightDrag(
            light, enabled && media.canSeek,
            start = { place.shown },
            onMove = { place.scrub = it },
            onEnd = { at ->
                if (at != null) {
                    place.fraction = at
                    MediaHub.seekTo((at * latest.durationMs).toLong())
                }
                place.scrub = null
            }
        )
}
