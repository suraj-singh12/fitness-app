package com.recoveredfitness.core.maps

import com.recoveredfitness.core.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeometryTest {
    @Test
    fun `bounds include padding and center`() {
        val bounds = TrackGeometry.bounds(listOf(GeoPoint(0, 51.5, 0.0), GeoPoint(1, 51.6, 0.1)))!!
        assertTrue(bounds.centerLatitude in 51.54..51.56)
        assertTrue(bounds.latitudeSpan > 0.1)
    }

    @Test
    fun `simplification keeps endpoints and removes collinear noise`() {
        val points = listOf(GeoPoint(0, 0.0, 0.0), GeoPoint(1, 0.00001, 0.5), GeoPoint(2, 0.0, 1.0))
        val simplified = TrackGeometry.simplify(points, 0.0001)
        assertEquals(2, simplified.size)
        assertEquals(points.first(), simplified.first())
        assertEquals(points.last(), simplified.last())
    }
}
