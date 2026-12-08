package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.ActivityCalculator
import com.recoveredfitness.core.recording.CalculationPolicy
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compares the implementation with fixtures produced by tools/golden/generate_analytics_fixtures.py (independent code). */
class GoldenAnalyticsTest {
    private val g = JSONObject(javaClass.getResource("/golden/analytics-golden.json")!!.readText())

    private fun JSONArray.doubles() = (0 until length()).map { getDouble(it) }
    private fun samples(a: JSONArray) = (0 until a.length()).map { val p = a.getJSONArray(it); Sample(p.getDouble(0), if (p.isNull(1)) null else p.getDouble(1)) }
    private fun segs(c: JSONObject, key: String = "samples") = Streams.segments(samples(c.getJSONArray(key)), c.getDouble("maxGapSec"), c.getDouble("endSec"))
    private fun series(a: JSONArray) = (0 until a.length()).map { val p = a.getJSONArray(it); DistancePoint(p.getDouble(0), p.getDouble(1)) }
    private fun <T> Metric<T>.v(): T = (this as Metric.Value<T>).value

    @Test fun activityDistanceElevationSplits() {
        val c = g.getJSONObject("activity"); val e = c.getJSONObject("expected"); val tol = c.getJSONObject("tolerance")
        val pts = c.getJSONArray("points")
        val geo = (0 until pts.length()).map { val p = pts.getJSONArray(it); GeoPoint(p.getLong(0), p.getDouble(1), p.getDouble(2), p.getDouble(3), p.getDouble(4).toFloat()) }
        val r = ActivityCalculator(CalculationPolicy.forActivity(com.recoveredfitness.core.domain.ActivityType.RUN)).calculate(geo)
        assertEquals(e.getDouble("distanceMeters"), r.metrics.distanceMeters, tol.getDouble("distanceMeters"))
        assertEquals(e.getDouble("gainMeters"), r.metrics.elevationGainMeters, tol.getDouble("elevation"))
        assertEquals(e.getDouble("lossMeters"), r.metrics.elevationLossMeters, tol.getDouble("elevation"))
        assertEquals(e.getInt("rejected"), r.rejectedPointCount)
        val expected = e.getJSONArray("splitDurationsSec").doubles()
        val complete = r.splits.filter { it.complete }
        assertEquals(expected.size, complete.size)
        expected.zip(complete).forEach { (x, s) -> assertEquals(x, s.durationMillis / 1000.0, tol.getDouble("splitSec")) }
    }

    @Test fun smoothing() {
        val c = g.getJSONObject("smoothing"); val out = Smoothing.movingAverage(samples(c.getJSONArray("samples")), c.getDouble("windowSec"))
        val exp = c.getJSONArray("expected")
        out.forEachIndexed { i, s -> if (exp.isNull(i)) assertEquals(null, s.value) else assertEquals(exp.getDouble(i), s.value!!, 1e-9) }
    }

    @Test fun stationary() {
        val c = g.getJSONObject("stationary")
        val r = StationaryDetector.detect(series(c.getJSONArray("points")), c.getDouble("speedThresholdMps"), c.getDouble("minDurationSec"), c.getDouble("maxGapSec"))
        val exp = c.getJSONArray("expected")
        assertEquals(exp.length(), r.size)
        r.forEachIndexed { i, t -> assertEquals(exp.getJSONArray(i).getDouble(0), t.startSec, 1e-9); assertEquals(exp.getJSONArray(i).getDouble(1), t.endSec, 1e-9) }
    }

    @Test fun bestEffortDistanceMatchesFineGridBruteForce() {
        val c = g.getJSONObject("bestEffortDistance"); val s = series(c.getJSONArray("series")); val exp = c.getJSONObject("expected")
        for (k in exp.keys()) assertEquals(k, exp.getDouble(k), BestEfforts.fastestForDistance(s, k.toDouble(), c.getDouble("maxGapSec")).v().durationSec, c.getDouble("toleranceSec"))
    }

    @Test fun bestEffortRejectsWindowsAcrossGapsAndShortRecordings() {
        val c = g.getJSONObject("bestEffortGap")
        assertEquals(c.getDouble("expectedSec"), BestEfforts.fastestForDistance(series(c.getJSONArray("series")), c.getDouble("targetMeters"), c.getDouble("maxGapSec")).v().durationSec, 1e-9)
        val short = BestEfforts.fastestForDistance(series(c.getJSONArray("series")), 10_000.0)
        assertTrue(short is Metric.Insufficient)
        assertEquals(listOf("distance >= 10000.0 m"), (short as Metric.Insufficient).missing)
    }

    @Test fun bestMean() {
        val c = g.getJSONObject("bestMean"); val exp = c.getJSONObject("expected"); val sg = segs(c)
        for (k in exp.keys()) assertEquals(k, exp.getDouble(k), BestEfforts.bestMean(sg, k.toDouble()).v().mean, 1e-9)
        assertTrue(BestEfforts.bestMean(sg, 899.0) is Metric.Insufficient)
    }

    @Test fun personalRecords() {
        val c = g.getJSONObject("personalRecords")
        fun m(o: JSONObject) = o.keys().asSequence().associateWith { o.getDouble(it) }
        val r = PersonalRecords.detect(m(c.getJSONObject("candidates")), m(c.getJSONObject("previous")), c.getBoolean("higherIsBetter"))
        val exp = c.getJSONArray("expected")
        assertEquals(exp.length(), r.size)
        for (i in 0 until exp.length()) {
            val e = exp.getJSONObject(i); val rec = r.first { it.key == e.getString("key") }
            assertEquals(e.getBoolean("isFirst"), rec.isFirst)
            if (e.has("previous")) assertEquals(e.getDouble("previous"), rec.previousBest!!, 0.0)
        }
    }

    @Test fun sessionRpe() {
        val c = g.getJSONObject("sessionRpe")
        assertEquals(c.getDouble("expected"), TrainingLoad.sessionRpe(c.getDouble("rpe"), c.getDouble("durationSec")).v(), 1e-9)
        assertEquals(listOf("rpe"), (TrainingLoad.sessionRpe(null, 600.0) as Metric.Insufficient).missing)
    }

    @Test fun heartRateLoadAndZones() {
        val c = g.getJSONObject("hrLoad"); val e = c.getJSONObject("expected"); val hr = segs(c); val win = c.getDouble("endSec")
        val ed = TrainingLoad.edwardsTrimp(hr, win, c.getDouble("hrMax")) as Metric.Value
        assertEquals(e.getDouble("edwards"), ed.value, 1e-9); assertEquals(e.getDouble("coverage"), ed.quality.coverage, 1e-12)
        val rest = c.getDouble("hrRest"); val max = c.getDouble("hrMax")
        assertEquals(e.getDouble("banisterMale"), TrainingLoad.banisterTrimp(hr, win, rest, max, Sex.MALE).v(), 1e-9)
        assertEquals(e.getDouble("banisterFemale"), TrainingLoad.banisterTrimp(hr, win, rest, max, Sex.FEMALE).v(), 1e-9)
        val tz = Zones.timeInZones(hr, ZoneModel.heartRateFromMax(max))
        assertEquals(e.getJSONArray("zoneSeconds").doubles(), tz.secondsPerZone)
        val missing = TrainingLoad.banisterTrimp(hr, win, null, max, null) as Metric.Insufficient
        assertEquals(listOf("resting heart rate", "profile coefficient selection"), missing.missing)
        assertEquals(listOf("hrMax"), (TrainingLoad.edwardsTrimp(hr, win, null) as Metric.Insufficient).missing)
    }

    @Test fun sparseHeartRateIsInsufficientNotZero() {
        val c = g.getJSONObject("hrLoadSparse")
        val r = TrainingLoad.edwardsTrimp(segs(c), c.getDouble("endSec"), c.getDouble("hrMax"))
        assertTrue(r is Metric.Insufficient); assertEquals(listOf("heart rate samples"), (r as Metric.Insufficient).missing)
    }

    @Test fun powerZones() {
        val c = g.getJSONObject("powerZones")
        val tz = Zones.timeInZones(segs(c), ZoneModel.powerFromFtp(c.getDouble("ftp")))
        assertEquals(c.getJSONArray("expected").doubles(), tz.secondsPerZone)
    }

    private fun history(c: JSONObject): Map<LocalDate, DayLoad> {
        val h = c.getJSONObject("history")
        return h.keys().asSequence().associate { LocalDate.parse(it) to if (h.isNull(it)) DayLoad.Rest else DayLoad.Load(h.getDouble(it)) }
    }

    @Test fun ewmaAcuteAndChronicWithMissingHistoryDistinctFromRest() {
        val c = g.getJSONObject("ewma"); val start = LocalDate.parse(c.getString("start")); val end = start.plusDays(c.getLong("days") - 1)
        val unknown = c.getJSONArray("unknownIndexes").let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        for ((name, tau) in listOf("atl" to LoadTrends.ACUTE_TAU_DAYS, "ctl" to LoadTrends.CHRONIC_TAU_DAYS)) {
            val s = LoadTrends.ewma(history(c), start, end, tau).v()
            val exp = c.getJSONObject("expected").getJSONArray(name).doubles()
            s.points.forEachIndexed { i, p ->
                assertEquals("$name day $i", exp[i], p.value!!, c.getDouble("tolerance"))
                assertEquals(i in unknown, p.status == DayStatus.UNKNOWN)
            }
            assertEquals(unknown.size, s.unknownDays)
        }
        assertTrue(history(c).values.any { it === DayLoad.Rest })
    }

    @Test fun ewmaWithNoHistoryIsInsufficient() {
        assertTrue(LoadTrends.ewma(emptyMap(), LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 10), 7.0) is Metric.Insufficient)
    }

    @Test fun monotonyAndStrain() {
        val c = g.getJSONObject("ewma"); val m = g.getJSONObject("monotony"); val e = m.getJSONObject("expected")
        val r = LoadTrends.monotonyStrain(history(c), LocalDate.parse(m.getString("lastDay"))).v()
        assertEquals(e.getDouble("weekly"), r.weeklyLoad, 1e-9); assertEquals(e.getDouble("monotony"), r.monotony, 1e-9); assertEquals(e.getDouble("strain"), r.strain, 1e-9)
        val missing = LoadTrends.monotonyStrain(history(c), LocalDate.parse(g.getJSONObject("monotonyMissing").getString("lastDay")))
        assertTrue(missing is Metric.Insufficient)
    }

    @Test fun driftDecouplingEfficiency() {
        val c = g.getJSONObject("physiology"); val e = c.getJSONObject("expected")
        val hr = segs(c, "hr"); val sp = segs(c, "speed")
        val w = SteadyWindow(c.getDouble("startSec"), c.getDouble("endSec"), c.getDouble("warmupSec"))
        assertEquals(e.getDouble("driftPercent"), Physiology.heartRateDrift(hr, w).v().driftPercent, 1e-9)
        assertEquals(e.getDouble("decouplingPercent"), Physiology.aerobicDecoupling(hr, sp, w).v().decouplingPercent, 1e-9)
        val ef = Physiology.aerobicEfficiency(hr, sp, w) as Metric.Value
        assertEquals(e.getDouble("efficiency"), ef.value.efficiency, 1e-9); assertEquals(e.getDouble("pairedCoverage"), ef.quality.coverage, 1e-12)
        val tooShort = Physiology.heartRateDrift(hr, SteadyWindow(0.0, 900.0))
        assertTrue(tooShort is Metric.Insufficient)
        assertTrue(Physiology.aerobicDecoupling(hr, emptyList(), w) is Metric.Insufficient)
    }

    @Test fun criticalSpeedAndPower() {
        fun efforts(a: JSONArray) = (0 until a.length()).map { val p = a.getJSONArray(it); MaxEffort(p.getDouble(0), p.getDouble(1)) }
        val cs = g.getJSONObject("criticalSpeed"); val e = cs.getJSONObject("expected")
        val f = CriticalModels.criticalSpeed(efforts(cs.getJSONArray("efforts"))).v()
        assertEquals(e.getDouble("cs"), f.rate, 1e-9); assertEquals(e.getDouble("dPrime"), f.reserve, 1e-6); assertEquals(e.getDouble("r2"), f.r2, 1e-9)
        val cp = g.getJSONObject("criticalPower"); val pe = cp.getJSONObject("expected")
        val p = CriticalModels.criticalPower(efforts(cp.getJSONArray("efforts"))).v()
        assertEquals(pe.getDouble("cp"), p.rate, 1e-9); assertEquals(pe.getDouble("wPrime"), p.reserve, 1e-6); assertEquals(pe.getDouble("r2"), p.r2, 1e-9)
    }

    @Test fun criticalModelsRefuseInsufficientEfforts() {
        assertTrue(CriticalModels.criticalSpeed(listOf(MaxEffort(300.0, 1400.0), MaxEffort(600.0, 2600.0))) is Metric.Insufficient)
        assertTrue(CriticalModels.criticalSpeed(listOf(MaxEffort(300.0, 1400.0), MaxEffort(310.0, 1440.0), MaxEffort(320.0, 1500.0))) is Metric.Insufficient)
        assertTrue(CriticalModels.criticalSpeed(listOf(MaxEffort(30.0, 200.0), MaxEffort(300.0, 1400.0), MaxEffort(600.0, 2600.0))) is Metric.Insufficient)
    }
}
