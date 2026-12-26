package app.nivert.launcher

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Ile przycisków stoi w każdym rzędzie: rzędy różnią się najwyżej o jeden, dłuższe są na górze. */
internal fun evenRows(count: Int, perRow: Int): List<Int> {
    if (count <= 0) return emptyList()
    val rows = (count - 1) / perRow.coerceAtLeast(1) + 1
    return List(rows) { count / rows + if (it < count % rows) 1 else 0 }
}

/**
 * Przyciski równej szerokości w równych rzędach (4 to 2+2, 5 to 3+2), każdy rząd na środku.
 * Każde dziecko to jeden przycisk. [minPerRow] dla długich, dowolnych napisów: zamiast stać po jednym, przycinają się.
 */
@Composable
internal fun EvenChips(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    minPerRow: Int = 1,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        val gap = spacing.roundToPx()
        val widest = measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (widest + gap) * measurables.size - gap
        val rows = evenRows(measurables.size, maxOf((width + gap) / (widest + gap).coerceAtLeast(1), minPerRow))
        val cell = ((width - gap * (rows.first() - 1)) / rows.first()).coerceAtLeast(0)
        val height = measurables.maxOf { it.maxIntrinsicHeight(cell) }
        val placeables = measurables.map { it.measure(Constraints.fixed(cell, height)) }
        layout(width, rows.size * (height + gap) - gap) {
            var next = 0
            rows.forEachIndexed { row, count ->
                var x = (width - count * (cell + gap) + gap) / 2
                repeat(count) {
                    placeables[next++].placeRelative(x, row * (height + gap))
                    x += cell + gap
                }
            }
        }
    }
}
