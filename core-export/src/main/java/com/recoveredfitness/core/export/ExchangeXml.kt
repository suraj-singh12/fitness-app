package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import java.io.InputStream
import java.time.Instant
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

private fun saxParser(): javax.xml.parsers.SAXParser {
    val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
    // Hardening: DTDs and external entities are refused where the parser supports the feature. Parsers that do not know a feature
    // (for example Android's) still never resolve external entities because the handler below returns an empty source.
    listOf("http://apache.org/xml/features/disallow-doctype-decl" to true, "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false).forEach { (name, value) -> runCatching { factory.setFeature(name, value) } }
    return factory.newSAXParser()
}

/**
 * Refuses documents that declare a DOCTYPE or an entity, whichever XML parser reads them. GPX and TCX never need either, and the parser features above are
 * not honoured everywhere (Android's parser ignores them), so internal entity expansion (a "billion laughs" file) would otherwise be limited only by the
 * input size cap. The check looks at the bytes, so it also refuses UTF-16 and UTF-32 documents (ASCII markers would not be visible in them).
 * A text that merely contains `<!DOCTYPE` or `<!ENTITY` inside a CDATA section is refused as well; that is an accepted cost.
 */
internal class DoctypeGuardInputStream(input: InputStream) : java.io.FilterInputStream(input) {
    private var doctype = 0; private var entity = 0; private var seen = 0
    private val head = IntArray(4)

    private fun feed(b: Int) {
        if (seen < 4) {
            head[seen++] = b
            if (seen == 4 || b < 0) {
                val wide = (head[0] == 0xFE && head[1] == 0xFF) || (head[0] == 0xFF && head[1] == 0xFE) || (head[0] == 0 && head[1] == 0x3C) || (head[0] == 0x3C && head[1] == 0)
                if (wide) throw org.xml.sax.SAXException("only UTF-8 and other ASCII compatible encodings are accepted")
            }
        }
        doctype = advance(DOCTYPE, doctype, b); entity = advance(ENTITY, entity, b)
        if (doctype == DOCTYPE.size || entity == ENTITY.size) throw org.xml.sax.SAXException("DOCTYPE and entity declarations are not accepted")
    }
    private fun advance(pattern: ByteArray, at: Int, b: Int): Int = if (b == pattern[at].toInt()) at + 1 else if (b == '<'.code) 1 else 0

    override fun read(): Int = super.read().also { if (it >= 0) feed(it) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { n -> for (i in 0 until n) feed(b[off + i].toInt() and 0xFF) }
    private companion object { val DOCTYPE = "<!DOCTYPE".toByteArray(); val ENTITY = "<!ENTITY".toByteArray() }
}

/**
 * xsd:dateTime as written by real files: `Z`, an offset such as `+02:00`, or no zone at all (read as UTC, as most software does).
 * Times before 1970 are treated as missing because the app stores epoch milliseconds, so they are reported as omitted points instead of failing the file.
 */
private fun timeOrNull(text: String): Long? {
    val t = text.trim()
    val millis = runCatching { Instant.parse(t).toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.LocalDateTime.parse(t).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    return millis?.takeIf { it >= 0 }
}

/** Base handler: collects element text, tracks the element path by local name and refuses external entities. */
private abstract class ExchangeHandler : DefaultHandler() {
    protected val path = ArrayList<String>()
    protected val text = StringBuilder()
    override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(java.io.StringReader(""))
    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
        val name = if (localName.isNullOrEmpty()) qName.substringAfter(':') else localName
        path.add(name); text.setLength(0); start(name, attributes)
    }
    override fun characters(ch: CharArray, start: Int, length: Int) { if (text.length < 4096) text.append(ch, start, length) }
    override fun endElement(uri: String?, localName: String?, qName: String) {
        val name = path.removeAt(path.lastIndex); end(name, text.toString().trim()); text.setLength(0)
    }
    abstract fun start(name: String, attributes: Attributes)
    abstract fun end(name: String, content: String)
}

object GpxExchange {
    /**
     * GPX 1.1 with heart rate and cadence in the Garmin TrackPointExtension v1 and power in the Garmin PowerExtension v1 (`gpxpx:PowerInWatts`). A bare `power` element, which other software writes, is read but not written because it is not valid GPX.
     * GPX has no lap concept, so laps are not written; see docs/interoperability/activity-formats.md.
     */
    fun export(activity: ExchangeActivity): String = buildString { export(activity, this) }

    fun export(activity: ExchangeActivity, out: Appendable) {
        out.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        out.append("""<gpx version="1.1" creator="RecoveredFitness" xmlns="http://www.topografix.com/GPX/1/1" xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1" xmlns:gpxpx="http://www.garmin.com/xmlschemas/PowerExtension/v1">""").append('\n')
        out.append("  <trk>")
        activity.name?.let { out.append("<name>").append(XmlSupport.escape(it)).append("</name>") }
        out.append("<type>").append(gpxType(activity.type)).append("</type><trkseg>\n")
        for (s in activity.samples) {
            if (s.startsSegment) out.append("</trkseg><trkseg>")
            if (!s.hasPosition) continue // GPX track points require a position
            out.append("    <trkpt lat=\"").append(s.latitudeDegrees.toString()).append("\" lon=\"").append(s.longitudeDegrees.toString()).append("\">")
            s.altitudeMeters?.let { out.append("<ele>").append(it.toString()).append("</ele>") }
            out.append("<time>").append(Instant.ofEpochMilli(s.timestampMillis).toString()).append("</time>")
            if (s.heartRateBpm != null || s.cadenceRpm != null || s.powerWatts != null) {
                out.append("<extensions>")
                s.powerWatts?.let { out.append("<gpxpx:PowerExtension><gpxpx:PowerInWatts>").append(it.toString()).append("</gpxpx:PowerInWatts></gpxpx:PowerExtension>") }
                if (s.heartRateBpm != null || s.cadenceRpm != null) {
                    out.append("<gpxtpx:TrackPointExtension>")
                    s.heartRateBpm?.let { out.append("<gpxtpx:hr>").append(it.toString()).append("</gpxtpx:hr>") }
                    s.cadenceRpm?.let { out.append("<gpxtpx:cad>").append(it.toString()).append("</gpxtpx:cad>") }
                    out.append("</gpxtpx:TrackPointExtension>")
                }
                out.append("</extensions>")
            }
            out.append("</trkpt>\n")
        }
        out.append("  </trkseg></trk>\n</gpx>\n")
    }

    private fun gpxType(t: ActivityType) = SportMapping.toGpx(t)

    /** Streaming import. Points without a usable time or coordinates are skipped and reported in [ExchangeDecode.warnings]. */
    fun import(input: InputStream, limitBytes: Long = 30L * 1024 * 1024, isCancelled: () -> Boolean = { false }): ExchangeDecode {
        val handler = object : ExchangeHandler() {
            val samples = ArrayList<ExchangeSample>(); var name: String? = null; var type: String? = null
            var missingTime = 0; var invalid = 0
            var lat: Double? = null; var lon: Double? = null; var ele: Double? = null; var time: Long? = null; var hr: Int? = null; var cad: Int? = null; var power: Int? = null
            override fun start(name: String, attributes: Attributes) {
                if (name == "trkpt") { lat = attributes.getValue("lat")?.toDoubleOrNull(); lon = attributes.getValue("lon")?.toDoubleOrNull(); ele = null; time = null; hr = null; cad = null; power = null }
            }
            override fun end(name: String, content: String) {
                val inPoint = "trkpt" in path
                when {
                    name == "trkpt" -> {
                        val t = time
                        if (t == null) missingTime++
                        else if (lat == null || lon == null || lat!! !in -90.0..90.0 || lon!! !in -180.0..180.0) invalid++
                        else samples += ExchangeSample(t, lat, lon, ele, hr, cad, power)
                    }
                    inPoint && name == "ele" -> ele = content.toDoubleOrNull()?.takeIf { it.isFinite() }
                    inPoint && name == "time" -> time = timeOrNull(content)
                    inPoint && name == "hr" -> hr = content.toIntOrNull()
                    inPoint && name == "cad" -> cad = content.toIntOrNull()
                    inPoint && (name == "power" || name == "PowerInWatts") -> power = content.toIntOrNull()
                    !inPoint && name == "name" && this.name == null && "trk" in path -> this.name = content.ifBlank { null }
                    !inPoint && name == "type" && "trk" in path && type == null -> type = content
                }
            }
        }
        saxParser().parse(DoctypeGuardInputStream(BoundedInputStream(input, limitBytes, isCancelled)), handler)
        val warnings = buildList {
            if (handler.missingTime > 0) add("${handler.missingTime} GPX points omitted because timestamps were missing or invalid")
            if (handler.invalid > 0) add("${handler.invalid} GPX points omitted because coordinates were invalid")
        }
        val samples = handler.samples
        return ExchangeDecode(ExchangeActivity(sportFromText(handler.type), samples.firstOrNull()?.timestampMillis ?: 0, samples, emptyList(), handler.name), warnings)
    }
}

object TcxExchange {
    private const val TPX_NS = "http://www.garmin.com/xmlschemas/ActivityExtension/v2"

    /**
     * Training Center Database v2 with laps, heart rate, cadence and power (TPX Watts). Running cadence is written as RunCadence,
     * other sports use Trackpoint Cadence. The schema requires lap Calories, so unknown calories are written as 0 and read back as unknown.
     * TCX has only Running, Biking and Other sports: walking and hiking export as Other.
     */
    fun export(activity: ExchangeActivity): String = buildString { export(activity, this) }

    fun export(activity: ExchangeActivity, out: Appendable) {
        val sport = SportMapping.toTcx(activity.type)
        val laps = activity.laps.ifEmpty { listOf(ExchangeLap(activity.startedAtMillis, (activity.endedAtMillis - activity.startedAtMillis).coerceAtLeast(0), null)) }
        out.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        out.append("""<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2" xmlns:ns3="$TPX_NS">""").append('\n')
        out.append("  <Activities><Activity Sport=\"$sport\"><Id>").append(Instant.ofEpochMilli(activity.startedAtMillis).toString()).append("</Id>\n")
        laps.forEachIndexed { index, lap ->
            val inLap = activity.samples.filter { s ->
                val end = lap.startedAtMillis + lap.elapsedMillis
                s.timestampMillis >= lap.startedAtMillis && (s.timestampMillis < end || (index == laps.lastIndex && s.timestampMillis <= end))
            }
            out.append("    <Lap StartTime=\"").append(Instant.ofEpochMilli(lap.startedAtMillis).toString()).append("\">")
            out.append("<TotalTimeSeconds>").append((lap.timerMillis / 1000.0).toString()).append("</TotalTimeSeconds>")
            out.append("<DistanceMeters>").append((lap.distanceMeters ?: 0.0).toString()).append("</DistanceMeters>")
            out.append("<Calories>").append((lap.calories ?: 0).toString()).append("</Calories>")
            val hrs = inLap.mapNotNull { it.heartRateBpm }
            if (hrs.isNotEmpty()) {
                out.append("<AverageHeartRateBpm><Value>").append(Math.round(hrs.average()).toString()).append("</Value></AverageHeartRateBpm>")
                out.append("<MaximumHeartRateBpm><Value>").append(hrs.max().toString()).append("</Value></MaximumHeartRateBpm>")
            }
            out.append("<Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod><Track>\n")
            for ((index, s) in inLap.withIndex()) {
                if (index > 0 && s.startsSegment) out.append("</Track><Track>")
                out.append("      <Trackpoint><Time>").append(Instant.ofEpochMilli(s.timestampMillis).toString()).append("</Time>")
                if (s.hasPosition) out.append("<Position><LatitudeDegrees>").append(s.latitudeDegrees.toString()).append("</LatitudeDegrees><LongitudeDegrees>").append(s.longitudeDegrees.toString()).append("</LongitudeDegrees></Position>")
                s.altitudeMeters?.let { out.append("<AltitudeMeters>").append(it.toString()).append("</AltitudeMeters>") }
                s.distanceMeters?.let { out.append("<DistanceMeters>").append(it.toString()).append("</DistanceMeters>") }
                s.heartRateBpm?.let { out.append("<HeartRateBpm><Value>").append(it.toString()).append("</Value></HeartRateBpm>") }
                if (s.cadenceRpm != null && activity.type.family != ActivityType.RUN) out.append("<Cadence>").append(s.cadenceRpm.coerceIn(0, 254).toString()).append("</Cadence>")
                val runCadence = if (activity.type.family == ActivityType.RUN) s.cadenceRpm else null
                if (runCadence != null || s.powerWatts != null) {
                    out.append("<Extensions><ns3:TPX>")
                    runCadence?.let { out.append("<ns3:RunCadence>").append(it.coerceIn(0, 254).toString()).append("</ns3:RunCadence>") }
                    s.powerWatts?.let { out.append("<ns3:Watts>").append(it.toString()).append("</ns3:Watts>") }
                    out.append("</ns3:TPX></Extensions>")
                }
                out.append("</Trackpoint>\n")
            }
            out.append("    </Track></Lap>\n")
        }
        activity.name?.let { out.append("    <Notes>").append(XmlSupport.escape(it)).append("</Notes>\n") }
        out.append("  </Activity></Activities>\n</TrainingCenterDatabase>\n")
    }

    /** Streaming import of the first Activity in the file. */
    fun import(input: InputStream, limitBytes: Long = 30L * 1024 * 1024, isCancelled: () -> Boolean = { false }): ExchangeDecode {
        val handler = object : ExchangeHandler() {
            val samples = ArrayList<ExchangeSample>(); val laps = ArrayList<ExchangeLap>(); var sport: String? = null; var notes: String? = null; var activityDone = false
            var invalid = 0; var missingTime = 0
            var lapStart: Long? = null; var lapTotal: Double? = null; var lapDistance: Double? = null; var lapCalories: Int? = null
            var time: Long? = null; var lat: Double? = null; var lon: Double? = null; var ele: Double? = null; var dist: Double? = null; var hr: Int? = null; var cad: Int? = null; var power: Int? = null
            var activityCount = 0
            override fun start(name: String, attributes: Attributes) {
                when (name) {
                    "Activity" -> { activityCount++; if (activityCount == 1) sport = attributes.getValue("Sport") }
                    "Lap" -> if (activityCount == 1) { lapStart = attributes.getValue("StartTime")?.let(::timeOrNull); lapTotal = null; lapDistance = null; lapCalories = null }
                    "Trackpoint" -> { time = null; lat = null; lon = null; ele = null; dist = null; hr = null; cad = null; power = null }
                }
            }
            override fun end(name: String, content: String) {
                if (activityCount != 1) return
                val inPoint = "Trackpoint" in path
                val parent = path.lastOrNull()
                when {
                    name == "Trackpoint" -> {
                        val t = time
                        val hasPos = lat != null || lon != null
                        if (t == null) missingTime++
                        else if (hasPos && (lat == null || lon == null || lat!! !in -90.0..90.0 || lon!! !in -180.0..180.0)) invalid++
                        else samples += ExchangeSample(t, lat, lon, ele, hr, cad, power, dist)
                    }
                    inPoint && name == "Time" -> time = timeOrNull(content)
                    inPoint && name == "LatitudeDegrees" -> lat = content.toDoubleOrNull()
                    inPoint && name == "LongitudeDegrees" -> lon = content.toDoubleOrNull()
                    inPoint && name == "AltitudeMeters" -> ele = content.toDoubleOrNull()?.takeIf { it.isFinite() }
                    inPoint && name == "DistanceMeters" -> dist = content.toDoubleOrNull()?.takeIf { it.isFinite() }
                    inPoint && name == "Value" && parent == "HeartRateBpm" -> hr = content.toIntOrNull()
                    inPoint && (name == "Cadence" || name == "RunCadence") -> cad = content.toIntOrNull()
                    inPoint && name == "Watts" -> power = content.toIntOrNull()
                    name == "TotalTimeSeconds" && !inPoint -> lapTotal = content.toDoubleOrNull()
                    name == "DistanceMeters" && !inPoint && parent == "Lap" -> lapDistance = content.toDoubleOrNull()
                    name == "Calories" && parent == "Lap" -> lapCalories = content.toIntOrNull()?.takeIf { it > 0 }
                    name == "Lap" -> {
                        val s = lapStart; val total = lapTotal
                        if (s != null && total != null) laps += ExchangeLap(s, Math.round(total * 1000), lapDistance, lapCalories)
                    }
                    name == "Notes" && parent == "Activity" -> notes = content.ifBlank { null }
                    name == "Activity" -> activityDone = true
                }
            }
        }
        saxParser().parse(DoctypeGuardInputStream(BoundedInputStream(input, limitBytes, isCancelled)), handler)
        val warnings = buildList {
            if (handler.missingTime > 0) add("${handler.missingTime} TCX trackpoints omitted because timestamps were missing or invalid")
            if (handler.invalid > 0) add("${handler.invalid} TCX trackpoints omitted because coordinates were invalid")
        }
        val start = handler.laps.firstOrNull()?.startedAtMillis ?: handler.samples.firstOrNull()?.timestampMillis ?: 0
        return ExchangeDecode(ExchangeActivity(sportFromText(handler.sport), start, handler.samples, handler.laps, handler.notes), warnings)
    }
}
