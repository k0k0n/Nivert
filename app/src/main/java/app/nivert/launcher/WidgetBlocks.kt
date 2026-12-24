package app.nivert.launcher

import androidx.annotation.StringRes
import kotlin.math.roundToInt

// Własny widżet: klocki, ich wielkość i układ na karcie. Bez rysowania.

/** Co pokazuje klocek. Nazwy trafiają do zapisu, więc zostają takie same. */
enum class BlockKind(@StringRes private val nameRes: Int, val usual: BlockSize = BlockSize.SMALL) {
    TIME(R.string.block_time, BlockSize.MAIN),
    DATE(R.string.block_date),
    WEATHER(R.string.weather),
    RAIN(R.string.block_rain),
    SUN(R.string.block_sun),
    WIND(R.string.wind),
    STEPS(R.string.steps_2),
    BATTERY(R.string.battery),
    HEADPHONES(R.string.block_headphones),
    EVENT(R.string.block_event, BlockSize.WIDE),
    TASKS(R.string.block_tasks),
    HABITS(R.string.habits),
    COUNTDOWN(R.string.block_countdown),
    ALARM(R.string.block_alarm),
    SCREEN_TIME(R.string.block_screen_time),
    MUSIC(R.string.music, BlockSize.WIDE),
    TEXT(R.string.block_text, BlockSize.WIDE);

    val title: String get() = str(nameRes)

    /** Zdanie, a nie liczba: ma mniejsze litery i potrzebuje szerokości. */
    val isWords: Boolean get() = this == EVENT || this == MUSIC || this == TEXT
}

enum class BlockSize { SMALL, WIDE, MAIN }

data class WidgetBlock(val kind: BlockKind, val size: BlockSize = kind.usual, val text: String = "")

/** Czego poziom pokazuje woda pod klockami. */
enum class WaterOf(@StringRes private val nameRes: Int) {
    BATTERY(R.string.battery),
    STEPS(R.string.steps_2),
    TASKS(R.string.block_tasks),
    HABITS(R.string.habits),
    DAY(R.string.water_day);

    val title: String get() = str(nameRes)
}

/** Widżet złożony w Kreatorze. Każdy klocek jest w nim najwyżej raz, a główny najwyżej jeden. */
data class OwnWidget(val blocks: List<WidgetBlock>, val water: WaterOf? = null) {
    private fun indexOf(kind: BlockKind) = blocks.indexOfFirst { it.kind == kind }

    operator fun contains(kind: BlockKind) = indexOf(kind) >= 0

    operator fun get(kind: BlockKind) = blocks.getOrNull(indexOf(kind))

    fun with(kind: BlockKind): OwnWidget = when {
        kind in this -> this
        // Drugi główny klocek nie wchodzi, więc nowy staje obok.
        kind.usual == BlockSize.MAIN && blocks.any { it.size == BlockSize.MAIN } -> copy(blocks = blocks + WidgetBlock(kind, BlockSize.SMALL))
        else -> copy(blocks = blocks + WidgetBlock(kind))
    }

    fun without(kind: BlockKind) = copy(blocks = blocks.filterNot { it.kind == kind })

    /** Nowy główny klocek zajmuje miejsce poprzedniego, a ten wraca do zwykłej wielkości. */
    fun sized(kind: BlockKind, size: BlockSize) = copy(
        blocks = blocks.map {
            when {
                it.kind == kind -> it.copy(size = size)
                size == BlockSize.MAIN && it.size == BlockSize.MAIN -> it.copy(size = it.kind.plainSize)
                else -> it
            }
        }
    )

    fun written(kind: BlockKind, text: String) = copy(blocks = blocks.map { if (it.kind == kind) it.copy(text = text.take(MAX_TEXT)) else it })

    /** [kind] staje na miejscu [on]. Gdy jeden z nich jest główny, zamieniają się też wielkością. */
    fun moved(kind: BlockKind, on: BlockKind): OwnWidget {
        val from = indexOf(kind)
        val to = indexOf(on)
        if (from < 0 || to < 0 || from == to) return this
        val a = blocks[from]
        val b = blocks[to]
        if (a.size == BlockSize.MAIN || b.size == BlockSize.MAIN) {
            return copy(blocks = blocks.mapIndexed { i, block ->
                when (i) {
                    from -> b.copy(size = if (a.size == BlockSize.MAIN) BlockSize.MAIN else b.kind.plainSize)
                    to -> a.copy(size = if (b.size == BlockSize.MAIN) BlockSize.MAIN else a.kind.plainSize)
                    else -> block
                }
            })
        }
        return copy(blocks = blocks.toMutableList().apply { add(to, removeAt(from)) })
    }

    companion object {
        const val MAX_TEXT = 40
        val START = OwnWidget(listOf(WidgetBlock(BlockKind.TIME), WidgetBlock(BlockKind.WEATHER), WidgetBlock(BlockKind.STEPS), WidgetBlock(BlockKind.BATTERY)))

        /** Porządek po odczycie z zapisu albo kopii: bez powtórek i z jednym głównym klockiem. */
        fun clean(blocks: List<WidgetBlock>, water: WaterOf?): OwnWidget {
            var hasMain = false
            return OwnWidget(
                blocks.distinctBy { it.kind }.map { block ->
                    val again = block.size == BlockSize.MAIN && hasMain
                    if (block.size == BlockSize.MAIN) hasMain = true
                    block.copy(size = if (again) block.kind.plainSize else block.size, text = block.text.take(MAX_TEXT))
                },
                water
            )
        }
    }
}

private val BlockKind.plainSize: BlockSize get() = if (usual == BlockSize.MAIN) BlockSize.SMALL else usual

/** Gotowe zestawy na początek. */
internal enum class BlockSet(@StringRes private val nameRes: Int, val widget: OwnWidget) {
    DAY(
        R.string.set_day,
        OwnWidget(listOf(WidgetBlock(BlockKind.TIME), WidgetBlock(BlockKind.WEATHER), WidgetBlock(BlockKind.RAIN), WidgetBlock(BlockKind.EVENT)), WaterOf.DAY)
    ),
    MOVE(
        R.string.set_move,
        OwnWidget(listOf(WidgetBlock(BlockKind.STEPS, BlockSize.MAIN), WidgetBlock(BlockKind.HABITS), WidgetBlock(BlockKind.WEATHER), WidgetBlock(BlockKind.SUN), WidgetBlock(BlockKind.WIND)), WaterOf.STEPS)
    ),
    PHONE(
        R.string.set_phone,
        OwnWidget(listOf(WidgetBlock(BlockKind.BATTERY, BlockSize.MAIN), WidgetBlock(BlockKind.HEADPHONES), WidgetBlock(BlockKind.SCREEN_TIME), WidgetBlock(BlockKind.ALARM)), WaterOf.BATTERY)
    );

    val title: String get() = str(nameRes)
}

/** Miejsce klocka na karcie, w dp. */
internal data class BlockCell(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun taller(by: Float) = copy(y = y * by, h = h * by)

    fun holds(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

/**
 * Układ klocków na karcie o wymiarach w × h dp.
 *
 * Główny klocek stoi z lewej strony szerokiej karty albo na górze. Reszta idzie po kolei w równe kolumny,
 * których jest tyle, żeby pola nie były ani ciasne, ani puste. Klocki z końca listy, które się nie mieszczą, nie mają miejsca.
 */
internal object BlockLayout {
    const val GAP = 12f
    private const val ROW_GAP = 8f
    /** Najmniejsze pole, w którym da się jeszcze przeczytać liczbę z podpisem. */
    private const val LEAST_W = 48f
    private const val LEAST_H = 32f
    private const val GOOD_H = 52f
    private const val MOST_COLUMNS = 5
    private const val LEAST_MAIN_H = 44f

    private val BlockKind.goodWidth: Float get() = if (isWords) 126f else 80f

    fun place(blocks: List<WidgetBlock>, w: Float, h: Float): Map<BlockKind, BlockCell> {
        if (blocks.isEmpty() || w <= 0f || h <= 0f) return emptyMap()
        val main = blocks.firstOrNull { it.size == BlockSize.MAIN }
        val rest = blocks.filter { it !== main }
        // Tyle klocków, ile się da: gdy się nie mieszczą, próbujemy bez ostatniego.
        for (count in rest.size downTo 1) {
            val shown = rest.take(count)
            if (main == null) {
                flow(shown, 0f, 0f, w, h)?.let { return it.cells }
                continue
            }
            val best = splits(w, h, count).mapNotNull { mainCell ->
                val beside = mainCell.h == h
                val x = if (beside) mainCell.w + GAP else 0f
                val y = if (beside) 0f else mainCell.h + ROW_GAP
                flow(shown, x, y, w - x, h - y)?.let { Flow(it.cells + (main.kind to mainCell), it.score * roomFor(mainCell)) }
            }.maxByOrNull { it.score }
            if (best != null) return best.cells
        }
        return mapOf((main ?: blocks.first()).kind to BlockCell(0f, 0f, w, h))
    }

    /** Kolumna i rząd każdego klocka. Zmienia się dopiero wtedy, gdy klocki stają w innych miejscach, a nie z każdym pikselem karty. */
    fun shapeOf(cells: Map<BlockKind, BlockCell>): Map<BlockKind, Pair<Int, Int>> {
        val left = cells.values.map { it.x.roundToInt() }.distinct().sorted()
        val top = cells.values.map { it.y.roundToInt() }.distinct().sorted()
        return cells.mapValues { (_, c) -> left.indexOf(c.x.roundToInt()) to top.indexOf(c.y.roundToInt()) }
    }

    private class Flow(val cells: Map<BlockKind, BlockCell>, val score: Float)

    /** Pola, które może zająć główny klocek. Przy równej ocenie wygrywa wcześniejsze, więc większe są pierwsze. */
    private fun splits(w: Float, h: Float, count: Int): List<BlockCell> = buildList {
        if (w >= h * 1.25f && w >= 3.2f * LEAST_W) add(BlockCell(0f, 0f, (w - GAP) * if (count <= 2) 0.54f else 0.48f, h))
        for (share in listOf(0.55f, 0.46f, 0.38f)) {
            val mainH = (h - ROW_GAP) * share
            if (mainH >= LEAST_MAIN_H) add(BlockCell(0f, 0f, w, mainH))
        }
    }

    /** Główny klocek ma być duży, więc układ, który go ściska, przegrywa z trochę ciaśniejszą resztą. */
    private fun roomFor(main: BlockCell): Float = minOf(main.w / 130f, main.h / 72f, 1f)

    /** Klocki w równych kolumnach. Ocena spada, gdy pola są za ciasne albo gdy małe liczby stoją w pustych, szerokich pasach. */
    private fun flow(blocks: List<WidgetBlock>, x: Float, y: Float, w: Float, h: Float): Flow? {
        var best: Flow? = null
        for (columns in 1..MOST_COLUMNS) {
            val rows = rows(blocks, columns)
            val colW = (w - GAP * (columns - 1)) / columns
            val rowH = (h - ROW_GAP * (rows.size - 1)) / rows.size
            if (rowH < LEAST_H || columns > 1 && colW < LEAST_W) continue
            fun width(block: WidgetBlock) = spanOf(block, columns) * (colW + GAP) - GAP
            val tight = blocks.minOf { width(it) / it.kind.goodWidth }.coerceAtMost(1f)
            val cells = HashMap<BlockKind, BlockCell>()
            rows.forEachIndexed { r, row ->
                var left = x
                row.forEachIndexed { i, block ->
                    // Ostatni w wierszu bierze resztę szerokości, żeby dłuższy napis nie był ucięty obok pustego miejsca.
                    val wide = if (i == row.lastIndex) x + w - left else width(block)
                    cells[block.kind] = BlockCell(left, y + r * (rowH + ROW_GAP), wide, rowH)
                    left += wide + GAP
                }
            }
            val filled = blocks.map { (it.kind.goodWidth * (if (it.size == BlockSize.WIDE) 2.6f else 1.7f) / cells.getValue(it.kind).w).coerceAtMost(1f) }.average().toFloat()
            val score = tight * filled * (rowH / GOOD_H).coerceAtMost(1f)
            if (best == null || score > best.score) best = Flow(cells, score)
        }
        return best
    }

    private fun spanOf(block: WidgetBlock, columns: Int): Int = if (block.size == BlockSize.WIDE) minOf(2, columns) else 1

    private fun rows(blocks: List<WidgetBlock>, columns: Int): List<List<WidgetBlock>> {
        val rows = mutableListOf(mutableListOf<WidgetBlock>())
        var used = 0
        for (block in blocks) {
            val span = spanOf(block, columns)
            if (used + span > columns) {
                rows += mutableListOf<WidgetBlock>()
                used = 0
            }
            rows.last() += block
            used += span
        }
        return rows
    }
}
