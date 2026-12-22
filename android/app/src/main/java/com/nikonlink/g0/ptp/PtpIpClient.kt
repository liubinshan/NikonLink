package com.nikonlink.g0.ptp

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.security.SecureRandom
import javax.net.SocketFactory
import java.util.concurrent.atomic.AtomicBoolean

class PtpIpException(message: String, cause: Throwable? = null) : IOException(message, cause)

class PtpResponseException(
    val opcode: Int,
    val responseCode: Int,
    val responseText: String,
) : IOException(
    "PTP 0x%04X -> 0x%04X (%s)".format(opcode, responseCode, responseText)
)

data class SessionInfo(
    val cameraName: String,
    val connectionNumber: Int,
)

data class ThumbResult(
    val info: ObjectInfo,
    val bytes: ByteArray,
    val scannedObjects: Int,
)

data class FolderListing(
    val storageId: Long,
    val folderHandle: Long,
    val handles: List<Long>,
)

data class NikonEvent(val code: Int, val handle: Long)

/**
 * G0-only, read-only PTP/IP client.
 *
 * It deliberately does not implement reconnect, queues, background work,
 * camera deletion, firmware or live view.  The UI owns a single worker thread;
 * public operations are serialized here.
 */
class PtpIpClient(
    private val socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val socketLabel: String = "系统默认路由",
    private val log: (String) -> Unit = {},
    private val connectTimeoutMs: Int = 5_000,
    private val commandTimeoutMs: Int = 15_000,
) : Closeable {

    private val lock = Any()
    private val eventWriteLock = Any()
    private val initiatorGuid = ByteArray(16).also { SecureRandom().nextBytes(it) }

    private var commandSocket: Socket? = null
    private var eventSocket: Socket? = null
    private var commandOut: OutputStream? = null
    private var commandIn: DataInputStream? = null
    private var eventOut: OutputStream? = null
    private var eventIn: DataInputStream? = null
    private var eventThread: Thread? = null
    private var keepAliveThread: Thread? = null

    @Volatile
    private var closed = true

    @Volatile
    var sessionOpen: Boolean = false
        private set

    /** Last open(): time from TCP start to OpenSession OK (excludes GetDeviceInfo). */
    @Volatile
    var lastOpenSessionMs: Long = -1
        private set

    @Volatile
    var cameraName: String = ""
        private set

    @Volatile
    var deviceInfo: DeviceInfo? = null
        private set

    /** Called once when an established session dies unexpectedly (not on close()). */
    var onConnectionLost: ((String) -> Unit)? = null
    private val lossNotified = AtomicBoolean(false)

    @Volatile
    var liveViewActive: Boolean = false
        private set

    /** Latest ObjectAdded event handle (0x4002), used as a capture hint. */
    @Volatile
    var lastObjectAddedHandle: Long = 0L
        private set

    /** Async 0x4002 ObjectAdded handles seen since the last clear (for capture waiting). */
    private val objectAddedHistory = java.util.concurrent.CopyOnWriteArrayList<Long>()

    fun snapshotObjectAddedHandles(): List<Long> = objectAddedHistory.toList()

    fun clearObjectAddedHistory() {
        objectAddedHistory.clear()
        lastObjectAddedHandle = 0L
    }

    private var connectionNumber: Int = 0
    private var nextTransactionId: Int = 1

    private companion object {
        const val ROOT_HANDLE = 0xFFFFFFFFL
        const val KEEPALIVE_INTERVAL_MS = 30_000L
        const val DEFAULT_CHUNK_BYTES = 1_048_576
        const val MAX_G1_OBJECT_BYTES = 64L * 1024 * 1024
    }

    /**
     * Open command + event TCP sockets, handshake, OpenSession, then attempt
     * GetDeviceInfo.  A GetDeviceInfo parse failure is logged but does not
     * prevent the read-only session from being used.
     */
    fun open(host: String, port: Int = 15740) {
        synchronized(lock) {
            if (sessionOpen) closeInternal(logIt = false)
            closed = false
            sessionOpen = false
            lastOpenSessionMs = -1
            deviceInfo = null
            cameraName = ""
            lossNotified.set(false)
            val started = System.nanoTime()
            try {
                log("打开 command TCP：$host:$port（$socketLabel）")
                val cmd = newConnectedSocket(host, port)
                commandSocket = cmd
                commandOut = cmd.getOutputStream()
                commandIn = DataInputStream(cmd.getInputStream())

                sendInitCommandRequest(cmd)
                val ack = readFrame(commandIn!!, "InitCommandAck")
                if (ack.type != PtpIpFrame.INIT_COMMAND_ACK) {
                    throw PtpIpException("期望 InitCommandAck(type 2)，实际 type=${ack.type}，payload=${Le.hex(ack.payload)}")
                }
                if (ack.payload.size < 4) {
                    throw PtpIpException("InitCommandAck 太短：${ack.payload.size} bytes")
                }
                connectionNumber = ack.payload.u32(0).toInt()
                cameraName = decodeCameraName(ack.payload)
                log("InitCommandAck：connectionNumber=$connectionNumber，cameraName=\"$cameraName\"，payload=${Le.hex(ack.payload)}")

                log("打开 event TCP …")
                val ev = newConnectedSocket(host, port)
                eventSocket = ev
                eventOut = ev.getOutputStream()
                eventIn = DataInputStream(ev.getInputStream())
                val eventReq = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(connectionNumber).array()
                writeCommandFrame(PtpIpFrame.INIT_EVENT_REQUEST, eventReq, eventOut!!)
                val eventAck = readFrame(eventIn!!, "InitEventAck")
                if (eventAck.type != PtpIpFrame.INIT_EVENT_ACK) {
                    throw PtpIpException("期望 InitEventAck(type 4)，实际 type=${eventAck.type}，payload=${Le.hex(eventAck.payload)}")
                }
                ev.soTimeout = 0
                startEventReader()
                log("InitEventAck OK；event reader 已启动")

                nextTransactionId = 1
                executeOrThrow(0x1002, longArrayOf(1), dataIn = false, transactionId = 0)
                sessionOpen = true
                lossNotified.set(false)
                log("OpenSession OK（transaction=0）")

                val elapsedMs = (System.nanoTime() - started) / 1_000_000
                lastOpenSessionMs = elapsedMs
                log("握手 + OpenSession 完成，用时 ${elapsedMs} ms")

                // DeviceInfo is useful but non-fatal for G0 listing.
                try {
                    val info = readDeviceInfo()
                    log("相机：${info.manufacturer} ${info.model} / 固件 ${info.deviceVersion} / 序列号 ${info.serialNumber.ifBlank { "?" }}")
                    if (info.operationsSupported.isNotEmpty()) {
                        log("DeviceInfo operations: ${info.operationsSupported.size} 项；包含 GetPartialObject=${info.operationsSupported.contains(0x101B)}")
                    }
                } catch (e: Exception) {
                    log("GetDeviceInfo 解析/读取失败（仍可继续尝试读目录）：${e.message}")
                }
                startKeepAlive()
            } catch (e: Exception) {
                safeClose()
                val message = when (e) {
                    is SocketTimeoutException -> "TCP 或命令超时：${e.message}"
                    is EOFException -> "对端关闭连接：${e.message}"
                    else -> e.message ?: e.javaClass.simpleName
                }
                throw PtpIpException("连接失败：$message", e)
            }
        }
    }

    @Synchronized
    fun readDeviceInfo(): DeviceInfo {
        requireOpen()
        val data = executeOrThrow(0x1001, longArrayOf(), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetDeviceInfo 未返回数据")
        return parseDeviceInfo(data).also { deviceInfo = it }
    }

    @Synchronized
    fun getStorageIds(): List<Long> {
        requireOpen()
        val data = executeOrThrow(0x1004, longArrayOf(), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetStorageIDs 未返回数据")
        return parseStorageIds(data)
    }

    /**
     * PTP GetObjectHandles(StorageID, ObjectFormatCode=0, ObjectHandle).
     * `0xFFFFFFFF` lists the storage root on Z 30; pass a folder handle to list
     * that folder's children.  (Verified against a real Z 30: root -> DCIM only.)
     */
    @Synchronized
    fun getObjectHandles(storageId: Long, parentHandle: Long = 0xFFFFFFFFL, quiet: Boolean = false): List<Long> {
        requireOpen()
        val params = longArrayOf(storageId, 0L, parentHandle)
        val data = executeOrThrow(0x1007, params, dataIn = true, transactionId = nextTransactionId++, logIt = !quiet)
            ?: throw PtpIpException("GetObjectHandles 未返回数据")
        return parseObjectHandles(data)
    }

    @Synchronized
    fun getObjectInfo(handle: Long, quiet: Boolean = false): ObjectInfo {
        requireOpen()
        val data = executeOrThrow(0x1008, longArrayOf(handle), dataIn = true, transactionId = nextTransactionId++, logIt = !quiet)
            ?: throw PtpIpException("GetObjectInfo 未返回数据（handle=$handle）")
        return parseObjectInfo(handle, data)
    }

    @Synchronized
    fun getThumb(handle: Long): ByteArray {
        requireOpen()
        val data = executeOrThrow(0x100A, longArrayOf(handle), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetThumb 未返回数据（handle=$handle）")
        return data
    }

    /**
     * GetPartialObject (0x101B): parameters [handle, offset, maxBytes].
     * The camera may return fewer bytes than requested; the caller advances by
     * the actual byte count and asks again until totalSize is reached.
     */
    @Synchronized
    fun getPartialObject(handle: Long, offset: Long, maxBytes: Int): ByteArray {
        requireOpen()
        if (maxBytes <= 0) return ByteArray(0)
        val data = executeOrThrow(
            0x101B,
            longArrayOf(handle, offset, maxBytes.toLong()),
            dataIn = true,
            transactionId = nextTransactionId++,
        ) ?: throw PtpIpException("GetPartialObject 未返回数据（handle=$handle, offset=$offset）")
        return data
    }

    /**
     * G1 first step: download one whole object with 1 MiB GetPartialObject
     * chunks into memory.  Bounded to 64 MiB for this G0->G1 smoke test; large
     * videos / resumable streaming will be a separate path.
     */
    fun downloadObject(
        handle: Long,
        totalSize: Long,
        chunkSize: Int = DEFAULT_CHUNK_BYTES,
        onProgress: (offset: Long, total: Long) -> Unit = { _, _ -> },
    ): ByteArray {
        requireOpen()
        require(chunkSize > 0) { "chunkSize must be positive" }
        if (totalSize < 0 || totalSize > MAX_G1_OBJECT_BYTES) {
            throw PtpIpException("G1 首版只支持 ≤ ${MAX_G1_OBJECT_BYTES / (1024 * 1024)} MiB 的对象；当前 ${totalSize} bytes")
        }
        val out = ByteArrayOutputStream(minOf(totalSize, 8L * 1024 * 1024).toInt())
        var offset = 0L
        var chunks = 0
        var lastLogAt = 0L
        while (offset < totalSize) {
            val want = minOf(chunkSize.toLong(), totalSize - offset).toInt()
            val t0 = System.nanoTime()
            val chunk = getPartialObject(handle, offset, want)
            if (chunk.isEmpty()) {
                throw PtpIpException("GetPartialObject 在 offset=$offset 返回空数据（已下载 $offset / $totalSize）")
            }
            if (chunk.size > want) {
                throw PtpIpException("GetPartialObject 返回 ${chunk.size} bytes，超过请求的 $want bytes（offset=$offset）")
            }
            out.write(chunk)
            offset += chunk.size
            chunks++
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000
            onProgress(offset, totalSize)
            if (chunks <= 2 || offset >= totalSize || offset - lastLogAt >= 4L * 1024 * 1024) {
                log("  GetPartialObject #$chunks：offset=$offset / $totalSize（+${chunk.size} bytes，${elapsedMs} ms）")
                lastLogAt = offset
            }
            if (chunk.size < want) {
                log("  GetPartialObject 短读：请求 $want，返回 ${chunk.size}；继续从 offset=$offset 请求")
            }
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------------
    // G2 probe: live view, capture, property read/write.
    // ---------------------------------------------------------------------

    @Synchronized
    fun startLiveView() {
        requireOpen()
        if (liveViewActive) {
            log("LiveView 已处于开启状态，忽略重复 StartLiveView")
            return
        }
        executeOrThrow(0x9201, longArrayOf(), dataIn = false, transactionId = nextTransactionId++)
        liveViewActive = true
        log("StartLiveView OK（0x9201）")
    }

    @Synchronized
    fun stopLiveView() {
        if (!liveViewActive) {
            log("LiveView 未开启，忽略 EndLiveView")
            return
        }
        try {
            executeOrThrow(0x9202, longArrayOf(), dataIn = false, transactionId = nextTransactionId++)
            log("EndLiveView OK（0x9202）")
        } finally {
            liveViewActive = false
        }
    }

    /** GetLiveViewImage (0x9203), data-in. Returns the JPEG bytes, stripping any vendor header. */
    @Synchronized
    fun getLiveViewFrame(quiet: Boolean = false): ByteArray {
        requireOpen()
        val raw = try {
            executeOrThrow(0x9203, longArrayOf(), dataIn = true, transactionId = nextTransactionId++, logIt = !quiet)
        } catch (e: PtpResponseException) {
            if (e.responseCode == 0xA00B) {
                // Camera ended live view itself (e.g. Monitor off delay → Live view).
                liveViewActive = false
                log("GetLiveViewImage：0xA00B NotLiveView → 相机已退出实时取景")
            }
            throw e
        } ?: throw PtpIpException("GetLiveViewImage 未返回数据")
        val jpeg = extractJpegBytes(raw)
        if (jpeg == null) {
            throw PtpIpException(
                "GetLiveViewImage 数据里找不到 JPEG 边界（raw=${raw.size} bytes，头 ${Le.hex(raw, 16)}）",
            )
        }
        return jpeg
    }

    /** Nikon GetEvent (0x90C7): data is [u16 count] then count × [u16 code][u32 handle]. */
    @Synchronized
    fun getNikonEvents(quiet: Boolean = false): List<NikonEvent> {
        requireOpen()
        val data = executeOrThrow(0x90C7, longArrayOf(), dataIn = true, transactionId = nextTransactionId++, logIt = !quiet)
            ?: return emptyList()
        val r = PtpReader(data)
        val count = r.u16()
        val out = ArrayList<NikonEvent>(count)
        repeat(count) {
            val code = r.u16()
            val handle = r.u32()
            out += NikonEvent(code, handle)
        }
        return out
    }

    /** GetObject (0x1009): full object data, used for captured SDRAM JPEGs. */
    @Synchronized
    fun getObject(handle: Long): ByteArray {
        requireOpen()
        return executeOrThrow(0x1009, longArrayOf(handle), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetObject 未返回数据（handle=$handle）")
    }

    /**
     * Nikon CAPTURE_TO_SDRAM (0x9207) with [0xFFFFFFFF, 1].
     * Caller should stop live view first; then poll the folder for a new
     * ObjectInfo because the camera can stay busy for a while after capture.
     */
    @Synchronized
    fun capture(targetSdram: Int) {
        requireOpen()
        val socket = commandSocket ?: throw PtpIpException("command socket 未建立")
        val previousTimeout = socket.soTimeout
        try {
            socket.soTimeout = 60_000
            executeOrThrow(
                0x9207,
                longArrayOf(0xFFFFFFFFL, targetSdram.toLong()),
                dataIn = false,
                transactionId = nextTransactionId++,
            )
            log("Capture OK（0x9207 [0xffffffff, $targetSdram]）")
        } finally {
            runCatching { socket.soTimeout = previousTimeout }
        }
    }

    /** 0x9207 with target=0: capture to the camera card (normal photo). */
    fun captureToCard() = capture(0)

    /** 0x9207 with target=1: capture to the camera SDRAM buffer. */
    fun captureToSdram() = capture(1)

    /**
     * Nikon DeviceReady (0x90C8).  Best-effort: some bodies return an error
     * while they are still busy; we retry until [timeoutMs] and return whether
     * the camera ever reported ready.  The caller may still try capture.
     */
    fun waitDeviceReady(timeoutMs: Long = 4_000L): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var last: String? = null
        while (System.nanoTime() < deadline) {
            try {
                executeOrThrow(0x90C8, longArrayOf(), dataIn = false, transactionId = nextTransactionId++)
                log("DeviceReady OK（0x90C8）")
                return true
            } catch (e: PtpResponseException) {
                last = e.message
                if (e.responseCode == 0x2005 || e.responseCode == 0x200A) {
                    log("DeviceReady 不受支持（${e.responseCode}），跳过等待")
                    return false
                }
            } catch (e: Throwable) {
                last = e.message ?: e.javaClass.simpleName
            }
            try {
                Thread.sleep(200)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        log("DeviceReady 未就绪（超时）：$last")
        return false
    }

    /**
     * Find the first folder that directly contains at least [minHandles] entries
     * (root/DCIM have 1 on Z 30; 100NZ_30 has 304). Used to diff handles before
     * and after a capture.
     */
    @Synchronized
    fun findLargestFolderHandles(minHandles: Int = 2): FolderListing? {
        requireOpen()
        for (storage in getStorageIds()) {
            val queue = ArrayDeque<Long>()
            val seen = HashSet<Long>()
            queue.add(ROOT_HANDLE)
            while (queue.isNotEmpty()) {
                val parent = queue.removeFirst()
                val handles = try {
                    getObjectHandles(storage, parent)
                } catch (e: Exception) {
                    log("G2 folder 枚举失败（parent=0x%08X）：${e.message}".format(parent))
                    continue
                }
                if (parent != ROOT_HANDLE && handles.size >= minHandles) {
                    log("G2 folder：storage=0x%08X folder=0x%08X handles=${handles.size}".format(storage, parent))
                    return FolderListing(storage, parent, handles)
                }
                for (handle in handles) {
                    if (!seen.add(handle)) continue
                    val info = try {
                        getObjectInfo(handle)
                    } catch (e: Exception) {
                        continue
                    }
                    if (info.isDirectory()) queue.addLast(handle)
                }
            }
        }
        return null
    }

    // ---- Device property read / write (G2 basic exposure) ----

    @Synchronized
    fun getDevicePropDesc(propCode: Int): DevicePropDesc {
        requireOpen()
        val data = executeOrThrow(0x1014, longArrayOf(propCode.toLong()), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetDevicePropDesc 未返回数据（prop=0x%04X）".format(propCode))
        return parseDevicePropDesc(data)
    }

    @Synchronized
    fun getDevicePropValueRaw(propCode: Int): ByteArray {
        requireOpen()
        return executeOrThrow(0x1015, longArrayOf(propCode.toLong()), dataIn = true, transactionId = nextTransactionId++)
            ?: throw PtpIpException("GetDevicePropValue 未返回数据（prop=0x%04X）".format(propCode))
    }

    /**
     * SetDevicePropValue (0x1016), data-out: request with DataPhaseInfo=2,
     * StartData(total length), EndData(value), then OperationResponse.
     */
    @Synchronized
    fun setDevicePropValue(propCode: Int, value: ByteArray) {
        requireOpen()
        val tx = nextTransactionId++
        // 4 (DataPhaseInfo) + 2 (opcode) + 4 (transaction) + 4 (propCode) = 14
        val req = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(2)
            .putShort(0x1016.toShort())
            .putInt(tx)
            .putInt(propCode)
            .array()
        log("→ 0x1016 SetDevicePropValue prop=0x%04X value=%s".format(propCode, Le.hex(value)))
        val t0 = System.nanoTime()
        try {
            writeCommandFrame(PtpIpFrame.OPERATION_REQUEST, req)
            val start = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(tx).putLong(value.size.toLong()).array()
            writeCommandFrame(PtpIpFrame.START_DATA, start)
            val end = ByteBuffer.allocate(4 + value.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(tx).put(value).array()
            writeCommandFrame(PtpIpFrame.END_DATA, end)

            val input = commandIn ?: throw PtpIpException("command socket 未建立")
            while (true) {
                val frame = readFrame(input, "0x1016 响应")
                if (frame.type == PtpIpFrame.OPERATION_RESPONSE) {
                    val response = parseResponse(frame.payload)
                    if (response.transactionId != tx.toLong()) {
                        log("警告：0x1016 响应 transaction=${response.transactionId}，期望 $tx")
                    }
                    if (response.code != 0x2001) {
                        throw PtpResponseException(0x1016, response.code, responseText(response.code))
                    }
                    log("← 0x1016 OK（${(System.nanoTime() - t0) / 1_000_000} ms）")
                    return
                }
                log("0x1016 忽略意外帧 type=${frame.type} len=${frame.payload.size}")
            }
        } catch (e: SocketTimeoutException) {
            throw PtpIpException("0x1016 超时", e)
        }
    }

    private fun extractJpegBytes(source: ByteArray): ByteArray? {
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

    /**
     * G0 convenience path: walk storage roots, recurse into association folders
     * (0x3001), inspect up to [maxScan] non-folder objects, and return the first
     * usable JPEG thumbnail.
     *
     * The real Z 30 returned only `DCIM` for GetObjectHandles(storage,0,0xFFFFFFFF),
     * so listing one level is not enough.  Recursion shape follows the same
     * storage/root/folder semantics used by Z-Sync's public implementation.
     */
    @Synchronized
    fun findFirstThumbnail(maxScan: Int = 60): ThumbResult {
        requireOpen()
        val storages = getStorageIds()
        log("GetStorageIDs：$storages")
        if (storages.isEmpty()) throw PtpIpException("相机没有返回 storage ID")

        val seen = HashSet<Long>()
        var scanned = 0
        var folderCount = 0
        for (storageId in storages) {
            val pending = ArrayDeque<Long>()
            pending.add(ROOT_HANDLE)
            while (pending.isNotEmpty() && scanned < maxScan) {
                val parent = pending.removeFirst()
                val handles: List<Long>
                try {
                    handles = getObjectHandles(storageId, parent)
                } catch (e: Exception) {
                    log("GetObjectHandles(parent=${handleLabel(parent)}) 失败：${e.message}")
                    continue
                }
                log("GetObjectHandles(parent=${handleLabel(parent)})：${handles.size} 项")
                for (handle in handles) {
                    if (!seen.add(handle)) continue
                    val info: ObjectInfo
                    try {
                        info = getObjectInfo(handle)
                    } catch (e: Exception) {
                        log("  handle=$handle GetObjectInfo 失败：${e.message}")
                        continue
                    }
                    if (info.isDirectory()) {
                        folderCount++
                        log("  DIR  $handle ${info.filename} → 继续展开")
                        pending.addLast(handle)
                        continue
                    }
                    scanned++
                    log("  [$scanned/$maxScan] handle=$handle ${info.filename} ${info.kind()} img=${info.imageWidth}x${info.imageHeight} size=${info.compressedSize} thumb=${info.thumbCompressedSize}")
                    if (scanned > maxScan) break
                    if (info.thumbCompressedSize <= 0L) continue
                    try {
                        val thumb = getThumb(handle)
                        val looksJpeg = thumb.size >= 3 && thumb[0] == 0xFF.toByte() && thumb[1] == 0xD8.toByte()
                        if (looksJpeg) {
                            log("GetThumb OK：$handle，${thumb.size} bytes，JPEG magic 存在")
                            return ThumbResult(info, thumb, scanned)
                        } else {
                            log("GetThumb 返回 ${thumb.size} bytes，但不是 JPEG（${Le.hex(thumb, 12)}），尝试下一项")
                        }
                    } catch (e: Exception) {
                        log("  handle=$handle GetThumb 失败：${e.message}")
                    }
                }
            }
        }
        throw PtpIpException("扫描了 $scanned 项、$folderCount 个文件夹，没有拿到 JPEG 缩略图；请看上方日志（可能是没有缩略图或协议返回格式不同）")
    }

    private fun handleLabel(handle: Long): String =
        if (handle == ROOT_HANDLE) "ROOT(0xFFFFFFFF)" else "0x%08X".format(handle)

    // ---------------------------------------------------------------------
    // Handshake / operations
    // ---------------------------------------------------------------------

    private fun newConnectedSocket(host: String, port: Int): Socket {
        val socket: Socket
        try {
            socket = socketFactory.createSocket()
        } catch (e: IOException) {
            throw PtpIpException("socketFactory.createSocket() 失败：${e.message}", e)
        }
        socket.tcpNoDelay = true
        socket.keepAlive = true
        // Larger receive window for the 1 MiB data-in frames (best effort).
        runCatching { socket.receiveBufferSize = 1 shl 20 }
        socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
        socket.soTimeout = commandTimeoutMs
        return socket
    }

    private fun sendInitCommandRequest(socket: Socket) {
        val name = "NikonLink G0".toByteArray(Charsets.UTF_16LE)
        val payload = ByteBuffer.allocate(16 + name.size + 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put(initiatorGuid)
            .put(name)
            .putShort(0)
            .putInt(0x00010000)
            .array()
        socket.getOutputStream().apply {
            write(PtpIpFrame.encode(PtpIpFrame.INIT_COMMAND_REQUEST, payload))
            flush()
        }
    }

    /**
     * 30 s GetDeviceInfo heartbeat.  Z 30 can close the PTP connection / Wi-Fi
     * after a few minutes without PTP traffic; G0's 10-minute idle check needs
     * the session to stay active.  All commands are serialized by the monitor.
     */
    private fun startKeepAlive() {
        if (closed || !sessionOpen) return
        val thread = Thread({
            while (!closed && sessionOpen) {
                try {
                    Thread.sleep(KEEPALIVE_INTERVAL_MS)
                } catch (e: InterruptedException) {
                    break
                }
                if (closed || !sessionOpen) break
                try {
                    val data = synchronized(this) {
                        if (closed || !sessionOpen) return@synchronized null
                        executeOrThrow(
                            0x1001,
                            longArrayOf(),
                            dataIn = true,
                            transactionId = nextTransactionId++,
                        )
                    }
                    if (data != null) {
                        parseDeviceInfo(data).also { deviceInfo = it }
                        log("keepalive OK（30 s GetDeviceInfo）")
                    }
                } catch (t: Throwable) {
                    log("keepalive 失败：${t.message ?: t.javaClass.simpleName}")
                    notifyConnectionLost("keepalive 失败：${t.message ?: t.javaClass.simpleName}")
                }
            }
        }, "ptpip-keepalive")
        thread.isDaemon = true
        keepAliveThread = thread
        thread.start()
    }

    private fun startEventReader() {
        val input = eventIn ?: throw PtpIpException("event socket 未建立")
        val thread = Thread({
            try {
                while (!closed) {
                    val frame = PtpIpFrame.read(input)
                    when (frame.type) {
                        PtpIpFrame.PROBE_REQUEST -> {
                            synchronized(eventWriteLock) {
                                eventOut?.apply {
                                    write(PtpIpFrame.encode(PtpIpFrame.PROBE_RESPONSE))
                                    flush()
                                }
                            }
                            log("event: ProbeRequest → ProbeResponse")
                        }
                        PtpIpFrame.EVENT -> {
                            val code = if (frame.payload.size >= 2) frame.payload.u16(0) else -1
                            val tx = if (frame.payload.size >= 6) frame.payload.u32(2) else -1
                            if (code == 0x4002 && frame.payload.size >= 10) {
                                val handle = frame.payload.u32(6)
                                lastObjectAddedHandle = handle
                                objectAddedHistory.add(handle)
                                log("event: 0x4002 ObjectAdded handle=$handle")
                            } else {
                                log("event: 0x%04X tx=%d len=%d".format(code, tx, frame.payload.size))
                            }
                        }
                        PtpIpFrame.INIT_FAIL -> log("event: InitFail len=${frame.payload.size} ${Le.hex(frame.payload)}")
                        else -> log("event: type=${frame.type} len=${frame.payload.size}")
                    }
                }
            } catch (e: Exception) {
                if (!closed) {
                    log("event reader 结束：${e.message ?: e.javaClass.simpleName}")
                    notifyConnectionLost("event reader 结束：${e.message ?: e.javaClass.simpleName}")
                }
            }
        }, "ptpip-event-reader")
        thread.isDaemon = true
        eventThread = thread
        thread.start()
    }

    private fun executeOrThrow(
        opcode: Int,
        params: LongArray,
        dataIn: Boolean,
        transactionId: Int,
        logIt: Boolean = true,
    ): ByteArray? {
        val payload = ByteBuffer.allocate(4 + 2 + 4 + params.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        payload.putInt(1) // DataPhaseInfo = data-in / no data
        Le.putU16(payload, opcode)
        Le.putU32(payload, transactionId.toLong() and 0xFFFFFFFFL)
        params.forEach { Le.putU32(payload, it and 0xFFFFFFFFL) }

        val started = System.nanoTime()
        if (logIt) log("→ 0x%04X %s".format(opcode, opcodeName(opcode)))
        try {
            writeCommandFrame(PtpIpFrame.OPERATION_REQUEST, payload.array())
            val data = readOperationResult(opcode, dataIn, transactionId, logIt)
            val elapsed = (System.nanoTime() - started) / 1_000_000
            if (logIt) log("← 0x%04X OK（%d ms，data=%s）".format(opcode, elapsed, data?.size?.toString() ?: "无"))
            return data
        } catch (e: SocketTimeoutException) {
            throw PtpIpException("命令 0x%04X 超时（%d ms）".format(opcode, commandTimeoutMs), e)
        } catch (e: EOFException) {
            notifyConnectionLost("命令 0x%04X 读取时连接已关闭".format(opcode))
            throw PtpIpException("命令 0x%04X 读取时连接已关闭".format(opcode), e)
        } catch (e: java.io.IOException) {
            notifyConnectionLost("命令 0x%04X I/O 异常：${e.message ?: e.javaClass.simpleName}".format(opcode))
            throw PtpIpException("命令 0x%04X I/O 异常：${e.message ?: e.javaClass.simpleName}".format(opcode), e)
        }
    }

    private fun readOperationResult(opcode: Int, dataIn: Boolean, transactionId: Int, logIt: Boolean = true): ByteArray? {
        val input = commandIn ?: throw PtpIpException("command socket 未建立")
        val out = ByteArrayOutputStream()
        var sawData = false
        var totalLength: Long? = null
        while (true) {
            val frame = readFrame(input, "operation 0x%04X 响应".format(opcode))
            when (frame.type) {
                PtpIpFrame.OPERATION_RESPONSE -> {
                    val response = parseResponse(frame.payload)
                    if (response.transactionId != transactionId.toLong()) {
                        log("警告：响应 transaction=${response.transactionId}，期望 $transactionId")
                    }
                    if (response.code != 0x2001) {
                        throw PtpResponseException(opcode, response.code, responseText(response.code))
                    }
                    if (!dataIn || !sawData) return null
                    val expected = totalLength
                    if (expected != null && expected != Long.MAX_VALUE && expected != -1L && expected != out.size().toLong()) {
                        log("警告：数据长度 $expected 与实际 ${out.size()} 不一致")
                    }
                    return out.toByteArray()
                }
                PtpIpFrame.START_DATA -> {
                    if (frame.payload.size < 12) throw PtpIpException("StartData 太短：${frame.payload.size}")
                    totalLength = frame.payload.u64(4)
                    val shown = totalLength?.let { if (it == -1L) "未知" else it.toString() } ?: "未知"
                    if (logIt) log("  StartData：总长度 $shown")
                }
                PtpIpFrame.DATA -> {
                    if (frame.payload.size < 4) throw PtpIpException("Data 太短：${frame.payload.size}")
                    out.write(frame.payload, 4, frame.payload.size - 4)
                    sawData = true
                }
                PtpIpFrame.END_DATA -> {
                    if (frame.payload.size < 4) throw PtpIpException("EndData 太短：${frame.payload.size}")
                    out.write(frame.payload, 4, frame.payload.size - 4)
                    sawData = true
                    if (logIt) log("  EndData：累计 ${out.size()} bytes")
                }
                PtpIpFrame.CANCEL -> throw PtpIpException("相机发送了 Cancel（0x%04X）".format(opcode))
                else -> if (logIt) log("  忽略意外帧 type=${frame.type} len=${frame.payload.size}")
            }
        }
    }

    private data class Response(val code: Int, val transactionId: Long)

    private fun parseResponse(payload: ByteArray): Response {
        if (payload.size < 6) throw PtpIpException("OperationResponse payload 太短：${payload.size}")
        return Response(payload.u16(0), payload.u32(2))
    }

    private fun responseText(code: Int): String = when (code) {
        0x2001 -> "OK"
        0x2002 -> "GeneralError"
        0x2003 -> "SessionNotOpen"
        0x2004 -> "InvalidTransactionID"
        0x2005 -> "OperationNotSupported"
        0x2006 -> "ParameterNotSupported"
        0x2007 -> "IncompleteTransfer"
        0x2009 -> "InvalidObjectHandle / 相机可能仍在写入"
        0x2019 -> "DeviceBusy"
        0x201D -> "InvalidParameter"
        0xA000 -> "AccessDenied"
        0xA004 -> "Nikon InvalidStatus（相机状态不允许；确认 P/A/S/M 与退出回放）"
        0xA00B -> "Nikon NotLiveView（相机已退出实时取景；检查显示器关闭延迟 → Live view 是否设无限制）"
        else -> "Unknown"
    }

    private fun opcodeName(opcode: Int): String = when (opcode) {
        0x1001 -> "GetDeviceInfo"
        0x1002 -> "OpenSession"
        0x1004 -> "GetStorageIDs"
        0x1007 -> "GetObjectHandles"
        0x1008 -> "GetObjectInfo"
        0x1009 -> "GetObject"
        0x100A -> "GetThumb"
        0x1014 -> "GetDevicePropDesc"
        0x1015 -> "GetDevicePropValue"
        0x1016 -> "SetDevicePropValue"
        0x101B -> "GetPartialObject"
        0x90C7 -> "GetEvent"
        0x90C8 -> "DeviceReady"
        0x9201 -> "StartLiveView"
        0x9202 -> "EndLiveView"
        0x9203 -> "GetLiveViewImage"
        0x9207 -> "Capture"
        else -> "Operation"
    }

    private fun writeCommandFrame(type: Int, payload: ByteArray, out: OutputStream = commandOut ?: throw PtpIpException("command socket 未建立")) {
        out.write(PtpIpFrame.encode(type, payload))
        out.flush()
    }

    private fun readFrame(input: DataInputStream, what: String): PtpIpFrame {
        return try {
            PtpIpFrame.read(input)
        } catch (e: SocketTimeoutException) {
            throw PtpIpException("等待 $what 超时", e)
        } catch (e: EOFException) {
            throw PtpIpException("等待 $what 时连接关闭：${e.message}", e)
        }
    }

    private fun decodeCameraName(payload: ByteArray): String {
        // InitCommandAck: connectionNumber@0, responder GUID@4..19, name@20 (UTF-16LE, NUL terminated).
        val candidates = listOf(20, 4).filter { it < payload.size }
        for (offset in candidates) {
            val text = decodeUtf16z(payload, offset)
            if (text.isNotBlank() && text.all { it.code in 0x20..0x7E || it.code > 0x7F }) return text
        }
        return ""
    }

    private fun decodeUtf16z(bytes: ByteArray, offset: Int): String {
        var end = offset
        while (end + 1 < bytes.size) {
            if (bytes[end].toInt() == 0 && bytes[end + 1].toInt() == 0) break
            end += 2
        }
        if (end <= offset) return ""
        return String(bytes, offset, end - offset, Charsets.UTF_16LE)
    }

    private fun requireOpen() {
        if (!sessionOpen) throw PtpIpException("会话尚未建立")
    }

    @Synchronized
    override fun close() {
        closeInternal(logIt = true)
    }

    private fun notifyConnectionLost(reason: String) {
        if (closed) return
        if (!lossNotified.compareAndSet(false, true)) return
        try {
            onConnectionLost?.invoke(reason)
        } catch (t: Throwable) {
            log("onConnectionLost 回调异常：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun closeInternal(logIt: Boolean) {
        val wasOpen = sessionOpen || commandSocket != null || eventSocket != null
        closed = true
        sessionOpen = false
        runCatching { commandSocket?.close() }
        runCatching { eventSocket?.close() }
        commandSocket = null
        eventSocket = null
        commandOut = null
        commandIn = null
        eventOut = null
        eventIn = null
        eventThread?.interrupt()
        eventThread = null
        keepAliveThread?.interrupt()
        keepAliveThread = null
        liveViewActive = false
        lastObjectAddedHandle = 0L
        objectAddedHistory.clear()
        if (logIt && wasOpen) log("连接已关闭")
    }

    private fun safeClose() {
        closed = true
        sessionOpen = false
        runCatching { commandSocket?.close() }
        runCatching { eventSocket?.close() }
        commandSocket = null
        eventSocket = null
        commandOut = null
        commandIn = null
        eventOut = null
        eventIn = null
        keepAliveThread?.interrupt()
        keepAliveThread = null
        liveViewActive = false
        lastObjectAddedHandle = 0L
        objectAddedHistory.clear()
    }
}
