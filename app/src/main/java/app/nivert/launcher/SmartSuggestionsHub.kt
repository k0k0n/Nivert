package app.nivert.launcher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * Historia uruchomień do inteligentnych sugestii. Trzymana tylko lokalnie
 * (osobne SharedPreferences, poza kopią zapasową układu), czyszczona z ustawień.
 */
object SmartSuggestionsHub {
    private const val PREFS = "nivert_smart_suggestions"
    private const val KEY_EVENTS = "events_v1"

    private val _events = MutableStateFlow<List<LaunchEvent>>(emptyList())
    val events: StateFlow<List<LaunchEvent>> = _events.asStateFlow()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            _events.value = try {
                SmartSuggestions.decode(prefs(context).getString(KEY_EVENTS, null))
            } catch (e: Exception) {
                Log.w("Nivert/Suggest", "Nie udało się wczytać historii sugestii", e)
                emptyList()
            }
            loaded = true
        }
    }

    @Synchronized
    fun recordLaunch(context: Context, packageName: String) {
        if (packageName.isBlank() || packageName == context.packageName) return
        ensureLoaded(context)
        val ctx = currentContext(context)
        val event = LaunchEvent(
            packageName = packageName,
            timestampMs = ctx.nowMs,
            minuteOfDay = ctx.minuteOfDay,
            dayOfWeek = ctx.dayOfWeek,
            headphones = ctx.headphones,
            charging = ctx.charging
        )
        val updated = SmartSuggestions.record(_events.value, event)
        _events.value = updated
        persist(context, updated)
    }

    @Synchronized
    fun clear(context: Context) {
        _events.value = emptyList()
        loaded = true
        prefs(context).edit().remove(KEY_EVENTS).apply()
    }

    private fun persist(context: Context, events: List<LaunchEvent>) {
        try {
            prefs(context).edit().putString(KEY_EVENTS, SmartSuggestions.encode(events)).apply()
        } catch (e: Exception) {
            Log.w("Nivert/Suggest", "Nie udało się zapisać historii sugestii", e)
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bieżący kontekst: pora, dzień tygodnia, słuchawki (przewodowe, BT, USB) i ładowanie. */
    fun currentContext(context: Context): SuggestionContext {
        val now = LocalDateTime.now()
        return SuggestionContext(
            nowMs = System.currentTimeMillis(),
            minuteOfDay = now.hour * 60 + now.minute,
            dayOfWeek = now.dayOfWeek.value,
            headphones = isHeadphonesConnected(context),
            charging = isCharging(context)
        )
    }

    private fun isHeadphonesConnected(context: Context): Boolean = try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val types = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }
        am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in types } == true
    } catch (_: Exception) {
        false
    }

    private fun isCharging(context: Context): Boolean = try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        if (bm != null) {
            bm.isCharging
        } else {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        }
    } catch (_: Exception) {
        false
    }
}

/**
 * Sugestie dla bieżącej chwili. Przeliczane po każdym uruchomieniu, po powrocie
 * do launchera i co minutę (zmienia się pora i np. podłączone słuchawki).
 */
@Composable
fun rememberSmartSuggestions(
    apps: List<AppInfo>,
    excluded: Set<String>,
    usageCounts: Map<String, Int>,
    enabled: Boolean,
    limit: Int = 4
): List<Pair<AppInfo, SuggestionReason>> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val events by SmartSuggestionsHub.events.collectAsState()
    var suggestionContext by remember { mutableStateOf<SuggestionContext?>(null) }

    LaunchedEffect(enabled, lifecycleOwner) {
        if (!enabled) return@LaunchedEffect
        withContext(Dispatchers.IO) { SmartSuggestionsHub.ensureLoaded(context) }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                suggestionContext = withContext(Dispatchers.Default) {
                    SmartSuggestionsHub.currentContext(context)
                }
                delay(60_000L)
            }
        }
    }

    val ctx = suggestionContext
    return remember(apps, excluded, usageCounts, events, ctx, enabled, limit) {
        if (!enabled || ctx == null || apps.isEmpty()) return@remember emptyList()
        val byPackage = apps.associateBy { it.packageName }
        SmartSuggestions.rank(
            events = events,
            context = ctx,
            candidates = byPackage.keys,
            excluded = excluded,
            fallbackUsage = usageCounts,
            limit = limit
        ).mapNotNull { s -> byPackage[s.packageName]?.let { it to s.reason } }
    }
}
