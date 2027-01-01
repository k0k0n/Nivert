package app.nivert.launcher

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Ustawienia: pulpit, gesty, wyszukiwarka, widżety i wyspa.

@Composable
internal fun HomeSettingsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val confirm = LocalSettingsConfirm.current
    val pageCount = dialogState.pageCount
    val current = dialogState.currentPageIndex + 1

    SettingsGroup {
        SettingsToggleRow(
            label = str(R.string.hide_navigation_bar),
            subtitle = str(R.string.full_screen),
            checked = settings.hideNavigationBar,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(hideNavigationBar = it)) }
        )
    }
    SettingsGroup(header = str(R.string.app_library), footer = str(R.string.newly_installed_apps_dont_clutter_the)) {
        SettingsToggleRow(
            label = str(R.string.new_apps_only_in_the_library),
            checked = settings.newAppsToLibraryOnly,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(newAppsToLibraryOnly = it)) }
        )
    }
    if (dialogState.hiddenFromHomeCount > 0) {
        SettingsGroup {
            SettingsActionRow(
                label = str(R.string.restore_home_screen_shortcuts, dialogState.hiddenFromHomeCount),
                onClick = {
                    actions.onRestoreHiddenApps()
                    actions.onDismiss()
                }
            )
        }
    }
    SettingsGroup(header = str(R.string.tidy_up_and_sort)) {
        SettingsActionRow(
            label = str(R.string.close_gaps),
            onClick = {
                actions.onCompactLayout()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.most_used_first),
            onClick = {
                actions.onSortByUsage()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.group_into_folders_by_topic),
            onClick = {
                actions.onGroupByCategory()
                actions.onDismiss()
            }
        )
        SettingsActionRow(
            label = str(R.string.sort_alphabetically_a_z),
            onClick = {
                actions.onSortAlphabetically()
                actions.onDismiss()
            }
        )
    }
    SettingsGroup(
        header = str(R.string.page_of, current, pageCount),
        footer = str(R.string.apps_removed_from_the_home_screen)
    ) {
        if (pageCount > 1) {
            SettingsActionRow(
                label = str(R.string.keep_only_page_1),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.keep_only_the_first_page),
                            message = strCount(R.plurals.removes_pages, pageCount - 1),
                            confirmLabel = str(R.string.keep_only_page_1)
                        ) {
                            actions.onKeepOnlyFirstPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
            SettingsActionRow(
                label = str(R.string.remove_current_page),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.remove_page, current),
                            confirmLabel = str(R.string.remove_page_2)
                        ) {
                            actions.onDeleteCurrentPage()
                            actions.onDismiss()
                        }
                    )
                }
            )
        }
        SettingsActionRow(
            label = str(R.string.clear_current_page),
            danger = true,
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = str(R.string.clear_page, current),
                        message = str(R.string.the_page_stays_its_icons_go),
                        confirmLabel = str(R.string.clear_page_2)
                    ) {
                        actions.onClearCurrentPage()
                        actions.onDismiss()
                    }
                )
            }
        )
    }
}

@Composable
internal fun FocusPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    SettingsGroup(
        footer = str(R.string.modes_explained),
        separatorInset = SettingsTokens.IconInset
    ) {
        dialogState.focusProfiles.forEach { profile ->
            SettingsModeRow(
                label = profile.title,
                subtitle = FocusProfileEngine.describe(profile, dialogState.pageCount, dialogState.customPresets),
                icon = FocusProfileEngine.icon(profile),
                selected = profile.id == dialogState.activeProfileId,
                onSelect = { actions.onSelectFocusProfile(profile.id) },
                onEdit = { actions.onEditFocusProfile(profile) }
            )
        }
    }
    val hasHours = dialogState.focusProfiles.any { it.scheduleEnabled }
    SettingsGroup(
        footer = if (hasHours) str(R.string.modes_after_hours) else str(R.string.modes_no_hours)
    ) {
        SettingsToggleRow(
            label = str(R.string.automatic_schedule),
            checked = dialogState.autoProfileScheduleEnabled,
            onCheckedChange = actions.onToggleAutoProfileSchedule
        )
    }
}

@Composable
internal fun GesturesPage(settings: LauncherSettings, onNavigate: (SettingsRoute) -> Unit) {
    SettingsGroup(footer = str(R.string.works_even_when_there_is_no)) {
        SettingsNavRow(label = str(R.string.swipe_up), value = settings.swipeUpAction.label, onClick = { onNavigate(SettingsRoute.SWIPE_UP) })
        SettingsNavRow(label = str(R.string.swipe_down), value = settings.swipeDownAction.label, onClick = { onNavigate(SettingsRoute.SWIPE_DOWN) })
        SettingsValueRow(label = str(R.string.hold_search), value = str(R.string.screen_menu))
    }
}

@Composable
internal fun GesturePage(selected: GestureAction, onSelect: (GestureAction) -> Unit) {
    SettingsGroup {
        GestureAction.entries.forEach { action ->
            SettingsCheckRow(label = action.label, selected = action == selected, onClick = { onSelect(action) })
        }
    }
}

@Composable
internal fun SearchPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(footer = str(R.string.opens_the_app_automatically_when_exactly)) {
        SettingsToggleRow(
            label = str(R.string.auto_launch),
            checked = settings.searchAutoLaunch,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(searchAutoLaunch = it)) }
        )
    }
    SettingsGroup {
        SettingsNavRow(
            label = str(R.string.contacts_in_search),
            value = if (dialogState.hasContactsAccess) str(R.string.on_2) else str(R.string.off),
            onClick = actions.onRequestContactsAccess
        )
    }

    val context = LocalContext.current
    val confirm = LocalSettingsConfirm.current
    val events by SmartSuggestionsHub.events.collectAsState()
    LaunchedEffect(Unit) { SmartSuggestionsHub.ensureLoaded(context) }

    SettingsGroup(
        header = str(R.string.smart_suggestions),
        footer = str(R.string.the_launcher_learns_what_you_use)
    ) {
        SettingsToggleRow(
            label = str(R.string.app_suggestions),
            checked = settings.smartSuggestionsEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartSuggestionsEnabled = it)) }
        )
        SettingsValueRow(label = str(R.string.remembered_launches), value = events.size.toString())
        SettingsActionRow(
            label = str(R.string.clear_suggestion_history),
            danger = true,
            enabled = events.isNotEmpty(),
            onClick = {
                confirm(
                    SettingsConfirmRequest(
                        title = str(R.string.clear_suggestion_history_2),
                        message = str(R.string.suggestions_will_start_learning_again_usage),
                        confirmLabel = str(R.string.clear_history)
                    ) {
                        SmartSuggestionsHub.clear(context)
                    }
                )
            }
        )
    }
}

@Composable
internal fun WidgetsPage(dialogState: SettingsDialogState, actions: SettingsDialogActions, onNavigate: (SettingsRoute) -> Unit) {
    val settings = dialogState.settings
    val inFolder by PhotoFolder.content.collectAsState()
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsPageRow(SettingsRoute.WEATHER, onNavigate, cityTitle(settings.weatherCity))
        SettingsPageRow(SettingsRoute.PHOTOS, onNavigate, photoSourceValue(settings, inFolder))
    }
    SettingsGroup(
        header = str(R.string.access),
        footer = str(R.string.notifications_power_the_music_and_notificati),
        separatorInset = SettingsTokens.IconInset
    ) {
        SettingsNavRow(
            label = str(R.string.notifications_and_music),
            icon = LiquidIconKind.BELL,
            iconColor = SettingsTokens.Red,
            value = if (dialogState.hasNotificationAccess) str(R.string.on_2) else str(R.string.off),
            onClick = actions.onOpenNotificationSettings
        )
        SettingsNavRow(
            label = str(R.string.calendar_2),
            icon = LiquidIconKind.CALENDAR,
            iconColor = SettingsTokens.Orange,
            value = if (dialogState.hasCalendarAccess) str(R.string.on_3) else str(R.string.off_2),
            onClick = actions.onRequestCalendarAccess
        )
    }
    SettingsGroup(header = str(R.string.clock_face), footer = str(R.string.clock_face_where)) {
        SettingsCustomRow { ClockFacePicker(settings.clockFace, settings.weatherLat < 0.0, dialogState.hasCalendarAccess, { actions.onUpdateSettings(settings.copy(clockFace = it)) }) }
    }
    SettingsGroup(
        header = str(R.string.adaptive_stack),
        footer = str(R.string.the_stack_brings_up_music_while) + "\n\n" + str(R.string.currency_data)
    ) {
        SettingsToggleRow(
            label = str(R.string.switch_by_context),
            checked = settings.smartStackEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(smartStackEnabled = it)) }
        )
    }
}

@Composable
internal fun WeatherPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    var cityInput by remember(settings.weatherCity) { mutableStateOf(cityTitle(settings.weatherCity)) }
    SettingsGroup(header = str(R.string.city), footer = str(R.string.weather_data_open_meteo)) {
        SettingsValueRow(label = str(R.string.current), value = cityTitle(settings.weatherCity))
        SettingsTextFieldRow(
            value = cityInput,
            onValueChange = { cityInput = it },
            placeholder = str(R.string.city_name),
            onDone = { actions.onSearchCity(cityInput) },
            trailing = {
                Text(
                    text = str(R.string.set),
                    color = SettingsTokens.Accent,
                    fontSize = SettingsTokens.LabelSize,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { actions.onSearchCity(cityInput) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        )
    }
    if (lensSupported()) {
        SettingsGroup(footer = str(R.string.weather_on_today_about)) {
            SettingsToggleRow(
                label = str(R.string.weather_on_today),
                checked = settings.weatherOnToday,
                onCheckedChange = { actions.onUpdateSettings(settings.copy(weatherOnToday = it)) }
            )
        }
    }
    SettingsGroup(header = str(R.string.units), footer = str(R.string.automatic_follows_your_phone)) {
        SettingsSegmentedRow(
            options = TemperatureUnit.entries.map { it.label },
            selectedIndex = settings.temperatureUnit.ordinal,
            onSelect = { index -> actions.onUpdateSettings(settings.copy(temperatureUnit = TemperatureUnit.entries[index])) }
        )
    }
    SettingsGroup(separatorInset = SettingsTokens.IconInset) {
        SettingsActionRow(
            label = str(R.string.detect_city_with_gps),
            icon = LiquidIconKind.PIN,
            iconColor = SettingsTokens.Blue,
            onClick = actions.onDetectGps
        )
        SettingsToggleRow(
            label = str(R.string.follow_my_location_automatically),
            icon = LiquidIconKind.COMPASS,
            iconColor = SettingsTokens.Teal,
            checked = settings.autoGpsWeather,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(autoGpsWeather = it)) }
        )
    }
}

/** Ile zdjęć ma ramka z tego źródła, które jest wybrane. Zanim folder się wczyta, stoi tu jego nazwa. */
internal fun photoSourceValue(settings: LauncherSettings, inFolder: PhotoFolder.Content?): String? {
    val folder = settings.photoWidgetFolder ?: return settings.photoWidgetFiles.size.takeIf { it > 0 }?.toString()
    return inFolder?.takeIf { it.tree == folder }?.files?.size?.toString() ?: PhotoFolder.name(folder).ifEmpty { null }
}

@Composable
internal fun PhotosPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val confirm = LocalSettingsConfirm.current
    val count = settings.photoWidgetFiles.size
    val folder = settings.photoWidgetFolder
    val inFolder by PhotoFolder.content.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(folder) { if (folder != null) PhotoFolder.refresh(context, folder) }

    SettingsGroup(footer = str(if (folder == null) R.string.album_or_folder_hint else R.string.folder_photos_hint)) {
        SettingsSegmentedRow(
            options = listOf(str(R.string.my_album), str(R.string.phone_folder)),
            selectedIndex = if (folder == null) 0 else 1,
            // Folder włącza się dopiero, gdy ktoś go wskaże w oknie systemu.
            onSelect = { if (it == 0) actions.onUseAlbum() else if (folder == null) actions.onPickPhotoFolder() }
        )
        if (folder != null) {
            val found = inFolder?.takeIf { it.tree == folder }?.files
            SettingsValueRow(
                label = PhotoFolder.name(folder).ifEmpty { str(R.string.phone_folder) },
                value = found?.let { strCount(R.plurals.photo_count, it.size) } ?: "…"
            )
            SettingsActionRow(label = str(R.string.change_folder), onClick = actions.onPickPhotoFolder)
        }
        SettingsToggleRow(
            label = str(R.string.change_photos_automatically),
            checked = settings.photoWidgetAutoRotate,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(photoWidgetAutoRotate = it)) }
        )
    }
    if (folder == null) SettingsGroup(
        header = str(R.string.album, count),
        footer = str(R.string.tap_a_photo_to_remove_it).takeIf { count > 0 }
    ) {
        if (count > 0) AlbumStrip(settings.photoWidgetFiles) { name ->
            confirm(
                SettingsConfirmRequest(
                    title = str(R.string.remove_this_photo),
                    message = str(R.string.only_from_the_frame),
                    confirmLabel = str(R.string.remove_photo),
                    onConfirm = { actions.onRemovePhoto(name) }
                )
            )
        }
        SettingsActionRow(
            label = if (count == 0) str(R.string.choose_photos) else str(R.string.add_more_photos),
            onClick = actions.onPickPhotoWidgetImages
        )
    }
    SettingsGroup(header = str(R.string.photo_change), footer = str(if (lensSupported()) R.string.photo_change_where else R.string.photo_change_where_simple)) {
        SettingsCustomRow { PhotoChangePicker(settings, { actions.onUpdateSettings(settings.copy(photoWidgetChange = it)) }) }
    }
    if (settings.photoWidgetAutoRotate) PhotoPaceGroup(settings.photoWidgetSeconds) {
        actions.onUpdateSettings(settings.copy(photoWidgetSeconds = it))
    }
    if (count > 0 && folder == null) {
        SettingsGroup {
            SettingsActionRow(
                label = str(R.string.clear_album),
                danger = true,
                onClick = {
                    confirm(
                        SettingsConfirmRequest(
                            title = str(R.string.clear_the_photo_widget_album),
                            message = strCount(R.plurals.removes_photos, count),
                            confirmLabel = str(R.string.clear_album),
                            onConfirm = actions.onClearPhotoWidgetAlbum
                        )
                    )
                }
            )
        }
    }
}

/** Cały album w jednym przewijanym rzędzie, od najnowszych. Miniatury wczytują się dopiero, gdy je widać. */
@Composable
private fun AlbumStrip(files: List<String>, onTap: (String) -> Unit) {
    val context = LocalContext.current
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
    ) {
        items(files.asReversed(), key = { it }) { name ->
            var thumb by remember(name) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(name) { thumb = PhotoWidgetHub.loadThumb(context, name) }
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LiquidColors.ink(alpha = 0.10f))
                    .clickable(onClickLabel = str(R.string.remove_photo)) { onTap(name) }
            ) {
                thumb?.let {
                    Image(it, str(R.string.photo_in_the_widget), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Gotowe czasy pod ręką, a „Własny” odsłania suwak od kilku sekund do godziny. */
@Composable
private fun PhotoPaceGroup(seconds: Int, onChange: (Int) -> Unit) {
    var custom by remember { mutableStateOf(seconds !in PhotoPace.PRESETS) }
    SettingsGroup(header = str(R.string.new_photo_every)) {
        SettingsSegmentedRow(
            options = PhotoPace.PRESETS.map(PhotoPace::text) + str(R.string.custom_time),
            selectedIndex = if (custom) PhotoPace.PRESETS.size else PhotoPace.PRESETS.indexOf(seconds),
            onSelect = { index ->
                custom = index == PhotoPace.PRESETS.size
                PhotoPace.PRESETS.getOrNull(index)?.let(onChange)
            }
        )
        if (custom) SettingsSliderRow(
            label = str(R.string.time_2),
            valueText = { PhotoPace.text(PhotoPace.STEPS[it.roundToInt()]) },
            value = PhotoPace.step(seconds).toFloat(),
            valueRange = 0f..PhotoPace.STEPS.lastIndex.toFloat(),
            onValueChange = { onChange(PhotoPace.STEPS[it.roundToInt()]) }
        )
    }
}

@Composable
internal fun IslandPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    SettingsGroup(
        footer = str(R.string.a_glass_pill_at_the_top)
    ) {
        SettingsToggleRow(
            label = str(R.string.island),
            checked = settings.liquidIslandEnabled,
            onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandEnabled = it)) }
        )
        if (settings.liquidIslandEnabled) {
            SettingsToggleRow(
                label = str(R.string.messages_on_the_island),
                checked = settings.liquidIslandMessages,
                onCheckedChange = { actions.onUpdateSettings(settings.copy(liquidIslandMessages = it)) }
            )
        }
        if (!dialogState.hasNotificationAccess) {
            SettingsNavRow(
                label = str(R.string.notification_access),
                value = str(R.string.off_2),
                onClick = actions.onOpenNotificationSettings
            )
        }
    }
}
