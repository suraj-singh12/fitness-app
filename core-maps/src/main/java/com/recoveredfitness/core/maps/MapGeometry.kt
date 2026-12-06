package com.recoveredfitness.core.maps

import com.recoveredfitness.core.domain.GeoPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class GeoBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double) {
    val centerLatitude: Double get() = (minLat + maxLat) / 2
    val centerLongitude: Double get() = (minLon + maxLon) / 2
    val latitudeSpan: Double get() = maxLat - minLat
    val longitudeSpan: Double get() = maxLon - minLon
}

object TrackGeometry {
    fun bounds(points: List<GeoPoint>, paddingFraction: Double = 0.08): GeoBounds? {
        if (points.isEmpty()) return null
        val unwrappedLongitudes = unwrapLongitudes(points)
        var minLat = points.minOf { it.latitudeDegrees }; var maxLat = points.maxOf { it.latitudeDegrees }
        var minLon = unwrappedLongitudes.min(); var maxLon = unwrappedLongitudes.max()
        val latPad = max((maxLat - minLat) * paddingFraction, 0.0005)
        val lonPad = max((maxLon - minLon) * paddingFraction, 0.0005)
        minLat = (minLat - latPad).coerceAtLeast(-90.0); maxLat = (maxLat + latPad).coerceAtMost(90.0)
        minLon -= lonPad; maxLon += lonPad
        return GeoBounds(minLat, minLon, maxLat, maxLon)
    }

    /** Converts longitude input to a continuous series relative to the first point, minimizing ±180 jumps. */
    fun unwrapLongitudes(points: List<GeoPoint>): List<Double> {
        if (points.isEmpty()) return emptyList()
        val out = mutableListOf(points.first().longitudeDegrees)
        for (i in 1 until points.size) {
            val priorRaw = points[i - 1].longitudeDegrees
            val raw = points[i].longitudeDegrees
            val shortestDelta = ((raw - priorRaw + 540.0) % 360.0) - 180.0
            out += out.last() + shortestDelta
        }
        return out
    }

    /** Splits a track where consecutive raw longitudes cross the antimeridian so renderers do not draw a world-spanning line. */
    fun splitAtAntimeridian(points: List<GeoPoint>): List<List<GeoPoint>> {
        if (points.size <= 1) return listOf(points)
        val segments = mutableListOf<MutableList<GeoPoint>>()
        var current = mutableListOf(points.first())
        for (i in 1 until points.size) {
            val previous = points[i - 1]; val point = points[i]
            if (kotlin.math.abs(point.longitudeDegrees - previous.longitudeDegrees) > 180.0) {
                segments += current
                current = mutableListOf()
            }
            current += point
        }
        segments += current
        return segments.map { it.toList() }
    }

    /** Ramer-Douglas-Peucker simplification in planar longitude/latitude space. Input order is preserved. */
    fun simplify(points: List<GeoPoint>, toleranceDegrees: Double): List<GeoPoint> {
        if (points.size <= 2) return points
        fun perpendicularDistance(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
            val dx = b.longitudeDegrees - a.longitudeDegrees
            val dy = b.latitudeDegrees - a.latitudeDegrees
            val length = sqrt(dx * dx + dy * dy)
            if (length == 0.0) return sqrt((p.longitudeDegrees - a.longitudeDegrees) * (p.longitudeDegrees - a.longitudeDegrees) + (p.latitudeDegrees - a.latitudeDegrees) * (p.latitudeDegrees - a.latitudeDegrees))
            return abs(dy * p.longitudeDegrees - dx * p.latitudeDegrees + b.longitudeDegrees * a.latitudeDegrees - b.latitudeDegrees * a.longitudeDegrees) / length
        }
        var maxDistance = 0.0; var index = 0
        for (i in 1 until points.lastIndex) {
            val d = perpendicularDistance(points[i], points.first(), points.last())
            if (d > maxDistance) { maxDistance = d; index = i }
        }
        return if (maxDistance > toleranceDegrees) {
            val left = simplify(points.subList(0, index + 1), toleranceDegrees)
            val right = simplify(points.subList(index, points.size), toleranceDegrees)
            left.dropLast(1) + right
        } else listOf(points.first(), points.last())
    }
}
