package app.nivert.launcher

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetBlocksTest {
    private fun own(vararg blocks: WidgetBlock) = OwnWidget(blocks.toList())
    private fun b(kind: BlockKind, size: BlockSize = kind.usual) = WidgetBlock(kind, size)
    private fun card(id: String, own: OwnWidget?, type: WidgetType = WidgetType.OWN, col: Int = 0, row: Int = 0) =
        HomeItem(id, 0, col, row, widgetType = type, customColSpan = 4, customRowSpan = 2, own = own)

    private fun inside(cells: Map<BlockKind, BlockCell>, w: Float, h: Float) {
        for (c in cells.values) assertTrue("$c w $w×$h", c.x >= -0.01f && c.y >= -0.01f && c.x + c.w <= w + 0.01f && c.y + c.h <= h + 0.01f && c.w > 0f && c.h > 0f)
        val all = cells.values.toList()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]; val c = all[j]
            assertTrue("$a $c", a.x + a.w <= c.x + 0.01f || c.x + c.w <= a.x + 0.01f || a.y + a.h <= c.y + 0.01f || c.y + c.h <= a.y + 0.01f)
        }
    }

    @Test
    fun blocksNeverOverlapOrLeaveTheCard() {
        val all = BlockKind.entries.map { b(it) }
        for (w in listOf(140f, 152f, 230f, 333f, 420f)) for (h in listOf(48f, 78f, 150f, 200f, 400f)) for (n in 1..all.size) {
            val withMain = BlockLayout.place(all.take(n), w, h)
            inside(withMain, w, h)
            inside(BlockLayout.place(all.drop(1).take(n), w, h), w, h)
            assertTrue(BlockKind.TIME in withMain)
        }
    }

    @Test
    fun usualSetsFitTheirCards() {
        for (set in BlockSet.entries.map { it.widget } + OwnWidget.START) for ((w, h) in listOf(333f to 180f, 152f to 180f, 333f to 380f)) {
            assertEquals("$set $w×$h", set.blocks.map { it.kind }.toSet(), BlockLayout.place(set.blocks, w, h).keys)
        }
        assertTrue(BlockLayout.place(BlockKind.entries.map { b(it) }, 333f, 60f).size in 2..9)
    }

    @Test
    fun mainBlockIsTheBiggestAndOrderIsKept() {
        val cells = BlockLayout.place(BlockSet.DAY.widget.blocks, 333f, 180f)
        val main = cells.getValue(BlockKind.TIME)
        assertTrue(cells.filterKeys { it != BlockKind.TIME }.values.all { it.w * it.h < main.w * main.h })
        assertTrue(cells.getValue(BlockKind.RAIN).x > cells.getValue(BlockKind.WEATHER).x)
        assertTrue(cells.getValue(BlockKind.EVENT).y > cells.getValue(BlockKind.RAIN).y)
    }

    @Test
    fun stretchingMovesBlocksOnlyWhenTheArrangementChanges() {
        fun shape(w: Float, h: Float) = BlockLayout.shapeOf(BlockLayout.place(OwnWidget.START.blocks, w, h))
        assertEquals(shape(333f, 180f), shape(335.4f, 181.7f))
        assertTrue(shape(333f, 180f) != shape(152f, 180f))
        assertEquals(0 to 0, shape(333f, 180f).getValue(BlockKind.TIME))
    }

    @Test
    fun thereIsOnlyOneMainBlock() {
        val two = own(b(BlockKind.TIME), b(BlockKind.EVENT)).sized(BlockKind.EVENT, BlockSize.MAIN)
        assertEquals(listOf(BlockSize.SMALL, BlockSize.MAIN), two.blocks.map { it.size })
        assertEquals(listOf(BlockSize.SMALL), own().with(BlockKind.STEPS).sized(BlockKind.STEPS, BlockSize.MAIN).with(BlockKind.TIME).blocks.drop(1).map { it.size })
        assertSame(two, two.with(BlockKind.TIME))
        val read = OwnWidget.clean(listOf(b(BlockKind.TIME), b(BlockKind.BATTERY, BlockSize.MAIN), b(BlockKind.TIME, BlockSize.WIDE)), null)
        assertEquals(listOf(b(BlockKind.TIME), b(BlockKind.BATTERY, BlockSize.SMALL)), read.blocks)
    }

    @Test
    fun movedBlockTakesThePlaceAndTheMainSize() {
        val start = OwnWidget.START
        assertEquals(listOf(BlockKind.TIME, BlockKind.BATTERY, BlockKind.WEATHER, BlockKind.STEPS), start.moved(BlockKind.BATTERY, BlockKind.WEATHER).blocks.map { it.kind })
        val swapped = start.moved(BlockKind.STEPS, BlockKind.TIME)
        assertEquals(listOf(BlockKind.STEPS, BlockKind.WEATHER, BlockKind.TIME, BlockKind.BATTERY), swapped.blocks.map { it.kind })
        assertEquals(listOf(BlockSize.MAIN, BlockSize.SMALL, BlockSize.SMALL, BlockSize.SMALL), swapped.blocks.map { it.size })
        assertEquals(start, swapped.moved(BlockKind.STEPS, BlockKind.TIME))
        assertSame(start, start.moved(BlockKind.STEPS, BlockKind.STEPS))
    }

    @Test
    fun blocksStayWithTheirWidgetInAStack() {
        val clock = card("a", null, WidgetType.CLOCK_WIDE)
        val mine = card("b", OwnWidget.START, row = 2)
        val state = LauncherState(listOf(clock, mine), emptyList(), 1)
        val stack = TileGridEngine.mergeIntoWidgetStack(state, "b", "a")
        assertEquals(OwnWidget.START, stack.items.single().own)
        assertNull(TileGridEngine.removeWidgetFromStack(stack, "a", WidgetType.OWN).items.single().own)
        val split = TileGridEngine.splitWidgetStack(stack, "a").items
        assertEquals(mapOf(WidgetType.CLOCK_WIDE to null, WidgetType.OWN to OwnWidget.START), split.associate { it.widgetType to it.own })
        assertEquals(setOf(4 to 2), split.map { it.colSpan to it.rowSpan }.toSet())

        val two = state.copy(items = listOf(card("a", OwnWidget.START), mine))
        assertSame(two, TileGridEngine.mergeIntoWidgetStack(two, "b", "a"))
    }

    @Test
    fun countdownIsTheNearestDayAhead() {
        val today = LocalDate.of(2026, 12, 24)
        fun item(name: String, day: String) = CountdownItem(name, name, day)
        assertEquals("Sylwester" to 7, nextCountdown(listOf(item("Lato", "2027-06-21"), item("Sylwester", "2026-12-31"), item("Dawno", "2026-12-01"), item("?", "kiedyś")), today))
        assertNull(nextCountdown(listOf(item("Dawno", "2026-12-01")), today))
    }
}
