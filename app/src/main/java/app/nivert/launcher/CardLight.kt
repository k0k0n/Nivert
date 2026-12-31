package app.nivert.launcher

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

// Światło w szkle karty: w muzyce i przy pobieraniu idzie od lewej do prawej, w minutniku się cofa.
// Rysuje się tylko wtedy, gdy zmienia się jego miejsce, więc na stojącej karcie nic nie działa w tle.

/** Kształt światła. Odległości w dp. */
internal object Glow {
    /** Krawędź na drodze od [start] do prawego boku karty. */
    fun edge(fraction: Float, start: Float, wide: Float): Float = start + (wide - start) * fraction.coerceIn(0f, 1f)

    /** O ile palec przesunięty w prawo o [right] dp zmienia miejsce w utworze. */
    fun seek(right: Float, start: Float, wide: Float): Float = right / (wide - start).coerceAtLeast(1f)

    /** Środek gałki. Leży pod treścią karty, a w zaokrąglonym rogu odsuwa się od boku, żeby nie wyszła poza szkło. */
    fun knob(edge: Float, wide: Float, high: Float, corner: Float): Offset {
        val round = corner.coerceAtMost(high / 2f)
        val into = (round - KNOB_UP).coerceAtLeast(0f)
        val side = KNOB_SIDE + round - sqrt(round * round - into * into)
        return Offset(if (side * 2f >= wide) wide / 2f else edge.coerceIn(side, wide - side), high - KNOB_UP)
    }

    /** Krawędź nie zaczyna się ani nie kończy nagle: przy samych bokach karty gaśnie. */
    fun atSides(edge: Float, wide: Float): Float = minOf(edge / SOFT_SIDE, (wide - edge) / SOFT_SIDE).coerceIn(0f, 1f)

    /** Kolor okładki przygaszony pod białe napisy albo rozjaśniony pod ciemne. */
    fun tint(cover: Color, darkInk: Boolean): Color {
        // Najpierw żywszy, bo samo przyciemnienie robiło z pomarańczowego brąz.
        val top = maxOf(cover.red, cover.green, cover.blue)
        fun vivid(v: Float) = (top - (top - v) * 1.35f).coerceIn(0f, 1f)
        var c = Color(vivid(cover.red), vivid(cover.green), vivid(cover.blue))
        repeat(16) {
            val l = c.luminance()
            if (darkInk && l < 0.42f) c = lerp(c, Color.White, 0.14f)
            if (!darkInk && l > 0.26f) c = lerp(c, Color.Black, 0.08f)
        }
        return c
    }

    /** Kolor krawędzi i gałki na jasnym szkle. */
    fun deep(tint: Color): Color {
        val top = maxOf(tint.red, tint.green, tint.blue)
        fun rich(v: Float) = ((top - (top - v) * 2.4f) * 0.84f).coerceIn(0f, 1f)
        return Color(rich(tint.red), rich(tint.green), rich(tint.blue))
    }

    private const val KNOB_UP = 7.5f
    private const val KNOB_SIDE = 9f
    private const val SOFT_SIDE = 7f
}

/** Ile światła widać na karcie. W stosie schowana karta wystaje samym dnem, więc bez tego byłby tam pas gołego koloru. */
internal val LocalLightStrength = staticCompositionLocalOf<() -> Float> { { 1f } }

/** Światło w jednej karcie. [start] to miejsce w dp, z którego wychodzi. [power] i [sweep] czyta się przy rysowaniu. */
@Stable
internal class CardLight(
    val corner: Float, private val edgeAt: (wide: Float) -> Float, val power: () -> Float, val sweep: () -> Float, val start: () -> Float = { 0f }
) {
    /** Krawędź w dp od lewego boku karty o szerokości [wide]. */
    fun edge(wide: Float): Float = edgeAt(wide).coerceIn(0f, wide)

    fun knob(wide: Float, high: Float): Offset = Glow.knob(edge(wide), wide, high, corner)
}

/**
 * [place] = jaką część drogi od [start] do prawego boku przeszło światło, czytane przy rysowaniu. [alive] = coś teraz płynie, więc krawędź świeci mocniej.
 * Przez kartę przebiega jeden błysk, gdy coś ruszy albo zmieni się [track], a z [pulse] wraca on co chwilę.
 */
@Composable
internal fun rememberCardLight(corner: Dp, alive: Boolean, active: Boolean, track: Any? = null, pulse: Boolean = false, start: () -> Float = { 0f }, place: () -> Float): CardLight {
    val latest by rememberUpdatedState(place)
    return rememberLight(corner, alive, active, track, pulse, start) { wide -> Glow.edge(latest(), start(), wide) }
}

/** To samo światło z krawędzią w dowolnym miejscu karty, np. pod słońcem na Osi dnia. */
@Composable
internal fun rememberLight(corner: Dp, alive: Boolean, active: Boolean, track: Any? = null, pulse: Boolean = false, start: () -> Float = { 0f }, edgeAt: (wide: Float) -> Float): CardLight {
    val power = animateFloatAsState(if (alive) 1f else RESTING, tween(500), label = "lightPower")
    val sweep = remember { Animatable(1f) }
    val before = remember { arrayOf(alive, track) }
    val calm = LocalLightLook.current || !active
    val owner = LocalLifecycleOwner.current
    val seen = LocalPageSeen.current
    LaunchedEffect(alive, track, pulse, calm, owner, seen) {
        val isNew = alive && (before[0] != true || before[1] != track)
        before[0] = alive
        before[1] = track
        if (calm) {
            sweep.snapTo(1f)
            return@LaunchedEffect
        }
        suspend fun run() {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(SWEEP_MS, easing = FastOutSlowInEasing))
        }
        owner.whileSeen(seen) {
            if (pulse) while (true) {
                run()
                delay(PULSE_WAIT_MS)
            } else if (isNew) run() else sweep.snapTo(1f)
        }
    }
    val latest by rememberUpdatedState(edgeAt)
    return remember(corner) { CardLight(corner.value, { latest(it) }, { power.value }, { sweep.value }, start) }
}

private const val RESTING = 0.55f
private const val SWEEP_MS = 1_100
private const val PULSE_WAIT_MS = 900L

/** Światło dochodzi spokojnie do miejsca, które samo się w tym czasie przesuwa. */
internal suspend fun glideTo(from: Float, goal: () -> Float, set: (Float) -> Unit) =
    animate(0f, 1f, animationSpec = tween(900, easing = FastOutSlowInEasing)) { p, _ -> set(from + (goal() - from) * p) }

/**
 * Światło pod napisami karty. [over] rysuje coś jeszcze na nim.
 * [night] i [dark] przechodzą w inny kolor bez składania karty od nowa: 0 to [color], 1 to [night].
 */
@Composable
internal fun Modifier.cardLight(light: CardLight, color: Color, night: Color = color, dark: () -> Float = { 0f }, over: DrawScope.() -> Unit = {}): Modifier {
    val darkInk = ActiveTheme.isLight
    val isFlat = ActiveTheme.isFlat
    // Kolor następnego utworu wchodzi razem ze światłem, a nie skokiem.
    val day = animateColorAsState(remember(color, darkInk) { Glow.tint(color, darkInk) }, tween(700), label = "lightTint")
    val late = remember(night, darkInk) { Glow.tint(night, darkInk) }
    val strength = LocalLightStrength.current
    val veil = remember { Paint() }
    return this
        .drawBehind {
            val seen = strength()
            if (seen <= 0f) return@drawBehind
            if (seen < 1f) {
                veil.alpha = seen
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), veil)
            }
            val tint = if (night == color) day.value else lerp(day.value, late, dark())
            val edge = light.edge(size.width / density) * density
            if (edge > 0f) if (isFlat) flatLight(edge, tint) else glassLight(light, edge, tint, darkInk)
            over()
            if (seen < 1f) drawContext.canvas.restore()
        }
        // Napisy i przyciski mają własną warstwę, więc ruch światła ich nie rysuje.
        .graphicsLayer()
}

private fun DrawScope.glassLight(light: CardLight, edge: Float, tint: Color, darkInk: Boolean) {
    val power = light.power()
    val high = size.height
    val sides = Glow.atSides(edge / density, size.width / density)
    // Im bliżej krawędzi, tym więcej światła zebrało się w szkle.
    drawRect(
        Brush.horizontalGradient(0f to tint.copy(alpha = 0.34f), 0.55f to tint.copy(alpha = 0.50f), 1f to tint.copy(alpha = 0.70f), startX = 0f, endX = edge),
        size = Size(edge, high)
    )
    // Reszta karty dostaje tylko poświatę zza krawędzi.
    val spill = 54.dp.toPx()
    val out = (0.22f + 0.20f * power) * sides
    drawRect(
        Brush.horizontalGradient(0f to tint.copy(alpha = out), 0.40f to tint.copy(alpha = out * 0.36f), 1f to tint.copy(alpha = 0f), startX = edge, endX = edge + spill),
        topLeft = Offset(edge, 0f), size = Size(spill, high)
    )
    val bright = lerp(tint, Color.White, if (darkInk) 0.35f else 0.62f)
    // Na jasnym szkle biel by zniknęła, więc krawędzią jest nasycony kolor.
    val core = if (darkInk) Glow.deep(tint) else Color.White
    // Podświetlone szkło świeci na brzegach.
    val rim = 1.6.dp.toPx()
    val round = (light.corner.dp.toPx() - rim / 2f).coerceAtLeast(0f)
    clipRect(right = edge) {
        drawRoundRect(
            Brush.horizontalGradient(0f to bright.copy(alpha = 0.10f), 1f to bright.copy(alpha = 0.35f + 0.50f * power), startX = 0f, endX = edge),
            topLeft = Offset(rim / 2f, rim / 2f), size = Size(size.width - rim, high - rim), cornerRadius = CornerRadius(round), style = Stroke(rim)
        )
        val sweep = light.sweep()
        if (sweep > 0f && sweep < 1f) {
            // Błysk wychodzi zza lewego boku albo zza okładki i gaśnie, dochodząc do krawędzi.
            val wide = 110.dp.toPx()
            val from = light.start().dp.toPx() - wide
            val at = from + (edge - from) * sweep
            val shine = 0.62f * (1f - sweep * sweep * sweep)
            val lean = high * 0.22f
            drawRect(
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0f), 0.72f to Color.White.copy(alpha = shine), 1f to Color.White.copy(alpha = 0f),
                    start = Offset(at - wide * 0.5f, high / 2f), end = Offset(at + wide * 0.5f, high / 2f - lean)
                ),
                size = Size(edge, high)
            )
        }
    }
    // Sama krawędź: miękki blask i cienka jasna linia, która przygasa przy górze i dole karty.
    // Gdy dobiegnie do niej błysk, na chwilę rozbłyska.
    val hit = sin(((light.sweep() - 0.62f) / 0.38f).coerceIn(0f, 1f) * PI.toFloat())
    val halo = (11f + 15f * hit).dp.toPx()
    drawRect(
        Brush.horizontalGradient(0f to bright.copy(alpha = 0f), 0.5f to bright.copy(alpha = (0.16f + 0.26f * power + 0.34f * hit) * sides), 1f to bright.copy(alpha = 0f), startX = edge - halo, endX = edge + halo),
        topLeft = Offset(edge - halo, 0f), size = Size(halo * 2f, high)
    )
    val line = 2.dp.toPx()
    val white = (0.50f + 0.45f * power) * sides
    drawRect(
        Brush.verticalGradient(0f to core.copy(alpha = white * 0.25f), 0.5f to core.copy(alpha = white), 1f to core.copy(alpha = white * 0.25f)),
        topLeft = Offset(edge - line / 2f, 0f), size = Size(line, high)
    )
}

/** W Palecie karty są płaskie, więc światło to spokojny kolor z wyraźną krawędzią. */
private fun DrawScope.flatLight(edge: Float, tint: Color) {
    drawRect(tint, size = Size(edge, size.height), alpha = 0.42f)
    val line = 2.5.dp.toPx()
    drawRect(tint, topLeft = Offset(edge - line, 0f), size = Size(line, size.height), alpha = Glow.atSides(edge / density, size.width / density))
}
