package com.recoveredfitness.app.health

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.IntegrationExportStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.sampleActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Local duplicate prevention for D-022. Provider-side idempotence needs a device with Health Connect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthExportCoordinatorTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    @Before fun clean() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `second export request is refused after a success and the exporter runs once`() = runBlocking {
        val db = RecoveredFitnessDatabase(context); ActivityStore(db).saveActivity(sampleActivity("a"))
        val coordinator = HealthExportCoordinator(IntegrationExportStore(db))
        var calls = 0
        assertEquals(HealthExportOutcome.Exported, coordinator.exportOnce("a") { calls++; Result.success(Unit) })
        assertEquals(HealthExportOutcome.AlreadyExported, coordinator.exportOnce("a") { calls++; Result.success(Unit) })
        assertEquals(1, calls)
        db.close()
    }

    @Test
    fun `failed export is not marked and can be retried`() = runBlocking {
        val db = RecoveredFitnessDatabase(context); ActivityStore(db).saveActivity(sampleActivity("a"))
        val store = IntegrationExportStore(db)
        val coordinator = HealthExportCoordinator(store)
        val failed = coordinator.exportOnce("a") { Result.failure(IllegalStateException("provider down")) }
        assertEquals("provider down", (failed as HealthExportOutcome.Failed).message)
        assertFalse(store.alreadyExported("a", "health_connect"))
        assertEquals(HealthExportOutcome.Exported, coordinator.exportOnce("a") { Result.success(Unit) })
        db.close()
    }

    @Test
    fun `concurrent request while an export runs is refused`() = runBlocking {
        val db = RecoveredFitnessDatabase(context); ActivityStore(db).saveActivity(sampleActivity("a"))
        val coordinator = HealthExportCoordinator(IntegrationExportStore(db))
        val gate = CompletableDeferred<Unit>()
        val first = async { coordinator.exportOnce("a") { gate.await(); Result.success(Unit) } }
        yield()
        assertEquals(HealthExportOutcome.InProgress, coordinator.exportOnce("a") { Result.success(Unit) })
        gate.complete(Unit)
        assertTrue(first.await() is HealthExportOutcome.Exported)
        db.close()
    }
}
