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
import androidx.compose.runtime.remember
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
import com.recoveredfitness.app.ui.Fmt
import kotlin.math.abs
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
    val lo = known.minOrNull() ?: 0f
    val hi = known.maxOrNull() ?: 0f
    val flat = hi - lo < 1e-3f
    val range = if (flat) "%.1f".format(lo) else "%.1f to %.1f".format(lo, hi)
    val n = series.values.size
    val timeline = remember(charts) {
        val origin = charts.points.firstOrNull()?.timestampMillis ?: 0L
        charts.points.map { (it.timestampMillis - origin).coerceAtLeast(0L) }
    }
    val duration = timeline.lastOrNull() ?: 0L
    fun fraction(index: Int): Float = if (duration > 0) timeline[index].toFloat() / duration else index.toFloat() / (n - 1).coerceAtLeast(1)
    fun nearest(x: Float, width: Float): Int {
        if (duration <= 0 || width <= 0f) return indexAt(x, width, n)
        val target = ((x / width).coerceIn(0f, 1f) * duration).toLong()
        val result = timeline.binarySearch(target)
        if (result >= 0) return result
        val next = (-result - 1).coerceAtMost(timeline.lastIndex)
        val previous = (next - 1).coerceAtLeast(0)
        return if (abs(timeline[previous] - target) <= abs(timeline[next] - target)) previous else next
    }
    val reading = cursor?.let { i -> series.values.getOrNull(i)?.let { "%.1f %s at %s".format(it, series.unit, charts.formatDistance(i)) } ?: "no reading at ${charts.formatDistance(i)}" }
    Column(modifier) {
        Text("${series.label} ($range ${series.unit})", style = MaterialTheme.typography.labelLarge)
        Canvas(Modifier.fillMaxWidth().height(120.dp)
            .semantics { contentDescription = "${series.label} chart"; stateDescription = reading ?: "no point selected" }
            .pointerInput(timeline) { detectTapGestures { onCursor(nearest(it.x, size.width.toFloat())) } }
            .pointerInput(timeline) { detectHorizontalDragGestures { change, _ -> onCursor(nearest(change.position.x, size.width.toFloat())) } }) {
            for (g in 0..3) drawLine(grid, Offset(0f, size.height * g / 3f), Offset(size.width, size.height * g / 3f), 1f)
            val path = Path(); var pen = false
            series.values.forEachIndexed { i, v ->
                if (i in charts.breaks) pen = false
                if (v == null) { pen = false } else {
                    val x = size.width * fraction(i)
                    val heightFraction = if (flat) 0.5f else (v - lo) / (hi - lo)
                    val y = size.height - 2f - heightFraction * (size.height - 4f)
                    if (pen) path.lineTo(x, y) else { path.moveTo(x, y); pen = true }
                }
            }
            drawPath(path, line, style = Stroke(width = 3f))
            if (cursor != null) {
                val x = size.width * fraction(cursor.coerceIn(0, n - 1))
                drawLine(marker, Offset(x, 0f), Offset(x, size.height), 3f)
            }
        }
        if (duration > 0) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00", style = MaterialTheme.typography.labelMedium)
            Text(Fmt.duration(duration), style = MaterialTheme.typography.labelMedium)
        }
        Text(reading ?: "Select a point to inspect", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onCursor(((cursor ?: 0) - 1).coerceAtLeast(0)) },
                enabled = cursor != null && cursor > 0, modifier = Modifier.weight(1f)
            ) { Text("Earlier point") }
            OutlinedButton(
                onClick = { onCursor(((cursor ?: -1) + 1).coerceAtMost(n - 1)) },
                enabled = cursor == null || cursor < n - 1, modifier = Modifier.weight(1f)
            ) { Text("Later point") }
        }
    }
}
