package app.nivert.launcher

import android.util.Log
import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

data class BtBatteryDevice(
    val name: String,
    val address: String,
    val level: Int,
    val isConnected: Boolean
)

data class BluetoothBatterySnapshot(
    val phoneLevel: Int = 100,
    val isCharging: Boolean = false,
    val phoneTempC: Float = 0f,
    /** Ile do pełna. Null, gdy telefon się nie ładuje albo jeszcze tego nie wie. */
    val fullInMin: Int? = null,
    /** Pełne ładowania od nowości. Null, gdy telefon ich nie liczy. */
    val cycles: Int? = null,
    val hasBluetoothPermission: Boolean = true,
    val devices: List<BtBatteryDevice> = emptyList()
)

object BluetoothBatteryHub {
    private val _snapshot = MutableStateFlow(BluetoothBatterySnapshot())
    val snapshot: StateFlow<BluetoothBatterySnapshot> = _snapshot.asStateFlow()

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Tego sygnału nie ma w SDK, ale Android wysyła go przy każdej zmianie baterii słuchawek. */
    private const val DEVICE_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"

    /** Świeżo podłączone słuchawki podają baterię dopiero po chwili. */
    private const val LEVEL_COMES_MS = 3_000L

    fun fullIn(context: Context): Int? = try {
        context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining()?.takeIf { it > 0L }?.let { ((it + 59_999L) / 60_000L).toInt() }
    } catch (e: Exception) {
        Log.w("Nivert/ProHubs", "Telefon nie podał czasu ładowania", e)
        null
    }

    /** Dopóki trwa, każda zmiana baterii i podłączenie urządzenia od razu odświeża dane. */
    suspend fun follow(context: Context) {
        val appCtx = context.applicationContext
        val news = Channel<Boolean>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                news.trySend(intent?.action == BluetoothDevice.ACTION_ACL_CONNECTED)
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(DEVICE_BATTERY)
        }
        ContextCompat.registerReceiver(appCtx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        try {
            for (justConnected in news) {
                withContext(Dispatchers.Default) { refresh(appCtx) }
                if (justConnected) {
                    delay(LEVEL_COMES_MS)
                    news.trySend(false)
                }
            }
        } finally {
            appCtx.unregisterReceiver(receiver)
        }
    }

    @SuppressLint("MissingPermission")
    fun refresh(context: Context) {
        val appCtx = context.applicationContext
        val battIntent = try {
            appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val level = battIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val phonePct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else 100
        val status = battIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempRaw = battIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempRaw / 10f

        val perm = hasPermission(appCtx)
        val btDevices = mutableListOf<BtBatteryDevice>()
        if (perm) {
            try {
                val bm = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter
                if (adapter != null && adapter.isEnabled) {
                    val bonded = adapter.bondedDevices ?: emptySet()
                    for (dev in bonded) {
                        val connected = isDeviceConnected(dev)
                        val bat = getDeviceBatteryLevel(dev)
                        if (connected || bat in 0..100) {
                            val label = dev.name?.takeIf { it.isNotBlank() } ?: "Bluetooth"
                            btDevices.add(
                                BtBatteryDevice(
                                    name = label,
                                    address = dev.address ?: label,
                                    level = bat,
                                    isConnected = connected
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
            }
        }

        val sorted = btDevices
            .sortedWith(compareByDescending<BtBatteryDevice> { it.isConnected }.thenByDescending { it.level })
            .take(3)

        _snapshot.value = BluetoothBatterySnapshot(
            phoneLevel = phonePct,
            isCharging = charging,
            phoneTempC = tempC,
            fullInMin = if (charging && phonePct < 100) fullIn(appCtx) else null,
            cycles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) battIntent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0)?.takeIf { it > 0 } else null,
            hasBluetoothPermission = perm,
            devices = sorted
        )
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        return try {
            val m = device.javaClass.getMethod("isConnected")
            (m.invoke(device) as? Boolean) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun getDeviceBatteryLevel(device: BluetoothDevice): Int {
        return try {
            val m = device.javaClass.getMethod("getBatteryLevel")
            (m.invoke(device) as? Int) ?: -1
        } catch (_: Exception) {
            -1
        }
    }
}

data class StepCounterSnapshot(
    val stepsToday: Int = 0,
    val hasSensor: Boolean = true,
    val hasPermission: Boolean = true
) {
    val distanceKm: Float get() = stepsToday * 0.00075f
    val kcal: Int get() = (stepsToday * 0.04f).roundToInt()
}

object StepCounterHub {
    private const val PREFS_NAME = "nivert_steps_prefs_v1"
    private const val KEY_DAY = "day_iso"
    /** Stary format (Int) — czytany tylko przy pierwszym uruchomieniu nowej wersji. */
    private const val KEY_BASELINE_LEGACY = "baseline_total"
    private const val KEY_BASELINE = "baseline_total_v2"
    private const val KEY_LAST_TOTAL = "last_total_v2"
    private const val KEY_LAST_TODAY = "last_today_steps"
    private const val KEY_HISTORY = "history"

    private val _snapshot = MutableStateFlow(StepCounterSnapshot())
    val snapshot: StateFlow<StepCounterSnapshot> = _snapshot.asStateFlow()

    private val _history = MutableStateFlow<Map<LocalDate, Int>>(emptyMap())
    /** Kroki z minionych dni. Dzisiejsze są w [snapshot]. */
    val history: StateFlow<Map<LocalDate, Int>> = _history.asStateFlow()

    private const val BACKGROUND_LATENCY_US = 10 * 60 * 1_000_000
    private var registeredLive = false
    private var registered = false
    private var sensorListener: SensorEventListener? = null

    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun start(context: Context, live: Boolean = true) {
        val appCtx = context.applicationContext
        val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val stepSensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val perm = hasPermission(appCtx)

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayIso = LocalDate.now().toString()
        val storedDay = prefs.getString(KEY_DAY, "")
        val savedToday = if (storedDay == todayIso) prefs.getInt(KEY_LAST_TODAY, 0) else 0

        _snapshot.value = StepCounterSnapshot(
            stepsToday = savedToday,
            hasSensor = stepSensor != null,
            hasPermission = perm
        )
        if (_history.value.isEmpty()) _history.value = StepHistory.read(prefs.getString(KEY_HISTORY, null))
        keepFinishedDay(prefs, readStoredState(prefs), todayIso)

        if (sm == null || stepSensor == null || !perm) return
        // W tle kroki zbiera sam czujnik i oddaje je paczką, zamiast budzić launcher przy każdym kroku.
        if (registered && live == registeredLive) return
        if (registered) stop(context)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val totalSinceBoot = event.values.firstOrNull()?.toLong() ?: return
                val p = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val previous = readStoredState(p)
                val next = StepCounterMath.next(
                    previous = previous,
                    today = LocalDate.now().toString(),
                    totalSinceBoot = totalSinceBoot
                )
                keepFinishedDay(p, previous, next.day)
                p.edit()
                    .putString(KEY_DAY, next.day)
                    .putLong(KEY_BASELINE, next.baseline)
                    .putLong(KEY_LAST_TOTAL, next.lastTotal)
                    .putInt(KEY_LAST_TODAY, next.stepsToday)
                    .remove(KEY_BASELINE_LEGACY)
                    .apply()
                _snapshot.value = StepCounterSnapshot(
                    stepsToday = next.stepsToday,
                    hasSensor = true,
                    hasPermission = true
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        try {
            if (live) {
                sm.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_UI)
            } else {
                sm.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_NORMAL, BACKGROUND_LATENCY_US)
            }
            registeredLive = live
            sensorListener = listener
            registered = true
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    /** Pierwszy odczyt nowego dnia zeruje licznik, więc wynik poprzedniego trafia wcześniej do historii. */
    private fun keepFinishedDay(p: android.content.SharedPreferences, last: StepCounterState?, today: String) {
        if (last == null || last.day == today) return
        val day = runCatching { LocalDate.parse(last.day) }.getOrNull() ?: return
        if (_history.value[day] == last.stepsToday) return
        _history.value = StepHistory.with(_history.value, day, last.stepsToday)
        p.edit().putString(KEY_HISTORY, StepHistory.write(_history.value)).apply()
    }

    private fun readStoredState(p: android.content.SharedPreferences): StepCounterState? {
        val day = p.getString(KEY_DAY, null) ?: return null
        val today = p.getInt(KEY_LAST_TODAY, 0)
        if (p.contains(KEY_BASELINE)) {
            val baseline = p.getLong(KEY_BASELINE, 0L)
            return StepCounterState(
                day = day,
                baseline = baseline,
                lastTotal = p.getLong(KEY_LAST_TOTAL, baseline),
                stepsToday = today
            )
        }
        // Migracja ze starego formatu (Int, bez ostatniego odczytu).
        if (p.contains(KEY_BASELINE_LEGACY)) {
            val legacyBaseline = p.getInt(KEY_BASELINE_LEGACY, 0).toLong()
            return StepCounterState(
                day = day,
                baseline = legacyBaseline,
                lastTotal = legacyBaseline + today,
                stepsToday = today
            )
        }
        return null
    }

    fun stop(context: Context) {
        if (!registered) return
        try {
            val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            sensorListener?.let { sm?.unregisterListener(it) }
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }
        sensorListener = null
        registered = false
    }
}

data class SystemMonitorSnapshot(
    val ramUsedPercent: Int = 0,
    val ramAvailGb: Float = 0f,
    val ramTotalGb: Float = 0f,
    val storageUsedPercent: Int = 0,
    val storageFreeGb: Float = 0f,
    val batteryTempC: Float = 0f,
    val networkLabel: String = "Offline",
    /** System sam zgłasza, że brakuje mu pamięci. */
    val ramIsLow: Boolean = false
)

/** Zużycie RAM z ostatniej minuty, od najstarszego. Po przerwie wykres zaczyna się od nowa. */
internal class RamMinute {
    private var last = 0L
    private var seen = emptyList<Int>()

    /** Null, gdy ktoś zapytał przed chwilą, np. drugi taki widżet. */
    fun add(percent: Int, nowMs: Long): List<Int>? {
        if (seen.isNotEmpty() && nowMs - last < STEP_MS * 3 / 4) return null
        if (nowMs - last > STEP_MS * 4) seen = emptyList()
        last = nowMs
        seen = (seen + percent).takeLast(POINTS)
        return seen
    }

    companion object {
        const val STEP_MS = 2_000L
        const val POINTS = 31
    }
}

object SystemMonitorHub {
    private val _snapshot = MutableStateFlow(SystemMonitorSnapshot())
    val snapshot: StateFlow<SystemMonitorSnapshot> = _snapshot.asStateFlow()

    private val minute = RamMinute()
    private val _ram = MutableStateFlow<List<Int>>(emptyList())
    val ram: StateFlow<List<Int>> = _ram.asStateFlow()

    /** Odczyt co 2 sekundy. Wołać tylko, gdy ktoś na to patrzy. */
    suspend fun watch(context: Context) {
        while (true) {
            withContext(Dispatchers.Default) { refresh(context) }
            minute.add(_snapshot.value.ramUsedPercent, SystemClock.elapsedRealtime())?.let { _ram.value = it }
            delay(RamMinute.STEP_MS)
        }
    }

    /** Systemowy ekran ze sprzątaniem plików. */
    fun openStorage(context: Context) {
        for (action in listOf(StorageManager.ACTION_MANAGE_STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                Log.w("Nivert/ProHubs", "Nie udało się otworzyć $action", e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun refresh(context: Context) {
        val appCtx = context.applicationContext
        var ramPct = 0
        var ramAvail = 0f
        var ramTotal = 0f
        var ramLow = false
        try {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                ramLow = mi.lowMemory
                val gb = 1024f * 1024f * 1024f
                ramTotal = mi.totalMem / gb
                ramAvail = mi.availMem / gb
                ramPct = if (mi.totalMem > 0L) {
                    (((mi.totalMem - mi.availMem).toDouble() / mi.totalMem.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
                } else 0
            }
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }

        var stPct = 0
        var stFree = 0f
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalBytes = stat.totalBytes
            val availBytes = stat.availableBytes
            val gb = 1024f * 1024f * 1024f
            stFree = availBytes / gb
            stPct = if (totalBytes > 0L) {
                (((totalBytes - availBytes).toDouble() / totalBytes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else 0
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }

        var tempC = 0f
        try {
            val bi = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            tempC = (bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }

        var net = "Offline"
        try {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            net = when {
                caps == null -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> str(R.string.mobile_data)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Online"
            }
        } catch (e: Exception) {
            Log.w("Nivert/ProHubs", "Nieoczekiwany błąd operacji", e)
        }

        _snapshot.value = SystemMonitorSnapshot(
            ramUsedPercent = ramPct,
            ramAvailGb = ramAvail,
            ramTotalGb = ramTotal,
            storageUsedPercent = stPct,
            storageFreeGb = stFree,
            batteryTempC = tempC,
            networkLabel = net,
            ramIsLow = ramLow
        )
    }
}
