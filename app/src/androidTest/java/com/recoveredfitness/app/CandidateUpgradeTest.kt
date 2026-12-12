package com.recoveredfitness.app

import androidx.test.platform.app.InstrumentationRegistry
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Invoked in two separate installations on the same disposable emulator. */
class CandidateUpgradeTest {
    private val historical = RecordedActivity(
        ActivitySummary("acceptance-upgrade", ActivityType.WALK, 1_000, 11_000,
            ActivityMetrics(10_000, 10_000, 16.0, 1.0, 0.0, 1.6, 1.6, 1.6), emptyList(), name = "Upgrade walk"),
        listOf(GeoPoint(1_000, 0.0, 0.0), GeoPoint(11_000, 0.00014, 0.0)),
        provenance = CalculationProvenance("activity-calc/2", mapOf("activityType" to "WALK"), "existing-hash")
    )

    @Test fun seedPreviousApk() = withDatabase("before") { store ->
        check(store.loadActivity(historical.summary.id) == null)
        store.saveActivity(historical)
        assertEquals(historical, store.loadActivity(historical.summary.id))
    }

    @Test fun verifyRetainedActivity() = withDatabase("after") { store ->
        assertEquals(historical, store.loadActivity(historical.summary.id))
    }

    private fun withDatabase(phase: String, run: (ActivityStore) -> Unit) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("upgradePhase") == phase)
        RecoveredFitnessDatabase(InstrumentationRegistry.getInstrumentation().targetContext).use { run(ActivityStore(it)) }
    }
}
