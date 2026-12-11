package com.recoveredfitness.app.maps

import android.content.Context
import android.view.View
import com.recoveredfitness.core.domain.GeoPoint

/** Fallback renderer: offline geometry only, so [setOnlineTilesEnabled] has nothing to do. */
class CanvasTrackMapView(context: Context) : TrackMapView {
    private val canvas = TrackCanvasView(context)
    override val view: View get() = canvas
    override fun setTrack(points: List<GeoPoint>, livePosition: Boolean, breaks: Set<Int>) = canvas.setTrack(points, breaks)
    override fun setCursor(point: GeoPoint?) = canvas.setCursor(point)
    override fun setOnlineTilesEnabled(enabled: Boolean) {}
}
