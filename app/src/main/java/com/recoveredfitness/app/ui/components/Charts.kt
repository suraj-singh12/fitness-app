package com.recoveredfitness.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.ActivityCharts
import com.recoveredfitness.app.ui.Series
import kotlin.math.roundToInt

/** Index under a horizontal touch position, clamped to the data range. Exposed for tests. */
fun indexAt(x: Float, width: Float, count: Int): Int = if (count <= 1 || width <= 0f) 0 else ((x / width) * (count - 1)).roundToInt().coerceIn(0, count - 1)

/**
 * A line chart that follows touch or drag and reports the point index through [onCursor]. Gaps in the data break the line.
 * The step buttons give the same control without touch, for switch access and keyboards.
 */
@Composable
fun InteractiveChart(series: Series, charts: ActivityCharts, cursor: Int?, onCursor: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.primary; val marker = MaterialTheme.colorScheme.secondary; val grid = MaterialTheme.colorScheme.surfaceVariant
    val known = series.values.filterNotNull()
    val lo = known.minOrNull() ?: 0f; val hi = (known.maxOrNull() ?: 1f).let { if (it - lo < 1e-3f) lo + 1f else it }
    val n = series.values.size
    val reading = cursor?.let { i -> series.values.getOrNull(i)?.let { "%.1f %s at %s".format(it, series.unit, charts.formatDistance(i)) } ?: "no reading at ${charts.formatDistance(i)}" }
    Column(modifier) {
        Text(series.label + (if (known.isNotEmpty()) " (${"%.0f".format(lo)} to ${"%.0f".format(hi)} ${series.unit})" else ""), style = MaterialTheme.typography.labelLarge)
        Canvas(Modifier.fillMaxWidth().height(120.dp)
            .semantics { contentDescription = "${series.label} chart"; stateDescription = reading ?: "no point selected" }
            .pointerInput(n) { detectTapGestures { onCursor(indexAt(it.x, size.width.toFloat(), n)) } }
            .pointerInput(n) { detectHorizontalDragGestures { change, _ -> onCursor(indexAt(change.position.x, size.width.toFloat(), n)) } }) {
            for (g in 0..3) drawLine(grid, Offset(0f, size.height * g / 3f), Offset(size.width, size.height * g / 3f), 1f)
            val path = Path(); var pen = false
            series.values.forEachIndexed { i, v ->
                if (v == null) { pen = false } else {
                    val x = size.width * i / (n - 1).coerceAtLeast(1); val y = size.height - (v - lo) / (hi - lo) * size.height
                    if (pen) path.lineTo(x, y) else { path.moveTo(x, y); pen = true }
                }
            }
            drawPath(path, line, style = Stroke(width = 3f))
            if (cursor != null) {
                val x = size.width * cursor / (n - 1).coerceAtLeast(1)
                drawLine(marker, Offset(x, 0f), Offset(x, size.height), 3f)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton(onClick = { onCursor(((cursor ?: 0) - 1).coerceAtLeast(0)) }) { Text("Earlier point") }
            Text(reading ?: "Touch the chart to inspect", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            OutlinedButton(onClick = { onCursor(((cursor ?: -1) + 1).coerceAtMost(n - 1)) }) { Text("Later point") }
        }
    }
}
