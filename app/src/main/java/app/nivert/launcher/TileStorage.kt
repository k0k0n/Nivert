package app.nivert.launcher

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface LoadStateResult {
    data object Missing : LoadStateResult
    data class Loaded(val state: LauncherState) : LoadStateResult
    data object Corrupted : LoadStateResult
}

object TileStorage {
    private const val PREFS_NAME = "metro_launcher_prefs"
    private const val KEY_STATE = "home_state"
    private const val KEY_STATE_PRE_MIGRATION_BACKUP = "home_state_pre_migration_backup"
    private const val KEY_STATE_PRE_MIGRATION_VC = "home_state_pre_migration_vc"
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    fun saveState(context: Context, state: LauncherState) {
        val appCtx = context.applicationContext
        ioScope.launch {
            saveStateSync(appCtx, state)
        }
    }

    private fun saveStateSync(context: Context, state: LauncherState) {
        val encoded = LauncherStateCodec.encode(
            state = state,
            includeNativeWidgetIds = true,
            includeCustomFiles = true,
            pretty = false
        )
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STATE, encoded)
            .apply()
    }

    fun exportBackupJson(
        state: LauncherState,
        includeCustomFiles: Boolean = false
    ): String = LauncherStateCodec.encode(
        state = state,
        includeNativeWidgetIds = false,
        includeCustomFiles = includeCustomFiles,
        backupFormat = "Nivert-v${BuildConfig.VERSION_NAME}",
        exportedAt = System.currentTimeMillis(),
        pretty = true
    )

    fun importBackupJson(raw: String, installedApps: List<AppInfo>): LauncherState? {
        if (!LauncherStateCodec.looksLikeValidBackup(raw)) {
            Log.w("Nivert/Storage", "importBackupJson: nieprawidłowy format kopii")
            return null
        }
        val parsed = parseStateFromJson(raw) ?: return null
        val withoutNativeIds = parsed.copy(
            items = parsed.items.filterNot { it.isNativeWidget },
            todayWidgets = parsed.todayWidgets.filterNot { it.isNativeAppWidget }
        )
        return TileGridEngine.syncInstalledApps(withoutNativeIds, installedApps)
    }

    fun loadStateSafe(context: Context): LoadStateResult {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STATE, null) ?: return LoadStateResult.Missing

        // Jednorazowa kopia starego surowego zapisu sprzed migracji na kotlinx.serialization.
        if (!prefs.contains(KEY_STATE_PRE_MIGRATION_BACKUP) && "\"schemaVersion\"" !in raw) {
            prefs.edit()
                .putString(KEY_STATE_PRE_MIGRATION_BACKUP, raw)
                .putInt(KEY_STATE_PRE_MIGRATION_VC, BuildConfig.VERSION_CODE)
                .apply()
        }

        val parsed = parseStateFromJson(raw)
        if (parsed != null) {
            // Po 2 kolejnych wersjach od udanej migracji sprzątamy starą kopię automatycznie.
            if (prefs.contains(KEY_STATE_PRE_MIGRATION_BACKUP)) {
                val savedVc = prefs.getInt(KEY_STATE_PRE_MIGRATION_VC, 0)
                if (savedVc == 0) {
                    prefs.edit().putInt(KEY_STATE_PRE_MIGRATION_VC, BuildConfig.VERSION_CODE).apply()
                } else if ((BuildConfig.VERSION_CODE - savedVc) > 2) {
                    prefs.edit()
                        .remove(KEY_STATE_PRE_MIGRATION_BACKUP)
                        .remove(KEY_STATE_PRE_MIGRATION_VC)
                        .apply()
                }
            }
            return LoadStateResult.Loaded(parsed)
        }

        if (!prefs.contains(KEY_STATE_PRE_MIGRATION_BACKUP)) {
            prefs.edit()
                .putString(KEY_STATE_PRE_MIGRATION_BACKUP, raw)
                .putInt(KEY_STATE_PRE_MIGRATION_VC, BuildConfig.VERSION_CODE)
                .apply()
        }
        Log.e("Nivert/Storage", "Nie udało się odczytać zapisanego układu — zablokowano nadpisanie domyślnym stanem")
        return LoadStateResult.Corrupted
    }

    fun hasPreMigrationBackup(context: Context): Boolean =
        !context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STATE_PRE_MIGRATION_BACKUP, null)
            .isNullOrBlank()

    fun loadPreMigrationBackup(context: Context, installedApps: List<AppInfo>): LauncherState? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STATE_PRE_MIGRATION_BACKUP, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return importBackupJson(raw, installedApps)
    }

    fun clearPreMigrationBackup(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_STATE_PRE_MIGRATION_BACKUP)
            .remove(KEY_STATE_PRE_MIGRATION_VC)
            .apply()
    }

    fun loadState(context: Context): LauncherState? =
        (loadStateSafe(context) as? LoadStateResult.Loaded)?.state

    fun parseStateFromJson(raw: String): LauncherState? {
        val parsed = LauncherStateCodec.decodeOrNull(raw)
        if (parsed == null) {
            Log.w("Nivert/Storage", "parseStateFromJson: nie udało się zdekodować stanu JSON")
        }
        return parsed
    }

    fun createDefaultState(installedApps: List<AppInfo>, settings: LauncherSettings = LauncherSettings()): LauncherState {
        val dockPreferred = listOf(
            "com.google.android.dialer",
            "com.google.android.apps.messaging",
            "com.android.chrome",
            "com.google.android.GoogleCamera"
        )
        val dock = dockPreferred
            .filter { pkg -> installedApps.any { it.packageName == pkg } }
            .toMutableList()
        val dockSlots = TileGridEngine.dockSlots(settings)
        if (dock.size < dockSlots) {
            installedApps
                .map { it.packageName }
                .filterNot { it in dock }
                .take(dockSlots - dock.size)
                .forEach { dock.add(it) }
        }

        val page1Priority = listOf(
            "com.whatsapp",
            "com.google.android.gm",
            "com.google.android.apps.maps",
            "com.spotify.music",
            "com.google.android.apps.photos",
            "com.google.android.youtube",
            "com.google.android.calendar",
            "com.android.settings"
        )

        val remainingApps = installedApps.filterNot { it.packageName in dock }
        val orderedApps = (
            page1Priority.mapNotNull { pkg -> remainingApps.find { it.packageName == pkg } } +
                remainingApps.filterNot { it.packageName in page1Priority }
            ).distinctBy { it.packageName }

        var state = LauncherState(
            items = listOf(
                HomeItem(UUID.randomUUID().toString(), page = 0, col = 0, row = 0, widgetType = WidgetType.CLOCK_WIDE),
                HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    col = 0,
                    row = 2,
                    widgetType = WidgetType.WEATHER_SMALL,
                    widgetStack = listOf(WidgetType.WEATHER_SMALL, WidgetType.CALENDAR_SMALL)
                ),
                HomeItem(UUID.randomUUID().toString(), page = 0, col = 2, row = 2, widgetType = WidgetType.BATTERY_SMALL),
                HomeItem(UUID.randomUUID().toString(), page = 1, col = 0, row = 0, widgetType = WidgetType.NOTIFICATIONS_WIDE)
            ),
            dockPackages = dock.take(dockSlots),
            pageCount = 2,
            settings = settings
        )

        orderedApps.forEach { app ->
            state = TileGridEngine.addItem(
                state = state,
                item = HomeItem(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    col = 0,
                    row = 0,
                    packageName = app.packageName,
                    label = app.label
                ),
                preferredPage = 0
            )
        }

        return state
    }
}
