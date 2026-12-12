package com.recoveredfitness.app.maps

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.maps.TrackGeometry
import kotlin.math.round
import kotlin.math.cos

/** Dependency-free offline track renderer. It deliberately draws geometry without copying or abusing tile services. */
class TrackCanvasView(context: Context) : View(context) {
    private var points: List<GeoPoint> = emptyList()
    private var trackLongitudes: List<Double> = emptyList()
    private val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.rgb(164, 225, 188) else Color.rgb(7, 83, 60); strokeWidth = 6f; style = Paint.Style.STROKE }
    private val endpointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 140, 70); style = Paint.Style.FILL }
    private val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 55, 55); style = Paint.Style.FILL }
    private val backgroundPaint = Paint().apply {
        color = if (dark) Color.rgb(27, 44, 34) else Color.rgb(237, 242, 236)
    }
    private val gridPaint = Paint().apply { color = if (dark) Color.rgb(53, 74, 61) else Color.rgb(214, 225, 216); strokeWidth = 1f }

    private var cursor: GeoPoint? = null
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 140, 20); style = Paint.Style.FILL }
    val cursorPosition: GeoPoint? get() = cursor
    private var breaks: Set<Int> = emptySet()
    fun setTrack(value: List<GeoPoint>, breaks: Set<Int> = emptySet()) {
        this.breaks = breaks
        points = value
        trackLongitudes = TrackGeometry.unwrapLongitudes(value)
        invalidate()
    }
    fun setCursor(point: GeoPoint?) { cursor = point; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        for (i in 1..4) {
            canvas.drawLine(width * i / 5f, 0f, width * i / 5f, height.toFloat(), gridPaint)
            canvas.drawLine(0f, height * i / 5f, width.toFloat(), height * i / 5f, gridPaint)
        }
        if (points.isEmpty()) return
        val minLat = points.minOf { it.latitudeDegrees }; val maxLat = points.maxOf { it.latitudeDegrees }
        val minLon = trackLongitudes.minOrNull() ?: return
        val maxLon = trackLongitudes.maxOrNull() ?: return
        val longitudeScale = cos(Math.toRadians((minLat + maxLat) / 2.0)).coerceAtLeast(0.2)
        val availableWidth = (width - 40f).coerceAtLeast(1f)
        val availableHeight = (height - 40f).coerceAtLeast(1f)
        val scale = minOf(availableWidth / ((maxLon - minLon) * longitudeScale).coerceAtLeast(0.00001),
            availableHeight / (maxLat - minLat).coerceAtLeast(0.00001))
        val centerLat = (maxLat + minLat) / 2
        val centerLon = (maxLon + minLon) / 2
        fun xy(p: GeoPoint, longitude: Double = p.longitudeDegrees + 360 * round((centerLon - p.longitudeDegrees) / 360)): Pair<Float, Float> {
            val x = width / 2f + ((longitude - centerLon) * longitudeScale * scale).toFloat()
            val y = height / 2f - ((p.latitudeDegrees - centerLat) * scale).toFloat()
            return x to y
        }
        if (points.size == 1) {
            val (x, y) = xy(points.first()); canvas.drawCircle(x, y, 9f, endpointPaint); return
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            val (x, y) = xy(point, trackLongitudes[index])
            if (index == 0 || index in breaks) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, trackPaint)
        cursor?.let { val (cx, cy) = xy(it); canvas.drawCircle(cx, cy, 12f, cursorPaint) }
        val start = xy(points.first(), trackLongitudes.first())
        val end = xy(points.last(), trackLongitudes.last())
        canvas.drawCircle(start.first, start.second, 9f, endpointPaint)
        canvas.drawCircle(end.first, end.second, 9f, endPaint)
    }
}
