package com.recoveredfitness.app.data

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity

fun sampleActivity(id: String, started: Long = 1_000): RecordedActivity {
    val metrics = ActivityMetrics(10_000, 9_000, 100.0, 1.0, 2.0, 0.1, 0.11, 1.0, 9_500)
    return RecordedActivity(
        ActivitySummary(id, ActivityType.RUN, started, started + 10_000, metrics, emptyList()),
        listOf(GeoPoint(started, 51.5, 0.0), GeoPoint(started + 10_000, 51.5001, 0.0))
    )
}
