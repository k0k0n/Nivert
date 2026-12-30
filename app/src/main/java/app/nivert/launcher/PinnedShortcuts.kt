package app.nivert.launcher

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Skróty przypięte przez inne aplikacje, np. strona dodana z przeglądarki. W launcherze skrót zachowuje się jak zwykła
 * aplikacja: zamiast nazwy pakietu ma klucz [key], więc działa na pulpicie, w docku, folderach, Bibliotece i wyszukiwarce.
 */
internal object PinnedShortcuts {
    /** [info] = null, gdy system akurat nie chce pokazać skrótów. Ikona jest wtedy z pamięci. */
    class Pin(val key: String, val label: String, val since: Long, val stamp: Long, val info: ShortcutInfo? = null)

    private const val PREFIX = "skrot:"
    private const val PREFS = "nivert_skroty"
    private const val KEY_KNOWN = "znane"
    private const val KEY_WAITING = "czeka"
    private const val TAG = "Nivert/Skroty"

    private val _changes = MutableStateFlow(0)

    /** Rośnie, gdy doszedł skrót, który trzeba położyć na pulpicie. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun key(packageName: String, id: String): String = "$PREFIX$packageName/${Uri.encode(id)}"
    fun isKey(name: String): Boolean = name.startsWith(PREFIX)

    /** Aplikacja, do której należy skrót. Zwykła nazwa pakietu wraca bez zmian. */
    fun packageOf(name: String): String = if (isKey(name)) name.removePrefix(PREFIX).substringBefore('/') else name
    private fun idOf(key: String): String = Uri.decode(key.substringAfter('/'))

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun service(context: Context) = context.getSystemService(LauncherApps::class.java)

    fun canUse(context: Context): Boolean = try {
        service(context)?.hasShortcutHostPermission() == true
    } catch (_: IllegalStateException) {
        false // Telefon jeszcze nie odblokowany po włączeniu.
    }

    private fun fromSystem(context: Context): List<ShortcutInfo>? {
        if (!canUse(context)) return null
        return try {
            val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            service(context)?.getShortcuts(query, Process.myUserHandle())
        } catch (e: SecurityException) {
            Log.w(TAG, "System nie oddał skrótów", e)
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "System nie oddał skrótów", e)
            null
        }
    }

    /**
     * Skróty pokazuje system, ale tylko domyślnemu launcherowi. Gdy ktoś na chwilę ustawi inny, bierzemy je z pamięci,
     * bo inaczej zniknęłyby z układu na zawsze.
     */
    @Synchronized
    fun list(context: Context): List<Pin> {
        val known = known(context)
        val found = fromSystem(context) ?: return known
        val now = System.currentTimeMillis()
        val pins = found.map { info ->
            val key = key(info.`package`, info.id)
            Pin(key, label(info), known.find { it.key == key }?.since ?: now, info.lastChangedTimestamp, info)
        }
        if (pins.map { listOf(it.key, it.label, it.stamp) } != known.map { listOf(it.key, it.label, it.stamp) }) {
            val json = JSONArray()
            pins.forEach { json.put(JSONObject().put("k", it.key).put("n", it.label).put("od", it.since).put("z", it.stamp)) }
            prefs(context).edit().putString(KEY_KNOWN, json.toString()).apply()
        }
        return pins
    }

    private fun known(context: Context): List<Pin> = try {
        val json = JSONArray(prefs(context).getString(KEY_KNOWN, "[]"))
        List(json.length()) { json.getJSONObject(it) }.map { Pin(it.getString("k"), it.getString("n"), it.getLong("od"), it.getLong("z")) }
    } catch (e: org.json.JSONException) {
        Log.w(TAG, "Uszkodzona lista skrótów", e)
        emptyList()
    }

    fun label(info: ShortcutInfo): String =
        info.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: info.longLabel?.toString()?.takeIf { it.isNotBlank() } ?: info.id

    fun icon(context: Context, info: ShortcutInfo): Drawable? = try {
        service(context)?.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)
    } catch (e: Exception) {
        Log.w(TAG, "Skrót bez ikony", e)
        null
    }

    fun start(context: Context, key: String, options: Bundle?): Boolean = try {
        service(context)?.startShortcut(packageOf(key), idOf(key), null, options, Process.myUserHandle()) != null
    } catch (e: Exception) {
        Log.w(TAG, "Skrót się nie otworzył", e)
        false
    }

    /** System zna tylko całą listę skrótów aplikacji, więc usunięcie to zapisanie jej bez tego jednego. */
    fun remove(context: Context, key: String): Boolean {
        val all = fromSystem(context) ?: return false
        val owner = packageOf(key)
        val left = all.filter { it.`package` == owner && it.id != idOf(key) }.map { it.id }
        return try {
            service(context)?.pinShortcuts(owner, left, Process.myUserHandle()) != null
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się usunąć skrótu", e)
            false
        }
    }

    /** Zapisane na dysku, bo launcher mógł w tym czasie nie działać. */
    @Synchronized
    fun putOnHome(context: Context, key: String) {
        prefs(context).edit().putStringSet(KEY_WAITING, waiting(context) + key).commit()
        _changes.value++
    }

    fun waiting(context: Context): Set<String> = prefs(context).getStringSet(KEY_WAITING, null).orEmpty().toSet()

    @Synchronized
    fun placed(context: Context, keys: Set<String>) {
        if (keys.isNotEmpty()) prefs(context).edit().putStringSet(KEY_WAITING, waiting(context) - keys).apply()
    }
}
