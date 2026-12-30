package app.nivert.launcher

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

data class TiltState(
    val x: Float = 0f,
    val y: Float = 0f
)

/**
 * Przechył telefonu względem pozycji, w której ktoś go trzyma. Ta pozycja powoli podąża za ręką, więc obraz sam wraca na środek.
 * Wspólne dla pulpitu i ekranu blokady.
 */
internal class PhoneLean {
    private val rotMatrix = FloatArray(9)
    private val neutralMatrix = FloatArray(9)
    private var known = false

    fun reset() {
        known = false
    }

    /** Null przy pierwszym odczycie, bo dopiero on mówi, jak telefon jest trzymany. */
    fun read(rotationVector: FloatArray): TiltState? {
        SensorManager.getRotationMatrixFromVector(rotMatrix, rotationVector)
        if (!known) {
            System.arraycopy(rotMatrix, 0, neutralMatrix, 0, 9)
            known = true
            return null
        }
        // Gimbal-lock-free relative rotation in device tangent space: R_rel = neutralMatrix^T * rotMatrix
        val relSinX = neutralMatrix[0] * rotMatrix[2] + neutralMatrix[3] * rotMatrix[5] + neutralMatrix[6] * rotMatrix[8]
        val relSinY = -(neutralMatrix[1] * rotMatrix[2] + neutralMatrix[4] * rotMatrix[5] + neutralMatrix[7] * rotMatrix[8])

        // Smoothly recenter neutral pose (~0.7s half-life at 30Hz) so tilt never gets stuck sideways
        val blend = 0.053f
        for (k in 0..8) neutralMatrix[k] += (rotMatrix[k] - neutralMatrix[k]) * blend
        orthonormalize3x3(neutralMatrix)
        val maxSin = 0.36f
        return TiltState((relSinX / maxSin).coerceIn(-1f, 1f), (relSinY / maxSin).coerceIn(-1f, 1f))
    }

    private fun orthonormalize3x3(m: FloatArray) {
        val len0 = sqrt(m[0] * m[0] + m[3] * m[3] + m[6] * m[6])
        if (len0 < 1e-5f) return
        m[0] /= len0; m[3] /= len0; m[6] /= len0

        val dot01 = m[0] * m[1] + m[3] * m[4] + m[6] * m[7]
        m[1] -= dot01 * m[0]
        m[4] -= dot01 * m[3]
        m[7] -= dot01 * m[6]
        val len1 = sqrt(m[1] * m[1] + m[4] * m[4] + m[7] * m[7])
        if (len1 < 1e-5f) return
        m[1] /= len1; m[4] /= len1; m[7] /= len1

        m[2] = m[3] * m[7] - m[6] * m[4]
        m[5] = m[6] * m[1] - m[0] * m[7]
        m[8] = m[0] * m[4] - m[3] * m[1]
    }
}

private class TiltTargetHolder {
    @Volatile var targetX: Float = 0f
    @Volatile var targetY: Float = 0f
    @Volatile var isActive: Boolean = false
}

val LocalTiltState = staticCompositionLocalOf<State<TiltState>> {
    mutableStateOf(TiltState())
}

fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

private object CachedSquircleShape : Shape {
    private const val STEPS = 48
    private val unitX = FloatArray(STEPS + 1)
    private val unitY = FloatArray(STEPS + 1)

    // Small lock-free cache keyed by quantized pixel dimensions (widthPx shl 16) or heightPx
    private val outlineCache = object : LinkedHashMap<Long, Outline.Generic>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Outline.Generic>?): Boolean =
            size > 24
    }

    init {
        val exp = 0.40
        for (i in 0..STEPS) {
            val angle = (2.0 * PI * i) / STEPS
            val c = cos(angle)
            val s = sin(angle)
            unitX[i] = (sign(c) * abs(c).pow(exp)).toFloat()
            unitY[i] = (sign(s) * abs(s).pow(exp)).toFloat()
        }
    }

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val wInt = size.width.roundToInt().coerceAtLeast(1)
        val hInt = size.height.roundToInt().coerceAtLeast(1)
        val key = (wInt.toLong() shl 32) or (hInt.toLong() and 0xFFFFFFFFL)

        synchronized(outlineCache) {
            outlineCache[key]?.let { return it }
        }

        val rx = size.width / 2f
        val ry = size.height / 2f
        val path = Path().apply {
            for (i in 0..STEPS) {
                val x = rx + unitX[i] * rx
                val y = ry + unitY[i] * ry
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        val outline = Outline.Generic(path)
        synchronized(outlineCache) {
            outlineCache[key] = outline
        }
        return outline
    }
}

val SmoothSquircleShape: Shape = CachedSquircleShape

private val RoundedIconShape: Shape = RoundedCornerShape(percent = 22)
private val TeardropIconShape: Shape = RoundedCornerShape(
    topStartPercent = 50,
    topEndPercent = 50,
    bottomStartPercent = 50,
    bottomEndPercent = 14
)
private val SquareIconShape: Shape = RoundedCornerShape(percent = 10)

fun IconShapeOption.toComposeShape(): Shape = when (this) {
    IconShapeOption.SQUIRCLE -> SmoothSquircleShape
    IconShapeOption.ROUND -> CircleShape
    IconShapeOption.ROUNDED -> RoundedIconShape
    IconShapeOption.TEARDROP -> TeardropIconShape
    IconShapeOption.SQUARE -> SquareIconShape
}

/** Róg zaokrąglonego prostokąta najbliższy kształtowi ikony. Null dla łezki, bo ma różne rogi. */
internal fun IconShapeOption.glassCorner(size: Dp): Dp? = when (this) {
    IconShapeOption.SQUIRCLE -> size * 0.23f
    IconShapeOption.ROUND -> size * 0.50f
    IconShapeOption.ROUNDED -> size * 0.22f
    IconShapeOption.SQUARE -> size * 0.10f
    IconShapeOption.TEARDROP -> null
}

@Composable
fun rememberDepthTiltState(
    enabled: Boolean,
    isPausedProvider: () -> Boolean = { false },
    isRestingProvider: () -> Boolean = { false }
): State<TiltState> {
    val context = LocalContext.current
    val tiltState = remember { mutableStateOf(TiltState()) }
    val latestPausedProvider by rememberUpdatedState(isPausedProvider)
    val latestRestingProvider by rememberUpdatedState(isRestingProvider)
    val scope = rememberCoroutineScope()

    // Thread-safe volatile bridge: written by the sensor, read by the Compose frame loop
    val targetHolder = remember { TiltTargetHolder() }
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            targetHolder.targetX = 0f
            targetHolder.targetY = 0f
            targetHolder.isActive = false
            if (tiltState.value.x != 0f || tiltState.value.y != 0f) {
                tiltState.value = TiltState(0f, 0f)
            }
            return@DisposableEffect onDispose {}
        }

        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gravitySensor = if (rotationSensor == null) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        } else {
            null
        }
        val activeSensor = rotationSensor ?: gravitySensor

        if (sensorManager == null || activeSensor == null) {
            return@DisposableEffect onDispose {}
        }

        val turned = PhoneLean()
        var initialized = false
        var wasPaused = false
        var neutralGravX = 0f
        var neutralGravY = 0f
        var isRegistered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                updateTarget(event)
                val shown = tiltState.value
                if (TiltRest.shouldWake(targetHolder.targetX, targetHolder.targetY, shown.x, shown.y)) wake.trySend(Unit)
            }

            private fun updateTarget(event: SensorEvent) {
                if (latestPausedProvider()) {
                    wasPaused = true
                    targetHolder.targetX = 0f
                    targetHolder.targetY = 0f
                    return
                }
                if (wasPaused) {
                    wasPaused = false
                    initialized = false
                }

                if (activeSensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
                    activeSensor.type == Sensor.TYPE_ROTATION_VECTOR
                ) {
                    if (!initialized) turned.reset()
                    initialized = true
                    val lean = turned.read(event.values) ?: return
                    targetHolder.targetX = lean.x
                    targetHolder.targetY = lean.y
                } else {
                    val rawX = (-event.values[0] / 9.81f)
                    val rawY = (event.values[1] / 9.81f)
                    if (!initialized) {
                        neutralGravX = rawX
                        neutralGravY = rawY
                        initialized = true
                        return
                    }
                    neutralGravX += (rawX - neutralGravX) * 0.058f
                    neutralGravY += (rawY - neutralGravY) * 0.058f
                    targetHolder.targetX = ((rawX - neutralGravX) / 0.34f).coerceIn(-1f, 1f)
                    targetHolder.targetY = ((rawY - neutralGravY) / 0.34f).coerceIn(-1f, 1f)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun register() {
            if (!isRegistered) {
                initialized = false
                wasPaused = false
                targetHolder.targetX = 0f
                targetHolder.targetY = 0f
                sensorManager.registerListener(listener, activeSensor, TiltRest.SENSOR_PERIOD_US)
                isRegistered = true
                targetHolder.isActive = true
            }
        }

        fun unregister() {
            if (isRegistered) {
                sensorManager.unregisterListener(listener)
                isRegistered = false
                targetHolder.isActive = false
                targetHolder.targetX = 0f
                targetHolder.targetY = 0f
                if (tiltState.value.x != 0f || tiltState.value.y != 0f) {
                    tiltState.value = TiltState(0f, 0f)
                }
            }
        }

        /** Czujnik gaśnie, a pulpit wraca na środek płynnie, a nie skokiem jak przy wyjściu z launchera. */
        fun doze() {
            if (!isRegistered) return
            sensorManager.unregisterListener(listener)
            isRegistered = false
            targetHolder.isActive = false
            targetHolder.targetX = 0f
            targetHolder.targetY = 0f
            wake.trySend(Unit)
        }

        var watching: Job? = null
        whileResumed(
            context,
            start = {
                watching?.cancel()
                register()
                watching = scope.launch { snapshotFlow { latestRestingProvider() }.collect { if (it) doze() else register() } }
            },
            stop = {
                watching?.cancel()
                unregister()
            }
        )
    }

    // Wygładzanie śpi, dopóki czujnik nie zgłosi wyraźnego ruchu: bez odpytywania i bez pracy w tle.
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            wake.receive()
            var smoothX = tiltState.value.x
            var smoothY = tiltState.value.y
            var lastNanos = 0L
            while (!TiltRest.isSettled(targetHolder.targetX, targetHolder.targetY, smoothX, smoothY)) {
                withFrameNanos { frameNanos ->
                    val dtSec = if (lastNanos == 0L) {
                        1f / 60f
                    } else {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    }
                    if (dtSec < TiltRest.MIN_FRAME_SEC) return@withFrameNanos
                    lastNanos = frameNanos
                    // Po wyjściu z launchera nachylenie jest zerowane z boku, więc liczymy od tego, co widać.
                    smoothX = tiltState.value.x
                    smoothY = tiltState.value.y
                    val alpha = 1f - exp(-dtSec * 15f)
                    smoothX += (targetHolder.targetX - smoothX) * alpha
                    smoothY += (targetHolder.targetY - smoothY) * alpha
                    tiltState.value = TiltState(x = smoothX, y = smoothY)
                }
            }
            // Powrót do pozycji neutralnej kończy się dokładnie na zerze.
            if (targetHolder.targetX == 0f && targetHolder.targetY == 0f && (smoothX != 0f || smoothY != 0f)) {
                tiltState.value = TiltState(0f, 0f)
            }
        }
    }

    return tiltState
}

fun Modifier.convex3DIconOverlay(
    shape: Shape,
    depth3DMode: Depth3DMode,
    isHighlighted: Boolean,
    isGlassMode: Boolean,
    tiltState: State<TiltState>,
    prismEnabled: Boolean = true
): Modifier = if (ActiveTheme.isFlat && depth3DMode == Depth3DMode.OFF) this else this.drawWithCache {
    val strength = depth3DMode.bevelStrength
    // Motywy bez szkła: ta sama wypukłość i ruch, ale delikatniejsza krawędź.
    val rimAlpha = if (ActiveTheme.isFlat && !isHighlighted) 0.35f else 1f
    val outline = shape.createOutline(size, layoutDirection, this)
    val strokeStyle = Stroke(
        width = (if (strength > 0f) {
            if (isHighlighted) 3.2.dp else 2.2.dp
        } else {
            if (isHighlighted) 2.8.dp else 1.6.dp
        }).toPx()
    )

    val topBevel = if (strength > 0f) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.24f * strength),
                0.18f to Color.White.copy(alpha = 0.04f * strength),
                0.35f to Color.Transparent
            )
        )
    } else {
        null
    }

    val padX = size.width * 0.55f
    val padY = size.height * 0.55f
    val oversizedTopLeft = Offset(-padX, -padY)
    val oversizedSize = Size(size.width + padX * 2f, size.height + padY * 2f)

    val cachedSheen = if (strength > 0f) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = (if (isGlassMode) 0.34f else 0.36f) * strength),
                0.24f to Color.White.copy(alpha = 0.14f * strength),
                0.50f to Color.Transparent,
                0.76f to Color.Black.copy(alpha = 0.10f * strength),
                1.0f to Color.Black.copy(alpha = (if (isGlassMode) 0.18f else 0.34f) * strength)
            ),
            start = Offset(x = size.width * 0.10f, y = 0f),
            end = Offset(x = size.width * 0.90f, y = size.height)
        )
    } else {
        null
    }

    val staticRim = when {
        isHighlighted -> GlassStyle.highlightRimBrush
        strength <= 0f -> if (isGlassMode) GlassStyle.rimBrush else GlassStyle.subtleIconRimBrush
        prismEnabled -> {
            val edgeBoost = if (isGlassMode) 1.0f else 0.72f
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = (0.88f * edgeBoost * strength + 0.10f).coerceAtMost(0.98f)),
                    0.24f to Color(0xFFA8E6FF).copy(alpha = 0.58f * edgeBoost * strength),
                    0.50f to Color.White.copy(alpha = 0.10f),
                    0.78f to Color(0xFFFFD4EA).copy(alpha = 0.48f * edgeBoost * strength),
                    1.00f to Color.White.copy(alpha = 0.50f * edgeBoost * strength)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        else -> Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = (if (isGlassMode) 0.86f else 0.62f) * strength + 0.12f),
                0.45f to Color.White.copy(alpha = 0.10f),
                1.0f to Color.White.copy(alpha = (if (isGlassMode) 0.44f else 0.22f) * strength)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    }

    val movingGlintBrush = if (strength > 0f && !isHighlighted) {
        Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (isGlassMode) 0.26f else 0.20f) * strength),
                Color.Transparent
            ),
            center = Offset(size.width * 0.5f, size.height * 0.5f),
            radius = maxOf(size.width, size.height) * 0.65f
        )
    } else {
        null
    }

    onDrawWithContent {
        drawContent()
        if (strength > 0f) {
            val tilt = tiltState.value
            val tiltMag = sqrt(tilt.x * tilt.x + tilt.y * tilt.y)
            val shiftX = tilt.x * size.width * 0.32f * depth3DMode.tiltFactor
            val shiftY = tilt.y * size.height * 0.32f * depth3DMode.tiltFactor
            if (tiltMag < 0.001f) {
                if (cachedSheen != null) drawRect(brush = cachedSheen)
            } else {
                // Smoothly fade glint in proportionally to tilt — zero binary flashing/pulsing!
                val glintAlpha = (tiltMag * 1.4f).coerceIn(0f, 1f)
                clipRect {
                    translate(left = shiftX, top = shiftY) {
                        if (cachedSheen != null) {
                            drawRect(brush = cachedSheen, topLeft = oversizedTopLeft, size = oversizedSize)
                        }
                        if (movingGlintBrush != null && glintAlpha > 0.01f) {
                            drawRect(
                                brush = movingGlintBrush,
                                topLeft = oversizedTopLeft,
                                size = oversizedSize,
                                alpha = glintAlpha
                            )
                        }
                    }
                }
            }
            if (topBevel != null) drawRect(brush = topBevel)
            drawOutline(outline = outline, brush = staticRim, alpha = rimAlpha, style = strokeStyle)
        } else {
            drawOutline(outline = outline, brush = staticRim, alpha = rimAlpha, style = strokeStyle)
        }
    }
}

fun Modifier.liquid3DGlassHighlight(
    depth3DMode: Depth3DMode,
    tiltState: State<TiltState>,
    prismEnabled: Boolean = true,
    /** Połysk pod treścią: postać z tapety przed zegarem nie leży na szkle, więc nie może mieć jego odcienia. */
    under: Boolean = false
): Modifier = if (depth3DMode == Depth3DMode.OFF) this else this.drawWithCache {
    val strength = depth3DMode.bevelStrength
    val padX = size.width * 0.45f
    val padY = size.height * 0.45f
    val oversizedTopLeft = Offset(-padX, -padY)
    val oversizedSize = Size(size.width + padX * 2f, size.height + padY * 2f)

    val cachedSweep = if (strength > 0f) {
        if (prismEnabled) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.19f * strength),
                    0.22f to Color(0xFFA8E6FF).copy(alpha = 0.07f * strength),
                    0.55f to Color.Transparent,
                    0.84f to Color(0xFFFFD4EA).copy(alpha = 0.06f * strength),
                    1.00f to Color.Black.copy(alpha = 0.10f * strength)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.16f * strength),
                    0.35f to Color.White.copy(alpha = 0.03f * strength),
                    0.70f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = 0.10f * strength)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
    } else {
        null
    }

    fun DrawScope.shine() {
        if (strength <= 0f || cachedSweep == null) return
        val tilt = tiltState.value
        val shiftX = tilt.x * size.width * 0.26f * depth3DMode.tiltFactor
        val shiftY = tilt.y * size.height * 0.26f * depth3DMode.tiltFactor
        if (abs(shiftX) < 0.1f && abs(shiftY) < 0.1f) {
            drawRect(brush = cachedSweep)
            return
        }
        clipRect {
            translate(left = shiftX, top = shiftY) {
                drawRect(brush = cachedSweep, topLeft = oversizedTopLeft, size = oversizedSize)
            }
        }
    }
    onDrawWithContent {
        if (under) shine()
        drawContent()
        if (!under) shine()
    }
}
