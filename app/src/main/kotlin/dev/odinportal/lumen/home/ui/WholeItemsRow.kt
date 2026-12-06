package dev.odinportal.lumen.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints

/**
 * A row of figures that shows its children left to right, top-aligned, as long as each fits whole; the ones that don't
 * are left out rather than squeezed into cut-off words. Where everything fits it lays out exactly as a [androidx.compose.foundation.layout.Row].
 * Used where a Selene line of figures meets a narrow (4:3, near-square) panel.
 */
@Composable
fun WholeItemsRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placed = mutableListOf<Placeable>()
        var width = 0
        for (measurable in measurables) {
            val placeable = measurable.measure(Constraints(maxHeight = constraints.maxHeight))
            if (width + placeable.width > constraints.maxWidth) break
            placed += placeable
            width += placeable.width
        }
        val height = placed.maxOfOrNull { it.height } ?: 0
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var x = 0
            placed.forEach {
                it.place(x, 0)
                x += it.width
            }
        }
    }
}
