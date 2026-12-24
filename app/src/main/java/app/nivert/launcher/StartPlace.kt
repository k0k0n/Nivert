package app.nivert.launcher

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import android.os.Build
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.text.util.LocalePreferences
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Miasto pogody przy pierwszym uruchomieniu. Podpowiada je strefa czasowa telefonu, bez pytania o lokalizację. */
internal object StartPlace {
    /** Pulpit na start już z miastem ze strefy. Zapisanych ustawień nikt tędy nie zmienia. */
    fun settings(context: Context, zone: String = TimeZone.getDefault().id): LauncherSettings {
        val start = LauncherSettings()
        val place = find(context, zone) ?: return start
        return start.copy(weatherCity = place.name, weatherLat = place.lat, weatherLon = place.lon)
    }

    fun find(context: Context, zone: String): CityResult? = try {
        context.resources.openRawResource(R.raw.zone_cities).bufferedReader().useLines { lines -> parse(lines, zone) }
            // Polska ma w zapisie stałą nazwę, tłumaczoną dopiero na ekranie ([cityTitle]).
            ?.takeIf { it.name != "Europe/Warsaw" }
            ?.let { it.copy(name = cityName(it.name)) }
    } catch (e: Exception) {
        Log.w("Nivert/StartPlace", "Nie udało się dobrać miasta do strefy", e)
        null
    }

    /** Wiersz tabeli: nazwa strefy, szerokość, długość i dawne nazwy tej samej strefy. */
    fun parse(lines: Sequence<String>, zone: String): CityResult? {
        for (line in lines) {
            if (zone !in line) continue
            val part = line.split(' ')
            if (part.size >= 3 && (part[0] == zone || part.subList(3, part.size).contains(zone))) {
                return CityResult(part[0], part[1].toDouble(), part[2].toDouble())
            }
        }
        return null
    }

    private fun cityName(zone: String): String =
        TimeZoneNames.getInstance(ULocale.forLocale(AppText.locale)).getExemplarLocationName(zone)?.takeIf { it.isNotBlank() }
            ?: zone.substringAfterLast('/').replace('_', ' ')
}

enum class TemperatureUnit(@StringRes private val labelRes: Int) {
    AUTO(R.string.automatic_2),
    CELSIUS(R.string.degrees_celsius),
    FAHRENHEIT(R.string.degrees_fahrenheit);

    val label: String get() = str(labelRes)
}

/** Stopnie na ekranie. Pogoda i bateria trzymają zawsze °C, a zamiana jest dopiero przy pisaniu. */
internal object Degrees {
    var fahrenheit by mutableStateOf(false)
        private set

    fun use(context: Context, unit: TemperatureUnit) {
        fahrenheit = when (unit) {
            TemperatureUnit.CELSIUS -> false
            TemperatureUnit.FAHRENHEIT -> true
            TemperatureUnit.AUTO -> phoneUsesFahrenheit(phoneLocale(context))
        }
    }

    /** Android 14 ma osobny wybór jednostki. Na starszych decyduje kraj. */
    fun phoneUsesFahrenheit(locale: Locale): Boolean =
        LocalePreferences.getTemperatureUnit(locale) == LocalePreferences.TemperatureUnit.FAHRENHEIT

    /** Język telefonu, a nie samego Niverta: „angielski” wybrany w aplikacji nie mówi nic o kraju. */
    private fun phoneLocale(context: Context): Locale {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.systemLocales?.get(0)?.let { return it }
        }
        return Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
    }

    fun value(celsius: Double): Int = (if (fahrenheit) celsius * 1.8 + 32.0 else celsius).roundToInt()

    fun text(celsius: Double): String = "${value(celsius)}°"

    /** Dokładniej i z literą, dla temperatury telefonu i baterii. */
    fun precise(celsius: Float): String {
        val shown = if (fahrenheit) celsius * 1.8f + 32f else celsius
        return "${"%.1f".format(Locale.US, shown)}°${if (fahrenheit) "F" else "C"}"
    }

    /** Kto widzi Fahrenheity, ten liczy też wiatr w milach. */
    fun wind(kmh: Int): String = if (fahrenheit) "${(kmh * 0.621371).roundToInt()} mph" else "$kmh km/h"
}
