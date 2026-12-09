package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeAdjustedPaceTest {
    private fun run(grade: Double, missing: Boolean = false, paused: Boolean = false, type: ActivityType = ActivityType.RUN): InsightInput {
        val pauseStart = 100_000L
        val pauseEnd = 160_000L
        val points = (0..200).map { i ->
            val distance = i * 3.0
            val time = i * 1000L + if (paused && i >= 100) 60_000L else 0L
            GeoPoint(time, distance / 111_194.92664, 0.0,
                if (missing && i > 40) null else 100.0 + grade * distance, 4f)
        }
        val pauses = if (paused) listOf(PauseInterval(0, PauseType.MANUAL, pauseStart, pauseStart, pauseEnd, 60_000)) else emptyList()
        return InsightInput("run", null, type, 0, points.last().timestampMillis, 200_000, null, false,
            pauses, { points }, { emptyList() }, { emptyList() })
    }

    @Test fun flatAndHillsFollowTheEnergyCurve() {
        val flat = (GradeAdjustedPace.estimate(run(0.0)) as Metric.Value).value
        val up = (GradeAdjustedPace.estimate(run(0.10)) as Metric.Value).value
        val down = (GradeAdjustedPace.estimate(run(-0.10)) as Metric.Value).value
        assertEquals(1000.0 / 3.0, flat, 0.1)
        assertEquals(1000.0 / 3.0 * 3.6 / 5.968214, up, 0.1)
        assertTrue(up < flat && down > flat)
    }

    @Test fun pausedTimeDoesNotMakeTheEstimateSlower() {
        val result = GradeAdjustedPace.estimate(run(0.0, paused = true)) as Metric.Value
        assertEquals(1000.0 / 3.0, result.value, 0.1)
        assertTrue(result.quality.coverage in 0.8..1.0)
    }

    @Test fun insufficientElevationAndUnsupportedSportsHaveNoEstimate() {
        assertTrue(GradeAdjustedPace.estimate(run(0.10, missing = true)) is Metric.Insufficient)
        assertTrue(GradeAdjustedPace.estimate(run(0.45)) is Metric.Insufficient)
        assertTrue(GradeAdjustedPace.estimate(run(0.10, type = ActivityType.RIDE)) is Metric.Insufficient)
    }
}
