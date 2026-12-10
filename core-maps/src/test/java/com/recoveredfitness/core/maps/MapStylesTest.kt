package com.recoveredfitness.core.maps

import com.recoveredfitness.core.domain.GeoPoint
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStylesTest {
    @Test fun `offline style is valid json and has no network reference`() {
        val json = MapStyles.styleJson(online = false)
        val style = JSONObject(json)
        assertEquals(8, style.getInt("version"))
        assertFalse(json.contains("http")); assertFalse(json.contains("tiles"))
        assertTrue(style.getJSONObject("sources").has(MapStyles.TRACK_SOURCE))
    }

    @Test fun `online style adds the raster source with attribution before the track layers`() {
        val style = JSONObject(MapStyles.styleJson(online = true))
        val src = style.getJSONObject("sources").getJSONObject("osm")
        assertTrue(src.getString("attribution").contains("OpenStreetMap")); assertEquals("https://tile.openstreetmap.org/{z}/{x}/{y}.png", src.getJSONArray("tiles").getString(0))
        val ids = (0 until style.getJSONArray("layers").length()).map { style.getJSONArray("layers").getJSONObject(it).getString("id") }
        assertTrue(ids.indexOf("basemap") in 0 until ids.indexOf("track-line"))
    }

    @Test fun `geojson uses lon lat order and splits at the antimeridian`() {
        val g = JSONObject(TrackGeoJson.track(listOf(GeoPoint(0, 10.0, 179.9), GeoPoint(1, 10.5, 179.95), GeoPoint(2, 10.5, -179.9), GeoPoint(3, 10.6, -179.8))))
        val features = g.getJSONArray("features")
        assertEquals(3, features.length())
        val lines = features.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(2, lines.length()); assertEquals(179.9, lines.getJSONArray(0).getJSONArray(0).getDouble(0), 0.0); assertEquals(10.0, lines.getJSONArray(0).getJSONArray(0).getDouble(1), 0.0)
        assertEquals("start", features.getJSONObject(1).getJSONObject("properties").getString("role"))
    }

    @Test fun `empty and single point tracks are valid`() {
        assertEquals(0, JSONObject(TrackGeoJson.track(emptyList())).getJSONArray("features").length())
        assertEquals(2, JSONObject(TrackGeoJson.track(listOf(GeoPoint(0, 1.0, 2.0)))).getJSONArray("features").length())
        assertEquals(0, JSONObject(TrackGeoJson.position(null)).getJSONArray("features").length())
    }
}
