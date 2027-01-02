package app.nivert.launcher

import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import java.time.LocalDate
import kotlin.math.sign

/**
 * Cały launcher na zwykłej JVM: prawdziwa aktywność, aplikacje podane przez system i układ wczytany z zapisu.
 * Testy pojedynczych reguł nie widzą, jak części ekranu działają razem, np. że ukryta wyszukiwarka woła klawiaturę.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "pl-w393dp-h851dp-xhdpi")
class LauncherScreenTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var launcher: ActivityController<MainActivity>
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun start() {
        // Bez sieci: pogoda i sprawdzanie aktualizacji nie mogą zmieniać wyniku.
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", "9")
        rule.mainClock.autoAdvance = false
        shadowOf(context.getSystemService(android.hardware.SensorManager::class.java)).addSensor(gyroscope)
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        repeat(12) { install("app.$it", "Apka $it") }
        fun app(i: Int, col: Int, row: Int, page: Int = 0) =
            HomeItem(id = "i$i", page = page, col = col, row = row, packageName = "app.$i")
        val items = listOf(
            HomeItem(id = "w", page = 0, col = 0, row = 0, widgetType = WidgetType.NOTES_SMALL),
            app(0, 0, 4),
            app(1, 1, 4),
            HomeItem(id = "f", page = 0, col = 2, row = 4, label = "Teczka", folderPackages = listOf("app.2", "app.3")),
            app(4, 0, 0, page = 1)
        )
        // Zapis idzie w tle i mógł tam jeszcze czekać układ z poprzedniego testu, więc czekamy na swój.
        val mark = ++layouts
        // Fabryka ViewModeli pamięta aplikację z pierwszego testu i kolejne czytałyby jej pliki.
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        TileStorage.saveState(context, LauncherState(items, listOf("app.5", "app.6"), 2, stepGoal = mark))
        while (TileStorage.loadState(context)?.stepGoal != mark) Thread.sleep(5)
        Guide.done(context)
        Tour.go(context, null)
        launcher = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true)
        repeat(100) { if ("Apka 0" !in shown()) pass(100) } // Aplikacje wczytują się w tle.
        pass(1_500)
    }

    @After fun stop() {
        launcher.pause().stop().destroy()
        System.clearProperty("https.proxyHost")
        System.clearProperty("https.proxyPort")
    }

    @Test fun keyboardComesOnlyWithSearch() {
        pass(4_000) // W tej ciszy launcher przygotowuje ukrytą kopię wyszukiwarki.
        assertTrue("jest pole wyszukiwarki", count(hasSetTextAction()) > 0)
        repeat(2) { round ->
            assertFalse("klawiatura na pulpicie ($round)", keyboardVisible())
            assertEquals("fokus na pulpicie ($round)", 0, count(isFocused()))
            swipe(EMPTY, EMPTY.copy(y = 150f), 16)
            assertTrue("klawiatura w wyszukiwarce ($round)", keyboardVisible())
            assertShown("Anuluj")
            back()
            assertHidden("Anuluj")
            pass(3_000)
        }
        assertFalse(keyboardVisible())
    }

    @Test fun updateHappensOnOneCard() {
        val news = ReleaseChangelog("v9.0", added = listOf("Nowa karta aktualizacji"))
        val release = OtaReleaseInfo("v9.0-b999", "9.0", 999L, "", "Nivert.apk", 12_000_000L, changelog = news)
        try {
            OtaHub.show(OtaUiState(OtaStatus.UPDATE_AVAILABLE, availableRelease = release))
            pass(3_000)
            assertShown("Nivert 9.0", "Nowa wersja • 11,4 MB", "Zobacz")
            tap("Zobacz")
            pass(1_500)
            // Na ekranie aktualizacji jest jedna karta, bez popupu nad nią.
            assertShown("Sprawdzaj w tle", "Pobieraj przez Wi-Fi", "Aktualizuj", "Co nowego")
            assertHidden("Zobacz")
            assertEquals(1, count(hasText("Nivert 9.0")))
            assertShown("Nowa karta aktualizacji") // Zmiany widać przed instalacją, a nie po niej.
            OtaHub.show(OtaHub.state.value.copy(status = OtaStatus.DOWNLOADING, downloadProgress = 0.45f))
            pass(1_500)
            assertShown("Pobieram 45%", "5,1 MB z 11,4 MB", "Anuluj")
            OtaHub.show(OtaHub.state.value.copy(status = OtaStatus.INSTALLING))
            pass(1_000)
            assertShown("Instalowanie…", "Nivert zniknie na chwilę i sam wróci")
            OtaHub.show(OtaHub.state.value.copy(status = OtaStatus.READY_TO_INSTALL, installNote = "Instalacja anulowana"))
            pass(1_000)
            assertShown("Zainstaluj", "Instalacja anulowana")
            OtaHub.show(OtaUiState(OtaStatus.UP_TO_DATE))
            pass(1_000)
            assertShown("Masz najnowszą wersję", "Sprawdź aktualizacje")
        } finally {
            OtaHub.show(OtaUiState())
        }
    }

    /** Propozycja na pulpicie sama znika po chwili i nie wraca, a palcem w górę znika od razu. */
    @Test fun updateOfferLeavesOnItsOwn() {
        fun offer(tag: String) = OtaHub.show(OtaUiState(OtaStatus.UPDATE_AVAILABLE, availableRelease = OtaReleaseInfo(tag, tag, 999L, "", "Nivert.apk", 12_000_000L)))
        try {
            offer("9.1")
            pass(3_000)
            assertShown("Nivert 9.1")
            pass(12_000)
            assertHidden("Nivert 9.1")
            pass(5_000)
            assertHidden("Nivert 9.1")
            offer("9.2")
            pass(3_000)
            rule.onAllNodes(hasText("Nivert 9.2"), useUnmergedTree = true).onFirst().performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f) }
            pass(1_500)
            assertHidden("Nivert 9.2")
        } finally {
            OtaHub.show(OtaUiState())
        }
    }

    /** „Co nowego?” z powiadomienia otwiera stronę z listą zmian i niczego samo nie zaczyna. Po podmianie wersji nic nie wyskakuje. */
    @Test fun newsComeFromTheNotificationAndNotAfterTheUpdate() {
        pass(5_000)
        assertHidden("Co nowego w Nivert")
        val news = ReleaseChangelog("v9.0", fixed = listOf("Zegar chodzi równo"))
        val offer = OtaUiState(OtaStatus.UPDATE_AVAILABLE, availableRelease = OtaReleaseInfo("v9.0-b999", "9.0", 999L, "", "Nivert.apk", 12_000_000L, changelog = news))
        fun tapNotification(build: Long) = launcher.newIntent(Intent().putExtra(OtaHub.EXTRA_SHOW_NEWS, true).putExtra("extra_from_build", build)).also { pass(1_000) }
        try {
            OtaHub.show(offer)
            tapNotification(BuildConfig.VERSION_CODE - 1L)
            assertHidden("Zegar chodzi równo")
            tapNotification(BuildConfig.VERSION_CODE.toLong())
            assertShown("Nivert 9.0", "Aktualizuj", "Zegar chodzi równo", "Zgłoś błąd")
            assertEquals("samo nic nie pobiera", offer, OtaHub.state.value.copy(currentVersionName = offer.currentVersionName, currentVersionCode = offer.currentVersionCode))
        } finally {
            OtaHub.show(OtaUiState())
        }
        pass(500)
        assertHidden("Zegar chodzi równo")
    }

    /** Kto ma powiadomienia, dostaje samo powiadomienie, bez drugiej wiadomości na pulpicie. */
    @Test fun offerOnTheHomeScreenIsOnlyWithoutNotifications() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        try {
            launcher.pause().resume()
            pass(2_000)
            OtaHub.show(OtaUiState(OtaStatus.UPDATE_AVAILABLE, availableRelease = OtaReleaseInfo("9.3", "9.3", 999L, "", "Nivert.apk", 12_000_000L)))
            pass(3_000)
            assertHidden("Nivert 9.3")
        } finally {
            OtaHub.show(OtaUiState())
            shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Okno otwarte z podstrony Ustawień zamyka się samo, a podstrona pod nim zostaje. */
    @Test fun windowsAboveSettingsReturnToThem() {
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        tap("Aktualizacje i co nowego")
        tap("Co nowego")
        assertShown("Co nowego w Nivert")
        back()
        assertHidden("Co nowego w Nivert")
        assertShown("Zgłoś błąd")
        tap("Co nowego")
        tap("Gotowe")
        assertHidden("Co nowego w Nivert")
        assertShown("Zgłoś błąd")
        try {
            OtaHub.show(OtaUiState(OtaStatus.UPDATE_AVAILABLE, availableRelease = OtaReleaseInfo("v9.0-b999", "9.0", 999L, "", "Nivert.apk", 12_000_000L)))
            pass(500)
            pass(500)
            assertShown("Aktualizuj", "Zgłoś błąd")
        } finally {
            OtaHub.show(OtaUiState())
        }
        back()
        assertHidden("Zgłoś błąd")
        assertShown("Tryby pulpitu")
        back()
        assertHidden("Tryby pulpitu")
    }

    /** Bez zgody powiadomienie o wydaniu nie przyjdzie, więc prosi o nią strona aktualizacji. */
    @Test fun updatesPageAsksForNotifications() {
        val offer = "Włącz powiadomienia o aktualizacjach"
        fun deny() {
            val asked = shadowOf(launcher.get()).lastRequestedPermission
            assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked.requestedPermissions.toList())
            launcher.get().onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
            pass(300)
        }
        fun openedSettings(): Boolean = generateSequence { shadowOf(context).nextStartedActivity }
            .any { it.action == Settings.ACTION_APP_NOTIFICATION_SETTINGS }
        try {
            repeat(2) { swipe(RIGHT, LEFT) }
            tap("Ustawienia Nivert")
            tap("Aktualizacje i co nowego")
            assertShown(offer)
            openedSettings()
            tap(offer)
            SystemClock.sleep(2_000)
            deny()
            assertFalse("odmowa po pytaniu niczego nie otwiera", openedSettings())
            tap(offer)
            deny()
            assertTrue("bez pytania otwierają się ustawienia Androida", openedSettings())
            shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            launcher.pause().resume()
            pass(3_000)
            assertHidden(offer)
        } finally {
            shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Domysły (tu inne „Apki”) nie blokują otwarcia jedynej aplikacji o wpisanej nazwie. */
    @Test fun onlyMatchOpensByItself() {
        tap("Szukaj")
        rule.onAllNodes(hasSetTextAction(), useUnmergedTree = true).onFirst().performTextInput("Apka 11")
        pass(1_500)
        assertEquals("app.11", launched())
    }

    @Test fun searchFindsAndLaunchesApp() {
        ViewModelProvider(launcher.get())[LauncherViewModel::class.java].updateSettings { it.copy(searchAutoLaunch = false) }
        pass(300)
        tap("Szukaj")
        rule.onAllNodes(hasSetTextAction(), useUnmergedTree = true).onFirst().performTextInput("Apka 11")
        pass(1_500)
        assertShown("Apka 11") // Najlepszy wynik jest na górze listy, a nie przewinięty ponad nią.
        tap("Apka 11")
        assertEquals("app.11", launched())
    }

    /** „Pulpit” to też słowo z polecenia „Ustawienia Nivert” i nazwisko w kontaktach. */
    @Test fun searchPutsAppsFirst() {
        install("app.remote", "Pulpit zdalny")
        context.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:app.remote")))
        pass(3_000)
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, OneContact("Jan Pulpitowski"))
        tap("Szukaj")
        rule.onAllNodes(hasSetTextAction(), useUnmergedTree = true).onFirst().performTextInput("pulpit")
        repeat(100) { if ("Jan Pulpitowski" !in shown()) pass(100) } // Kontakty czyta wątek w tle.
        pass(500)
        val (app, command, contact) = listOf("Pulpit zdalny", "Ustawienia Nivert", "Jan Pulpitowski").map { place(it).y }
        assertTrue("aplikacja $app, polecenie $command, kontakt $contact", app < command && command < contact)
    }

    /** Telefon ustawiony na język, którego nie mamy, dostaje angielski. Zapis zostaje ten sam. */
    @Config(qualifiers = "de-rDE-w393dp-h851dp-xhdpi")
    @Test fun otherLanguagesGetEnglish() {
        assertShown("Search", "Checklist", "Teczka")
        hold("Apka 0")
        assertShown("Uninstall app", "Pin to dock")
        home()
        repeat(2) { swipe(RIGHT, LEFT) }
        assertShown("App library", "Recently added", "Other")
        tap("Nivert settings")
        assertShown("Updates and what's new", "Home screen modes", "Normal")
    }

    @Test fun iconLaunchesApp() {
        tap("Apka 1")
        assertEquals("app.1", launched())
    }

    @Test fun pagesAndHomeButton() {
        assertShown("Apka 0", "Teczka", "Apka 5")
        swipe(LEFT, RIGHT)
        assertShown("TRYB PULPITU")
        home()
        assertShown("Apka 0")
        swipe(RIGHT, LEFT)
        assertShown("Apka 4", "Apka 5")
        swipe(RIGHT, LEFT)
        assertShown("Biblioteka aplikacji", "Ostatnio dodane")
        home()
        assertShown("Apka 0")
    }

    /**
     * Za skrajną stroną nic nie ma, więc ekran tylko lekko się ugina i po puszczeniu wraca. Za Biblioteką odjeżdżał
     * o odstęp między stronami, wracał i tak w kółko, dopóki palec jechał.
     */
    @Test fun animationSetsLeaveTheScreenComplete() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        val power = shadowOf(context.getSystemService(android.os.PowerManager::class.java))
        for (motion in HomeMotion.entries) {
            model.updateSettings { it.copy(homeMotion = motion) }
            pass(500)
            swipe(Offset(680f, 1200f), Offset(150f, 1200f))
            pass(1_500)
            assertShown("Apka 4")
            assertHidden("Apka 0")
            swipe(Offset(150f, 1200f), Offset(680f, 1200f))
            pass(1_500)
            assertShown("Apka 0", "Teczka")
            power.setIsInteractive(false)
            launcher.pause().stop()
            power.setIsInteractive(true)
            launcher.restart().start().resume()
            pass(3_000)
            tap("Apka 0")
            pass(500)
            assertEquals("$motion", "app.0", launched())
        }
    }

    @Test fun animationSetIsChosenInSettings() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        tap("Animacje")
        assertShown("Domyślne", "Kaskada", "Harmonijka", "Domino")
        tap("Kaskada")
        assertEquals(HomeMotion.CASCADE, model.state.value.settings.homeMotion)
        tap("Harmonijka")
        assertEquals(HomeMotion.ACCORDION, model.state.value.settings.homeMotion)
        assertTrue(shown().any { it.startsWith("Kolumny ruszają") })
    }

    @Test fun weatherOnTodayCanBeTurnedOff() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("na całej")
        pass(1_000)
        tap("Pogoda na całej stronie Dzisiaj")
        pass(500)
        assertTrue(model.state.value.settings.weatherOnToday)
        tap("Pogoda na całej stronie Dzisiaj")
        assertFalse(model.state.value.settings.weatherOnToday)
    }

    /** Strona w stronie: Wstecz wraca o jeden poziom, a szukajka prowadzi prosto do opcji. */
    @Test fun settingsGoDeeperAndBack() {
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        tap("Gesty")
        tap("Przesunięcie w górę")
        assertShown("Biblioteka")
        tap("Biblioteka")
        back()
        assertShown("Przytrzymaj „Szukaj”", "Biblioteka")
        back()
        assertHidden("Przytrzymaj „Szukaj”")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("podpisy")
        pass(1_000)
        assertShown("Podpisy pod ikonami", "Ikony i siatka")
        tap("Podpisy pod ikonami")
        assertShown("Paczka ikon", "4×6")
        back()
        back()
        assertHidden("Paczka ikon")
    }

    @Test fun screenBendsGentlyPastTheLastPage() {
        fun left(text: String) = nodesOnScreen().last { text in texts(it) }.boundsInRoot.left
        fun bends(text: String, step: Float) {
            val screen = rule.onAllNodes(isRoot()).onFirst()
            val start = left(text)
            var at = Offset(WIDTH / 2f, 700f)
            val way = mutableListOf<Float>()
            fun move(by: Float) {
                at += Offset(by, 0f)
                screen.performTouchInput { moveTo(at) }
                rule.mainClock.advanceTimeByFrame()
                way += (left(text) - start) * sign(step)
            }
            screen.performTouchInput { down(at) }
            repeat(24) { move(step) }
            assertTrue("$text cofa się w trakcie: $way", way.zipWithNext().all { (a, b) -> b >= a - 0.6f })
            assertTrue("$text ugina się za słabo albo za mocno: $way", way.last() in 8f..PullBackRules.EDGE_LIMIT.value * context.resources.displayMetrics.density + 1f)
            // Palec wraca: najpierw prostuje się strona.
            val bent = way.last()
            repeat(3) { move(-step) }
            assertTrue("$text nie wraca za palcem: $way", way.last() < bent)
            screen.performTouchInput { up() }
            pass(1_000)
            assertEquals(text, start, left(text), 0.6f)
        }
        repeat(4) { if ("Biblioteka aplikacji" !in shown()) swipe(RIGHT, LEFT) }
        bends("Biblioteka aplikacji", -5f)
        bends("Biblioteka aplikacji", -7f)
        swipe(LEFT, RIGHT)
        assertHidden("Biblioteka aplikacji")
        repeat(4) { if ("TRYB PULPITU" !in shown()) swipe(LEFT, RIGHT) }
        bends("TRYB PULPITU", 5f)
        swipe(RIGHT, LEFT)
        assertShown("Apka 0")
    }

    /** Pole zostaje złożone na sąsiedniej stronie, więc samo nie zgubi fokusu ani klawiatury. */
    @Test fun keyboardLeavesWithTheLibrary() {
        fun openSearch() {
            repeat(3) { if ("Biblioteka aplikacji" !in shown()) swipe(RIGHT, LEFT) }
            tap("Biblioteka aplikacji")
            assertTrue("klawiatura w Bibliotece", keyboardVisible())
        }
        openSearch()
        home()
        assertShown("Apka 0")
        assertFalse("klawiatura po przycisku domu", keyboardVisible())
        openSearch() // Biblioteka wraca do kategorii, a nie do porzuconego szukania.
        swipe(LEFT, RIGHT)
        assertShown("Apka 4")
        assertFalse("klawiatura po przesunięciu strony", keyboardVisible())
    }

    /** Ruch ma tylko przesuwać gotowe warstwy. Składanie w każdej klatce klatkowało na słabszych telefonach. */
    @Test fun motionDoesNotRecompose() {
        val screen = rule.onAllNodes(isRoot()).onFirst()
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        /** W ilu z 45 klatek coś się składało. Samo otwarcie i zamknięcie zajmuje ich kilka. */
        fun assertCalm(what: String, limit: Int, start: () -> Unit) {
            start()
            var last = changes()
            val busy = (1..45).count {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                Snapshot.sendApplyNotifications()
                rule.mainClock.advanceTimeByFrame()
                changes().let { now -> (now != last).also { last = now } }
            }
            assertTrue("$what: składanie w $busy z 45 klatek", busy <= limit)
            pass(1_500)
        }
        fun close() = launcher.get().onBackPressedDispatcher.onBackPressed()
        pass(4_000) // Gotowa, ukryta wyszukiwarka też nie może się składać razem z ruchem innych okien.
        val icon = place("Apka 0")
        assertCalm("menu się otwiera", 10) { screen.performTouchInput { longClick(icon, 600) } }
        assertCalm("menu się zamyka", 10) { close() }
        val folder = place("Teczka")
        assertCalm("folder się otwiera", 10) { screen.performTouchInput { down(folder); up() } }
        assertCalm("folder się zamyka", 10) { close() }
        editMode()
        assertCalm("ikony się kołyszą", 2) { pass(1_000) }
    }

    /** Karta to kilkanaście ikon. Składana dopiero w klatce, w której wjeżdża, szarpała przewijaniem Biblioteki. */
    @OptIn(InternalComposeTracingApi::class)
    @Test fun libraryCardsAreReadyBeforeScrolling() {
        listOf("camera", "spotify", "reddit", "chrome", "whatsapp", "allegro", "uber", "bank").forEach { name ->
            repeat(5) { install("app.$name$it", "$name $it") }
        }
        context.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:app.bank0")))
        pass(3_000)
        // Aplikacje wczytują się w tle i dokładają strony pulpitu, więc droga do Biblioteki może się wydłużyć.
        var calm = 0
        repeat(150) {
            val now = shown()
            when {
                "Edytuj Bibliotekę" !in now -> { swipe(RIGHT, LEFT); calm = 0 }
                "Foto i Wideo" !in now -> { Thread.sleep(20); pass(100) }
                calm < 30 -> { calm++; pass(100) }
            }
        }
        assertShown("Edytuj Bibliotekę", "Foto i Wideo")
        assertTrue("karty nie mieszczą się na ekranie: ${shown()}", "Zablokowane" !in shown())
        val screen = rule.onAllNodes(isRoot()).onFirst()
        var composed = 0
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { if ("AppLibraryCategoryCard" in info) composed++ }
            override fun traceEventEnd() = Unit
        })
        try {
            for ((from, to) in listOf(1_300f to 300f, 300f to 1_250f)) {
                screen.performTouchInput { down(Offset(WIDTH / 2, from)) }
                for (i in 1..25) {
                    screen.performTouchInput { moveTo(Offset(WIDTH / 2, from + (to - from) * i / 25f)) }
                    Snapshot.sendApplyNotifications()
                    rule.mainClock.advanceTimeByFrame()
                }
                screen.performTouchInput { up() }
                if (from > to) assertShown("Zablokowane")
            }
        } finally {
            Composer.setTracer(object : CompositionTracer {
                override fun isTraceInProgress() = false
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit
                override fun traceEventEnd() = Unit
            })
        }
        assertEquals("karty składane w trakcie przewijania", 0, composed)
    }

    @Test fun searchStartsWithFrequentAndHasNoSuggestions() {
        tap("Szukaj")
        pass(800)
        assertTrue("kolejność", place("Częste").x < place("Wszystkie").x && place("Wszystkie").x < place("Kategorie").x)
        assertTrue("bez sugestii", shown().none { it.equals("Sugestie", ignoreCase = true) })
    }

    @Test fun libraryCardsChangePlaces() {
        repeat(5) { if ("Edytuj Bibliotekę" !in shown()) swipe(RIGHT, LEFT) }
        pass(2_000)
        val from = place("Ostatnio dodane")
        val to = place("Sugestie")
        val screen = rule.onAllNodes(isRoot()).onFirst()
        val card = Offset(0f, -150f) // Podpis leży pod kartą.
        screen.performTouchInput { down(from + card) }
        pass(1_000)
        for (i in 1..20) {
            screen.performTouchInput { moveTo(from + card + (to - from) * (i / 20f)) }
            rule.mainClock.advanceTimeByFrame()
        }
        pass(500)
        screen.performTouchInput { up() }
        pass(1_500)
        assertEquals("przeniesiona karta", to, place("Ostatnio dodane"))
        assertEquals("ustąpiła miejsca", from, place("Sugestie"))
    }

    @Test fun holdMenuAndItsWindows() {
        hold("Apka 0")
        assertShown("Odinstaluj aplikację", "Przypnij do Docka")
        tap("Edytuj nazwę i ikonę")
        assertHidden("Odinstaluj aplikację")
        assertShown("Zapisz zmiany")
        home()
        assertHidden("Zapisz zmiany")

        hold("Apka 0")
        tap("Usuń z ekranu głównego")
        assertHidden("Apka 0")
        assertShown("Apka 1")
    }

    /** Menu nie może zmieniać treści w trakcie ruchu, bo cała karta przeskakuje. */
    @Test fun holdMenuKeepsItsContentWhileMoving() {
        val owner = object : ContextWrapper(context) { override fun getPackageName() = "app.0" }
        val shortcut = ShortcutInfo.Builder(owner, "skrot").setShortLabel("Nowa karta").setIntent(Intent(Intent.ACTION_VIEW)).build()
        shadowOf(launcher.get().getSystemService(LauncherApps::class.java)).run {
            setHasShortcutHostPermission(true)
            addDynamicShortcut(shortcut)
        }
        val heights = mutableSetOf<Int>()
        fun watch(frames: Int): Int = (1..frames).count {
            Thread.sleep(3)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            val open = "Przypnij do Docka" in shown()
            if (open) {
                assertShown("Nowa karta")
                heights += place("Przypnij do Docka").y.toInt()
            }
            open
        }
        val at = place("Apka 0")
        val screen = rule.onAllNodes(isRoot()).onFirst()
        screen.performTouchInput { longClick(at, 600) }
        assertTrue("menu się otworzyło", watch(60) > 0)
        assertTrue("pierwsze menu wypływa z ikony: $heights", heights.size > 5)
        launcher.get().onBackPressedDispatcher.onBackPressed()
        assertTrue("menu się zamyka na oczach", watch(40) in 3..30)

        // Usunięta ikona też nie zabiera menu jego treści.
        hold("Apka 0")
        val remove = place("Usuń z ekranu głównego")
        screen.performTouchInput { down(remove) }
        screen.performTouchInput { up() }
        assertTrue("menu usuniętej ikony zamyka się na oczach", watch(5) in 3..5)
        // Drugie stuknięcie w zamykane menu nie może przywrócić układu sprzed pierwszego.
        val pin = place("Przypnij do Docka")
        screen.performTouchInput { down(pin) }
        screen.performTouchInput { up() }
        pass(1_500)
        assertHidden("Przypnij do Docka")
        assertHidden("Apka 0")
    }

    @Test fun messagesStayInTheLauncher() {
        LiquidToast.show(context, "Pierwszy komunikat")
        pass(500)
        assertShown("Pierwszy komunikat")
        LiquidToast.show(context, "Drugi komunikat")
        pass(500)
        assertHidden("Pierwszy komunikat")
        assertShown("Drugi komunikat")
        pass(3_500)
        assertHidden("Drugi komunikat")
        assertNull("Android nie pokazuje drugiego", ShadowToast.getLatestToast())

        LiquidToast.show(context, "Zaraz inny ekran")
        launcher.pause()
        pass(500)
        assertEquals("Zaraz inny ekran", ShadowToast.getTextOfLatestToast())
        LiquidToast.show(context, "Poza launcherem")
        assertEquals("Poza launcherem", ShadowToast.getTextOfLatestToast())
        launcher.resume()
        pass(500)
        assertHidden("Zaraz inny ekran")
    }

    @Test fun folderChecklistAndCategory() {
        tap("Teczka")
        assertShown("Apka 2", "Apka 3")
        back()
        tap("Checklista")
        assertShown("Checklista i Notatki")
        home()
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Inne")
        assertShown("12 aplikacji • przytrzymaj i przesuń albo puść")
        hold("Apka 7")
        tap("Przenieś do kategorii")
        val sheet = setOf("Przenieś do kategorii", "Apka 7", "Kategoria systemowa: Inne")
        assertShown(*sheet.toTypedArray())
        val category = place("Inne")
        val screen = rule.onAllNodes(isRoot()).onFirst()
        screen.performTouchInput { down(category) }
        screen.performTouchInput { up() }
        val closing = (1..20).count {
            Thread.sleep(3)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            val open = "Przenieś do kategorii" in shown()
            if (open) assertShown(*sheet.toTypedArray())
            open
        }
        assertTrue("arkusz znika na oczach: $closing", closing in 3..18)
        pass(1_000)
        assertShown("Biblioteka aplikacji")
        tap("Ustawienia Nivert")
        assertShown("Aktualizacje i co nowego", "Tryby pulpitu")
        home()
        assertShown("Apka 0")
    }

    /** Zadanie dopisane w otwartej karcie dostaje termin, a powiadomienie o nim otwiera tę samą kartę. */
    @Test fun taskGetsItsDeadlineInTheOpenedCard() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        tap("Checklista")
        rule.onAllNodes(hasSetTextAction(), useUnmergedTree = true).onFirst().performTextInput("Oddać książki")
        pass(300)
        tap("Dodaj")
        assertShown("Bez terminu", "Dziś", "Jutro", "Inny dzień")
        assertHidden("Przypomnij o")
        fun due() = model.state.value.checklist.single().due
        // Godzina jest do ustawienia od razu po wybraniu dnia.
        val tomorrow = LocalDate.now().plusDays(1)
        tap("Jutro")
        assertShown("Przypomnij o")
        assertEquals(TaskDue(tomorrow, 9 * 60), due())
        fun turn(name: String, rows: Int) {
            val wheel = rule.onNodeWithContentDescription(name, useUnmergedTree = true)
            val row = wheel.fetchSemanticsNode().size.height / 3f
            wheel.performTouchInput { down(center) }
            repeat(10) {
                wheel.performTouchInput { moveBy(Offset(0f, -(row * rows + viewConfiguration.touchSlop) / 10f)) }
                pass(100)
            }
            wheel.performTouchInput { up() }
            pass(1_500)
        }
        turn("Godzina", 2)
        assertEquals(TaskDue(tomorrow, 11 * 60), due())
        turn("Minuty", 1)
        assertEquals(TaskDue(tomorrow, 11 * 60 + 5), due())
        // Miesiąc rozwija się w karcie i zastępuje kółka, zamiast leżeć na nich. Otwiera się na wybranym dniu, więc 31. już na następnym.
        tap("Inny dzień")
        assertHidden("Przypomnij o")
        rule.onNodeWithContentDescription("Następny miesiąc", useUnmergedTree = true).performClick()
        pass(500)
        tap("20")
        assertShown("Przypomnij o")
        assertEquals(TaskDue(java.time.YearMonth.from(tomorrow).plusMonths(1).atDay(20), 11 * 60 + 5), due())
        back()
        assertHidden("Checklista i Notatki")
        assertShown("Oddać książki")

        launcher.newIntent(Intent(context, MainActivity::class.java).putExtra("extra_open_tasks", true))
        pass(1_000)
        assertShown("Checklista i Notatki")
        TaskReminders.receive(context, Intent(TaskReminders.ACTION_DONE).putExtra("extra_task", model.state.value.checklist.single().id))
        pass(500)
        assertTrue("odhaczone w powiadomieniu", model.state.value.checklist.single().isDone)
        assertTrue(TaskReminders.done.value.isEmpty())
    }

    /** Kropki stron tylko w ruchu. „Szukaj” wraca zaraz po tym, jak strona stanie, a nie po czasie, w którym oko już czeka. */
    @Test fun searchPillComesBackRightAfterThePageStops() {
        assertShown("Szukaj")
        val screen = rule.onAllNodes(isRoot()).onFirst()
        screen.performTouchInput { down(RIGHT) }
        repeat(8) { i ->
            screen.performTouchInput { moveTo(RIGHT + (LEFT - RIGHT) * ((i + 1) / 8f)) }
            rule.mainClock.advanceTimeByFrame()
        }
        pass(300)
        assertHidden("Szukaj") // Palec trzyma stronę w połowie drogi.
        screen.performTouchInput { up() }
        var last = Offset.Unspecified
        var still = 0
        var waited = 0
        while (waited < 3_000 && "Szukaj" !in shown()) {
            pass(100)
            waited += 100
            val now = nodesOnScreen().lastOrNull { "Apka 4" in texts(it) }?.boundsInRoot?.topLeft ?: Offset.Unspecified
            still = if (now != Offset.Unspecified && last != Offset.Unspecified && (now - last).getDistance() < 4f) still + 100 else 0
            last = now
        }
        assertShown("Szukaj")
        assertTrue("czekało $still ms na nieruchomej stronie", still <= 400)
    }

    /** Zgłoszone z telefonu: tuż po przejściu do biblioteki pierwsze stuknięcie ustawień tylko zatrzymywało stronę. */
    @Test fun libraryButtonWorksRightAfterThePageArrives() {
        val gear = "Ustawienia Nivert"
        val screen = rule.onAllNodes(isRoot()).onFirst()
        val lost = listOf(250, 400, 550, 700, 850, 1000).filter { wait ->
            home()
            swipe(RIGHT, LEFT)
            screen.performTouchInput { down(RIGHT) }
            repeat(8) { i ->
                screen.performTouchInput { moveTo(RIGHT + (LEFT - RIGHT) * ((i + 1) / 8f)) }
                rule.mainClock.advanceTimeByFrame()
            }
            screen.performTouchInput { up() }
            pass(100L * (wait / 100))
            rule.mainClock.advanceTimeBy(wait % 100L)
            tap(gear)
            val opened = "Wygląd" in shown()
            if (opened) back()
            !opened
        }
        assertEquals("zgubione stuknięcia (ms po puszczeniu palca)", emptyList<Int>(), lost)
        assertShown(gear)
    }

    /** W stosie z trzech kart zegar bywa złożony dwa razy naraz. Postać z tapety ma być przed nim zawsze i nigdy załamana w jego szkle. */
    @Test fun subjectStaysBeforeTheClockInAStack() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        val file = java.io.File(context.cacheDir, "tapeta.png")
        file.outputStream().use { Bitmap.createBitmap(393, 851, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GRAY) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val stack = listOf(WidgetType.CLOCK_WIDE, WidgetType.DAY_ARC_WIDE, WidgetType.WEATHER_WIDE)
        model.updateState(model.state.value.let { now ->
            now.copy(
                items = now.items.filter { it.page != 0 } + HomeItem(id = "stos", page = 0, col = 0, row = 0, widgetType = WidgetType.CLOCK_WIDE, widgetStack = stack),
                // Mądry stos rano sam pokazuje łuk dnia zamiast zegara.
                settings = now.settings.copy(themeStyle = ThemeStyle.CLASSIC, wallpaperDepth = WallpaperDepth.SIMPLE, smartStackEnabled = false)
            )
        })
        model.putWallpaperInGlass(Uri.fromFile(file), 786, 1702)
        repeat(100) { if (DepthWallpaper.status.value !is DepthWallpaper.Status.Ready) { Thread.sleep(20); pass(100) } }
        pass(3_000) // Zmiana kolorów tapety wczytuje zdjęcie jeszcze raz i zabrałaby podstawioną postać.
        val gray = (DepthWallpaper.status.value as DepthWallpaper.Status.Ready).photo.back
        // Czerwony pas pod cyframi: sam zegar jest czytelny, więc postać ma być przed nim.
        val red = Bitmap.createBitmap(786, 1702, Bitmap.Config.ARGB_8888).apply { android.graphics.Canvas(this).drawRect(300f, 290f, 700f, 1_000f, android.graphics.Paint().apply { color = android.graphics.Color.RED }) }
        val cover = FloatArray(DepthPhoto.COVER_W * DepthPhoto.COVER_H) { if (it / DepthPhoto.COVER_W in 17..56 && it % DepthPhoto.COVER_W in 17..40) 1f else 0f }
        val status = DepthWallpaper::class.java.getDeclaredField("_status").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (status.get(DepthWallpaper) as kotlinx.coroutines.flow.MutableStateFlow<DepthWallpaper.Status>).value = DepthWallpaper.Status.Ready(DepthPhoto(1, gray, red, gray, red, null, cover))
        pass(1_000)
        // Pierwsza klatka dopiero ustawia położenie cyfr, a na telefonie zaraz jest następna.
        fun isBefore(): Boolean = picture().let { picture() }.let { all -> all.getPixel(560, 400).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60 } }
        assertTrue("na starcie", isBefore())
        // W pozostałych stylach postać stoi przed szkłem i niebem karty, a napisy zostają na niej.
        for (face in ClockFace.entries - ClockFace.PLAIN) {
            model.updateSettings { it.copy(clockFace = face) }
            pass(1_000)
            val all = picture().let { picture() }
            val colors = (310 until 690 step 3).flatMap { x -> (300 until 440 step 3).map { y -> all.getPixel(x, y) } }
            val red = colors.count { android.graphics.Color.red(it) > 240 && android.graphics.Color.green(it) < 12 } / colors.size.toFloat()
            assertTrue("$face: postać przed kartą, $red", red > 0.45f)
            // Słowa i duże cyfry zależnie od godziny stoją przed postacią albo za nią, a lupa z osią zawsze przed nią.
            if (face == ClockFace.TAPE) assertTrue("$face: napisy na postaci", colors.any { android.graphics.Color.green(it) > 200 })
        }
        model.updateSettings { it.copy(clockFace = ClockFace.PLAIN) }
        pass(1_000)
        // Postać zasłoniłaby całą godzinę, więc cyfry są na niej. Ona sama dalej stoi przed kartą i wystającym brzegiem stosu.
        @Suppress("UNCHECKED_CAST")
        val shown = status.get(DepthWallpaper) as kotlinx.coroutines.flow.MutableStateFlow<DepthWallpaper.Status>
        val first = shown.value
        shown.value = DepthWallpaper.Status.Ready(DepthPhoto(2, gray, red, gray, red, null, FloatArray(cover.size) { 1f }))
        pass(1_000)
        picture().let { picture() }.let { all ->
            fun isRed(x: Int, y: Int) = all.getPixel(x, y).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60 }
            assertEquals("brzeg stosu nie przecina postaci", emptyList<Int>(), (430..540).filterNot { isRed(620, it) })
        }
        shown.value = first
        pass(1_000)
        // Przechył: strona obraca się w perspektywie, a postać na karcie ma dalej leżeć równo z tą na tapecie, bez kresek na krawędziach.
        model.updateSettings { it.copy(depth3DMode = Depth3DMode.STRONG) }
        val moved = listOf(1f, -1f).map { side ->
            lean(side)
            val all = picture().let { picture() }
            fun red(x: Int, y: Int) = all.getPixel(x, y).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60 && android.graphics.Color.blue(it) < 60 }
            val edges = (400..540).map { y -> (0 until all.width).first { red(it, y) } }
            assertTrue("krawędź postaci przy przechyle $side: ${edges.min()}..${edges.max()}", edges.max() - edges.min() <= 1)
            for (x in listOf(420, 560)) assertEquals("kreski na postaci przy przechyle $side", emptyList<Int>(), (400..540).filterNot { red(x, it) })
            edges.min()
        }
        assertTrue("przechył naprawdę działał: $moved", moved[0] - moved[1] > 8)
        model.updateSettings { it.copy(depth3DMode = Depth3DMode.OFF) }
        pass(1_000)
        // Zmiana strony: karta jedzie za postacią, a szkło nie wygina jej drugiej kopii. Lewy brzeg stoi prosto na karcie i pod nią.
        for (style in listOf(ThemeStyle.CLASSIC, ThemeStyle.GLASS)) {
            model.updateSettings { it.copy(themeStyle = style).withWallpaperInGlass(true) }
            pass(3_000)
            val screen = rule.onAllNodes(isRoot()).onFirst()
            screen.performTouchInput { down(Offset(650f, 1_250f)) }
            for (i in 1..8) { screen.performTouchInput { moveTo(Offset(650f - 25f * i, 1_250f)) }; rule.mainClock.advanceTimeByFrame() }
            pass(200)
            val all = picture().let { picture() }
            fun red(x: Int, y: Int) = all.getPixel(x, y).let { android.graphics.Color.red(it) > 2 * android.graphics.Color.green(it) + 40 }
            val edges = (350..540).map { y -> (0 until all.width).firstOrNull { red(it, y) } ?: -1 }
            assertTrue("$style: krawędź postaci w ruchu ${edges.min()}..${edges.max()}", edges.min() > 0 && edges.max() - edges.min() <= 2)
            screen.performTouchInput { moveTo(Offset(650f, 1_250f)); up() }
            pass(1_500)
            home()
        }
        model.updateSettings { it.copy(themeStyle = ThemeStyle.CLASSIC) }
        pass(1_000)
        val low = Offset(120f, 420f)
        val high = Offset(120f, 180f)
        // Każda litera to przesunięcie: g = w górę, d = w dół. Zegar jest pierwszą z trzech kart.
        var card = 0
        for (move in "gddggddddggg") {
            val (from, to) = if (move == 'g') low to high else high to low
            swipe(from, to)
            card = Math.floorMod(card + if (move == 'g') 1 else -1, 3)
            assertEquals("po przesunięciu $move na kartę $card", card == 0, isBefore())
        }
    }

    /** Ile razy na sekundę coś się zmienia, gdy nikt nie dotyka ekranu. Każda taka zmiana to rysowanie i bateria. */
    private fun changesPerSecond(): Float {
        pass(ScreenRest.REST_MS + 2_000L)
        var changes = 0
        val watch = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { changed, _ -> if (changed.isNotEmpty()) changes++ }
        repeat(600) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
        }
        watch.dispose()
        return changes / 9.6f
    }

    /** Wyspa z muzyką odświeżała się w kółko co klatkę przez cały utwór, bo sama zmieniała to, co czytała. */
    @Test fun restingHomeIsQuietAlsoWithMusic() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        model.updateState(model.state.value.let { now ->
            now.copy(items = now.items.filter { it.page != 0 } + HomeItem(id = "zegar", page = 0, col = 0, row = 0, widgetType = WidgetType.CLOCK_WIDE) + HomeItem(id = "kroki", page = 0, col = 0, row = 2, widgetType = WidgetType.STEPS_SMALL))
        })
        pass(1_000)
        val quiet = changesPerSecond()
        assertTrue("stojący pulpit: $quiet/s", quiet < 1f)
        fun <T> flow(hub: Any, name: String): kotlinx.coroutines.flow.MutableStateFlow<T> {
            @Suppress("UNCHECKED_CAST")
            return hub.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(hub) as kotlinx.coroutines.flow.MutableStateFlow<T>
        }
        val playback = flow<MediaPlaybackData>(MediaHub, "_playback")
        flow<Boolean>(NotificationHub, "_isConnected").value = true
        pass(1_000)
        playback.value = MediaPlaybackData(title = "Utwór", artist = "Zespół", packageName = "app.1", isPlaying = true, hasActiveSession = true, positionMs = 1_000, durationMs = 200_000, positionUpdateElapsedMs = android.os.SystemClock.elapsedRealtime())
        pass(1_500)
        assertShown("Utwór")
        val music = changesPerSecond()
        // Sam korektor to najwyżej 15 zmian na sekundę, a odświeżanie w kółko dawało 76.
        assertTrue("muzyka w wyspie: $music/s", music in 2f..20f)
        playback.value = MediaPlaybackData()
        flow<Boolean>(NotificationHub, "_isConnected").value = false
    }

    /** Na stronie Dzisiaj nie dało się dojść do wyglądu widżetu. */
    @Test fun todayWidgetHasItsLookInTheMenu() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        model.updateState(model.state.value.copy(todayWidgets = listOf(TodayWidgetEntry("z", WidgetType.PHOTO_WIDE), TodayWidgetEntry("k", WidgetType.CURRENCY_WIDE))))
        swipe(LEFT, RIGHT)
        pass(1_000)
        hold("Dotknij, aby wybrać zdjęcia")
        pass(1_000)
        tap("Edytuj widżet")
        pass(1_500)
        assertShown("Efekt zmiany zdjęcia", "Losowo")
        tap("Kartka")
        pass(500)
        assertEquals(PhotoChange.PAGE, model.state.value.settings.photoWidgetChange)
        back()
        pass(800)
        assertHidden("Losowo")
    }

    private val gyroscope = org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR)

    /** Telefon przechylony mocno w prawo i w dół (1) albo w lewo i w górę (-1). */
    private fun lean(side: Float) {
        val sensors = shadowOf(context.getSystemService(android.hardware.SensorManager::class.java))
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { down(Offset(400f, 1_250f)); up() } // Czujnik śpi, dopóki nikt nie dotyka ekranu.
        for (i in 0..12) {
            val half = side * 0.17f * i / 12f
            val turn = floatArrayOf(-kotlin.math.sin(half), kotlin.math.sin(half), 0f, kotlin.math.cos(half))
            sensors.sendSensorEventToListeners(org.robolectric.shadows.SensorEventBuilder.newBuilder().setSensor(gyroscope).setValues(turn).build())
            repeat(2) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                Snapshot.sendApplyNotifications()
                rule.mainClock.advanceTimeByFrame()
            }
        }
    }

    /** Pulpit narysowany tak jak na telefonie, z efektami. */
    private fun picture(): Bitmap {
        val view = launcher.get().window.decorView
        val reader = android.media.ImageReader.newInstance(view.width, view.height, android.graphics.PixelFormat.RGBA_8888, 1, android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_CPU_READ_OFTEN)
        val node = android.graphics.RenderNode("pulpit").apply { setPosition(0, 0, view.width, view.height) }
        view.draw(node.beginRecording())
        node.endRecording()
        android.graphics.HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node); createRenderRequest().syncAndDraw(); destroy() }
        val image = reader.acquireLatestImage()
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
            it.copyPixelsFromBuffer(image.planes[0].buffer)
            image.close()
            reader.close()
        }
    }

    /** Jedno zdjęcie trafia na pulpit i ekran blokady, a przy osobnej blokadzie tylko na pulpit. */
    @Test fun oneWallpaperPageForBothScreens() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        val manager = android.app.WallpaperManager.getInstance(context)
        val home = android.app.WallpaperManager.FLAG_SYSTEM
        val locked = android.app.WallpaperManager.FLAG_LOCK
        fun ready() {
            repeat(50) { if (model.isSettingWallpaper.value) { Thread.sleep(20); pass(100) } }
            repeat(10) { Thread.sleep(20); pass(200) }
        }
        fun choose(color: Int) {
            val photo = java.io.File(context.cacheDir, "tapeta$color.png")
            photo.outputStream().use { Bitmap.createBitmap(300, 500, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
            model.putWallpaperInGlass(Uri.fromFile(photo), 200, 400, inGlass = false)
            ready()
        }
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        tap("Tapeta")
        ready()
        assertShown("Pulpit", "Ekran blokady", "Zdjęcie tapety", "To samo na ekranie blokady", "RUCH TAPETY")
        assertEquals("zdjęcie wybiera się w jednym miejscu", 1, shown().count { it == "Zdjęcie tapety" })
        assertFalse("Inna tapeta" in shown())
        choose(android.graphics.Color.RED)
        assertShown("Zmień")
        assertTrue("blokada pokazuje tapetę pulpitu", manager.getWallpaperId(locked) < 0)
        assertFalse("szkło zostaje, jak było", model.state.value.settings.wallpaperLensEnabled)

        // Ktoś ustawił własną tapetę blokady poza Nivert: nowe zdjęcie jej nie rusza.
        manager.setBitmap(Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888), null, true, locked)
        val own = manager.getWallpaperId(locked)
        launcher.pause().resume()
        ready()
        assertShown("Inna tapeta")
        choose(android.graphics.Color.BLUE)
        assertEquals(own, manager.getWallpaperId(locked))

        // Przełącznik przenosi na blokadę zdjęcie, które już jest na pulpicie, i nie rusza samego pulpitu.
        val onHome = manager.getWallpaperId(home)
        tap("To samo na ekranie blokady")
        ready()
        assertTrue(manager.getWallpaperId(locked) > own)
        assertEquals(onHome, manager.getWallpaperId(home))
        assertFalse("Inna tapeta" in shown())
        // Wyłączony zostawia blokadę taką, jaka jest.
        val left = manager.getWallpaperId(locked)
        tap("To samo na ekranie blokady")
        ready()
        assertShown("Inna tapeta")
        choose(android.graphics.Color.GREEN)
        assertEquals(left, manager.getWallpaperId(locked))
    }

    /** Świeża instalacja dostaje przewodnik, przechodzi go do końca i więcej go nie widzi. */
    @Test fun newUserWalksThroughTheGuide() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        pass(3_000)
        assertHidden("Zaczynamy") // Zapisany pulpit to nie nowa osoba.
        Guide.load(context, isNew = true)
        pass(2_000)
        assertShown("Cześć! To Twój nowy ekran główny", "Zaczynamy", "Pomiń przewodnik")
        tap("Zaczynamy")
        // W teście Nivert jest jedynym ekranem głównym, więc nie ma już czego ustawiać.
        assertShown("Ustaw Nivert jako ekran główny", "Krok 1 z 5", "Teraz: Nivert", "Włączone")
        tap("Dalej")
        assertShown("Jak ma wyglądać?", "Krok 2 z 5", "Płynne szkło", "Paleta", "Klasyczny")
        tap("Dalej")
        assertShown("Twoje zdjęcie w szkle", "Wybierz zdjęcie", "Nie teraz")
        // Wybrane zdjęcie staje się tapetą i włącza szkło.
        val photo = java.io.File(context.cacheDir, "zdjecie.png")
        photo.outputStream().use { Bitmap.createBitmap(300, 500, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        model.putWallpaperInGlass(Uri.fromFile(photo), 200, 400)
        repeat(50) { if (model.isSettingWallpaper.value) { Thread.sleep(20); pass(100) } }
        pass(1_000)
        assertTrue("szkło włączone", model.state.value.settings.wallpaperLensEnabled)
        assertShown("Zdjęcie jest już w szkle", "Zmień zdjęcie")
        tap("Dalej")
        assertShown("Pogoda na pulpicie", "Wykryj", "Albo wpisz miasto")
        tap("Dalej")
        assertShown("Zgody, tylko jeśli chcesz", "Kontakty", "Zezwól", "Włączone") // Kontakty dostał przed testem.
        tap("Dalej")
        assertShown("Gotowe. Miłego używania", "Klawiatura Nivertype", "Pokaż mi, jak to działa", "Przejdź do pulpitu")
        tap("Przejdź do pulpitu")
        assertHidden("Gotowe. Miłego używania")
        assertShown("Apka 0")
        Guide.load(context, isNew = false)
        assertNull("wrócił po zamknięciu", Guide.step.value)
    }

    /** Home nie gubi przewodnika, Wstecz cofa o krok, a restart wraca w to samo miejsce. */
    @Test fun guideStaysUntilItIsFinished() {
        Guide.load(context, isNew = true)
        pass(2_000)
        back()
        assertShown("Zaczynamy") // Na powitaniu gest Wstecz nic nie zamyka.
        tap("Zaczynamy")
        tap("Dalej")
        home()
        assertShown("Jak ma wyglądać?")
        back()
        assertShown("Ustaw Nivert jako ekran główny")
        Guide.load(context, isNew = false)
        assertEquals(GuideStep.HOME, Guide.step.value)
        tap("Pomiń")
        assertShown("Gotowe. Miłego używania")
        tap("Przejdź do pulpitu")
        assertNull(Guide.step.value)
    }

    /** Dopóki domyślny jest inny ekran główny, przewodnik prowadzi do ustawień telefonu i pozwala to odłożyć. */
    @Test fun guideOffersToBecomeTheHomeScreen() {
        val other = ComponentName("stary.pulpit", "stary.pulpit.Main")
        shadowOf(context.packageManager).run {
            addOrUpdateActivity(ActivityInfo().apply {
                packageName = other.packageName
                name = other.className
                exported = true
                applicationInfo = ApplicationInfo().apply { packageName = other.packageName; nonLocalizedLabel = "Stary pulpit" }
            })
            addIntentFilterForActivity(other, IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
                priority = 100
            })
        }
        Guide.go(context, GuideStep.HOME)
        pass(2_000)
        assertShown("Teraz: Stary pulpit", "Ustaw Nivert", "Nie teraz")
        while (shadowOf(context).nextStartedActivity != null) Unit
        tap("Ustaw Nivert")
        assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(context).nextStartedActivity?.action)
        tap("Nie teraz")
        assertShown("Jak ma wyglądać?")
    }

    @Test fun guideOpensAgainFromSettings() {
        pass(3_000)
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("przewodnik")
        pass(1_000)
        tap("Przewodnik")
        pass(1_500)
        assertShown("Cześć! To Twój nowy ekran główny")
        tap("Pomiń przewodnik")
        tap("Przejdź do pulpitu")
        assertHidden("Przejdź do pulpitu")
    }

    /** Cała nauka na prawdziwym pulpicie: krok mija dopiero po wykonaniu, a karta nie przeszkadza w ćwiczeniu. */
    @Test fun tourTeachesByDoing() {
        Guide.go(context, GuideStep.DONE)
        pass(2_000)
        tap("Pokaż mi, jak to działa")
        assertShown("Ćwiczenie 1 z 9", "Usuń zbędną ikonę")
        pass(5_000)
        assertShown("Ćwiczenie 1 z 9") // Samo nic nie przeskakuje.
        // Menu otwiera dopiero puszczenie. Kto trzyma palec dalej, ma się o tym dowiedzieć.
        val icon = place("Apka 1")
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { down(icon) }
        pass(3_000)
        assertShown("Teraz puść palec, a otworzy się menu.")
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { up() }
        pass(1_000)
        assertHidden("Teraz puść palec, a otworzy się menu.")
        assertTrue(shown().any { it.startsWith("Stuknij „Usuń z ekranu głównego”") })
        tap("Usuń z ekranu głównego")
        pass(1_500)
        assertHidden("Apka 1")
        assertShown("Znajdź wszystkie aplikacje")
        repeat(2) { swipe(RIGHT, LEFT) }
        pass(1_500)
        assertShown("Dodaj ikonę na pulpit")

        // Ktoś zabłądził: podpowiedź mówi, jak wrócić do Biblioteki.
        swipe(LEFT, RIGHT)
        assertTrue(shown().any { it.startsWith("Przesuwaj palcem w lewo") })
        swipe(RIGHT, LEFT)
        hold("Apka 1")
        assertTrue(shown().any { it.startsWith("Stuknij „Dodaj do ekranu głównego”") })
        tap("Dodaj do ekranu głównego")
        pass(2_000)
        assertShown("Wróć na pulpit")
        swipe(LEFT, RIGHT)
        pass(1_500)
        assertShown("Ćwiczenie 5 z 9")
        home()
        assertShown("Zmień układ pulpitu")
        editMode()
        pass(1_500)
        assertShown("Dodaj widżet")
        Tour.load(context)
        assertEquals("po restarcie dalej w tym samym miejscu", TourStep.WIDGET, Tour.step.value)
        tap("Edytuj")
        tap("Dodaj widżet")
        assertTrue(shown().any { it.startsWith("Przesuwaj listę palcem") })
        tap("Zegar analogowy")
        pass(1_500)
        assertShown("Przesuń ikonę lub widżet")
        val from = place("Apka 0") - Offset(0f, 60f)
        val screen = rule.onAllNodes(isRoot()).onFirst()
        screen.performTouchInput { down(from) }
        pass(900)
        for (i in 1..20) {
            screen.performTouchInput { moveTo(from - Offset(0f, 13f * i)) }
            pass(32)
        }
        pass(500)
        screen.performTouchInput { up() }
        pass(2_000)
        assertShown("Zapisz zmiany")
        tap("Gotowe")
        pass(1_500)
        assertShown("Znajdź aplikację")
        tap("Szukaj")
        pass(1_500)
        home()
        assertShown("To już wszystko")
        tap("Zamknij")
        assertHidden("To już wszystko")
        assertNull(Tour.step.value)
    }

    @Test fun tourCanBeEndedAndOpenedFromSettings() {
        pass(3_000)
        repeat(2) { swipe(RIGHT, LEFT) }
        tap("Ustawienia Nivert")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("nauka")
        pass(1_000)
        tap("Nauka pulpitu")
        pass(1_500)
        assertShown("Ćwiczenie 1 z 9", "Apka 0")
        tap("Zakończ naukę")
        assertHidden("Ćwiczenie 1 z 9")
        assertNull(Tour.step.value)
    }

    @Test fun homeMenusOpenTheirWindows() {
        hold("Szukaj")
        assertShown("Strona 1 z 2")
        tap("Przegląd stron")
        assertHidden("Strona 1 z 2")
        assertShown("Strony ekranu głównego", "Nowa strona")
        home()

        hold("Teczka")
        assertShown("Folder • 2 aplikacje", "Rozwiąż folder")
        tap("Edytuj folder")
        assertShown("Tryb Cover Folder")
        home()

        hold("Checklista")
        assertShown("Zmień rozmiar (2×2)", "Usuń widżet")
        tap("Edytuj widżet")
        assertShown("Tryb bezramkowy")
        home()

        hold("Apka 5")
        assertShown("Zamień w folder w Docku")
        tap("Wyjmij z Docka na pulpit")
        assertTrue("ikona wyszła z docka", place("Apka 5").y < place("Apka 6").y - 100f)
    }

    /** Profil „Praca” pokazuje tylko pierwszą stronę, a przegląd wszystkie, więc numery muszą dotyczyć układu. */
    @Test fun focusProfileDoesNotMixUpPages() {
        swipe(LEFT, RIGHT)
        tap("Praca")
        home()
        hold("Szukaj")
        assertShown("Strona 1 z 1")
        tap("Przegląd stron")
        tap("Usuń stronę 2")
        tap("Gotowe")
        assertShown("Apka 0", "Teczka")

        hold("Szukaj")
        tap("Przegląd stron")
        tap("Nowa strona") // Też schowana przez profil, więc zostajemy na pulpicie, a nie w Bibliotece.
        assertShown("Apka 0")
        assertHidden("Biblioteka aplikacji")
    }

    /** Po ostatniej rzeczy nie zostaje pusta strona, a świeżo dodana czeka, aż ktoś z niej wyjdzie. */
    @Test fun emptyPageLeavesOnItsOwn() {
        fun newPage() {
            hold("Szukaj")
            tap("Przegląd stron")
            tap("Nowa strona")
            pass(3_000)
        }
        newPage()
        newPage() // Poprzednia nowa dalej jest pusta, więc znika, a my zostajemy na tej samej stronie.
        hold("Szukaj")
        assertShown("Strona 3 z 3")
        back()
        swipe(LEFT, RIGHT)
        pass(1_000)
        assertShown("Apka 4")
        hold("Szukaj")
        assertShown("Strona 2 z 2") // Nic na nią nie trafiło, więc po wyjściu zniknęła.
        back()

        editMode()
        tap("Apka 4")
        tap("Strona 3 →")
        assertShown("Apka 4")
        assertHidden("Apka 7")
        tap("Gotowe")
        hold("Szukaj")
        assertShown("Strona 3 z 3")
        back()
        hold("Apka 4")
        tap("Usuń z ekranu głównego")
        pass(2_000)
        assertShown("Apka 7")
        hold("Szukaj")
        assertShown("Strona 2 z 2")
    }

    /** Jeden palec trzyma ikonę, a drugi dokłada kolejne. Puszczone stają obok siebie. */
    @Test fun secondFingerGathersIcons() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        fun cell(id: String) = model.state.value.items.first { it.id == id }.let { Triple(it.page, it.col, it.row) }
        model.updateState(model.state.value.let { it.copy(items = it.items + HomeItem(id = "i7", page = 0, col = 3, row = 2, packageName = "app.7")) })
        pass(500)
        editMode()
        val screen = rule.onAllNodes(isRoot()).onFirst()
        val lead = place("Apka 0") - Offset(0f, 60f)
        val other = place("Apka 1") - Offset(0f, 60f)
        screen.performTouchInput { down(0, lead) }
        for (i in 1..10) { screen.performTouchInput { updatePointerTo(0, lead + Offset(0f, 5f * i)); move() }; pass(100) }
        screen.performTouchInput { down(1, other) }
        pass(100)
        screen.performTouchInput { up(1) }
        pass(600)
        assertShown("2")
        for (i in 1..10) { screen.performTouchInput { updatePointerTo(0, lead + Offset(18f * i, 50f + 10f * i)); move() }; pass(100) }
        screen.performTouchInput { up(0) }
        pass(1_500)
        // Stosik nie rozpada się sam: zostaje w edycji i czeka na wybór.
        assertEquals(Triple(0, 1, 5), cell("i0"))
        assertEquals("i1 dalej leży pod spodem", Triple(0, 1, 4), cell("i1"))
        assertEquals("drugi palec nic nie otworzył", null, launched())
        assertShown("Gotowe", "Wybrane ikony: 2", "Zrób folder", "Obok siebie", "Usuń")
        // Kolejną ikonę dokłada zwykłe stuknięcie.
        tap("Apka 7")
        assertShown("Wybrane ikony: 3")
        tap("Zrób folder")
        assertHidden("Zrób folder")
        assertEquals(listOf("app.0", "app.1", "app.7"), model.state.value.items.first { it.id == "i0" }.folderPackages)
        assertEquals(Triple(0, 1, 5), cell("i0"))
    }

    /** Stosik odłożony na inną ikonę nie robi się folderem, a wyjście z edycji bez wyboru stawia ikony obok siebie. */
    @Test fun gatheredIconsDoNotBecomeAFolderByAccident() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        fun app(i: Int, col: Int) = HomeItem(id = "i$i", page = 0, col = col, row = 4, packageName = "app.$i")
        model.updateState(model.state.value.copy(items = listOf(app(0, 0), app(1, 1), app(2, 3))))
        pass(1_000)
        editMode()
        val screen = rule.onAllNodes(isRoot()).onFirst()
        val lead = place("Apka 0") - Offset(0f, 60f)
        val target = place("Apka 2") - Offset(0f, 60f)
        screen.performTouchInput { down(0, lead) }
        for (i in 1..5) { screen.performTouchInput { updatePointerTo(0, lead + Offset(0f, 8f * i)); move() }; pass(100) }
        val other = place("Apka 1") - Offset(0f, 60f)
        screen.performTouchInput { down(1, other) }
        pass(100)
        screen.performTouchInput { up(1) }
        pass(400)
        for (i in 1..12) { screen.performTouchInput { updatePointerTo(0, lead + (target - lead) * (i / 12f)); move() }; pass(100) }
        screen.performTouchInput { up(0) }
        pass(1_500)
        assertShown("Wybrane ikony: 2")
        tap("Gotowe")
        assertHidden("Zrób folder")
        assertTrue("żadnego folderu: ${model.state.value.items}", model.state.value.items.none { it.isFolder })
        // W tle mogły dojść pozostałe aplikacje, więc liczy się tylko to, że każda ikona ma swoje pole.
        model.state.value.items.let { all -> assertEquals(all.size, all.map { Triple(it.page, it.col, it.row) }.toSet().size) }
        assertTrue(model.state.value.items.map { it.id }.containsAll(listOf("i0", "i1", "i2")))
    }

    /** Motyw i ikony zmieniają się z pulpitu, bez wchodzenia w Ustawienia. */
    @Test fun lookChangesFromTheHomeScreen() {
        val model = ViewModelProvider(launcher.get())[LauncherViewModel::class.java]
        editMode()
        tap("Edytuj")
        tap("Wygląd")
        assertShown("Motyw", "Ikony", "Więcej ustawień wyglądu")
        tap("Klasyczny")
        assertEquals(ThemeStyle.CLASSIC, model.state.value.settings.themeStyle)
        assertTrue(model.state.value.settings.hasThemedIcons)
        tap("Ciemny")
        assertEquals(IconStyle.DARK, model.state.value.settings.iconStyle)
        assertFalse(model.state.value.settings.hasThemedIcons)
        tap("Płynne szkło")
        tap("Barwiony")
        assertShown("Kolor z tapety")
        back()
        assertHidden("Kolor z tapety")
        assertShown("Gotowe")
        back()
        assertHidden("Gotowe")
        hold("Szukaj")
        tap("Wygląd")
        assertShown("Więcej ustawień wyglądu")
        home()
        assertHidden("Więcej ustawień wyglądu")
    }

    @Test fun editModeWindows() {
        editMode()
        tap("Apka 1")
        assertShown("Utwórz nowy folder", "Dodaj do: Teczka")
        tap("Strona 2 →")
        assertHidden("Apka 0")
        assertShown("Apka 1", "Apka 4")
        home()
        assertHidden("Apka 1")

        editMode()
        tap("Edytuj")
        assertShown("Dodaj widżet", "Wygląd", "Przegląd stron")
        tap("Dodaj widżet")
        pass(500)
        tap("Zegar analogowy")
        assertHidden("Dodaj widżet")
        assertEquals("rozmiary widżetów", 2, nodesOnScreen().count { "2×2" in texts(it) })
        tap("Gotowe")
        assertHidden("Gotowe")
    }

    private fun install(pkg: String, label: String) {
        val activity = ComponentName(pkg, "$pkg.Main")
        shadowOf(context.packageManager).run {
            addOrUpdateActivity(ActivityInfo().apply {
                packageName = pkg
                name = activity.className
                nonLocalizedLabel = label
                exported = true
                applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
            })
            addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
    }

    /** Czas launchera i jego praca w tle posuwają się razem, bez czekania na zegar komputera. */
    private fun pass(ms: Long) = repeat((ms / 100).toInt()) {
        Thread.sleep(3)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        Snapshot.sendApplyNotifications() // W aplikacji robi to wątek główny, ale tylko w pierwszym teście.
        rule.mainClock.advanceTimeBy(100)
    }

    private fun texts(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun nodesOnScreen(): List<SemanticsNode> =
        rule.onAllNodes(SemanticsMatcher("ma napis") { texts(it).isNotEmpty() }, useUnmergedTree = true)
            .fetchSemanticsNodes(false)
            .filter { it.layoutInfo.isPlaced && it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f && it.boundsInRoot.center.x in 0f..WIDTH }

    private fun shown(): Set<String> = nodesOnScreen().flatMap(::texts).toSet()
    private fun assertShown(vararg expected: String) = shown().let { all ->
        expected.forEach { assertTrue("Brakuje „$it”, na ekranie: $all", it in all) }
    }
    private fun assertHidden(text: String) = assertFalse("Dalej widać „$text”", text in shown())

    /** Ostatni pasujący napis leży na wierzchu. */
    private fun place(text: String): Offset = nodesOnScreen().lastOrNull { text in texts(it) }?.boundsInRoot?.center
        ?: throw AssertionError("Nie ma „$text”, na ekranie: ${shown()}")

    private fun tap(text: String) = place(text).let { swipe(it, it, 3) }
    private fun hold(text: String) {
        val at = place(text)
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { longClick(at, 900) }
        pass(1_000)
    }
    /** Palec klatka po klatce, jak na ekranie. */
    private fun swipe(from: Offset, to: Offset, frames: Int = 8) {
        val screen = rule.onAllNodes(isRoot()).onFirst()
        screen.performTouchInput { down(from) }
        for (i in 1..frames) {
            screen.performTouchInput { moveTo(from + (to - from) * (i / frames.toFloat())) }
            rule.mainClock.advanceTimeByFrame()
        }
        screen.performTouchInput { up() }
        pass(1_500)
    }
    /** Przytrzymanie pustego miejsca. */
    private fun editMode() {
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { longClick(EMPTY, 900) }
        pass(1_000)
        assertShown("Gotowe")
    }
    private fun back() {
        launcher.get().onBackPressedDispatcher.onBackPressed()
        pass(1_000)
    }
    private fun home() {
        launcher.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        pass(1_500)
    }
    private fun count(what: SemanticsMatcher) = rule.onAllNodes(what, useUnmergedTree = true).fetchSemanticsNodes(false).size
    private fun keyboardVisible() = shadowOf(launcher.get().getSystemService(InputMethodManager::class.java)).isSoftInputVisible
    private fun launched(): String? = shadowOf(context).nextStartedActivity?.let { it.component?.packageName ?: it.`package` }

    private class OneContact(val name: String) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
            MatrixCursor(columns).apply { addRow(arrayOf("1", name, "600100200")) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    private companion object {
        var layouts = 10_000

        const val WIDTH = 786f
        val EMPTY = Offset(600f, 800f)
        val LEFT = Offset(100f, 1_260f)
        val RIGHT = Offset(700f, 1_260f)
    }
}
