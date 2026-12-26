package app.nivert.launcher

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class StartPlaceTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun start() { AppText.app = app }
    @After fun stop() { Degrees.use(app, TemperatureUnit.CELSIUS); AppText.app = null }

    @Test
    fun freshStartTakesTheCityFromTheTimeZone() {
        val home = StartPlace.settings(app, "America/New_York")
        assertEquals("New York", home.weatherCity)
        assertEquals(40.7, home.weatherLat, 0.1)
        assertEquals(-74.0, home.weatherLon, 0.1)
        assertEquals("dawna nazwa strefy", 22.5, StartPlace.settings(app, "Asia/Calcutta").weatherLat, 0.1)
    }

    @Test
    fun polandAndUnknownZonesKeepTheDefaultCity() {
        listOf("Europe/Warsaw", "Etc/UTC", "GMT+02:00", "UTC").forEach { zone ->
            assertEquals(zone, LauncherSettings(), StartPlace.settings(app, zone))
        }
    }

    @Test
    fun partOfAZoneNameIsNotEnough() {
        val table = sequenceOf("America/Indiana/Knox 41.3 -86.6 America/Knox_IN", "Europe/Kyiv 50.4 30.5 Europe/Kiev")
        assertNull(StartPlace.parse(table, "Europe/Ky"))
        assertEquals("Europe/Kyiv", StartPlace.parse(table, "Europe/Kiev")?.name)
    }

    @Test
    fun unitsFollowThePhoneUntilChosenByHand() {
        assertTrue(Degrees.phoneUsesFahrenheit(Locale.US))
        listOf("pl-PL", "en-GB", "de-DE", "en-CA").forEach { assertFalse(it, Degrees.phoneUsesFahrenheit(Locale.forLanguageTag(it))) }
        Degrees.use(app, TemperatureUnit.FAHRENHEIT)
        assertEquals("69°", Degrees.text(20.4))
        assertEquals("89.6°F", Degrees.precise(32f))
        Degrees.use(app, TemperatureUnit.CELSIUS)
        assertEquals("20°", Degrees.text(20.4))
        assertEquals("32.0°C", Degrees.precise(32f))
    }

    @Test
    fun windFollowsTheCountryNotTheDegrees() {
        fun shown(tag: String, unit: TemperatureUnit = TemperatureUnit.AUTO): String {
            Degrees.use(Locale.forLanguageTag(tag), unit)
            return "${Degrees.precise(20f)}, ${Degrees.wind(40)}"
        }
        assertEquals("68.0°F, 25 mph", shown("en-US"))
        assertEquals("20.0°C, 25 mph", shown("en-GB"))
        assertEquals("20.0°C, 40 km/h", shown("pl-PL"))
        assertEquals("ręczny wybór stopni nie rusza wiatru", "68.0°F, 40 km/h", shown("de-DE", TemperatureUnit.FAHRENHEIT))
    }
}
