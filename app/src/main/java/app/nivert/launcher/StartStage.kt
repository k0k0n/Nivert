package app.nivert.launcher

import android.content.Context
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.hapticfeedback.HapticFeedback
import kotlinx.coroutines.CoroutineScope

internal enum class NativeWidgetDestination {
    HOME,
    TODAY
}

internal data class PendingNativeWidgetRequest(
    val appWidgetId: Int,
    val info: InstalledAppWidgetInfo,
    val size: NativeWidgetSize,
    val destination: NativeWidgetDestination
)

/**
 * Stan ekranu głównego: co jest otwarte, co jest edytowane i co z tego wynika. Rysowanie i akcje dostają go w całości,
 * więc nowa część pulpitu nie wymaga dopisywania parametrów po drodze.
 *
 * - akcje: StartActions.kt (aplikacje), StartPageActions.kt (strony i widżety),
 * - zgody i wybieranie plików: StartLaunchers.kt,
 * - to, co dzieje się samo: StartEffects.kt, a szkło, rozmycie i pochylenie: StartScenery.kt,
 * - rysowanie: StartHome.kt, StartWindows.kt, StartEditWindows.kt i StartSettingsWindow.kt.
 */
@Stable
internal class StartStage(
    val context: Context,
    val scope: CoroutineScope,
    val haptic: HapticFeedback,
    val launcherViewModel: LauncherViewModel,
    val homeEntrance: HomeEntrance,
    view: View
) {
    /** Ustawiane przy składaniu ekranu, bo pamięta je Compose, a nie ta klasa. */
    lateinit var pagerState: PagerState
    lateinit var launchers: StartLaunchers
    var onLaunchApp: (String) -> Unit = {}

    var hasContactsAccess by mutableStateOf(ContactsRepository.hasPermission(context))
    var hasCalendarAccess by mutableStateOf(CalendarHub.hasPermission(context))
    /** Kiedy poprosiliśmy o powiadomienia: natychmiastowa odmowa znaczy, że system nie pokazał pytania. */
    var askedForNotificationsAt = 0L
    var hasPostNotificationsAccess by mutableStateOf(OtaHub.canNotify(context))
    var lastCrashReport by mutableStateOf(CrashLog.getLastCrash(context))

    // Stan układu, lista aplikacji i ładowanie żyją w LauncherViewModel (przeżywają odtworzenie ekranu).
    val apps by launcherViewModel.apps
    val state by launcherViewModel.state
    val isLoading by launcherViewModel.isLoading
    var isEditMode by mutableStateOf(false)
    /** Panel wyglądu nad pulpitem. Nie jest nakładką, bo zmiany widać na pulpicie obok niego, bez rozmycia. */
    var showHomeLook by mutableStateOf(false)
    /** Ikony odłożone razem: przez chwilę można z nich zrobić folder. */
    var droppedTogether by mutableStateOf<List<String>>(emptyList())

    // Wszystkie nakładki (dialogi, panele, menu) mają jedno źródło prawdy: StartOverlayHost.
    // Zmienne poniżej to tylko widoki na niego, więc reszta ekranu korzysta z nich jak dawniej.
    val overlays = StartOverlayHost()
    var showSearch by overlays.flag(StartOverlay.Search)
    var showSettings by overlays.flag(StartOverlay.Settings)
    // Ustawienia otwarte z paska edycji („Wygląd”) startują od razu na podstronie Wygląd.
    var settingsOpenAppearance by mutableStateOf(false)
    var showWidgetPicker by overlays.flag(StartOverlay.WidgetPicker)
    var widgetCreator by overlays.slot(StartOverlay.WidgetCreator::class, { it.target }, { StartOverlay.WidgetCreator(it) })
    var widgetPickerDestination by mutableStateOf(NativeWidgetDestination.HOME)
    var showDockPicker by overlays.flag(StartOverlay.DockPicker)
    var editingItemId by overlays.slot(StartOverlay.EditItem::class, { it.itemId }, { StartOverlay.EditItem(it) })
    var todayLook by overlays.slot(StartOverlay.EditTodayLook::class, { it.type }, { StartOverlay.EditTodayLook(it) })
    var openFolderId by overlays.slot(StartOverlay.Folder::class, { it.folderId }, { StartOverlay.Folder(it) })
    var openFolderInEditMode by mutableStateOf(false)
    var hapticTarget by overlays.slot(StartOverlay.HapticMenu::class, { it.target }, { StartOverlay.HapticMenu(it) })
    var expandedLibraryCategory by overlays.slot(
        StartOverlay.LibraryCategory::class,
        { it.category },
        { StartOverlay.LibraryCategory(it) }
    )
    var showPageOverview by overlays.flag(StartOverlay.PageOverview)
    var showHiddenVault by overlays.flag(StartOverlay.HiddenVault)
    var customizingAppPkg by overlays.slot(
        StartOverlay.CustomizeApp::class,
        { it.packageName },
        { StartOverlay.CustomizeApp(it) }
    )
    val installedIconPacks by launcherViewModel.installedIconPacks
    val hasPreMigrationBackup by launcherViewModel.hasPreMigrationBackup
    val autoBackupStatus by launcherViewModel.autoBackupStatus
    val isRunningAutoBackup by launcherViewModel.isRunningAutoBackup
    var enableAutoBackupAfterFolderPick by mutableStateOf(false)
    var isTodayEditMode by mutableStateOf(false)
    var whatsNewChangelog by overlays.slot(StartOverlay.WhatsNew::class, { it.changelog }, { StartOverlay.WhatsNew(it) })
    /** Ustawienia mają przejść na podstronę Aktualizacje. */
    var settingsOpenUpdates by mutableStateOf(false)

    fun openUpdates() {
        overlays.closeAll()
        settingsOpenUpdates = true
        showSettings = true
    }
    /** Popup aktualizacji stoi tam, gdzie wyspa, więc ona na ten czas ustępuje. */
    var updatePopupShown by mutableStateOf(false)
    var pendingNativeWidget by mutableStateOf<PendingNativeWidgetRequest?>(null)
    var editingFocusProfileId by overlays.slot(
        StartOverlay.FocusProfileEditor::class,
        { it.profileId },
        { StartOverlay.FocusProfileEditor(it) }
    )
    var showExportBackupDialog by overlays.flag(StartOverlay.ExportBackup)
    var pendingExportPassword by mutableStateOf("")
    var pendingEncryptedImportBytes by overlays.slot(
        StartOverlay.ImportBackupPassword::class,
        { it.encryptedBytes },
        { StartOverlay.ImportBackupPassword(it) }
    )
    var importPasswordError by mutableStateOf<String?>(null)
    var isDecryptingBackup by mutableStateOf(false)
    var showHabitsEditor by overlays.flag(StartOverlay.HabitsEditor)
    var showQuickContactsEditor by overlays.flag(StartOverlay.QuickContactsEditor)

    val activeFocusProfile by derivedStateOf {
        state.focusProfiles.find { it.id == state.activeProfileId } ?: state.focusProfiles.firstOrNull()
    }
    val visibleHomePages by derivedStateOf {
        FocusProfileEngine.resolveVisiblePages(state.pageCount, activeFocusProfile, isEditMode)
    }

    // Strona 0 = Widok Dzisiaj, 1..homePageCount = widoczne strony pulpitu, homePageCount + 1 = Biblioteka.
    val homePageCount: Int get() = visibleHomePages.size.coerceAtLeast(1)
    val appLibraryPageIndex: Int get() = homePageCount + 1
    fun currentHomePageIndex(): Int =
        visibleHomePages.getOrElse((pagerState.currentPage - 1).coerceIn(0, visibleHomePages.lastIndex)) { 0 }

    val appsByPackage by derivedStateOf { apps.associateBy { it.packageName } }
    // Ustawienia do rysowania w bieżącym motywie. Do zapisu zawsze state.settings.
    val settings by derivedStateOf { state.settings.forRendering() }
    // Biblioteka widzi aplikacje z kategoriami przypisanymi ręcznie („Przenieś do kategorii”).
    private val categoryOverrides by derivedStateOf { state.libraryCategoryOverrides }
    val libraryApps by derivedStateOf {
        val overrides = categoryOverrides
        if (overrides.isEmpty()) apps else apps.map { a -> overrides[a.packageName]?.let { a.copy(category = it) } ?: a }
    }
    var isLibraryEditMode by mutableStateOf(false)
    var libraryMovePackage by mutableStateOf<String?>(null)

    val activeEditingItem by derivedStateOf {
        state.items.find { it.id == editingItemId }
    }
    val activeOpenFolder by derivedStateOf {
        val fid = openFolderId?.dockFolderIdOrNull()
        if (fid != null) {
            state.dockFolders[fid]?.let { df ->
                HomeItem(
                    id = "$DOCK_FOLDER_PREFIX${df.id}",
                    page = -1,
                    col = 0,
                    row = 0,
                    label = df.label,
                    folderPackages = df.packages,
                    isCoverFolder = df.isCoverFolder
                )
            }
        } else {
            state.items.find { it.id == openFolderId && it.isFolder }
        }
    }
    val existingFolders by derivedStateOf {
        state.items.filter { it.isFolder }
    }

    // Folder i edycja kafelka liczą się tylko wtedy, gdy ich element nadal istnieje (jak wcześniej).
    val anyOverlayOpen by derivedStateOf {
        overlays.anyOpenExcept(StartOverlay.Folder::class, StartOverlay.EditItem::class) ||
            activeOpenFolder != null || activeEditingItem != null
    }
    // Wyszukiwarka rozmywa i cofa pulpit własnym postępem, razem z kartą, a nie osobnym zegarem.
    val nonSearchOverlayOpen by derivedStateOf {
        overlays.anyOpenExcept(StartOverlay.Folder::class, StartOverlay.EditItem::class, StartOverlay.Search::class) ||
            activeOpenFolder != null || activeEditingItem != null
    }

    val overlayMotion = OverlayMotion()
    val searchPull = SearchPull(scope, view)
    val searchFlow = SearchFlow(searchPull)

    /** Ukryta wyszukiwarka jest już zbudowana i otworzy się bez zacięcia. */
    var searchPrepared by mutableStateOf(false)
    var fingerOnScreen by mutableStateOf(false)
    val screenRest = ScreenRest()

    // Stan czytany tylko w efektach i rysowaniu: rozwinięcie wyspy nie może składać całego pulpitu od nowa.
    val islandExpanded = mutableStateOf(false)
    internal val accordion = AccordionSpring()
    val dockDrag = HomeDockDrag()

    /** Strona pusta z wyboru: dopiero dodana albo wyczyszczona. Zostaje, dopóki ktoś z niej nie wyjdzie. */
    var keptPage by mutableStateOf<Int?>(null)
    val pageNames = PageNames()
    var lastAutoGpsCheckMs = 0L

    fun updateState(newState: LauncherState) {
        launcherViewModel.updateState(newState)
    }
}
