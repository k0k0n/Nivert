package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Przegląd stron pulpitu z miniaturami (wydzielony ze StartScreen.kt).

@Composable
internal fun PageOverviewDialog(
    state: LauncherState,
    appsByPackage: Map<String, AppInfo>,
    activeHomePage: Int,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit,
    onSwapPages: (Int, Int) -> Unit,
    onDeletePage: (Int) -> Unit,
    onClearPage: (Int) -> Unit
) {
    val pageCount = state.pageCount.coerceAtLeast(1)
    val surface = rememberWindowSurface(settings, densityBoost = 0.05f)

    WindowFrame(onDismiss, PaddingValues(horizontal = 16.dp, vertical = 18.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .windowGlass(30.dp, settings, surface)
                .keepsTaps()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.home_screen_pages),
                        color = LiquidColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = str(R.string.tap_a_thumbnail_to_go_there),
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 11.sp
                    )
                }
                CloseCircle(onDismiss)
            }

            Spacer(modifier = Modifier.height(14.dp))

            val totalTiles = pageCount + 1
            val rowsCount = (totalTiles + 1) / 2
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                repeat(rowsCount) { rowIdx ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        for (colOffset in 0..1) {
                            val idx = rowIdx * 2 + colOffset
                            if (idx < pageCount) {
                                val pageItems = remember(state.items, idx) {
                                    state.items.filter { it.page == idx }
                                }
                                PageThumbnailCard(
                                    pageIndex = idx,
                                    pageCount = pageCount,
                                    isActive = idx == activeHomePage,
                                    pageItems = pageItems,
                                    appsByPackage = appsByPackage,
                                    settings = settings,
                                    onSelect = { onSelectPage(idx) },
                                    onMoveLeft = if (idx > 0) {
                                        { onSwapPages(idx, idx - 1) }
                                    } else {
                                        null
                                    },
                                    onMoveRight = if (idx < pageCount - 1) {
                                        { onSwapPages(idx, idx + 1) }
                                    } else {
                                        null
                                    },
                                    onDelete = if (pageCount > 1) {
                                        { onDeletePage(idx) }
                                    } else {
                                        null
                                    },
                                    onClear = { onClearPage(idx) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else if (idx == pageCount) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(0.62f)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(LiquidColors.ink(alpha = 0.08f))
                                        .border(1.1.dp, LiquidColors.inkLine(alpha = 0.34f), RoundedCornerShape(22.dp))
                                        .clickable { onAddPage() }
                                        .padding(12.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(LiquidColors.ink(alpha = 0.16f))
                                            .border(1.dp, LiquidColors.inkLine(alpha = 0.48f), CircleShape)
                                    ) {
                                        LiquidIcon(LiquidIconKind.PLUS, size = 18.dp)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = str(R.string.new_page),
                                        color = LiquidColors.Ink,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            DialogActionTile(
                text = str(R.string.done),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PageThumbnailCard(
    pageIndex: Int,
    pageCount: Int,
    isActive: Boolean,
    pageItems: List<HomeItem>,
    appsByPackage: Map<String, AppInfo>,
    settings: LauncherSettings,
    onSelect: () -> Unit,
    onMoveLeft: (() -> Unit)?,
    onMoveRight: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(22.dp)
    val cols = settings.gridCols.coerceIn(4, 5)
    val rows = TileGridEngine.GRID_ROWS
    val iconShape = settings.iconShape.toComposeShape()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.62f)
                .clip(cardShape)
                .background(Color(0xFF0C111B).copy(alpha = 0.62f))
                .border(
                    width = if (isActive) 2.dp else 1.dp,
                    color = if (isActive) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.30f),
                    shape = cardShape
                )
                .clickable { onSelect() }
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                val cellW = maxWidth / cols
                val cellH = maxHeight / rows
                pageItems.forEach { item ->
                    val spanCols = minOf(item.colSpan, cols)
                    val spanRows = minOf(item.rowSpan, rows)
                    val xOff = cellW * item.col.coerceIn(0, (cols - spanCols).coerceAtLeast(0))
                    val yOff = cellH * item.row.coerceIn(0, (rows - spanRows).coerceAtLeast(0))
                    val w = cellW * spanCols
                    val h = cellH * spanRows

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .offset(x = xOff, y = yOff)
                            .size(width = w, height = h)
                            .padding(2.dp)
                    ) {
                        when {
                            item.isWidget -> {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(Color.White.copy(alpha = 0.22f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                                ) {
                                    val shortBadge = when {
                                        item.isWidgetStack -> str(R.string.stack, item.effectiveWidgets.size)
                                        item.isNativeWidget -> item.label.take(7).ifBlank { str(R.string.widget) }
                                        else -> when (item.primaryWidget) {
                                            WidgetType.CLOCK_WIDE, WidgetType.CLOCK_ANALOG_SMALL -> str(R.string.clock)
                                            WidgetType.AT_A_GLANCE_SLIM -> str(R.string.bar)
                                            WidgetType.DAY_ARC_WIDE -> str(R.string.day_arc)
                                            WidgetType.WEATHER_SMALL, WidgetType.WEATHER_WIDE, WidgetType.WEATHER_LARGE -> str(R.string.weather)
                                            WidgetType.MUSIC_SMALL, WidgetType.MUSIC_WIDE -> str(R.string.music)
                                            WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE -> str(R.string.photos)
                                            WidgetType.CALENDAR_SMALL, WidgetType.CALENDAR_WIDE, WidgetType.CALENDAR_MONTH_LARGE -> str(R.string.calend)
                                            WidgetType.NOTES_SMALL, WidgetType.NOTES_WIDE -> str(R.string.list)
                                            WidgetType.TIMER_SMALL, WidgetType.TIMER_WIDE -> str(R.string.time_2)
                                            WidgetType.CONTROLS_SMALL -> str(R.string.shortcuts)
                                            WidgetType.BATTERY_SMALL, WidgetType.BLUETOOTH_BATTERY_WIDE -> str(R.string.battery)
                                            WidgetType.STEPS_SMALL, WidgetType.STEPS_WIDE -> str(R.string.steps_2)
                                            WidgetType.HABITS_COUNTDOWN_SMALL, WidgetType.HABITS_COUNTDOWN_WIDE -> str(R.string.habits)
                                            WidgetType.CURRENCY_SMALL, WidgetType.CURRENCY_WIDE -> str(R.string.rates)
                                            WidgetType.SYSTEM_MONITOR_SMALL, WidgetType.SYSTEM_MONITOR_WIDE -> "System"
                                            WidgetType.QUICK_CONTACTS_WIDE -> str(R.string.contacts_2)
                                            WidgetType.CALCULATOR_WIDE -> str(R.string.calc)
                                            WidgetType.SCREEN_TIME_WIDE -> str(R.string.screen)
                                            WidgetType.LOCATION_COMPASS_WIDE -> str(R.string.compass)
                                            WidgetType.NOTIFICATIONS_WIDE -> str(R.string.notif_2)
                                            WidgetType.OWN -> str(R.string.own_widget)
                                            null -> str(R.string.widget)
                                        }
                                    }
                                    Text(
                                        text = shortBadge,
                                        color = Color.White.copy(alpha = 0.90f),
                                        fontSize = 7.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                            item.isFolder -> {
                                Box(
                                    modifier = Modifier
                                        .size(minOf(w, h) * 0.78f)
                                        .clip(iconShape)
                                        .background(Color.White.copy(alpha = 0.28f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.65f), iconShape)
                                )
                            }
                            else -> {
                                val app = item.packageName?.let { appsByPackage[it] }
                                if (app != null) {
                                    LiquidIconSquircle(
                                        app = app,
                                        fallbackLabel = app.label,
                                        size = (minOf(w, h) * 0.78f).coerceAtLeast(12.dp),
                                        settings = settings,
                                        showBadge = false,
                                        lightweight = true
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(minOf(w, h) * 0.72f)
                                            .clip(iconShape)
                                            .background(Color.White.copy(alpha = 0.36f))
                                    )
                                }
                            }
                        }
                    }
                }

                if (pageItems.isEmpty()) {
                    Text(
                        text = str(R.string.empty),
                        color = Color.White.copy(alpha = 0.42f),
                        fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isActive) Color.White else Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "${pageIndex + 1}",
                    color = if (isActive) Color.Black else Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (onDelete != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF28181D).copy(alpha = 0.88f))
                        .border(0.8.dp, LiquidColors.Danger.copy(alpha = 0.78f), CircleShape)
                        .clickable { onDelete() }
                        .semantics { contentDescription = str(R.string.remove_page_3, pageIndex + 1) }
                ) {
                    LiquidIcon(
                        kind = LiquidIconKind.CLOSE,
                        size = 12.dp,
                        tint = LiquidColors.adapt(LiquidColors.Danger, Color(0xFFFF8A95)),
                        strokeWidthDp = 2.dp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (onMoveLeft != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .border(0.7.dp, LiquidColors.inkLine(alpha = 0.34f), CircleShape)
                        .clickable { onMoveLeft() }
                ) {
                    Text(text = "←", color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LiquidColors.ink(alpha = 0.12f))
                    .border(0.7.dp, LiquidColors.inkLine(alpha = 0.28f), RoundedCornerShape(50))
                    .clickable { onClear() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = str(R.string.clear),
                    color = LiquidColors.ink(alpha = 0.84f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (onMoveRight != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.14f))
                        .border(0.7.dp, LiquidColors.inkLine(alpha = 0.34f), CircleShape)
                        .clickable { onMoveRight() }
                ) {
                    Text(text = "→", color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
