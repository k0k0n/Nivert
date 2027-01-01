package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LauncherStateCodecTest {

    private fun sampleRichState(): LauncherState = LauncherState(
        items = listOf(
            HomeItem(
                id = "w_stack",
                page = 0,
                col = 0,
                row = 0,
                widgetType = WidgetType.WEATHER_SMALL,
                widgetStack = listOf(WidgetType.WEATHER_SMALL, WidgetType.CALENDAR_SMALL),
                isFrameless = true
            ),
            HomeItem(
                id = "folder_1",
                page = 0,
                col = 2,
                row = 0,
                label = "Media",
                folderPackages = listOf("com.spotify.music", "com.google.android.youtube"),
                isCoverFolder = true
            ),
            HomeItem(
                id = "native_1",
                page = 1,
                col = 0,
                row = 0,
                label = "Spotify",
                appWidgetId = 42,
                customColSpan = 4,
                customRowSpan = 2
            ),
            HomeItem(
                id = "app_1",
                page = 0,
                col = 3,
                row = 0,
                packageName = "com.android.chrome",
                label = "Chrome"
            )
        ),
        dockPackages = listOf("com.android.chrome", "dockfolder:df1"),
        pageCount = 3,
        settings = LauncherSettings(
            glassDarkness = 0.30f,
            glassFrost = 0.25f,
            gridCols = 5,
            showLabels = false,
            iconStyle = IconStyle.GLASS,
            tintHue = 185f,
            tintStrength = 0.85f,
            tintFollowWallpaper = true,
            iconShape = IconShapeOption.ROUNDED,
            iconScale = 1.08f,
            iconPackPackage = "com.example.pack",
            depth3DMode = Depth3DMode.SUBTLE,
            prismGlassEnabled = false,
            adaptiveWallpaperTint = false,
            searchAutoLaunch = false,
            newAppsToLibraryOnly = true,
            swipeUpAction = GestureAction.APP_LIBRARY,
            swipeDownAction = GestureAction.SEARCH,
            smartStackEnabled = false,
            photoWidgetFiles = listOf("photo_1.jpg"),
            photoWidgetAutoRotate = false,
            weatherCity = "Gdańsk",
            weatherLat = 54.3520,
            weatherLon = 18.6466,
            hideNavigationBar = true,
            autoGpsWeather = false,
            smartSuggestionsEnabled = false,
            liquidIslandEnabled = false,
            liquidIslandMessages = false,
            marqueeTextEnabled = false,
            lightOnBatterySaver = true,
            wallpaperLensEnabled = true,
            themeStyle = ThemeStyle.PALETTE,
            themeIconsEnabled = false,
            paletteFromWallpaper = false,
            paletteCardRadius = 22f,
            classicBlurEnabled = false,
            cardOpacity = 0.8f,
            themeMode = ThemeMode.DARK
        ),
        usageCounts = mapOf("com.android.chrome" to 17),
        checklist = listOf(ChecklistItem(id = "c1", text = "Kupić kawę", isDone = true)),
        hiddenFromHomePackages = setOf("com.hidden.app"),
        todayWidgets = listOf(
            TodayWidgetEntry(id = "t1", builtInType = WidgetType.WEATHER_WIDE, colSpan = 4, rowSpan = 2),
            TodayWidgetEntry(id = "t2", appWidgetId = 99, appWidgetLabel = "Zewnętrzny", colSpan = 4, rowSpan = 2)
        ),
        lockedPackages = setOf("com.bank.app"),
        hiddenLockedPackages = setOf("com.secret.app"),
        appCustomizations = mapOf(
            "com.android.chrome" to AppCustomization(
                customLabel = "Sieć",
                iconPackPackage = "com.example.pack",
                iconDrawableName = "ic_chrome",
                customIconFileName = "custom_1.png",
                swipeUpPackage = "com.whatsapp"
            )
        ),
        customPresets = listOf(
            AppearancePreset(
                id = "p_custom",
                name = "Mój Styl",
                iconStyle = IconStyle.DARK,
                tintHue = 120f,
                tintStrength = 0.7f,
                tintFollowWallpaper = false,
                iconShape = IconShapeOption.SQUIRCLE,
                depth3DMode = Depth3DMode.STRONG,
                glassDarkness = 0.35f,
                glassFrost = 0.18f,
                prismGlassEnabled = true,
                adaptiveWallpaperTint = true,
                iconScale = 0.95f,
                iconPackPackage = "com.example.pack",
                isBuiltIn = false
            )
        ),
        dockFolders = mapOf(
            "df1" to DockFolder(
                id = "df1",
                label = "Komunikatory",
                packages = listOf("com.whatsapp", "org.telegram.messenger"),
                isCoverFolder = true
            )
        ),
        focusProfiles = listOf(
            FocusProfile(
                id = "profile_work",
                name = "Praca",
                visiblePages = listOf(0, 2),
                presetId = "p_custom",
                scheduleEnabled = true,
                startHour = 9,
                endHour = 17
            )
        ),
        activeProfileId = "profile_work",
        autoProfileScheduleEnabled = true,
        habits = listOf(HabitItem(id = "h1", title = "Woda", streak = 5, lastCompletedDate = "2026-12-20")),
        countdowns = listOf(CountdownItem(id = "cd1", title = "Urlop", targetDateIso = "2027-07-01")),
        quickContacts = listOf(QuickContactEntry(id = "qc1", name = "Ania", phone = "+48500600700")),
        stepGoal = 12000,
        screenLimitMin = 150,
        libraryCategoryOverrides = mapOf("com.spotify.music" to "Rozrywka"),
        libraryCategoryOrder = listOf("cat_Rozrywka", "cat_suggestions"),
        hiddenLibraryCategories = setOf("cat_recent"),
        libraryAppOrder = mapOf("cat_Rozrywka" to listOf("com.spotify.music", "com.example.games")),
        hiddenAppPackages = setOf("com.example.games")
    )

    @Test
    fun fullStateRoundTripPreservesEveryField() {
        val original = sampleRichState()
        val encoded = LauncherStateCodec.encode(original, includeNativeWidgetIds = true, includeCustomFiles = true)
        assertTrue(encoded.contains("\"schemaVersion\":${LauncherStateCodec.CURRENT_SCHEMA_VERSION}"))
        val decoded = LauncherStateCodec.decodeOrNull(encoded)
        val fahrenheit = original.copy(settings = original.settings.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT))
        assertEquals(TemperatureUnit.FAHRENHEIT, LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(fahrenheit, includeNativeWidgetIds = true, includeCustomFiles = true))?.settings?.temperatureUnit)
        val dryToday = original.copy(settings = original.settings.copy(weatherOnToday = false))
        assertFalse(LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(dryToday, includeNativeWidgetIds = true, includeCustomFiles = true))!!.settings.weatherOnToday)
        val water = original.copy(settings = original.settings.copy(homeMotion = HomeMotion.ACCORDION))
        assertEquals(HomeMotion.ACCORDION, LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(water, includeNativeWidgetIds = true, includeCustomFiles = true))?.settings?.homeMotion)
        val pages = original.copy(settings = original.settings.copy(photoWidgetChange = PhotoChange.PAGE))
        assertEquals(PhotoChange.PAGE, LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(pages, includeNativeWidgetIds = true, includeCustomFiles = true))?.settings?.photoWidgetChange)
        val old = LauncherStateCodec.encode(water, includeNativeWidgetIds = true, includeCustomFiles = true).replace("ACCORDION", "DROP")
        assertEquals("dawna Kropla", HomeMotion.ACCORDION, LauncherStateCodec.decodeOrNull(old)?.settings?.homeMotion)
        assertEquals(original, decoded)
    }

    /** Kopia zrobiona w 6.19 pod dawną nazwą pakietu, z dawnymi nazwami motywów i pól. */
    @Test
    fun backupFromBeforeRenameRestoresEverything() {
        val old = javaClass.getResource("/kopia-6.19.json")!!.readText()
        val restored = LauncherStateCodec.decodeOrNull(old)!!
        val s = restored.settings
        assertEquals(ThemeStyle.CLASSIC, s.themeStyle)
        assertEquals(GestureAction.SEARCH, s.swipeDownAction)
        assertEquals(listOf(false, false, false, false), listOf(s.classicBlurEnabled, s.searchAutoLaunch, s.paletteFromWallpaper, s.themeIconsEnabled))
        assertEquals(22f, s.paletteCardRadius, 0f)
        assertFalse("stara kopia nie zna tego przełącznika", s.lightOnBatterySaver)
        // Reszta jest taka sama jak w nowym zapisie tego samego stanu.
        val now = sampleRichState().let {
            it.copy(settings = it.settings.copy(themeStyle = ThemeStyle.CLASSIC, swipeUpAction = GestureAction.NONE, lightOnBatterySaver = false), screenLimitMin = 0)
        }
        val again = LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(now, includeNativeWidgetIds = false, includeCustomFiles = false))
        assertEquals(again, restored)
    }

    @Test
    fun deadlinesSurviveAndBrokenOnesOnlyLoseTheDate() {
        val list = listOf(
            ChecklistItem("a", "Książki", due = TaskDue(LocalDate.of(2026, 12, 29), 18 * 60)),
            ChecklistItem("b", "Paczka", due = TaskDue(LocalDate.of(2026, 12, 30)))
        )
        val saved = LauncherStateCodec.encode(LauncherState(emptyList(), emptyList(), 1, checklist = list), includeNativeWidgetIds = true, includeCustomFiles = true)
        assertEquals(list, LauncherStateCodec.decodeOrNull(saved)!!.checklist)
        val broken = saved.replace("2026-12-29", "kiedyś").replace("\"dueMinute\":1080", "\"dueMinute\":9000")
        assertEquals(list.map { if (it.id == "a") it.copy(due = null) else it }, LauncherStateCodec.decodeOrNull(broken)!!.checklist)
    }

    @Test
    fun oldMilkSliderMovesOnceToClearGlass() {
        fun saved(lens: Boolean) = LauncherStateCodec.encode(
            LauncherState(emptyList(), emptyList(), 1, settings = LauncherSettings(wallpaperLensEnabled = lens).withGlassClarity(1f)),
            includeNativeWidgetIds = true,
            includeCustomFiles = true
        )
        fun clarity(json: String) = LauncherStateCodec.decodeOrNull(json)!!.settings.glassClarity
        fun old(json: String) = json.replace("\"clearGlass\":true", "\"clearGlass\":false").also { assertTrue(it != json) }
        assertEquals("stary zapis ze zdjęciem", 0f, clarity(old(saved(lens = true))), 0.001f)
        assertEquals("nowy wybór zostaje", 1f, clarity(saved(lens = true)), 0.001f)
        assertEquals("bez zdjęcia nic się nie zmienia", 1f, clarity(old(saved(lens = false))), 0.001f)
    }

    @Test
    fun backupExportStripsNativeWidgetsAndOptionalCustomFiles() {
        val original = sampleRichState()
        val backup = LauncherStateCodec.encode(
            state = original,
            includeNativeWidgetIds = false,
            includeCustomFiles = false,
            backupFormat = "Nivert-v3.9.11",
            exportedAt = 1_700_000_000_000L,
            pretty = true
        )
        assertTrue(LauncherStateCodec.looksLikeValidBackup(backup))
        assertTrue(backup.contains("Nivert-v3.9.11"))
        val decoded = LauncherStateCodec.decodeOrNull(backup)
        assertNotNull(decoded)
        assertTrue(decoded!!.items.none { it.isNativeWidget })
        assertTrue(decoded.todayWidgets.none { it.isNativeAppWidget })
        assertTrue(decoded.settings.photoWidgetFiles.isEmpty())
        assertNull(decoded.appCustomizations["com.android.chrome"]?.customIconFileName)
        assertEquals("Sieć", decoded.appCustomizations["com.android.chrome"]?.customLabel)
    }

    @Test
    fun backupExportWithCustomFilesKeepsPhotoAndIconFiles() {
        val original = sampleRichState()
        val backup = LauncherStateCodec.encode(
            state = original,
            includeNativeWidgetIds = false,
            includeCustomFiles = true,
            pretty = true
        )
        val decoded = LauncherStateCodec.decodeOrNull(backup)
        assertNotNull(decoded)
        assertEquals(listOf("photo_1.jpg"), decoded!!.settings.photoWidgetFiles)
        assertEquals("custom_1.png", decoded.appCustomizations["com.android.chrome"]?.customIconFileName)
    }

    @Test
    fun ownWidgetsRoundTrip() {
        val own = OwnWidget(listOf(WidgetBlock(BlockKind.TIME), WidgetBlock(BlockKind.STEPS, BlockSize.WIDE), WidgetBlock(BlockKind.TEXT, text = "Hej")), LightOf.STEPS)
        val saved = LauncherState(
            items = listOf(
                HomeItem("a", 0, 0, 0, widgetType = WidgetType.OWN, customColSpan = 4, customRowSpan = 1, own = own),
                HomeItem("b", 0, 0, 2, widgetType = WidgetType.CLOCK_WIDE, widgetStack = listOf(WidgetType.CLOCK_WIDE, WidgetType.OWN), own = own)
            ),
            dockPackages = emptyList(),
            pageCount = 1,
            todayWidgets = listOf(TodayWidgetEntry("t", WidgetType.OWN, colSpan = 4, rowSpan = 1, own = own.copy(light = null)))
        )
        val read = LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(saved))!!
        assertEquals(saved.items, read.items)
        assertEquals(saved.todayWidgets, read.todayWidgets)
    }

    /** Kopia z nowszej wersji może mieć klocki, których ta jeszcze nie zna. */
    @Test
    fun unknownBlocksAreSkippedAndTheRestStays() {
        fun read(own: String) = LauncherStateCodec.decodeOrNull(
            """{"items":[{"id":"a","page":0,"col":0,"row":0,"widgetType":"OWN"$own},{"id":"b","page":0,"col":0,"row":2,"widgetType":"CLOCK_WIDE"$own}],"pageCount":1}"""
        )!!.items.map { it.own }
        assertEquals(
            listOf(OwnWidget(listOf(WidgetBlock(BlockKind.STEPS, BlockSize.SMALL), WidgetBlock(BlockKind.EVENT))), null),
            read(""","own":{"blocks":[{"kind":"STEPS","size":"SMALL"},{"kind":"HOROSCOPE"},{"kind":"EVENT","size":"HUGE"},{"kind":"STEPS"}],"water":"TEA"}""")
        )
        assertEquals(listOf(OwnWidget.START, null), read(""))
    }

    @Test
    fun legacyBackupFormatParsesCleanly() {
        val legacyJson = """
            {
              "pageCount": 2,
              "dock": ["com.android.chrome"],
              "settings": {
                "glassDarkness": 0.25,
                "homeWallpaperBlur": 0.65,
                "iconStyle": "UNKNOWN_FUTURE_STYLE",
                "gridCols": 5
              },
              "todayWidgets": ["WEATHER_WIDE", "NON_EXISTENT_WIDGET"],
              "items": [
                {"id": "a1", "page": 0, "col": 0, "row": 0, "packageName": "com.android.chrome", "label": "Chrome"}
              ]
            }
        """.trimIndent()
        assertTrue(LauncherStateCodec.looksLikeValidBackup(legacyJson))
        val decoded = LauncherStateCodec.decodeOrNull(legacyJson)
        assertNotNull(decoded)
        assertEquals(IconStyle.COLOR, decoded!!.settings.iconStyle)
        assertEquals(5, decoded.settings.gridCols)
        assertEquals(1, decoded.todayWidgets.size)
        assertEquals(WidgetType.WEATHER_WIDE, decoded.todayWidgets.first().builtInType)
        assertEquals(1, decoded.items.size)
    }

    @Test
    fun automaticDarkFrom520BecomesSystem() {
        fun modeAfterUpdate(saved: String): ThemeMode? {
            val current = LauncherStateCodec.encode(sampleRichState(), includeNativeWidgetIds = true, includeCustomFiles = true)
            val old = current.replace("\"appearance\":\"DARK\"", "\"themeMode\":\"$saved\"")
            assertFalse(old.contains("appearance"))
            return LauncherStateCodec.decodeOrNull(old)?.settings?.themeMode
        }
        assertEquals(ThemeMode.SYSTEM, modeAfterUpdate("DARK"))
        assertEquals(ThemeMode.LIGHT, modeAfterUpdate("LIGHT"))
    }

    @Test
    fun oldOpacityMovesToSharedSlider() {
        fun opacityAfterUpdate(saved: String): Float? {
            val current = LauncherStateCodec.encode(sampleRichState(), includeNativeWidgetIds = true, includeCustomFiles = true)
            val old = current.replace("\"cardOpacity\":0.8", "\"oldCardOpacity\":$saved")
            assertFalse(old.contains("\"cardOpacity\""))
            return LauncherStateCodec.decodeOrNull(old)?.settings?.cardOpacity
        }
        assertEquals(DEFAULT_CARD_OPACITY, opacityAfterUpdate("1.0"))
        assertEquals(0.75f, opacityAfterUpdate("0.75"))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val json = """
            {
              "pageCount": 0,
              "stepGoal": 50,
              "settings": {
                "glassDarkness": 9.0,
                "glassFrost": -2.0,
                "gridCols": 99,
                "iconScale": 5.0
              }
            }
        """.trimIndent()
        val decoded = LauncherStateCodec.decodeOrNull(json)!!
        assertEquals(1, decoded.pageCount)
        assertEquals(1000, decoded.stepGoal)
        assertEquals(0.56f, decoded.settings.glassDarkness)
        assertEquals(0.06f, decoded.settings.glassFrost)
        assertEquals(5, decoded.settings.gridCols)
        assertEquals(1.20f, decoded.settings.iconScale)
    }

    @Test
    fun invalidOrUnrelatedJsonIsRejected() {
        assertFalse(LauncherStateCodec.looksLikeValidBackup(""))
        assertFalse(LauncherStateCodec.looksLikeValidBackup("not json"))
        assertFalse(LauncherStateCodec.looksLikeValidBackup("{\"hello\": \"world\"}"))
        assertNull(LauncherStateCodec.decodeOrNull(""))
        assertNull(LauncherStateCodec.decodeOrNull("{broken"))
    }

    @Test
    fun legacyDefaultHabitsGetProgressPresets() {
        val json = """
            {
              "pageCount": 1,
              "habits": [
                {"id": "habit_water", "title": "Woda 2L", "streak": 3, "lastCompletedDate": "2026-12-20"},
                {"id": "custom", "title": "Bez cukru"}
              ]
            }
        """.trimIndent()
        val habits = LauncherStateCodec.decodeOrNull(json)!!.habits
        val water = habits.first { it.id == "habit_water" }
        assertEquals(8, water.target)
        assertEquals("szkl.", water.unit)
        assertEquals(3, water.streak)
        assertEquals(1, habits.first { it.id == "custom" }.target)
    }

    @Test
    fun habitProgressRoundTrips() {
        val state = sampleRichState().copy(
            habits = listOf(
                HabitItem(
                    id = "habit_water", title = "Woda", target = 6, step = 2, unit = "szkl.",
                    progress = 4, progressDate = "2026-12-21"
                )
            )
        )
        val decoded = LauncherStateCodec.decodeOrNull(
            LauncherStateCodec.encode(state, includeNativeWidgetIds = true, includeCustomFiles = true)
        )!!
        // Zapisany cel 6 nie jest nadpisywany szablonem domyślnego nawyku.
        assertEquals(state.habits, decoded.habits)
    }

    @Test
    fun removedLockScreenActionFallsBackAndKeepsTheRest() {
        // Zapis sprzed 6.9.2: gest blokady ekranu i jego przełącznik już nie istnieją.
        val old = LauncherStateCodec.encode(sampleRichState())
            .replace("\"APP_LIBRARY\"", "\"LOCK_SCREEN\"")
            .replaceFirst("\"swipeUpAction\"", "\"doubleTapToLock\":true,\"swipeUpAction\"")
        assertTrue("LOCK_SCREEN" in old && "doubleTapToLock" in old)
        val state = LauncherStateCodec.decodeOrNull(old)
        assertEquals(GestureAction.SEARCH, state?.settings?.swipeUpAction)
        assertEquals(sampleRichState().items.size, state?.items?.size)
        assertEquals(sampleRichState().dockPackages, state?.dockPackages)
    }

    @Test
    fun appHasNoAccessibilityService() {
        // Banki blokują się przez usługi dostępności aplikacji spoza sklepu.
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertFalse("AccessibilityService" in manifest || "BIND_ACCESSIBILITY_SERVICE" in manifest)
    }
}
