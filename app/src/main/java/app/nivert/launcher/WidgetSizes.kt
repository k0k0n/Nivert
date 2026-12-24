package app.nivert.launcher

// Rozmiar widżetu wybrany palcem: każda szerokość i wysokość, jaka mieści się na stronie.

/** Poniżej tej części zwykłej wielkości napisy byłyby za małe, więc karta zmienia się w mniejszą odmianę albo stoi. */
internal const val LEAST_SCALE = 0.75f
private const val MOST_SCALE = 2f

/** Odmiany tego samego widżetu. Rozciągana karta sama wybiera taką, która najlepiej wypełnia miejsce. */
private val SIZE_FAMILIES = listOf(
    listOf(WidgetType.CLOCK_ANALOG_SMALL, WidgetType.CLOCK_WIDE),
    listOf(WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE),
    listOf(WidgetType.WEATHER_SMALL, WidgetType.WEATHER_WIDE, WidgetType.WEATHER_LARGE),
    listOf(WidgetType.MUSIC_SMALL, WidgetType.MUSIC_WIDE),
    listOf(WidgetType.NOTES_SMALL, WidgetType.NOTES_WIDE),
    listOf(WidgetType.CALENDAR_SMALL, WidgetType.CALENDAR_WIDE, WidgetType.CALENDAR_MONTH_LARGE),
    listOf(WidgetType.TIMER_SMALL, WidgetType.TIMER_WIDE),
    listOf(WidgetType.STEPS_SMALL, WidgetType.STEPS_WIDE),
    listOf(WidgetType.HABITS_COUNTDOWN_SMALL, WidgetType.HABITS_COUNTDOWN_WIDE),
    listOf(WidgetType.CURRENCY_SMALL, WidgetType.CURRENCY_WIDE),
    listOf(WidgetType.SYSTEM_MONITOR_SMALL, WidgetType.SYSTEM_MONITOR_WIDE)
)

/** Ile razy pole [cols]×[rows] jest większe od tego, na które widżet narysowano. Liczy się ciaśniejszy bok. */
private fun WidgetType.scaleOn(cols: Int, rows: Int): Float = minOf(cols.toFloat() / colSpan, rows.toFloat() / rowSpan)

/** Odmiana na pole [cols]×[rows] albo null, gdy żadna się w nim nie zmieści. */
internal fun WidgetType.varietyOn(cols: Int, rows: Int): WidgetType? {
    val family = SIZE_FAMILIES.firstOrNull { this in it } ?: listOf(this)
    fun area(type: WidgetType) = type.colSpan * type.rowSpan
    val whole = family.filter { it.scaleOn(cols, rows) >= 1f }.maxByOrNull(::area)
    val holds = scaleOn(cols, rows) >= LEAST_SCALE
    return when {
        whole != null && (!holds || area(whole) > area(this)) -> whole
        holds -> this
        else -> family.filter { it.scaleOn(cols, rows) >= LEAST_SCALE }.maxByOrNull(::area)
    }
}

/** Ta sama karta na polu [cols]×[rows] albo null, gdy jej zawartość by się nie zmieściła. */
internal fun HomeItem.sized(cols: Int, rows: Int): HomeItem? {
    if (!isWidget || cols < 1 || rows < 1) return null
    if (isNativeWidget) return copy(customColSpan = cols, customRowSpan = rows)
    if (isWidgetStack) return copy(customColSpan = cols, customRowSpan = rows).takeIf { effectiveWidgets.all { it.scaleOn(cols, rows) >= LEAST_SCALE } }
    val type = primaryWidget?.varietyOn(cols, rows) ?: return null
    if (type == WidgetType.OWN && cols < type.colSpan) return null
    val isPlain = type.colSpan == cols && type.rowSpan == rows
    return copy(
        widgetType = type,
        widgetStack = emptyList(),
        customColSpan = cols.takeUnless { isPlain },
        customRowSpan = rows.takeUnless { isPlain }
    )
}

/** O ile większe są napisy i ikony w karcie. Sama szerokość albo sama wysokość daje tylko więcej miejsca. */
internal fun HomeItem.contentScale(gridCols: Int): Float =
    if (customColSpan == null || !isBuiltInWidget) 1f
    // Własny widżet sam układa klocki do rozmiaru, więc niczego nie powiększa.
    else (effectiveWidgets.filter { it != WidgetType.OWN }.minOfOrNull { type ->
        // Na węższej siatce karta i tak jest przycięta do jej szerokości.
        minOf(minOf(colSpan, gridCols).toFloat() / minOf(type.colSpan, gridCols), rowSpan.toFloat() / type.rowSpan)
    } ?: 1f).coerceIn(LEAST_SCALE, MOST_SCALE)

internal fun HomeItem.contentRoom(gridCols: Int): Float =
    if (customRowSpan == null || !isBuiltInWidget) 1f
    else (rowSpan.toFloat() / effectiveWidgets.maxOf { it.rowSpan } / contentScale(gridCols)).coerceAtLeast(1f)

/** Pola siatki zajęte przez kartę. */
internal data class CellBox(val col: Int, val row: Int, val cols: Int, val rows: Int) {
    fun fits(gridCols: Int) = col >= 0 && row >= 0 && cols > 0 && rows > 0 &&
        col + cols <= gridCols && row + rows <= TileGridEngine.GRID_ROWS
}

internal fun HomeItem.cells(gridCols: Int) = CellBox(col, row, minOf(colSpan, gridCols), rowSpan)

internal object WidgetSizes {
    /**
     * Strona po rozciągnięciu karty na [to]. Kto stał na jej drodze, przechodzi na najbliższe wolne miejsce.
     * Null, gdy brakuje miejsca na stronie albo karta nie może być tak mała.
     */
    fun onPage(items: List<HomeItem>, itemId: String, to: CellBox, gridCols: Int): List<HomeItem>? {
        val card = items.find { it.id == itemId } ?: return null
        val sized = card.sized(to.cols, to.rows)?.copy(col = to.col, row = to.row) ?: return null
        if (!to.fits(gridCols)) return null
        val placed = mutableListOf(sized)
        val pushed = mutableListOf<HomeItem>()
        for (other in items) {
            if (other.id == itemId) continue
            if (TileGridEngine.canPlace(placed, other.col, other.row, other.colSpan, other.rowSpan, gridCols)) placed += other else pushed += other
        }
        // Duże najpierw, bo małym łatwiej znaleźć miejsce.
        for (other in pushed.sortedWith(compareBy({ -it.colSpan * it.rowSpan }, { it.row }, { it.col }))) {
            val free = TileGridEngine.findFreePositionOnPage(placed, other.colSpan, other.rowSpan, gridCols) ?: return null
            placed += other.copy(col = free.first, row = free.second)
        }
        val order = items.withIndex().associate { it.value.id to it.index }
        return placed.sortedBy { order[it.id] }
    }

    fun resize(state: LauncherState, itemId: String, to: CellBox): LauncherState {
        val page = state.items.find { it.id == itemId }?.page ?: return state
        val (here, elsewhere) = state.items.partition { it.page == page }
        val sized = onPage(here, itemId, to, state.settings.gridCols.coerceIn(4, 5)) ?: return state
        return state.copy(items = elsewhere + sized)
    }

    /** Karty zajmujące całą szerokość zajmują ją dalej, gdy siatka zyskała kolumnę. Nowa kolumna jest pusta, więc zawsze się zmieszczą. */
    fun widenFull(items: List<HomeItem>, before: Int, after: Int): List<HomeItem> = items.map { item ->
        if (after <= before || !item.isWidget || item.colSpan < before) item
        else item.sized(after, item.rowSpan) ?: item
    }
}
