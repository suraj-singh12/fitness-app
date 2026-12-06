package com.recoveredfitness.core.maps

import com.recoveredfitness.core.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackGeometryTest {
    @Test
    fun `empty single repeated and high latitude bounds are safe`() {
        assertNull(TrackGeometry.bounds(emptyList()))
        val single = TrackGeometry.bounds(listOf(GeoPoint(0, 89.9, 179.9)))!!
        assertTrue(single.minLat >= -90.0 && single.maxLat <= 90.0)
        val repeated = TrackGeometry.bounds(listOf(GeoPoint(0, 0.0, 0.0), GeoPoint(1, 0.0, 0.0)))!!
        assertTrue(repeated.latitudeSpan > 0.0 && repeated.longitudeSpan > 0.0)
    }

    @Test
    fun `antimeridian longitudes unwrap through shortest continuous path`() {
        val points = listOf(GeoPoint(0, 10.0, 179.9), GeoPoint(1, 10.0, -179.9), GeoPoint(2, 10.0, -179.8))
        val unwrapped = TrackGeometry.unwrapLongitudes(points)
        assertEquals(180.1, unwrapped[1], 0.0001)
        assertEquals(180.2, unwrapped[2], 0.0001)
    }

    @Test
    fun `antimeridian track splits renderer segments without world spanning line`() {
        val segments = TrackGeometry.splitAtAntimeridian(listOf(GeoPoint(0, 10.0, 179.9), GeoPoint(1, 10.0, -179.9), GeoPoint(2, 10.0, -179.8)))
        assertEquals(2, segments.size)
        assertEquals(1, segments[0].size)
        assertEquals(2, segments[1].size)
    }

    @Test
    fun `simplification preserves endpoints`() {
        val points = (0 until 20).map { GeoPoint(it.toLong(), 0.0, it * 0.001) }
        val simplified = TrackGeometry.simplify(points, 0.00001)
        assertEquals(points.first(), simplified.first())
        assertEquals(points.last(), simplified.last())
    }
}
