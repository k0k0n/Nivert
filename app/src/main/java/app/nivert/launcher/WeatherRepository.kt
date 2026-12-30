package app.nivert.launcher

import android.util.Log
import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class HourlyForecast(
    val hourLabel: String,
    val tempC: Double,
    val weatherCode: Int,
    val rainChance: Int = 0
)

/** Godzina na wykresie otwartej pogody. [day] liczony od dzisiaj w mieście z prognozy. */
data class HourPoint(
    val day: Int,
    val hour: Int,
    val tempC: Double,
    val weatherCode: Int,
    val rainChance: Int,
    val windKmh: Int,
    val isDay: Boolean
) {
    val label: String get() = AppText.clock(hour.toString().padStart(2, '0') + ":00")
}

data class DailyForecast(
    val dayLabel: String,
    val minC: Double,
    val maxC: Double,
    val weatherCode: Int,
    val rainChance: Int = 0
)

data class WeatherData(
    val cityName: String,
    val tempC: Double,
    val minC: Double,
    val maxC: Double,
    val weatherCode: Int,
    val windKmh: Int,
    val humidity: Int,
    val hourly: List<HourlyForecast>,
    val daily: List<DailyForecast> = emptyList(),
    val sunrise: String = "",
    val sunset: String = "",
    val feelsC: Double = tempC,
    val isDay: Boolean = true,
    /** Wszystkie godziny pobranych dni. */
    val hours: List<HourPoint> = emptyList(),
    val nowHour: Int = 0,
    val sun: SunTimes? = null,
    /** Dzień, od którego liczą się [hours], i strefa miasta. */
    val firstDay: LocalDate? = null,
    val offsetS: Int? = null
) {
    /** Dzisiaj to najbliższa doba od tej godziny, a kolejne dni od północy do północy. */
    fun hoursOf(day: Int): List<HourPoint> =
        if (day == 0) hours.dropWhile { it.day == 0 && it.hour < nowHour }.take(24) else hours.filter { it.day == day }
}

data class CityResult(
    val name: String,
    val lat: Double,
    val lon: Double
)

object WeatherHub {
    private val _weather = MutableStateFlow<WeatherData?>(null)
    val weather: StateFlow<WeatherData?> = _weather.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private var lastFetchMs: Long = 0L
    private var lastCoordsKey: String = ""

    suspend fun refreshIfNeeded(settings: LauncherSettings, force: Boolean = false) {
        val key = "${settings.weatherCity}_${settings.weatherLat}_${settings.weatherLon}"
        val now = System.currentTimeMillis()
        if (!force && key == lastCoordsKey && _weather.value != null && now - lastFetchMs < 20 * 60 * 1000L) {
            return
        }

        _isLoading.value = true
        try {
            val fetched = fetchOpenMeteo(
                city = cityTitle(settings.weatherCity),
                lat = settings.weatherLat,
                lon = settings.weatherLon
            )
            if (fetched != null) {
                _weather.value = fetched
                lastFetchMs = now
                lastCoordsKey = key
            }
        } finally {
            _isLoading.value = false
        }
    }

    suspend fun searchCity(query: String): CityResult? = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext null
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val urlStr = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=${AppText.locale.language}&format=json"
            val json = httpGet(urlStr) ?: return@withContext null
            val root = JSONObject(json)
            val results = root.optJSONArray("results") ?: return@withContext null
            if (results.length() == 0) return@withContext null
            val first = results.getJSONObject(0)
            CityResult(
                name = first.optString("name", trimmed),
                lat = first.getDouble("latitude"),
                lon = first.getDouble("longitude")
            )
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchFreshDeviceLocation(context: Context): Location? = withContext(Dispatchers.IO) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val liveProviders = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                add(LocationManager.NETWORK_PROVIDER)
                add(LocationManager.GPS_PROVIDER)
            }
            for (provider in liveProviders) {
                val enabled = try {
                    lm.isProviderEnabled(provider)
                } catch (_: Exception) {
                    provider == "fused"
                }
                if (!enabled) continue
                val freshLoc = withTimeoutOrNull(4200L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation {
                            try { signal.cancel() } catch (_: Exception) {}
                        }
                        try {
                            lm.getCurrentLocation(
                                provider,
                                signal,
                                context.mainExecutor
                            ) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (freshLoc != null) {
                    return@withContext freshLoc
                }
            }
        }

        val fallbackProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var bestLocation: Location? = null
        for (provider in fallbackProviders) {
            try {
                val loc = lm.getLastKnownLocation(provider)
                if (loc != null && (bestLocation == null || loc.time > bestLocation.time)) {
                    bestLocation = loc
                }
            } catch (e: Exception) {
                Log.w("Nivert/Weather", "Nieoczekiwany błąd operacji", e)
            }
        }
        bestLocation
    }

    @SuppressLint("MissingPermission")
    suspend fun detectDeviceLocation(context: Context): CityResult? = withContext(Dispatchers.IO) {
        try {
            val location = fetchFreshDeviceLocation(context) ?: return@withContext null
            var cityName = str(R.string.my_location)
            try {
                @Suppress("DEPRECATION")
                val addresses = Geocoder(context, AppText.locale)
                    .getFromLocation(location.latitude, location.longitude, 1)
                val addr = addresses?.firstOrNull()
                cityName = addr?.locality ?: addr?.subAdminArea ?: addr?.adminArea ?: cityName
            } catch (e: Exception) {
                Log.w("Nivert/Weather", "Nieoczekiwany błąd operacji", e)
            }
            CityResult(
                name = cityName,
                lat = location.latitude,
                lon = location.longitude
            )
        } catch (e: CancellationException) {
            // Anulowanie korutyny musi dojść do wywołującego — nie zamieniamy go na „brak lokalizacji”.
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchOpenMeteo(
        city: String,
        lat: Double,
        lon: Double
    ): WeatherData? = withContext(Dispatchers.IO) {
        try {
            val urlStr = String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                    "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,apparent_temperature,is_day" +
                    "&hourly=temperature_2m,weather_code,precipitation_probability,wind_speed_10m,is_day" +
                    "&daily=temperature_2m_max,temperature_2m_min,weather_code,sunrise,sunset,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=5",
                lat,
                lon
            )
            val body = httpGet(urlStr) ?: return@withContext null
            val root = JSONObject(body)
            val current = root.getJSONObject("current")
            val daily = root.getJSONObject("daily")
            val hourlyObj = root.getJSONObject("hourly")

            val tempC = current.getDouble("temperature_2m")
            val humidity = current.optInt("relative_humidity_2m", 0)
            val weatherCode = current.optInt("weather_code", 0)
            val windKmh = current.optDouble("wind_speed_10m", 0.0).roundToInt()

            val maxArr = daily.getJSONArray("temperature_2m_max")
            val minArr = daily.getJSONArray("temperature_2m_min")
            val maxC = maxArr.getDouble(0)
            val minC = minArr.getDouble(0)

            val times = hourlyObj.getJSONArray("time")
            val temps = hourlyObj.getJSONArray("temperature_2m")
            val codes = hourlyObj.getJSONArray("weather_code")

            // Godzina w mieście z prognozy, a nie w telefonie: miasto może leżeć w innej strefie.
            val nowHourPrefix = current.optString("time").ifBlank { LocalDateTime.now().toString() }.take(13)
            val chances = hourlyObj.optJSONArray("precipitation_probability")
            val winds = hourlyObj.optJSONArray("wind_speed_10m")
            val daylight = hourlyObj.optJSONArray("is_day")
            val dates = (0 until times.length()).map { times.getString(it).take(10) }.distinct()
            val hours = (0 until times.length()).mapNotNull { i ->
                if (temps.isNull(i)) return@mapNotNull null
                HourPoint(
                    // Z samej daty: przy zmianie czasu doba ma 23 albo 25 godzin.
                    day = dates.indexOf(times.getString(i).take(10)),
                    hour = times.getString(i).substring(11, 13).toInt(),
                    tempC = temps.getDouble(i),
                    weatherCode = codes.optInt(i, weatherCode),
                    rainChance = chances?.optInt(i, 0) ?: 0,
                    windKmh = (winds?.optDouble(i, 0.0) ?: 0.0).roundToInt(),
                    isDay = (daylight?.optInt(i, 1) ?: 1) == 1
                )
            }
            val dailyChances = daily.optJSONArray("precipitation_probability_max")
            var startIdx = 0
            for (i in 0 until times.length()) {
                if (times.getString(i).take(13) >= nowHourPrefix) {
                    startIdx = i + 1
                    break
                }
            }

            val hourlyList = mutableListOf<HourlyForecast>()
            for (offset in 0 until 8) {
                val idx = startIdx + offset
                if (idx < times.length()) {
                    val tStr = times.getString(idx)
                    val hh = tStr.substringAfter('T', "00:00").take(5)
                    hourlyList.add(
                        HourlyForecast(
                            hourLabel = AppText.clock(hh),
                            tempC = temps.getDouble(idx),
                            weatherCode = codes.getInt(idx),
                            rainChance = chances?.optInt(idx, 0) ?: 0
                        )
                    )
                }
            }

            val plLocale = AppText.locale
            val dailyTimes = daily.optJSONArray("time")
            val dailyCodes = daily.optJSONArray("weather_code")
            val sunriseArr = daily.optJSONArray("sunrise")
            val sunsetArr = daily.optJSONArray("sunset")
            val sunriseStr = AppText.clock(sunriseArr?.optString(0, "")?.substringAfter('T', "")?.take(5).orEmpty())
            val sunsetStr = AppText.clock(sunsetArr?.optString(0, "")?.substringAfter('T', "")?.take(5).orEmpty())

            val dailyList = mutableListOf<DailyForecast>()
            val dayCount = minOf(5, maxArr.length(), minArr.length())
            for (d in 0 until dayCount) {
                val dayLabel = if (d == 0) {
                    str(R.string.today)
                } else {
                    try {
                        val dateStr = dailyTimes?.optString(d, "").orEmpty()
                        val ld = LocalDate.parse(dateStr)
                        ld.dayOfWeek.getDisplayName(TextStyle.SHORT, plLocale)
                            .replaceFirstChar { it.uppercase() }
                    } catch (_: Exception) {
                        "+${d}d"
                    }
                }
                dailyList.add(
                    DailyForecast(
                        dayLabel = dayLabel,
                        minC = minArr.getDouble(d),
                        maxC = maxArr.getDouble(d),
                        weatherCode = dailyCodes?.optInt(d, weatherCode) ?: weatherCode,
                        rainChance = dailyChances?.optInt(d, 0) ?: 0
                    )
                )
            }

            WeatherData(
                cityName = city,
                tempC = tempC,
                minC = minC,
                maxC = maxC,
                weatherCode = weatherCode,
                windKmh = windKmh,
                humidity = humidity,
                hourly = hourlyList,
                daily = dailyList,
                sunrise = sunriseStr,
                sunset = sunsetStr,
                feelsC = current.optDouble("apparent_temperature", tempC),
                isDay = current.optInt("is_day", 1) == 1,
                hours = hours,
                nowHour = nowHourPrefix.takeLast(2).toIntOrNull() ?: 0,
                sun = sunTimes(sunriseArr?.optString(0), sunsetArr?.optString(0)),
                firstDay = dates.firstOrNull()?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                offsetS = if (root.has("utc_offset_seconds")) root.optInt("utc_offset_seconds") else null
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
            }
            if (conn.responseCode == 200) {
                BackupLimits.readText(conn.inputStream, BackupLimits.MAX_ANSWER_BYTES)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun weatherInfo(code: Int): Pair<String, String> = when (code) {
        0 -> "☀️" to str(R.string.clear_sky)
        1, 2 -> "⛅" to str(R.string.partly_cloudy)
        3 -> "☁️" to str(R.string.cloudy)
        45, 48 -> "🌫️" to str(R.string.fog)
        51, 53, 55, 56, 57 -> "🌦️" to str(R.string.drizzle)
        61, 63, 65, 66, 67 -> "🌧️" to str(R.string.rain)
        71, 73, 75, 77 -> "❄️" to str(R.string.snow)
        80, 81, 82 -> "🌧️" to str(R.string.rain_showers)
        85, 86 -> "🌨️" to str(R.string.snow_showers)
        95, 96, 99 -> "⛈️" to str(R.string.thunderstorm)
        else -> "⛅" to str(R.string.changeable)
    }
}
