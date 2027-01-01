package app.nivert.launcher

import androidx.annotation.StringRes

enum class GestureAction(@StringRes private val labelRes: Int) {
    SEARCH(R.string.search_2),
    NOTIFICATIONS(R.string.notification_shade),
    APP_LIBRARY(R.string.library),
    TODAY_VIEW(R.string.today_page),
    SETTINGS(R.string.settings),
    NONE(R.string.off_2);

    val label: String get() = str(labelRes)
}

/** Wygląd całego launchera. Układ pulpitu, widżety i foldery są wspólne dla wszystkich motywów. */
enum class ThemeStyle(@StringRes private val labelRes: Int) {
    GLASS(R.string.fluid_glass),
    PALETTE(R.string.palette),
    CLASSIC(R.string.classic);

    val label: String get() = str(labelRes)
}

/** Jasna lub ciemna wersja motywów bez szkła. */
enum class ThemeMode(@StringRes private val labelRes: Int) {
    SYSTEM(R.string.follow_system),
    LIGHT(R.string.light),
    DARK(R.string.dark);

    val label: String get() = str(labelRes)
}

enum class IconStyle(@StringRes private val labelRes: Int) {
    COLOR(R.string.colour),
    DARK(R.string.dark),
    GLASS(R.string.glass),
    TINTED(R.string.tinted);

    val label: String get() = str(labelRes)
}

enum class IconShapeOption(@StringRes private val labelRes: Int) {
    SQUIRCLE(R.string.smooth),
    ROUND(R.string.round),
    ROUNDED(R.string.soft),
    TEARDROP(R.string.teardrop),
    SQUARE(R.string.square);

    val label: String get() = str(labelRes)
}

enum class Depth3DMode(
    @StringRes private val labelRes: Int,
    val tiltFactor: Float,
    val bevelStrength: Float
) {
    OFF(R.string.off_2, 0f, 0f),
    SUBTLE(R.string.subtle, 0.55f, 0.65f),
    STRONG(R.string.strong, 1.0f, 1.0f);

    val label: String get() = str(labelRes)
}

/** Tapeta pod ikonami: nieruchoma, jadąca w całości albo podzielona na postać i tło. */
enum class WallpaperDepth(@StringRes private val labelRes: Int, @StringRes private val aboutRes: Int) {
    STILL(R.string.wallpaper_still, R.string.wallpaper_still_about),
    SIMPLE(R.string.wallpaper_simple, R.string.wallpaper_simple_about),
    FULL(R.string.n3d_effect, R.string.wallpaper_full_about);

    val label: String get() = str(labelRes)
    val about: String get() = str(aboutRes)
}

/** Zestaw animacji pulpitu: zmiana strony i wejście po odblokowaniu. */
enum class HomeMotion(@StringRes private val labelRes: Int, @StringRes private val aboutRes: Int) {
    CALM(R.string.motion_default, R.string.motion_default_about),
    CASCADE(R.string.motion_cascade, R.string.motion_cascade_about),
    ACCORDION(R.string.motion_accordion, R.string.motion_accordion_about),
    DOMINO(R.string.motion_domino, R.string.motion_domino_about);

    val label: String get() = str(labelRes)
    val about: String get() = str(aboutRes)

    fun playable(isLight: Boolean): HomeMotion = if (isLight) CALM else this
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
    val isDone: Boolean = false,
    val due: TaskDue? = null
)

enum class WidgetType(
    @StringRes private val titleRes: Int,
    @StringRes private val subtitleRes: Int,
    val colSpan: Int,
    val rowSpan: Int
) {
    CLOCK_WIDE(R.string.clock_and_date, R.string.wide_4_2_time_and_date, 4, 2),
    CLOCK_ANALOG_SMALL(R.string.analog_clock, R.string.square_2_2_dial_with_hands, 2, 2),
    DAY_ARC_WIDE(R.string.day_arc, R.string.wide_4_2_day_arc, 4, 2),
    PHOTO_SMALL(R.string.photos_small, R.string.square_2_2_album_and_frame, 2, 2),
    PHOTO_WIDE(R.string.photos_wide, R.string.wide_4_2_album_and_frame, 4, 2),
    PHOTO_LARGE(R.string.photos_large, R.string.large_4_4_full_photo_frame, 4, 4),
    WEATHER_SMALL(R.string.weather_small, R.string.square_2_2_temperature_and_conditions, 2, 2),
    WEATHER_WIDE(R.string.weather_wide, R.string.wide_4_2_4_hour_forecast, 4, 2),
    MUSIC_SMALL(R.string.music_small, R.string.square_2_2_cover_and_controls, 2, 2),
    MUSIC_WIDE(R.string.music_wide, R.string.wide_4_2_player_and_cover, 4, 2),
    CALCULATOR_WIDE(R.string.calculator_2, R.string.wide_4_2_calculate_on_the, 4, 2),
    NOTES_SMALL(R.string.checklist_small, R.string.square_2_2_quick_tasks, 2, 2),
    NOTES_WIDE(R.string.checklist_wide, R.string.wide_4_2_notes_and_tasks, 4, 2),
    CALENDAR_SMALL(R.string.calendar_date, R.string.square_2_2_day_and_month, 2, 2),
    CALENDAR_WIDE(R.string.calendar_events, R.string.wide_4_2_upcoming_meetings, 4, 2),
    TIMER_SMALL(R.string.timer, R.string.square_2_2_1m_5m_and, 2, 2),
    CONTROLS_SMALL(R.string.quick_toggles, R.string.square_2_2_flashlight_sound_wi, 2, 2),
    BATTERY_SMALL(R.string.battery, R.string.square_2_2_live_ring, 2, 2),
    NOTIFICATIONS_WIDE(R.string.notifications_2, R.string.wide_4_2_live_preview, 4, 2),
    SCREEN_TIME_WIDE(R.string.screen_time, R.string.wide_4_2_live_chart_and, 4, 2),
    LOCATION_COMPASS_WIDE(R.string.location_and_compass, R.string.wide_4_2_live_position_and, 4, 2),
    AT_A_GLANCE_SLIM(R.string.day_summary, R.string.slim_4_1_bar_date_weather, 4, 1),
    WEATHER_LARGE(R.string.detailed_weather, R.string.large_4_4_temp_chart_5, 4, 4),
    CALENDAR_MONTH_LARGE(R.string.monthly_calendar, R.string.large_4_4_full_month_and, 4, 4),
    TIMER_WIDE(R.string.timer_stopwatch_pomodoro, R.string.wide_4_2_3_time_modes, 4, 2),
    BLUETOOTH_BATTERY_WIDE(R.string.bluetooth_device_battery, R.string.wide_4_2_phone_headphones_and, 4, 2),
    STEPS_SMALL(R.string.step_counter_small, R.string.square_2_2_live_step_ring, 2, 2),
    STEPS_WIDE(R.string.step_counter_and_activity, R.string.wide_4_2_steps_km_kcal, 4, 2),
    HABITS_COUNTDOWN_SMALL(R.string.countdown_habits_2_2, R.string.square_2_2_countdown_to_a, 2, 2),
    HABITS_COUNTDOWN_WIDE(R.string.countdown_and_habits_2, R.string.wide_4_2_important_dates_and, 4, 2),
    CURRENCY_SMALL(R.string.currency_rates_small, R.string.square_2_2_live_eur_usd, 2, 2),
    CURRENCY_WIDE(R.string.currency_exchange_rates, R.string.wide_4_2_5_currencies_and, 4, 2),
    QUICK_CONTACTS_WIDE(R.string.quick_contacts_2, R.string.wide_4_2_4_favourite_people, 4, 2),
    SYSTEM_MONITOR_SMALL(R.string.system_monitor_small, R.string.square_2_2_live_ram_and, 2, 2),
    SYSTEM_MONITOR_WIDE(R.string.system_monitor, R.string.wide_4_2_ram_storage_temp, 4, 2),
    /** Złożony w Kreatorze. Wymiary tutaj to najmniejsze pole, na jakim stanie. */
    OWN(R.string.own_widget, R.string.own_widget_sub, 2, 1);

    val title: String get() = str(titleRes)
    val subtitle: String get() = str(subtitleRes)

    fun sameSizeAs(other: WidgetType): Boolean =
        colSpan == other.colSpan && rowSpan == other.rowSpan
}

/** Kto je ma, temu zostają, ale nowych nie da się już dodać. */
private val RETIRED_WIDGETS = setOf(WidgetType.LOCATION_COMPASS_WIDE, WidgetType.SYSTEM_MONITOR_SMALL)

/** Widżety na liście do dodania i do dołożenia do stosu, bez Kreatora. */
internal val OFFERED_WIDGETS: List<WidgetType> = WidgetType.entries - RETIRED_WIDGETS - WidgetType.OWN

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
    val rowSpan: Int = builtInType?.rowSpan ?: 2,
    val own: OwnWidget? = null
) {
    val isNativeAppWidget: Boolean get() = appWidgetId != null
    val displayTitle: String get() = builtInType?.title ?: appWidgetLabel.ifBlank { str(R.string.app_widget) }
    val displaySubtitle: String get() = builtInType?.subtitle ?: str(R.string.app_widget_3, colSpan, rowSpan)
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
    val isBuiltIn: Boolean = false,
    /** Null w stylach zapisanych przed dodaniem soczewki: wtedy zostaje tak, jak jest. */
    val liquidLensEnabled: Boolean? = null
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
        glassDarkness = 0.092f,
        glassFrost = 0.096f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.0f,
        isBuiltIn = true,
        liquidLensEnabled = true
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
        glassDarkness = 0.274f,
        glassFrost = 0.222f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.0f,
        isBuiltIn = true,
        liquidLensEnabled = true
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
        glassDarkness = 0.430f,
        glassFrost = 0.330f,
        prismGlassEnabled = false,
        adaptiveWallpaperTint = false,
        iconScale = 1.0f,
        isBuiltIn = true,
        liquidLensEnabled = false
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
        glassDarkness = 0.196f,
        glassFrost = 0.168f,
        prismGlassEnabled = true,
        adaptiveWallpaperTint = true,
        iconScale = 1.04f,
        isBuiltIn = true,
        liquidLensEnabled = true
    )
)

/**
 * Gotowe style sprzed 7.9.16 różniły się samym szkłem. Tryb, który nosi taki styl w chwili aktualizacji,
 * musi go nadal rozpoznać, żeby po wyjściu oddać własny wygląd.
 */
fun formerBuiltInPreset(preset: AppearancePreset): AppearancePreset? {
    if (!preset.isBuiltIn) return null
    val (darkness, frost) = when (preset.id) {
        "preset_pure_glass" -> 0.16f to 0.25f
        "preset_titanium" -> 0.28f to 0.20f
        "preset_dark_night" -> 0.42f to 0.14f
        "preset_color_3d" -> 0.22f to 0.22f
        else -> return null
    }
    return preset.copy(glassDarkness = darkness, glassFrost = frost, liquidLensEnabled = null)
}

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
    /** Folder, z którego ramka losuje zdjęcia. Null = własny album. */
    val photoWidgetFolder: String? = null,
    val photoWidgetAutoRotate: Boolean = true,
    /** Co ile sekund ramka zmienia zdjęcie. */
    val photoWidgetSeconds: Int = PhotoPace.DEFAULT,
    /** Jak zdjęcie w ramce zmienia się na następne. */
    val photoWidgetChange: PhotoChange = PhotoChange.DROP,
    val weatherCity: String = "Warszawa",
    val weatherLat: Double = 52.2297,
    val weatherLon: Double = 21.0122,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.AUTO,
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
    /** Przy oszczędzaniu baterii wyłącza szkło z tapetą i ozdobne ruchy. Domyślnie nie, bo nagła zmiana wyglądu to dla ludzi awaria. */
    val lightOnBatterySaver: Boolean = false,
    /** Krycie kart, docka i folderów na pulpicie w motywach bez szkła. */
    val cardOpacity: Float = DEFAULT_CARD_OPACITY,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val homeMotion: HomeMotion = HomeMotion.CALM,
    val wallpaperDepth: WallpaperDepth = WallpaperDepth.STILL,
    /** Pogoda na całym ekranie strony Dzisiaj. Wyłączona zostaje tylko na widżecie i karcie pogody. */
    val weatherOnToday: Boolean = true,
    /** Wygląd szerokiego zegara. */
    val clockFace: ClockFace = ClockFace.PLAIN
) {
    fun isLight(powerSaving: Boolean): Boolean = powerSaving && lightOnBatterySaver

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

    /** Zdjęcie widać najlepiej przez całkiem przezroczyste szkło. */
    fun withWallpaperInGlass(on: Boolean): LauncherSettings =
        copy(wallpaperLensEnabled = on).let { if (on) it.withGlassClarity(0f) else it }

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
        iconPackPackage = if (preset.isBuiltIn) iconPackPackage else preset.iconPackPackage,
        liquidLensEnabled = preset.liquidLensEnabled ?: liquidLensEnabled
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
        isBuiltIn = false,
        liquidLensEnabled = liquidLensEnabled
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
    val isFrameless: Boolean = false,
    /** Klocki widżetu [WidgetType.OWN]. W stosie jest najwyżej jeden taki. */
    val own: OwnWidget? = null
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

    /** Czy [type] może wejść do tego stosu. Powiększony stos (5×2) dalej przyjmuje widżety 4×2: dostają jego rozmiar. */
    fun stacksWith(type: WidgetType): Boolean =
        isBuiltInWidget && (primaryWidget?.sameSizeAs(type) == true || colSpan == type.colSpan && rowSpan == type.rowSpan)

    /** To samo dla przeciąganego widżetu albo stosu. */
    fun stacksWith(other: HomeItem): Boolean =
        isBuiltInWidget && other.isBuiltInWidget && (own == null || other.own == null) &&
            (colSpan == other.colSpan && rowSpan == other.rowSpan || other.primaryWidget?.let { primaryWidget?.sameSizeAs(it) } == true)
}

fun defaultTodayWidgets(): List<TodayWidgetEntry> = listOf(
    TodayWidgetEntry(id = "default_weather_wide", builtInType = WidgetType.WEATHER_WIDE),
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
    /** Wygląd sprzed włączenia trybu, który go zmienił. Wraca razem z trybem bez własnego stylu. */
    val ownLook: AppearancePreset? = null,
    /** Tryb włączony przez zegar. Null, gdy obecny ktoś wybrał ręcznie. */
    val clockProfileId: String? = null,
    val habits: List<HabitItem> = defaultHabits(),
    val countdowns: List<CountdownItem> = emptyList(),
    val quickContacts: List<QuickContactEntry> = emptyList(),
    /** Waluty wybrane do widżetu, w kolejności. Puste = najczęściej szukane. */
    val currencies: List<String> = emptyList(),
    val stepGoal: Int = 8000,
    /** Własny limit czasu przed ekranem w minutach. 0 = bez limitu. */
    val screenLimitMin: Int = 0,
    /** Biblioteka: ręczne przypisanie aplikacji do kategorii (pakiet → nazwa kategorii). */
    val libraryCategoryOverrides: Map<String, String> = emptyMap(),
    /** Biblioteka: kolejność kart kategorii (id kategorii); nieznane trafiają na koniec w kolejności automatycznej. */
    val libraryCategoryOrder: List<String> = emptyList(),
    /** Biblioteka: ukryte karty kategorii (id kategorii). */
    val hiddenLibraryCategories: Set<String> = emptySet(),
    /** Biblioteka: własna kolejność aplikacji w kategorii (id kategorii → pakiety); nowe trafiają na koniec. */
    val libraryAppOrder: Map<String, List<String>> = emptyMap()
)
