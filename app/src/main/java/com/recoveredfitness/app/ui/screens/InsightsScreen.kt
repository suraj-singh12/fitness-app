package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.AnalysisUi
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.InsightsUi
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.core.analytics.DayStatus
import com.recoveredfitness.core.analytics.LoadSource
import com.recoveredfitness.core.analytics.Metric
import com.recoveredfitness.core.analytics.Quality
import com.recoveredfitness.core.analytics.TrendSeries
import java.util.Locale

fun effortLabel(meters: Double): String = when {
    meters == 1609.344 -> "1 mile"
    meters == 21097.5 -> "Half marathon"
    meters == 42195.0 -> "Marathon"
    meters >= 1000 -> "%s km".format(Locale.ROOT, (meters / 1000).let { if (it == it.toInt().toDouble()) it.toInt().toString() else "%.1f".format(Locale.ROOT, it) })
    else -> "${meters.toInt()} m"
}

fun effortTime(seconds: Double): String {
    val total = Math.round(seconds)
    return if (total >= 3600) "%d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60) else "%d:%02d".format(total / 60, total % 60)
}

fun qualityLine(q: Quality): String = "Confidence ${q.confidence.name.lowercase()}, ${"%.0f".format(Locale.ROOT, q.coverage * 100)}% of the window had data"

/** A metric card: the value when there is one, otherwise the plain reason it cannot be calculated and what is missing. Never a zero. */
@Composable
fun <T> MetricBlock(title: String, metric: Metric<T>, tag: String, value: @Composable (T) -> Unit) {
    AppCard(Modifier.testTag(tag)) {
        Text(title, style = MaterialTheme.typography.labelMedium)
        when (metric) {
            is Metric.Value -> {
                value(metric.value)
                Text(qualityLine(metric.quality), style = MaterialTheme.typography.bodySmall)
                metric.quality.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            is Metric.Insufficient -> {
                Text("Not enough data: " + metric.reason, modifier = Modifier.testTag("$tag-insufficient"))
                if (metric.missing.isNotEmpty()) Text("Needs: " + metric.missing.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun LoadTrendChart(acute: TrendSeries, chronic: TrendSeries, modifier: Modifier = Modifier) {
    val description = "Training load trend over ${acute.points.size} days. Acute load is the 7 day average, chronic load the 42 day average. Days with no known history are left blank."
    val primary = MaterialTheme.colorScheme.primary; val secondary = MaterialTheme.colorScheme.tertiary
    Canvas(modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = description }.testTag("load-chart")) {
        val values = (acute.points + chronic.points).mapNotNull { if (it.status == DayStatus.UNKNOWN) null else it.value }
        val max = (values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        fun draw(series: TrendSeries, color: androidx.compose.ui.graphics.Color) {
            val n = (series.points.size - 1).coerceAtLeast(1)
            var path = Path(); var open = false
            series.points.forEachIndexed { i, p ->
                val v = p.value
                if (p.status == DayStatus.UNKNOWN || v == null) { if (open) { drawPath(path, color, style = Stroke(3f)); path = Path(); open = false }; return@forEachIndexed }
                val x = size.width * i / n; val y = (size.height * (1 - v / max)).toFloat()
                if (!open) { path.moveTo(x, y); open = true } else path.lineTo(x, y)
            }
            if (open) drawPath(path, color, style = Stroke(3f))
        }
        draw(chronic, secondary); draw(acute, primary)
    }
}

@Composable
fun InsightsScreen(ui: InsightsUi, onBack: () -> Unit, onOpenActivity: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("insights"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to training") }
        Text("Insights", style = MaterialTheme.typography.headlineMedium)
        Text("Descriptive numbers from your own activities. They are not medical advice, a readiness score or an injury prediction.", style = MaterialTheme.typography.bodySmall)
        if (!ui.loaded) { Text("Calculating"); return@Column }
        val load = ui.load!!
        ui.totals?.let { t ->
            SectionTitle("Totals")
            AppCard(Modifier.testTag("totals")) {
                if (t.activityCount == 0) Text("No activities yet.")
                else {
                    Text("${t.activityCount} activities, ${Fmt.kilometres(t.totalDistanceMeters)} km, ${Fmt.duration(t.totalMovingMillis)} moving, ${Fmt.metres(t.totalElevationGainMeters)} m climbed")
                    Text("Longest: ${Fmt.kilometres(t.longestActivityMeters)} km. Fastest average moving speed: ${Fmt.speedKmh(t.fastestAverageMovingSpeedMetersPerSecond)} km/h", style = MaterialTheme.typography.bodySmall)
                    (ui.weekly + ui.monthly).forEach { p -> Text("${p.periodKey}: ${p.activityCount} activities, ${Fmt.kilometres(p.distanceMeters)} km, ${Fmt.duration(p.movingMillis)}", style = MaterialTheme.typography.bodySmall) }
                    ui.recordsBySport.forEach { (type, n, longest) -> Text("${type.label}: $n activities, longest ${Fmt.kilometres(longest)} km", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        SectionTitle("Training load")
        MetricBlock("Acute load (7 day average)", load.acute, "load-acute") { s ->
            Text("%.0f".format(Locale.ROOT, load.latestAcute ?: 0.0) + " AU per day", style = MaterialTheme.typography.titleLarge)
            Text("${s.knownDays} known days, ${s.unknownDays} days with no history")
        }
        MetricBlock("Chronic load (42 day average)", load.chronic, "load-chronic") { Text("%.0f".format(Locale.ROOT, load.latestChronic ?: 0.0) + " AU per day", style = MaterialTheme.typography.titleLarge) }
        val a = load.acute; val c = load.chronic
        if (a is Metric.Value && c is Metric.Value) {
            LoadTrendChart(a.value, c.value)
            load.balance?.let { Text("Chronic minus acute: ${"%+.0f".format(Locale.ROOT, it)} AU. Positive means the last week was lighter than the 6 week trend.", modifier = Modifier.testTag("load-balance")) }
        }
        MetricBlock("Monotony and strain (last 7 days)", load.monotonyStrain, "load-monotony") { m ->
            Text("Monotony ${"%.2f".format(Locale.ROOT, m.monotony)}, strain ${"%.0f".format(Locale.ROOT, m.strain)}, weekly load ${"%.0f".format(Locale.ROOT, m.weeklyLoad)} AU")
        }
        val sources = load.loads.groupingBy { it.source }.eachCount()
        Text("Load comes from your session RPE (${sources[LoadSource.SESSION_RPE] ?: 0} activities) or heart rate with Edwards zone weighting (${sources[LoadSource.EDWARDS_TRIMP] ?: 0}). " +
            "Days after your first activity with no activity count as rest, so an unrecorded workout lowers the numbers.", style = MaterialTheme.typography.bodySmall)
        if (load.activitiesWithoutLoad.isNotEmpty()) AppCard(Modifier.testTag("load-missing")) {
            Text("${load.activitiesWithoutLoad.size} activities have no load", style = MaterialTheme.typography.labelMedium)
            Text("Rate them with a session RPE" + (if (!ui.hrMaxKnown) " or set your maximum heart rate in You" else "") + " to include them. They are left out, not counted as zero.", style = MaterialTheme.typography.bodySmall)
            load.activitiesWithoutLoad.take(5).forEach { a -> TextButton(onClick = { onOpenActivity(a.id) }) { Text((a.name ?: a.type.label) + ", " + Fmt.dateTime(a.startedAtMillis)) } }
        }

        SectionTitle("Personal bests")
        val board = ui.board!!
        if (board.bests.isEmpty()) AppCard(Modifier.testTag("pb-empty")) {
            Text("Not enough data: no run, walk or hike with a location track is long enough for a standard distance (400 m and up).")
            if (board.activitiesSkipped > 0) Text("${board.activitiesSkipped} activities were skipped because they have no track.", style = MaterialTheme.typography.bodySmall)
        } else AppCard(Modifier.testTag("pb-list")) {
            board.bests.forEach { b ->
                Row(Modifier.fillMaxWidth().clickable { onOpenActivity(b.activityId) }.testTag("pb-${b.targetMeters.toInt()}"), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(effortLabel(b.targetMeters), style = MaterialTheme.typography.titleMedium)
                    Text(effortTime(b.durationSec) + "  " + Fmt.dateTime(b.startedAtMillis).substringBefore(' '))
                }
            }
            Text("From ${board.activitiesScanned} activities with a track" + if (board.activitiesSkipped > 0) "; ${board.activitiesSkipped} without a track were skipped." else ".", style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("Critical speed")
        val critical = ui.critical!!
        MetricBlock("Critical speed from your best efforts", critical.fit, "critical-speed") { fit ->
            Text("${Fmt.pace(1000.0 / fit.rate)} /km (${Fmt.speedKmh(fit.rate)} km/h)", style = MaterialTheme.typography.titleLarge)
            Text("D' ${"%.0f".format(Locale.ROOT, fit.reserve)} m, fit R squared ${"%.3f".format(Locale.ROOT, fit.r2)} from ${fit.effortCount} efforts")
        }
        Text(CRITICAL_SPEED_CAVEAT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("critical-speed-caveat"))
        if (critical.efforts.isNotEmpty()) Text("Efforts used: " + critical.efforts.joinToString { effortLabel(it.amount) + " in " + effortTime(it.durationSec) }, style = MaterialTheme.typography.bodySmall)
    }
}

/** The fit uses the fastest recorded time per distance. Those are the athlete's best, which is not always a maximal effort, and the label says so. */
const val CRITICAL_SPEED_CAVEAT = "Only as good as the efforts behind it. It uses your fastest recorded time for each distance, and if you have not raced or tested yourself at those distances it describes your recorded runs, not your limit."

/** The per-activity analysis block on the detail screen. */
@Composable
fun ActivityAnalysis(analysis: AnalysisUi?) {
    SectionTitle("Analysis")
    if (analysis == null) { Text("Calculating", modifier = Modifier.testTag("analysis-loading")); return }
    val i = analysis.insight
    AppCard(Modifier.testTag("efforts")) {
        Text("Best efforts", style = MaterialTheme.typography.labelMedium)
        if (i.efforts.isEmpty()) Text(i.effortsNote ?: "No standard distance covered.", modifier = Modifier.testTag("efforts-empty"))
        else i.efforts.forEach { e ->
            val record = analysis.records?.firstOrNull { it.key == "%.1f".format(e.targetMeters) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(effortLabel(e.targetMeters))
                Text(effortTime(e.durationSec) + when { record == null -> ""; record.isFirst -> "  First effort"; else -> "  Personal record" }, modifier = Modifier.testTag("effort-${e.targetMeters.toInt()}"))
            }
        }
        if (analysis.records == null && i.efforts.isNotEmpty()) Text("Checking records against your other activities", style = MaterialTheme.typography.bodySmall)
    }
    MetricBlock("Heart rate drift", i.drift, "drift") { d ->
        Text("%+.1f%%".format(Locale.ROOT, d.driftPercent), style = MaterialTheme.typography.titleLarge)
        Text("Mean heart rate ${"%.0f".format(Locale.ROOT, d.firstHalfMean)} bpm in the first half, ${"%.0f".format(Locale.ROOT, d.secondHalfMean)} bpm in the second, after a 10 minute warm-up.")
    }
    MetricBlock("Aerobic decoupling", i.decoupling, "decoupling") { d ->
        Text("%+.1f%%".format(Locale.ROOT, d.decouplingPercent), style = MaterialTheme.typography.titleLarge)
        Text("Efficiency ${"%.4f".format(Locale.ROOT, d.firstEfficiency)} then ${"%.4f".format(Locale.ROOT, d.secondEfficiency)} ${i.outputUnit ?: ""}. Under about 5% is usually read as a steady aerobic effort.")
    }
    MetricBlock("Aerobic efficiency", i.efficiency, "efficiency") { e ->
        Text("%.4f".format(Locale.ROOT, e.efficiency) + " " + (i.outputUnit ?: ""), style = MaterialTheme.typography.titleLarge)
    }
}
