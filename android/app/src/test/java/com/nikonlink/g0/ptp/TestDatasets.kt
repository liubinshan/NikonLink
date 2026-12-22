package com.nikonlink.g0.ptp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Small, self-contained dataset builders used by the JVM tests. */
internal object TestDatasets {
    private val jpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10,
        0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
        0xFF.toByte(), 0xD9.toByte(),
    )

    fun jpeg(): ByteArray = jpeg.copyOf()

    fun pstring(value: String): ByteArray {
        // PTP string: count is the number of UTF-16 code units, including the NUL.
        require(value.length < 254)
        val units = (value + "\u0000").toByteArray(Charsets.UTF_16LE)
        return byteArrayOf((value.length + 1).toByte()) + units
    }

    private fun u16(v: Int): ByteArray = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()
    private fun u32(v: Long): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
    private fun u64(v: Long): ByteArray = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()

    fun u32Array(values: List<Long>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32(values.size.toLong()))
        values.forEach { out.write(u32(it)) }
        return out.toByteArray()
    }

    fun u16Array(values: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32(values.size.toLong()))
        values.forEach { out.write(u16(it)) }
        return out.toByteArray()
    }

    fun deviceInfo(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u16(100)) // StandardVersion 1.00
        out.write(u32(0x4E494B4FL)) // VendorExtensionID
        out.write(u16(0x0100))
        out.write(pstring("NikonLink G0 test"))
        out.write(u16(0))
        out.write(u16Array(listOf(0x1001, 0x1002, 0x1004, 0x1007, 0x1008, 0x100A, 0x101B)))
        out.write(u16Array(emptyList()))
        out.write(u16Array(emptyList()))
        out.write(u16Array(listOf(0x3801)))
        out.write(u16Array(listOf(0x3801)))
        out.write(pstring("NIKON CORPORATION"))
        out.write(pstring("NIKON Z 30"))
        out.write(pstring("C 1.20"))
        out.write(pstring("TEST0001"))
        return out.toByteArray()
    }

    fun objectInfo(
        filename: String = "DSC_0001.JPG",
        format: Int = 0x3801,
        thumbSize: Long = 3456,
        imageWidth: Long = 6000,
        imageHeight: Long = 4000,
        captureDate: String = "20261221T120000",
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32(0x00010001L)) // StorageID
        out.write(u16(format))
        out.write(u16(0)) // ProtectionStatus
        out.write(u32(5_000_000))
        out.write(u16(0x3801)) // ThumbFormat JPEG
        out.write(u32(thumbSize))
        out.write(u32(160))
        out.write(u32(120))
        out.write(u32(imageWidth))
        out.write(u32(imageHeight))
        out.write(u32(24))
        out.write(u32(0))
        out.write(u16(0))
        out.write(u32(0))
        out.write(u32(0))
        out.write(pstring(filename))
        out.write(pstring(captureDate))
        out.write(pstring(captureDate))
        out.write(pstring(""))
        return out.toByteArray()
    }

    fun devicePropDesc(
        code: Int = 0x5010,
        type: Int = PtpDataType.INT16,
        getSet: Int = 1,
        factory: Int = 0,
        current: Int = -333,
        form: Int = 1,
        min: Int = -5000,
        max: Int = 5000,
        step: Int = 333,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u16(code))
        out.write(u16(type))
        out.write(byteArrayOf(getSet.toByte()))
        out.write(u16(factory))
        out.write(u16(current))
        out.write(byteArrayOf(form.toByte()))
        if (form == 1) {
            out.write(u16(min)); out.write(u16(max)); out.write(u16(step))
        }
        return out.toByteArray()
    }

    fun startDataPayload(transactionId: Int, totalLength: Long): ByteArray =
        u32(transactionId.toLong()) + u64(totalLength)

    fun dataPayload(transactionId: Int, data: ByteArray): ByteArray = u32(transactionId.toLong()) + data
}
