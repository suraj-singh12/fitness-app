package com.recoveredfitness.app.maps

import android.content.Context
import android.graphics.Color
import android.widget.FrameLayout
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.maps.TrackGeometry
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint as OsmGeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

/** OpenStreetMap-backed track map using osmdroid's maintained, openly licensed renderer. */
class OsmTrackMapView(context: Context) : FrameLayout(context) {
    private val map: MapView

    init {
        Configuration.getInstance().load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = context.packageName
        map = MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setUseDataConnection(context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("online_map_tiles", false))
            controller.setZoom(15.0)
        }
        addView(map, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setTrack(points: List<GeoPoint>, livePosition: Boolean = false) {
        map.overlays.clear()
        if (points.isNotEmpty()) {
            val osmPoints = points.map { OsmGeoPoint(it.latitudeDegrees, it.longitudeDegrees) }
            TrackGeometry.splitAtAntimeridian(points).forEach { segment ->
                val line = Polyline().apply {
                    setPoints(segment.map { OsmGeoPoint(it.latitudeDegrees, it.longitudeDegrees) })
                    outlinePaint.color = Color.rgb(24, 100, 180)
                    outlinePaint.strokeWidth = 8f
                }
                map.overlays.add(line)
            }
            val bounds = TrackGeometry.bounds(points)
            if (bounds != null) {
                if (points.size == 1) {
                    map.controller.setZoom(17.0)
                    map.controller.setCenter(osmPoints.first())
                } else {
                    map.post { map.zoomToBoundingBox(BoundingBox(bounds.maxLat, bounds.maxLon, bounds.minLat, bounds.minLon), false, 48) }
                }
            }
        }
        map.invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); map.onResume() }
    override fun onDetachedFromWindow() { map.onPause(); super.onDetachedFromWindow() }
}
