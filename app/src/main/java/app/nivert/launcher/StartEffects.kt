package app.nivert.launcher

import android.app.Activity
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.*
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch


// To, co na ekranie głównym dzieje się samo: reakcje na system, zegar i powrót na pulpit.

/** Strony i tryby edycji: usunięta strona, przejście na Bibliotekę albo Widok Dzisiaj, zamknięte ustawienia. */
@Composable
internal fun StartStage.KeepPagesInOrder() {
    LaunchedEffect(showSettings) {
        if (!showSettings) settingsOpenAppearance = false
    }
    LaunchedEffect(homePageCount) {
        if (pagerState.currentPage > homePageCount + 1) {
            pagerState.scrollToPage(1)
        }
    }
    LaunchedEffect(pagerState, appLibraryPageIndex) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { curPage ->
                val onToday = curPage == 0
                val onLib = curPage >= appLibraryPageIndex
                if ((onLib || onToday) && isEditMode) {
                    isEditMode = false
                }
                if (!onToday && isTodayEditMode) {
                    isTodayEditMode = false
                }
            }
    }
    LaunchedEffect(pagerState) {
        // Tryb edycji Biblioteki kończy się po przejściu na inną stronę.
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { isLibraryEditMode = false }
    }
}

/** Przycisk domu, wejście na pulpit oraz aktualizacja i zadania otwarte z powiadomienia. */
@Composable
internal fun StartStage.AnswerHomeAndReturn(homePressTrigger: IntState, runUpdateTrigger: Int, showNewsTrigger: Int, openTasksTrigger: Int) {
    LaunchedEffect(Unit) {
        // Bez collectLatest: wyjście w połowie ruchu cofa postęp, a ten sam ruch po prostu leci dalej.
        snapshotFlow { homeEntrance.round }.collect { homeEntrance.play() }
    }
    LaunchedEffect(homeEntrance.motion, pagerState) {
        if (homeEntrance.motion == HomeMotion.ACCORDION) accordion.follow(pagerState)
    }
    // Pole tekstowe zostaje złożone na sąsiedniej stronie, więc klawiatura zostawała nad pulpitem.
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun putKeyboardAway() {
        focus.clearFocus()
        keyboard?.hide()
    }
    val latestOnHomePressed by rememberUpdatedState {
        // Nakładki, np. wyszukiwarka, chowają klawiaturę same, razem ze swoim ruchem.
        if (!anyOverlayOpen) putKeyboardAway()
        onHomePressed()
    }
    LaunchedEffect(Unit) {
        snapshotFlow { homePressTrigger.intValue }.collect { if (it > 0) latestOnHomePressed() }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.drop(1).collect { putKeyboardAway() }
    }

    LaunchedEffect(runUpdateTrigger) {
        if (runUpdateTrigger > 0) {
            openUpdates()
            OtaHub.runAvailableUpdate(context)
        }
    }
    LaunchedEffect(showNewsTrigger) {
        // Sama strona z listą zmian i przyciskiem. Nic się od tego nie pobiera ani nie instaluje.
        if (showNewsTrigger > 0) openUpdates()
    }
    LaunchedEffect(openTasksTrigger) {
        if (openTasksTrigger > 0) {
            snapshotFlow { isLoading }.first { !it }
            overlays.closeAll()
            overlays.open(StartOverlay.Card(CardKind.TASKS, from = null))
        }
    }
}

/** Budziki zadań zgodne z listą, a zadania odhaczone w powiadomieniu odhaczone też na niej. */
@Composable
internal fun StartStage.RemindAboutTasks() {
    // Także po powrocie na pulpit: mogła się zmienić strefa czasowa albo zegar telefonu.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visit++
        onPauseOrDispose {}
    }
    LaunchedEffect(state.checklist, isLoading, visit) {
        if (!isLoading) TaskReminders.sync(context, state.checklist)
    }
    val done by TaskReminders.done.collectAsState()
    LaunchedEffect(done, isLoading) {
        if (isLoading || done.isEmpty()) return@LaunchedEffect
        launcherViewModel.finishTasks(done)
        TaskReminders.forgetDone(context, done)
    }
}

/** Pilnuje, kiedy ozdobny ruch może zasnąć. */
@Composable
internal fun StartStage.WatchRest() {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { screenRest.watch(owner) { fingerOnScreen } }
}

/** Wyszukiwarka otwiera się i zamyka jednym ruchem, a jej okno czeka gotowe. */
@Composable
internal fun StartStage.PrepareSearch() {
    LaunchedEffect(searchPull, showSearch) { searchPull.settle(open = showSearch) }
    // Budowanie okna wyszukiwarki trwa kilka klatek, więc robimy to w ciszy, a nie pod palcem.
    // Po zamknięciu stara kopia znika razem z wpisanym tekstem i po chwili powstaje świeża.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                SearchFlowRules.preparation(
                    onScreen = showSearch || searchPull.inTree,
                    busy = isLoading || fingerOnScreen || anyOverlayOpen || pagerState.isScrollInProgress || islandExpanded.value
                )
            }.collectLatest { step ->
                when (step) {
                    SearchFlowRules.Preparation.IN_USE -> searchPrepared = false
                    SearchFlowRules.Preparation.WAIT -> Unit
                    SearchFlowRules.Preparation.QUIET -> if (!searchPrepared) {
                        delay(SearchFlowRules.QUIET_MS)
                        searchPrepared = true
                    }
                }
            }
        }
    }
}

/** Dane widżetów i aktualizacje: przy starcie, po zmianie ustawień i co jakiś czas. */
@Composable
internal fun StartStage.KeepDataFresh() {
    val hasNotificationAccess = rememberNotificationAccess()
    LaunchedEffect(hasNotificationAccess) {
        if (hasNotificationAccess) {
            MediaHub.bind(context)
        }
    }

    LaunchedEffect(hasCalendarAccess, isLoading) {
        if (!isLoading && hasCalendarAccess) {
            CalendarHub.refreshEvents(context)
        }
    }

    val today by TodayDateHub.currentDate.collectAsState()
    LaunchedEffect(today) {
        if (!isLoading) CalendarHub.refreshEvents(context)
    }

    LaunchedEffect(Unit) { TimerHub.restore(context) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.whileOnTop {
            delay(AFTER_RETURN_MS)
            BluetoothBatteryHub.follow(context)
        }
    }

    DisposableEffect(context) {
        StepCounterHub.start(context)
        onDispose {
            StepCounterHub.stop(context)
        }
    }

    LaunchedEffect(Unit) {
        QuickControlsHub.init(context)
        BluetoothBatteryHub.refresh(context)
        SystemMonitorHub.refresh(context)
        UpdateCheckJob.schedule(context)
        OtaHub.finishedUpdate(context)
        OtaHub.checkSilentlyIfDue(context)
        owner.whileOnTop {
            while (true) {
                delay(3L * 60L * 1000L)
                OtaHub.checkSilentlyIfDue(context)
            }
        }
    }

    LaunchedEffect(isLoading, settings.autoGpsWeather) {
        if (!isLoading && settings.autoGpsWeather) {
            maybeRefreshAutoGpsWeather(force = true)
        }
    }

    LaunchedEffect(Unit) {
        owner.whileOnTop {
            while (true) {
                TodayDateHub.refreshIfChanged()
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }

    LaunchedEffect(settings.temperatureUnit) { Degrees.use(context, settings.temperatureUnit) }

    LaunchedEffect(settings.weatherLat, settings.weatherLon, settings.weatherCity, isLoading) {
        if (!isLoading) {
            WeatherHub.refreshIfNeeded(settings)
            LocationCompassHub.refreshLocation(context, settings)
        }
    }

    LaunchedEffect(apps, state.usageCounts, isLoading) {
        if (!isLoading && apps.isNotEmpty()) {
            ScreenTimeHub.refresh(context, apps, state.usageCounts, ScreenTimeHub.GAP_MS)
        }
    }
}

/** Profil skupienia włączany o wyznaczonej godzinie. */
@Composable
internal fun StartStage.FollowProfileSchedule() {
    // Po ponownym uruchomieniu wracamy do tego, co zegar już włączył.
    var seen by remember { mutableStateOf(state.clockProfileId) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(state.autoProfileScheduleEnabled, state.focusProfiles, owner) {
        if (!state.autoProfileScheduleEnabled) {
            seen = null
            return@LaunchedEffect
        }
        // Profil zmienia tylko wygląd pulpitu, więc wystarczy sprawdzić go po powrocie.
        owner.whileOnTop {
            while (true) {
                val hour = LocalTime.now().hour
                val change = FocusProfileEngine.clockChange(state, hour, seen)
                seen = FocusProfileEngine.resolveScheduledProfileId(state.focusProfiles, hour)
                if (change != null) activateFocusProfile(change, byClock = true)
                delay(LiveTicks.untilNextMinute(System.currentTimeMillis()))
            }
        }
    }
}

/** Gest i przycisk Wstecz: najpierw okna, potem tryby edycji, na końcu pierwsza strona. */
@Composable
internal fun StartStage.HandleBack() {
    // Od Androida 14 okno na wierzchu uchyla się razem z gestem Wstecz; wcześniej postęp nie przychodzi.
    PredictiveBackHandler(enabled = true) { progress ->
        try {
            progress.collect { event -> if (overlays.anyOpen) overlayMotion.back = event.progress }
        } catch (cancelled: CancellationException) {
            scope.launch {
                animate(overlayMotion.back ?: 0f, 0f, animationSpec = tween(180)) { value, _ -> overlayMotion.back = value }
                overlayMotion.back = null
            }
            throw cancelled
        }
        overlayMotion.back = null
        // Najpierw nakładki (kolejność: StartOverlay.backPriority), potem tryby edycji, na końcu powrót na pulpit.
        val closed = overlays.closeTopmost()
        when {
            closed is StartOverlay.ImportBackupPassword -> importPasswordError = null
            closed is StartOverlay.Folder -> openFolderInEditMode = false
            closed != null -> Unit
            showHomeLook -> showHomeLook = false
            dockDrag.parked.isNotEmpty() -> spreadStack()
            isTodayEditMode -> isTodayEditMode = false
            isEditMode -> isEditMode = false
            pagerState.currentPage != 1 || !pagerState.isAligned -> scope.launch { pagerState.animateScrollToPage(1) }
        }
    }
}

/** Kolor ikon systemu nad pulpitem i pasek nawigacji. Po powrocie odświeża też to, co mogło się zmienić poza launcherem. */
@Composable
internal fun StartStage.KeepSystemBars(
    palette: WallpaperGlassPalette,
    photoTone: PhotoTone?,
    windowFocusTrigger: IntState,
    returnFromAppTrigger: IntState
) {
    // Góra zdjęcia bywa inna niż reszta, np. jasne niebo nad ciemnym lasem.
    val lightUnderStatusBar = photoTone?.lightTop ?: palette.isLightWallpaper
    val latestLightUnderStatusBar by rememberUpdatedState(lightUnderStatusBar)
    val latestIsLightWallpaper by rememberUpdatedState(palette.isLightWallpaper)
    fun applySystemBarsAppearance() {
        val act = context as? Activity ?: return
        val win = act.window ?: return
        val onHomeDesktop = pagerState.settledPage in 1..homePageCount
        // Biblioteka i Widok Dzisiaj mają w jasnym motywie jasną zasłonę.
        val lightBehindBars = if (onHomeDesktop) latestIsLightWallpaper else ActiveTheme.isLight
        val lightBehindStatusBar = if (onHomeDesktop) latestLightUnderStatusBar else ActiveTheme.isLight
        val lightOverlayScrim = ActiveTheme.lightGlass?.hasLightScrim == true
        // Przewodnik jest ciemny także w jasnym motywie, więc ikony systemu nad nim są jasne.
        val darkIconsAllowed = !anyOverlayOpen || lightOverlayScrim && !overlays.isOpen(StartOverlay.Guide::class)
        val hideNav = state.settings.hideNavigationBar
        try {
            val ctrl = WindowInsetsControllerCompat(win, win.decorView)
            ctrl.isAppearanceLightStatusBars = lightBehindStatusBar && darkIconsAllowed
            ctrl.isAppearanceLightNavigationBars = lightBehindBars && darkIconsAllowed
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideNav) {
                ctrl.hide(WindowInsetsCompat.Type.navigationBars())
            } else {
                ctrl.show(WindowInsetsCompat.Type.navigationBars())
            }
        } catch (e: Exception) {
            Log.w("Nivert/StartScreen", "Nieoczekiwany błąd operacji", e)
        }
    }

    DisposableEffect(context) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        var refreshJob: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                refreshJob?.cancel()
                StepCounterHub.start(context, live = false)
            }
            if (event == Lifecycle.Event.ON_PAUSE && showHiddenVault) {
                showHiddenVault = false
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                applySystemBarsAppearance()
                TodayDateHub.refreshIfChanged()
                OtaHub.continueAfterPermission(context)
                refreshJob?.cancel()
                refreshJob = scope.launch {
                    delay(120L)
                    applySystemBarsAppearance()
                    // Reszta czeka na koniec powrotu: to odczyty z systemu i dysku, które zabierały pierwsze klatki.
                    delay(AFTER_RETURN_MS)
                    hasPostNotificationsAccess = OtaHub.canNotify(context)
                    // Zgody można też nadać i cofnąć w ustawieniach Androida.
                    hasCalendarAccess = CalendarHub.hasPermission(context)
                    hasContactsAccess = ContactsRepository.hasPermission(context)
                    lastCrashReport = CrashLog.getLastCrash(context)
                    QuickControlsHub.refreshRingerMode(context)
                    QuickControlsHub.refreshRadios(context)
                    CalendarHub.refreshEvents(context)
                    WeatherHub.refreshIfNeeded(settings)
                    SystemMonitorHub.refresh(context)
                    StepCounterHub.start(context)
                    maybeRefreshAutoGpsWeather(force = false)
                    if (apps.isNotEmpty()) {
                        ScreenTimeHub.refresh(context, apps, state.usageCounts, ScreenTimeHub.GAP_MS)
                    }
                    delay(1800L)
                    OtaHub.checkSilentlyIfDue(context)
                }
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
        }
    }

    LaunchedEffect(
        palette.isLightWallpaper,
        lightUnderStatusBar,
        ActiveTheme.isLight,
        anyOverlayOpen,
        homePageCount,
        settings.hideNavigationBar
    ) {
        snapshotFlow { windowFocusTrigger.intValue to returnFromAppTrigger.intValue }.collectLatest {
            applySystemBarsAppearance()
            if (state.settings.hideNavigationBar) {
                delay(140L)
                applySystemBarsAppearance()
            }
        }
    }

    // Zmiana strony w HorizontalPager odświeża kolor ikon paska stanu przez snapshotFlow,
    // bez wywoływania pełnej rekompozycji StartScreen() przy każdym przesunięciu.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { applySystemBarsAppearance() }
    }
}

/** Zmienia się po powrocie na pulpit, a z nim zaczynają od nowa długie teksty. */
@Composable
internal fun rememberMarqueeRound(returnFromAppTrigger: IntState): Int {
    // Liczniki z MainActivity czytamy w efektach, a nie w kompozycji: inaczej każdy powrót na pulpit
    // składałby cały ekran od nowa, zanim pokaże się pierwsza klatka.
    var marqueeRound by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        snapshotFlow { returnFromAppTrigger.intValue }.collectLatest { round ->
            if (round > 0) {
                delay(AFTER_RETURN_MS)
                marqueeRound = round
            }
        }
    }
    return marqueeRound
}

@Composable
internal fun StartStage.rememberNotificationAccess(): Boolean {
    val isListenerConnected by NotificationHub.isConnected.collectAsStateWithLifecycle()
    return isListenerConnected || NotificationHub.isPermissionGranted(context)
}
