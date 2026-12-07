package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import java.io.StringWriter
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.StringReader

object XmlSupport {
    fun escape(value: String): String = buildString(value.length) {
        for (c in value) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> append(c)
        }
    }
    fun parse(documentXml: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setXIncludeAware(false)
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(InputSource(StringReader(documentXml)))
    }
}

data class DecodedGpx(val points: List<GeoPoint>, val missingTimeCount: Int, val invalidPointCount: Int)

class GpxCodec {
    fun export(activity: RecordedActivity): String {
        val name = "${activity.summary.type.name.lowercase()}-${Instant.ofEpochMilli(activity.summary.startedAtMillis)}"
        val points = activity.points.joinToString("\n") { p ->
            val altitude = p.altitudeMeters?.let { "<ele>$it</ele>" }.orEmpty()
            """      <trkpt lat="${p.latitudeDegrees}" lon="${p.longitudeDegrees}">$altitude<time>${Instant.ofEpochMilli(p.timestampMillis)}</time></trkpt>"""
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="RecoveredFitness" xmlns="http://www.topografix.com/GPX/1/1">
  <trk><name>${XmlSupport.escape(name)}</name><type>${activity.summary.type.name.lowercase()}</type><trkseg>
$points
  </trkseg></trk>
</gpx>
"""
    }

    fun import(xml: String): List<GeoPoint> = importDetailed(xml).points

    fun importDetailed(xml: String): DecodedGpx {
        require(xml.length <= 30_000_000) { "GPX document exceeds 30 MB safety limit" }
        val doc = XmlSupport.parse(xml)
        val points = mutableListOf<GeoPoint>()
        var missingTime = 0
        var invalid = 0
        fun local(node: org.w3c.dom.Node) = node.localName ?: node.nodeName.substringAfter(':')
        fun visit(node: org.w3c.dom.Node) {
            if (local(node) == "trkpt" || (local(node) == "rtept" && points.isEmpty())) {
                val lat = node.attributes?.getNamedItem("lat")?.nodeValue?.toDoubleOrNull()
                val lon = node.attributes?.getNamedItem("lon")?.nodeValue?.toDoubleOrNull()
                var time: Long? = null
                var ele: Double? = null
                for (j in 0 until node.childNodes.length) {
                    val child = node.childNodes.item(j)
                    when (local(child)) {
                        "time" -> time = runCatching { Instant.parse(child.textContent.trim()).toEpochMilli() }.getOrNull()
                        "ele" -> ele = child.textContent.trim().toDoubleOrNull()
                    }
                }
                if (time == null) missingTime++
                else if (lat == null || lon == null) invalid++
                else {
                    val decoded = runCatching { GeoPoint(time!!, lat, lon, ele) }.getOrNull()
                    if (decoded == null) invalid++ else points += decoded
                }
            }
            for (j in 0 until node.childNodes.length) visit(node.childNodes.item(j))
        }
        visit(doc.documentElement)
        return DecodedGpx(points, missingTime, invalid)
    }
}

class TcxCodec {
    fun export(activity: RecordedActivity): String {
        val sport = when (activity.summary.type.family) {
            ActivityType.RUN -> "Running"; ActivityType.RIDE -> "Biking"; else -> "Other"
        }
        val trackPoints = activity.points.joinToString("\n") { p ->
            val altitude = p.altitudeMeters?.let { "<AltitudeMeters>$it</AltitudeMeters>" }.orEmpty()
            """        <Trackpoint><Time>${Instant.ofEpochMilli(p.timestampMillis)}</Time><Position><LatitudeDegrees>${p.latitudeDegrees}</LatitudeDegrees><LongitudeDegrees>${p.longitudeDegrees}</LongitudeDegrees></Position>$altitude</Trackpoint>"""
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
  <Activities><Activity Sport="$sport"><Id>${Instant.ofEpochMilli(activity.summary.startedAtMillis)}</Id><Lap StartTime="${Instant.ofEpochMilli(activity.summary.startedAtMillis)}"><TotalTimeSeconds>${activity.summary.metrics.elapsedMillis / 1000.0}</TotalTimeSeconds><DistanceMeters>${activity.summary.metrics.distanceMeters}</DistanceMeters><Track>
$trackPoints
  </Track></Lap></Activity></Activities>
</TrainingCenterDatabase>
"""
    }

    fun import(xml: String): List<GeoPoint> {
        require(xml.length <= 30_000_000) { "TCX document exceeds 30 MB safety limit" }
        val doc = XmlSupport.parse(xml)
        val nodes = doc.getElementsByTagNameNS("http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2", "Trackpoint")
        return buildList {
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                var time: Long? = null
                var lat: Double? = null
                var lon: Double? = null
                var ele: Double? = null
                fun scan(parent: org.w3c.dom.Node) {
                    for (j in 0 until parent.childNodes.length) {
                        val child = parent.childNodes.item(j)
                        when (child.localName ?: child.nodeName.substringAfter(':')) {
                            "Time" -> if (time == null) time = runCatching { Instant.parse(child.textContent.trim()).toEpochMilli() }.getOrNull()
                            "LatitudeDegrees" -> lat = child.textContent.trim().toDoubleOrNull()
                            "LongitudeDegrees" -> lon = child.textContent.trim().toDoubleOrNull()
                            "AltitudeMeters" -> ele = child.textContent.trim().toDoubleOrNull()
                        }
                        if (child.hasChildNodes()) scan(child)
                    }
                }
                scan(node)
                if (time != null && lat != null && lon != null) add(GeoPoint(time!!, lat!!, lon!!, ele))
            }
        }
    }
 }
