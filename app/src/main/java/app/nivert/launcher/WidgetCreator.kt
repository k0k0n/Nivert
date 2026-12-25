package app.nivert.launcher

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlin.math.roundToInt

// Kreator widżetów: podgląd karty na górze, a pod nim klocki, woda i rozmiar.

/** Co składa Kreator: nowy widżet albo klocki tego, który już stoi. */
internal sealed interface CreatorTarget {
    data class New(val place: NativeWidgetDestination) : CreatorTarget
    data class OnHome(val itemId: String) : CreatorTarget
    data class OnToday(val entryId: String) : CreatorTarget
}

@Composable
internal fun StartStage.WidgetCreatorWindow() {
    var shown by remember { mutableStateOf<CreatorTarget?>(null) }
    LaunchedEffect(widgetCreator) { if (widgetCreator != null) shown = widgetCreator }
    AnimatedVisibility(visible = widgetCreator != null, enter = sheetEnter, exit = sheetExit) {
        val target = widgetCreator ?: shown ?: return@AnimatedVisibility
        val item = (target as? CreatorTarget.OnHome)?.let { on -> state.items.find { it.id == on.itemId } }
        val entry = (target as? CreatorTarget.OnToday)?.let { on -> state.todayWidgets.find { it.id == on.entryId } }
        val onToday = target is CreatorTarget.OnToday || (target as? CreatorTarget.New)?.place == NativeWidgetDestination.TODAY
        val full = if (onToday) 4 else settings.gridCols.coerceIn(4, 5)
        SwipeDownToDismissContainer(isVisible = widgetCreator != null, onDismiss = { widgetCreator = null }) {
            WidgetCreatorDialog(
                start = item?.own ?: entry?.own ?: OwnWidget.START,
                isNew = target is CreatorTarget.New,
                sizes = when {
                    item != null -> listOf(item.colSpan to item.rowSpan)
                    entry != null -> listOf(entry.colSpan to entry.rowSpan)
                    else -> listOf(2 to 2, full to 1, full to 2, full to 4)
                },
                sizeOf = { cols, rows -> if (onToday) todayCardSize(cols, rows) else homeCardSize(cols, rows) },
                isFrameless = item?.isFrameless == true,
                settings = settings,
                extras = rememberWidgetExtras(),
                hasNotificationAccess = rememberNotificationAccess(),
                doneLabel = str(if (target !is CreatorTarget.New) R.string.save else if (onToday) R.string.add_to_today_page else R.string.add_to_home_screen),
                onDismiss = { widgetCreator = null },
                onDone = { own, cols, rows ->
                    keepOwnWidget(target, own, cols, rows)
                    widgetCreator = null
                }
            )
        }
    }
}

private fun StartStage.keepOwnWidget(target: CreatorTarget, own: OwnWidget, cols: Int, rows: Int) {
    when (target) {
        is CreatorTarget.OnHome -> updateState(state.copy(items = state.items.map { if (it.id == target.itemId) it.copy(own = own) else it }))
        is CreatorTarget.OnToday -> updateState(state.copy(todayWidgets = state.todayWidgets.map { if (it.id == target.entryId) it.copy(own = own) else it }))
        is CreatorTarget.New -> if (target.place == NativeWidgetDestination.TODAY) {
            updateState(state.copy(todayWidgets = state.todayWidgets + TodayWidgetEntry(UUID.randomUUID().toString(), WidgetType.OWN, colSpan = cols, rowSpan = rows, own = own)))
            LiquidToast.show(context, str(R.string.added_to_the_today_page, WidgetType.OWN.title), Toast.LENGTH_SHORT)
        } else {
            val page = currentHomePageIndex()
            val item = HomeItem(id = UUID.randomUUID().toString(), page = page, col = 0, row = 0, widgetType = WidgetType.OWN, customColSpan = cols, customRowSpan = rows, own = own)
            val updated = TileGridEngine.addItem(state, item, preferredPage = page)
            updateState(updated)
            goToHomePage(updated.items.find { it.id == item.id }?.page ?: page)
        }
    }
}

/** Taka karta, jaka stanie na pulpicie, żeby w podglądzie nic się potem nie przestawiło. */
@Composable
private fun StartStage.homeCardSize(cols: Int, rows: Int): DpSize {
    val density = LocalDensity.current
    val grid = dockDrag.grid
    val columns = settings.gridCols.coerceIn(4, 5)
    val screen = LocalConfiguration.current
    val gap = 10.dp
    // Przed pierwszym pokazaniem pulpitu siatka nie jest jeszcze zmierzona.
    val stepX = if (grid != null) with(density) { grid.stepX.toDp() } else (screen.screenWidthDp.dp - 32.dp + gap) / columns
    val stepY = if (dockDrag.calmStepY > 0f) with(density) { dockDrag.calmStepY.toDp() } else (screen.screenHeightDp.dp - 190.dp) / TileGridEngine.GRID_ROWS
    return DpSize(stepX * cols - gap, stepY * rows - gap - 4.dp)
}

@Composable
private fun todayCardSize(cols: Int, rows: Int): DpSize {
    val full = LocalConfiguration.current.screenWidthDp.dp - 32.dp
    return DpSize(if (cols <= 2 && rows <= 2) (full - 12.dp) / 2 else full, if (rows <= 1) 78.dp else if (rows >= 4) 344.dp else 166.dp)
}

@Composable
private fun WidgetCreatorDialog(
    start: OwnWidget,
    isNew: Boolean,
    sizes: List<Pair<Int, Int>>,
    sizeOf: @Composable (cols: Int, rows: Int) -> DpSize,
    isFrameless: Boolean,
    settings: LauncherSettings,
    extras: WidgetExtras,
    hasNotificationAccess: Boolean,
    doneLabel: String,
    onDismiss: () -> Unit,
    onDone: (OwnWidget, cols: Int, rows: Int) -> Unit
) {
    var own by remember { mutableStateOf(start) }
    var sizeAt by remember { mutableStateOf(sizes.size / 2) }
    val (cols, rows) = sizes[sizeAt.coerceIn(sizes.indices)]
    val card = sizeOf(cols, rows)
    val haptics = rememberLiquidHaptics()
    val editing = remember {
        BlockEditing(onLift = haptics::tap) { kind, on ->
            own = own.moved(kind, on)
            haptics.segment()
        }
    }
    val fitting = remember(own.blocks, card) { BlockLayout.place(own.blocks, (card.width - CARD_PADDING * 2).value, (card.height - CARD_PADDING * 2).value).keys }
    val surface = rememberWindowSurface(settings)

    WindowFrame(onDismiss, PaddingValues(horizontal = 16.dp, vertical = 10.dp), aboveKeyboard = true) {
        BoxWithConstraints(Modifier.fillMaxSize().silentClick { editing.chosen = null }) {
            val stage = (maxHeight * 0.34f).coerceAtMost(300.dp)
            val panel = maxHeight * 0.70f
            Column(verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().weight(1f, fill = true)) {
                    Box(Modifier.fittedInto(card, stage)) {
                        // Bez szkła pulpit pod oknem jest ostry i jego napisy mieszałyby się z klockami.
                        if (ActiveTheme.isFlat) Box(Modifier.size(card.width, card.height).background(surface.copy(alpha = 1f), RoundedCornerShape(widgetCornerRadius(WidgetType.OWN))))
                        Preview(own, card, isFrameless, settings, extras, hasNotificationAccess, editing)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .heightIn(max = panel)
                        .windowGlass(28.dp, settings, surface, clear = false)
                        .keepsTaps()
                        .padding(vertical = 14.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                    ) {
                        Text(str(R.string.widget_creator), color = LiquidColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        CloseCircle(onDismiss)
                    }
                    ChosenBlock(own, editing, isCrowded = fitting.size < own.blocks.size, onChange = { own = it })
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp)
                    ) {
                        if (sizes.size > 1) {
                            Header(str(R.string.size_header), first = true)
                            GlassSegments(sizes.map { "${it.first}×${it.second}" }, sizeAt, onSelect = { sizeAt = it })
                        }
                        Header(str(R.string.blocks_header), first = sizes.size <= 1)
                        ChipRow {
                            for (kind in BlockKind.entries) {
                                val on = kind in own
                                CardChip(kind.title, on, dim = on && kind !in fitting) {
                                    haptics.toggle(!on)
                                    own = if (on) own.without(kind) else own.with(kind)
                                    editing.chosen = kind.takeIf { !on }
                                }
                            }
                        }
                        val screenTime by ScreenTimeHub.data.collectAsStateWithLifecycle()
                        if (BlockKind.SCREEN_TIME in own && !screenTime.isSystemExact) {
                            val context = LocalContext.current
                            Text(
                                text = str(R.string.screen_time_is_estimated),
                                color = LiquidColors.Ink, fontSize = 12.sp, lineHeight = 16.sp,
                                modifier = Modifier
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LiquidColors.ink(alpha = 0.10f))
                                    .clickable { ScreenTimeHub.openUsageAccessSettings(context) }
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                            )
                        }
                        Header(str(R.string.water_header))
                        ChipRow {
                            CardChip(str(R.string.none), own.water == null) { own = own.copy(water = null) }
                            for (water in WaterOf.entries) CardChip(water.title, own.water == water) {
                                haptics.toggle(true)
                                own = own.copy(water = water)
                            }
                        }
                        if (isNew) {
                            Header(str(R.string.sets_header))
                            ChipRow {
                                for (set in BlockSet.entries) CardChip(set.title, own == set.widget) {
                                    haptics.toggle(true)
                                    editing.chosen = null
                                    own = set.widget
                                }
                            }
                        }
                    }
                    WideButton(doneLabel, Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp), strong = true, enabled = own.blocks.isNotEmpty()) { onDone(own, cols, rows) }
                }
            }
        }
    }
}

/** Odstęp treści od brzegu karty, taki sam jak w WidgetCard. */
private val CARD_PADDING = 14.dp

/** Prawdziwa karta o rozmiarze z pulpitu, pomniejszona w całości, jeśli nie mieści się nad oknem. */
@Composable
private fun Preview(own: OwnWidget, card: DpSize, isFrameless: Boolean, settings: LauncherSettings, extras: WidgetExtras, hasNotificationAccess: Boolean, editing: BlockEditing) {
    val notifications by NotificationHub.notifications.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalBlockEditing provides editing) {
        WidgetCard(
            widgetType = WidgetType.OWN,
            own = own,
            settings = settings,
            liveDataMap = notifications,
            hasNotificationAccess = hasNotificationAccess,
            widgetExtras = extras,
            isEditMode = true,
            isHighlighted = false,
            onLaunchApp = {},
            onOpenNotificationSettings = {},
            onRefreshWeather = {},
            onEnterEditMode = {},
            isFrameless = isFrameless,
            showEditBorder = isFrameless,
            modifier = Modifier.size(card.width, card.height)
        )
    }
    if (own.blocks.isEmpty()) Box(contentAlignment = Alignment.Center, modifier = Modifier.size(card.width, card.height)) {
        Text(str(R.string.creator_empty), color = LiquidColors.ink(alpha = 0.80f), fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

private fun Modifier.fittedInto(card: DpSize, high: Dp): Modifier = layout { measurable, constraints ->
    val w = card.width.roundToPx()
    val h = card.height.roundToPx()
    val room = minOf(high.toPx(), if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else Float.MAX_VALUE)
    val scale = minOf(constraints.maxWidth.toFloat() / w, room / h, 1f).coerceAtLeast(0.1f)
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout((w * scale).roundToInt(), (h * scale).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

/** Wielkość zaznaczonego klocka i usuwanie go. Bez zaznaczenia stoi tu podpowiedź, więc okno nie zmienia wysokości. */
@Composable
private fun ChosenBlock(own: OwnWidget, editing: BlockEditing, isCrowded: Boolean, onChange: (OwnWidget) -> Unit) {
    val block = editing.chosen?.let { own[it] }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
        Crossfade(block != null, animationSpec = tween(140), label = "chosenBlock") { chosen ->
            Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxWidth().height(40.dp)) {
                val shown = block ?: remember { editing.chosen?.let { own[it] } }
                if (chosen && shown != null) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.weight(1f)) {
                        GlassSegments(
                            listOf(str(R.string.block_small), str(R.string.block_wide), str(R.string.block_main)),
                            shown.size.ordinal,
                            onSelect = { onChange(own.sized(shown.kind, BlockSize.entries[it])) }
                        )
                    }
                    val remove = str(R.string.remove_block)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(LiquidColors.ink(alpha = 0.10f))
                            .clickable {
                                onChange(own.without(shown.kind))
                                editing.chosen = null
                            }
                            .semantics { contentDescription = remove }
                    ) { LiquidIcon(LiquidIconKind.TRASH, size = 16.dp) }
                } else Text(
                    text = str(if (isCrowded) R.string.no_room_for_block else R.string.creator_hint),
                    color = LiquidColors.ink(alpha = 0.70f),
                    fontSize = 13.sp,
                    lineHeight = 17.sp
                )
            }
        }
        AnimatedVisibility(visible = block?.kind == BlockKind.TEXT) {
            Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(LiquidColors.ink(alpha = 0.08f))) {
                SettingsTextFieldRow(
                    value = own[BlockKind.TEXT]?.text.orEmpty(),
                    onValueChange = { onChange(own.written(BlockKind.TEXT, it)) },
                    placeholder = str(R.string.your_text)
                )
            }
        }
    }
}

@Composable
private fun Header(text: String, first: Boolean = false) {
    Text(
        text = text,
        color = LiquidColors.ink(alpha = 0.60f),
        fontSize = 10.sp,
        letterSpacing = 1.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = if (first) 0.dp else 16.dp, bottom = 8.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) { content() }
}

/** [dim] = klocek jest wybrany, ale na karcie zabrakło dla niego miejsca. */
@Composable
internal fun CardChip(text: String, on: Boolean, dim: Boolean = false, onClick: () -> Unit) {
    Text(
        text = text,
        color = LiquidColors.ink(alpha = if (dim) 0.55f else if (on) 1f else 0.82f),
        fontSize = 13.sp,
        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(LiquidColors.ink(alpha = if (on) 0.30f else 0.08f))
            .clickable(onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 13.dp, vertical = 8.dp)
    )
}
