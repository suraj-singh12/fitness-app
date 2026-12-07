package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FitFormatException(message: String) : Exception(message)

/**
 * Independent minimal reader and writer for the documented public subset of the FIT activity file layout (ADR 0011).
 * It is written from the public protocol description (file header, definition and data messages, base types, CRC-16) and
 * does not use, include or derive from the Garmin FIT SDK. Supported messages: file_id, record, lap, session, activity.
 * Unknown messages and fields are skipped by size, never interpreted. Timestamps have one-second resolution.
 */
object FitExchange {
    /** Seconds from the Unix epoch to the FIT epoch (1989-12-31T00:00:00Z). */
    private const val FIT_EPOCH_UNIX_SECONDS = 631_065_600L
    private const val MSG_FILE_ID = 0; private const val MSG_SESSION = 18; private const val MSG_LAP = 19; private const val MSG_RECORD = 20; private const val MSG_ACTIVITY = 34
    private const val INVALID_U8 = 0xFF; private const val INVALID_U16 = 0xFFFF; private const val INVALID_U32 = 0xFFFFFFFFL; private const val INVALID_S32 = Int.MAX_VALUE
    private const val SEMICIRCLES_PER_DEGREE = 2147483648.0 / 180.0

    // FIT base type numbers (low 5 bits of the base type byte) and their sizes.
    private const val BT_ENUM = 0; private const val BT_SINT8 = 1; private const val BT_UINT8 = 2; private const val BT_SINT16 = 3; private const val BT_UINT16 = 4
    private const val BT_SINT32 = 5; private const val BT_UINT32 = 6; private const val BT_UINT8Z = 10; private const val BT_UINT16Z = 11; private const val BT_UINT32Z = 12

    fun crc16(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset, seed: Int = 0): Int {
        var crc = seed
        for (i in offset until offset + length) crc = crcStep(crc, bytes[i].toInt() and 0xff)
        return crc
    }

    /** CRC-16/ARC (polynomial 0xA001 reflected, initial value 0), the check value of "123456789" is 0xBB3D. */
    private fun crcStep(seed: Int, byte: Int): Int {
        var crc = seed xor (byte and 0xff)
        repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        return crc and 0xffff
    }

    private fun fitTime(millis: Long): Long = millis / 1000 - FIT_EPOCH_UNIX_SECONDS
    private fun unixMillis(fit: Long): Long = (fit + FIT_EPOCH_UNIX_SECONDS) * 1000

    private fun sportCode(t: ActivityType) = when (t.family) { ActivityType.RUN -> 1; ActivityType.RIDE -> 2; ActivityType.WALK -> 11; ActivityType.HIKE -> 17; else -> 0 }
    private fun sportType(code: Int) = when (code) { 1 -> ActivityType.RUN; 2 -> ActivityType.RIDE; 11 -> ActivityType.WALK; 17 -> ActivityType.HIKE; else -> ActivityType.OTHER }

    // ---- writer ----

    private class Field(val num: Int, val size: Int, val baseType: Int)

    private class Writer {
        val data = ByteArrayOutputStream()
        fun definition(local: Int, global: Int, fields: List<Field>) {
            data.write(0x40 or local); data.write(0); data.write(0) // little endian architecture
            data.write(global and 0xff); data.write(global ushr 8); data.write(fields.size)
            fields.forEach { data.write(it.num); data.write(it.size); data.write(it.baseType or (if (it.size > 1 || it.baseType >= BT_SINT16) 0x80 else 0)) }
        }
        fun header(local: Int) = data.write(local)
        fun u8(v: Int) = data.write(v and 0xff)
        fun u16(v: Int) { data.write(v and 0xff); data.write((v ushr 8) and 0xff) }
        fun u32(v: Long) { u16((v and 0xffff).toInt()); u16(((v ushr 16) and 0xffff).toInt()) }
        fun s32(v: Int) = u32(v.toLong() and 0xffffffffL)
    }

    /** Encodes [activity] as a FIT activity file. */
    fun export(activity: ExchangeActivity): ByteArray {
        val w = Writer()
        val startFit = fitTime(activity.startedAtMillis)
        val endMillis = activity.endedAtMillis
        val endFit = fitTime(endMillis)
        // file_id
        w.definition(0, MSG_FILE_ID, listOf(Field(0, 1, BT_ENUM), Field(1, 2, BT_UINT16), Field(2, 2, BT_UINT16), Field(4, 4, BT_UINT32)))
        w.header(0); w.u8(4); w.u16(255); w.u16(0); w.u32(startFit) // type=activity, manufacturer=development, product=0
        // record
        w.definition(1, MSG_RECORD, listOf(Field(253, 4, BT_UINT32), Field(0, 4, BT_SINT32), Field(1, 4, BT_SINT32), Field(2, 2, BT_UINT16), Field(3, 1, BT_UINT8),
            Field(4, 1, BT_UINT8), Field(5, 4, BT_UINT32), Field(7, 2, BT_UINT16)))
        for (s in activity.samples) {
            w.header(1); w.u32(fitTime(s.timestampMillis))
            if (s.hasPosition) { w.s32(Math.round(s.latitudeDegrees!! * SEMICIRCLES_PER_DEGREE).toInt()); w.s32(Math.round(s.longitudeDegrees!! * SEMICIRCLES_PER_DEGREE).toInt()) } else { w.s32(INVALID_S32); w.s32(INVALID_S32) }
            w.u16(s.altitudeMeters?.let { Math.round((it + 500.0) * 5.0).toInt().coerceIn(0, INVALID_U16 - 1) } ?: INVALID_U16)
            w.u8(s.heartRateBpm?.coerceIn(0, 254) ?: INVALID_U8)
            w.u8(s.cadenceRpm?.coerceIn(0, 254) ?: INVALID_U8)
            w.u32(s.distanceMeters?.let { Math.round(it * 100.0).coerceIn(0L, INVALID_U32 - 1) } ?: INVALID_U32)
            w.u16(s.powerWatts?.coerceIn(0, INVALID_U16 - 1) ?: INVALID_U16)
        }
        // lap
        val laps = activity.laps.ifEmpty { listOf(ExchangeLap(activity.startedAtMillis, (endMillis - activity.startedAtMillis).coerceAtLeast(0), null)) }
        w.definition(2, MSG_LAP, listOf(Field(253, 4, BT_UINT32), Field(2, 4, BT_UINT32), Field(7, 4, BT_UINT32), Field(8, 4, BT_UINT32), Field(9, 4, BT_UINT32), Field(11, 2, BT_UINT16),
            Field(15, 1, BT_UINT8), Field(16, 1, BT_UINT8), Field(254, 2, BT_UINT16)))
        laps.forEachIndexed { i, lap ->
            val hrs = activity.lapSamples(lap).mapNotNull { it.heartRateBpm }
            w.header(2); w.u32(fitTime(lap.startedAtMillis + lap.elapsedMillis)); w.u32(fitTime(lap.startedAtMillis))
            w.u32(lap.elapsedMillis); w.u32(lap.elapsedMillis) // total_elapsed_time and total_timer_time, scale 1000 (milliseconds)
            w.u32(lap.distanceMeters?.let { Math.round(it * 100.0).coerceIn(0L, INVALID_U32 - 1) } ?: INVALID_U32)
            w.u16(lap.calories ?: INVALID_U16)
            w.u8(if (hrs.isEmpty()) INVALID_U8 else Math.round(hrs.average()).toInt()); w.u8(if (hrs.isEmpty()) INVALID_U8 else hrs.max())
            w.u16(i)
        }
        // session
        val totalMillis = (endMillis - activity.startedAtMillis).coerceAtLeast(0)
        val distance = laps.mapNotNull { it.distanceMeters }.takeIf { it.isNotEmpty() }?.sum()
        w.definition(3, MSG_SESSION, listOf(Field(253, 4, BT_UINT32), Field(2, 4, BT_UINT32), Field(7, 4, BT_UINT32), Field(8, 4, BT_UINT32), Field(9, 4, BT_UINT32),
            Field(5, 1, BT_ENUM), Field(25, 2, BT_UINT16), Field(26, 2, BT_UINT16), Field(254, 2, BT_UINT16)))
        w.header(3); w.u32(endFit); w.u32(startFit); w.u32(totalMillis); w.u32(totalMillis)
        w.u32(distance?.let { Math.round(it * 100.0).coerceIn(0L, INVALID_U32 - 1) } ?: INVALID_U32)
        w.u8(sportCode(activity.type)); w.u16(0); w.u16(laps.size); w.u16(0)
        // activity
        w.definition(4, MSG_ACTIVITY, listOf(Field(253, 4, BT_UINT32), Field(0, 4, BT_UINT32), Field(1, 2, BT_UINT16), Field(2, 1, BT_ENUM)))
        w.header(4); w.u32(endFit); w.u32(totalMillis); w.u16(1); w.u8(0)

        val body = w.data.toByteArray()
        val header = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(14.toByte()); put(0x20.toByte()); putShort(2100.toShort()); putInt(body.size); put(".FIT".toByteArray(Charsets.US_ASCII))
        }.array().copyOf(14)
        val headerCrc = crc16(header, 0, 12)
        header[12] = (headerCrc and 0xff).toByte(); header[13] = (headerCrc ushr 8).toByte()
        val fileCrc = crc16(body, seed = crc16(header))
        return header + body + byteArrayOf((fileCrc and 0xff).toByte(), (fileCrc ushr 8).toByte())
    }

    // ---- reader ----

    private class Definition(val global: Int, val fields: List<Field>, val bigEndian: Boolean, val devBytes: Int)

    /**
     * Streaming decode with a byte limit. Throws [FitFormatException] for a bad signature, header or file CRC, truncation or
     * a data message without a definition. Chained FIT files are not supported.
     */
    fun import(input: InputStream, limitBytes: Long = 30L * 1024 * 1024, isCancelled: () -> Boolean = { false }): ExchangeDecode {
        val stream = BoundedInputStream(input, limitBytes, isCancelled)
        var crc = 0
        fun byte(): Int { val b = stream.read(); if (b < 0) throw FitFormatException("file is truncated"); crc = crcStep(crc, b); return b }
        fun bytes(n: Int): ByteArray = ByteArray(n) { byte().toByte() }

        val headerSize = byte()
        if (headerSize != 12 && headerSize != 14) throw FitFormatException("unsupported FIT header size $headerSize")
        val rest = bytes(headerSize - 1)
        if (String(rest, 7, 4, Charsets.US_ASCII) != ".FIT") throw FitFormatException("missing .FIT signature")
        if (headerSize == 14) {
            val stored = (rest[11].toInt() and 0xff) or ((rest[12].toInt() and 0xff) shl 8)
            if (stored != 0 && stored != crc16(byteArrayOf(headerSize.toByte()) + rest, 0, 12)) throw FitFormatException("header CRC mismatch")
        }
        val dataSize = ByteBuffer.wrap(rest, 3, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL

        val defs = arrayOfNulls<Definition>(16)
        val samples = ArrayList<ExchangeSample>(); val laps = ArrayList<ExchangeLap>()
        var sport: ActivityType? = null; var startedFit: Long? = null
        var lastTimestamp = 0L
        var consumed = 0L
        fun counted(): Int { consumed++; return byte() }

        while (consumed < dataSize) {
            val header = counted()
            val local: Int; val compressedOffset: Int?
            if (header and 0x80 != 0) { local = (header ushr 5) and 0x03; compressedOffset = header and 0x1f }
            else { local = header and 0x0f; compressedOffset = null }
            if (compressedOffset == null && header and 0x40 != 0) { // definition message
                counted(); val arch = counted()
                val global = counted().let { lo -> val hi = counted(); if (arch == 1) (lo shl 8) or hi else lo or (hi shl 8) }
                val n = counted()
                val fields = List(n) { Field(counted(), counted(), counted() and 0x1f) }
                var dev = 0
                if (header and 0x20 != 0) { val dn = counted(); repeat(dn) { counted(); dev += counted(); counted() } }
                defs[local] = Definition(global, fields, arch == 1, dev)
                continue
            }
            val def = defs[local] ?: throw FitFormatException("data message without definition")
            val values = HashMap<Int, Long>()
            for (f in def.fields) {
                val raw = ByteArray(f.size) { counted().toByte() }
                if (f.size != sizeOf(f.baseType)) continue // arrays and strings are skipped
                values[f.num] = readValue(raw, f.baseType, def.bigEndian) ?: continue
            }
            repeat(def.devBytes) { counted() }
            values[253]?.let { lastTimestamp = it } ?: compressedOffset?.let {
                var ts = (lastTimestamp and 0x1f.inv().toLong()) + it
                if (it < (lastTimestamp and 0x1f)) ts += 0x20
                lastTimestamp = ts; values[253] = ts
            }
            when (def.global) {
                MSG_RECORD -> values[253]?.let { t ->
                    val lat = values[0]; val lon = values[1]
                    val pos = lat != null && lon != null && lat != INVALID_S32.toLong() && lon != INVALID_S32.toLong()
                    samples += ExchangeSample(unixMillis(t),
                        if (pos) (lat!! / SEMICIRCLES_PER_DEGREE).coerceIn(-90.0, 90.0) else null, if (pos) (lon!! / SEMICIRCLES_PER_DEGREE).coerceIn(-180.0, 180.0) else null,
                        values[2]?.let { it / 5.0 - 500.0 }, values[3]?.toInt(), values[4]?.toInt(), values[7]?.toInt(), values[5]?.let { it / 100.0 })
                }
                MSG_LAP -> { val s = values[2]; val e = values[7]; if (s != null && e != null) laps += ExchangeLap(unixMillis(s), e, values[9]?.let { it / 100.0 }, values[11]?.toInt()?.takeIf { it > 0 }) }
                MSG_SESSION -> { values[5]?.let { sport = sportType(it.toInt()) }; values[2]?.let { startedFit = it } }
            }
        }
        val computed = crc
        val stored = (stream.read().also { if (it < 0) throw FitFormatException("file is truncated") }) or ((stream.read().also { if (it < 0) throw FitFormatException("file is truncated") }) shl 8)
        if (stored != computed) throw FitFormatException("file CRC mismatch")
        val start = startedFit?.let(::unixMillis) ?: laps.firstOrNull()?.startedAtMillis ?: samples.firstOrNull()?.timestampMillis ?: 0
        return ExchangeDecode(ExchangeActivity(sport ?: ActivityType.OTHER, start, samples, laps), emptyList())
    }

    private fun sizeOf(base: Int) = when (base) { BT_ENUM, BT_SINT8, BT_UINT8, BT_UINT8Z -> 1; BT_SINT16, BT_UINT16, BT_UINT16Z -> 2; BT_SINT32, BT_UINT32, BT_UINT32Z -> 4; else -> 0 }

    /** Returns null for the base type's invalid value or an unsupported base type. */
    private fun readValue(raw: ByteArray, base: Int, bigEndian: Boolean): Long? {
        val b = ByteBuffer.wrap(raw).order(if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        return when (base) {
            BT_ENUM, BT_UINT8 -> (raw[0].toInt() and 0xff).takeIf { it != 0xFF }?.toLong()
            BT_SINT8 -> raw[0].toLong().takeIf { it != 0x7FL }
            BT_UINT8Z -> (raw[0].toInt() and 0xff).takeIf { it != 0 }?.toLong()
            BT_SINT16 -> b.short.toLong().takeIf { it != 0x7FFFL }
            BT_UINT16 -> (b.short.toLong() and 0xffff).takeIf { it != 0xFFFFL }
            BT_UINT16Z -> (b.short.toLong() and 0xffff).takeIf { it != 0L }
            BT_SINT32 -> b.int.toLong().takeIf { it != Int.MAX_VALUE.toLong() }
            BT_UINT32 -> (b.int.toLong() and 0xffffffffL).takeIf { it != 0xFFFFFFFFL }
            BT_UINT32Z -> (b.int.toLong() and 0xffffffffL).takeIf { it != 0L }
            else -> null
        }
    }
}
