package app.nivert.launcher

import android.util.Log
import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

data class ScreenTimeCategoryStat(
    val name: String,
    val minutes: Int,
    val color: Color
)

data class ScreenTimeData(
    val totalMinutes: Int = 0,
    val hourlyMinutes: List<Int> = List(24) { 0 },
    val topCategories: List<ScreenTimeCategoryStat> = emptyList(),
    val isSystemExact: Boolean = false,
    /** Dzisiejsze aplikacje, od najdłużej używanej. Bez Nivert, czyli bez ekranu głównego. */
    val apps: List<ScreenTimeApp> = emptyList(),
    /** Wczoraj do tej samej godziny i przez cały dzień. Null, gdy telefon nie ma wczorajszych danych. */
    val yesterdayByNow: Int? = null,
    val yesterday: Int? = null
) {
    /** Ekran główny, blokada i reszta czasu, którego nie zajęła żadna aplikacja. */
    val outsideApps: Int get() = (totalMinutes - apps.sumOf { it.minutes }).coerceAtLeast(0)
}

data class ScreenTimeApp(val pkg: String, val minutes: Int, val lastUsedMs: Long)

/** Ekran aplikacji pojawił się albo zniknął. */
internal data class ScreenMove(val pkg: String, val screen: String, val atMs: Long, val shown: Boolean)

/** Ekran telefonu włączył się albo zgasł. */
internal data class ScreenSwitch(val atMs: Long, val on: Boolean)

internal data class ScreenSession(val pkg: String, val fromMs: Long, val toMs: Long)

internal object ScreenSessions {
    private const val HOUR_MS = 3_600_000L
    private const val LONGEST_OPEN_MS = 2L * HOUR_MS

    /**
     * Ciągi używania aplikacji. Przejście między dwoma ekranami tej samej aplikacji kończy stary ekran
     * dopiero po otwarciu nowego, dlatego aplikacja jest używana, dopóki został jej choć jeden ekran.
     */
    fun of(moves: List<ScreenMove>, dayStartMs: Long, nowMs: Long, longestOpenMs: Long = LONGEST_OPEN_MS): List<ScreenSession> {
        val screens = mutableMapOf<String, MutableSet<String>>()
        val since = mutableMapOf<String, Long>()
        val done = mutableListOf<ScreenSession>()
        var anyShown = false
        for (move in moves) {
            val open = screens.getOrPut(move.pkg) { mutableSetOf() }
            if (move.shown) {
                anyShown = true
                if (open.isEmpty()) since[move.pkg] = move.atMs
                open += move.screen
            } else if (open.remove(move.screen)) {
                if (open.isEmpty()) done += ScreenSession(move.pkg, since.getValue(move.pkg), move.atMs)
            } else if (!anyShown && done.isEmpty()) {
                // Aplikacja otwarta jeszcze przed północą.
                done += ScreenSession(move.pkg, dayStartMs, move.atMs)
            }
        }
        for ((pkg, open) in screens) {
            if (open.isEmpty()) continue
            val from = since.getValue(pkg)
            done += ScreenSession(pkg, from, minOf(nowMs, from + longestOpenMs))
        }
        return done.filter { it.toMs > it.fromMs }
    }

    /**
     * Kiedy ekran świecił, z ekranem głównym i blokadą włącznie: tak samo liczy ustawienia baterii.
     * Pusta lista, gdy telefon nie podał żadnego włączenia ani zgaszenia.
     */
    fun lit(switches: List<ScreenSwitch>, dayStartMs: Long, nowMs: Long): List<ScreenSession> {
        val done = mutableListOf<ScreenSession>()
        // Pierwsze jest zgaszenie: ekran świecił jeszcze przed północą.
        var since: Long? = if (switches.firstOrNull()?.on == false) dayStartMs else null
        for (one in switches) {
            if (one.on) { if (since == null) since = one.atMs }
            else since?.let { done += ScreenSession("", it, one.atMs); since = null }
        }
        since?.let { done += ScreenSession("", it, nowMs) }
        return done.filter { it.toMs > it.fromMs }
    }

    /** Części [sessions], w których ekran świecił. */
    fun whileLit(sessions: List<ScreenSession>, lit: List<ScreenSession>): List<ScreenSession> = sessions.flatMap { s ->
        lit.mapNotNull { l -> ScreenSession(s.pkg, maxOf(s.fromMs, l.fromMs), minOf(s.toMs, l.toMs)).takeIf { it.toMs > it.fromMs } }
    }

    /** Ile milisekund z [sessions] minęło przed [untilMs]. */
    fun before(sessions: List<ScreenSession>, untilMs: Long): Long = sessions.sumOf { (minOf(it.toMs, untilMs) - it.fromMs).coerceAtLeast(0L) }

    /** Jeden dzień: używanie aplikacji (tylko przy włączonym ekranie) i całe świecenie ekranu. */
    fun day(moves: List<ScreenMove>, switches: List<ScreenSwitch>, fromMs: Long, toMs: Long, own: String): Pair<List<ScreenSession>, List<ScreenSession>> {
        val lit = lit(switches.filter { it.atMs in fromMs until toMs }, fromMs, toMs)
        val dayMoves = moves.filter { it.atMs in fromMs until toMs }
        // Gdy wiemy, kiedy ekran świecił, długiego filmu nie trzeba ucinać na oko.
        val open = if (lit.isEmpty()) of(dayMoves, fromMs, toMs)
        else whileLit(of(dayMoves, fromMs, toMs, longestOpenMs = toMs - fromMs), lit)
        val apps = open.filter { it.pkg != own }
        return apps to lit.ifEmpty { apps }
    }

    fun byHour(sessions: List<ScreenSession>, dayStartMs: Long): LongArray {
        val hours = LongArray(24)
        for (session in sessions) {
            var at = session.fromMs
            while (at < session.toMs) {
                val hour = ((at - dayStartMs) / HOUR_MS).toInt()
                val next = minOf(session.toMs, dayStartMs + (hour + 1) * HOUR_MS)
                hours[hour.coerceIn(0, 23)] += next - at
                at = next
            }
        }
        return hours
    }
}

object ScreenTimeHub {
    private val _data = MutableStateFlow(ScreenTimeData())
    val data: StateFlow<ScreenTimeData> = _data.asStateFlow()

    private val categoryPalette = listOf(
        Color(0xFF64D2FF),
        Color(0xFF5E9EFF),
        Color(0xFFFFB86C),
        LiquidColors.SuccessLight
    )

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun openUsageAccessSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.could_not_open_access_settings), Toast.LENGTH_SHORT)
        }
    }

    private const val DAILY_PREFS = "nivert_screentime_daily"
    private const val KEY_DAY = "st_day_key"
    private const val KEY_HOURLY = "st_hourly_launches"
    private const val KEY_PKGS = "st_pkg_launches"

    fun recordLaunchToday(context: Context, packageName: String) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(DAILY_PREFS, Context.MODE_PRIVATE)
            val todayKey = LocalDate.now().toString()
            val savedDay = prefs.getString(KEY_DAY, "")
            val hourly = if (savedDay == todayKey) {
                val parts = prefs.getString(KEY_HOURLY, "").orEmpty().split(',')
                IntArray(24) { idx -> parts.getOrNull(idx)?.toIntOrNull() ?: 0 }
            } else {
                IntArray(24)
            }
            val pkgJson = if (savedDay == todayKey) {
                try {
                    JSONObject(prefs.getString(KEY_PKGS, "{}") ?: "{}")
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            val curHour = LocalTime.now().hour.coerceIn(0, 23)
            hourly[curHour] = (hourly[curHour] + 1).coerceAtMost(40)
            pkgJson.put(packageName, pkgJson.optInt(packageName, 0) + 1)

            prefs.edit()
                .putString(KEY_DAY, todayKey)
                .putString(KEY_HOURLY, hourly.joinToString(","))
                .putString(KEY_PKGS, pkgJson.toString())
                .apply()
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    suspend fun refresh(
        context: Context,
        apps: List<AppInfo>,
        usageCounts: Map<String, Int>,
        minGapMs: Long = 0L
    ) = withContext(Dispatchers.IO) {
        val exact = hasUsageAccess(context)
        if (exact && _data.value.isSystemExact && !isStale(SystemClock.elapsedRealtime() - readAtMs, readDay == LocalDate.now(), minGapMs)) return@withContext
        if (exact) {
            val parsed = querySystemUsageToday(context, apps)
            if (parsed != null) {
                _data.value = parsed
                readAtMs = SystemClock.elapsedRealtime()
                readDay = LocalDate.now()
                return@withContext
            }
        }
        _data.value = buildEstimatedFromLaunches(context, apps)
    }

    /** Odczyt przegląda wszystkie zdarzenia telefonu od wczoraj, a pulpit pokazuje minuty: nie trzeba go przy każdym powrocie. */
    const val GAP_MS = 3L * 60L * 1000L
    @Volatile private var readAtMs = 0L
    @Volatile private var readDay: LocalDate? = null

    internal fun isStale(ageMs: Long, sameDay: Boolean, minGapMs: Long): Boolean = !sameDay || ageMs !in 0 until minGapMs

    private fun querySystemUsageToday(
        context: Context,
        apps: List<AppInfo>
    ): ScreenTimeData? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null
            val zone = ZoneId.systemDefault()
            val startOfDayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            val nowMs = System.currentTimeMillis()
            if (nowMs <= startOfDayMs) return null

            val yesterdayMs = LocalDate.now(zone).minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val events = usm.queryEvents(yesterdayMs, nowMs) ?: return null
            val event = UsageEvents.Event()
            val moves = mutableListOf<ScreenMove>()
            val switches = mutableListOf<ScreenSwitch>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                when (event.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> { switches += ScreenSwitch(event.timeStamp, on = true); continue }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> { switches += ScreenSwitch(event.timeStamp, on = false); continue }
                }
                val pkg = event.packageName ?: continue
                val shown = when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> true
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> false
                    else -> continue
                }
                moves += ScreenMove(pkg, event.className.orEmpty(), event.timeStamp, shown)
            }
            val (sessions, whole) = ScreenSessions.day(moves, switches, startOfDayMs, nowMs, context.packageName)
            val (_, before) = ScreenSessions.day(moves, switches, yesterdayMs, startOfDayMs, context.packageName)
            val sameHourMs = LocalDateTime.now(zone).minusDays(1).atZone(zone).toInstant().toEpochMilli()
            val used = pkgTimes(sessions)
            val pkgDurationMs = sessions.groupingBy { it.pkg }.fold(0L) { sum, one -> sum + one.toMs - one.fromMs }
            val hourlyMs = ScreenSessions.byHour(whole, startOfDayMs)

            val appsByPkg = apps.associateBy { it.packageName }
            val catMs = mutableMapOf<String, Long>()
            pkgDurationMs.forEach { (pkg, ms) ->
                val cat = appsByPkg[pkg]?.category?.ifBlank { "Inne" } ?: "System"
                catMs[cat] = (catMs[cat] ?: 0L) + ms
            }

            val totalMin = (whole.sumOf { it.toMs - it.fromMs } / 60_000L).toInt()
            val hourlyMin = hourlyMs.map { (it / 60_000L).toInt().coerceIn(0, 60) }
            val topCats = catMs.entries
                .sortedByDescending { it.value }
                .take(3)
                .mapIndexed { idx, entry ->
                    ScreenTimeCategoryStat(
                        name = entry.key,
                        minutes = (entry.value / 60_000L).toInt().coerceAtLeast(1),
                        color = categoryPalette[idx % categoryPalette.size]
                    )
                }

            ScreenTimeData(
                totalMinutes = totalMin,
                hourlyMinutes = hourlyMin,
                topCategories = topCats,
                isSystemExact = true,
                apps = used,
                yesterdayByNow = if (before.isEmpty()) null else (ScreenSessions.before(before, sameHourMs) / 60_000L).toInt(),
                yesterday = if (before.isEmpty()) null else (ScreenSessions.before(before, startOfDayMs) / 60_000L).toInt()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun pkgTimes(sessions: List<ScreenSession>): List<ScreenTimeApp> = sessions.groupBy { it.pkg }
        .map { (pkg, list) -> ScreenTimeApp(pkg, (list.sumOf { it.toMs - it.fromMs } / 60_000L).toInt(), list.maxOf { it.toMs }) }
        .sortedByDescending { it.minutes }

    private fun buildEstimatedFromLaunches(
        context: Context,
        apps: List<AppInfo>
    ): ScreenTimeData {
        val prefs = context.applicationContext.getSharedPreferences(DAILY_PREFS, Context.MODE_PRIVATE)
        val todayKey = LocalDate.now().toString()
        val isSameDay = prefs.getString(KEY_DAY, "") == todayKey

        val hourlyLaunches = if (isSameDay) {
            val parts = prefs.getString(KEY_HOURLY, "").orEmpty().split(',')
            List(24) { idx -> parts.getOrNull(idx)?.toIntOrNull() ?: 0 }
        } else {
            List(24) { 0 }
        }

        val todayPkgCounts = mutableMapOf<String, Int>()
        if (isSameDay) {
            try {
                val obj = JSONObject(prefs.getString(KEY_PKGS, "{}") ?: "{}")
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optInt(k, 0)
                    if (v > 0) todayPkgCounts[k] = v
                }
            } catch (e: Exception) {
                Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
            }
        }

        val appsByPkg = apps.associateBy { it.packageName }
        val catCounts = mutableMapOf<String, Int>()
        var totalLaunchesToday = 0
        todayPkgCounts.forEach { (pkg, count) ->
            totalLaunchesToday += count
            val cat = appsByPkg[pkg]?.category?.ifBlank { "Inne" } ?: "Inne"
            catCounts[cat] = (catCounts[cat] ?: 0) + count
        }

        val now = LocalTime.now()
        val elapsedTodayMin = (now.hour * 60 + now.minute).coerceAtLeast(1)
        val hourlyMin = hourlyLaunches.map { (it * 3).coerceIn(0, 58) }
        val rawEstTotal = (totalLaunchesToday * 3).coerceAtMost(elapsedTodayMin)

        val topCats = if (catCounts.isEmpty()) {
            apps.groupBy { it.category.ifBlank { "Inne" } }
                .entries
                .sortedByDescending { it.value.size }
                .take(3)
                .mapIndexed { idx, entry ->
                    ScreenTimeCategoryStat(
                        name = entry.key,
                        minutes = 0,
                        color = categoryPalette[idx % categoryPalette.size]
                    )
                }
        } else {
            catCounts.entries
                .sortedByDescending { it.value }
                .take(3)
                .mapIndexed { idx, entry ->
                    ScreenTimeCategoryStat(
                        name = entry.key,
                        minutes = (entry.value * 3).coerceIn(1, rawEstTotal.coerceAtLeast(1)),
                        color = categoryPalette[idx % categoryPalette.size]
                    )
                }
        }

        return ScreenTimeData(
            totalMinutes = rawEstTotal,
            hourlyMinutes = hourlyMin,
            topCategories = topCats,
            isSystemExact = false
        )
    }

    fun formatDuration(totalMinutes: Int): String {
        if (totalMinutes <= 0) return "0 min"
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}min"
            h > 0 -> "${h}h"
            else -> "${m} min"
        }
    }
}

data class LocationCompassData(
    val placeTitle: String = "Warszawa",
    val subtitle: String = str(R.string.approximate_location),
    val lat: Double = 52.2297,
    val lon: Double = 21.0122,
    val hasGpsFix: Boolean = false
)

object LocationCompassHub {
    private val _location = MutableStateFlow(LocationCompassData())
    val location: StateFlow<LocationCompassData> = _location.asStateFlow()

    private var refreshedMs = 0L

    /** Po powrocie na pulpit, ale nie częściej niż co [PLACE_AGE_MS], bo szukanie miejsca zużywa baterię. */
    suspend fun refreshIfOld(context: Context, settings: LauncherSettings) {
        if (android.os.SystemClock.elapsedRealtime() - refreshedMs >= PLACE_AGE_MS) refreshLocation(context, settings)
    }

    private const val PLACE_AGE_MS = 5 * 60_000L

    @SuppressLint("MissingPermission")
    suspend fun refreshLocation(
        context: Context,
        settings: LauncherSettings
    ) = withContext(Dispatchers.IO) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        refreshedMs = android.os.SystemClock.elapsedRealtime()
        var bestLoc: Location? = null
        if (hasPerm) {
            bestLoc = WeatherHub.fetchFreshDeviceLocation(context)
        }

        val lat = bestLoc?.latitude ?: settings.weatherLat
        val lon = bestLoc?.longitude ?: settings.weatherLon
        val hasFix = bestLoc != null

        var title = cityTitle(settings.weatherCity)
        var sub = if (hasFix) {
            LocationCompassHub.coordinates(lat, lon)
        } else {
            str(R.string.city_from_weather_turn_on_gps)
        }

        if (hasFix) {
            try {
                @Suppress("DEPRECATION")
                val addresses = Geocoder(context, AppText.locale)
                    .getFromLocation(lat, lon, 1)
                val addr = addresses?.firstOrNull()
                if (addr != null) {
                    // Mamy zgodę tylko na przybliżone miejsce, z dokładnością do ok. 2 km, więc ulica byłaby zgadywaniem.
                    val area = addr.subLocality ?: addr.locality ?: cityTitle(settings.weatherCity)
                    if (area.isNotBlank()) title = area
                    sub = listOfNotNull(addr.locality?.takeIf { it != area }, str(R.string.approximate_location)).joinToString(" • ")
                }
            } catch (e: Exception) {
                Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
            }
        }

        _location.value = LocationCompassData(
            placeTitle = title,
            subtitle = sub,
            lat = lat,
            lon = lon,
            hasGpsFix = hasFix
        )
    }

    fun openMapsApp(context: Context, lat: Double, lon: Double, label: String) {
        try {
            val encodedLabel = Uri.encode(label)
            val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon($encodedLabel)")
            val intent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                LiquidToast.show(context, str(R.string.could_not_open_maps), Toast.LENGTH_SHORT)
            }
        }
    }

    fun coordinates(lat: Double, lon: Double): String = String.format(
        Locale.US, "%.4f°%s, %.4f°%s",
        kotlin.math.abs(lat), if (lat < 0) "S" else "N", kotlin.math.abs(lon), if (lon < 0) "W" else "E"
    )

    fun headingToCardinal(degrees: Float): String {
        val norm = ((degrees % 360f) + 360f) % 360f
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = (((norm + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
        return dirs[index]
    }
}

/** Kierunek od północy magnetycznej. NaN, gdy telefon nie ma kompasu. */
@Composable
fun rememberCompassHeadingState(enabled: Boolean): State<Float> {
    val context = LocalContext.current
    val headingState = remember { mutableFloatStateOf(0f) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            return@DisposableEffect onDispose {}
        }

        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotSensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (sm == null || rotSensor == null) {
            headingState.floatValue = Float.NaN
            return@DisposableEffect onDispose {}
        }

        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var smoothDeg = 0f
        var initialized = false
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                val deg = ((Math.toDegrees(orientation[0].toDouble()).toFloat()) + 360f) % 360f
                if (!initialized) {
                    smoothDeg = deg
                    initialized = true
                } else {
                    var delta = deg - smoothDeg
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    smoothDeg = (smoothDeg + delta * 0.18f + 360f) % 360f
                }
                // Pół stopnia jest niewidoczne, a każda zmiana rysuje widżet od nowa.
                if (kotlin.math.abs(headingState.floatValue - smoothDeg) >= 0.5f) headingState.floatValue = smoothDeg
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun register() {
            if (!registered) {
                sm.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
                registered = true
            }
        }

        fun unregister() {
            if (registered) {
                sm.unregisterListener(listener)
                registered = false
            }
        }

        whileResumed(context, start = ::register, stop = ::unregister)
    }

    return headingState
}

object WeatherAppLauncher {
    private val knownWeatherPackages = listOf(
        "com.google.android.apps.weather",
        "com.sec.android.daemonapp",
        "com.miui.weather2",
        "com.huawei.android.totemweather",
        "com.coloros.weather2",
        "com.oplus.weather",
        "net.oneplus.weather",
        "com.motorola.timeweatherwidget",
        "com.accuweather.android",
        "com.weather.Weather",
        "cz.seznam.windy"
    )

    fun openWeatherApp(context: Context, cityQuery: String = "") {
        val pm = context.packageManager
        if (startFirst(context, knownWeatherPackages)) return

        try {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val match = pm.queryIntentActivities(mainIntent, 0).firstOrNull { ri ->
                val pkg = ri.activityInfo.packageName
                val lbl = ri.loadLabel(pm).toString().lowercase()
                pkg != context.packageName &&
                    (pkg.contains("weather", ignoreCase = true) ||
                        lbl.contains("pogoda") ||
                        lbl.contains("weather"))
            }
            if (match != null) {
                val launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                    return
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }

        val query = if (cityQuery.isNotBlank()) str(R.string.weather_2, cityQuery) else "pogoda"
        SystemActions.searchGoogle(context, query)
    }
}


object WidgetAppLauncher {
    private val knownClockPackages = listOf(
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.android.deskclock",
        "com.oneplus.deskclock",
        "com.coloros.alarmclock",
        "com.miui.clock",
        "com.huawei.deskclock"
    )

    private val knownWellbeingPackages = listOf(
        "com.google.android.apps.wellbeing",
        "com.samsung.android.forest",
        "com.oneplus.brickmode",
        "com.xiaomi.misettings"
    )

    private val knownWellbeingScreens = listOf(
        "com.google.android.apps.wellbeing" to "com.google.android.apps.wellbeing.settings.TopLevelSettingsActivity",
        "com.samsung.android.forest" to "com.samsung.android.forest.launcher.LauncherActivity"
    )

    private val wellbeingActions = listOf("com.android.settings.action.IA_SETTINGS", "com.android.settings.action.EXTRA_SETTINGS", Intent.ACTION_MAIN)

    fun openClockApp(context: Context) {
        try {
            val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }

        val pm = context.packageManager
        if (startFirst(context, knownClockPackages)) return

        try {
            val main = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val match = pm.queryIntentActivities(main, 0).firstOrNull { ri ->
                val p = ri.activityInfo.packageName
                val lbl = ri.loadLabel(pm).toString().lowercase()
                p != context.packageName &&
                    (p.contains("clock", ignoreCase = true) ||
                        lbl.contains("zegar") ||
                        lbl.contains("clock"))
            }
            if (match != null) {
                pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                    return
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }

        LiquidToast.show(context, str(R.string.clock_app_not_found), Toast.LENGTH_SHORT)
    }

    fun openBatterySettings(context: Context) =
        openFirst(context, Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_BATTERY_SAVER_SETTINGS, Settings.ACTION_SETTINGS)

    fun openBatterySaver(context: Context) =
        openFirst(context, Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_SETTINGS)

    private fun openFirst(context: Context, vararg actions: String) {
        for (action in actions) {
            val intent = Intent(action)
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
            }
        }
    }

    /**
     * Cyfrowa równowaga zwykle nie ma ikony na liście aplikacji, tylko wiersz w Ustawieniach telefonu, więc trzeba otworzyć jej ekran wprost.
     * Gdy telefon jej nie ma, zostają zwykłe Ustawienia. Ekran zgody na dane o użyciu nic by tu nie pokazał.
     */
    fun openDigitalWellbeing(context: Context) {
        if (startFirst(context, knownWellbeingPackages)) return
        for (target in wellbeingScreens(context) + Intent(Settings.ACTION_SETTINGS)) {
            try {
                context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                Log.w("Nivert/TodayHubs", "Nie udało się otworzyć ${target.component}", e)
            }
        }
        LiquidToast.show(context, str(R.string.could_not_open_usage_statistics), Toast.LENGTH_SHORT)
    }

    private fun wellbeingScreens(context: Context): List<Intent> {
        val pm = context.packageManager
        val known = knownWellbeingScreens.filter { (pkg, _) -> runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess }.map { (pkg, screen) -> ComponentName(pkg, screen) }
        // Nazwa ekranu może się zmienić, więc pytamy też o ten, który aplikacja sama podaje Ustawieniom.
        val offered = knownWellbeingPackages.flatMap { pkg ->
            wellbeingActions.flatMap { action -> pm.queryIntentActivities(Intent(action).setPackage(pkg), 0) }
                .filter { it.activityInfo.exported }
                .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        }
        return (known + offered).distinct().map { Intent(Intent.ACTION_MAIN).setComponent(it) }
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    fun expandNotificationShade(context: Context) {
        try {
            val statusBarService = context.getSystemService("statusbar") ?: return
            val statusBarManager = Class.forName("android.app.StatusBarManager")
            val method = try {
                statusBarManager.getMethod("expandNotificationsPanel")
            } catch (_: NoSuchMethodException) {
                statusBarManager.getMethod("expand")
            }
            method.invoke(statusBarService)
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }
    }
}

/** Uruchamia pierwszą zainstalowaną aplikację z listy. False, gdy żadna się nie otworzyła. */
private fun startFirst(context: Context, packages: List<String>): Boolean {
    for (pkg in packages) {
        try {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: continue
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: Exception) {
            Log.w("Nivert/TodayHubs", "Nieoczekiwany błąd operacji", e)
        }
    }
    return false
}
