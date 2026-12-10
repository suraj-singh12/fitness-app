package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zones per activity, normalized power, power bests, critical power and race estimates, checked against hand-computed values. */
class TrainingIntelligenceTest {
    private val start = 1_700_000_000_000L

    private fun ride(id: String, seconds: Int, hr: (Int) -> Double? = { null }, power: (Int) -> Double? = { null }, pauses: List<PauseInterval> = emptyList(), activeSec: Int = seconds) =
        InsightInput(id, id, ActivityType.INDOOR_RIDE, start, start + seconds * 1000L, activeSec * 1000L, null, false, pauses, { emptyList() },
            { (0 until seconds).mapNotNull { s -> hr(s)?.let { TimedReading(start + s * 1000L, it) } } },
            { (0 until seconds).mapNotNull { s -> power(s)?.let { TimedReading(start + s * 1000L, it) } } })

    @Test fun `heart rate zones split time by percent of maximum and need a maximum`() {
        // 600 s at 90 bpm (45%), 600 s at 150 bpm (75% of 200), 600 s at 190 bpm (95%)
        val a = ride("z", 1800, hr = { s -> when { s < 600 -> 90.0; s < 1200 -> 150.0; else -> 190.0 } })
        val z = (Insights.heartRateZones(a, 200.0) as Metric.Value).value.zones.secondsPerZone
        assertEquals(600.0, z[0], 1e-6); assertEquals(600.0, z[3], 1e-6); assertEquals(600.0, z[5], 1e-6); assertEquals(0.0, z[1], 1e-6)
        assertTrue(Insights.heartRateZones(a, null) is Metric.Insufficient)
        assertTrue(Insights.heartRateZones(ride("none", 600), 200.0) is Metric.Insufficient)
    }

    @Test fun `zones are not reported when heart rate covers less than 80 percent of active time`() {
        val a = ride("sparse", 1000, hr = { s -> if (s < 500) 150.0 else null })
        val r = Insights.heartRateZones(a, 200.0)
        assertTrue(r is Metric.Insufficient && r.reason.contains("below 80%"))
    }

    @Test fun `power zones use Coggan levels of FTP`() {
        val a = ride("p", 600, power = { s -> if (s < 300) 100.0 else 250.0 })
        val z = (Insights.powerZones(a, 250.0) as Metric.Value).value.zones.secondsPerZone
        assertEquals(7, z.size)
        assertEquals(300.0, z[0], 1e-6)   // 100 W is 40% FTP
        assertEquals(300.0, z[3], 1e-6)   // 250 W is 100% FTP
        assertTrue(Insights.powerZones(a, null) is Metric.Insufficient)
    }

    @Test fun `normalized power of a constant effort equals the average and variability index is one`() {
        val r = (Insights.normalizedPower(ride("c", 1800, power = { 200.0 })) as Metric.Value).value
        assertEquals(200.0, r.normalizedPower, 1e-6); assertEquals(1.0, r.variabilityIndex, 1e-9)
    }

    @Test fun `normalized power of alternating blocks is above the average`() {
        // 60 s at 100 W then 60 s at 300 W repeated for 30 minutes. average 200 W. 30 s windows alternate between pure and mixed blocks.
        val r = (Insights.normalizedPower(ride("v", 1800, power = { s -> if ((s / 60) % 2 == 0) 100.0 else 300.0 })) as Metric.Value).value
        assertEquals(200.0, r.averagePower, 1e-6)
        assertTrue("NP ${r.normalizedPower}", r.normalizedPower > 200.0 && r.variabilityIndex > 1.0)
    }

    @Test fun `normalized power is insufficient for a short ride and skips windows that span a pause`() {
        assertTrue(Insights.normalizedPower(ride("short", 600, power = { 200.0 })) is Metric.Insufficient)
        val pause = PauseInterval(0, PauseType.MANUAL, start + 900_000L, 0, start + 960_000L, 60_000L)
        val withPause = Insights.normalizedPower(ride("pause", 2000, power = { 200.0 }, pauses = listOf(pause), activeSec = 1940)) as Metric.Value
        // Data is 0..900 s and 960..2000 s. A 30 s window needs 30 gap-free bins: 900 - 29 = 871 windows, then 1040 - 29 = 1011.
        assertEquals(871 + 1011, withPause.value.windowSeconds)
    }

    @Test fun `power bests take the best mean over a window and critical power fits a linear work-time model`() {
        // CP 250 W and W' 20 kJ: a t second maximal effort averages 250 + 20000 / t
        fun effort(id: String, t: Int) = ride(id, t + 60, power = { s -> if (s < 60) 50.0 else 250.0 + 20000.0 / t })
        val acts = listOf(180, 300, 600, 1200).map { effort("e$it", it) }
        val board = Insights.powerBests(acts)
        assertEquals(250.0 + 20000.0 / 300, board.bests.first { it.durationSec == 300.0 }.watts, 1e-6)
        val cp = (Insights.criticalPower(board).fit as Metric.Value).value
        assertEquals(250.0, cp.rate, 1e-3); assertEquals(20000.0, cp.reserve, 1.0)
    }

    @Test fun `power bests and critical power are insufficient without power`() {
        val board = Insights.powerBests(listOf(ride("n", 600)))
        assertTrue(board.bests.isEmpty()); assertEquals(1, board.activitiesWithoutPower)
        assertTrue(Insights.criticalPower(board).fit is Metric.Insufficient)
    }

    @Test fun `race predictions follow Riegel from the longest best effort and stay within the extrapolation limit`() {
        val board = PersonalBestBoard(listOf(PersonalBest(1000.0, 240.0, "a", null, 0), PersonalBest(5000.0, 1200.0, "b", null, 0)), 2, 0, emptyMap())
        val r = Insights.racePredictions(board)
        assertEquals(listOf(10000.0, 21097.5, 42195.0), r.predictions.map { it.targetMeters })
        assertEquals(1200.0 * Math.pow(2.0, 1.06), r.predictions[0].predictedSec, 1e-6)
        assertEquals(5000.0, r.predictions[0].basisMeters, 0.0)
        val short = Insights.racePredictions(PersonalBestBoard(listOf(PersonalBest(400.0, 90.0, "a", null, 0)), 1, 0, emptyMap()))
        assertTrue(short.predictions.isEmpty() && short.note != null)
    }
}
