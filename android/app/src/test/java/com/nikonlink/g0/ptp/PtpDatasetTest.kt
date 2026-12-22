package com.nikonlink.g0.ptp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PtpDatasetTest {

    @Test
    fun parsesDeviceInfo() {
        val info = parseDeviceInfo(TestDatasets.deviceInfo())
        assertEquals("NIKON CORPORATION", info.manufacturer)
        assertEquals("NIKON Z 30", info.model)
        assertEquals("C 1.20", info.deviceVersion)
        assertEquals("TEST0001", info.serialNumber)
        assertTrue(0x1001 in info.operationsSupported)
        assertTrue(0x101B in info.operationsSupported)
        assertEquals("NIKON CORPORATION / NIKON Z 30 / C 1.20", info.displayName())
    }

    @Test
    fun parsesStorageIdsAndHandles() {
        assertEquals(listOf(0x00010001L, 0x00010002L), parseStorageIds(TestDatasets.u32Array(listOf(0x00010001L, 0x00010002L))))
        assertEquals(listOf(1L, 2L, 3L), parseObjectHandles(TestDatasets.u32Array(listOf(1, 2, 3))))
        assertEquals(emptyList<Long>(), parseObjectHandles(TestDatasets.u32Array(emptyList())))
    }

    @Test
    fun parsesObjectInfo() {
        val info = parseObjectInfo(7L, TestDatasets.objectInfo(filename = "DSC_0007.JPG", format = 0x3801, thumbSize = 3456))
        assertEquals(7L, info.handle)
        assertEquals("DSC_0007.JPG", info.filename)
        assertEquals("20261221T120000", info.captureDate)
        assertEquals(0x3801, info.formatCode)
        assertEquals(3456L, info.thumbCompressedSize)
        assertEquals(160L, info.thumbWidth)
        assertEquals(120L, info.thumbHeight)
        assertEquals(6000L, info.imageWidth)
        assertEquals(4000L, info.imageHeight)
        assertTrue(info.isJpeg())
        assertFalse(info.isVideo())
    }

    @Test
    fun parsesEvDevicePropDescAndEncodesSignedValue() {
        val desc = parseDevicePropDesc(TestDatasets.devicePropDesc())
        assertEquals(0x5010, desc.propertyCode)
        assertEquals(PtpDataType.INT16, desc.dataType)
        assertEquals(1, desc.getSet)
        assertEquals(-333L, desc.current)
        assertEquals(-5000L, desc.min)
        assertEquals(5000L, desc.max)
        assertEquals(333L, desc.step)
        assertEquals(1, desc.formFlag)
        assertTrue(desc.enumValues.isEmpty())
        assertArrayEquals(byteArrayOf(0xB3.toByte(), 0xFE.toByte()), encodePtpInt(-333, desc.dataType))
        assertEquals(-333L, decodePtpInt(encodePtpInt(-333, desc.dataType), desc.dataType))
        assertEquals(5000L, decodePtpInt(encodePtpInt(5000, desc.dataType), desc.dataType))
    }

    @Test
    fun parsesShortPtpStringAndEmptyValue() {
        val r = PtpReader(TestDatasets.pstring("ABC") + TestDatasets.pstring(""))
        assertEquals("ABC", r.string())
        assertEquals("", r.string())
        assertEquals(0, r.remaining())
    }
}
