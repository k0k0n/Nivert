package app.nivert.launcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/**
 * Właściciel stanu ekranu głównego: układ (LauncherState), lista aplikacji, paczki ikon,
 * ładowanie, zapis na dysk i reakcja na instalację/odinstalowanie aplikacji.
 *
 * Stan jest trzymany jako Compose `State` (a nie StateFlow) celowo: `StartScreen` w wielu
 * miejscach czyta `state` zaraz po `updateState(...)` w tym samym handlerze i oczekuje nowej
 * wartości — tak samo jak przy wcześniejszym `var state by remember { mutableStateOf(...) }`.
 *
 * Zmiany względem poprzedniej logiki w composable:
 * - stan przeżywa odtworzenie kompozycji/Activity (ViewModel),
 * - po zmianie pakietów synchronizujemy aktualny stan z pamięci, zamiast ponownie czytać go
 *   z dysku (wcześniej świeża, jeszcze niezapisana zmiana mogła zostać nadpisana),
 * - odczyt i parsowanie JSON-a stanu odbywa się poza wątkiem głównym,
 * - zapis jest grupowany (debounce) i wymuszany w [flushPendingSave] (onStop) oraz w [onCleared].
 */
class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context get() = getApplication<Application>()

    private val _state = mutableStateOf(LauncherState(emptyList(), emptyList(), 2))
    val state: State<LauncherState> get() = _state

    private val _apps = mutableStateOf<List<AppInfo>>(emptyList())
    val apps: State<List<AppInfo>> get() = _apps

    private val _installedIconPacks = mutableStateOf<List<InstalledIconPack>>(emptyList())
    val installedIconPacks: State<List<InstalledIconPack>> get() = _installedIconPacks

    private val _isLoading = mutableStateOf(true)
    val isLoading: State<Boolean> get() = _isLoading

    // Startujemy od false, żeby nie czytać SharedPreferences na wątku głównym przy starcie;
    // rzeczywisty stan sprawdzamy asynchronicznie na Dispatchers.IO podczas wczytywania układu.
    private val _hasPreMigrationBackup = mutableStateOf(false)
    val hasPreMigrationBackup: State<Boolean> get() = _hasPreMigrationBackup

    private val _autoBackupStatus = mutableStateOf(AutoBackupStatus())
    val autoBackupStatus: State<AutoBackupStatus> get() = _autoBackupStatus

    private val _isRunningAutoBackup = mutableStateOf(false)
    val isRunningAutoBackup: State<Boolean> get() = _isRunningAutoBackup

    private var hasLoadedInitialState = false
    private var persistBlockedDueToCorruptedLoad = false
    private var reloadJob: Job? = null
    private var iconRefreshJob: Job? = null
    private var saveJob: Job? = null
    private var hasUnsavedChanges = false

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Aktualizacja aplikacji wysyła kilka broadcastów naraz (REMOVED + ADDED + REPLACED) —
            // krótkie opóźnienie skleja je w jedno przeładowanie.
            reloadApps(debounceMs = PACKAGE_EVENT_DEBOUNCE_MS)
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(appContext, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        reloadApps()
        viewModelScope.launch { PinnedShortcuts.changes.drop(1).collect { reloadApps() } }
    }

    fun updateState(newState: LauncherState) {
        val previous = _state.value
        _state.value = newState
        scheduleSave()
        if (hasLoadedInitialState && iconSourcesChanged(previous, newState)) {
            refreshIcons()
        }
    }

    /**
     * Ponownie wczytuje listę aplikacji i synchronizuje z nią układ.
     * Przy pierwszym wywołaniu stan pochodzi z dysku, przy kolejnych — z pamięci.
     */
    fun reloadApps(debounceMs: Long = 0L) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            IconPackManager.clearCache()

            val base: LauncherState? = if (hasLoadedInitialState) {
                _state.value
            } else {
                val (loaded, hasPreMig, abStatus) = withContext(Dispatchers.IO) {
                    val res = TileStorage.loadStateSafe(appContext)
                    Guide.load(appContext, isNew = res == LoadStateResult.Missing)
                    FreshNews.load(appContext, isNew = res == LoadStateResult.Missing)
                    Triple(
                        res,
                        TileStorage.hasPreMigrationBackup(appContext),
                        AutoBackupManager.loadStatus(appContext)
                    )
                }
                _hasPreMigrationBackup.value = hasPreMig
                _autoBackupStatus.value = abStatus
                when (loaded) {
                    is LoadStateResult.Loaded -> loaded.state
                    LoadStateResult.Missing -> null
                    LoadStateResult.Corrupted -> {
                        persistBlockedDueToCorruptedLoad = true
                        LiquidToast.show(
                            appContext,
                            str(R.string.could_not_read_the_layout_a),
                            Toast.LENGTH_LONG
                        )
                        null
                    }
                }
            }

            val priorityPackages: Set<String> = if (!hasLoadedInitialState && base != null) {
                extractFirstScreenPackages(base)
            } else {
                emptySet()
            }

            val loadedApps = AppRepository.loadInstalledApps(
                context = appContext,
                iconPackPackage = base?.settings?.iconPackPackage,
                appCustomizations = base?.appCustomizations ?: emptyMap(),
                iconStyle = base?.settings?.effectiveIconStyle ?: IconStyle.COLOR,
                keepCustomIcons = base?.settings?.hasThemedIcons == true,
                priorityPackages = priorityPackages,
                onPriorityReady = if (priorityPackages.isNotEmpty() && base != null) {
                    { fastApps ->
                        withContext(Dispatchers.Main) {
                            if (!hasLoadedInitialState) {
                                _apps.value = fastApps
                                _state.value = base
                                // Uznajemy stan za wczytany od razu przy pokazaniu pulpitu,
                                // żeby zmiany użytkownika w trakcie doczytywania reszty ikon nie zniknęły.
                                hasLoadedInitialState = true
                                _isLoading.value = false
                            }
                        }
                    }
                } else {
                    null
                }
            )
            // Jeśli w trakcie 2. etapu użytkownik zdążył zmienić styl/paczkę ikon, nie nadpisujemy ich starym wariantem.
            val iconSourceChangedDuringLoad = base != null && hasLoadedInitialState && iconSourcesChanged(base, _state.value)
            if (!iconSourceChangedDuringLoad) {
                _apps.value = loadedApps
            }
            _installedIconPacks.value = IconPackManager.discoverIconPacks(appContext)

            // Ładowanie trwa chwilę — synchronizujemy z tym, co jest w pamięci TERAZ, a nie z kopią sprzed ładowania.
            val current = if (hasLoadedInitialState) _state.value else base
            val synced = if (current == null) {
                TileStorage.createDefaultState(loadedApps, StartPlace.settings(appContext))
            } else {
                TileGridEngine.syncInstalledApps(current, loadedApps)
            }.let { withNewShortcuts(it, loadedApps) }
            // Bez updateState(): ikony zostały właśnie wczytane dla tego stanu, więc nie uruchamiamy refreshIcons().
            _state.value = synced
            hasLoadedInitialState = true
            scheduleSave()
            _isLoading.value = false
        }
    }

    /** Skrót dodany z innej aplikacji zawsze trafia na pulpit, także gdy nowe aplikacje idą tylko do Biblioteki. */
    private fun withNewShortcuts(state: LauncherState, loadedApps: List<AppInfo>): LauncherState {
        val waiting = loadedApps.filter { it.packageName in PinnedShortcuts.waiting(appContext) }
        PinnedShortcuts.placed(appContext, waiting.map { it.packageName }.toSet())
        return waiting.fold(state) { now, app -> TileGridEngine.addAppToHomeFromLibrary(now, app, preferredPage = now.pageCount - 1) }
    }

    private val _isSettingWallpaper = mutableStateOf(false)
    val isSettingWallpaper: State<Boolean> get() = _isSettingWallpaper

    /** Zdjęcie na tapetę i od razu pod szkło. Nowa tapeta potrafi odtworzyć cały ekran, więc praca nie może od niego zależeć. */
    fun putWallpaperInGlass(uri: Uri, width: Int, height: Int, inGlass: Boolean = true) {
        if (_isSettingWallpaper.value) return
        _isSettingWallpaper.value = true
        viewModelScope.launch {
            val done = WallpaperCopy.set(appContext, uri, width, height)
            _isSettingWallpaper.value = false
            if (done) DepthWallpaper.load(appContext, _state.value.settings.wallpaperDepth)
            if (done && inGlass && !_state.value.settings.wallpaperLensEnabled) updateSettings { it.withWallpaperInGlass(true) }
            LiquidToast.show(appContext, str(if (done) R.string.wallpaper_set else R.string.could_not_set_this_wallpaper), Toast.LENGTH_SHORT)
        }
    }

    fun putWallpaperOnLock(same: Boolean) {
        if (_isSettingWallpaper.value) return
        _isSettingWallpaper.value = true
        viewModelScope.launch {
            val done = WallpaperCopy.putOnLock(appContext, same)
            _isSettingWallpaper.value = false
            if (!done) LiquidToast.show(appContext, str(R.string.could_not_set_this_wallpaper), Toast.LENGTH_SHORT)
        }
    }

    // --- Operacje mutujące stan układu (wydzielone ze StartScreen) ---

    fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) {
        val cur = _state.value
        updateState(cur.copy(settings = transform(cur.settings)))
    }

    fun recordAppLaunch(packageName: String) {
        updateState(TileGridEngine.recordAppLaunch(_state.value, packageName))
    }

    fun toggleAppLock(packageName: String) {
        updateState(TileGridEngine.toggleAppLock(_state.value, packageName))
    }

    fun unhideApp(packageName: String) {
        updateState(TileGridEngine.unhideApp(_state.value, packageName))
    }

    fun hideApp(packageName: String, appsByPackage: Map<String, AppInfo>) {
        updateState(TileGridEngine.hideApp(_state.value, packageName, appsByPackage))
    }

    fun showApp(packageName: String) {
        updateState(TileGridEngine.showApp(_state.value, packageName))
    }

    fun hideAndLockApp(packageName: String, appsByPackage: Map<String, AppInfo>) {
        updateState(TileGridEngine.hideAndLockApp(_state.value, packageName, appsByPackage))
    }

    fun restoreAllHiddenApps(appsByPackage: Map<String, AppInfo>) {
        updateState(TileGridEngine.restoreAllHiddenAppsToHome(_state.value, appsByPackage))
    }

    fun finishTasks(ids: Set<String>) {
        val cur = _state.value
        updateState(cur.copy(checklist = cur.checklist.map { if (it.id in ids) it.copy(isDone = true) else it }))
    }

    fun toggleChecklistItem(itemId: String) {
        val cur = _state.value
        val toggled = cur.checklist.map { entry ->
            if (entry.id == itemId) entry.copy(isDone = !entry.isDone) else entry
        }
        updateState(cur.copy(checklist = toggled))
    }

    /** Dotknięcie nawyku w widżecie: +krok (albo przełączenie dla nawyków 1×). */
    fun tapHabit(habitId: String, today: LocalDate = LocalDate.now()) =
        updateHabit(habitId) { HabitProgress.tap(it, today) }

    /** Przycisk „−” w widżecie: cofa jeden krok dzisiejszego postępu. */
    fun decrementHabit(habitId: String, today: LocalDate = LocalDate.now()) =
        updateHabit(habitId) { HabitProgress.decrement(it, today) }

    private inline fun updateHabit(habitId: String, change: (HabitItem) -> HabitItem) {
        val cur = _state.value
        val updatedHabits = cur.habits.map { h -> if (h.id == habitId) change(h) else h }
        if (updatedHabits != cur.habits) updateState(cur.copy(habits = updatedHabits))
    }

    fun applyAppearancePreset(preset: AppearancePreset) {
        val cur = _state.value
        updateState(cur.copy(settings = cur.settings.applyPreset(preset)))
    }

    fun saveCustomPreset(name: String) {
        val cur = _state.value
        val newPreset = cur.settings.toAppearancePreset(
            id = UUID.randomUUID().toString(),
            name = name
        )
        updateState(cur.copy(customPresets = cur.customPresets + newPreset))
    }

    fun deleteCustomPreset(presetId: String) {
        val cur = _state.value
        updateState(cur.copy(customPresets = cur.customPresets.filterNot { it.id == presetId }))
    }

    /** Aktywuje profil skupienia i zwraca jego obiekt (albo null, gdy nie istnieje). */
    fun activateFocusProfile(profileId: String, byClock: Boolean = false): FocusProfile? {
        val cur = _state.value
        val target = cur.focusProfiles.find { it.id == profileId } ?: return null
        updateState(FocusProfileEngine.applyProfileToState(cur, target.id).copy(clockProfileId = target.id.takeIf { byClock && it != FOCUS_PROFILE_NORMAL_ID }))
        return target
    }

    fun setAutoProfileSchedule(enabled: Boolean) {
        updateState(_state.value.copy(autoProfileScheduleEnabled = enabled))
    }

    /** Usuwa stronę do Biblioteki; zwraca parę (nowy stan, usunięte elementy do wyczyszczenia natywnych widżetów). */
    fun deletePage(targetPage: Int): Pair<LauncherState, List<HomeItem>> {
        val cur = _state.value
        val safePage = targetPage.coerceIn(0, (cur.pageCount - 1).coerceAtLeast(0))
        val removed = cur.items.filter { it.page == safePage }
        val updated = TileGridEngine.deletePageToLibrary(cur, safePage)
        updateState(updated)
        return updated to removed
    }

    /** Czyści stronę do Biblioteki; zwraca usunięte elementy do wyczyszczenia natywnych widżetów. */
    fun clearPage(targetPage: Int): List<HomeItem> {
        val cur = _state.value
        val safePage = targetPage.coerceIn(0, (cur.pageCount - 1).coerceAtLeast(0))
        val removed = cur.items.filter { it.page == safePage }
        updateState(TileGridEngine.clearPageToLibrary(cur, safePage))
        return removed
    }

    /** Zostawia tylko 1. stronę; zwraca usunięte elementy z pozostałych stron. */
    fun keepOnlyFirstPage(): List<HomeItem> {
        val cur = _state.value
        val removed = cur.items.filter { it.page > 0 }
        updateState(TileGridEngine.keepOnlyFirstPage(cur))
        return removed
    }

    /** Odczytuje automatyczną kopię sprzed migracji zapisu i po udanym odczycie usuwa ją z preferencji. */
    fun consumePreMigrationBackupState(): LauncherState? {
        val restored = TileStorage.loadPreMigrationBackup(appContext, _apps.value) ?: return null
        TileStorage.clearPreMigrationBackup(appContext)
        _hasPreMigrationBackup.value = false
        return restored
    }

    /** Usuwa automatyczną kopię sprzed migracji bez przywracania. */
    fun discardPreMigrationBackup() {
        TileStorage.clearPreMigrationBackup(appContext)
        _hasPreMigrationBackup.value = false
    }

    fun configureAutoBackupFolder(treeUri: Uri, enableImmediately: Boolean, onDone: (AutoBackupStatus) -> Unit = {}) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                AutoBackupManager.saveFolder(appContext, treeUri, enableAfterPick = enableImmediately)
            }
            _autoBackupStatus.value = updated
            onDone(updated)
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean, onDone: (AutoBackupStatus) -> Unit = {}) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                AutoBackupManager.setEnabled(appContext, enabled)
            }
            _autoBackupStatus.value = updated
            onDone(updated)
        }
    }

    fun runAutoBackupNow(onResult: (AutoBackupRunResult) -> Unit) {
        if (_isRunningAutoBackup.value) return
        _isRunningAutoBackup.value = true
        val snapshot = _state.value
        viewModelScope.launch {
            val (result, status) = withContext(Dispatchers.IO) {
                val r = AutoBackupManager.performBackup(appContext, explicitState = snapshot)
                r to AutoBackupManager.loadStatus(appContext)
            }
            _autoBackupStatus.value = status
            _isRunningAutoBackup.value = false
            onResult(result)
        }
    }

    /** Podmienia stan przywróconą kopią i zwraca stare elementy/widżety do zwolnienia ich appWidgetId. */
    fun applyRestoredBackup(
        restored: LauncherState,
        reloadAssets: Boolean
    ): Pair<List<HomeItem>, List<TodayWidgetEntry>> {
        val prev = _state.value
        // Jawne przywrócenie kopii zapasowej odblokowuje zapis na dysk.
        persistBlockedDueToCorruptedLoad = false
        updateState(restored)
        if (reloadAssets) {
            reloadApps()
        }
        return prev.items to prev.todayWidgets
    }

    /** Wywoływane z Activity.onStop — zapisuje od razu, jeśli czeka zapis z opóźnieniem. */
    fun flushPendingSave() {
        saveJob?.cancel()
        saveJob = null
        if (persistBlockedDueToCorruptedLoad) return
        if (hasUnsavedChanges) {
            hasUnsavedChanges = false
            TileStorage.saveState(appContext, _state.value)
        }
    }

    override fun onCleared() {
        flushPendingSave()
        try {
            appContext.unregisterReceiver(packageReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver nie był zarejestrowany — nic do zrobienia.
        }
        super.onCleared()
    }

    private fun scheduleSave() {
        if (!hasLoadedInitialState || persistBlockedDueToCorruptedLoad) return // nie nadpisujemy zapisu pustym ani błędnym stanem
        hasUnsavedChanges = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            flushPendingSave()
        }
    }

    /** Zbiera pakiety widoczne od razu na 1. stronie pulpitu i w Docku (do szybkiego 1. etapu ładowania). */
    private fun extractFirstScreenPackages(state: LauncherState): Set<String> = buildSet {
        state.dockPackages.forEach { slot ->
            val dfId = slot.dockFolderIdOrNull()
            if (dfId != null) {
                state.dockFolders[dfId]?.packages?.let(::addAll)
            } else {
                add(slot)
            }
        }
        state.items.forEach { item ->
            if (item.page == 0) {
                item.packageName?.let(::add)
                addAll(item.folderPackages)
            }
        }
    }

    private fun iconSourcesChanged(old: LauncherState, new: LauncherState): Boolean =
        old.settings.iconPackPackage != new.settings.iconPackPackage ||
            old.appCustomizations != new.appCustomizations ||
            // W pamięci jest tylko wariant ikony dla aktywnego stylu — zmiana stylu wymaga przeładowania z cache.
            old.settings.effectiveIconStyle != new.settings.effectiveIconStyle ||
            old.settings.hasThemedIcons != new.settings.hasThemedIcons

    /** Zmiana paczki ikon, stylu ikon lub personalizacji aplikacji: przerysuj ikony i odśwież etykiety kafelków. */
    private fun refreshIcons() {
        iconRefreshJob?.cancel()
        iconRefreshJob = viewModelScope.launch {
            val source = _state.value
            val refreshedApps = AppRepository.loadInstalledApps(
                context = appContext,
                iconPackPackage = source.settings.iconPackPackage,
                appCustomizations = source.appCustomizations,
                iconStyle = source.settings.effectiveIconStyle,
                keepCustomIcons = source.settings.hasThemedIcons
            )
            _apps.value = refreshedApps
            val byPkg = refreshedApps.associateBy { it.packageName }
            val cur = _state.value
            val relabeledItems = cur.items.map { item ->
                if (item.isApp && item.packageName != null) {
                    val newLabel = byPkg[item.packageName]?.label
                    if (newLabel != null && newLabel != item.label) item.copy(label = newLabel) else item
                } else {
                    item
                }
            }
            if (relabeledItems != cur.items) {
                updateState(cur.copy(items = relabeledItems))
            }
        }
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 400L
        const val PACKAGE_EVENT_DEBOUNCE_MS = 300L
    }
}
