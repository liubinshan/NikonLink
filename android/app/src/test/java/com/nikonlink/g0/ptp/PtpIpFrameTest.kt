package com.nikonlink.g0.ptp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PtpIpFrameTest {

    @Test
    fun encodeWritesLittleEndianLengthAndType() {
        val bytes = PtpIpFrame.encode(6, byteArrayOf(1, 2, 3))
        assertEquals(11, bytes.size)
        assertEquals(11, Le.u32(bytes, 0).toInt())
        assertEquals(6, Le.u32(bytes, 4).toInt())
        assertArrayEquals(byteArrayOf(1, 2, 3), bytes.copyOfRange(8, 11))
        assertEquals(0x0B, bytes[0].toInt())
        assertEquals(0x06, bytes[4].toInt())
    }

    @Test
    fun roundTripPreservesPayload() {
        val payload = ByteArray(4096) { (it * 31 + 7).toByte() }
        val encoded = PtpIpFrame.encode(PtpIpFrame.DATA, payload)
        val decoded = PtpIpFrame.read(ByteArrayInputStream(encoded))
        assertEquals(PtpIpFrame.DATA, decoded.type)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun readHandlesZeroLengthPayload() {
        val encoded = PtpIpFrame.encode(PtpIpFrame.PROBE_RESPONSE)
        val decoded = PtpIpFrame.read(ByteArrayInputStream(encoded))
        assertEquals(PtpIpFrame.PROBE_RESPONSE, decoded.type)
        assertEquals(0, decoded.payload.size)
    }

    @Test
    fun rejectsFrameLengthSmallerThanHeader() {
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(7).putInt(1).array()
        try {
            PtpIpFrame.read(ByteArrayInputStream(header))
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("invalid PTP/IP frame length"))
        }
    }

    @Test
    fun rejectsFrameLengthAboveGuard() {
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(PtpIpFrame.MAX_FRAME_BYTES + 1).putInt(10).array()
        try {
            PtpIpFrame.read(ByteArrayInputStream(header))
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("invalid PTP/IP frame length"))
        }
    }

    @Test(expected = EOFException::class)
    fun truncatedPayloadIsEof() {
        val encoded = PtpIpFrame.encode(PtpIpFrame.DATA, byteArrayOf(1, 2, 3, 4))
        PtpIpFrame.read(ByteArrayInputStream(encoded.copyOfRange(0, encoded.size - 2)))
    }
}
