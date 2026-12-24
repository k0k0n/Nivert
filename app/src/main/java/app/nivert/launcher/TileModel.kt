package app.nivert.launcher

enum class GestureAction(val label: String) {
    SEARCH("Wyszukiwarka"),
    NOTIFICATIONS("Pasek powiadomień"),
    APP_LIBRARY("Biblioteka"),
    TODAY_VIEW("Widok Dzisiaj"),
    SETTINGS("Ustawienia"),
    NONE("Wyłączony")
}

/** Wygląd całego launchera. Układ pulpitu, widżety i foldery są wspólne dla wszystkich motywów. */
enum class ThemeStyle(val label: String) {
    GLASS("Płynne szkło"),
    PALETTE("Paleta"),
    CLASSIC("Klasyczny")
}

/** Jasna lub ciemna wersja motywów bez szkła. */
enum class ThemeMode(val label: String) {
    SYSTEM("Jak system"),
    LIGHT("Jasny"),
    DARK("Ciemny")
}

enum class IconStyle(val label: String) {
    COLOR("Kolor"),
    DARK("Ciemny"),
    GLASS("Szkło"),
    TINTED("Barwiony")
}

enum class IconShapeOption(val label: String) {
    SQUIRCLE("Płynny"),
    ROUND("Okrągłe"),
    ROUNDED("Miękkie"),
    TEARDROP("Łezka"),
    SQUARE("Kwadrat")
}

enum class Depth3DMode(
    val label: String,
    val tiltFactor: Float,
    val bevelStrength: Float
) {
    OFF("Wyłączony", 0f, 0f),
    SUBTLE("Subtelny", 0.55f, 0.65f),
    STRONG("Mocny", 1.0f, 1.0f)
}

enum class NativeWidgetSize(
    val label: String,
    val colSpan: Int,
    val rowSpan: Int
) {
    SMALL_2X2("2×2", 2, 2),
    WIDE_4X2("4×2", 4, 2),
    LARGE_4X4("4×4", 4, 4)
}

data class ChecklistItem(
    val id: String,
    val text: String,
    val isDone: Boolean = false
)

enum class WidgetType(
    val title: String,
    val subtitle: String,
    val colSpan: Int,
    val rowSpan: Int
) {
    CLOCK_WIDE("Zegar i data", "Szeroki 4×2 • godzina i licznik", 4, 2),
    CLOCK_ANALOG_SMALL("Zegar analogowy", "Kwadrat 2×2 • tarcza ze wskazówkami", 2, 2),
    PHOTO_SMALL("Zdjęcia (mała)", "Kwadrat 2×2 • album i ramka", 2, 2),
    PHOTO_WIDE("Zdjęcia (szeroka)", "Szeroki 4×2 • album i ramka", 4, 2),
    PHOTO_LARGE("Zdjęcia (duża)", "Duży 4×4 • pełna ramka zdjęć", 4, 4),
    WEATHER_SMALL("Pogoda (mała)", "Kwadrat 2×2 • temperatura i warunki", 2, 2),
    WEATHER_WIDE("Pogoda (szeroka)", "Szeroki 4×2 • prognoza na 4 godz.", 4, 2),
    MUSIC_SMALL("Muzyka (mała)", "Kwadrat 2×2 • okładka i sterowanie", 2, 2),
    MUSIC_WIDE("Muzyka (szeroka)", "Szeroki 4×2 • odtwarzacz i okładka", 4, 2),
    CALCULATOR_WIDE("Kalkulator", "Szeroki 4×2 • liczenie na pulpicie", 4, 2),
    NOTES_SMALL("Checklista (mała)", "Kwadrat 2×2 • szybkie zadania", 2, 2),
    NOTES_WIDE("Checklista (szeroka)", "Szeroki 4×2 • notatki i zadania", 4, 2),
    CALENDAR_SMALL("Kalendarz (data)", "Kwadrat 2×2 • dzień i miesiąc", 2, 2),
    CALENDAR_WIDE("Wydarzenia z Kalendarza", "Szeroki 4×2 • najbliższe spotkania", 4, 2),
    TIMER_SMALL("Minutnik", "Kwadrat 2×2 • +1m / +5m i pierścień", 2, 2),
    CONTROLS_SMALL("Szybkie skróty", "Kwadrat 2×2 • latarka, dźwięk, Wi-Fi, BT", 2, 2),
    BATTERY_SMALL("Bateria", "Kwadrat 2×2 • żywy pierścień", 2, 2),
    NOTIFICATIONS_WIDE("Powiadomienia", "Szeroki 4×2 • podgląd na żywo", 4, 2),
    SCREEN_TIME_WIDE("Czas przed ekranem", "Szeroki 4×2 • wykres i kategorie na żywo", 4, 2),
    LOCATION_COMPASS_WIDE("Lokalizacja i Kompas", "Szeroki 4×2 • pozycja i kompas na żywo", 4, 2),
    AT_A_GLANCE_SLIM("W skrócie", "Smukły pasek 4×1 • data, pogoda i spotkanie", 4, 1),
    WEATHER_LARGE("Pogoda szczegółowa", "Duży 4×4 • wykres temp., 5 dni i słońce", 4, 4),
    CALENDAR_MONTH_LARGE("Kalendarz miesięczny", "Duży 4×4 • pełny miesiąc i wydarzenia", 4, 4),
    TIMER_WIDE("Minutnik / Stoper / Pomodoro", "Szeroki 4×2 • 3 tryby czasu na pulpicie", 4, 2),
    BLUETOOTH_BATTERY_WIDE("Bateria urządzeń BT", "Szeroki 4×2 • telefon, słuchawki i zegarek", 4, 2),
    STEPS_SMALL("Krokomierz (mały)", "Kwadrat 2×2 • pierścień kroków na żywo", 2, 2),
    STEPS_WIDE("Krokomierz i aktywność", "Szeroki 4×2 • kroki, km, kcal i cel", 4, 2),
    HABITS_COUNTDOWN_SMALL("Odliczanie / Nawyki (2×2)", "Kwadrat 2×2 • odliczanie do daty i nawyki", 2, 2),
    HABITS_COUNTDOWN_WIDE("Odliczanie i Nawyki", "Szeroki 4×2 • ważne daty i dzienne nawyki", 4, 2),
    CURRENCY_SMALL("Kursy NBP (mały)", "Kwadrat 2×2 • EUR, USD, CHF na żywo", 2, 2),
    CURRENCY_WIDE("Kursy walut NBP", "Szeroki 4×2 • 5 walut i szybki przelicznik", 4, 2),
    QUICK_CONTACTS_WIDE("Szybkie Kontakty", "Szeroki 4×2 • 4 ulubione osoby (zadzwoń/SMS)", 4, 2),
    SYSTEM_MONITOR_SMALL("Monitor systemu (mały)", "Kwadrat 2×2 • RAM i pamięć na żywo", 2, 2),
    SYSTEM_MONITOR_WIDE("Monitor systemu", "Szeroki 4×2 • RAM, pamięć, temp. i sieć", 4, 2);

    fun sameSizeAs(other: WidgetType): Boolean =
        colSpan == other.colSpan && rowSpan == other.rowSpan
}

/** Następny rozmiar tego samego widżetu, w kółko. Null, gdy ma tylko jeden. */
internal fun WidgetType.nextSize(): WidgetType? = when (this) {
    WidgetType.CLOCK_ANALOG_SMALL -> WidgetType.CLOCK_WIDE
    WidgetType.CLOCK_WIDE -> WidgetType.AT_A_GLANCE_SLIM
    WidgetType.AT_A_GLANCE_SLIM -> WidgetType.CLOCK_ANALOG_SMALL
    WidgetType.PHOTO_SMALL -> WidgetType.PHOTO_WIDE
    WidgetType.PHOTO_WIDE -> WidgetType.PHOTO_LARGE
    WidgetType.PHOTO_LARGE -> WidgetType.PHOTO_SMALL
    WidgetType.WEATHER_SMALL -> WidgetType.WEATHER_WIDE
    WidgetType.WEATHER_WIDE -> WidgetType.WEATHER_LARGE
    WidgetType.WEATHER_LARGE -> WidgetType.WEATHER_SMALL
    WidgetType.MUSIC_SMALL -> WidgetType.MUSIC_WIDE
    WidgetType.MUSIC_WIDE -> WidgetType.MUSIC_SMALL
    WidgetType.NOTES_SMALL -> WidgetType.NOTES_WIDE
    WidgetType.NOTES_WIDE -> WidgetType.NOTES_SMALL
    WidgetType.CALENDAR_SMALL -> WidgetType.CALENDAR_WIDE
    WidgetType.CALENDAR_WIDE -> WidgetType.CALENDAR_MONTH_LARGE
    WidgetType.CALENDAR_MONTH_LARGE -> WidgetType.CALENDAR_SMALL
    WidgetType.TIMER_SMALL -> WidgetType.TIMER_WIDE
    WidgetType.TIMER_WIDE -> WidgetType.TIMER_SMALL
    WidgetType.BATTERY_SMALL -> WidgetType.BLUETOOTH_BATTERY_WIDE
    WidgetType.BLUETOOTH_BATTERY_WIDE -> WidgetType.BATTERY_SMALL
    WidgetType.STEPS_SMALL -> WidgetType.STEPS_WIDE
    WidgetType.STEPS_WIDE -> WidgetType.STEPS_SMALL
    WidgetType.HABITS_COUNTDOWN_SMALL -> WidgetType.HABITS_COUNTDOWN_WIDE
    WidgetType.HABITS_COUNTDOWN_WIDE -> WidgetType.HABITS_COUNTDOWN_SMALL
    WidgetType.CURRENCY_SMALL -> WidgetType.CURRENCY_WIDE
    WidgetType.CURRENCY_WIDE -> WidgetType.CURRENCY_SMALL
    WidgetType.SYSTEM_MONITOR_SMALL -> WidgetType.SYSTEM_MONITOR_WIDE
    WidgetType.SYSTEM_MONITOR_WIDE -> WidgetType.SYSTEM_MONITOR_SMALL
    else -> null
}

data class TodayWidgetEntry(
    val id: String,
    val builtInType: WidgetType? = null,
    val appWidgetId: Int? = null,
    val appWidgetLabel: String = "",
    val colSpan: Int = builtInType?.colSpan ?: 4,
    val rowSpan: Int = builtInType?.rowSpan ?: 2
) {
    val isNativeAppWidget: Boolean get() = appWidgetId != null
    val displayTitle: String get() = builtInType?.title ?: appWidgetLabel.ifBlank { "Widżet z aplikacji" }
    val displaySubtitle: String get() = builtInType?.subtitle ?: "Widżet aplikacji ${colSpan}×${rowSpan}"
}

const val SWIPE_UP_FIRST_SHORTCUT = "__FIRST_SHORTCUT__"

data class AppCustomization(
    val customLabel: String = "",
    val iconPackPackage: String? = null,
    val iconDrawableName: String? = null,
    val customIconFileName: String? = null,
    val swipeUpPackage: String? = null
) {
    val isEmpty: Boolean
        get() = customLabel.isBlank() &&
            iconPackPackage.isNullOrBlank() &&
            iconDrawableName.isNullOrBlank() &&
            customIconFileName.isNullOrBlank() &&
            swipeUpPackage.isNullOrBlank()
}

data class AppearancePreset(
    val id: String,
    val name: String,
    val iconStyle: IconStyle,
    val tintHue: Float,
    val tintStrength: Float,
    val tintFollowWallpaper: Boolean,
    val iconShape: IconShapeOption,
    val depth3DMode: Depth3DMode,
    val glassDarkness: Float,
    val glassFrost: Float,
    val prismGlassEnabled: Boolean,
    val adaptiveWallpaperTint: Boolean,
    val iconScale: Float = 1.0f,
    val iconPackPackage: String? = null,
    val isBuiltIn: Boolean = false
)

fun builtInAppearancePresets(): List<AppearancePreset> = listOf(
    AppearancePreset(
        id = "preset_pure_glass",
        name = "Czyste szkło",
        iconStyle = IconStyle.GLASS,
        tintHue = 210f,
        tintStrength = 0.78f,
        tintFollowWallpaper = false,
        iconShape = IconShapeOption.SQUIRCLE,
        depth3DMode = Depth3DMode.STRONG,
        glassDarkness = 0.16f,
        glassFrost = 0.25f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.0f,
        isBuiltIn = true
    ),
    AppearancePreset(
        id = "preset_titanium",
        name = "Tytan",
        iconStyle = IconStyle.TINTED,
        tintHue = 212f,
        tintStrength = 0.80f,
        tintFollowWallpaper = true,
        iconShape = IconShapeOption.SQUIRCLE,
        depth3DMode = Depth3DMode.STRONG,
        glassDarkness = 0.28f,
        glassFrost = 0.20f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.0f,
        isBuiltIn = true
    ),
    AppearancePreset(
        id = "preset_dark_night",
        name = "Ciemna noc",
        iconStyle = IconStyle.DARK,
        tintHue = 220f,
        tintStrength = 0.75f,
        tintFollowWallpaper = false,
        iconShape = IconShapeOption.ROUNDED,
        depth3DMode = Depth3DMode.SUBTLE,
        glassDarkness = 0.42f,
        glassFrost = 0.14f,
        prismGlassEnabled = false,
        adaptiveWallpaperTint = false,
        iconScale = 1.0f,
        isBuiltIn = true
    ),
    AppearancePreset(
        id = "preset_color_3d",
        name = "Kolor 3D",
        iconStyle = IconStyle.COLOR,
        tintHue = 210f,
        tintStrength = 0.78f,
        tintFollowWallpaper = false,
        iconShape = IconShapeOption.SQUIRCLE,
        depth3DMode = Depth3DMode.STRONG,
        glassDarkness = 0.22f,
        glassFrost = 0.22f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.04f,
        isBuiltIn = true
    )
)

data class LauncherSettings(
    val glassDarkness: Float = 0.24f,
    val glassFrost: Float = 0.22f,
    val gridCols: Int = 4,
    val showLabels: Boolean = true,
    val iconStyle: IconStyle = IconStyle.COLOR,
    val tintHue: Float = 210f,
    val tintStrength: Float = 0.78f,
    val tintFollowWallpaper: Boolean = false,
    val iconShape: IconShapeOption = IconShapeOption.SQUIRCLE,
    val iconScale: Float = 1.0f,
    val iconPackPackage: String? = null,
    val depth3DMode: Depth3DMode = Depth3DMode.STRONG,
    val prismGlassEnabled: Boolean = true,
    val adaptiveWallpaperTint: Boolean = true,
    val searchAutoLaunch: Boolean = true,
    val newAppsToLibraryOnly: Boolean = false,
    val swipeUpAction: GestureAction = GestureAction.SEARCH,
    val swipeDownAction: GestureAction = GestureAction.NOTIFICATIONS,
    val smartStackEnabled: Boolean = true,
    val photoWidgetFiles: List<String> = emptyList(),
    val photoWidgetAutoRotate: Boolean = true,
    val weatherCity: String = "Warszawa",
    val weatherLat: Double = 52.2297,
    val weatherLon: Double = 21.0122,
    val hideNavigationBar: Boolean = false,
    val autoGpsWeather: Boolean = true,
    val smartSuggestionsEnabled: Boolean = true,
    val liquidIslandEnabled: Boolean = true,
    val liquidIslandMessages: Boolean = true,
    val marqueeTextEnabled: Boolean = true,
    val themeStyle: ThemeStyle = ThemeStyle.GLASS,
    val themeIconsEnabled: Boolean = true,
    val paletteFromWallpaper: Boolean = true,
    val paletteCardRadius: Float = PaletteTokens.DEFAULT_CARD_RADIUS,
    /** Płynne szkło: krawędzie wyginają to, co pod nimi (Android 13+). */
    val liquidLensEnabled: Boolean = true,
    /** Szkło pokazuje i wygina kopię tapety wybranej w Nivert (Android 13+). Domyślnie wyłączone, bo najpierw trzeba wybrać zdjęcie. */
    val wallpaperLensEnabled: Boolean = false,
    val classicBlurEnabled: Boolean = true,
    /** Krycie kart, docka i folderów na pulpicie w motywach bez szkła. */
    val cardOpacity: Float = DEFAULT_CARD_OPACITY,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
) {
    val glassClarity: Float
        get() = ((glassDarkness - 0.04f) / 0.52f).coerceIn(0f, 1f)

    /** Szkło nad kopią zdjęcia ([cardGlass]): bez mgły, połysku i obwódek. Zapisane ustawienia nigdy nie mają tu zera. */
    val isClearGlass: Boolean get() = glassFrost == 0f

    fun withGlassClarity(clarity: Float): LauncherSettings {
        val c = clarity.coerceIn(0f, 1f)
        return copy(
            glassDarkness = 0.04f + c * 0.52f,
            glassFrost = 0.06f + c * 0.36f
        )
    }
    fun applyPreset(preset: AppearancePreset): LauncherSettings = copy(
        iconStyle = preset.iconStyle,
        tintHue = preset.tintHue,
        tintStrength = preset.tintStrength,
        tintFollowWallpaper = preset.tintFollowWallpaper,
        iconShape = preset.iconShape,
        depth3DMode = preset.depth3DMode,
        glassDarkness = preset.glassDarkness,
        glassFrost = preset.glassFrost,
        prismGlassEnabled = preset.prismGlassEnabled,
        adaptiveWallpaperTint = preset.adaptiveWallpaperTint,
        iconScale = preset.iconScale.coerceIn(0.80f, 1.20f),
        iconPackPackage = if (preset.isBuiltIn) iconPackPackage else preset.iconPackPackage
    )

    fun toAppearancePreset(id: String, name: String): AppearancePreset = AppearancePreset(
        id = id,
        name = name,
        iconStyle = iconStyle,
        tintHue = tintHue,
        tintStrength = tintStrength,
        tintFollowWallpaper = tintFollowWallpaper,
        iconShape = iconShape,
        depth3DMode = depth3DMode,
        glassDarkness = glassDarkness,
        glassFrost = glassFrost,
        prismGlassEnabled = prismGlassEnabled,
        adaptiveWallpaperTint = adaptiveWallpaperTint,
        iconScale = iconScale.coerceIn(0.80f, 1.20f),
        iconPackPackage = iconPackPackage,
        isBuiltIn = false
    )
}

data class HomeItem(
    val id: String,
    val page: Int,
    val col: Int,
    val row: Int,
    val packageName: String? = null,
    val label: String = "",
    val widgetType: WidgetType? = null,
    val widgetStack: List<WidgetType> = emptyList(),
    val folderPackages: List<String> = emptyList(),
    val appWidgetId: Int? = null,
    val customColSpan: Int? = null,
    val customRowSpan: Int? = null,
    val isCoverFolder: Boolean = false,
    val isFrameless: Boolean = false
) {
    val effectiveWidgets: List<WidgetType>
        get() = when {
            widgetStack.isNotEmpty() -> widgetStack
            widgetType != null -> listOf(widgetType)
            else -> emptyList()
        }

    val primaryWidget: WidgetType? get() = effectiveWidgets.firstOrNull()
    val isNativeWidget: Boolean get() = appWidgetId != null
    val isBuiltInWidget: Boolean get() = effectiveWidgets.isNotEmpty()
    val isWidget: Boolean get() = isBuiltInWidget || isNativeWidget
    val isWidgetStack: Boolean get() = effectiveWidgets.size > 1
    val isFolder: Boolean get() = folderPackages.isNotEmpty()
    val isApp: Boolean get() = !isWidget && !isFolder && packageName != null
    val colSpan: Int get() = customColSpan ?: primaryWidget?.colSpan ?: 1
    val rowSpan: Int get() = customRowSpan ?: primaryWidget?.rowSpan ?: 1
}

fun defaultTodayWidgets(): List<TodayWidgetEntry> = listOf(
    TodayWidgetEntry(id = "default_weather_wide", builtInType = WidgetType.WEATHER_WIDE),
    TodayWidgetEntry(id = "default_location_compass", builtInType = WidgetType.LOCATION_COMPASS_WIDE),
    TodayWidgetEntry(id = "default_calendar_small", builtInType = WidgetType.CALENDAR_SMALL),
    TodayWidgetEntry(id = "default_battery_small", builtInType = WidgetType.BATTERY_SMALL),
    TodayWidgetEntry(id = "default_screen_time", builtInType = WidgetType.SCREEN_TIME_WIDE)
)

const val DOCK_FOLDER_PREFIX = "dockfolder:"

fun String.isDockFolderSlot(): Boolean = startsWith(DOCK_FOLDER_PREFIX)

fun String.dockFolderIdOrNull(): String? =
    if (startsWith(DOCK_FOLDER_PREFIX)) removePrefix(DOCK_FOLDER_PREFIX) else null

data class DockFolder(
    val id: String,
    val label: String = "Folder",
    val packages: List<String> = emptyList(),
    val isCoverFolder: Boolean = false
)

data class CountdownItem(
    val id: String,
    val title: String,
    val targetDateIso: String
)

data class QuickContactEntry(
    val id: String,
    val name: String,
    val phone: String
)

fun defaultHabits(): List<HabitItem> = listOf(
    HabitItem(id = "habit_water", title = "Woda 2L", target = 8, step = 1, unit = "szkl."),
    HabitItem(id = "habit_workout", title = "Trening", target = 30, step = 10, unit = "min"),
    HabitItem(id = "habit_read", title = "Czytanie", target = 20, step = 5, unit = "str.")
)

data class LauncherState(
    val items: List<HomeItem>,
    val dockPackages: List<String>,
    val pageCount: Int,
    val settings: LauncherSettings = LauncherSettings(),
    val usageCounts: Map<String, Int> = emptyMap(),
    val checklist: List<ChecklistItem> = emptyList(),
    val hiddenFromHomePackages: Set<String> = emptySet(),
    val todayWidgets: List<TodayWidgetEntry> = defaultTodayWidgets(),
    val lockedPackages: Set<String> = emptySet(),
    val hiddenLockedPackages: Set<String> = emptySet(),
    /** Aplikacje ukryte bez blokady: znikają z pulpitu i Biblioteki, są w karcie „Ukryte” i w Search. */
    val hiddenAppPackages: Set<String> = emptySet(),
    val appCustomizations: Map<String, AppCustomization> = emptyMap(),
    val customPresets: List<AppearancePreset> = emptyList(),
    val dockFolders: Map<String, DockFolder> = emptyMap(),
    val focusProfiles: List<FocusProfile> = defaultFocusProfiles(),
    val activeProfileId: String = FOCUS_PROFILE_NORMAL_ID,
    val autoProfileScheduleEnabled: Boolean = false,
    val habits: List<HabitItem> = defaultHabits(),
    val countdowns: List<CountdownItem> = emptyList(),
    val quickContacts: List<QuickContactEntry> = emptyList(),
    val stepGoal: Int = 8000,
    /** Biblioteka: ręczne przypisanie aplikacji do kategorii (pakiet → nazwa kategorii). */
    val libraryCategoryOverrides: Map<String, String> = emptyMap(),
    /** Biblioteka: kolejność kart kategorii (id kategorii); nieznane trafiają na koniec w kolejności automatycznej. */
    val libraryCategoryOrder: List<String> = emptyList(),
    /** Biblioteka: ukryte karty kategorii (id kategorii). */
    val hiddenLibraryCategories: Set<String> = emptySet(),
    /** Biblioteka: własna kolejność aplikacji w kategorii (id kategorii → pakiety); nowe trafiają na koniec. */
    val libraryAppOrder: Map<String, List<String>> = emptyMap()
)
