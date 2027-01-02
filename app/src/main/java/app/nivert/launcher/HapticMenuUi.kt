package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Menu kontekstowe długiego przytrzymania (wydzielone z AppListScreen.kt).

data class HapticMenuConfig(
    val title: String,
    val subtitle: String,
    val app: AppInfo? = null,
    val folderApps: List<AppInfo> = emptyList(),
    val isWidget: Boolean = false,
    val shortcuts: List<AppShortcutItem> = emptyList(),
    val notificationPreviews: List<NotificationPreviewItem> = emptyList(),
    val settings: LauncherSettings,
    val anchorBounds: Rect? = null,
    val onPrimaryActionLabel: String? = null,
    val primaryActionIcon: LiquidIconKind = LiquidIconKind.SPARKLES,
    val onResizeLabel: String? = null,
    /** Null = zwykłe „Edytuj widżet” albo „Edytuj folder”. */
    val editItemLabel: String? = null,
    val onMoveToCategoryLabel: String? = null,
    val editModeLabel: String = str(R.string.edit_home_screen),
    val onDockToggleLabel: String? = null,
    val onLockToggleLabel: String? = null,
    val onHideToggleLabel: String? = null,
    /** Ukrycie bez blokady („Ukryj” / „Pokaż”). */
    val onHideOnlyLabel: String? = null,
    val hideOnlyIcon: LiquidIconKind = LiquidIconKind.EYE_OFF,
    val onRemoveFromHomeLabel: String? = null,
    val onDangerLabel: String? = null,
    /** Pozycje na górze listy. */
    val extraRows: List<HapticMenuExtra> = emptyList()
)

data class HapticMenuExtra(val label: String, val icon: LiquidIconKind, val onClick: () -> Unit)

data class HapticMenuActions(
    val onDismiss: () -> Unit,
    val onLaunchShortcut: (AppShortcutItem) -> Unit = {},
    val onOpenFromNotification: (() -> Unit)? = null,
    val onEnterEditMode: (() -> Unit)? = null,
    val onOpenSettings: (() -> Unit)? = null,
    val onOpenDetails: (() -> Unit)? = null,
    val onCustomizeApp: (() -> Unit)? = null,
    val onEditItemOptions: (() -> Unit)? = null,
    val onPrimaryAction: (() -> Unit)? = null,
    val onResize: (() -> Unit)? = null,
    val onMoveToCategory: (() -> Unit)? = null,
    val onDockToggle: (() -> Unit)? = null,
    val onLockToggle: (() -> Unit)? = null,
    val onHideToggle: (() -> Unit)? = null,
    val onHideOnly: (() -> Unit)? = null,
    val onRemoveFromHome: (() -> Unit)? = null,
    val onDangerAction: (() -> Unit)? = null
)

@Composable
fun HapticTouchMenuDialog(
    config: HapticMenuConfig,
    actions: HapticMenuActions
) {
    val title = config.title
    val subtitle = config.subtitle
    val app = config.app
    val folderApps = config.folderApps
    val isWidget = config.isWidget
    val shortcuts = config.shortcuts
    val notificationPreviews = config.notificationPreviews
    val settings = config.settings
    val anchorBounds = config.anchorBounds
    val onPrimaryActionLabel = config.onPrimaryActionLabel
    val onDockToggleLabel = config.onDockToggleLabel
    val onLockToggleLabel = config.onLockToggleLabel
    val onHideToggleLabel = config.onHideToggleLabel
    val onRemoveFromHomeLabel = config.onRemoveFromHomeLabel
    val onDangerLabel = config.onDangerLabel

    val onDismiss = actions.onDismiss
    val onLaunchShortcut = actions.onLaunchShortcut
    val onOpenFromNotification = actions.onOpenFromNotification
    val onEnterEditMode = actions.onEnterEditMode
    val onOpenSettings = actions.onOpenSettings
    val onOpenDetails = actions.onOpenDetails
    val onCustomizeApp = actions.onCustomizeApp
    val onEditItemOptions = actions.onEditItemOptions
    val onPrimaryAction = actions.onPrimaryAction
    val onDockToggle = actions.onDockToggle
    val onLockToggle = actions.onLockToggle
    val onHideToggle = actions.onHideToggle
    val onRemoveFromHome = actions.onRemoveFromHome
    val onDangerAction = actions.onDangerAction
    val density = LocalDensity.current
    val glassPalette = LocalGlassPalette.current
    val flatRadius = when {
        glassPalette.tonal != null -> 20.dp
        glassPalette.classic != null -> 14.dp
        else -> null
    }
    val surface = rememberWindowSurface(settings)
    val rim = remember(settings.prismGlassEnabled, glassPalette) { glassPalette.prismaticRimBrush(settings.prismGlassEnabled) }
    val flow = rememberMenuFlow(config)
    val menu = remember { Any() }
    if (flow != null) WindowPaneEffect(menu) { flow.glass() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .silentClick(onDismiss)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        val menuWidth = minOf(screenW - 28.dp, 296.dp)
        val sidePad = 14.dp

        val placeAbove = if (anchorBounds != null) {
            with(density) { anchorBounds.center.y.toDp() } > screenH * 0.50f
        } else {
            false
        }
        val anchorStartDp = if (anchorBounds != null) {
            val centerXDp = with(density) { anchorBounds.center.x.toDp() }
            (centerXDp - menuWidth / 2f).coerceIn(sidePad, (screenW - menuWidth - sidePad).coerceAtLeast(sidePad))
        } else {
            ((screenW - menuWidth) / 2f).coerceAtLeast(sidePad)
        }
        val topAnchorDp = if (anchorBounds != null && !placeAbove) {
            val iconTopDp = with(density) { anchorBounds.top.toDp() }
            (iconTopDp - 12.dp).coerceIn(10.dp, (screenH * 0.34f).coerceAtLeast(10.dp))
        } else {
            16.dp
        }
        val bottomAnchorDp = if (anchorBounds != null && placeAbove) {
            val iconBotDp = with(density) { anchorBounds.bottom.toDp() }
            val distFromBottom = (screenH - iconBotDp).coerceAtLeast(0.dp)
            (distFromBottom + 8.dp).coerceIn(14.dp, (screenH * 0.30f).coerceAtLeast(14.dp))
        } else {
            16.dp
        }

        val anchorAlignment = when {
            anchorBounds == null -> Alignment.Center
            placeAbove -> Alignment.BottomStart
            else -> Alignment.TopStart
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(anchorAlignment)
                .then(
                    if (anchorBounds == null) {
                        Modifier.width(menuWidth)
                    } else if (placeAbove) {
                        Modifier
                            .padding(start = anchorStartDp, bottom = bottomAnchorDp, top = 12.dp)
                            .width(menuWidth)
                    } else {
                        Modifier
                            .padding(start = anchorStartDp, top = topAnchorDp, bottom = 12.dp)
                            .width(menuWidth)
                    }
                )
                .heightIn(max = screenH * 0.78f)
                .then(flow?.modifier(rim) ?: Modifier)
                .keepsTaps()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowGlass(flatRadius ?: 24.dp, settings, surface, owner = menu, within = { flow?.visible() }) { flow?.settled ?: 1f }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(modifier = flow?.iconModifier ?: Modifier) { when {
                    folderApps.isNotEmpty() -> {
                        LiquidFolderSquircle(
                            apps = folderApps,
                            size = 48.dp,
                            settings = settings,
                            showBadge = false
                        )
                    }
                    app != null -> {
                        LiquidIconSquircle(
                            app = app,
                            fallbackLabel = title,
                            size = 48.dp,
                            settings = settings,
                            showBadge = false
                        )
                    }
                    isWidget -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.ink(alpha = 0.15f))
                                .border(1.dp, LiquidColors.inkLine(alpha = 0.45f), RoundedCornerShape(14.dp))
                        ) {
                            LiquidIcon(LiquidIconKind.WIDGET_GRID, size = 22.dp)
                        }
                    }
                } }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = LiquidColors.Ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            color = LiquidColors.ink(alpha = 0.65f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(flow?.listModifier ?: Modifier)
                    .windowGlass(flatRadius ?: 26.dp, settings, surface, owner = menu, within = { flow?.visible() }) { flow?.settled ?: 1f }
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = if (glassPalette.classic != null) 0.dp else 6.dp)
            ) {
                if (notificationPreviews.isNotEmpty()) {
                    Text(
                        text = str(R.string.notifications, notificationPreviews.size),
                        color = LiquidColors.AccentLight.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                    notificationPreviews.forEach { notif ->
                        val minsAgo = ((System.currentTimeMillis() - notif.postTime) / 60_000L).coerceAtLeast(0L)
                        val timeLabel = when {
                            minsAgo < 1L -> str(R.string.now)
                            minsAgo < 60L -> str(R.string.min_2, minsAgo)
                            else -> str(R.string.h, minsAgo / 60L)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.ink(alpha = 0.10f))
                                .border(0.7.dp, LiquidColors.inkLine(alpha = 0.22f), RoundedCornerShape(14.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenFromNotification?.invoke()
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = notif.title.ifBlank { title },
                                    color = LiquidColors.Ink,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = timeLabel,
                                    color = LiquidColors.ink(alpha = 0.56f),
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                            if (notif.text.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = notif.text,
                                    color = LiquidColors.ink(alpha = 0.82f),
                                    fontSize = 11.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    MenuSectionSeparator(verticalPadding = 5.dp)
                }

                if (shortcuts.isNotEmpty()) {
                    Text(
                        text = str(R.string.app_shortcuts),
                        color = LiquidColors.ink(alpha = 0.48f),
                        fontSize = 10.sp,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                    shortcuts.forEach { sc ->
                        HapticMenuRow(
                            label = sc.label,
                            trailing = LiquidIconKind.ARROW_UP,
                            trailingRotation = 45f,
                            onClick = {
                                onDismiss()
                                onLaunchShortcut(sc)
                            }
                        )
                    }
                    MenuSectionSeparator(verticalPadding = 4.dp)
                }

                config.extraRows.forEach { row ->
                    HapticMenuRow(
                        label = row.label,
                        trailing = row.icon,
                        onClick = {
                            onDismiss()
                            row.onClick()
                        }
                    )
                }

                if (onEditItemOptions != null) {
                    HapticMenuRow(
                        label = config.editItemLabel ?: if (isWidget) str(R.string.edit_widget) else str(R.string.edit_folder),
                        trailing = LiquidIconKind.PENCIL,
                        onClick = {
                            onDismiss()
                            onEditItemOptions()
                        }
                    )
                }

                if (onPrimaryActionLabel != null && onPrimaryAction != null) {
                    HapticMenuRow(
                        label = onPrimaryActionLabel,
                        trailing = config.primaryActionIcon,
                        onClick = {
                            onDismiss()
                            onPrimaryAction()
                        }
                    )
                }

                if (config.onResizeLabel != null && actions.onResize != null) {
                    HapticMenuRow(
                        label = config.onResizeLabel,
                        trailing = LiquidIconKind.RESIZE,
                        onClick = {
                            // Menu zostaje zamknięte, a widżet od razu zmienia rozmiar (kolejny krok cyklu).
                            onDismiss()
                            actions.onResize.invoke()
                        }
                    )
                }

                if (config.onMoveToCategoryLabel != null && actions.onMoveToCategory != null) {
                    HapticMenuRow(
                        label = config.onMoveToCategoryLabel,
                        trailing = LiquidIconKind.FOLDER,
                        onClick = {
                            onDismiss()
                            actions.onMoveToCategory.invoke()
                        }
                    )
                }

                if (onEnterEditMode != null) {
                    HapticMenuRow(
                        label = config.editModeLabel,
                        trailing = LiquidIconKind.WIDGET_GRID,
                        onClick = {
                            onDismiss()
                            onEnterEditMode()
                        }
                    )
                }

                if (onOpenSettings != null) {
                    HapticMenuRow(
                        label = str(R.string.nivert_settings),
                        trailing = LiquidIconKind.SETTINGS,
                        onClick = {
                            onDismiss()
                            onOpenSettings()
                        }
                    )
                }

                if (onDockToggleLabel != null && onDockToggle != null) {
                    HapticMenuRow(
                        label = onDockToggleLabel,
                        trailing = LiquidIconKind.PIN,
                        onClick = {
                            onDismiss()
                            onDockToggle()
                        }
                    )
                }

                if (onCustomizeApp != null) {
                    HapticMenuRow(
                        label = str(R.string.edit_name_and_icon),
                        trailing = LiquidIconKind.PENCIL,
                        onClick = {
                            onDismiss()
                            onCustomizeApp()
                        }
                    )
                }

                if (onOpenDetails != null) {
                    HapticMenuRow(
                        label = str(R.string.app_info),
                        trailing = LiquidIconKind.INFO,
                        onClick = {
                            onDismiss()
                            onOpenDetails()
                        }
                    )
                }

                val hasPrivacySection = (onLockToggleLabel != null && onLockToggle != null) ||
                    (onHideToggleLabel != null && onHideToggle != null) ||
                    (config.onHideOnlyLabel != null && actions.onHideOnly != null)
                if (hasPrivacySection) {
                    MenuSectionSeparator(verticalPadding = 4.dp)
                }

                if (config.onHideOnlyLabel != null && actions.onHideOnly != null) {
                    HapticMenuRow(
                        label = config.onHideOnlyLabel,
                        trailing = config.hideOnlyIcon,
                        onClick = {
                            onDismiss()
                            actions.onHideOnly.invoke()
                        }
                    )
                }

                if (onLockToggleLabel != null && onLockToggle != null) {
                    HapticMenuRow(
                        label = onLockToggleLabel,
                        trailing = LiquidIconKind.PERSON,
                        tint = LiquidColors.AccentLight,
                        onClick = {
                            onDismiss()
                            onLockToggle()
                        }
                    )
                }

                if (onHideToggleLabel != null && onHideToggle != null) {
                    HapticMenuRow(
                        label = onHideToggleLabel,
                        trailing = LiquidIconKind.LOCK,
                        tint = LiquidColors.Lavender,
                        onClick = {
                            onDismiss()
                            onHideToggle()
                        }
                    )
                }

                val hasRemovalSection = (onRemoveFromHomeLabel != null && onRemoveFromHome != null) ||
                    (onDangerLabel != null && onDangerAction != null)
                if (hasRemovalSection) {
                    MenuSectionSeparator(verticalPadding = 4.dp)
                }

                if (onRemoveFromHomeLabel != null && onRemoveFromHome != null) {
                    HapticMenuRow(
                        label = onRemoveFromHomeLabel,
                        trailing = LiquidIconKind.MINUS,
                        tint = LiquidColors.Warning,
                        onClick = {
                            onDismiss()
                            onRemoveFromHome()
                        }
                    )
                }

                if (onDangerLabel != null && onDangerAction != null) {
                    HapticMenuRow(
                        label = onDangerLabel,
                        trailing = LiquidIconKind.TRASH,
                        tint = LiquidColors.Danger,
                        onClick = {
                            onDismiss()
                            onDangerAction()
                        }
                    )
                }
            }
        }
    }
}

/** Granica sekcji. W motywie „Klasyczny” linię ma każdy wiersz, a „Paleta” rozdziela samym odstępem. */
@Composable
private fun MenuSectionSeparator(verticalPadding: Dp) {
    if (ActiveTheme.classic != null) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = verticalPadding)
            .height(0.7.dp)
            .background(if (ActiveTheme.tonal != null) Color.Transparent else LiquidColors.ink(alpha = 0.16f))
    )
}

@Composable
private fun HapticMenuRow(
    label: String,
    trailing: LiquidIconKind,
    tint: Color = LiquidColors.Ink,
    trailingRotation: Float = 0f,
    onClick: () -> Unit
) {
    val tonal = ActiveTheme.tonal
    if (tonal != null) {
        // Paleta: ikona po lewej, w kolorze akcentu (chyba że wiersz ma własny kolor).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .arrivesInMenu()
                .clickable { onClick() }
                .padding(horizontal = 18.dp, vertical = 13.dp)
        ) {
            LiquidIcon(
                kind = trailing,
                size = 20.dp,
                tint = if (tint == LiquidColors.Ink) tonal.primary else tint,
                modifier = Modifier.rotate(trailingRotation)
            )
            Text(
                text = label,
                color = if (tint == LiquidColors.Ink) tonal.onSurface else tint,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }
    val classic = ActiveTheme.classic
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .arrivesInMenu()
            .then(if (classic != null) Modifier.rowSeparator(classic.separator) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 13.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // Te same rysowane ikony co w ustawieniach i widżetach (zamiast znaków tekstowych).
        LiquidIcon(
            kind = trailing,
            size = 18.dp,
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier
                .padding(start = 12.dp)
                .rotate(trailingRotation)
        )
    }
}
