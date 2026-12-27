package app.nivert.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

// Palec na pogodzie: przetarcie mgły i strącenie śnieżnej czapy. Śnieg odrasta, a mgła po chwili wraca.

/** Co palec zrobił z pogodą na jednej karcie. Wszystko w pikselach karty, czas w sekundach. */
internal class GlassTouch {
    private class Spot(val x: Float, val y: Float, val born: Float)

    /** Bryłka śniegu w locie. */
    class Clump(val x: Float, val born: Float, val size: Float, val drift: Float)

    private val spots = ArrayDeque<Spot>()
    val clumps = ArrayList<Clump>()

    /** Ile śniegu leży w każdej kolumnie przy górnej krawędzi, od 0 do 1. */
    val cap = FloatArray(COLUMNS) { 1f }
    private var now = 0f

    /** Ślad palca od [from] do [to], z kropkami co [step], żeby był ciągły. */
    fun wipe(from: Offset, to: Offset, step: Float) {
        val count = ceil((to - from).getDistance() / step).toInt().coerceAtLeast(1)
        for (i in 1..count) {
            val at = from + (to - from) * (i / count.toFloat())
            spots.addLast(Spot(at.x, at.y, now))
        }
        while (spots.size > SPOTS) spots.removeFirst()
    }

    /** Palec przy górnej krawędzi strąca czapę w swojej okolicy. */
    fun brush(at: Offset, width: Float, reach: Float) {
        if (at.y > reach || width <= 0f) return
        for (i in cap.indices) {
            val x = (i + 0.5f) / COLUMNS * width
            if (abs(x - at.x) < reach && cap[i] > 0.2f) {
                clumps.add(Clump(x, now, cap[i], (i % 3 - 1) * 0.3f))
                cap[i] = 0f
            }
        }
    }

    /** Posuwa czas. True, dopóki coś się jeszcze zmienia. */
    fun step(dt: Float): Boolean {
        now += dt
        while (spots.isNotEmpty() && now - spots.first().born >= KEEP_S + FADE_S) spots.removeFirst()
        clumps.removeAll { now - it.born >= FALL_S }
        var growing = false
        for (i in cap.indices) {
            if (cap[i] >= 1f) continue
            cap[i] = (cap[i] + dt / GROW_S).coerceAtMost(1f)
            growing = growing || cap[i] < 1f
        }
        return growing || spots.isNotEmpty() || clumps.isNotEmpty()
    }

    /** Kropki śladu jako x, y, siła. True, gdy jest co przecierać. */
    fun spotsInto(out: FloatArray): Boolean {
        out.fill(0f)
        spots.forEachIndexed { i, spot ->
            out[i * 3] = spot.x
            out[i * 3 + 1] = spot.y
            out[i * 3 + 2] = ((KEEP_S + FADE_S - (now - spot.born)) / FADE_S).coerceIn(0f, 1f)
        }
        return spots.isNotEmpty()
    }

    fun age(clump: Clump): Float = now - clump.born

    /** Grubość śniegu w miejscu [u] od 0 (lewa) do 1 (prawa), wygładzona między kolumnami. */
    fun levelAt(u: Float): Float {
        val at = (u * COLUMNS - 0.5f).coerceIn(0f, COLUMNS - 1f)
        val left = floor(at).toInt()
        val right = (left + 1).coerceAtMost(COLUMNS - 1)
        return cap[left] + (cap[right] - cap[left]) * (at - left)
    }

    companion object {
        const val SPOTS = 48
        const val COLUMNS = 16
        const val KEEP_S = 5f
        const val FADE_S = 4f
        const val GROW_S = 12f
        const val FALL_S = 0.8f
    }
}

/** Stan dotyku razem z tym, co każe karcie narysować się od nowa. */
@Stable
internal class WeatherTouch(private val snow: Float) {
    val glass = GlassTouch()
    val spots = FloatArray(GlassTouch.SPOTS * 3)
    val shape = SnowShape()
    var frame by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)

    fun changed() {
        busy = true
        frame++
    }

    fun tick(dt: Float): Boolean = glass.step(dt).also { frame++ }

    val snowy: Boolean get() = snow > 0f

    /** Grubość czapy: przy słabym śniegu cieńsza. */
    val depth: Float get() = 0.6f + 0.4f * snow
}

/** Null, gdy nie ma mgły ani śniegu albo karta nie ma szkła z pogodą. Wtedy gesty zostają nietknięte. */
@Composable
internal fun rememberWeatherTouch(weather: WeatherData?, enabled: Boolean): WeatherTouch? {
    val sky = weather?.let { GlassWeather.of(it.weatherCode, it.tempC, it.isDay) } ?: return null
    val glassOn = LocalLiquidLens.current && lensSupported() && LocalWallpaperRims.current?.clear == true
    if (!enabled || !glassOn || (sky.fog <= 0f && sky.snow <= 0f)) return null
    val touch = remember(sky.snow) { WeatherTouch(sky.snow) }
    LaunchedEffect(touch, touch.busy) {
        if (!touch.busy) return@LaunchedEffect
        var last = withFrameNanos { it }
        do {
            val now = withFrameNanos { it }
            val step = ((now - last) / 1e9f).coerceAtMost(0.1f)
            last = now
        } while (touch.tick(step))
        touch.busy = false
    }
    return touch
}

/**
 * Na karcie z mgłą albo śniegiem długie przytrzymanie (edycja) czeka dłużej, bo przy zwykłych 0,4 s zostawałaby
 * ledwie chwila na to, żeby przytrzymać i zacząć przecierać. Musi otaczać całą kartę.
 */
@Composable
internal fun WipeTiming(touch: WeatherTouch?, content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val timing = remember(usual, touch != null) {
        if (touch == null) usual else object : ViewConfiguration by usual {
            override val longPressTimeoutMillis: Long get() = EDIT_AFTER_MS
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides timing, content = content)
}

private const val EDIT_AFTER_MS = 900L

/** Palec i śnieżna czapa. Musi stać przed `clip`, bo śnieg leży kawałek nad krawędzią karty. */
@Composable
internal fun Modifier.weatherTouch(touch: WeatherTouch, corner: Dp): Modifier {
    val haptics = LocalHapticFeedback.current
    return this
        .wipeGesture(touch, haptics)
        .drawWithContent {
            drawContent()
            if (touch.snowy) {
                touch.frame
                snowCap(touch, minOf(corner.toPx(), size.minDimension / 2f))
            }
        }
}

/** Palec ma chwilę postać, zanim ruch zacznie przecierać. Szybki ruch dalej należy do pulpitu. */
private const val ARM_MS = 200L

/** Przytrzymaj chwilę i przetrzyj. Dłuższe przytrzymanie bez ruchu dalej włącza edycję. */
private fun Modifier.wipeGesture(touch: WeatherTouch, haptics: HapticFeedback): Modifier = pointerInput(touch) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        fun PointerEvent.mine(): PointerInputChange? = changes.firstOrNull { it.id == down.id }
        fun PointerInputChange.moved() = (position - down.position).getDistance() > viewConfiguration.touchSlop

        val leftEarly = withTimeoutOrNull(ARM_MS) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).mine() ?: break
                if (!change.pressed || change.moved()) break
            }
            true
        }
        if (leftEarly != null) return@awaitEachGesture

        var change = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis - ARM_MS) {
            var found: PointerInputChange? = null
            while (found == null) {
                val next = awaitPointerEvent(PointerEventPass.Initial).mine() ?: break
                if (!next.pressed) break
                if (next.moved()) found = next
            }
            found
        } ?: return@awaitEachGesture

        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        var last = down.position
        while (change.pressed) {
            touch.glass.wipe(last, change.position, 12.dp.toPx())
            touch.glass.brush(change.position, size.width.toFloat(), 30.dp.toPx())
            touch.changed()
            last = change.position
            change.consume()
            change = awaitPointerEvent(PointerEventPass.Initial).mine() ?: break
        }
        // Puszczenie też jest zjedzone, żeby po przetarciu nie otworzyła się pogoda.
        change.consume()
    }
}

/** Jak nisko jest krawędź karty w miejscu [x]: przy bokach schodzi razem z zaokrąglonym rogiem. */
private fun edgeAt(x: Float, width: Float, corner: Float): Float {
    val d = minOf(x, width - x)
    if (d >= corner) return 0f
    val across = corner - d
    return corner - sqrt((corner * corner - across * across).coerceAtLeast(0f))
}

/** Kształt czapy. Liczony od nowa tylko wtedy, gdy śnieg albo karta się zmieniły, i zawsze w tym samym miejscu pamięci. */
internal class SnowShape {
    val path = Path()
    private val lower = FloatArray(SAMPLES + 1)
    private var frame = -1
    private var width = 0f
    private var corner = 0f
    private var dp = 0f

    /** Fałsz, gdy na tak wąskiej karcie nie ma miejsca na śnieg. */
    fun update(touch: WeatherTouch, width: Float, corner: Float, dp: Float): Boolean {
        val from = corner * 0.22f
        val to = width - from
        if (to <= from) return false
        if (frame == touch.frame && this.width == width && this.corner == corner && this.dp == dp) return true
        frame = touch.frame
        this.width = width
        this.corner = corner
        this.dp = dp
        path.rewind()
        for (i in 0..SAMPLES) {
            val x = from + (to - from) * i / SAMPLES
            val taper = (minOf(x - from, to - x) / (22f * dp)).coerceIn(0f, 1f)
            val wide = 0.5f + 0.5f * sin(x / (19f * dp))
            val fine = 0.5f + 0.5f * sin(x / (7.3f * dp) + 2f)
            val level = touch.glass.levelAt(x / width) * taper * touch.depth * dp
            val edge = edgeAt(x, width, corner)
            val upper = edge - (2.5f + 3.5f * wide + 1.5f * fine) * level
            if (i == 0) path.moveTo(x, upper) else path.lineTo(x, upper)
            lower[i] = edge + (2f + 4f * (1f - wide) + 2f * fine * wide) * level
        }
        for (i in SAMPLES downTo 0) path.lineTo(from + (to - from) * i / SAMPLES, lower[i])
        path.close()
        return true
    }

    private companion object {
        const val SAMPLES = 48
    }
}

/** Czapa na górnej krawędzi, która idzie za zaokrąglonym rogiem, i bryłki, które z niej spadają. */
private fun DrawScope.snowCap(touch: WeatherTouch, corner: Float) {
    val dp = density
    if (!touch.shape.update(touch, size.width, corner, dp)) return
    val snow = touch.shape.path
    translate(top = 2f * dp) { drawPath(snow, Color(0x3828406A)) }
    drawPath(snow, Color(0xF2FFFFFF))

    for (clump in touch.glass.clumps) {
        val age = touch.glass.age(clump)
        val left = (1f - age / GlassTouch.FALL_S).coerceIn(0f, 1f)
        val at = Offset(clump.x + clump.drift * age * 60f * dp, edgeAt(clump.x, size.width, corner) + 450f * dp * age * age)
        val radius = (2f + 3f * clump.size) * dp
        drawCircle(Color.White.copy(alpha = 0.92f * left), radius, at)
        drawCircle(Color.White.copy(alpha = 0.75f * left), radius * 0.55f, at + Offset(radius, -radius * 0.7f))
    }
}
