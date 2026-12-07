package com.recoveredfitness.app.maps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.recoveredfitness.core.domain.GeoPoint
import kotlin.math.cos

/** Dependency-free offline track renderer. It deliberately draws geometry without copying or abusing tile services. */
class TrackCanvasView(context: Context) : View(context) {
    private var points: List<GeoPoint> = emptyList()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 100, 180); strokeWidth = 6f; style = Paint.Style.STROKE }
    private val endpointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 140, 70); style = Paint.Style.FILL }
    private val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 55, 55); style = Paint.Style.FILL }
    private val gridPaint = Paint().apply { color = Color.rgb(225, 230, 235); strokeWidth = 1f }

    private var cursor: GeoPoint? = null
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 140, 20); style = Paint.Style.FILL }
    val cursorPosition: GeoPoint? get() = cursor
    fun setTrack(value: List<GeoPoint>) { points = value; invalidate() }
    fun setCursor(point: GeoPoint?) { cursor = point; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(248, 250, 252))
        for (i in 1..4) {
            canvas.drawLine(width * i / 5f, 0f, width * i / 5f, height.toFloat(), gridPaint)
            canvas.drawLine(0f, height * i / 5f, width.toFloat(), height * i / 5f, gridPaint)
        }
        if (points.isEmpty()) return
        val minLat = points.minOf { it.latitudeDegrees }; val maxLat = points.maxOf { it.latitudeDegrees }
        val minLon = points.minOf { it.longitudeDegrees }; val maxLon = points.maxOf { it.longitudeDegrees }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.00001)
        val lonSpan = (maxLon - minLon).coerceAtLeast(0.00001)
        fun xy(p: GeoPoint): Pair<Float, Float> {
            val scaleX = cos(Math.toRadians((minLat + maxLat) / 2.0)).coerceAtLeast(0.2)
            val x = (20f + ((p.longitudeDegrees - minLon) / lonSpan * scaleX).toFloat() * (width - 40f)).coerceIn(20f, width - 20f)
            val y = (height - 20f - ((p.latitudeDegrees - minLat) / latSpan).toFloat() * (height - 40f)).coerceIn(20f, height - 20f)
            return x to y
        }
        if (points.size == 1) {
            val (x, y) = xy(points.first()); canvas.drawCircle(x, y, 9f, endpointPaint); return
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            val (x, y) = xy(point)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, trackPaint)
        cursor?.let { val (cx, cy) = xy(it); canvas.drawCircle(cx, cy, 12f, cursorPaint) }
        val start = xy(points.first()); val end = xy(points.last())
        canvas.drawCircle(start.first, start.second, 9f, endpointPaint)
        canvas.drawCircle(end.first, end.second, 9f, endPaint)
    }
}
