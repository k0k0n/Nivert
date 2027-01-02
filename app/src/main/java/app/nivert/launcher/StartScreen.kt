package app.nivert.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Ekran główny. Tutaj jest tylko kolejność warstw: pulpit, wyspa i kosz, a nad nimi okna.
 * Stan trzyma [StartStage], a jego opis mówi, gdzie szukać reszty.
 */
@Composable
fun StartScreen(
    homePressTrigger: IntState = remember { mutableIntStateOf(0) },
    returnFromAppTrigger: IntState = remember { mutableIntStateOf(0) },
    runUpdateTrigger: Int = 0,
    showNewsTrigger: Int = 0,
    openTasksTrigger: Int = 0,
    windowFocusTrigger: IntState = remember { mutableIntStateOf(0) },
    homeEntrance: HomeEntrance = remember { HomeEntrance() },
    launcherViewModel: LauncherViewModel = viewModel(),
    onLaunchApp: (String) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val stage = remember(context, view, haptic, launcherViewModel, homeEntrance) {
        StartStage(context, scope, haptic, launcherViewModel, homeEntrance, view)
    }
    stage.onLaunchApp = onLaunchApp
    stage.pagerState = rememberPagerState(initialPage = 1, pageCount = { stage.homePageCount + 2 })
    KeepPagerAligned(stage.pagerState)
    stage.launchers = stage.rememberStartLaunchers()

    with(stage) {
        val scenery = rememberStartScenery()
        // Inteligentne sugestie: tylko dla karty „Sugestie” w Bibliotece.
        // Pomijamy aplikacje ukryte i zablokowane (nie mogą wyskakiwać same z siebie).
        val suggestionExcluded = remember(state.hiddenAppPackages, state.hiddenLockedPackages, state.lockedPackages) {
            state.hiddenAppPackages + state.hiddenLockedPackages + state.lockedPackages
        }
        val smartSuggestions = rememberSmartSuggestions(
            apps = apps,
            excluded = suggestionExcluded,
            usageCounts = state.usageCounts,
            enabled = state.settings.smartSuggestionsEnabled
        )

        KeepPagesInOrder()
        AnswerHomeAndReturn(homePressTrigger, runUpdateTrigger, showNewsTrigger, openTasksTrigger)
        WatchRest()
        PrepareSearch()
        DropEmptyPages()
        KeepDataFresh()
        RemindAboutTasks()
        ShowGuide()
        FollowProfileSchedule()
        KeepSystemBars(scenery.palette, scenery.photoTone, windowFocusTrigger, returnFromAppTrigger)
        HandleBack()

        CompositionLocalProvider(
            LocalTiltState provides scenery.tilt,
            LocalGlassPalette provides scenery.palette,
            LocalOverlayMotion provides overlayMotion,
            LocalMarqueeRound provides rememberMarqueeRound(returnFromAppTrigger),
            LocalLiquidLens provides scenery.lens,
            LocalDepthMotion provides scenery.depth,
            LocalLightLook provides scenery.isLight,
            LocalScreenResting provides { screenRest.resting },
            LocalWallpaperRims provides scenery.rims.takeIf { scenery.rimPen != null },
            LocalWindowPanes provides scenery.panes.takeIf { scenery.lens },
            LocalMarqueeActive provides (
                settings.marqueeTextEnabled && !scenery.isLight && !isEditMode && !isTodayEditMode && !anyOverlayOpen
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .followFinger(stage)
                    .sceneryBackdrop(stage, scenery)
            ) {
                TodayWeather(scenery)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .sceneryDepth(stage, scenery)
                        .statusBarsPadding()
                        .pinchToPageOverview(stage)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        HomeContent(smartSuggestions)
                    }
                }

                HomeIsland()
                TrashDropPill(
                    drag = dockDrag,
                    settings = settings,
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                HomeLookWindow()

                // Późniejsze okno leży wyżej.
                LibraryCategoryWindow()
                WidgetCardWindow()
                PhotoWindow()
                SettingsWindow()
                FolderWindow()
                SearchWindow()
                WidgetPickerWindow()
                WidgetCreatorWindow()
                ItemEditWindow()
                TodayLookWindow()
                DockPickerWindow()
                PageOverviewWindow()
                HiddenVaultWindow()
                WhatsNewWindow()
                AppCustomizationWindow()
                HabitsAndContactsWindows()
                BackupAndProfileWindows()
                HoldMenu()
                LibraryCategoryPickerWindow()
                UpdatePopupHost()
                TourWindow()
                // Nad wszystkimi oknami, ale pod komunikatami: te potwierdzają zgody udzielone w przewodniku.
                GuideWindow()
                ToastHost(settings, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** Gdzie jest palec: potrzebuje tego przeciąganie z docka i przygotowanie wyszukiwarki w ciszy. */
private fun Modifier.followFinger(stage: StartStage): Modifier = pointerInput(stage) {
    stage.dockDrag.trashMargin = 14.dp.toPx()
    awaitPointerEventScope {
        while (true) {
            val changes = awaitPointerEvent(PointerEventPass.Initial).changes
            changes.firstOrNull()?.let { stage.dockDrag.pointer = it.position }
            stage.fingerOnScreen = changes.any { it.pressed }
        }
    }
}
