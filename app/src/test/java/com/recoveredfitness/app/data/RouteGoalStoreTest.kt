package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.SavedRoute
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RouteGoalStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `route geometry and weekly goal persist independently`() {
        val database = RecoveredFitnessDatabase(context)
        val routes = RouteStore(database)
        val goals = GoalStore(database)
        val route = SavedRoute("route-a", "Test route", 10, listOf(GeoPoint(0, 51.5, 0.0), GeoPoint(0, 51.501, 0.001)))
        routes.saveRoute(route)
        goals.saveWeeklyDistanceGoal(25_000.0)
        assertEquals(2, routes.loadRoute("route-a")!!.points.size)
        assertEquals(25_000.0, goals.weeklyDistanceGoal()!!.targetValue, 0.001)
        database.close()
    }
}
