package com.nikonlink.g0.ptp

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * End-to-end loopback test: real TCP sockets + the real PtpIpClient.
 * The fake camera implements only the G0 read path and deliberately has no
 * Android dependency, so this runs as a plain JVM unit test.
 */
class PtpIpClientTest {

    private lateinit var fake: FakeCamera
    private lateinit var client: PtpIpClient

    @Before
    fun setUp() {
        fake = FakeCamera()
        fake.start()
        client = PtpIpClient(log = { println("[client] $it") })
    }

    @After
    fun tearDown() {
        runCatching { client.close() }
        fake.close()
    }

    @Test(timeout = 15_000)
    fun handshakeOpenSessionAndFirstThumbnail() {
        client.open("127.0.0.1", fake.port)
        assertTrue(client.sessionOpen)
        assertEquals("NIKON Z 30", client.deviceInfo?.model)
        assertEquals("C 1.20", client.deviceInfo?.deviceVersion)

        val thumb = client.findFirstThumbnail(24)
        assertEquals("DSC_0001.JPG", thumb.info.filename)
        assertArrayEquals(TestDatasets.jpeg(), thumb.bytes)
        assertEquals(1, thumb.scannedObjects)

        assertEquals(
            listOf(
                "0x1002", "0x1001", "0x1004",
                "0x1007", "0x1008", "0x1007", "0x1008", "0x1007", "0x1008", "0x100A",
            ),
            fake.opcodes,
        )
        assertTrue("client should answer camera ProbeRequest", fake.probeAnswered)
    }

    @Test(timeout = 15_000)
    fun skipsObjectWithoutUsableThumbnail() {
        fake.firstHandleHasNoThumb = true
        client.open("127.0.0.1", fake.port)
        val thumb = client.findFirstThumbnail(24)
        assertEquals("DSC_0002.JPG", thumb.info.filename)
        assertArrayEquals(TestDatasets.jpeg(), thumb.bytes)
        assertEquals(2, thumb.scannedObjects)
    }

    @Test(timeout = 20_000)
    fun downloadsObjectInOneMiBChunks() {
        fake.objectBytes = ByteArray(2_500_000) { ((it * 31 + 11) and 0xFF).toByte() }
        client.open("127.0.0.1", fake.port)
        val got = client.downloadObject(1L, fake.objectBytes.size.toLong(), 1_048_576)
        assertArrayEquals(fake.objectBytes, got)
        assertEquals(
            listOf("0:1048576", "1048576:1048576", "2097152:402848"),
            fake.partialRequests,
        )
        assertTrue(client.sessionOpen)
    }

    @Test(timeout = 15_000)
    fun fetchesPartialObjectAtArbitraryOffset() {
        fake.objectBytes = ByteArray(1_500_000) { ((it * 17 + 5) and 0xFF).toByte() }
        client.open("127.0.0.1", fake.port)
        val mid = client.getPartialObject(1L, 1_000_000L, 200_000)
        assertArrayEquals(fake.objectBytes.copyOfRange(1_000_000, 1_200_000), mid)
    }

    @Test(timeout = 15_000)
    fun liveViewExtractsJpegAndCaptureAcknowledges() {
        client.open("127.0.0.1", fake.port)

        val folder = client.findLargestFolderHandles(2)
        assertNotNull(folder)
        assertEquals(SUBDIR_HANDLE, folder!!.folderHandle)
        assertEquals(listOf(1L, 2L), folder.handles)

        client.startLiveView()
        assertTrue(client.liveViewActive)
        val frame = client.getLiveViewFrame()
        assertArrayEquals(TestDatasets.jpeg(), frame)
        client.stopLiveView()
        assertTrue(!client.liveViewActive)

        client.captureToCard()
        assertEquals(1, fake.captureCount)
    }

    @Test(timeout = 15_000)
    fun readsNikonEventSdramHandleAndGetObject() {
        client.open("127.0.0.1", fake.port)
        val events = client.getNikonEvents()
        assertEquals(1, events.size)
        assertEquals(0xC101, events[0].code)
        assertEquals(3L, events[0].handle)
        val jpeg = client.getObject(3L)
        assertArrayEquals(TestDatasets.jpeg(), jpeg)
    }
}

private const val DCIM_HANDLE = 0x11000000L
private const val SUBDIR_HANDLE = 0x11000001L

private class FakeCamera {
    val port: Int
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    private val thread: Thread
    private val done = CountDownLatch(1)
    val opcodes = CopyOnWriteArrayList<String>()
    @Volatile var probeAnswered = false
    @Volatile var firstHandleHasNoThumb = false
    @Volatile var objectBytes: ByteArray = ByteArray(0)
    @Volatile var captureCount: Int = 0
    val partialRequests = CopyOnWriteArrayList<String>()

    init {
        port = server.localPort
        thread = Thread({ serve() }, "fake-camera").apply { isDaemon = true }
    }

    fun start() {
        thread.start()
    }

    fun awaitIdle() {
        assertTrue("fake camera did not finish", done.await(3, TimeUnit.SECONDS))
    }

    fun close() {
        runCatching { server.close() }
        done.countDown()
    }

    private fun serve() {
        var cmd: Socket? = null
        var ev: Socket? = null
        try {
            cmd = server.accept()
            val cmdIn = DataInputStream(cmd.getInputStream())
            val cmdOut = cmd.getOutputStream()
            val init = PtpIpFrame.read(cmdIn)
            check(init.type == PtpIpFrame.INIT_COMMAND_REQUEST)
            // InitCommandAck: connectionNumber + responderGUID + cameraName at payload offset 20.
            val name = "NIKON Z 30".toByteArray(Charsets.UTF_16LE)
            val ackPayload = ByteBuffer.allocate(4 + 16 + name.size + 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1)
                .put(ByteArray(16) { 0x11 })
                .put(name)
                .putShort(0)
                .putInt(0x00010000)
                .array()
            writeFrame(cmdOut, PtpIpFrame.INIT_COMMAND_ACK, ackPayload)

            ev = server.accept()
            val evIn = DataInputStream(ev.getInputStream())
            val evOut = ev.getOutputStream()
            val initEvent = PtpIpFrame.read(evIn)
            check(initEvent.type == PtpIpFrame.INIT_EVENT_REQUEST)
            check(initEvent.payload.size >= 4 && initEvent.payload.u32(0).toInt() == 1)
            writeFrame(evOut, PtpIpFrame.INIT_EVENT_ACK)

            // Exercise the client's event reader: ProbeRequest must be answered on the event socket.
            writeFrame(evOut, PtpIpFrame.PROBE_REQUEST)
            ev.soTimeout = 2000
            val probeReply = PtpIpFrame.read(evIn)
            probeAnswered = probeReply.type == PtpIpFrame.PROBE_RESPONSE
            ev.soTimeout = 0

            while (true) {
                val frame = try {
                    PtpIpFrame.read(cmdIn)
                } catch (_: EOFException) {
                    break
                }
                if (frame.type != PtpIpFrame.OPERATION_REQUEST) {
                    error("unexpected frame type ${frame.type} on command channel")
                }
                val opcode = frame.payload.u16(4)
                val tx = frame.payload.u32(6).toInt()
                val p0 = if (frame.payload.size >= 14) frame.payload.u32(10) else 0L
                val p1 = if (frame.payload.size >= 18) frame.payload.u32(14) else 0L
                val p2 = if (frame.payload.size >= 22) frame.payload.u32(18) else 0L
                opcodes.add("0x%04X".format(opcode))

                when (opcode) {
                    0x1002 -> {
                        check(tx == 0)
                        respond(cmdOut, opcode, tx, null)
                    }
                    0x1001 -> respond(cmdOut, opcode, tx, TestDatasets.deviceInfo())
                    0x1004 -> respond(cmdOut, opcode, tx, TestDatasets.u32Array(listOf(0x00010001L)))
                    0x1007 -> {
                        // Mirror the real Z 30: root only shows DCIM; the files are nested below it.
                        check(p0 == 0x00010001L)
                        val handles = when (p2) {
                            0xFFFFFFFFL -> listOf(DCIM_HANDLE)
                            DCIM_HANDLE -> listOf(SUBDIR_HANDLE)
                            SUBDIR_HANDLE -> listOf(1L, 2L)
                            else -> error("unexpected GetObjectHandles parent=0x%08X".format(p2))
                        }
                        respond(cmdOut, opcode, tx, TestDatasets.u32Array(handles))
                    }
                    0x1008 -> {
                        val info = when (p0) {
                            DCIM_HANDLE -> TestDatasets.objectInfo(
                                filename = "DCIM", format = 0x3001, thumbSize = 0,
                                imageWidth = 0, imageHeight = 0, captureDate = "",
                            )
                            SUBDIR_HANDLE -> TestDatasets.objectInfo(
                                filename = "100NIKON", format = 0x3001, thumbSize = 0,
                                imageWidth = 0, imageHeight = 0, captureDate = "",
                            )
                            1L -> {
                                val thumbSize = if (firstHandleHasNoThumb) 0L else 3456L
                                TestDatasets.objectInfo(filename = "DSC_0001.JPG", thumbSize = thumbSize)
                            }
                            2L -> TestDatasets.objectInfo(filename = "DSC_0002.JPG")
                            else -> error("unexpected GetObjectInfo handle=$p0")
                        }
                        respond(cmdOut, opcode, tx, info)
                    }
                    0x100A -> respond(cmdOut, opcode, tx, TestDatasets.jpeg())
                    0x9201, 0x9202, 0x9207 -> {
                        if (opcode == 0x9207) captureCount++
                        respond(cmdOut, opcode, tx, null)
                    }
                    0x9203 -> {
                        // Nikon may put a small vendor header before the JPEG; client must strip it.
                        val withHeader = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08) + TestDatasets.jpeg()
                        respond(cmdOut, opcode, tx, withHeader)
                    }
                    0x90C7 -> {
                        // [u16 count][u16 code=0xC101][u32 handle=3]
                        val payload = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                            .putShort(1).putShort(0xC101.toShort()).putInt(3).array()
                        respond(cmdOut, opcode, tx, payload)
                    }
                    0x1009 -> respond(cmdOut, opcode, tx, TestDatasets.jpeg())
                    0x101B -> {
                        val offset = p1.toInt()
                        val count = p2.toInt()
                        partialRequests.add("$offset:$count")
                        val from = offset.coerceIn(0, objectBytes.size)
                        val to = (offset + count).coerceAtMost(objectBytes.size)
                        val slice = if (to > from) objectBytes.copyOfRange(from, to) else ByteArray(0)
                        respond(cmdOut, opcode, tx, slice)
                    }
                    else -> respond(cmdOut, opcode, tx, null, code = 0x2005)
                }
            }
        } catch (e: Exception) {
            // A close from the test can legitimately interrupt accept/read.
            if (server.isClosed) return
            throw e
        } finally {
            runCatching { cmd?.close() }
            runCatching { ev?.close() }
            done.countDown()
        }
    }

    private fun respond(
        out: OutputStream,
        opcode: Int,
        tx: Int,
        data: ByteArray?,
        code: Int = 0x2001,
    ) {
        if (data != null) {
            writeFrame(out, PtpIpFrame.START_DATA, TestDatasets.startDataPayload(tx, data.size.toLong()))
            writeFrame(out, PtpIpFrame.DATA, TestDatasets.dataPayload(tx, data))
            writeFrame(out, PtpIpFrame.END_DATA, TestDatasets.dataPayload(tx, ByteArray(0)))
        }
        val payload = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(code.toShort())
            .putInt(tx)
            .array()
        writeFrame(out, PtpIpFrame.OPERATION_RESPONSE, payload)
    }

    private fun writeFrame(out: OutputStream, type: Int, payload: ByteArray = ByteArray(0)) {
        out.write(PtpIpFrame.encode(type, payload))
        out.flush()
    }
}
