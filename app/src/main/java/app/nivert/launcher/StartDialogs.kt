package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Dialogi ekranu głównego: wybór widżetu, edycja kafelka, wybór aplikacji do Docku, akcje strony.

@Composable
internal fun WidgetPickerDialog(
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSelectWidget: (WidgetType) -> Unit,
    onSelectNativeWidget: (InstalledAppWidgetInfo, NativeWidgetSize) -> Unit
) {
    var showNativeTab by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    val surface = rememberWindowSurface(settings)

    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 16.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .windowGlass(28.dp, settings, surface)
                .keepsTaps()
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Text(
                    text = str(R.string.add_widget),
                    color = LiquidColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                CloseCircle(onDismiss)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp)
            ) {
                listOf(false to "Nivert (${PICKABLE_WIDGETS.size})", true to str(R.string.from_apps)).forEach { (isNative, label) ->
                    val selected = showNativeTab == isNative
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) LiquidColors.ink(alpha = 0.26f)
                                else LiquidColors.ink(alpha = 0.08f)
                            )
                            .border(
                                width = if (selected) 1.1.dp else 0.75.dp,
                                color = if (selected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.24f),
                                shape = RoundedCornerShape(50)
                            )
                            .clickable { showNativeTab = isNative }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            color = LiquidColors.Ink,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(LiquidColors.ink(alpha = 0.16f))
            )

            if (!showNativeTab) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(PICKABLE_WIDGETS, key = { it.name }) { widget ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(LiquidColors.ink(alpha = 0.10f))
                                .border(0.9.dp, LiquidColors.inkLine(alpha = 0.32f), RoundedCornerShape(18.dp))
                                .clickable { onSelectWidget(widget) }
                                .padding(horizontal = 14.dp, vertical = 11.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = widget.title,
                                    color = LiquidColors.Ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = widget.subtitle,
                                    color = LiquidColors.ink(alpha = 0.65f),
                                    fontSize = 11.sp
                                )
                            }
                            LiquidIcon(LiquidIconKind.PLUS, size = 16.dp)
                        }
                    }
                }
            } else {
                InstalledAppWidgetsListPanel(
                    onPickNativeWidget = onSelectNativeWidget,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

/** Kreator jest na samej górze, bo z listy gotowych łatwo by zginął. */
private val PICKABLE_WIDGETS = listOf(WidgetType.OWN) + OFFERED_WIDGETS

@Composable
internal fun ItemEditDialog(
    item: HomeItem,
    pageCount: Int,
    settings: LauncherSettings,
    existingFolders: List<HomeItem>,
    onDismiss: () -> Unit,
    onMoveToPage: (Int) -> Unit,
    onResizeNativeWidget: ((NativeWidgetSize) -> Unit)?,
    onEditBlocks: (() -> Unit)? = null,
    hasCalendarAccess: Boolean = false,
    onClockFace: ((ClockFace) -> Unit)? = null,
    onPhotoChange: ((PhotoChange) -> Unit)? = null,
    onToggleFrameless: (() -> Unit)? = null,
    onAddWidgetToStack: ((WidgetType) -> Unit)?,
    onRemoveWidgetFromStack: ((WidgetType) -> Unit)?,
    onPromoteWidgetInStack: ((WidgetType) -> Unit)?,
    onSplitWidgetStack: (() -> Unit)?,
    onCreateFolderWithApp: (() -> Unit)?,
    onAddAppToFolder: ((String) -> Unit)?,
    onOpenFolderEditor: (() -> Unit)?,
    onDissolveFolder: (() -> Unit)?,
    onPinToDock: (() -> Unit)?,
    onRemoveWidget: (() -> Unit)?,
    onRemoveAppFromHome: (() -> Unit)?,
    onUninstallApp: (() -> Unit)?
) {
    val shape = RoundedCornerShape(26.dp)
    val surface = rememberWindowSurface(settings)
    val title = when {
        item.isNativeWidget -> item.label.ifBlank { str(R.string.app_widget) }
        item.isWidgetStack -> str(R.string.widget_stack, item.effectiveWidgets.size)
        item.primaryWidget != null -> item.primaryWidget!!.title
        else -> folderTitle(item.label)
    }

    WindowFrame(onDismiss, PaddingValues(horizontal = 22.dp, vertical = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(26.dp, settings, surface)
                .keepsTaps()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(
                text = title,
                color = LiquidColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = str(R.string.page_of, item.page + 1, pageCount),
                color = LiquidColors.ink(alpha = 0.62f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (item.page > 0) {
                    DialogActionTile(
                        text = str(R.string.page_2, item.page),
                        onClick = { onMoveToPage(item.page - 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
                DialogActionTile(
                    text = str(R.string.page_3, item.page + 2),
                    onClick = { onMoveToPage(item.page + 1) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (item.isNativeWidget && onResizeNativeWidget != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = str(R.string.widget_size),
                    color = LiquidColors.ink(alpha = 0.55f),
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    NativeWidgetSize.entries.forEach { sizeOpt ->
                        val selected = item.colSpan == sizeOpt.colSpan && item.rowSpan == sizeOpt.rowSpan
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) LiquidColors.ink(alpha = 0.28f)
                                    else LiquidColors.ink(alpha = 0.10f)
                                )
                                .border(
                                    width = if (selected) 1.2.dp else 0.8.dp,
                                    color = if (selected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.28f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onResizeNativeWidget(sizeOpt) }
                                .padding(vertical = 9.dp)
                        ) {
                            Text(
                                text = sizeOpt.label,
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (onEditBlocks != null) {
                Spacer(modifier = Modifier.height(8.dp))
                DialogActionTile(text = str(R.string.edit_blocks), onClick = onEditBlocks, modifier = Modifier.fillMaxWidth())
            }

            if (onClockFace != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(str(R.string.clock_face), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                ClockFacePicker(settings.clockFace, settings.weatherLat < 0.0, hasCalendarAccess, onClockFace)
            }

            if (onPhotoChange != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(str(R.string.photo_change), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                PhotoChangePicker(settings, onPhotoChange)
            }

            if (item.isBuiltInWidget && onToggleFrameless != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LiquidColors.ink(alpha = 0.08f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = str(R.string.frameless_mode),
                            color = LiquidColors.Ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = str(R.string.removes_the_background_and_frame_the),
                            color = LiquidColors.ink(alpha = 0.60f),
                            fontSize = 10.sp
                        )
                    }
                    GlassSwitch(
                        checked = item.isFrameless,
                        onCheckedChange = { onToggleFrameless() }
                    )
                }
            }

            if (item.isBuiltInWidget && item.primaryWidget != null) {
                val primary = item.primaryWidget!!
                val currentWidgets = item.effectiveWidgets
                val compatibleToAdd = OFFERED_WIDGETS.filter { item.stacksWith(it) && it !in currentWidgets }

                if (currentWidgets.size > 1) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = str(R.string.in_this_stack_3d_carousel),
                        color = LiquidColors.ink(alpha = 0.55f),
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    currentWidgets.forEachIndexed { idx, wType ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(LiquidColors.ink(alpha = 0.10f))
                                .border(0.8.dp, LiquidColors.inkLine(alpha = 0.25f), RoundedCornerShape(13.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = if (idx == 0) str(R.string.main, wType.title) else wType.title,
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (idx > 0 && onPromoteWidgetInStack != null) {
                                    LiquidIcon(
                                        kind = LiquidIconKind.ARROW_UP,
                                        size = 17.dp,
                                        tint = LiquidColors.Ink,
                                        strokeWidthDp = 2.dp,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(LiquidColors.ink(alpha = 0.16f))
                                            .clickable { onPromoteWidgetInStack(wType) }
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                if (onRemoveWidgetFromStack != null) {
                                    LiquidIcon(
                                        kind = LiquidIconKind.CLOSE,
                                        size = 15.dp,
                                        tint = LiquidColors.Danger,
                                        strokeWidthDp = 2.dp,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(LiquidColors.ink(alpha = 0.12f))
                                            .clickable { onRemoveWidgetFromStack(wType) }
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (compatibleToAdd.isNotEmpty() && onAddWidgetToStack != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = str(R.string.add_to_stack, primary.colSpan, primary.rowSpan),
                        color = LiquidColors.ink(alpha = 0.55f),
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    compatibleToAdd.forEach { candidate ->
                        Spacer(modifier = Modifier.height(4.dp))
                        DialogActionTile(
                            text = "＋ ${candidate.title}",
                            onClick = { onAddWidgetToStack(candidate) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (onSplitWidgetStack != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    DialogActionTile(
                        text = str(R.string.split_stack_into_separate_widgets),
                        onClick = onSplitWidgetStack,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (onCreateFolderWithApp != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DialogActionTile(
                    text = str(R.string.create_new_folder),
                    onClick = onCreateFolderWithApp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (onAddAppToFolder != null && existingFolders.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                existingFolders.take(3).forEach { folder ->
                    Spacer(modifier = Modifier.height(6.dp))
                    DialogActionTile(
                        text = str(R.string.add_to, folderTitle(folder.label)),
                        onClick = { onAddAppToFolder(folder.id) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (onOpenFolderEditor != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DialogActionTile(
                    text = str(R.string.open_and_edit_folder),
                    onClick = onOpenFolderEditor,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (onDissolveFolder != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DialogActionTile(
                    text = str(R.string.dissolve_folder_take_apps_out),
                    onClick = onDissolveFolder,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (onPinToDock != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DialogActionTile(
                    text = str(R.string.pin_to_dock),
                    onClick = onPinToDock,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (onRemoveWidget != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DangerActionTile(
                    text = if (item.isWidgetStack) str(R.string.remove_the_whole_widget_stack) else str(R.string.remove_widget),
                    onClick = onRemoveWidget
                )
            }

            if (onRemoveAppFromHome != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DialogActionTile(
                    text = str(R.string.remove_from_home_screen),
                    onClick = onRemoveAppFromHome,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (onUninstallApp != null) {
                Spacer(modifier = Modifier.height(10.dp))
                DangerActionTile(text = removalLabel(item.packageName), onClick = onUninstallApp)
            }
        }
    }
}

@Composable
internal fun DockAppPickerDialog(
    apps: List<AppInfo>,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSelectApp: (AppInfo) -> Unit
) {
    val surface = rememberWindowSurface(settings)

    WindowFrame(onDismiss, PaddingValues(horizontal = 22.dp, vertical = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(26.dp, settings, surface)
                .keepsTaps()
                .padding(18.dp)
        ) {
            Text(
                text = str(R.string.add_to_dock),
                color = LiquidColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                items(apps, key = { it.packageName }) { app ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectApp(app) }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                    ) {
                        LiquidIconSquircle(
                            app = app,
                            fallbackLabel = app.label,
                            size = 38.dp,
                            settings = settings,
                            showBadge = false
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = app.label,
                            color = LiquidColors.Ink,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DialogActionTile(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(LiquidColors.ink(alpha = 0.14f))
            .border(0.9.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(15.dp))
            .clickable { onClick() }
            .padding(vertical = 11.dp, horizontal = 8.dp)
    ) {
        Text(
            text = text,
            color = LiquidColors.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DangerActionTile(
    text: String,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(Color(0xFFE81123).copy(alpha = 0.28f))
            .border(1.dp, LiquidColors.DangerStrong.copy(alpha = 0.65f), RoundedCornerShape(15.dp))
            .clickable { onClick() }
            .padding(vertical = 11.dp)
    ) {
        Text(
            text = text,
            color = LiquidColors.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
