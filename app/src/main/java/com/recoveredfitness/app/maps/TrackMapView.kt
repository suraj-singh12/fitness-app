package com.recoveredfitness.app.maps

import android.content.Context
import android.view.View
import com.recoveredfitness.core.maps.TrackMapRenderer

/** An Android map view behind the platform-neutral [TrackMapRenderer] contract (ADR 0013). */
interface TrackMapView : TrackMapRenderer {
    val view: View
}

object TrackMaps {
    /** Online tiles are opt-in and off unless the user switched them on in settings. */
    fun onlineTilesEnabled(context: Context): Boolean = context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("online_map_tiles", false)

    /**
     * Creates the MapLibre renderer. If its native library cannot be loaded (for example JVM unit tests or an unsupported ABI) the
     * dependency-free canvas renderer is used, which draws the track geometry without any tiles.
     */
    fun create(context: Context, interactive: Boolean = true): TrackMapView {
        if (!interactive) return CanvasTrackMapView(context)
        val map = try { MapLibreTrackMapView(context) } catch (e: Throwable) { if (e is LinkageError || e is RuntimeException) null else throw e }
        return (map ?: CanvasTrackMapView(context)).also { it.setOnlineTilesEnabled(onlineTilesEnabled(context)) }
    }
}
