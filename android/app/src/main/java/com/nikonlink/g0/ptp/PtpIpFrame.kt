package com.nikonlink.g0.ptp

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * PTP/IP frame: [u32 length][u32 type][payload], little-endian.
 * length includes the 8-byte header.  CIPA DC-005-2005 / ISO 15740 transport.
 */
data class PtpIpFrame(val type: Int, val payload: ByteArray) {

    companion object {
        const val HEADER_SIZE = 8
        const val MAX_FRAME_BYTES = 64 * 1024 * 1024

        const val INIT_COMMAND_REQUEST = 1
        const val INIT_COMMAND_ACK = 2
        const val INIT_EVENT_REQUEST = 3
        const val INIT_EVENT_ACK = 4
        const val INIT_FAIL = 5
        const val OPERATION_REQUEST = 6
        const val OPERATION_RESPONSE = 7
        const val EVENT = 8
        const val START_DATA = 9
        const val DATA = 10
        const val CANCEL = 11
        const val END_DATA = 12
        const val PROBE_REQUEST = 13
        const val PROBE_RESPONSE = 14

        fun encode(type: Int, payload: ByteArray = ByteArray(0)): ByteArray {
            require(payload.size <= MAX_FRAME_BYTES - HEADER_SIZE) {
                "payload too large: ${payload.size}"
            }
            val out = ByteBuffer.allocate(HEADER_SIZE + payload.size)
                .order(ByteOrder.LITTLE_ENDIAN)
            out.putInt(HEADER_SIZE + payload.size)
            out.putInt(type)
            out.put(payload)
            return out.array()
        }

        /** Read exactly one frame from a blocking stream. Throws EOFException / IOException. */
        @Throws(IOException::class)
        fun read(input: InputStream): PtpIpFrame {
            val header = readExactly(input, HEADER_SIZE, "frame header")
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val length = bb.int.toLong() and 0xFFFFFFFFL
            val type = bb.int
            if (length < HEADER_SIZE || length > MAX_FRAME_BYTES) {
                throw IOException("invalid PTP/IP frame length: $length (type=$type)")
            }
            val payload = readExactly(input, (length - HEADER_SIZE).toInt(), "frame payload")
            return PtpIpFrame(type, payload)
        }

        @Throws(IOException::class)
        private fun readExactly(input: InputStream, count: Int, what: String): ByteArray {
            if (count == 0) return ByteArray(0)
            val out = ByteArray(count)
            var off = 0
            while (off < count) {
                val n = input.read(out, off, count - off)
                if (n < 0) {
                    throw EOFException("EOF while reading $what ($off/$count bytes)")
                }
                off += n
            }
            return out
        }
    }
}

internal object Le {
    fun u16(bytes: ByteArray, offset: Int): Int {
        require(offset >= 0 && offset + 2 <= bytes.size) { "u16 out of bounds: $offset/${bytes.size}" }
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun u32(bytes: ByteArray, offset: Int): Long {
        require(offset >= 0 && offset + 4 <= bytes.size) { "u32 out of bounds: $offset/${bytes.size}" }
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    fun u64(bytes: ByteArray, offset: Int): Long {
        require(offset >= 0 && offset + 8 <= bytes.size) { "u64 out of bounds: $offset/${bytes.size}" }
        var v = 0L
        for (i in 7 downTo 0) {
            v = (v shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return v
    }

    fun putU16(buf: ByteBuffer, value: Int) {
        buf.put(value.toByte())
        buf.put((value ushr 8).toByte())
    }

    fun putU32(buf: ByteBuffer, value: Long) {
        buf.put((value and 0xFF).toByte())
        buf.put(((value ushr 8) and 0xFF).toByte())
        buf.put(((value ushr 16) and 0xFF).toByte())
        buf.put(((value ushr 24) and 0xFF).toByte())
    }

    fun hex(bytes: ByteArray, max: Int = 64): String {
        val n = minOf(bytes.size, max)
        return bytes.copyOfRange(0, n).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) } +
            if (bytes.size > n) " …(+${bytes.size - n})" else ""
    }
}

internal fun ByteArray.u16(offset: Int): Int = Le.u16(this, offset)
internal fun ByteArray.u32(offset: Int): Long = Le.u32(this, offset)
internal fun ByteArray.u64(offset: Int): Long = Le.u64(this, offset)
