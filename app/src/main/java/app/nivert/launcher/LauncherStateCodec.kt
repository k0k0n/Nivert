package app.nivert.launcher

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.time.LocalDate
import java.util.UUID

/**
 * Czysty kodek stanu launchera oparty na `kotlinx.serialization` z numerem wersji schematu.
 *
 * Zachowuje pełną zgodność wsteczną z dotychczasowym formatem `SharedPreferences` i plikami `.nivertbackup`
 * (w tym ze starymi tablicami `todayWidgets` jako stringi, nieznanymi polami i brakującymi kluczami).
 * Zero zależności od Androida — testowane na JVM w `LauncherStateCodecTest`.
 */
object LauncherStateCodec {
    const val CURRENT_SCHEMA_VERSION = 2

    @OptIn(ExperimentalSerializationApi::class)
    private val compactJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun encode(
        state: LauncherState,
        includeNativeWidgetIds: Boolean = true,
        includeCustomFiles: Boolean = includeNativeWidgetIds,
        backupFormat: String? = null,
        exportedAt: Long? = null,
        pretty: Boolean = false
    ): String {
        val dto = state.toDto(
            includeNativeWidgetIds = includeNativeWidgetIds,
            includeCustomFiles = includeCustomFiles,
            backupFormat = backupFormat,
            exportedAt = exportedAt
        )
        return if (pretty) prettyJson.encodeToString(dto) else compactJson.encodeToString(dto)
    }

    /** Szybka walidacja, czy tekst jest poprawnym obiektem JSON wyglądającym jak kopia Nivert. */
    fun looksLikeValidBackup(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val obj = try {
            compactJson.parseToJsonElement(trimmed) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return false
        return "settings" in obj || "items" in obj || "dock" in obj
    }

    fun decodeOrNull(raw: String): LauncherState? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val dto = compactJson.decodeFromString<LauncherStateDto>(trimmed)
            dto.toDomain()
        } catch (_: Exception) {
            null
        }
    }

    /** Nazwy z kopii zapasowych sprzed 7.0.0. */
    private val OLD_NAMES = mapOf(
        "LIQUID_GLASS" to "GLASS",
        "MATERIAL_YOU" to "PALETTE",
        "IOS_CLASSIC" to "CLASSIC",
        "SPOTLIGHT" to "SEARCH"
    )

    private fun presetToDto(p: AppearancePreset): AppearancePresetDto =
        AppearancePresetDto(
            id = p.id,
            name = p.name,
            iconStyle = p.iconStyle.name,
            tintHue = p.tintHue,
            tintStrength = p.tintStrength,
            tintFollowWallpaper = p.tintFollowWallpaper,
            iconShape = p.iconShape.name,
            depth3DMode = p.depth3DMode.name,
            glassDarkness = p.glassDarkness,
            glassFrost = p.glassFrost,
            prismGlassEnabled = p.prismGlassEnabled,
            adaptiveWallpaperTint = p.adaptiveWallpaperTint,
            iconScale = p.iconScale,
            iconPackPackage = p.iconPackPackage?.takeIf { it.isNotBlank() },
            liquidLensEnabled = p.liquidLensEnabled
        )

    private fun presetFromDto(p: AppearancePresetDto): AppearancePreset? {
        val name = p.name.trim()
        if (name.isEmpty()) return null
        return AppearancePreset(
            id = p.id.ifBlank { UUID.randomUUID().toString() },
            name = name,
            iconStyle = enumOrDefault(p.iconStyle, IconStyle.COLOR),
            tintHue = p.tintHue.coerceIn(0f, 360f),
            tintStrength = p.tintStrength.coerceIn(0.35f, 1.0f),
            tintFollowWallpaper = p.tintFollowWallpaper,
            iconShape = enumOrDefault(p.iconShape, IconShapeOption.SQUIRCLE),
            depth3DMode = enumOrDefault(p.depth3DMode, Depth3DMode.STRONG),
            glassDarkness = p.glassDarkness.coerceIn(0.04f, 0.56f),
            glassFrost = p.glassFrost.coerceIn(0.06f, 0.42f),
            prismGlassEnabled = p.prismGlassEnabled,
            adaptiveWallpaperTint = p.adaptiveWallpaperTint,
            iconScale = p.iconScale.coerceIn(0.80f, 1.20f),
            iconPackPackage = p.iconPackPackage?.takeIf { it.isNotBlank() },
            isBuiltIn = false,
            liquidLensEnabled = p.liquidLensEnabled
        )
    }

    private fun ownToDto(own: OwnWidget) = OwnWidgetDto(
        blocks = own.blocks.map { WidgetBlockDto(it.kind.name, it.size.name, it.text.takeIf(String::isNotBlank)) },
        water = own.light?.name
    )

    /** Klocki nieznane tej wersji odpadają, a widżet bez żadnego zaczyna od zestawu startowego. */
    private fun ownFor(isOwn: Boolean, dto: OwnWidgetDto?): OwnWidget? {
        if (!isOwn) return null
        val blocks = dto?.blocks.orEmpty().mapNotNull { b ->
            val kind = enumOrNull<BlockKind>(b.kind) ?: return@mapNotNull null
            WidgetBlock(kind, enumOrDefault(b.size, kind.usual), b.text.orEmpty())
        }
        return if (blocks.isEmpty()) OwnWidget.START else OwnWidget.clean(blocks, enumOrNull<LightOf>(dto?.water))
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(raw: String?, default: E): E {
        if (raw.isNullOrBlank()) return default
        return try {
            enumValueOf<E>(OLD_NAMES[raw] ?: raw)
        } catch (_: Exception) {
            default
        }
    }

    private inline fun <reified E : Enum<E>> enumOrNull(raw: String?): E? {
        if (raw.isNullOrBlank()) return null
        return try {
            enumValueOf<E>(OLD_NAMES[raw] ?: raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun LauncherState.toDto(
        includeNativeWidgetIds: Boolean,
        includeCustomFiles: Boolean,
        backupFormat: String?,
        exportedAt: Long?
    ): LauncherStateDto {
        val filteredDockFolders = dockFolders
            .filterValues { it.packages.isNotEmpty() }
            .mapValues { (_, df) ->
                DockFolderDto(
                    label = df.label,
                    isCoverFolder = df.isCoverFolder,
                    packages = df.packages
                )
            }
            .takeIf { it.isNotEmpty() }

        val filteredCustomizations = appCustomizations
            .filterValues { !it.isEmpty }
            .mapValues { (_, cust) ->
                AppCustomizationDto(
                    label = cust.customLabel.takeIf { it.isNotBlank() },
                    pack = cust.iconPackPackage?.takeIf { it.isNotBlank() },
                    drawable = cust.iconDrawableName?.takeIf { it.isNotBlank() },
                    iconFile = if (includeCustomFiles) cust.customIconFileName?.takeIf { it.isNotBlank() } else null,
                    swipeUp = cust.swipeUpPackage?.takeIf { it.isNotBlank() }
                )
            }

        val encodedTodayWidgets = todayWidgets.mapNotNull { entry ->
            if (!includeNativeWidgetIds && entry.isNativeAppWidget) return@mapNotNull null
            compactJson.encodeToJsonElement(
                TodayWidgetDto(
                    id = entry.id,
                    builtInType = entry.builtInType?.name,
                    appWidgetId = if (includeNativeWidgetIds) entry.appWidgetId else null,
                    appWidgetLabel = entry.appWidgetLabel,
                    colSpan = entry.colSpan,
                    rowSpan = entry.rowSpan,
                    own = entry.own?.let(::ownToDto)
                )
            )
        }

        val encodedItems = items.mapNotNull { item ->
            if (!includeNativeWidgetIds && item.isNativeWidget) return@mapNotNull null
            val widgets = item.effectiveWidgets
            HomeItemDto(
                id = item.id,
                page = item.page,
                col = item.col,
                row = item.row,
                label = item.label,
                packageName = item.packageName,
                widgetType = widgets.firstOrNull()?.name,
                widgetStack = if (widgets.size > 1) widgets.map { it.name } else null,
                folderPackages = item.folderPackages.takeIf { it.isNotEmpty() },
                isCoverFolder = if (item.folderPackages.isNotEmpty() && item.isCoverFolder) true else null,
                isFrameless = if (item.isFrameless) true else null,
                appWidgetId = item.appWidgetId,
                customColSpan = if (item.appWidgetId != null) item.colSpan else item.customColSpan,
                customRowSpan = if (item.appWidgetId != null) item.rowSpan else item.customRowSpan,
                own = item.own?.let(::ownToDto)
            )
        }

        return LauncherStateDto(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            backupFormat = backupFormat,
            exportedAt = exportedAt,
            pageCount = pageCount,
            dock = dockPackages,
            dockFolders = filteredDockFolders,
            activeProfileId = activeProfileId,
            autoProfileScheduleEnabled = autoProfileScheduleEnabled,
            focusProfiles = focusProfiles.map { prof ->
                FocusProfileDto(
                    id = prof.id,
                    name = prof.name,
                    visiblePages = prof.visiblePages,
                    presetId = prof.presetId?.takeIf { it.isNotBlank() },
                    scheduleEnabled = prof.scheduleEnabled,
                    startHour = prof.startHour,
                    endHour = prof.endHour
                )
            },
            stepGoal = stepGoal,
            screenLimitMin = screenLimitMin,
            currencies = currencies,
            habits = habits.map { h ->
                HabitDto(
                    id = h.id,
                    title = h.title,
                    streak = h.streak,
                    lastCompletedDate = h.lastCompletedDate.takeIf { it.isNotBlank() },
                    target = h.target,
                    step = h.step,
                    unit = h.unit,
                    progress = h.progress,
                    progressDate = h.progressDate.takeIf { it.isNotBlank() }
                )
            },
            countdowns = countdowns.map { cd ->
                CountdownDto(
                    id = cd.id,
                    title = cd.title,
                    targetDateIso = cd.targetDateIso
                )
            },
            quickContacts = quickContacts.map { qc ->
                QuickContactDto(
                    id = qc.id,
                    name = qc.name,
                    phone = qc.phone
                )
            },
            settings = LauncherSettingsDto(
                glassDarkness = settings.glassDarkness,
                glassFrost = settings.glassFrost,
                gridCols = settings.gridCols,
                showLabels = settings.showLabels,
                iconStyle = settings.iconStyle.name,
                tintHue = settings.tintHue,
                tintStrength = settings.tintStrength,
                tintFollowWallpaper = settings.tintFollowWallpaper,
                iconShape = settings.iconShape.name,
                iconScale = settings.iconScale,
                iconPackPackage = settings.iconPackPackage?.takeIf { it.isNotBlank() },
                depth3DMode = settings.depth3DMode.name,
                prismGlassEnabled = settings.prismGlassEnabled,
                adaptiveWallpaperTint = settings.adaptiveWallpaperTint,
                searchAutoLaunch = settings.searchAutoLaunch,
                newAppsToLibraryOnly = settings.newAppsToLibraryOnly,
                swipeUpAction = settings.swipeUpAction.name,
                swipeDownAction = settings.swipeDownAction.name,
                smartStackEnabled = settings.smartStackEnabled,
                photoWidgetAutoRotate = settings.photoWidgetAutoRotate,
                photoWidgetSeconds = settings.photoWidgetSeconds,
                photoWidgetFolder = settings.photoWidgetFolder,
                photoWidgetFiles = if (includeCustomFiles && settings.photoWidgetFiles.isNotEmpty()) {
                    settings.photoWidgetFiles
                } else {
                    null
                },
                weatherCity = settings.weatherCity,
                weatherLat = settings.weatherLat,
                weatherLon = settings.weatherLon,
                temperatureUnit = settings.temperatureUnit.name,
                hideNavigationBar = settings.hideNavigationBar,
                autoGpsWeather = settings.autoGpsWeather,
                smartSuggestionsEnabled = settings.smartSuggestionsEnabled,
                liquidIslandEnabled = settings.liquidIslandEnabled,
                liquidIslandMessages = settings.liquidIslandMessages,
                marqueeTextEnabled = settings.marqueeTextEnabled,
                lightOnBatterySaver = settings.lightOnBatterySaver,
                themeStyle = settings.themeStyle.name,
                themeIconsEnabled = settings.themeIconsEnabled,
                paletteFromWallpaper = settings.paletteFromWallpaper,
                paletteCardRadius = settings.paletteCardRadius,
                liquidLensEnabled = settings.liquidLensEnabled,
                wallpaperLensEnabled = settings.wallpaperLensEnabled,
                clearGlass = true,
                classicBlurEnabled = settings.classicBlurEnabled,
                cardOpacity = settings.cardOpacity,
                appearance = settings.themeMode.name,
                homeMotion = settings.homeMotion.name,
                wallpaperDepth = settings.wallpaperDepth.name,
                weatherOnToday = settings.weatherOnToday,
                clockFace = settings.clockFace.name,
                photoChange = settings.photoWidgetChange.name
            ),
            usageCounts = usageCounts.filterValues { it > 0 },
            checklist = checklist.map { c ->
                ChecklistItemDto(id = c.id, text = c.text, isDone = c.isDone, dueDay = c.due?.day?.toString(), dueMinute = c.due?.minute)
            },
            hiddenFromHome = hiddenFromHomePackages.toList(),
            lockedPackages = lockedPackages.toList(),
            hiddenLockedPackages = hiddenLockedPackages.toList(),
            hiddenAppPackages = hiddenAppPackages.toList(),
            appCustomizations = filteredCustomizations,
            customPresets = customPresets.map(::presetToDto),
            ownLook = ownLook?.let(::presetToDto),
            clockProfileId = clockProfileId,
            todayWidgets = encodedTodayWidgets,
            libraryCategoryOverrides = libraryCategoryOverrides.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() },
            libraryCategoryOrder = libraryCategoryOrder.filter { it.isNotBlank() }.distinct(),
            hiddenLibraryCategories = hiddenLibraryCategories.filter { it.isNotBlank() },
            libraryAppOrder = cleanAppOrder(libraryAppOrder),
            items = encodedItems
        )
    }

    private fun LauncherStateDto.toDomain(): LauncherState {
        val safeSettings = settings?.let { s ->
            LauncherSettings(
                glassDarkness = s.glassDarkness.coerceIn(0.04f, 0.56f),
                glassFrost = s.glassFrost.coerceIn(0.06f, 0.42f),
                gridCols = s.gridCols.coerceIn(4, 5),
                showLabels = s.showLabels,
                iconStyle = enumOrDefault(s.iconStyle, IconStyle.COLOR),
                tintHue = s.tintHue.coerceIn(0f, 360f),
                tintStrength = s.tintStrength.coerceIn(0.35f, 1.0f),
                tintFollowWallpaper = s.tintFollowWallpaper,
                iconShape = enumOrDefault(s.iconShape, IconShapeOption.SQUIRCLE),
                iconScale = s.iconScale.coerceIn(0.80f, 1.20f),
                iconPackPackage = s.iconPackPackage?.takeIf { it.isNotBlank() },
                depth3DMode = enumOrDefault(s.depth3DMode, Depth3DMode.STRONG),
                prismGlassEnabled = s.prismGlassEnabled,
                adaptiveWallpaperTint = s.adaptiveWallpaperTint,
                searchAutoLaunch = s.searchAutoLaunch,
                newAppsToLibraryOnly = s.newAppsToLibraryOnly,
                swipeUpAction = enumOrDefault(s.swipeUpAction, GestureAction.SEARCH),
                swipeDownAction = enumOrDefault(s.swipeDownAction, GestureAction.NOTIFICATIONS),
                smartStackEnabled = s.smartStackEnabled,
                photoWidgetAutoRotate = s.photoWidgetAutoRotate,
                photoWidgetFolder = s.photoWidgetFolder?.takeIf { it.startsWith("content://") },
                photoWidgetSeconds = s.photoWidgetSeconds.coerceIn(PhotoPace.STEPS.first(), PhotoPace.STEPS.last()),
                photoWidgetFiles = s.photoWidgetFiles.orEmpty().filter { it.isNotBlank() },
                weatherCity = s.weatherCity,
                weatherLat = s.weatherLat,
                weatherLon = s.weatherLon,
                temperatureUnit = enumOrDefault(s.temperatureUnit, TemperatureUnit.AUTO),
                hideNavigationBar = s.hideNavigationBar,
                autoGpsWeather = s.autoGpsWeather,
                smartSuggestionsEnabled = s.smartSuggestionsEnabled,
                liquidIslandEnabled = s.liquidIslandEnabled,
                liquidIslandMessages = s.liquidIslandMessages,
                marqueeTextEnabled = s.marqueeTextEnabled,
                lightOnBatterySaver = s.lightOnBatterySaver,
                themeStyle = enumOrDefault(s.themeStyle, ThemeStyle.GLASS),
                themeIconsEnabled = s.themeIconsEnabled,
                paletteFromWallpaper = s.paletteFromWallpaper,
                paletteCardRadius = s.paletteCardRadius.coerceIn(
                    PaletteTokens.MIN_CARD_RADIUS,
                    PaletteTokens.MAX_CARD_RADIUS
                ),
                liquidLensEnabled = s.liquidLensEnabled,
                wallpaperLensEnabled = s.wallpaperLensEnabled,
                classicBlurEnabled = s.classicBlurEnabled,
                // Dawne 100% z motywu „Klasyczny” zapisywało się samo; przenosimy tylko wartość zmienioną suwakiem.
                cardOpacity = (s.cardOpacity ?: s.oldCardOpacity?.takeIf { it < 1f } ?: DEFAULT_CARD_OPACITY)
                    .coerceIn(MIN_CARD_OPACITY, 1f),
                // Harmonijka zastąpiła Kroplę w 7.9.32.
                homeMotion = if (s.homeMotion == "DROP") HomeMotion.ACCORDION else enumOrDefault(s.homeMotion, HomeMotion.CALM),
                wallpaperDepth = enumOrDefault(s.wallpaperDepth, WallpaperDepth.STILL),
                weatherOnToday = s.weatherOnToday,
                clockFace = enumOrDefault(s.clockFace, ClockFace.PLAIN),
                photoWidgetChange = enumOrDefault(s.photoChange, PhotoChange.DROP),
                themeMode = s.appearance?.let { enumOrDefault(it, ThemeMode.SYSTEM) }
                    ?: if (s.themeMode == ThemeMode.LIGHT.name) ThemeMode.LIGHT else ThemeMode.SYSTEM
            ).let { if (s.wallpaperLensEnabled && !s.clearGlass) it.withGlassClarity(0f) else it }
        } ?: LauncherSettings()

        val parsedChecklist = checklist.mapNotNull { c ->
            val txt = c.text.trim()
            if (txt.isEmpty()) null
            else ChecklistItem(
                id = c.id.ifBlank { UUID.randomUUID().toString() },
                text = txt,
                isDone = c.isDone,
                due = c.dueDay?.let { day -> runCatching { LocalDate.parse(day) }.getOrNull() }
                    ?.let { TaskDue(it, c.dueMinute?.takeIf { minute -> minute in 0 until DAY_MINUTES }) }
            )
        }

        val parsedCustomizations = buildMap {
            appCustomizations.forEach { (pkgKey, c) ->
                val cust = AppCustomization(
                    customLabel = c.label.orEmpty().trim(),
                    iconPackPackage = c.pack?.takeIf { it.isNotBlank() },
                    iconDrawableName = c.drawable?.takeIf { it.isNotBlank() },
                    customIconFileName = c.iconFile?.takeIf { it.isNotBlank() },
                    swipeUpPackage = c.swipeUp?.takeIf { it.isNotBlank() }
                )
                if (!cust.isEmpty) put(pkgKey, cust)
            }
        }

        val parsedPresets = customPresets.mapNotNull(::presetFromDto)

        val parsedTodayWidgets = if (todayWidgets != null) {
            todayWidgets.mapIndexedNotNull { idx, elem ->
                when (elem) {
                    is JsonPrimitive -> {
                        if (!elem.isString) return@mapIndexedNotNull null
                        val wt = enumOrNull<WidgetType>(elem.content) ?: return@mapIndexedNotNull null
                        TodayWidgetEntry(id = "legacy_${idx}_${wt.name}", builtInType = wt)
                    }
                    is JsonObject -> {
                        val dto = try {
                            compactJson.decodeFromJsonElement<TodayWidgetDto>(elem)
                        } catch (_: Exception) {
                            return@mapIndexedNotNull null
                        }
                        val wt = enumOrNull<WidgetType>(dto.builtInType)
                        val awId = dto.appWidgetId?.takeIf { it >= 0 }
                        if (wt == null && awId == null) {
                            null
                        } else {
                            TodayWidgetEntry(
                                id = dto.id.ifBlank { UUID.randomUUID().toString() },
                                builtInType = wt,
                                appWidgetId = awId,
                                appWidgetLabel = dto.appWidgetLabel,
                                colSpan = (dto.colSpan ?: wt?.colSpan ?: 4).coerceIn(2, 4),
                                rowSpan = (dto.rowSpan ?: wt?.rowSpan ?: 2).coerceIn(if (wt?.rowSpan == 1) 1 else 2, 4),
                                own = ownFor(wt == WidgetType.OWN, dto.own)
                            )
                        }
                    }
                    else -> null
                }
            }
        } else {
            defaultTodayWidgets()
        }

        val parsedItems = items.map { item ->
            val singleWidget = enumOrNull<WidgetType>(item.widgetType)
            val parsedStack = item.widgetStack.orEmpty()
                .mapNotNull { enumOrNull<WidgetType>(it) }
                .distinct()
            val folderPkgs = item.folderPackages.orEmpty()
            val awId = item.appWidgetId?.takeIf { it >= 0 }
            val hasOwn = if (parsedStack.isNotEmpty()) WidgetType.OWN in parsedStack else singleWidget == WidgetType.OWN
            HomeItem(
                id = item.id.ifBlank { UUID.randomUUID().toString() },
                page = item.page,
                col = item.col,
                row = item.row,
                packageName = item.packageName,
                label = item.label,
                widgetType = parsedStack.firstOrNull() ?: singleWidget,
                widgetStack = if (parsedStack.size > 1) parsedStack else emptyList(),
                folderPackages = folderPkgs,
                appWidgetId = awId,
                customColSpan = item.customColSpan?.coerceIn(1, 5),
                customRowSpan = item.customRowSpan?.coerceIn(1, TileGridEngine.GRID_ROWS),
                isCoverFolder = (item.isCoverFolder == true) && folderPkgs.isNotEmpty(),
                isFrameless = item.isFrameless == true,
                own = ownFor(hasOwn, item.own)
            )
        }

        val parsedDockFolders = buildMap {
            dockFolders.orEmpty().forEach { (fid, df) ->
                val pkgs = df.packages.filter { it.isNotBlank() }
                if (pkgs.isNotEmpty()) {
                    put(
                        fid,
                        DockFolder(
                            id = fid,
                            label = df.label.ifBlank { "Folder" },
                            packages = pkgs,
                            isCoverFolder = df.isCoverFolder
                        )
                    )
                }
            }
        }

        val parsedProfiles = focusProfiles.orEmpty().mapNotNull { p ->
            val pid = p.id.trim()
            val pname = p.name.trim()
            if (pid.isEmpty() || pname.isEmpty()) return@mapNotNull null
            FocusProfile(
                id = pid,
                name = pname,
                visiblePages = p.visiblePages.filter { it >= 0 }.distinct(),
                presetId = p.presetId?.takeIf { it.isNotBlank() },
                scheduleEnabled = p.scheduleEnabled,
                startHour = p.startHour.coerceIn(0, 23),
                endHour = p.endHour.coerceIn(0, 23)
            )
        }.takeIf { it.isNotEmpty() } ?: defaultFocusProfiles()

        val safeActiveProfileId = activeProfileId
            ?.takeIf { id -> parsedProfiles.any { it.id == id } }
            ?: parsedProfiles.first().id

        val parsedHabits = habits?.mapNotNull { h ->
            val t = h.title.trim()
            if (t.isEmpty()) null
            else {
                // Zapis sprzed licznika postępu (brak `target`): domyślne nawyki dostają gotowy cel.
                val preset = if (h.target == null) HabitProgress.defaultPresets[h.id] else null
                HabitProgress.sanitize(
                    HabitItem(
                        id = h.id.ifBlank { UUID.randomUUID().toString() },
                        title = t,
                        streak = h.streak,
                        lastCompletedDate = h.lastCompletedDate.orEmpty(),
                        target = preset?.target ?: h.target ?: 1,
                        step = preset?.step ?: h.step ?: 1,
                        unit = preset?.unit ?: h.unit.orEmpty(),
                        progress = h.progress ?: 0,
                        progressDate = h.progressDate.orEmpty()
                    )
                )
            }
        } ?: defaultHabits()

        val parsedCountdowns = countdowns.mapNotNull { c ->
            val t = c.title.trim()
            val d = c.targetDateIso.trim()
            if (t.isEmpty() || d.isEmpty()) null
            else CountdownItem(
                id = c.id.ifBlank { UUID.randomUUID().toString() },
                title = t,
                targetDateIso = d
            )
        }

        val parsedContacts = quickContacts.mapNotNull { q ->
            val n = q.name.trim()
            val p = q.phone.trim()
            if (n.isEmpty() || p.isEmpty()) null
            else QuickContactEntry(
                id = q.id.ifBlank { UUID.randomUUID().toString() },
                name = n,
                phone = p
            )
        }

        return LauncherState(
            items = parsedItems,
            dockPackages = dock,
            pageCount = pageCount.coerceAtLeast(1),
            settings = safeSettings,
            usageCounts = usageCounts,
            checklist = parsedChecklist,
            hiddenFromHomePackages = hiddenFromHome.filter { it.isNotBlank() }.toSet(),
            todayWidgets = parsedTodayWidgets,
            lockedPackages = lockedPackages.filter { it.isNotBlank() }.toSet(),
            hiddenLockedPackages = hiddenLockedPackages.filter { it.isNotBlank() }.toSet(),
            hiddenAppPackages = hiddenAppPackages.filter { it.isNotBlank() }.toSet(),
            appCustomizations = parsedCustomizations,
            customPresets = parsedPresets,
            dockFolders = parsedDockFolders,
            focusProfiles = parsedProfiles,
            activeProfileId = safeActiveProfileId,
            autoProfileScheduleEnabled = autoProfileScheduleEnabled,
            ownLook = ownLook?.let(::presetFromDto),
            clockProfileId = clockProfileId?.takeIf { it == safeActiveProfileId },
            habits = parsedHabits,
            countdowns = parsedCountdowns,
            quickContacts = parsedContacts,
            stepGoal = stepGoal.coerceIn(1000, 50000),
            screenLimitMin = screenLimitMin.coerceIn(0, ScreenLimit.MOST),
            currencies = CurrencyList.clean(currencies),
            libraryCategoryOverrides = libraryCategoryOverrides.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() },
            libraryCategoryOrder = libraryCategoryOrder.filter { it.isNotBlank() }.distinct(),
            hiddenLibraryCategories = hiddenLibraryCategories.filter { it.isNotBlank() }.toSet(),
            libraryAppOrder = cleanAppOrder(libraryAppOrder)
        )
    }

    private fun cleanAppOrder(order: Map<String, List<String>>): Map<String, List<String>> =
        order.mapValues { (_, packages) -> packages.filter { it.isNotBlank() }.distinct() }
            .filter { (id, packages) -> id.isNotBlank() && packages.isNotEmpty() }
}

@Serializable
private data class LauncherStateDto(
    val schemaVersion: Int = 1,
    val backupFormat: String? = null,
    val exportedAt: Long? = null,
    val pageCount: Int = 2,
    val dock: List<String> = emptyList(),
    val dockFolders: Map<String, DockFolderDto>? = null,
    val activeProfileId: String? = null,
    val autoProfileScheduleEnabled: Boolean = false,
    val focusProfiles: List<FocusProfileDto>? = null,
    val stepGoal: Int = 8000,
    val screenLimitMin: Int = 0,
    val currencies: List<String> = emptyList(),
    val habits: List<HabitDto>? = null,
    val countdowns: List<CountdownDto> = emptyList(),
    val quickContacts: List<QuickContactDto> = emptyList(),
    val settings: LauncherSettingsDto? = null,
    val usageCounts: Map<String, Int> = emptyMap(),
    val checklist: List<ChecklistItemDto> = emptyList(),
    val hiddenFromHome: List<String> = emptyList(),
    val lockedPackages: List<String> = emptyList(),
    val hiddenLockedPackages: List<String> = emptyList(),
    val hiddenAppPackages: List<String> = emptyList(),
    val appCustomizations: Map<String, AppCustomizationDto> = emptyMap(),
    val customPresets: List<AppearancePresetDto> = emptyList(),
    val ownLook: AppearancePresetDto? = null,
    val clockProfileId: String? = null,
    val todayWidgets: List<JsonElement>? = null,
    val libraryCategoryOverrides: Map<String, String> = emptyMap(),
    val libraryCategoryOrder: List<String> = emptyList(),
    val hiddenLibraryCategories: List<String> = emptyList(),
    val libraryAppOrder: Map<String, List<String>> = emptyMap(),
    val items: List<HomeItemDto> = emptyList()
)

@Serializable
private data class DockFolderDto(
    val label: String = "Folder",
    val isCoverFolder: Boolean = false,
    val packages: List<String> = emptyList()
)

@Serializable
private data class FocusProfileDto(
    val id: String = "",
    val name: String = "",
    val visiblePages: List<Int> = emptyList(),
    val presetId: String? = null,
    val scheduleEnabled: Boolean = false,
    val startHour: Int = 8,
    val endHour: Int = 16
)

@Serializable
private data class HabitDto(
    val id: String = "",
    val title: String = "",
    val streak: Int = 0,
    val lastCompletedDate: String? = null,
    val target: Int? = null,
    val step: Int? = null,
    val unit: String? = null,
    val progress: Int? = null,
    val progressDate: String? = null
)

@Serializable
private data class CountdownDto(
    val id: String = "",
    val title: String = "",
    val targetDateIso: String = ""
)

@Serializable
private data class QuickContactDto(
    val id: String = "",
    val name: String = "",
    val phone: String = ""
)

@Serializable
private data class ChecklistItemDto(
    val id: String = "",
    val text: String = "",
    val isDone: Boolean = false,
    val dueDay: String? = null,
    val dueMinute: Int? = null
)

@Serializable
private data class AppCustomizationDto(
    val label: String? = null,
    val pack: String? = null,
    val drawable: String? = null,
    val iconFile: String? = null,
    val swipeUp: String? = null
)

@Serializable
private data class AppearancePresetDto(
    val id: String = "",
    val name: String = "",
    val iconStyle: String = "COLOR",
    val tintHue: Float = 210f,
    val tintStrength: Float = 0.78f,
    val tintFollowWallpaper: Boolean = false,
    val iconShape: String = "SQUIRCLE",
    val depth3DMode: String = "STRONG",
    val glassDarkness: Float = 0.24f,
    val glassFrost: Float = 0.22f,
    val prismGlassEnabled: Boolean = true,
    val adaptiveWallpaperTint: Boolean = true,
    val iconScale: Float = 1.0f,
    val iconPackPackage: String? = null,
    val liquidLensEnabled: Boolean? = null
)

@Serializable
private data class LauncherSettingsDto(
    val glassDarkness: Float = 0.24f,
    val glassFrost: Float = 0.22f,
    val gridCols: Int = 4,
    val showLabels: Boolean = true,
    val iconStyle: String = "COLOR",
    val tintHue: Float = 210f,
    val tintStrength: Float = 0.78f,
    val tintFollowWallpaper: Boolean = false,
    val iconShape: String = "SQUIRCLE",
    val iconScale: Float = 1.0f,
    val iconPackPackage: String? = null,
    val depth3DMode: String = "STRONG",
    val prismGlassEnabled: Boolean = true,
    val adaptiveWallpaperTint: Boolean = true,
    @JsonNames("spotlightAutoLaunch") val searchAutoLaunch: Boolean = true,
    val newAppsToLibraryOnly: Boolean = false,
    val swipeUpAction: String = "SEARCH",
    val swipeDownAction: String = "NOTIFICATIONS",
    val smartStackEnabled: Boolean = true,
    val photoWidgetAutoRotate: Boolean = true,
    val photoWidgetSeconds: Int = PhotoPace.DEFAULT,
    val photoWidgetFolder: String? = null,
    val photoWidgetFiles: List<String>? = null,
    val weatherCity: String = "Warszawa",
    val weatherLat: Double = 52.2297,
    val weatherLon: Double = 21.0122,
    val temperatureUnit: String = "AUTO",
    val hideNavigationBar: Boolean = false,
    val autoGpsWeather: Boolean = true,
    val smartSuggestionsEnabled: Boolean = true,
    val liquidIslandEnabled: Boolean = true,
    val liquidIslandMessages: Boolean = true,
    val marqueeTextEnabled: Boolean = true,
    val lightOnBatterySaver: Boolean = false,
    val themeStyle: String = "GLASS",
    val themeIconsEnabled: Boolean = true,
    @JsonNames("materialDynamicColor") val paletteFromWallpaper: Boolean = true,
    @JsonNames("materialCardRadius") val paletteCardRadius: Float = 28f,
    val liquidLensEnabled: Boolean = true,
    val wallpaperLensEnabled: Boolean = false,
    /** False w zapisie sprzed 6.16.0: suwak znaczył wtedy ilość mleka, więc szkło nad zdjęciem startuje od czystego. */
    val clearGlass: Boolean = false,
    @JsonNames("iosBlurEnabled") val classicBlurEnabled: Boolean = true,
    val cardOpacity: Float? = null,
    /** Pole sprzed 5.3.0, tylko do odczytu. */
    @JsonNames("iosCardOpacity") val oldCardOpacity: Float? = null,
    val appearance: String? = null,
    val homeMotion: String = "CALM",
    val wallpaperDepth: String = "STILL",
    val weatherOnToday: Boolean = true,
    val clockFace: String = "PLAIN",
    val photoChange: String = "DROP",
    /** Pole z 5.2.0: „DARK” zapisywało się tam samo, bez wyboru użytkownika, więc czytamy tylko „LIGHT”. */
    val themeMode: String? = null
)

@Serializable
private data class TodayWidgetDto(
    val id: String = "",
    val builtInType: String? = null,
    val appWidgetId: Int? = null,
    val appWidgetLabel: String = "",
    val colSpan: Int? = null,
    val rowSpan: Int? = null,
    val own: OwnWidgetDto? = null
)

@Serializable
private data class OwnWidgetDto(
    val blocks: List<WidgetBlockDto> = emptyList(),
    val water: String? = null
)

@Serializable
private data class WidgetBlockDto(
    val kind: String = "",
    val size: String? = null,
    val text: String? = null
)

@Serializable
private data class HomeItemDto(
    val id: String = "",
    val page: Int = 0,
    val col: Int = 0,
    val row: Int = 0,
    val label: String = "",
    val packageName: String? = null,
    val widgetType: String? = null,
    val widgetStack: List<String>? = null,
    val folderPackages: List<String>? = null,
    val isCoverFolder: Boolean? = null,
    val isFrameless: Boolean? = null,
    val appWidgetId: Int? = null,
    val customColSpan: Int? = null,
    val customRowSpan: Int? = null,
    val own: OwnWidgetDto? = null
)
