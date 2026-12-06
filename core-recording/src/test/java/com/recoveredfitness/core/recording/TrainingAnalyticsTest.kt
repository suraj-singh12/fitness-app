package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class TrainingAnalyticsTest {
    private fun summary(id: String, start: Long, distance: Double, gain: Double = 0.0): ActivitySummary {
        val metrics = ActivityMetrics(3600_000, 3000_000, distance, gain, 0.0, distance / 3600, distance / 3000, 5.0)
        return ActivitySummary(id, ActivityType.RUN, start, start + 3600_000, metrics, emptyList())
    }

    @Test
    fun `history totals and personal records are derived independently`() {
        val activities = listOf(summary("a", 1_735_689_600_000, 5_000.0, 20.0), summary("b", 1_735_776_000_000, 10_000.0, 80.0))
        val history = TrainingAnalytics.history(activities)
        assertEquals(2, history.activityCount)
        assertEquals(15_000.0, history.totalDistanceMeters, 0.001)
        assertEquals(10_000.0, history.longestActivityMeters, 0.001)
        assertEquals(10_000.0, TrainingAnalytics.personalRecords(activities)["longestDistanceMeters"]!!, 0.001)
    }

    @Test
    fun `weekly and monthly grouping use activity start dates`() {
        val activities = listOf(summary("a", 1_735_689_600_000, 5_000.0), summary("b", 1_735_689_600_000 + 86_400_000, 7_000.0))
        val weekly = TrainingAnalytics.weekly(activities, ZoneId.of("UTC"))
        val monthly = TrainingAnalytics.monthly(activities, ZoneId.of("UTC"))
        assertEquals(1, weekly.size)
        assertEquals(12_000.0, weekly[0].distanceMeters, 0.001)
        assertEquals(1, monthly.size)
    }
}
