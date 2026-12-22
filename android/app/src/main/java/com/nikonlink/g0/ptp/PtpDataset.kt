package com.nikonlink.g0.ptp

import java.nio.charset.Charset

/**
 * Minimal ISO 15740 dataset parser for the G0 read path.
 * Only the fields needed by the debug screen are parsed.  A parse error is
 * surfaced with an offset so a hex dump from the log is actionable.
 */
class PtpDatasetException(message: String) : Exception(message)

private val UTF16LE: Charset = Charsets.UTF_16LE

internal class PtpReader(private val bytes: ByteArray) {
    var pos: Int = 0
        private set

    fun remaining(): Int = bytes.size - pos

    private fun need(n: Int) {
        if (n < 0 || pos + n > bytes.size) {
            throw PtpDatasetException("unexpected end of PTP dataset at offset $pos (need $n, size ${bytes.size})")
        }
    }

    fun u8(): Int {
        need(1)
        return bytes[pos++].toInt() and 0xFF
    }

    fun u16(): Int {
        need(2)
        val v = Le.u16(bytes, pos)
        pos += 2
        return v
    }

    fun u32(): Long {
        need(4)
        val v = Le.u32(bytes, pos)
        pos += 4
        return v
    }

    fun u64(): Long {
        need(8)
        val v = Le.u64(bytes, pos)
        pos += 8
        return v
    }

    fun skip(n: Int) {
        need(n)
        pos += n
    }

    /** PTP string: UINT8 number of UTF-16 code units (including NUL), then the code units. */
    fun string(): String {
        val count = u8()
        if (count == 0) return ""
        need(count * 2)
        val raw = bytes.copyOfRange(pos, pos + count * 2)
        pos += count * 2
        return String(raw, UTF16LE).trimEnd('\u0000')
    }

    fun u16Array(): List<Int> {
        val count = u32().toInt()
        if (count < 0 || count > 65535) throw PtpDatasetException("implausible u16 array count $count at offset $pos")
        need(count * 2)
        val out = ArrayList<Int>(count)
        repeat(count) { out += u16() }
        return out
    }

    fun u32Array(): List<Long> {
        val count = u32().toInt()
        if (count < 0 || count > 1_000_000) throw PtpDatasetException("implausible u32 array count $count at offset $pos")
        need(count * 4)
        val out = ArrayList<Long>(count)
        repeat(count) { out += u32() }
        return out
    }
}

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val serialNumber: String,
    val standardVersion: Int,
    val operationsSupported: Set<Int>,
) {
    fun displayName(): String = listOf(manufacturer, model, deviceVersion).filter { it.isNotBlank() }.joinToString(" / ")
}

fun parseDeviceInfo(bytes: ByteArray): DeviceInfo {
    val r = PtpReader(bytes)
    val standardVersion = r.u16()
    r.u32() // VendorExtensionID
    r.u16() // VendorExtensionVersion
    r.string() // VendorExtensionDesc
    r.u16() // FunctionalMode
    val operations = r.u16Array()
    r.u16Array() // EventsSupported
    r.u16Array() // DevicePropertiesSupported
    r.u16Array() // CaptureFormats
    r.u16Array() // ImageFormats
    val manufacturer = r.string()
    val model = r.string()
    val deviceVersion = r.string()
    val serialNumber = r.string()
    return DeviceInfo(
        manufacturer = manufacturer,
        model = model,
        deviceVersion = deviceVersion,
        serialNumber = serialNumber,
        standardVersion = standardVersion,
        operationsSupported = operations.toSet(),
    )
}

data class ObjectInfo(
    val handle: Long,
    val storageId: Long,
    val formatCode: Int,
    val protectionStatus: Int,
    val compressedSize: Long,
    val thumbFormat: Int,
    val thumbCompressedSize: Long,
    val thumbWidth: Long,
    val thumbHeight: Long,
    val imageWidth: Long,
    val imageHeight: Long,
    val imageBitDepth: Long,
    val filename: String,
    val captureDate: String,
) {
    fun isDirectory(): Boolean = formatCode == PTP_FORMAT_ASSOCIATION
    fun isJpeg(): Boolean = formatCode == PTP_FORMAT_JPEG || extension() in JPEG_EXTENSIONS
    fun isVideo(): Boolean = extension() in VIDEO_EXTENSIONS
    fun kind(): String = when {
        isDirectory() -> "DIR"
        extension() == "NEF" -> "NEF"
        isVideo() -> "VIDEO"
        isJpeg() -> "JPEG"
        else -> "0x%04X".format(formatCode)
    }

    private fun extension(): String = filename.substringAfterLast('.', "").uppercase()

    companion object {
        const val PTP_FORMAT_JPEG = 0x3801
        const val PTP_FORMAT_ASSOCIATION = 0x3001
        val JPEG_EXTENSIONS = setOf("JPG", "JPEG")
        val VIDEO_EXTENSIONS = setOf("MOV", "MP4")
    }
}

fun parseObjectInfo(handle: Long, bytes: ByteArray): ObjectInfo {
    val r = PtpReader(bytes)
    val storageId = r.u32()
    val formatCode = r.u16()
    val protectionStatus = r.u16()
    val compressedSize = r.u32()
    val thumbFormat = r.u16()
    val thumbSize = r.u32()
    val thumbWidth = r.u32()
    val thumbHeight = r.u32()
    val imageWidth = r.u32()
    val imageHeight = r.u32()
    val imageBitDepth = r.u32()
    r.u32() // ParentObject
    r.u16() // AssociationType
    r.u32() // AssociationDesc
    r.u32() // SequenceNumber
    val filename = r.string()
    val captureDate = r.string()
    // ModificationDate and Keywords intentionally not needed for G0.
    return ObjectInfo(
        handle = handle,
        storageId = storageId,
        formatCode = formatCode,
        protectionStatus = protectionStatus,
        compressedSize = compressedSize,
        thumbFormat = thumbFormat,
        thumbCompressedSize = thumbSize,
        thumbWidth = thumbWidth,
        thumbHeight = thumbHeight,
        imageWidth = imageWidth,
        imageHeight = imageHeight,
        imageBitDepth = imageBitDepth,
        filename = filename,
        captureDate = captureDate,
    )
}

fun parseStorageIds(bytes: ByteArray): List<Long> = PtpReader(bytes).u32Array()

fun parseObjectHandles(bytes: ByteArray): List<Long> = PtpReader(bytes).u32Array()

/** ISO 15740 data type codes used by DevicePropDesc. */
object PtpDataType {
    const val INT8 = 0x0001
    const val UINT8 = 0x0002
    const val INT16 = 0x0003
    const val UINT16 = 0x0004
    const val INT32 = 0x0005
    const val UINT32 = 0x0006
    const val INT64 = 0x0007
    const val UINT64 = 0x0008
    const val STRING = 0x0009

    fun size(type: Int): Int? = when (type) {
        INT8, UINT8 -> 1
        INT16, UINT16 -> 2
        INT32, UINT32 -> 4
        INT64, UINT64 -> 8
        else -> null
    }

    fun signed(type: Int): Boolean = type == INT8 || type == INT16 || type == INT32 || type == INT64
}

private fun PtpReader.readPropValue(type: Int): Long = when (type) {
    PtpDataType.INT8 -> u8().toByte().toLong()
    PtpDataType.UINT8 -> u8().toLong()
    PtpDataType.INT16 -> u16().toShort().toLong()
    PtpDataType.UINT16 -> u16().toLong()
    PtpDataType.INT32 -> u32().toInt().toLong()
    PtpDataType.UINT32 -> u32()
    PtpDataType.INT64 -> u64()
    PtpDataType.UINT64 -> u64()
    else -> throw PtpDatasetException("unsupported numeric property data type 0x%04X".format(type))
}

data class DevicePropDesc(
    val propertyCode: Int,
    val dataType: Int,
    val getSet: Int,
    val factoryDefault: Long,
    val current: Long,
    /** Present only when formFlag == 0x01 (range). */
    val min: Long?,
    val max: Long?,
    val step: Long?,
    /** 0=none, 1=range, 2=enumeration. */
    val formFlag: Int,
    val enumValues: List<Long>,
)

/**
 * ISO 15740 GetDevicePropDesc dataset:
 *   code u16, type u16, getSet u8, factory default, current, formFlag u8,
 *   then range (min,max,step) or enum (u16 count + values).  Only numeric
 *   properties (the ones this debug screen needs) are supported.
 */
fun parseDevicePropDesc(bytes: ByteArray): DevicePropDesc {
    val r = PtpReader(bytes)
    val code = r.u16()
    val type = r.u16()
    val getSet = r.u8()
    val factory = r.readPropValue(type)
    val current = r.readPropValue(type)
    val form = r.u8()
    var min: Long? = null
    var max: Long? = null
    var step: Long? = null
    val enums = ArrayList<Long>()
    when (form) {
        0x00 -> Unit
        0x01 -> {
            min = r.readPropValue(type)
            max = r.readPropValue(type)
            step = r.readPropValue(type)
        }
        0x02 -> {
            val count = r.u16()
            repeat(count) { enums += r.readPropValue(type) }
        }
        else -> throw PtpDatasetException("unknown property form flag 0x%02X".format(form))
    }
    return DevicePropDesc(code, type, getSet, factory, current, min, max, step, form, enums)
}

/** Decode a numeric PTP property value of [dataType] from raw little-endian bytes. */
fun decodePtpInt(bytes: ByteArray, dataType: Int): Long {
    val size = PtpDataType.size(dataType) ?: throw PtpDatasetException("unsupported data type 0x%04X".format(dataType))
    if (bytes.size < size) throw PtpDatasetException("property value too short: ${bytes.size} < $size")
    val bb = java.nio.ByteBuffer.wrap(bytes, 0, size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    return when (dataType) {
        PtpDataType.INT8 -> bb.get().toLong()
        PtpDataType.UINT8 -> (bb.get().toInt() and 0xFF).toLong()
        PtpDataType.INT16 -> bb.short.toLong()
        PtpDataType.UINT16 -> (bb.short.toInt() and 0xFFFF).toLong()
        PtpDataType.INT32 -> bb.int.toLong()
        PtpDataType.UINT32 -> (bb.int.toLong() and 0xFFFFFFFFL)
        PtpDataType.INT64, PtpDataType.UINT64 -> bb.long
        else -> throw PtpDatasetException("unsupported data type 0x%04X".format(dataType))
    }
}

/** Encode a numeric PTP property value of [dataType] to little-endian bytes. */
fun encodePtpInt(value: Long, dataType: Int): ByteArray {
    val size = PtpDataType.size(dataType) ?: throw PtpDatasetException("unsupported data type 0x%04X".format(dataType))
    val bb = java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    return when (dataType) {
        PtpDataType.INT8, PtpDataType.UINT8 -> bb.put(value.toByte()).array()
        PtpDataType.INT16, PtpDataType.UINT16 -> bb.putShort(value.toShort()).array()
        PtpDataType.INT32, PtpDataType.UINT32 -> bb.putInt(value.toInt()).array()
        PtpDataType.INT64, PtpDataType.UINT64 -> bb.putLong(value).array()
        else -> throw PtpDatasetException("unsupported data type 0x%04X".format(dataType))
    }
}


/** Find the first SOI (FFD8) and last EOI (FFD9) in a Nikon payload, if present. */
fun extractJpegPayload(source: ByteArray): ByteArray? {
    var start = -1
    var end = -1
    var i = 0
    while (i < source.size - 1) {
        val a = source[i].toInt() and 0xFF
        val b = source[i + 1].toInt() and 0xFF
        if (start < 0 && a == 0xFF && b == 0xD8) start = i
        if (start >= 0 && a == 0xFF && b == 0xD9) end = i + 2
        i++
    }
    if (start < 0 || end <= start) return null
    return source.copyOfRange(start, end)
}
