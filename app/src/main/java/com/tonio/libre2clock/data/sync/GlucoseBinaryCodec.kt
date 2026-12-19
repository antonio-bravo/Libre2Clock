package com.tonio.libre2clock.data.sync

import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.util.TimestampParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compact binary delta + ZigZag varint + GZIP codec for monthly glucose history buckets.
 * Wire format ("L2C1"):
 *  - 4 bytes magic: 'L','2','C','1'
 *  - unsigned varint: record count
 *  - per record (sorted ascending by epochSec):
 *      - zigzag varint: deltaEpochSec (from previous epochSec, 0 for first)
 *      - zigzag varint: deltaRawValue (from previous rawValue, 0 for first)
 *      - 1 byte: trendArrow (0..255, 3 = flat default)
 */
object GlucoseBinaryCodec {

    private val MAGIC = byteArrayOf(0x4C, 0x32, 0x43, 0x31) // "L2C1"

    fun monthKeyUtc(epochSec: Long): String {
        val zdt = Instant.ofEpochSecond(epochSec).atZone(ZoneOffset.UTC)
        return String.format("%04d-%02d", zdt.year, zdt.monthValue)
    }

    fun recentMonthKeysUtc(nowMs: Long = System.currentTimeMillis(), days: Long = 90): List<String> {
        val start = Instant.ofEpochMilli(nowMs - days * 86_400_000L).atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1)
        val end = Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1)
        val keys = mutableListOf<String>()
        var cursor = start
        while (!cursor.isAfter(end)) {
            keys.add(String.format("%04d-%02d", cursor.year, cursor.monthValue))
            cursor = cursor.plusMonths(1)
        }
        return keys
    }

    fun resolveEpochSeconds(m: GlucoseMeasurement): Long? {
        m.epochSeconds?.takeIf { it > 0 }?.let { return if (it > 1_000_000_000_000L) it / 1000L else it }
        return TimestampParser.parseMeasurementInstant(m)?.epochSecond
    }

    fun encode(measurements: List<GlucoseMeasurement>): ByteArray {
        val dedup = HashMap<Long, Pair<Int, Int>>(measurements.size)
        for (m in measurements) {
            val sec = resolveEpochSeconds(m) ?: continue
            val raw = if (m.value > 0) m.value else m.valueInMgPerDl
            if (sec <= 0L || raw <= 0) continue
            val arrow = (m.trendArrow ?: 3).coerceIn(0, 255)
            dedup[sec] = raw to arrow
        }

        val sorted = dedup.entries.sortedBy { it.key }
        val rawBuf = ByteArrayOutputStream(sorted.size * 4 + 16)
        rawBuf.write(MAGIC)
        writeUnsignedVarint(rawBuf, sorted.size.toLong())

        var prevSec = 0L
        var prevVal = 0
        for ((sec, pair) in sorted) {
            val (rawVal, arrow) = pair
            writeSignedVarint(rawBuf, sec - prevSec)
            writeSignedVarint(rawBuf, (rawVal - prevVal).toLong())
            rawBuf.write(arrow)
            prevSec = sec
            prevVal = rawVal
        }

        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(rawBuf.toByteArray()) }
        return gzOut.toByteArray()
    }

    fun decode(gzipped: ByteArray): List<GlucoseMeasurement> {
        if (gzipped.isEmpty()) return emptyList()
        val data = GZIPInputStream(ByteArrayInputStream(gzipped)).use { it.readBytes() }
        if (data.size < 5) return emptyList()
        for (i in MAGIC.indices) {
            if (data[i] != MAGIC[i]) return emptyList()
        }

        val pos = intArrayOf(4)
        val count = readUnsignedVarint(data, pos).toInt().coerceAtLeast(0)
        val result = ArrayList<GlucoseMeasurement>(count)

        var prevSec = 0L
        var prevVal = 0
        for (i in 0 until count) {
            if (pos[0] >= data.size) break
            val sec = prevSec + readSignedVarint(data, pos)
            val rawVal = (prevVal + readSignedVarint(data, pos)).toInt()
            val arrow = if (pos[0] < data.size) (data[pos[0]++].toInt() and 0xFF) else 3
            prevSec = sec
            prevVal = rawVal

            val isoUtc = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(sec))
            result.add(
                GlucoseMeasurement(
                    factoryTimestamp = isoUtc,
                    timestamp = isoUtc,
                    valueInMgPerDl = rawVal,
                    trendArrow = arrow,
                    value = rawVal,
                    calibratedValue = rawVal,
                    epochSeconds = sec
                )
            )
        }
        return result
    }

    private fun writeUnsignedVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    private fun writeSignedVarint(out: ByteArrayOutputStream, value: Long) {
        val zigZag = (value shl 1) xor (value shr 63)
        writeUnsignedVarint(out, zigZag)
    }

    private fun readUnsignedVarint(buf: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < buf.size) {
            val b = buf[pos[0]++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return result
    }

    private fun readSignedVarint(buf: ByteArray, pos: IntArray): Long {
        val zz = readUnsignedVarint(buf, pos)
        return (zz ushr 1) xor -(zz and 1L)
    }
}
