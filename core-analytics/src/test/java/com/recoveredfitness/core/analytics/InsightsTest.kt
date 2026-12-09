package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.of(2025, 6, 30)
    private fun millisOf(day: LocalDate, hour: Int = 8) = day.atTime(hour, 0).toInstant(utc).toEpochMilli()
    private val metersPerDegree = 111_194.9

    /** A straight northbound track at [speed] m/s sampled at 1 Hz. [speedAt] lets a test change speed over time. */
    private fun track(start: Long, seconds: Int, speed: Double): List<GeoPoint> =
        (0..seconds).map { GeoPoint(start + it * 1000L, 51.0 + it * speed / metersPerDegree, 0.0, 100.0, 5f) }

    private fun input(id: String, day: LocalDate, seconds: Int, speed: Double = 3.0, rpe: Int? = null, type: ActivityType = ActivityType.RUN,
                      hr: (Int) -> Double? = { null }, manual: Boolean = false, pauses: List<PauseInterval> = emptyList(), withTrack: Boolean = true): InsightInput {
        val start = millisOf(day)
        val pts = if (withTrack && !manual) track(start, seconds, speed) else emptyList()
        val readings = (0..seconds).mapNotNull { s -> hr(s)?.let { TimedReading(start + s * 1000L, it) } }
        return InsightInput(id, id, type, start, start + seconds * 1000L, seconds * 1000L, rpe, manual, pauses, { pts }, { readings }, { emptyList() })
    }

    @Test fun `no activities gives an insufficient result with a reason, never zeros`() {
        val r = Insights.trainingLoad(emptyList(), today, utc, null)
        assertTrue(r.acute is Metric.Insufficient); assertTrue(r.chronic is Metric.Insufficient); assertNull(r.latestAcute); assertNull(r.balance)
        assertTrue((r.acute as Metric.Insufficient).reason.contains("no activities"))
    }

    @Test fun `activities without rating or heart rate are listed and never counted as zero load`() {
        val r = Insights.trainingLoad(listOf(input("a", today.minusDays(2), 1800)), today, utc, hrMax = 190.0)
        assertTrue(r.acute is Metric.Insufficient)
        assertEquals(listOf("a"), r.activitiesWithoutLoad.map { it.id })
        assertTrue((r.acute as Metric.Insufficient).reason.contains("no complete training day"))
    }

    @Test fun `session RPE load follows the EWMA definition with rest days after the first tracked day`() {
        val first = today.minusDays(3)
        val r = Insights.trainingLoad(listOf(input("a", first, 3600, rpe = 5)), today, utc, null, windowDays = 30)
        val acute = (r.acute as Metric.Value).value
        val load = 5 * 60.0
        val alpha = 1 - Math.exp(-1.0 / 7)
        var x = load * alpha
        assertEquals(DayStatus.LOAD, acute.points.first { it.date == first }.status)
        assertEquals(x, acute.points.first { it.date == first }.value!!, 1e-9)
        repeat(3) { x += (0.0 - x) * alpha }
        assertEquals(x, r.latestAcute!!, 1e-9)
        assertEquals(DayStatus.REST, acute.points.last().status)
        assertEquals(DayStatus.UNKNOWN, acute.points.first().status)
        assertEquals(LoadSource.SESSION_RPE, r.loads.single().source)
        assertEquals(r.latestChronic!! - r.latestAcute!!, r.balance!!, 1e-12)
        assertTrue(r.monotonyStrain is Metric.Insufficient || r.monotonyStrain is Metric.Value)
    }

    @Test fun `load methods stay separate and a partially observed day is unknown`() {
        val steadyHr = { _: Int -> 150.0 }
        val list = listOf(
            input("hr", today.minusDays(4), 1800, hr = steadyHr),
            input("none", today.minusDays(2), 1800),
            input("partial", today.minusDays(2), 1800, hr = steadyHr),
            input("rated", today.minusDays(1), 1800, rpe = 4)
        )
        val r = Insights.trainingLoad(list, today, utc, hrMax = 190.0, windowDays = 30, source = LoadSource.EDWARDS_TRIMP)
        assertEquals(listOf("hr", "partial"), r.loads.map { it.activityId })
        assertEquals(listOf("none", "rated"), r.activitiesWithoutLoad.map { it.id })
        val rated = Insights.trainingLoad(list, today, utc, hrMax = 190.0)
        assertEquals(listOf("rated"), rated.loads.map { it.activityId })
        val banister = Insights.trainingLoad(list, today, utc, hrMax = 190.0,
            source = LoadSource.BANISTER_TRIMP, hrRest = 60.0, sex = Sex.FEMALE)
        assertEquals(listOf("hr", "partial"), banister.loads.map { it.activityId })
        assertTrue(r.loads.first().value != banister.loads.first().value)
        val pts = (r.acute as Metric.Value).value.points
        assertEquals(DayStatus.UNKNOWN, pts.first { it.date == today.minusDays(2) }.status)
        assertEquals(DayStatus.REST, pts.first { it.date == today.minusDays(3) }.status)
        // an unknown day anywhere in the last 7 makes monotony insufficient instead of guessing
        assertTrue(r.monotonyStrain is Metric.Insufficient)
    }

    @Test fun `heart rate with too little coverage is not used for load`() {
        val sparse = { s: Int -> if (s < 300) 150.0 else null }
        val r = Insights.trainingLoad(listOf(input("sparse", today.minusDays(1), 1800, hr = sparse)), today, utc, hrMax = 190.0, source = LoadSource.EDWARDS_TRIMP)
        assertTrue(r.loads.isEmpty()); assertEquals(1, r.activitiesWithoutLoad.size)
    }

    @Test fun `models without the required profile avoid reading sensor history`() {
        val start = millisOf(today)
        val a = InsightInput("local", null, ActivityType.RUN, start, start + 60_000, 60_000, 6, false,
            emptyList(), { emptyList() }, { error("heart-rate samples are unnecessary") }, { emptyList() })
        val result = Insights.activityLoad(a, LoadSource.SESSION_RPE, null) as Metric.Value
        assertEquals(6.0, result.value, 1e-9)
        assertTrue(Insights.activityLoad(a, LoadSource.EDWARDS_TRIMP, null) is Metric.Insufficient)
        assertTrue(Insights.activityLoad(a, LoadSource.BANISTER_TRIMP, 190.0) is Metric.Insufficient)
    }

    @Test fun `monotony and strain appear once seven days are known`() {
        val list = (0..6).map { input("d$it", today.minusDays(it.toLong()), 1800, rpe = 3 + it % 3) }
        val r = Insights.trainingLoad(list, today, utc, null)
        val ms = (r.monotonyStrain as Metric.Value).value
        assertTrue(ms.monotony > 0); assertEquals(ms.weeklyLoad * ms.monotony, ms.strain, 1e-9)
    }

    @Test fun `steady effort gives no drift and no decoupling and distance efforts match the pace`() {
        val a = input("steady", today, 2400, speed = 3.0, hr = { 150.0 })
        val i = Insights.activityInsight(a)
        assertEquals(0.0, (i.drift as Metric.Value).value.driftPercent, 1e-6)
        assertEquals(0.0, (i.decoupling as Metric.Value).value.decouplingPercent, 0.5)
        assertEquals("m/s per bpm", i.outputUnit)
        assertEquals(0.02, (i.efficiency as Metric.Value).value.efficiency, 0.001)
        val k1 = i.efforts.first { it.targetMeters == 1000.0 }
        assertEquals(1000.0 / 3.0, k1.durationSec, 1.0)
        assertTrue(i.efforts.none { it.targetMeters > 7200 })
    }

    @Test fun `rising heart rate at constant pace shows drift and positive decoupling`() {
        val a = input("drift", today, 2400, speed = 3.0, hr = { s -> if (s < 1200) 140.0 else 150.0 })
        val i = Insights.activityInsight(a)
        val drift = (i.drift as Metric.Value).value
        assertTrue(drift.driftPercent in 4.0..9.0)
        val dec = (i.decoupling as Metric.Value).value
        assertTrue(dec.decouplingPercent in 3.0..8.0)
        assertTrue(dec.firstEfficiency > dec.secondEfficiency)
    }

    @Test fun `a short activity or missing heart rate gives insufficient with the reason`() {
        val short = Insights.activityInsight(input("short", today, 600, hr = { 150.0 }))
        assertTrue((short.drift as Metric.Insufficient).reason.contains("shorter than"))
        val noHr = Insights.activityInsight(input("nohr", today, 2400))
        assertEquals("no heart rate recorded", (noHr.drift as Metric.Insufficient).reason)
        assertTrue(noHr.efforts.isNotEmpty())
    }

    @Test fun `a manual activity has no track based insight`() {
        val i = Insights.activityInsight(input("m", today, 3600, manual = true))
        assertTrue(i.efforts.isEmpty()); assertTrue(i.decoupling is Metric.Insufficient); assertTrue((i.decoupling as Metric.Insufficient).reason.contains("no location track"))
    }

    @Test fun `a ride gets no distance efforts but still gets drift when it has heart rate`() {
        val i = Insights.activityInsight(input("ride", today, 2400, speed = 8.0, type = ActivityType.RIDE, hr = { 140.0 }))
        assertTrue(i.efforts.isEmpty()); assertNotNull(i.effortsNote); assertTrue(i.drift is Metric.Value)
    }

    @Test fun `a paused interval is excluded and does not distort the pace`() {
        val start = millisOf(today)
        val pause = PauseInterval(0, PauseType.MANUAL, start + 1000_000L, 0, start + 1200_000L, 200_000L)
        val a = input("p", today, 2800, speed = 3.0, hr = { 150.0 }, pauses = listOf(pause))
        val i = Insights.activityInsight(a)
        assertTrue(i.drift is Metric.Value)
    }

    @Test fun `personal bests take the fastest time per distance and recordsFor flags the improvement`() {
        val slow = input("slow", today.minusDays(10), 2000, speed = 3.0)
        val fast = input("fast", today.minusDays(2), 2000, speed = 3.5)
        val board = Insights.personalBests(listOf(slow, fast))
        assertEquals("fast", board.bests.first { it.targetMeters == 1000.0 }.activityId)
        assertEquals(1000.0 / 3.5, board.bests.first { it.targetMeters == 1000.0 }.durationSec, 1.0)
        val records = Insights.recordsFor(board, "fast")
        assertTrue(records.isNotEmpty() && records.all { !it.isFirst && it.previousBest!! > it.value })
        assertTrue(Insights.recordsFor(board, "slow").isEmpty())
        // the only activity holding a distance has a first effort, not an improvement
        val onlyBoard = Insights.personalBests(listOf(slow))
        assertTrue(Insights.recordsFor(onlyBoard, "slow").all { it.isFirst })
    }

    @Test fun `manual and trackless activities are skipped by the board and counted`() {
        val board = Insights.personalBests(listOf(input("m", today, 3600, manual = true), input("t", today, 3600, withTrack = false), input("ok", today, 1500)))
        assertEquals(1, board.activitiesScanned); assertEquals(2, board.activitiesSkipped)
    }

    @Test fun `critical speed is recovered from efforts that follow the model and ignores efforts over twenty minutes`() {
        val cs = 4.0; val dPrime = 100.0
        fun runAt(id: String, meters: Double): InsightInput { val t = (meters - dPrime) / cs; return input(id, today.minusDays(meters.toLong() / 1000), Math.ceil(t).toInt() + 1, speed = meters / t) }
        val board = Insights.personalBests(listOf(runAt("a", 1000.0), runAt("b", 1609.344), runAt("c", 3000.0), runAt("d", 5000.0)))
        val r = Insights.criticalSpeed(board)
        val fit = (r.fit as Metric.Value).value
        assertEquals(cs, fit.rate, 0.1); assertEquals(dPrime, fit.reserve, 15.0)
        assertTrue(r.efforts.all { it.durationSec <= 1200.0 })
    }

    @Test fun `critical speed needs three efforts and says what is missing`() {
        val board = Insights.personalBests(listOf(input("a", today, 400, speed = 4.0)))
        val r = Insights.criticalSpeed(board).fit as Metric.Insufficient
        assertTrue(r.reason.contains("three distances")); assertEquals(listOf("maximal efforts"), r.missing)
    }

    private fun indoor(power: (Int) -> Double?, hr: (Int) -> Double?, seconds: Int = 3000): InsightInput {
        val start = millisOf(today)
        val hrs = (0..seconds).mapNotNull { t -> hr(t)?.let { TimedReading(start + t * 1000L, it) } }
        val pw = (0..seconds).mapNotNull { t -> power(t)?.let { TimedReading(start + t * 1000L, it) } }
        return InsightInput("in", "in", ActivityType.INDOOR_RIDE, start, start + seconds * 1000L, seconds * 1000L, null, false, emptyList(), { emptyList() }, { hrs }, { pw })
    }

    @Test fun `an indoor ride with power and heart rate but no track gets efficiency and decoupling from power`() {
        val r = Insights.activityInsight(indoor({ 200.0 }, { t -> if (t < 1800) 140.0 else 150.0 }))
        assertEquals("W per bpm", r.outputUnit)
        val d = (r.decoupling as Metric.Value).value; val e = (r.efficiency as Metric.Value).value
        assertTrue(d.decouplingPercent > 0); assertTrue(e.efficiency in 1.2..1.5)
        assertTrue(r.efforts.isEmpty())
    }

    @Test fun `an indoor ride with too little power coverage still reports that no output is available`() {
        val r = Insights.activityInsight(indoor({ t -> if (t < 600) 200.0 else null }, { 140.0 }))
        assertTrue(r.decoupling is Metric.Insufficient); assertNull(r.outputUnit)
    }
}
