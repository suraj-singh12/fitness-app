package com.recoveredfitness.core.maps

import com.recoveredfitness.core.domain.GeoPoint

/** Platform-neutral contract of a track map (ADR 0013). Android views implement it; business logic never depends on a map SDK. */
interface TrackMapRenderer {
    fun setTrack(points: List<GeoPoint>, livePosition: Boolean = false, breaks: Set<Int> = emptySet())
    /** Marks one position on the track, for example the point under a chart cursor. Null removes the mark. Ignored while a live position is shown. */
    fun setCursor(point: GeoPoint?) {}
    /** Online tiles are off until the user opts in (ADR 0004 privacy rule). With them off the track still renders on a blank offline background. */
    fun setOnlineTilesEnabled(enabled: Boolean)
}

/** Tile source description. [attribution] must stay visible to users whenever the source is used. */
data class TileSource(val id: String, val urlTemplate: String, val attribution: String, val tileSize: Int = 256, val maxZoom: Int = 19)

object MapStyles {
    /** Default online source. Operators of production builds must replace it with a provider whose policy allows their traffic (ADR 0013). */
    val OPENSTREETMAP = TileSource("osm", "https://tile.openstreetmap.org/{z}/{x}/{y}.png", "\u00a9 OpenStreetMap contributors")

    const val TRACK_SOURCE = "track"; const val LIVE_SOURCE = "live"

    /** MapLibre style specification (version 8) document. Contains no network reference unless [online] is true. */
    fun styleJson(online: Boolean, tiles: TileSource = OPENSTREETMAP): String {
        val sources = StringBuilder("\"$TRACK_SOURCE\":{\"type\":\"geojson\",\"data\":${TrackGeoJson.EMPTY}},\"$LIVE_SOURCE\":{\"type\":\"geojson\",\"data\":${TrackGeoJson.EMPTY}}")
        val layers = StringBuilder("{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#f4f6f8\"}}")
        if (online) {
            sources.insert(0, "\"${tiles.id}\":{\"type\":\"raster\",\"tiles\":[${quote(tiles.urlTemplate)}],\"tileSize\":${tiles.tileSize},\"maxzoom\":${tiles.maxZoom},\"attribution\":${quote(tiles.attribution)}},")
            layers.append(",{\"id\":\"basemap\",\"type\":\"raster\",\"source\":\"${tiles.id}\"}")
        }
        layers.append(",{\"id\":\"track-casing\",\"type\":\"line\",\"source\":\"$TRACK_SOURCE\",\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},\"paint\":{\"line-color\":\"#ffffff\",\"line-width\":9}}")
        layers.append(",{\"id\":\"track-line\",\"type\":\"line\",\"source\":\"$TRACK_SOURCE\",\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},\"paint\":{\"line-color\":\"#1864b4\",\"line-width\":5}}")
        layers.append(",{\"id\":\"track-ends\",\"type\":\"circle\",\"source\":\"$TRACK_SOURCE\",\"filter\":[\"==\",\"\$type\",\"Point\"],\"paint\":{\"circle-radius\":6,\"circle-color\":[\"match\",[\"get\",\"role\"],\"start\",\"#148c46\",\"#c83737\"],\"circle-stroke-color\":\"#ffffff\",\"circle-stroke-width\":2}}")
        layers.append(",{\"id\":\"live-position\",\"type\":\"circle\",\"source\":\"$LIVE_SOURCE\",\"paint\":{\"circle-radius\":8,\"circle-color\":\"#1864b4\",\"circle-stroke-color\":\"#ffffff\",\"circle-stroke-width\":3}}")
        return "{\"version\":8,\"name\":\"recovered-fitness-track\",\"sources\":{$sources},\"layers\":[$layers]}"
    }

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

object TrackGeoJson {
    const val EMPTY = "{\"type\":\"FeatureCollection\",\"features\":[]}"

    /** Track as a FeatureCollection: one MultiLineString (split at the antimeridian) plus start and end points. Coordinates are [lon, lat]. */
    fun track(points: List<GeoPoint>, breaks: Set<Int> = emptySet()): String {
        if (points.isEmpty()) return EMPTY
        val boundaries = listOf(0) + breaks.filter { it in 1 until points.size }.sorted() + points.size
        val segments = boundaries.zipWithNext().flatMap { (start, end) ->
            TrackGeometry.splitAtAntimeridian(points.subList(start, end)).filter { it.size >= 2 }
        }
        val sb = StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[")
        if (segments.isNotEmpty()) {
            sb.append("{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[")
            segments.forEachIndexed { i, seg -> if (i > 0) sb.append(','); sb.append('[').append(seg.joinToString(",") { "[${it.longitudeDegrees},${it.latitudeDegrees}]" }).append(']') }
            sb.append("]}},")
        }
        sb.append(point(points.first(), "start")).append(',').append(point(points.last(), "end")).append("]}")
        return sb.toString()
    }

    fun position(p: GeoPoint?): String = if (p == null) EMPTY else "{\"type\":\"FeatureCollection\",\"features\":[${point(p, "live")}]}"

    private fun point(p: GeoPoint, role: String) = "{\"type\":\"Feature\",\"properties\":{\"role\":\"$role\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[${p.longitudeDegrees},${p.latitudeDegrees}]}}"
}
