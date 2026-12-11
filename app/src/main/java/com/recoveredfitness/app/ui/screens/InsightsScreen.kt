package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import com.recoveredfitness.app.ui.components.indexAt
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
import com.recoveredfitness.core.analytics.ZoneBreakdown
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

/** Compares the two most recent weeks that have activities. Weeks without activities are not in the list, so the label names both weeks instead of saying "last week". */
fun weekComparison(cur: com.recoveredfitness.core.recording.PeriodProgress, prev: com.recoveredfitness.core.recording.PeriodProgress): String {
    val dKm = (cur.distanceMeters - prev.distanceMeters) / 1000.0; val dMin = (cur.movingMillis - prev.movingMillis) / 60_000
    return "${cur.periodKey} compared with ${prev.periodKey}: ${"%+.1f".format(Locale.ROOT, dKm)} km, ${"%+d".format(Locale.ROOT, dMin)} min moving, ${cur.activityCount - prev.activityCount} activities"
}

fun qualityLine(q: Quality): String = "Confidence ${q.confidence.name.lowercase()}, ${"%.0f".format(Locale.ROOT, q.coverage * 100)}% of the window had data"

private val LoadSource.label: String get() = when (this) {
    LoadSource.SESSION_RPE -> "Session RPE"
    LoadSource.EDWARDS_TRIMP -> "Edwards TRIMP"
    LoadSource.BANISTER_TRIMP -> "Banister TRIMP"
}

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

/** The values under the cursor, in words. Unknown days say so instead of showing a number. Exposed for tests. */
fun loadReading(acute: TrendSeries, chronic: TrendSeries, index: Int): String {
    val a = acute.points.getOrNull(index) ?: return "no reading"
    val c = chronic.points.getOrNull(index)
    fun v(p: com.recoveredfitness.core.analytics.TrendPoint?) = if (p == null || p.status == DayStatus.UNKNOWN || p.value == null) "no history" else "%.0f AU".format(Locale.ROOT, p.value)
    val kind = when (a.status) { DayStatus.LOAD -> "training day"; DayStatus.REST -> "rest day"; DayStatus.UNKNOWN -> "no known history" }
    return "${a.date}: acute ${v(a)}, chronic ${v(c)} ($kind)"
}

/**
 * Acute and chronic load over time. Touch or drag moves a cursor that reads out the date and both values. The step buttons give the same
 * control without touch. Days without known history break the line.
 */
@Composable
fun LoadTrendChart(acute: TrendSeries, chronic: TrendSeries, modifier: Modifier = Modifier) {
    val n = acute.points.size
    var cursor by rememberSaveable { mutableStateOf<Int?>(null) }
    val reading = cursor?.let { loadReading(acute, chronic, it) }
    val observations = (acute.points + chronic.points).mapNotNull { if (it.status == DayStatus.UNKNOWN) null else it.value }
    val maximum = (observations.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    val description = "Training load trend over $n days. Acute load is the 7 day average, chronic load the 42 day average. Days with no known history are left blank."
    val primary = MaterialTheme.colorScheme.primary; val secondary = MaterialTheme.colorScheme.tertiary; val marker = MaterialTheme.colorScheme.error
    Column(modifier) {
        Text("Load per day · 0 to ${"%.0f".format(Locale.ROOT, maximum)} AU", style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = description; stateDescription = reading ?: "no day selected" }.testTag("load-chart")
            .pointerInput(n) { detectTapGestures { cursor = indexAt(it.x, size.width.toFloat(), n) } }
            .pointerInput(n) { detectHorizontalDragGestures { change, _ -> cursor = indexAt(change.position.x, size.width.toFloat(), n) } }) {
            fun draw(series: TrendSeries, color: androidx.compose.ui.graphics.Color) {
                val last = (series.points.size - 1).coerceAtLeast(1)
                var path = Path(); var open = false
                series.points.forEachIndexed { i, p ->
                    val v = p.value
                    if (p.status == DayStatus.UNKNOWN || v == null) { if (open) { drawPath(path, color, style = Stroke(3f)); path = Path(); open = false }; return@forEachIndexed }
                    val x = size.width * i / last; val y = (size.height * (1 - v / maximum)).toFloat()
                    if (!open) { path.moveTo(x, y); open = true } else path.lineTo(x, y)
                }
                if (open) drawPath(path, color, style = Stroke(3f))
            }
            draw(chronic, secondary); draw(acute, primary)
            cursor?.let { val x = size.width * it / (n - 1).coerceAtLeast(1); drawLine(marker, Offset(x, 0f), Offset(x, size.height), 3f) }
        }
        Text("7-day average", color = primary, style = MaterialTheme.typography.labelMedium)
        Text("42-day average", color = secondary, style = MaterialTheme.typography.labelMedium)
        if (n > 1) Text("${acute.points.first().date} to ${acute.points.last().date}", style = MaterialTheme.typography.bodySmall)
        Text(reading ?: "Touch the chart to read a day", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp).testTag("load-readout"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { cursor = ((cursor ?: n) - 1).coerceIn(0, n - 1) },
                enabled = n > 0 && cursor != 0, modifier = Modifier.weight(1f).testTag("load-earlier")) { Text("Earlier day") }
            OutlinedButton(onClick = { cursor = ((cursor ?: -1) + 1).coerceIn(0, n - 1) },
                enabled = n > 0 && cursor != n - 1, modifier = Modifier.weight(1f).testTag("load-later")) { Text("Later day") }
        }
    }
}

/** One bar per zone with its time and share. The text carries the numbers, so the bars add shape without being the only carrier. */
@Composable
fun ZoneBars(breakdown: ZoneBreakdown, tag: String) {
    val total = breakdown.zones.coveredSec.coerceAtLeast(1.0)
    val bar = MaterialTheme.colorScheme.primary; val track = MaterialTheme.colorScheme.surfaceVariant
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        breakdown.zones.secondsPerZone.forEachIndexed { z, sec ->
            val share = sec / total
            val label = "${breakdown.boundsLabels.getOrElse(z) { "Zone $z" }}: ${effortTime(sec)}, ${"%.0f".format(Locale.ROOT, share * 100)}%"
            Column(Modifier.semantics(mergeDescendants = true) { contentDescription = label }.testTag("$tag-$z")) {
                Text(label, style = MaterialTheme.typography.bodySmall)
                Canvas(Modifier.fillMaxWidth().height(8.dp)) { drawRect(track); drawRect(bar, size = androidx.compose.ui.geometry.Size((size.width * share).toFloat(), size.height)) }
            }
        }
        Text("Zones are percentages ${breakdown.unit}.", style = MaterialTheme.typography.bodySmall)
    }
}

fun powerDurationLabel(sec: Double): String = if (sec < 60) "${sec.toInt()} s" else "${(sec / 60).toInt()} min"

@Composable
fun InsightsScreen(ui: InsightsUi, onBack: () -> Unit, backLabel: String = "Back to training", onOpenActivity: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("insights"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text(backLabel) }
        Text("Insights", style = MaterialTheme.typography.headlineMedium)
        if (!ui.loaded) { Text("Calculating"); return@Column }
        var loadSource by rememberSaveable { mutableStateOf(LoadSource.SESSION_RPE) }
        val load = ui.loads.getValue(loadSource)
        ui.totals?.let { t ->
            SectionTitle("Totals")
            AppCard(Modifier.testTag("totals")) {
                if (t.activityCount == 0) Text("No activities yet.")
                else {
                    Text("${t.activityCount} activities, ${Fmt.kilometres(t.totalDistanceMeters)} km, ${Fmt.duration(t.totalMovingMillis)} moving, ${Fmt.metres(t.totalElevationGainMeters)} m climbed")
                    Text("Longest: ${Fmt.kilometres(t.longestActivityMeters)} km. Fastest average moving speed: ${Fmt.speedKmh(t.fastestAverageMovingSpeedMetersPerSecond)} km/h", style = MaterialTheme.typography.bodySmall)
                    if (ui.weekly.size >= 2) {
                        val cur = ui.weekly.last(); val prev = ui.weekly[ui.weekly.size - 2]
                        Text(weekComparison(cur, prev), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("weekly-comparison"))
                    }
                    var history by rememberSaveable { mutableStateOf(false) }
                    TextButton(onClick = { history = !history }) { Text(if (history) "Hide breakdown" else "Weekly and sport breakdown") }
                    if (history) {
                        (ui.weekly + ui.monthly).forEach { p -> Text("${p.periodKey}: ${p.activityCount} activities, ${Fmt.kilometres(p.distanceMeters)} km, ${Fmt.duration(p.movingMillis)}", style = MaterialTheme.typography.bodySmall) }
                        ui.recordsBySport.forEach { (type, n, longest) -> Text("${type.label}: $n activities, longest ${Fmt.kilometres(longest)} km", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
        SectionTitle("Training load")
        LoadSource.entries.forEach { source ->
            androidx.compose.material3.FilterChip(
                selected = source == loadSource,
                onClick = { loadSource = source },
                label = { Text(source.label) },
                modifier = Modifier.testTag("load-method-${source.name}")
            )
        }
        MetricBlock("Acute load (7 day average)", load.acute, "load-acute") { s ->
            Text(load.latestAcute?.let { "%.0f AU per day".format(Locale.ROOT, it) } ?: "Today’s load is incomplete", style = MaterialTheme.typography.titleLarge)
            Text("${s.knownDays} known days, ${s.unknownDays} days with no history")
        }
        MetricBlock("Chronic load (42 day average)", load.chronic, "load-chronic") {
            Text(load.latestChronic?.let { "%.0f AU per day".format(Locale.ROOT, it) } ?: "Today’s load is incomplete", style = MaterialTheme.typography.titleLarge)
        }
        val a = load.acute; val c = load.chronic
        if (a is Metric.Value && c is Metric.Value) {
            LoadTrendChart(a.value, c.value)
            load.balance?.let { Text("Chronic minus acute: ${"%+.0f".format(Locale.ROOT, it)} AU. Positive means the last week was lighter than the 6 week trend.", modifier = Modifier.testTag("load-balance")) }
        }
        MetricBlock("Monotony and strain (last 7 days)", load.monotonyStrain, "load-monotony") { m ->
            Text("Monotony ${"%.2f".format(Locale.ROOT, m.monotony)}, strain ${"%.0f".format(Locale.ROOT, m.strain)}, weekly load ${"%.0f".format(Locale.ROOT, m.weeklyLoad)} AU")
        }
        if (load.loads.isNotEmpty()) AppCard(Modifier.testTag("load-history")) {
            Text("Recent loads", style = MaterialTheme.typography.labelMedium)
            load.loads.sortedByDescending { it.date }.take(10).forEach { l ->
                TextButton(onClick = { onOpenActivity(l.activityId) }, modifier = Modifier.testTag("load-item-${l.activityId}")) {
                    Text("${l.date}: ${"%.0f".format(Locale.ROOT, l.value)} AU · ${l.source.label}")
                }
            }
        }
        val methodHelp = when (loadSource) {
            LoadSource.SESSION_RPE -> "Rate each session to track load with just your phone."
            LoadSource.EDWARDS_TRIMP -> "Record heart rate for at least 80% of active time and enter your maximum heart rate in You."
            LoadSource.BANISTER_TRIMP -> "Record heart rate for at least 80% of active time. Set resting and maximum heart rate and choose a coefficient in You."
        }
        Text("$methodHelp After tracking begins, a day with no recorded activities counts as rest.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("phone-only-note"))
        if (load.activitiesWithoutLoad.isNotEmpty()) AppCard(Modifier.testTag("load-missing")) {
            Text("${load.activitiesWithoutLoad.size} activities have no load", style = MaterialTheme.typography.labelMedium)
            Text("Days containing any of these activities have a gap in this trend.", style = MaterialTheme.typography.bodySmall)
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

        SectionTitle("Race estimates")
        val races = ui.races
        if (races == null || races.predictions.isEmpty()) AppCard(Modifier.testTag("race-empty")) { Text("Not enough data: " + (races?.note ?: "no best efforts yet")) }
        else AppCard(Modifier.testTag("race-predictions")) {
            races.predictions.forEach { p -> Row(Modifier.fillMaxWidth().testTag("race-${p.targetMeters.toInt()}"), horizontalArrangement = Arrangement.SpaceBetween) { Text(effortLabel(p.targetMeters)); Text(effortTime(p.predictedSec)) } }
            val b = races.predictions.first()
            Text("Estimated from your best ${effortLabel(b.basisMeters)} of ${effortTime(b.basisSec)} with the Riegel formula (exponent 1.06). $RACE_CAVEAT", style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("Power")
        val pb = ui.powerBoard
        if (pb == null || pb.bests.isEmpty()) AppCard(Modifier.testTag("power-empty")) {
            Text("Not enough data: no activity has power meter data. Power bests and critical power need a Bluetooth power meter.")
        } else AppCard(Modifier.testTag("power-bests")) {
            Text("Best mean power", style = MaterialTheme.typography.labelMedium)
            pb.bests.forEach { b ->
                Row(Modifier.fillMaxWidth().clickable { onOpenActivity(b.activityId) }.testTag("power-best-${b.durationSec.toInt()}"), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(powerDurationLabel(b.durationSec), style = MaterialTheme.typography.titleMedium)
                    Text("%.0f W".format(Locale.ROOT, b.watts) + "  " + Fmt.dateTime(b.startedAtMillis).substringBefore(' '))
                }
            }
            Text("From ${pb.activitiesScanned} activities with power; ${pb.activitiesWithoutPower} without power were skipped.", style = MaterialTheme.typography.bodySmall)
        }
        ui.criticalPower?.let { cp ->
            MetricBlock("Critical power from your best efforts", cp.fit, "critical-power") { fit ->
                Text("%.0f W".format(Locale.ROOT, fit.rate), style = MaterialTheme.typography.titleLarge)
                Text("W' ${"%.1f".format(Locale.ROOT, fit.reserve / 1000)} kJ, fit R squared ${"%.3f".format(Locale.ROOT, fit.r2)} from ${fit.effortCount} efforts")
            }
            Text(CRITICAL_POWER_CAVEAT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("critical-power-caveat"))
        }
    }
}

const val RACE_CAVEAT = "It describes what your recorded best implies, not a trained, tapered or rested race, and estimates for much longer distances are usually optimistic."

const val CRITICAL_POWER_CAVEAT = "Only as good as the efforts behind it. It uses your best mean power at 3, 5, 10 and 20 minutes, and if those were not maximal efforts it describes your recorded rides, not your limit."

/** The fit uses the fastest recorded time per distance. Those are the athlete's best, which is not always a maximal effort, and the label says so. */
const val CRITICAL_SPEED_CAVEAT = "Only as good as the efforts behind it. It uses your fastest recorded time for each distance, and if you have not raced or tested yourself at those distances it describes your recorded runs, not your limit."

/** The per-activity analysis block on the detail screen. */
@Composable
fun ActivityAnalysis(analysis: AnalysisUi?) {
    SectionTitle("Analysis")
    if (analysis == null) { Text("Calculating", modifier = Modifier.testTag("analysis-loading")); return }
    val i = analysis.insight
    analysis.gradeAdjustedPace?.let { pace ->
        MetricBlock("Grade-adjusted pace", pace, "grade-adjusted-pace") {
            Text("${Fmt.pace(it)} /km", style = MaterialTheme.typography.titleLarge)
        }
    }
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

/** Time in zones and power metrics for one activity, below the analysis block. */
@Composable
fun ActivityZonesAndPower(analysis: AnalysisUi?) {
    if (analysis == null) return
    analysis.hrZones?.let { z -> MetricBlock("Time in heart rate zones", z, "hr-zones") { ZoneBars(it, "hr-zone-bars") } }
    val np = analysis.normalizedPower; val pz = analysis.powerZones
    val noPower = np is Metric.Insufficient && np.reason == "no power recorded"
    if (noPower) Text("Power analysis needs power meter data, and none was recorded for this activity.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("no-power-note"))
    else {
        if (np != null) MetricBlock("Normalized power", np, "normalized-power") { r ->
            Text("%.0f W".format(Locale.ROOT, r.normalizedPower), style = MaterialTheme.typography.titleLarge)
            Text("Average ${"%.0f".format(Locale.ROOT, r.averagePower)} W, variability index ${"%.2f".format(Locale.ROOT, r.variabilityIndex)}")
        }
        if (pz != null) MetricBlock("Time in power zones", pz, "power-zones") { ZoneBars(it, "power-zone-bars") }
    }
}
