package app.nivert.launcher

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/** Bez dotyku czujnik przechyłu ma zgasnąć, a pulpit wrócić na środek. Dotyk i powrót na pulpit go budzą. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenRestTest {
    /** Zmiany stanu po poprzednich testach. Reguła Compose czeka na ich zatwierdzenie, zanim test ruszy, i sama by się nie doczekała. */
    @get:Rule(order = 0) val leftovers = object : ExternalResource() {
        override fun before() = Snapshot.sendApplyNotifications()
    }
    @get:Rule(order = 1) val rule = createEmptyComposeRule()
    private val sensors = shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(SensorManager::class.java))
    private val gravity = ShadowSensor.newInstance(Sensor.TYPE_GRAVITY)
    private val rest = ScreenRest()
    private var finger by mutableStateOf(false)
    private lateinit var tilt: State<TiltState>

    private fun pass(ms: Long) = repeat((ms / 16).toInt() + 1) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun lean(x: Float) = sensors.sendSensorEventToListeners(
        SensorEventBuilder.newBuilder().setSensor(gravity).setTimestamp(1L).setValues(floatArrayOf(x, 0f, 9.81f)).build()
    )

    @Test fun tiltSleepsWithoutTouchAndWakesUp() {
        rule.mainClock.autoAdvance = false
        sensors.addSensor(gravity)
        val launcher = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        launcher.get().setContent {
            tilt = rememberDepthTiltState(enabled = true, isRestingProvider = { rest.resting })
            LaunchedEffect(Unit) { rest.watch(launcher.get()) { finger } }
        }
        pass(200)
        assertEquals("czujnik działa od razu", 1, sensors.listeners.size)
        lean(0f)
        lean(-3f)
        pass(300)
        assertTrue("pulpit się przechylił: ${tilt.value}", tilt.value.x > 0.1f)

        pass(ScreenRest.REST_MS - 1_000)
        assertFalse(rest.resting)
        pass(1_500)
        assertTrue(rest.resting)
        assertEquals("czujnik śpi", 0, sensors.listeners.size)
        pass(1_000)
        assertEquals("pulpit na środku", TiltState(0f, 0f), tilt.value)

        finger = true
        pass(50)
        assertFalse(rest.resting)
        assertEquals("dotyk budzi", 1, sensors.listeners.size)
        pass(12_000)
        assertFalse("palec na ekranie to nie spoczynek", rest.resting)
        finger = false
        pass(ScreenRest.REST_MS + 500)
        assertEquals(0, sensors.listeners.size)

        launcher.pause()
        pass(100)
        launcher.resume()
        pass(100)
        assertEquals("powrót na pulpit budzi", 1, sensors.listeners.size)
        launcher.pause()
        assertEquals("w tle czujnik nie działa", 0, sensors.listeners.size)
        launcher.stop().destroy()
    }
}
