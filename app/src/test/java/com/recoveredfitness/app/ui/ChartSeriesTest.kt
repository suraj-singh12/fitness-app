package com.recoveredfitness.app.ui

import com.recoveredfitness.app.ui.components.indexAt
import com.recoveredfitness.app.ui.screens.WorkoutForm
import com.recoveredfitness.app.ui.screens.paceSeconds
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSeriesTest {
    private val points = (0..10).map { GeoPoint(it * 10_000L, 51.5 + it * 0.0009, 0.0, 10.0 * it, 5f, null) }

    @Test fun `saved speed chart reflects validated distance during acceleration`() {
        val positions = listOf(0, 2, 4, 8, 12).mapIndexed { index, meters ->
            GeoPoint(index * 1000L, meters / 111194.92664, 0.0, horizontalAccuracyMeters = 1f)
        }
        val charts = ChartSeriesBuilder.build(positions, emptyList())
        val speeds = charts.series.single { it.key == "speed" }.values
        assertNull(speeds.first())
        for (index in 1 until positions.size) {
            val intervalKmh = (charts.distanceMeters[index] - charts.distanceMeters[index - 1]) * 3.6
            assertEquals(intervalKmh, speeds[index]!!.toDouble(), 0.0001)
        }
    }

    @Test fun `distance grows monotonically and matches the haversine length`() {
        val c = ChartSeriesBuilder.build(points, emptyList())
        assertEquals(points.size, c.distanceMeters.size)
        assertTrue(c.distanceMeters.zipWithNext().all { (a, b) -> b > a })
        assertEquals(1_001.0, c.distanceMeters.last(), 3.0) // ten steps of 0.0009 degrees of latitude is about 1001 m
    }

    @Test fun `speed is distance over time and elevation follows altitude`() {
        val c = ChartSeriesBuilder.build(points, emptyList())
        val speed = c.series.single { it.key == "speed" }.values
        assertNull(speed[0])
        assertEquals(100.0 / 10.0 * 3.6, speed[5]!!.toDouble(), 0.5) // 0.0009 degrees of latitude is about 100 m per 10 s
        assertEquals(listOf(0f, 10f, 20f), c.series.single { it.key == "elevation" }.values.take(3))
    }

    @Test fun `heart rate is matched only within the tolerance and gaps stay null`() {
        val hr = listOf(0L to 120, 10_000L to 130, 60_000L to 150)
        val v = ChartSeriesBuilder.build(points, hr, hrToleranceMillis = 2_000).series.single { it.key == "hr" }.values
        assertEquals(120f, v[0]); assertEquals(130f, v[1]); assertNull(v[3]); assertEquals(150f, v[6])
        assertFalse(ChartSeriesBuilder.build(points, emptyList()).series.single { it.key == "hr" }.hasData)
    }

    @Test fun `missing altitude gives a series without data instead of zeros`() {
        val flat = points.map { GeoPoint(it.timestampMillis, it.latitudeDegrees, it.longitudeDegrees) }
        assertFalse(ChartSeriesBuilder.build(flat, emptyList()).series.single { it.key == "elevation" }.hasData)
    }

    @Test fun `chart position maps to a clamped point index`() {
        assertEquals(0, indexAt(-50f, 100f, 11)); assertEquals(5, indexAt(50f, 100f, 11)); assertEquals(10, indexAt(500f, 100f, 11)); assertEquals(0, indexAt(10f, 100f, 1))
    }

    @Test fun `formatting never shows a missing value as zero`() {
        assertEquals(Fmt.NONE, Fmt.pace(null)); assertEquals(Fmt.NONE, Fmt.pace(0.0)); assertEquals("5:30", Fmt.pace(330.0)); assertEquals("1:01:05", Fmt.duration(3_665_000)); assertEquals("1.50", Fmt.kilometres(1500.0))
    }

    @Test fun `human paced fields preserve seconds and supported fractional targets`() {
        assertEquals(315.0, paceSeconds("5:15"))
        assertEquals(329.5, paceSeconds("5:29.5"))
        assertEquals(329.5, paceSeconds("5:29,5"))
        assertNull(paceSeconds("5:60"))
        assertNull(paceSeconds("0:00"))
        assertNull(paceSeconds("5:3"))
        assertNull(paceSeconds("5:NaN"))
    }

    @Test fun `workout form builds blocks and rejects bad input`() {
        val (w, err) = WorkoutForm.build("4x3", ActivityType.RUN, "10", "4", "3", "2", "5", TargetKind.NONE, "", "", id = "x")
        assertNull(err); assertNotNull(w)
        assertEquals(3, w!!.blocks.size); assertEquals(4, w.blocks[1].repeats); assertEquals(10 * 60 + 4 * 300 + 5 * 60, w.plannedDurationSeconds)
        assertNotNull(WorkoutForm.build("", ActivityType.RUN, "1", "1", "1", "1", "1", TargetKind.NONE, "", "").second)
        assertNotNull(WorkoutForm.build("a", ActivityType.RUN, "x", "1", "1", "1", "1", TargetKind.NONE, "", "").second)
        assertNotNull(WorkoutForm.build("a", ActivityType.RUN, "1", "1", "0", "1", "1", TargetKind.NONE, "", "").second)
        assertNotNull(WorkoutForm.build("a", ActivityType.RIDE, "1", "1", "1", "1", "1", TargetKind.POWER_WATTS, "300", "200").second)
        val withTarget = WorkoutForm.build("a", ActivityType.RIDE, "0", "2", "5", "0", "0", TargetKind.POWER_WATTS, "250", "270").first!!
        assertEquals(1, withTarget.blocks.size); assertEquals(250.0, withTarget.blocks[0].steps[0].targetLow!!, 0.0)
    }
}
