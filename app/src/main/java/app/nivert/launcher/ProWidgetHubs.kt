package app.nivert.launcher

import android.util.Log
import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val networkLabel: String = "Offline"
)

object SystemMonitorHub {
    private val _snapshot = MutableStateFlow(SystemMonitorSnapshot())
    val snapshot: StateFlow<SystemMonitorSnapshot> = _snapshot.asStateFlow()

    @SuppressLint("MissingPermission")
    fun refresh(context: Context) {
        val appCtx = context.applicationContext
        var ramPct = 0
        var ramAvail = 0f
        var ramTotal = 0f
        try {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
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
            networkLabel = net
        )
    }
}
