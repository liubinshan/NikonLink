package com.nikonlink.g0

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.ActivityManager
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.text.method.ScrollingMovementMethod
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.nikonlink.g0.ptp.FolderListing
import com.nikonlink.g0.ptp.Le
import com.nikonlink.g0.ptp.NikonEvent
import com.nikonlink.g0.ptp.ObjectInfo
import com.nikonlink.g0.ptp.PtpIpClient
import com.nikonlink.g0.ptp.PtpIpException
import com.nikonlink.g0.ptp.PtpResponseException
import com.nikonlink.g0.ptp.extractJpegPayload
import com.nikonlink.g0.ptp.decodePtpInt
import com.nikonlink.g0.ptp.encodePtpInt
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.SocketFactory
import kotlin.math.ceil

/**
 * G0 debug screen.  It is intentionally one plain Activity with no AndroidX
 * dependencies: the point is to prove the camera link, not to build the final
 * Compose UI yet.
 */
class MainActivity : Activity() {

    private lateinit var hostInput: EditText
    private lateinit var portInput: EditText
    private lateinit var ssidInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var btnManual: Button
    private lateinit var btnJoin: Button
    private lateinit var btnBrowse: Button
    private lateinit var btnRepeat: Button
    private lateinit var btnDownload: Button
    private lateinit var btnG1Interrupt: Button
    private lateinit var btnG1Reset: Button
    private lateinit var btnLedgerReset: Button
    private lateinit var btnG1dBrowse: Button
    private lateinit var btnG1dCollect: Button
    private lateinit var btnG1dQuick: Button
    private lateinit var btnG1dBrowseAll: Button
    private lateinit var btnG1dNef: Button
    private lateinit var btnG1dVideo: Button
    private lateinit var btnG1dGate: Button
    private lateinit var btnG1dReset: Button
    private lateinit var btnG1dSpeedTest: Button
    private lateinit var btnG2Live: Button
    private lateinit var btnG2Stop: Button
    private lateinit var btnG2Capture: Button
    private lateinit var g2SdramCheck: CheckBox
    private lateinit var btnG2Tail: Button
    private lateinit var btnG2EvRead: Button
    private lateinit var btnG2EvPlus: Button
    private lateinit var btnG2EvMinus: Button
    private lateinit var btnG2Stability: Button
    private lateinit var btnG2Batch: Button
    private lateinit var btnG2ExposureRead: Button
    private lateinit var btnG2IsoNext: Button
    private lateinit var btnG2ShutterNext: Button
    private lateinit var btnG2ApertureNext: Button
    private lateinit var btnDisconnect: Button
    private lateinit var twoMiBChunk: CheckBox
    private lateinit var statusText: TextView
    private lateinit var logView: TextView
    private lateinit var thumbView: ImageView

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "g0-worker").apply { isDaemon = true }
    }

    @Volatile
    private var busy: Boolean = false

    @Volatile
    private var client: PtpIpClient? = null

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var heldNetwork: Network? = null
    private var pendingJoinAfterPermission = false

    // Auto-reconnect (path A: system Wi-Fi). Path B remains manual for now.
    @Volatile private var autoReconnectWanted = false
    @Volatile private var pendingAutoReconnect = false
    @Volatile private var reconnecting = false
    @Volatile private var connectGeneration = 0
    private var reconnectThread: Thread? = null
    private var lastConnectMode = ""
    private var lastHost = "192.168.1.1"
    private var lastPort = 15740
    private var transferWifiLock: WifiManager.WifiLock? = null
    private var transferWifiLockHeld = false

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    // Formal home UI (first usable slice) layered over the debug page.
    private lateinit var debugRoot: ScrollView
    private lateinit var homeRoot: ScrollView
    private var homeVisible = true
    private var homeStatusText: TextView? = null
    private var homeDeviceText: TextView? = null
    private var homeConnBadge: TextView? = null
    private var homeSteps: TextView? = null
    private var homeConnectBtn: Button? = null
    private var homeDisconnectBtn: Button? = null
    private var homeNewTitle: TextView? = null
    private var homeNewSub: TextView? = null
    private var homeCollectBtn: Button? = null
    private var homeRefreshBtn: Button? = null
    private var homeLedgerText: TextView? = null
    private var homeDebugBtn: Button? = null

    @Volatile private var homeScanning = false
    private var homeScanClient: PtpIpClient? = null
    private var homeScanLedgerCount = -1
    @Volatile private var homeJpegNew = -1
    @Volatile private var homeJpegNewBytes = 0L
    @Volatile private var homeNefNew = 0
    @Volatile private var homeVideoNew = 0
    @Volatile private var homeVideoNewBytes = 0L
    private var homeBrowseBtn: Button? = null
    private var homeRemoteBtn: Button? = null
    private var homeInboxBtn: Button? = null
    private var homeSettingsBtn: Button? = null

    // Settings page (v0.7 first slice): connection help, storage and about.
    private lateinit var settingsRoot: LinearLayout
    private var settingsVisible = false
    private var settingsStatusText: TextView? = null
    private var settingsStorageText: TextView? = null
    private var settingsCountsText: TextView? = null
    private var settingsStorageDetail: TextView? = null

    // Inbox / recent receives page (v0.6 first slice): history list + open/share.
    private lateinit var inboxRoot: LinearLayout
    private var inboxVisible = false
    private var inboxFilter = "all"
    private var inboxShowCount = 40
    private lateinit var inboxList: LinearLayout
    private var inboxListScroll: ScrollView? = null
    private lateinit var inboxSummary: TextView
    private lateinit var inboxMoreBtn: Button
    private lateinit var inboxEmpty: TextView
    private val inboxChips = HashMap<String, TextView>()
    private val inboxAll = ArrayList<G1HistoryEntry>()
    private var inboxFiltered: List<G1HistoryEntry> = emptyList()
    private val inboxThumbs = ConcurrentHashMap<String, Bitmap>()
    private val inboxImageViews = HashMap<String, ImageView>()
    @Volatile private var inboxThumbGeneration = 0

    // Remote capture page (v0.5 first slice): live view + shutter + exposure readout.
    private lateinit var remoteRoot: LinearLayout
    @Volatile private var remoteVisible = false
    @Volatile private var remoteLiveWanted = false
    @Volatile private var remotePendingCapture = false
    @Volatile private var remoteAutoResumeLive = false
    private var remoteImage: ImageView? = null
    private var remotePreviewHint: TextView? = null
    private var remoteStatusText: TextView? = null
    private var remoteExposureText: TextView? = null
    private var remoteLiveInfo: TextView? = null
    private var remoteShutterBtn: Button? = null
    private var remoteRetryBtn: Button? = null

    // Selection page (v0.4 first slice): cache the last full scan, filter/select/send.
    private lateinit var browseRoot: LinearLayout
    private var browseVisible = false
    @Volatile private var homeScanItems: List<ObjectInfo> = emptyList()
    @Volatile private var homeNewHandles: Set<Long> = emptySet()
    private var browseFilter = "new"
    private var browseShowCount = 60
    private val browseSelected = LinkedHashSet<Long>()
    private var browseFiltered: List<ObjectInfo> = emptyList()
    private lateinit var browseGrid: LinearLayout
    private var browseGridScroll: ScrollView? = null
    private lateinit var browseSummary: TextView
    private lateinit var browseSelText: TextView
    private lateinit var browseRecvBtn: Button
    private lateinit var browseMoreBtn: Button
    private lateinit var browseStatusText: TextView
    private val browseChips = HashMap<String, TextView>()
    private val browseCellRoots = HashMap<Long, LinearLayout>()
    private val browseCellBadges = HashMap<Long, TextView>()
    private val browseImageViews = HashMap<Long, ImageView>()
    private val browseThumbs = ConcurrentHashMap<Long, Bitmap>()
    @Volatile private var browseThumbGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = FrameLayout(this)
        debugRoot = buildUi() as ScrollView
        homeRoot = buildHomeUi()
        browseRoot = buildBrowseUi()
        remoteRoot = buildRemoteUi()
        inboxRoot = buildInboxUi()
        settingsRoot = buildSettingsUi()
        container.addView(homeRoot)
        container.addView(browseRoot)
        container.addView(remoteRoot)
        container.addView(inboxRoot)
        container.addView(settingsRoot)
        container.addView(debugRoot)
        setContentView(container)
        switchUi(true)
        appendLog("G0 调试页就绪。先退出 SnapBridge，并确认相机已打开 Wi‑Fi。")
        appendLog("路径 A：手机系统 Wi‑Fi 连上相机热点 → 点①。路径 B：填 SSID/密码 → 点②（系统会弹确认）。")
        appendLog("连接成功后点③；该步骤只读相机：GetDeviceInfo / GetStorageIDs / GetObjectHandles / GetObjectInfo / GetThumb。")
        appendLog("想补 G0 重复性：先①或②连上，再点④做 10 轮会话内复测（复用当前 TCP/Wi‑Fi，不断开；Z 30 在 PTP 断开后会关热点）。")
        appendLog("G1：先连接并点③，然后点⑤下载第一张 JPEG（1 MiB 默认，.part 续传 → 校验 → 写入 Pictures/NikonLink）。")
        appendLog("G1b：⑥只下 2 块后停（测试续传）；之后⑤从 .part 实际长度继续。⑦清空 .part/状态。可勾选 2 MiB 块做吞吐试验。")
        appendLog("G1c：⑤成功导入后记入去重账本；再次下载同一对象会跳过下载/相册。⑧清空账本（测试用）。")
        appendLog("G2 探针：相机先切到 P/A/S/M 照片模式（建议 P 或 A）。取景 10 帧 → 停止取景 → 拍照/等新文件；EV 读/±步；G2 拍照默认写卡（target=0），可勾选 SDRAM。")
        logG1ResumeHint()
        logG1dResumeHint()
        appendLog("G1d：先点“浏览”看最新 JPEG 哪些是新片；再点“收新片”顺序下载未导入 JPEG（独立队列/断点续传/去重/写相册）。")
        appendLog("自动重连：路径 A 断线后最多等相机 Wi‑Fi 120 秒；重连成功会自动继续 G1d 队列；点“断开”可取消。路径 B 暂需手动。")
        appendLog("G1 门槛扩展：G1d 队列支持 JPEG/NEF/视频（NEF→App 收件箱 files/inbox；视频→Movies/NikonLink）。先“统计全部类型”→ 可测 NEF 2 张 → 视频 1 个 → 混合门槛队列（账本+本次 ≥50 项且 ≥1 GiB；点击即确认下载视频，耗时较长）。")
        updateControls()
    }

    override fun onResume() {
        super.onResume()
        appendLog("界面 onResume：${if (client?.sessionOpen == true) "已连接" else "未连接"}，busy=$busy")
    }

    override fun onPause() {
        appendLog("界面 onPause：${if (client?.sessionOpen == true) "已连接" else "未连接"}，busy=$busy")
        super.onPause()
    }

    override fun onDestroy() {
        remoteLiveWanted = false
        remotePendingCapture = false
        remoteAutoResumeLive = false
        autoReconnectWanted = false
        pendingAutoReconnect = false
        connectGeneration++
        reconnectThread?.interrupt()
        releaseEverything(log = false)
        executor.shutdownNow()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildUi(): View {
        val rootScroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#F5F1E8")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
        }
        rootScroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(TextView(this).apply {
            text = "回片 · G0 调试页"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#11140F"))
        })
        root.addView(TextView(this).apply {
            text = "Phase 0 · 只读连接 / 目录 / 第一张缩略图"
            textSize = 12f
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, dp(2), 0, dp(4))
        })
        root.addView(button("← 返回正式首页").apply { setOnClickListener { switchUi(true) } })

        val hostRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hostInput = editText("相机网关 IP", "192.168.1.1", InputType.TYPE_CLASS_TEXT)
        portInput = editText("端口", "15740", InputType.TYPE_CLASS_NUMBER)
        hostRow.addView(labeled("HOST", hostInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        hostRow.addView(labeled("PORT", portInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(hostRow)

        ssidInput = editText("相机 Wi‑Fi SSID", "", InputType.TYPE_CLASS_TEXT)
        passwordInput = editText("相机 Wi‑Fi 密码", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        root.addView(labeled("SSID（路径 B 需要）", ssidInput))
        root.addView(labeled("密码（路径 B 需要）", passwordInput))
        twoMiBChunk = CheckBox(this).apply {
            text = "用 1 MiB 块（兼容旧路径/省内存；默认 4 MiB）"
            textSize = 12f
            setTextColor(Color.parseColor("#3B4234"))
        }
        root.addView(twoMiBChunk)

        btnManual = button("① 连接：系统 Wi‑Fi 已连好相机").apply { setOnClickListener { connectManual() } }
        btnJoin = button("② 应用内加入相机 Wi‑Fi 并连接").apply { setOnClickListener { joinAndConnect() } }
        btnBrowse = button("③ 列目录 + 第一张缩略图").apply { setOnClickListener { browseAndThumbnail() } }
        btnRepeat = button("④ G0 会话内复测 10 次（先连接；不断开）").apply { setOnClickListener { runG0Repeat() } }
        btnDownload = button("⑤ G1：下载 / 续传第一张 JPEG（.part → 校验 → 相册）").apply { setOnClickListener { runG1Download() } }
        btnG1Interrupt = button("⑥ G1 中断测试：下 2 块后停（然后用⑤续传）").apply { setOnClickListener { runG1Download(2) } }
        btnG1Reset = button("⑦ 重置 G1 临时文件（.part / 状态）").apply { setOnClickListener { resetG1Temp() } }
        btnLedgerReset = button("⑧ 清空导入去重账本（测试用）").apply { setOnClickListener { resetG1Ledger() } }
        btnDisconnect = button("断开 / 释放相机 Wi‑Fi").apply { setOnClickListener { disconnectFromUi() } }
        root.addView(btnManual)
        root.addView(btnJoin)
        root.addView(btnBrowse)
        root.addView(btnRepeat)
        root.addView(btnDownload)
        root.addView(btnG1Interrupt)
        root.addView(btnG1Reset)
        root.addView(btnLedgerReset)
        root.addView(btnDisconnect)

        root.addView(TextView(this).apply {
            text = "G1d 多文件 / 收新片（先做 JPEG；NEF/视频后续）"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#263018"))
            setPadding(0, dp(14), 0, dp(2))
        })
        btnG1dBrowse = button("G1d 浏览最新 30 张 JPEG（[新片]/[已导入] 文字列表）").apply { setOnClickListener { runG1dListRecent(30) } }
        btnG1dCollect = button("G1d 收新片：最新 30 张未导入 JPEG（可续传；约 0.2 GB）").apply { setOnClickListener { runG1dCollect(30) } }
        btnG1dQuick = button("G1d 收新片 3 张（快速测试自动重连/续传；会导入 3 张更早的未导入 JPEG）").apply { setOnClickListener { runG1dCollect(3) } }
        btnG1dBrowseAll = button("G1d 统计全部类型（JPEG / NEF / 视频 的新片数量与字节）").apply { setOnClickListener { runG1dBrowseAll() } }
        btnG1dNef = button("G1d 收 NEF 2 张（测试 RAW → App 收件箱 files/inbox）").apply { setOnClickListener { runG1dCollect(2, setOf("NEF"), "NEF") } }
        btnG1dVideo = button("G1d 收视频 1 个（显式确认；测试大文件 → Movies/NikonLink）").apply { setOnClickListener { runG1dCollect(1, setOf("VIDEO"), "视频") } }
        btnG1dGate = button("G1 门槛混合队列：账本+本次 ≥50 项且 ≥1 GiB（含 NEF 与视频；点击即确认下载视频）").apply { setOnClickListener { runG1dCollect(0, emptySet(), "混合", gateTarget = true) } }
        btnG1dReset = button("G1d 清空队列 / .part（保留账本与相册）").apply { setOnClickListener { resetG1dQueue() } }
        btnG1dSpeedTest = button("G1d 速度基准：1MiB(+fsync) / 1MiB / 2MiB / 4MiB / GetObject（临时文件，不写相册/账本，约 30–60 s）").apply { setOnClickListener { runG1dSpeedTest() } }
        root.addView(btnG1dBrowse)
        root.addView(btnG1dCollect)
        root.addView(btnG1dQuick)
        root.addView(btnG1dBrowseAll)
        root.addView(btnG1dNef)
        root.addView(btnG1dVideo)
        root.addView(btnG1dGate)
        root.addView(btnG1dReset)
        root.addView(btnG1dSpeedTest)

        root.addView(TextView(this).apply {
            text = "G2 遥控探针（相机需在 P/A/S/M 照片模式；建议先 P 或 A）"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#263018"))
            setPadding(0, dp(14), 0, dp(2))
        })
        btnG2Live = button("G2 取景 10 帧（StartLiveView 0x9201 → GetLiveViewImage 0x9203）").apply { setOnClickListener { runG2LiveFrames() } }
        btnG2Stop = button("G2 停止取景（EndLiveView 0x9202）").apply { setOnClickListener { runG2Stop() } }
        btnG2Capture = button("G2 拍照（0x9207；默认拍卡 target=0，等新对象 ≤70s）").apply { setOnClickListener { runG2Capture() } }
        g2SdramCheck = CheckBox(this).apply { text = "G2 拍照用 SDRAM（target=1；默认关 = 拍卡 target=0）" }
        btnG2Tail = button("G2 查看末尾 6 个对象（GetObjectInfo，找出新拍的文件）").apply { setOnClickListener { runG2InspectTail() } }
        btnG2EvRead = button("G2 读 EV（0x5010 描述符 + 当前值）").apply { setOnClickListener { runG2ReadEv() } }
        btnG2EvPlus = button("G2 EV +1 步（按描述符 step 写入并读回）").apply { setOnClickListener { runG2StepEv(+1) } }
        btnG2EvMinus = button("G2 EV −1 步（按描述符 step 写入并读回）").apply { setOnClickListener { runG2StepEv(-1) } }
        root.addView(btnG2Live)
        root.addView(btnG2Stop)
        root.addView(btnG2Capture)
        root.addView(g2SdramCheck)
        root.addView(btnG2Tail)
        root.addView(btnG2EvRead)
        root.addView(btnG2EvPlus)
        root.addView(btnG2EvMinus)

        root.addView(TextView(this).apply {
            text = "G2 门槛补测：10 分钟取景稳定性 + 基本曝光（ISO / 快门 / 光圈至少一项可写回读）"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#263018"))
            setPadding(0, dp(14), 0, dp(2))
        })
        btnG2Stability = button("G2 取景稳定性 10 分钟（600 s，安静统计 fps/冻结/掉线；期间不要操作）").apply { setOnClickListener { runG2Stability() } }
        btnG2Batch = button("G2 连拍 30 次（写卡 target=0；测成功率/ACK/新文件时延；新增 30 对 JPG+NEF）").apply { setOnClickListener { runG2CaptureBatch() } }
        btnG2ExposureRead = button("G2 读曝光属性：ISO 0x500F / 快门 0x500D / 光圈 0x5007").apply { setOnClickListener { runG2ReadExposure() } }
        btnG2IsoNext = button("G2 ISO 下一档（写 + 读回；P/A 档，关闭 Auto ISO）").apply { setOnClickListener { runG2StepExposure(0x500F, "ISO") } }
        btnG2ShutterNext = button("G2 快门 下一档（写 + 读回；S 档）").apply { setOnClickListener { runG2StepExposure(0x500D, "快门") } }
        btnG2ApertureNext = button("G2 光圈 下一档（写 + 读回；A 档）").apply { setOnClickListener { runG2StepExposure(0x5007, "光圈") } }
        root.addView(btnG2Stability)
        root.addView(btnG2Batch)
        root.addView(btnG2ExposureRead)
        root.addView(btnG2IsoNext)
        root.addView(btnG2ShutterNext)
        root.addView(btnG2ApertureNext)

        statusText = TextView(this).apply {
            text = "未连接"
            textSize = 12f
            setTextColor(Color.parseColor("#314A16"))
            setPadding(0, dp(6), 0, dp(6))
        }
        root.addView(statusText)

        thumbView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.parseColor("#E7E2D6"))
            contentDescription = "第一张相机缩略图"
            minimumHeight = dp(100)
            visibility = View.GONE
        }
        root.addView(thumbView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).apply {
            topMargin = dp(4)
            bottomMargin = dp(8)
        })

        logView = TextView(this).apply {
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#E8EBDD"))
            setBackgroundColor(Color.parseColor("#161A12"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            movementMethod = ScrollingMovementMethod()
            isVerticalScrollBarEnabled = true
            setTextIsSelectable(true)
            text = ""
        }
        val logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#161A12"))
            addView(logView)
        }
        root.addView(TextView(this).apply {
            text = "日志（可上下滚动/选择复制）"
            textSize = 11f
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, dp(4), 0, dp(4))
        })
        root.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)))

        return rootScroll
    }

    private fun editText(hint: String, value: String, inputType: Int): EditText =
        EditText(this).apply {
            this.hint = hint
            setText(value)
            this.inputType = inputType
            textSize = 13f
            setSingleLine(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(Color.WHITE)
        }

    private fun labeled(label: String, field: EditText): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(2))
        }
        box.addView(TextView(this).apply {
            text = label
            textSize = 10f
            setTextColor(Color.parseColor("#5D6454"))
            setPadding(dp(2), 0, 0, dp(2))
        })
        box.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return box
    }

    private fun button(label: String): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }

    private fun appendLog(message: String) {
        val stamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        Log.i(TAG, message)
        val line = "$stamp  $message\n"
        runOnUiThread {
            if (!isFinishing && !isDestroyed) logView.append(line)
        }
    }

    private fun setStatus(message: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                statusText.text = message
                homeStatusText?.text = message
                remoteStatusText?.text = message
            }
        }
    }

    private fun updateControls() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            btnManual.isEnabled = !busy && client == null && !reconnecting
            btnJoin.isEnabled = !busy && client == null && networkCallback == null && !reconnecting
            btnBrowse.isEnabled = !busy && client?.sessionOpen == true
            btnRepeat.isEnabled = !busy && client?.sessionOpen == true
            btnDownload.isEnabled = !busy && client?.sessionOpen == true
            btnG1Interrupt.isEnabled = !busy && client?.sessionOpen == true
            btnG1Reset.isEnabled = !busy && (g1StateFile.exists() || g1PartFile.exists())
            btnLedgerReset.isEnabled = !busy && g1LedgerFile.exists()
            btnG1dBrowse.isEnabled = !busy && client?.sessionOpen == true
            btnG1dCollect.isEnabled = !busy && client?.sessionOpen == true
            btnG1dQuick.isEnabled = !busy && client?.sessionOpen == true
            btnG1dBrowseAll.isEnabled = !busy && client?.sessionOpen == true
            btnG1dNef.isEnabled = !busy && client?.sessionOpen == true
            btnG1dVideo.isEnabled = !busy && client?.sessionOpen == true
            btnG1dGate.isEnabled = !busy && client?.sessionOpen == true
            btnG1dReset.isEnabled = !busy
            btnG2Live.isEnabled = !busy && client?.sessionOpen == true
            btnG2Stop.isEnabled = !busy && client?.sessionOpen == true
            btnG2Capture.isEnabled = !busy && client?.sessionOpen == true
            btnG2Tail.isEnabled = !busy && client?.sessionOpen == true
            btnG2EvRead.isEnabled = !busy && client?.sessionOpen == true
            btnG2EvPlus.isEnabled = !busy && client?.sessionOpen == true
            btnG2EvMinus.isEnabled = !busy && client?.sessionOpen == true
            btnG2Stability.isEnabled = !busy && client?.sessionOpen == true
            btnG2Batch.isEnabled = !busy && client?.sessionOpen == true
            btnG2ExposureRead.isEnabled = !busy && client?.sessionOpen == true
            btnG2IsoNext.isEnabled = !busy && client?.sessionOpen == true
            btnG2ShutterNext.isEnabled = !busy && client?.sessionOpen == true
            btnG2ApertureNext.isEnabled = !busy && client?.sessionOpen == true
            btnDisconnect.isEnabled = !busy && (client != null || networkCallback != null || reconnecting || pendingAutoReconnect)
            // Keep the screen on for the whole connected session (and during a task):
            // the 10-minute G0 idle check needs the phone not to sleep.
            if (busy || client?.sessionOpen == true || networkCallback != null || reconnecting || pendingAutoReconnect) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            refreshHomeUi()
            if (browseVisible) refreshBrowseUi()
            if (remoteVisible) refreshRemoteControls()
            if (inboxVisible) refreshInboxUi()
            if (settingsVisible) refreshSettingsUi()
            autoScanNewIfNeeded()
        }
    }

    private fun runTask(label: String, block: () -> Unit) {
        if (busy) {
            appendLog("请等待当前任务结束")
            return
        }
        busy = true
        updateControls()
        executor.execute {
            val transferLock = label == "G1d 收新片" || label == "G1 速度基准"
            if (transferLock) acquireTransferWifiLock()
            try {
                block()
            } catch (t: Throwable) {
                appendLog("$label 失败：${t.message ?: t.javaClass.simpleName}")
                setStatus("$label 失败：${t.message ?: t.javaClass.simpleName}")
            } finally {
                if (transferLock) releaseTransferWifiLock()
                busy = false
                updateControls()
                maybeStartAutoReconnect()
                if (remoteVisible && remotePendingCapture) {
                    remotePendingCapture = false
                    remoteRoot.postDelayed({
                        if (remoteVisible && !busy && client?.sessionOpen == true) {
                            remoteAutoResumeLive = true
                            g2SdramCheck.isChecked = false
                            remoteStatusText?.text = "已按快门，等待相机写卡…"
                            runG2Capture()
                        }
                    }, 200)
                } else if (remoteVisible && remoteAutoResumeLive) {
                    remoteAutoResumeLive = false
                    remoteRoot.postDelayed({
                        if (remoteVisible && !busy && client?.sessionOpen == true) startRemoteSession()
                    }, 250)
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Path A: the user already joined the camera AP in system Wi-Fi settings.
    // ---------------------------------------------------------------------

    private fun connectManual() {
        if (busy || client != null) return
        val host = hostInput.text.toString().trim().ifBlank { "192.168.1.1" }
        val port = portInput.text.toString().trim().toIntOrNull() ?: 15740
        lastHost = host
        lastPort = port
        connectGeneration++
        autoReconnectWanted = false
        pendingAutoReconnect = false
        val wifiInitial = currentWifiNetwork()
        appendLog("路径 A：将连接 $host:$port；${if (wifiInitial != null) "使用当前 Wi‑Fi 网络逐 socket 绑定" else "暂未找到 Wi‑Fi，等待最多 10 秒（请先在系统 Wi‑Fi 连上相机热点）"}")
        runTask("连接") {
            // The Wi‑Fi stack can take a few seconds after joining the camera AP.
            // Wait briefly instead of falling back to the default route (ENETUNREACH).
            var wifi = wifiInitial ?: currentWifiNetwork()
            if (wifi == null) {
                setStatus("正在等待相机 Wi‑Fi…")
                appendLog("暂未检测到 Wi‑Fi；等待最多 10 秒…")
                var waitedMs = 0
                while (wifi == null && waitedMs < 10_000) {
                    Thread.sleep(500)
                    waitedMs += 500
                    wifi = currentWifiNetwork()
                }
                if (wifi != null) appendLog("已检测到 Wi‑Fi 网络（等待 ${waitedMs} ms）")
            }
            if (wifi == null) {
                throw PtpIpException("未找到 Wi‑Fi：请先在系统 Wi‑Fi 中连接相机热点（SSID 见相机屏幕），再点“连接 Z 30”")
            }
            // Right after joining the camera AP, the first socketFactory.bind() can
            // fail with EPERM while Android is still settling the network. Retry a
            // few times with a fresh Network before surfacing the error.
            var lastError: Throwable? = null
            for (attempt in 1..3) {
                var c: PtpIpClient? = null
                try {
                    val net = currentWifiNetwork() ?: wifi
                    c = PtpIpClient(net.socketFactory, "系统当前 Wi‑Fi 网络", ::appendLog)
                    c.onConnectionLost = { reason -> onClientLost(c!!, reason) }
                    c.open(host, port)
                    client = c
                    lastConnectMode = "A"
                    autoReconnectWanted = true
                    pendingAutoReconnect = false
                    setStatus("已连接：${c.cameraName.ifBlank { "Z 30" }}（手动 Wi‑Fi）")
                    return@runTask
                } catch (t: Throwable) {
                    lastError = t
                    runCatching { c?.close() }
                    appendLog("连接尝试 $attempt/3 失败：${t.message ?: t.javaClass.simpleName}")
                    if (attempt < 3) {
                        setStatus("连接失败，1 秒后重试（$attempt/3）…")
                        Thread.sleep(1000)
                    }
                }
            }
            throw lastError ?: PtpIpException("连接失败")
        }
    }

    // ---------------------------------------------------------------------
    // Path B: request the camera AP from inside the app (WifiNetworkSpecifier).
    // ---------------------------------------------------------------------

    private fun requiredWifiPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION

    private fun joinAndConnect() {
        if (busy || client != null || networkCallback != null) return
        val ssid = ssidInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (ssid.isBlank() || password.isBlank()) {
            appendLog("请先填写相机 Wi‑Fi 的 SSID 与密码（路径 B 需要）")
            return
        }
        if (checkSelfPermission(requiredWifiPermission()) != PackageManager.PERMISSION_GRANTED) {
            pendingJoinAfterPermission = true
            requestPermissions(arrayOf(requiredWifiPermission()), REQUEST_WIFI_PERMISSION)
            return
        }
        startJoin(ssid, password)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_WIFI_PERMISSION) return
        if (pendingJoinAfterPermission && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            pendingJoinAfterPermission = false
            val ssid = ssidInput.text.toString().trim()
            val password = passwordInput.text.toString()
            if (ssid.isNotBlank() && password.isNotBlank()) startJoin(ssid, password)
            else appendLog("权限已授予，但 SSID/密码为空")
        } else {
            pendingJoinAfterPermission = false
            appendLog("未授予 ${requiredWifiPermission()}；路径 B 无法使用，可改用路径 A（系统设置里手动连相机热点）")
        }
    }

    private fun startJoin(ssid: String, password: String) {
        if (busy || client != null || networkCallback != null) return
        connectGeneration++
        autoReconnectWanted = false
        pendingAutoReconnect = false
        val cm = getSystemService(ConnectivityManager::class.java) ?: run {
            appendLog("无法获取 ConnectivityManager")
            return
        }
        val specifier = try {
            WifiNetworkSpecifier.Builder()
                .setSsid(ssid)
                .setWpa2Passphrase(password)
                .build()
        } catch (e: IllegalArgumentException) {
            appendLog("SSID/密码格式不被 WifiNetworkSpecifier 接受：${e.message}")
            return
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val host = hostInput.text.toString().trim().ifBlank { "192.168.1.1" }
        val port = portInput.text.toString().trim().toIntOrNull() ?: 15740
        busy = true
        updateControls()
        appendLog("路径 B：请求加入 SSID \"$ssid\"（系统可能弹确认框；请点“连接”/允许）")
        setStatus("正在请求加入相机 Wi‑Fi…")

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val self = this
                heldNetwork = network
                appendLog("应用内 Wi‑Fi 已可用（NetworkCallback.onAvailable）")
                setStatus("Wi‑Fi 已加入，正在握手…")
                executor.execute {
                    try {
                        val c = PtpIpClient(network.socketFactory, "应用内 Wi‑Fi 网络", ::appendLog)
                        c.onConnectionLost = { reason -> onClientLost(c, reason) }
                        c.open(host, port)
                        client = c
                        lastConnectMode = "B"
                        // Path B needs the system requestNetwork flow again; keep manual for now.
                        autoReconnectWanted = false
                        setStatus("已连接：${c.cameraName.ifBlank { "Z 30" }}（应用内 Wi‑Fi）")
                    } catch (t: Throwable) {
                        appendLog("应用内 Wi‑Fi 握手失败：${t.message ?: t.javaClass.simpleName}")
                        setStatus("Wi‑Fi 已加入，但 PTP 握手失败")
                        runOnUiThread { releasePendingNetwork(self, cm) }
                    } finally {
                        busy = false
                        updateControls()
                    }
                }
            }

            override fun onUnavailable() {
                appendLog("requestNetwork onUnavailable：系统未能加入热点（超时/取消/密码错误）")
                setStatus("加入相机 Wi‑Fi 失败")
                val self = this
                runOnUiThread {
                    releasePendingNetwork(self, cm)
                    busy = false
                    updateControls()
                }
            }

            override fun onLost(network: Network) {
                if (heldNetwork == network) {
                    appendLog("系统丢失相机 Wi‑Fi：onLost")
                    val self = this
                    runOnUiThread {
                        releasePendingNetwork(self, cm)
                        client?.close()
                        client = null
                        setStatus("未连接（相机 Wi‑Fi 已丢失）")
                        busy = false
                        updateControls()
                    }
                }
            }
        }
        networkCallback = callback
        try {
            cm.requestNetwork(request, callback, 45_000)
        } catch (e: Exception) {
            appendLog("requestNetwork 调用失败：${e.message ?: e.javaClass.simpleName}")
            releasePendingNetwork(callback, cm)
            busy = false
            updateControls()
        }
    }

    private fun releasePendingNetwork(callback: ConnectivityManager.NetworkCallback, cm: ConnectivityManager) {
        runCatching { cm.unregisterNetworkCallback(callback) }
        if (networkCallback === callback) networkCallback = null
        heldNetwork = null
    }

    // ---------------------------------------------------------------------
    // G0 read path
    // ---------------------------------------------------------------------

    private fun browseAndThumbnail() {
        val c = client
        if (c == null || !c.sessionOpen || busy) return
        runTask("读目录") {
            val result = c.findFirstThumbnail(60)
            val bitmap = BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size)
            if (bitmap == null) {
                appendLog("拿到 ${result.bytes.size} bytes（${result.info.filename}），但 Android BitmapFactory 不能解码；请把日志里的前几个字节保留下来")
                setStatus("已读目录，但缩略图解码失败")
            } else {
                runOnUiThread {
                    thumbView.setImageBitmap(bitmap)
                    thumbView.visibility = View.VISIBLE
                }
                appendLog("第一张缩略图：${result.info.filename} ${bitmap.width}×${bitmap.height}（扫描 ${result.scannedObjects} 项）")
                setStatus("已读目录；显示第一张缩略图：${result.info.filename}")
            }
        }
    }

    // ---------------------------------------------------------------------
    // G0 repeatability: 10 cold PTP sessions, each followed by a first thumbnail.
    // Path A only: the phone must already be joined to the camera AP.
    // ---------------------------------------------------------------------

    /**
     * G0 in-session repeatability.
     *
     * Real-device observation (2026-12-22): the Z 30 turns its Wi-Fi AP off
     * after the PTP sockets are closed, even while this app still holds a
     * WifiNetworkSpecifier lease.  A close/reopen loop therefore cannot be
     * automated without re-enabling Wi-Fi on the camera.  This test keeps the
     * current TCP + Wi-Fi session alive and repeats the read path 10 times.
     */
    private fun runG0Repeat() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("会话内复测需要先连接：请用①或②连上相机，再点④。它复用当前 PTP/Wi‑Fi 会话，不会断开（Z 30 在 PTP 断开后会关热点）。")
            return
        }
        appendLog("G0 会话内复测：复用当前 PTP 会话，10 轮；每轮 GetDeviceInfo → 目录递归 → 首张缩略图。不关闭 TCP，不释放 Wi‑Fi，因此不会触发相机在断开后关热点。")
        appendLog("说明：2026-12-22 实测即使应用持有 Wi‑Fi 租约，PTP 断开后 Z 30 仍会关热点（onLost）；所以冷连接无法自动做 10 次。本测补充会话内重复读取稳定性；冷连接样本仍按手工记录。")
        setStatus("G0 会话内复测：0/10…")

        runTask("G0 会话内复测") {
            val totalTimes = ArrayList<Long>()
            val thumbTimes = ArrayList<Long>()
            val failures = ArrayList<String>()
            var ok = 0

            for (i in 1..10) {
                if (!c.sessionOpen) {
                    failures.add("第 $i 次：会话已关闭")
                    appendLog("会话内复测提前停止：第 $i 次前会话已关闭")
                    break
                }
                val t0 = System.nanoTime()
                try {
                    c.readDeviceInfo()
                    val t1 = System.nanoTime()
                    val thumb = c.findFirstThumbnail(60)
                    val t2 = System.nanoTime()
                    ok++
                    totalTimes.add((t2 - t0) / 1_000_000)
                    thumbTimes.add((t2 - t1) / 1_000_000)
                    appendLog(
                        "会话内复测 $i/10：成功｜DeviceInfo+首图 ${(t2 - t0) / 1_000_000} ms（其中目录+首图 ${(t2 - t1) / 1_000_000} ms）｜${thumb.info.filename}",
                    )
                    setStatus("G0 会话内复测：$i/10 成功")
                } catch (t: Throwable) {
                    val msg = t.message ?: t.javaClass.simpleName
                    failures.add("第 $i 次：$msg")
                    appendLog("会话内复测 $i/10：失败｜$msg")
                    break
                }
                if (i < 10) Thread.sleep(500)
            }

            val p50Total = percentile(totalTimes, 50.0)
            val p95Total = percentile(totalTimes, 95.0)
            val p50Thumb = percentile(thumbTimes, 50.0)
            val p95Thumb = percentile(thumbTimes, 95.0)
            appendLog(
                "G0 会话内复测汇总：成功 $ok/10｜每轮 DeviceInfo+首图 P50=${fmtMs(p50Total)} / P95=${fmtMs(p95Total)}（目标 P95≤3000）｜目录+首图 P50=${fmtMs(p50Thumb)} / P95=${fmtMs(p95Thumb)}｜会话仍保持连接（未断开）",
            )
            if (failures.isNotEmpty()) appendLog("失败明细：" + failures.joinToString("；"))
            if (ok < 2) appendLog("注：成功样本 <2，上面的 P50/P95 仅作占位，暂无统计意义。")
            setStatus(if (ok == 10) "G0 会话内复测：10/10（未断开）" else "G0 会话内复测：$ok/10（见日志）")
            if (ok == 10 && (p95Total ?: Long.MAX_VALUE) <= 3_000) {
                appendLog("G0 会话内复测判定：达阈值（10/10，每轮 P95≤3000 ms；覆盖会话内重复读取，不是 10 次冷连接）")
            } else if (ok == 10) {
                appendLog("G0 会话内复测判定：10/10 成功，但 P95 超过 3000 ms，请看耗时明细")
            } else {
                appendLog("G0 会话内复测判定：未完成（$ok/10），请把失败明细和当前连接状态发我")
            }
        }
    }

    // ---------------------------------------------------------------------
    // G1b: .part streaming, safe-offset resume, validation, MediaStore.
    // ---------------------------------------------------------------------

    private data class G1State(val handle: Long, val filename: String, val totalSize: Long)

    private val g1StateFile: File get() = File(filesDir, "g1_state.properties")
    private val g1PartFile: File get() = File(filesDir, "g1_current.part")
    private val g1LedgerFile: File get() = File(filesDir, "g1_imported.properties")

    private fun loadG1Ledger(): Properties {
        val props = Properties()
        val f = g1LedgerFile
        if (f.exists()) {
            try {
                FileInputStream(f).use { props.load(it) }
            } catch (t: Throwable) {
                appendLog("读取 G1 去重账本失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
        return props
    }

    private fun g1LedgerCount(): Int =
        loadG1Ledger().stringPropertyNames().count { it.startsWith("sha:") }

    private fun g1LedgerLookupObject(handle: Long, size: Long, filename: String): String? =
        loadG1Ledger().getProperty("obj:$handle|$size|$filename")?.takeIf { it.isNotBlank() }

    private fun g1LedgerLookupSha(sha: String): String? =
        loadG1Ledger().getProperty("sha:$sha")?.takeIf { it.isNotBlank() }

    /** Stable identity check for "new" detection after reconnect: filename + size. */
    private fun g1LedgerLookupName(filename: String, size: Long): String? {
        val wanted = "$filename|$size|"
        val props = loadG1Ledger()
        for (key in props.stringPropertyNames()) {
            if (!key.startsWith("sha:")) continue
            val value = props.getProperty(key) ?: continue
            if (value.startsWith(wanted)) return key.removePrefix("sha:")
        }
        return null
    }

    private fun g1IsImported(info: ObjectInfo): Boolean =
        g1LedgerLookupObject(info.handle, info.compressedSize, info.filename) != null ||
            g1LedgerLookupName(info.filename, info.compressedSize) != null

    private fun g1LedgerRecord(handle: Long, sha: String, filename: String, size: Long, uri: Uri) {
        val props = loadG1Ledger()
        props.setProperty("sha:$sha", "$filename|$size|$uri")
        props.setProperty("obj:$handle|$size|$filename", sha)
        FileOutputStream(g1LedgerFile).use { props.store(it, "NikonLink G1 imported ledger") }
        appendG1History(filename, size, uri)
    }

    // Ordered receive history for the inbox / recent list. The ledger stays the
    // dedupe source of truth; this file only adds time + kind + destination order.
    private data class G1HistoryEntry(val ts: Long, val kind: String, val filename: String, val size: Long, val uri: String)

    private val g1HistoryFile get() = File(filesDir, "g1_history.tsv")

    private fun historyKind(filename: String): String = when (filename.substringAfterLast('.', "").uppercase()) {
        "NEF" -> "NEF"
        "MOV", "MP4" -> "VIDEO"
        else -> "JPEG"
    }

    private fun appendG1History(filename: String, size: Long, uri: Uri) {
        try {
            val line = "${System.currentTimeMillis()}\t${historyKind(filename)}\t$filename\t$size\t$uri\n"
            g1HistoryFile.appendText(line)
        } catch (t: Throwable) {
            appendLog("写接收历史失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun readG1History(): List<G1HistoryEntry> {
        val out = ArrayList<G1HistoryEntry>()
        if (!g1HistoryFile.exists()) return out
        try {
            for (line in g1HistoryFile.readLines()) {
                if (line.isBlank()) continue
                val p = line.split('\t')
                if (p.size < 5) continue
                val ts = p[0].toLongOrNull() ?: 0L
                val size = p[3].toLongOrNull() ?: continue
                if (p[2].isBlank()) continue
                out.add(G1HistoryEntry(ts, p[1], p[2], size, p[4]))
            }
        } catch (t: Throwable) {
            appendLog("读取接收历史失败：${t.message ?: t.javaClass.simpleName}")
        }
        return out.sortedWith(compareByDescending<G1HistoryEntry> { it.ts }.thenByDescending { it.filename })
    }

    /** Best-effort timestamp for ledger rows that predate the history file. */
    private fun backfillHistoryTimestamp(uri: String): Long {
        try {
            if (uri.startsWith("file:")) {
                val path = Uri.parse(uri).path ?: return 0L
                return File(path).lastModified()
            }
            if (uri.startsWith("content://")) {
                contentResolver.query(
                    Uri.parse(uri),
                    arrayOf(MediaStore.MediaColumns.DATE_MODIFIED),
                    null, null, null,
                )?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) {
                        val sec = c.getLong(0)
                        if (sec > 0) return sec * 1000L
                    }
                }
            }
        } catch (_: Throwable) {
            // fall through to 0 = "此前导入"
        }
        return 0L
    }

    /** Backfill history for ledger rows that predate the history file. */
    private fun syncHistoryWithLedger() {
        try {
            val known = HashSet<String>()
            if (g1HistoryFile.exists()) {
                for (line in g1HistoryFile.readLines()) {
                    val p = line.split('\t')
                    if (p.size >= 5) known.add("${p[2]}|${p[3]}")
                }
            }
            val missing = ArrayList<G1HistoryEntry>()
            val props = loadG1Ledger()
            for (key in props.stringPropertyNames()) {
                if (!key.startsWith("sha:")) continue
                val value = props.getProperty(key) ?: continue
                val p = value.split('|', limit = 3)
                if (p.size < 3) continue
                val size = p[1].toLongOrNull() ?: continue
                if ("${p[0]}|${p[1]}" in known) continue
                missing.add(G1HistoryEntry(backfillHistoryTimestamp(p[2]), historyKind(p[0]), p[0], size, p[2]))
                known.add("${p[0]}|${p[1]}")
            }
            if (missing.isNotEmpty()) {
                val text = missing.sortedBy { it.ts }.joinToString("") {
                    "${it.ts}\t${it.kind}\t${it.filename}\t${it.size}\t${it.uri}\n"
                }
                g1HistoryFile.appendText(text)
                appendLog("接收历史回填：${missing.size} 条（来自去重账本；时间取文件/MediaStore 修改时间，估不准的显示“此前导入”）")
            }
        } catch (t: Throwable) {
            appendLog("回填接收历史失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun resetG1Ledger() {
        if (busy) return
        val n = g1LedgerCount()
        runCatching { g1LedgerFile.delete() }
        appendLog("G1 去重账本已清空（$n 条记录）。")
        updateControls()
    }

    private fun loadG1State(): G1State? {
        val f = g1StateFile
        if (!f.exists()) return null
        return try {
            val props = Properties()
            FileInputStream(f).use { props.load(it) }
            val handle = props.getProperty("handle")?.toLongOrNull() ?: return null
            val filename = props.getProperty("filename") ?: return null
            val total = props.getProperty("totalSize")?.toLongOrNull() ?: return null
            G1State(handle, filename, total)
        } catch (t: Throwable) {
            appendLog("读取 G1 状态失败：${t.message ?: t.javaClass.simpleName}")
            null
        }
    }

    private fun saveG1State(state: G1State) {
        val props = Properties()
        props.setProperty("handle", state.handle.toString())
        props.setProperty("filename", state.filename)
        props.setProperty("totalSize", state.totalSize.toString())
        FileOutputStream(g1StateFile).use { props.store(it, "NikonLink G1 current download") }
    }

    private fun clearG1State() {
        runCatching { g1StateFile.delete() }
        runCatching { g1PartFile.delete() }
    }

    private fun logG1ResumeHint() {
        val st = loadG1State()
        if (st != null) {
            appendLog("发现未完成的 G1 下载：${st.filename}，.part 已保存 ${g1PartFile.length()} / ${st.totalSize} bytes。连接后点⑤续传；要重来点⑦。")
        } else if (g1PartFile.exists()) {
            appendLog("发现无状态文件的 .part（${g1PartFile.length()} bytes）；点⑦重置后再试。")
        }
        val ledgerCount = g1LedgerCount()
        if (ledgerCount > 0) appendLog("G1 去重账本：已有 $ledgerCount 条导入记录（同一对象/SHA 不再写相册；⑧清空）。")
    }

    private fun resetG1Temp() {
        if (busy) return
        val st = loadG1State()
        val len = g1PartFile.length()
        clearG1State()
        appendLog("G1 临时文件已重置：删除 .part（${len} bytes）${if (st != null) "与状态（${st.filename}）" else ""}。")
        updateControls()
    }

    private fun runG1Download(interruptAfterChunks: Int? = null) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G1 下载需要先连接：请用①或②连上相机（并点③确认缩略图）再点⑤；会话保持不断开。")
            return
        }
        val chunkSize = if (twoMiBChunk.isChecked) 1 * 1024 * 1024 else 4 * 1024 * 1024
        val label = if (interruptAfterChunks != null) "G1b 中断测试" else "G1b 下载/续传"
        appendLog("$label：chunkSize=$chunkSize bytes；.part → GetPartialObject(0x101B) → 长度/SHA-256 → MediaStore")
        setStatus("G1：准备…")

        runTask(label) {
            val t0 = System.nanoTime()
            val state: G1State
            var offset: Long
            val existing = loadG1State()
            if (existing == null) {
                if (g1PartFile.exists()) {
                    appendLog("发现无状态文件的 .part，先删除（${g1PartFile.length()} bytes）")
                    g1PartFile.delete()
                }
                val first = c.findFirstThumbnail(60)
                val info = first.info
                appendLog("G1 目标：${info.filename} ${info.kind()} ${info.imageWidth}x${info.imageHeight}，${info.compressedSize} bytes（handle=${info.handle}）")
                if (!info.isJpeg()) throw PtpIpException("G1 首版只下载 JPEG；当前第一项是 ${info.filename}（${info.kind()}）")
                if (info.compressedSize <= 0L) throw PtpIpException("ObjectInfo.compressedSize=${info.compressedSize}，无法确定下载长度")
                if (info.compressedSize > 64L * 1024 * 1024) throw PtpIpException("G1 首版只下载 ≤64 MiB 的 JPEG；当前 ${info.compressedSize} bytes")
                val knownSha = g1LedgerLookupObject(info.handle, info.compressedSize, info.filename)
                if (knownSha != null) {
                    val known = g1LedgerLookupSha(knownSha) ?: "SHA=$knownSha"
                    appendLog("G1 去重：对象已在导入账本（${info.filename}，SHA‑256 $knownSha，已有 $known）；跳过下载与相册写入（0 重复）。")
                    setStatus("G1 已导入过：${info.filename}（去重跳过下载）")
                    return@runTask
                }
                state = G1State(info.handle, info.filename, info.compressedSize)
                saveG1State(state)
                if (g1PartFile.exists()) g1PartFile.delete()
                offset = 0L
                appendLog("G1 新任务：${state.filename} ${state.totalSize} bytes（handle=${state.handle}），目标 .part=${g1PartFile.name}")
            } else {
                state = existing
                offset = g1PartFile.length()
                appendLog("G1 发现 .part：${state.filename} ${state.totalSize} bytes；已保存 $offset bytes（handle=${state.handle}）")
            }
            val startOffset = offset
            if (offset > state.totalSize) throw PtpIpException(".part 长度 $offset 超过目标 ${state.totalSize}；请点⑦重置")
            if (offset == state.totalSize) {
                appendLog("G1 .part 已完整（${state.totalSize} bytes），跳过网络，直接校验入库")
            } else {
                appendLog("G1 ${if (offset > 0) "续传" else "下载"}：从 offset=$offset 开始（chunkSize=$chunkSize）")
                RandomAccessFile(g1PartFile, "rw").use { raf ->
                    raf.seek(offset)
                    var writtenChunks = 0
                    while (offset < state.totalSize) {
                        if (interruptAfterChunks != null && writtenChunks >= interruptAfterChunks) {
                            appendLog("G1 中断测试：已写 $writtenChunks 块，.part=$offset / ${state.totalSize} bytes；未校验、未写相册。现在点⑤从 .part 续传。")
                            setStatus("G1 已暂停：$offset / ${state.totalSize} bytes（点⑤续传）")
                            return@runTask
                        }
                        val want = minOf(chunkSize.toLong(), state.totalSize - offset).toInt()
                        val tChunk = System.nanoTime()
                        val chunk = c.getPartialObject(state.handle, offset, want)
                        if (chunk.isEmpty()) throw PtpIpException("GetPartialObject 在 offset=$offset 返回空数据（已保存 $offset / ${state.totalSize}）")
                        if (chunk.size > want) throw PtpIpException("GetPartialObject 返回 ${chunk.size} bytes，超过请求 $want（offset=$offset）")
                        raf.seek(offset)
                        raf.write(chunk)
                        raf.fd.sync()
                        offset += chunk.size
                        writtenChunks++
                        appendLog("G1 分块：offset=$offset / ${state.totalSize}（+${chunk.size} bytes，${(System.nanoTime() - tChunk) / 1_000_000} ms，本轮第 $writtenChunks 块）")
                        setStatus("G1 下载：$offset / ${state.totalSize} bytes")
                        if (chunk.size < want) appendLog("G1 短读：请求 $want，收到 ${chunk.size}；继续从 $offset 请求")
                    }
                }
                appendLog("G1 网络下载结束：.part=${g1PartFile.length()} / ${state.totalSize} bytes")
            }

            // Verify before touching MediaStore.
            if (g1PartFile.length() != state.totalSize) {
                throw PtpIpException(".part 长度校验失败：${g1PartFile.length()} != ${state.totalSize}")
            }
            val sha = sha256File(g1PartFile)
            val edges = jpegEdges(g1PartFile)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(g1PartFile.absolutePath, opts)
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000
            val netBytes = state.totalSize - startOffset
            val mbps = if (elapsedMs > 0 && netBytes > 0) netBytes.toDouble() / 1_048_576.0 / (elapsedMs / 1000.0) else 0.0
            appendLog("G1 下载完成：总 ${state.totalSize} bytes，本次网络 ${netBytes} bytes，用时 ${elapsedMs} ms${if (netBytes > 0) "，平均 ${"%.2f".format(Locale.US, mbps)} MiB/s" else ""}")
            appendLog("G1 SHA-256：$sha")
            appendLog("G1 JPEG 检查：magic=${if (edges.first == 0xFFD8) "OK" else "缺失"}，EOI=${if (edges.second == 0xFFD9) "OK" else "缺失"}，解码尺寸=${opts.outWidth}x${opts.outHeight}，MIME=${opts.outMimeType ?: "?"}")
            if (edges.first != 0xFFD8 || edges.second != 0xFFD9 || opts.outWidth <= 0) {
                throw PtpIpException("下载文件不像完整 JPEG；不写入相册（SHA 已记录）")
            }

            val priorImport = g1LedgerLookupSha(sha)
            if (priorImport != null) {
                appendLog("G1 去重：SHA‑256 已在导入账本中（$priorImport）；跳过相册写入（0 重复）。")
                clearG1State()
                appendLog("G1 已清理 .part 与状态文件")
                setStatus("G1 已导入过：${state.filename}（去重跳过相册写入）")
                return@runTask
            }

            val uri = saveFileToAlbum(state.filename, g1PartFile)
            appendLog("G1 已写入系统相册：$uri（Pictures/NikonLink/${state.filename}）")
            g1LedgerRecord(state.handle, sha, state.filename, state.totalSize, uri)
            appendLog("G1 已记入去重账本：obj=${state.handle}/${state.totalSize} + SHA‑256；⑧可清空（测试用）")
            clearG1State()
            appendLog("G1 已清理 .part 与状态文件；再次点⑤会命中账本跳过")
            setStatus("G1 完成：${state.filename} 已保存到相册（已记入去重账本）")
        }
    }

    // ---------------------------------------------------------------------
    // G1d: browse newest JPEGs, persistent multi-file "new photos" queue.
    // JPEG-only first; NEF/video are still handled by raw G1b/G2 probes.
    // ---------------------------------------------------------------------

    private data class G1dItem(val handle: Long, val size: Long, val filename: String, val kind: String = "JPEG")
    private data class G1dQueue(val items: List<G1dItem>, val index: Int)

    private val g1dQueueFile get() = File(filesDir, "g1d_queue.tsv")
    private val g1dQueueIndexFile get() = File(filesDir, "g1d_queue.properties")
    private val g1dStateFile get() = File(filesDir, "g1d_state.properties")
    private val g1dPartFile get() = File(filesDir, "g1d_current.part")

    private fun loadG1dState(): G1State? {
        val f = g1dStateFile
        if (!f.exists()) return null
        return try {
            val props = Properties()
            FileInputStream(f).use { props.load(it) }
            val handle = props.getProperty("handle")?.toLongOrNull() ?: return null
            val filename = props.getProperty("filename") ?: return null
            val total = props.getProperty("totalSize")?.toLongOrNull() ?: return null
            G1State(handle, filename, total)
        } catch (t: Throwable) {
            appendLog("读取 G1d 状态失败：${t.message ?: t.javaClass.simpleName}")
            null
        }
    }

    private fun saveG1dState(state: G1State) {
        val props = Properties()
        props.setProperty("handle", state.handle.toString())
        props.setProperty("filename", state.filename)
        props.setProperty("totalSize", state.totalSize.toString())
        FileOutputStream(g1dStateFile).use { props.store(it, "NikonLink G1d current download") }
    }

    private fun clearG1dStateFiles() {
        runCatching { g1dStateFile.delete() }
        runCatching { g1dPartFile.delete() }
    }

    private fun loadG1dQueue(): G1dQueue? {
        val f = g1dQueueFile
        if (!f.exists()) return null
        return try {
            val items = ArrayList<G1dItem>()
            for (line in f.readLines()) {
                if (line.isBlank()) continue
                val parts = line.split('\t')
                if (parts.size < 3) continue
                val h = parts[0].toLongOrNull() ?: continue
                val sz = parts[1].toLongOrNull() ?: continue
                val fn = parts[2]
                val kind = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: "JPEG"
                if (fn.isNotBlank()) items.add(G1dItem(h, sz, fn, kind))
            }
            if (items.isEmpty()) return null
            val props = Properties()
            if (g1dQueueIndexFile.exists()) FileInputStream(g1dQueueIndexFile).use { props.load(it) }
            val idx = props.getProperty("index")?.toIntOrNull()?.coerceIn(0, items.size) ?: 0
            G1dQueue(items, idx)
        } catch (t: Throwable) {
            appendLog("读取 G1d 队列失败：${t.message ?: t.javaClass.simpleName}")
            null
        }
    }

    private fun saveG1dQueue(items: List<G1dItem>, index: Int) {
        g1dQueueFile.writeText(items.joinToString("\n") { "${it.handle}\t${it.size}\t${it.filename}\t${it.kind}" } + "\n")
        val props = Properties()
        props.setProperty("index", index.toString())
        props.setProperty("total", items.size.toString())
        FileOutputStream(g1dQueueIndexFile).use { props.store(it, "NikonLink G1d queue") }
    }

    private fun clearG1dQueueFiles() {
        runCatching { g1dQueueFile.delete() }
        runCatching { g1dQueueIndexFile.delete() }
        clearG1dStateFiles()
    }

    private fun logG1dResumeHint() {
        val q = loadG1dQueue()
        if (q != null && q.index < q.items.size) {
            val cur = q.items[q.index]
            appendLog("发现未完成的 G1d 队列：${q.index}/${q.items.size} 已处理；当前 ${cur.filename}，.part=${g1dPartFile.length()}/${cur.size} bytes。连接后点“G1d 收新片”续传；要清空点 G1d 重置。")
        } else if (g1dPartFile.exists()) {
            appendLog("发现无队列的 G1d .part（${g1dPartFile.length()} bytes）；点 G1d 重置后再用。")
        }
    }

    private fun resetG1dQueue() {
        if (busy) return
        val q = loadG1dQueue()
        val partLen = g1dPartFile.length()
        clearG1dQueueFiles()
        appendLog("G1d 队列已清空（${q?.items?.size ?: 0} 项，已处理 ${q?.index ?: 0}；删除 .part ${partLen} bytes）；账本与相册保留。")
        updateControls()
    }

    /** Current process PSS (KB); -1 if unavailable. */
    private fun currentPssKb(): Long = try {
        val am = getSystemService(ActivityManager::class.java)
        if (am == null) -1L else {
            val infos = am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid()))
            infos.firstOrNull()?.totalPss?.toLong() ?: -1L
        }
    } catch (t: Throwable) {
        -1L
    }

    /** Latest items of the requested kinds (JPEG/NEF/VIDEO) in the biggest folder, newest first. */
    private fun scanLatestItems(
        c: PtpIpClient,
        limit: Int,
        skipImported: Boolean,
        kinds: Set<String>,
    ): Pair<FolderListing, List<ObjectInfo>> {
        val folder = c.findLargestFolderHandles(2)
            ?: throw PtpIpException("G1d 找不到至少 2 项的文件夹")
        val out = ArrayList<ObjectInfo>()
        for (h in folder.handles.asReversed()) {
            if (out.size >= limit) break
            val info = try {
                c.getObjectInfo(h, quiet = true)
            } catch (e: Exception) {
                continue
            }
            if (info.isDirectory() || info.kind() !in kinds) continue
            if (skipImported && g1IsImported(info)) continue
            out.add(info)
        }
        return folder to out
    }

    private fun scanLatestJpegs(c: PtpIpClient, limit: Int, skipImported: Boolean) =
        scanLatestItems(c, limit, skipImported, setOf("JPEG"))

    /** Ledger totals from sha: entries (filename|size|uri). */
    private fun g1LedgerTotals(): Pair<Int, Long> {
        val props = loadG1Ledger()
        var n = 0
        var bytes = 0L
        for (k in props.stringPropertyNames()) {
            if (!k.startsWith("sha:")) continue
            val parts = (props.getProperty(k) ?: "").split("|")
            val sz = parts.getOrNull(1)?.toLongOrNull() ?: continue
            n++
            bytes += sz
        }
        return n to bytes
    }

    /** Log counts of all camera types and identify the newest unimported NEFs/videos. */
    private fun runG1dBrowseAll() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G1d 全部类型统计需要先连接。")
            return
        }
        runTask("G1d 全类型统计") {
            val folder = c.findLargestFolderHandles(2)
                ?: throw PtpIpException("G1d 找不到至少 2 项的文件夹")
            val items = ArrayList<ObjectInfo>()
            for (h in folder.handles.asReversed()) {
                val info = try { c.getObjectInfo(h, quiet = true) } catch (e: Exception) { continue }
                if (!info.isDirectory()) items.add(info)
            }
            val byKind = items.groupBy { it.kind() }
            appendLog("G1d 全类型统计：文件夹 ${folder.handles.size} 项；非目录对象 ${items.size} 项")
            for (kind in listOf("JPEG", "NEF", "VIDEO")) {
                val group = byKind[kind] ?: emptyList()
                val newOnes = group.filter { !g1IsImported(it) }
                appendLog("G1d 统计 $kind：总 ${group.size} 项 / ${group.sumOf { it.compressedSize }} bytes；新片 ${newOnes.size} 项 / ${newOnes.sumOf { it.compressedSize }} bytes；已导入 ${group.size - newOnes.size} 项")
            }
            byKind.filterKeys { it !in setOf("JPEG", "NEF", "VIDEO") }.forEach { (k, v) ->
                appendLog("G1d 统计 其他类型 $k：${v.size} 项 / ${v.sumOf { it.compressedSize }} bytes")
            }
            val videos = byKind["VIDEO"] ?: emptyList()
            for (v in videos.take(10)) {
                appendLog("G1d 视频：${v.filename}  ${v.imageWidth}x${v.imageHeight}  ${v.compressedSize} bytes  handle=${v.handle}  ${if (g1IsImported(v)) "[已导入]" else "[新片]"}")
            }
            val newestNefs = (byKind["NEF"] ?: emptyList()).filter { !g1IsImported(it) }.take(5)
            for (n in newestNefs) {
                appendLog("G1d NEF 新片：${n.filename}  ${n.imageWidth}x${n.imageHeight}  ${n.compressedSize} bytes  handle=${n.handle}")
            }
            val (lc, lb) = g1LedgerTotals()
            appendLog("G1d 账本：$lc 项 / $lb bytes（${"%.1f".format(Locale.US, lb / 1048576.0)} MiB）")
            setStatus("G1d 全类型统计：${items.size} 项；新片 NEF ${(byKind["NEF"] ?: emptyList()).count { !g1IsImported(it) }} / 视频 ${videos.count { !g1IsImported(it) }}")
        }
    }

    /**
     * Build a mixed queue so that cumulative ledger + queue reaches >=50 items
     * and >=1 GiB.  Includes at least one JPEG (if unimported), NEFs and, when
     * available, exactly one video (smallest >200 MB video, else smallest video).
     * The calling button is the explicit video-download confirmation.
     */
    private fun planG1dGate(c: PtpIpClient): Pair<FolderListing, List<ObjectInfo>> {
        val folder = c.findLargestFolderHandles(2)
            ?: throw PtpIpException("G1d 找不到至少 2 项的文件夹")
        val all = ArrayList<ObjectInfo>()
        for (h in folder.handles.asReversed()) {
            val info = try { c.getObjectInfo(h, quiet = true) } catch (e: Exception) { continue }
            if (!info.isDirectory() && info.kind() in setOf("JPEG", "NEF", "VIDEO")) all.add(info)
        }
        val unimported = all.filter { !g1IsImported(it) }
        val (ledgerCount, ledgerBytes) = g1LedgerTotals()
        val targetFiles = 50
        val targetBytes = 1024L * 1024L * 1024L
        val chosen = ArrayList<ObjectInfo>()

        val videos = unimported.filter { it.kind() == "VIDEO" }
        val video = videos.filter { it.compressedSize >= 200L * 1024 * 1024 }.minByOrNull { it.compressedSize }
            ?: videos.minByOrNull { it.compressedSize }
        val jpeg = unimported.firstOrNull { it.kind() == "JPEG" }
        val nefs = unimported.filter { it.kind() == "NEF" }
        val rest = unimported.filter { it.kind() != "VIDEO" }

        var sumBytes = 0L
        fun add(info: ObjectInfo) {
            chosen.add(info); sumBytes += info.compressedSize
        }
        if (jpeg != null) add(jpeg)
        if (video != null) add(video)

        // Start with the newest RAW files; then fill with remaining JPEG/NEF
        // (never more videos) until both gate targets are met.
        for (n in nefs) {
            if (ledgerCount + chosen.size >= targetFiles && ledgerBytes + sumBytes >= targetBytes) break
            add(n)
        }
        for (r in rest) {
            if (ledgerCount + chosen.size >= targetFiles && ledgerBytes + sumBytes >= targetBytes) break
            if (chosen.any { it.handle == r.handle }) continue
            add(r)
        }

        val counts = chosen.groupingBy { it.kind() }.eachCount()
        appendLog("G1 门槛规划：账本已有 $ledgerCount 项 / $ledgerBytes bytes；目标 ≥$targetFiles 项 / ≥$targetBytes bytes")
        appendLog("G1 门槛规划：本次选 ${chosen.size} 项 / $sumBytes bytes（JPEG ${counts["JPEG"] ?: 0} / NEF ${counts["NEF"] ?: 0} / VIDEO ${counts["VIDEO"] ?: 0}）；预计合计 ${ledgerCount + chosen.size} 项 / ${ledgerBytes + sumBytes} bytes")
        if (video == null) appendLog("G1 门槛规划：相机上没有未导入视频，本次只含 JPEG/NEF（视频门槛另测）")
        else appendLog("G1 门槛规划：视频选 ${video.filename} ${video.compressedSize} bytes（${if (video.compressedSize >= 200L * 1024 * 1024) "≥200 MiB" else "<200 MiB，相机没有更大的未导入视频"}）")
        if (ledgerCount + chosen.size < targetFiles || ledgerBytes + sumBytes < targetBytes) {
            appendLog("G1 门槛规划：未导入素材不足以达到 50 项 / 1 GiB，本次只排可用的 ${chosen.size} 项（仍可先测类型路径）")
        }
        // Order: JPEG, NEFs newest-first, video last, then other fillers.
        val ordered = chosen.sortedBy { when (it.kind()) { "JPEG" -> 0; "NEF" -> 1; "VIDEO" -> 3; else -> 2 } }
        return folder to ordered
    }

    private fun runG1dListRecent(count: Int = 30) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G1d 浏览需要先连接。")
            return
        }
        runTask("G1d 浏览") {
            val (folder, jpegs) = scanLatestJpegs(c, count, false)
            appendLog("G1d 浏览：文件夹共 ${folder.handles.size} 项；最新 ${jpegs.size} 张 JPEG（按相机句柄倒序）")
            var newCount = 0
            var newBytes = 0L
            for (info in jpegs) {
                val imported = g1IsImported(info)
                if (!imported) { newCount++; newBytes += info.compressedSize }
                appendLog("G1d ${if (imported) "[已导入] " else "[新片] "}${info.filename}  ${info.imageWidth}x${info.imageHeight}  ${info.compressedSize} bytes  handle=${info.handle}")
            }
            appendLog("G1d 浏览小结：最新 ${jpegs.size} 张 JPEG 中，新片 $newCount 张（${"%.1f".format(Locale.US, newBytes / 1048576.0)} MiB），已导入 ${jpegs.size - newCount} 张；NEF/视频未列出。")
            setStatus("G1d 浏览：${jpegs.size} 张 JPEG，新片 $newCount")
        }
    }

    private fun runG1dCollect(
        maxCount: Int = 30,
        kinds: Set<String> = setOf("JPEG"),
        modeLabel: String = "JPEG",
        gateTarget: Boolean = false,
    ) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G1d 收新片需要先连接（①或②）。")
            return
        }
        val chunkSize = if (twoMiBChunk.isChecked) 1 * 1024 * 1024 else 4 * 1024 * 1024
        runTask("G1d 收新片") {
            val items: List<G1dItem>
            var index: Int
            val previous = loadG1dQueue()
            if (previous != null && previous.index < previous.items.size) {
                items = previous.items
                index = previous.index
                appendLog("G1d 续用未完成队列：${index}/${items.size} 已处理；当前 ${items[index].filename}，.part=${g1dPartFile.length()}/${items[index].size} bytes；chunkSize=$chunkSize")
            } else {
                if (previous != null || g1dQueueFile.exists()) clearG1dQueueFiles()
                val (folder, selected) = if (gateTarget) planG1dGate(c) else scanLatestItems(c, maxCount, true, kinds)
                if (selected.isEmpty()) {
                    appendLog("G1d 收新片：没有未导入的 $modeLabel 新片（文件夹 ${folder.handles.size} 项）。")
                    setStatus("G1d：没有未导入的 $modeLabel 新片")
                    return@runTask
                }
                items = selected.map { G1dItem(it.handle, it.compressedSize, it.filename, it.kind()) }
                index = 0
                clearG1dStateFiles()
                saveG1dQueue(items, 0)
                val kindCounts = items.groupingBy { it.kind }.eachCount()
                appendLog("G1d 新队列：${items.size} 项未导入 ${if (gateTarget) "混合" else modeLabel}（${kindCounts.entries.joinToString(" / ") { "${it.key} ${it.value}" }}；最新优先），合计 ${"%.1f".format(Locale.US, items.sumOf { it.size } / 1048576.0)} MiB。")
            }

            val remainingBytes = items.subList(index, items.size).sumOf { it.size }
            val available = filesDir.usableSpace
            appendLog("G1d 空间预检：待收 ${items.size - index} 张 / $remainingBytes bytes；App 可用 $available bytes（保留 128 MiB 余量）")
            if (available > 0 && available < remainingBytes + 128L * 1024 * 1024) {
                throw PtpIpException("G1d 空间不足：还需约 $remainingBytes bytes + 128 MiB 余量，当前可用 $available bytes；清理后重试（队列保留）")
            }

            val itemTimes = ArrayList<Long>()
            val itemSpeeds = ArrayList<Double>()
            var completed = 0
            var skipped = 0
            var totalNet = 0L
            val loopStart = System.nanoTime()
            var maxPssKb = currentPssKb()
            val startPssKb = maxPssKb
            appendLog("G1d 内存采样：起始 PSS ${if (startPssKb > 0) "$startPssKb KB（${"%.1f".format(Locale.US, startPssKb / 1024.0)} MiB）" else "不可用"}")
            try {
                while (index < items.size) {
                    val item = items[index]
                    if (g1LedgerLookupObject(item.handle, item.size, item.filename) != null ||
                        g1LedgerLookupName(item.filename, item.size) != null
                    ) {
                        appendLog("G1d ${index + 1}/${items.size} 跳过（账本已导入）：${item.filename}")
                        skipped++
                        index++
                        saveG1dQueue(items, index)
                        continue
                    }

                    val st = loadG1dState()
                    var offset: Long
                    if (st != null && st.handle == item.handle && st.filename == item.filename && st.totalSize == item.size) {
                        offset = g1dPartFile.length()
                        if (offset > item.size) throw PtpIpException(".part 长度 $offset 超过 ${item.size}；请点 G1d 重置")
                        appendLog("G1d ${index + 1}/${items.size} 续传 ${item.filename}：已保存 $offset / ${item.size} bytes（handle=${item.handle}）")
                    } else {
                        if (st != null || g1dPartFile.exists()) {
                            appendLog("G1d 丢弃与当前队列项不匹配的旧临时状态（${st?.filename ?: "无状态"}）")
                            clearG1dStateFiles()
                        }
                        saveG1dState(G1State(item.handle, item.filename, item.size))
                        runCatching { g1dPartFile.delete() }
                        offset = 0L
                        appendLog("G1d ${index + 1}/${items.size} 开始 ${item.filename}：${item.size} bytes（handle=${item.handle}）")
                    }
                    val startOffset = offset
                    val tItem = System.nanoTime()

                    if (offset < item.size) {
                        RandomAccessFile(g1dPartFile, "rw").use { raf ->
                            raf.seek(offset)
                            var written = 0
                            var lastLogAt = offset
                            var lastSyncAt = offset
                            while (offset < item.size) {
                                val want = minOf(chunkSize.toLong(), item.size - offset).toInt()
                                val chunk = c.getPartialObject(item.handle, offset, want)
                                if (chunk.isEmpty()) throw PtpIpException("GetPartialObject 在 offset=$offset 返回空数据")
                                if (chunk.size > want) throw PtpIpException("GetPartialObject 返回 ${chunk.size} > 请求 $want")
                                raf.seek(offset)
                                raf.write(chunk)
                                offset += chunk.size
                                written++
                                // Batch fsync (at most every 8 MiB and at item end) instead of
                                // per-1 MiB chunk; page cache + .part length still allow resume
                                // after a process kill. Also sample PSS less often so the
                                // ActivityManager binder call is not on every chunk.
                                if (offset - lastSyncAt >= 8L * 1024 * 1024 || offset >= item.size) {
                                    raf.fd.sync()
                                    lastSyncAt = offset
                                }
                                if (written == 1 || written % 8 == 0) {
                                    val pssNow = currentPssKb()
                                    if (pssNow > maxPssKb) maxPssKb = pssNow
                                }
                                if (written <= 2 || offset >= item.size || offset - lastLogAt >= 4L * 1024 * 1024) {
                                    appendLog("G1d ${index + 1}/${items.size} 分块：offset=$offset / ${item.size}（+${chunk.size} bytes，${(System.nanoTime() - tItem) / 1_000_000} ms，第 $written 块）")
                                    lastLogAt = offset
                                }
                                setStatus("G1d 收新片：${index + 1}/${items.size} ${item.filename} $offset / ${item.size}")
                            }
                        }
                    } else {
                        appendLog("G1d ${index + 1}/${items.size} .part 已完整（${item.size} bytes），跳过网络直接校验")
                    }

                    if (g1dPartFile.length() != item.size) {
                        throw PtpIpException(".part 长度校验失败：${g1dPartFile.length()} != ${item.size}")
                    }
                    val sha = sha256File(g1dPartFile)
                    when (item.kind) {
                        "JPEG" -> {
                            val edges = jpegEdges(g1dPartFile)
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(g1dPartFile.absolutePath, opts)
                            if (edges.first != 0xFFD8 || edges.second != 0xFFD9 || opts.outWidth <= 0) {
                                throw PtpIpException("JPEG 检查失败：magic=${edges.first} eoi=${edges.second} 解码=${opts.outWidth}x${opts.outHeight}（SHA=$sha）")
                            }
                        }
                        "NEF" -> {
                            val head = readHeadBytes(g1dPartFile, 8)
                            val tiff = head.size >= 4 && (
                                (head[0] == 0x49.toByte() && head[1] == 0x49.toByte() && head[2] == 0x2A.toByte() && head[3] == 0x00.toByte()) ||
                                    (head[0] == 0x4D.toByte() && head[1] == 0x4D.toByte() && head[2] == 0x00.toByte() && head[3] == 0x2A.toByte())
                                )
                            if (!tiff) throw PtpIpException("NEF TIFF 头检查失败：head=${Le.hex(head)}（SHA=$sha）")
                            appendLog("G1d ${index + 1}/${items.size} NEF 检查通过：TIFF 头 ${Le.hex(head)}，${item.size} bytes")
                        }
                        "VIDEO" -> {
                            val head = readHeadBytes(g1dPartFile, 16)
                            val tag = if (head.size >= 8) String(head, 4, 4, Charsets.US_ASCII) else ""
                            if (tag !in setOf("ftyp", "moov", "wide")) {
                                throw PtpIpException("视频容器头检查失败：offset4=$tag head=${Le.hex(head)}（SHA=$sha）")
                            }
                            appendLog("G1d ${index + 1}/${items.size} 视频检查通过：offset4=$tag head=${Le.hex(head)}，${item.size} bytes")
                        }
                        else -> throw PtpIpException("G1d 未知类型 ${item.kind}")
                    }
                    val itemMs = (System.nanoTime() - tItem) / 1_000_000
                    val netBytes = item.size - startOffset
                    if (g1LedgerLookupSha(sha) != null) {
                        appendLog("G1d ${index + 1}/${items.size} 去重：SHA‑256 已导入；跳过相册写入（${item.filename}）")
                        skipped++
                        clearG1dStateFiles()
                        index++
                        saveG1dQueue(items, index)
                        continue
                    }
                    val uri = when (item.kind) {
                        "JPEG" -> saveFileToAlbum(item.filename, g1dPartFile)
                        "NEF" -> saveToInbox(item.filename, g1dPartFile)
                        "VIDEO" -> saveVideoToAlbum(item.filename, g1dPartFile)
                        else -> throw PtpIpException("G1d 未知类型 ${item.kind}")
                    }
                    g1LedgerRecord(item.handle, sha, item.filename, item.size, uri)
                    val mbps = if (itemMs > 0) netBytes.toDouble() / 1048576.0 / (itemMs / 1000.0) else 0.0
                    appendLog("G1d ${index + 1}/${items.size} 完成 ${item.filename}：${item.size} bytes → $uri；用时 $itemMs ms，${"%.2f".format(Locale.US, mbps)} MiB/s；SHA ${sha.take(16)}…")
                    completed++
                    totalNet += netBytes
                    itemTimes.add(itemMs)
                    itemSpeeds.add(mbps)
                    val pssAfter = currentPssKb()
                    if (pssAfter > maxPssKb) maxPssKb = pssAfter
                    clearG1dStateFiles()
                    index++
                    saveG1dQueue(items, index)
                }

                clearG1dQueueFiles()
                val durMs = (System.nanoTime() - loopStart) / 1_000_000
                val avg = if (durMs > 0 && totalNet > 0) totalNet.toDouble() / 1048576.0 / (durMs / 1000.0) else 0.0
                appendLog("G1d 收新片完成：实际下载 $completed 张，跳过 $skipped 张，队列 ${items.size} 张；本次网络 $totalNet bytes；用时 $durMs ms，平均 ${"%.2f".format(Locale.US, avg)} MiB/s；单张 P50=${percentile(itemTimes, 50.0)} ms / P90=${percentile(itemTimes, 90.0)} ms")
                val (lc, lb) = g1LedgerTotals()
                appendLog("G1d 账本核对：$lc 项 / $lb bytes（${"%.1f".format(Locale.US, lb / 1048576.0)} MiB）" + if (lc >= 50 && lb >= 1024L * 1024L * 1024L) "；≥50 项且 ≥1 GiB：是" else "；≥50 项且 ≥1 GiB：否")
                val memOk = maxPssKb in 1..(150L * 1024L)
                appendLog("G1d 内存峰值 PSS：$maxPssKb KB（${if (maxPssKb > 0) "%.1f".format(Locale.US, maxPssKb / 1024.0) else "n/a"} MiB；起始 ${if (startPssKb > 0) "$startPssKb KB" else "n/a"}）；<150 MiB：" + if (maxPssKb <= 0) "未测" else if (memOk) "是" else "否")
                setStatus("G1d 完成：下载 $completed 张；账本 $lc 项 / ${"%.1f".format(Locale.US, lb / 1048576.0)} MiB")
            } catch (t: Throwable) {
                appendLog("G1d 已暂停：队列 ${index + 1}/${items.size}（当前 ${items.getOrNull(index)?.filename ?: "?"}）；.part 与队列保留，重连后再点“G1d 收新片”续传。原因：${t.message ?: t.javaClass.simpleName}")
                throw t
            }
        }
    }

    private fun saveFileToAlbum(filename: String, file: File): Uri {
        val resolver = contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NikonLink")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore.insert 返回 null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
                out.flush()
            } ?: throw IOException("MediaStore.openOutputStream 返回 null")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun readHeadBytes(file: File, n: Int): ByteArray {
        val buf = ByteArray(n)
        FileInputStream(file).use { input ->
            var off = 0
            while (off < n) {
                val r = input.read(buf, off, n - off)
                if (r < 0) break
                off += r
            }
            return if (off == n) buf else buf.copyOf(off)
        }
    }

    /** NEF is kept in the app inbox (not indexed by the system gallery by default). */
    private fun saveToInbox(filename: String, file: File): Uri {
        val dir = File(filesDir, "inbox").apply { mkdirs() }
        var target = File(dir, filename)
        if (target.exists()) {
            val base = filename.substringBeforeLast('.', filename)
            val ext = filename.substringAfterLast('.', "")
            var n = 1
            while (target.exists()) {
                target = File(dir, if (ext.isBlank()) "$base ($n)" else "$base ($n).$ext")
                n++
            }
        }
        FileInputStream(file).use { input ->
            FileOutputStream(target).use { out ->
                input.copyTo(out, 1 shl 20)
                out.flush()
                out.fd.sync()
            }
        }
        return Uri.fromFile(target)
    }

    private fun saveVideoToAlbum(filename: String, file: File): Uri {
        val resolver = contentResolver
        val ext = filename.substringAfterLast('.', "").uppercase()
        val mime = when (ext) {
            "MOV" -> "video/quicktime"
            "MP4" -> "video/mp4"
            else -> "video/*"
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, filename)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NikonLink")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore Video.insert 返回 null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out, 1 shl 20) }
                out.flush()
            } ?: throw IOException("MediaStore Video.openOutputStream 返回 null")
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** big-endian 16-bit markers: 0xFFD8 (SOI) and 0xFFD9 (EOI). */
    private fun jpegEdges(file: File): Pair<Int, Int> {
        if (file.length() < 4) return -1 to -1
        return RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(2)
            raf.readFully(head)
            raf.seek(file.length() - 2)
            val tail = ByteArray(2)
            raf.readFully(tail)
            val first = ((head[0].toInt() and 0xFF) shl 8) or (head[1].toInt() and 0xFF)
            val last = ((tail[0].toInt() and 0xFF) shl 8) or (tail[1].toInt() and 0xFF)
            first to last
        }
    }

    // ---------------------------------------------------------------------
    // G2 probe: live view 10 frames, capture, EV read/write.
    // ---------------------------------------------------------------------

    private fun runG2LiveFrames(count: Int = 10) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 取景需要先连接（①或②）。相机请先切到 P/A/S/M 照片模式（建议 P 或 A）。")
            return
        }
        runTask("G2 取景") {
            val tStart = System.nanoTime()
            val wasActive = c.liveViewActive
            if (!wasActive) {
                appendLog("G2 StartLiveView（0x9201）… 相机需在 P/A/S/M 照片模式。")
                c.startLiveView()
            } else {
                appendLog("G2 LiveView 已开启，直接取帧。")
            }
            val tAfterStart = System.nanoTime()
            appendLog("G2 StartLiveView 完成，用时 ${(tAfterStart - tStart) / 1_000_000} ms（${if (wasActive) "无需启动" else "含启动"}）")

            val frameEnds = ArrayList<Long>()
            var got = 0
            var firstMs = -1L
            var lastW = 0
            var lastH = 0
            for (i in 1..count) {
                if (!c.liveViewActive) throw PtpIpException("LiveView 已非开启状态")
                val t0 = System.nanoTime()
                val jpeg = c.getLiveViewFrame()
                val t1 = System.nanoTime()
                val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                if (bmp == null) {
                    appendLog("G2 帧 $i：JPEG ${jpeg.size} bytes 解码失败（magic=${
                        if (jpeg.size >= 2) "%02X %02X".format(jpeg[0].toInt() and 0xFF, jpeg[1].toInt() and 0xFF) else "?"
                    }）")
                    continue
                }
                got++
                frameEnds.add(t1)
                if (firstMs < 0) firstMs = (t1 - tStart) / 1_000_000
                lastW = bmp.width
                lastH = bmp.height
                runOnUiThread {
                    thumbView.setImageBitmap(bmp)
                    thumbView.visibility = View.VISIBLE
                }
                appendLog("G2 帧 $i：JPEG ${jpeg.size} bytes，${bmp.width}x${bmp.height}，${(t1 - t0) / 1_000_000} ms，首帧(自开始) $firstMs ms")
            }
            val span = if (frameEnds.size >= 2) (frameEnds.last() - frameEnds.first()) / 1_000_000 else 0L
            val fps = if (span > 0) (frameEnds.size - 1) * 1000.0 / span else 0.0
            appendLog(
                "G2 取景汇总：JPEG 解码成功 $got/$count；首帧(含 StartLiveView) $firstMs ms；平均 ${"%.1f".format(Locale.US, fps)} fps（${span} ms / ${maxOf(0, frameEnds.size - 1)} 个间隔）；末帧 ${lastW}x${lastH}",
            )
            appendLog("G2 取景说明：fps 按客户端连续 GetLiveViewImage 完成时间计算，10 帧样本；延迟与 10 分钟稳定性随后测。取景仍开启，测完点“G2 停止取景”。")
            setStatus("G2 取景：$got/$count 帧，首帧 $firstMs ms，${"%.1f".format(Locale.US, fps)} fps（仍开启）")
        }
    }

    private fun runG2Stop() {
        val c = client
        if (c == null || !c.sessionOpen || busy) return
        runTask("G2 停止取景") {
            c.stopLiveView()
            setStatus("G2 取景已停止")
        }
    }

    private fun runG2InspectTail() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 查末尾对象需要先连接。")
            return
        }
        runTask("G2 查末尾对象") {
            val folder = c.findLargestFolderHandles(2) ?: throw PtpIpException("找不到含 ≥2 项的文件夹")
            val tail = folder.handles.takeLast(6)
            appendLog("G2 末尾 6 个句柄（folder=0x%08X，共 %d 项）：%s".format(folder.folderHandle, folder.handles.size, tail.joinToString()))
            for (h in tail.reversed()) {
                try {
                    val info = c.getObjectInfo(h)
                    appendLog("  handle=$h ${info.filename} ${info.kind()} ${info.imageWidth}x${info.imageHeight} ${info.compressedSize} bytes")
                } catch (e: Exception) {
                    appendLog("  handle=$h GetObjectInfo 失败：${e.message}")
                }
            }
            setStatus("G2 末尾对象已读（${folder.handles.size} 项）")
        }
    }

    private fun nikonEventLabel(event: NikonEvent): String = when (event.code) {
        0xC101 -> "ObjectAddedInSDRAM"
        0xC102 -> "CaptureCompleteRecInSdram"
        0xC10C -> "LiveViewStateChanged"
        0x4002 -> "ObjectAdded"
        0x4006 -> "DevicePropChanged"
        else -> "0x%04X".format(event.code)
    }

    private fun runG2Capture() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 拍照需要先连接；相机需在 P/A/S/M 照片模式，存储卡可写。")
            return
        }
        val targetSdram = if (g2SdramCheck.isChecked) 1 else 0
        runTask("G2 拍照") {
            if (c.liveViewActive) {
                appendLog("G2 拍照：先 EndLiveView 停取景（0x9202）")
                c.stopLiveView()
                Thread.sleep(300)
            }
            c.waitDeviceReady(4_000)

            // Keep a card-folder snapshot; some captures only become an async 0x4002
            // ObjectAdded after a long exposure/noise-reduction delay.
            val folder = try {
                c.findLargestFolderHandles(2)
            } catch (e: Exception) {
                appendLog("G2 预读文件夹失败（继续等事件）：${e.message}")
                null
            }
            val before = folder?.handles?.toSet() ?: emptySet()
            if (folder != null) {
                appendLog("G2 拍照前：folder=0x%08X，${folder.handles.size} 项".format(folder.folderHandle))
            }
            c.clearObjectAddedHistory()

            appendLog("G2 拍照目标：0x9207 [0xffffffff, $targetSdram]（${if (targetSdram == 1) "SDRAM" else "写入存储卡"}）")
            val t0 = System.nanoTime()
            c.capture(targetSdram)
            val ackMs = (System.nanoTime() - t0) / 1_000_000
            appendLog("G2 Capture ACK：${ackMs} ms（目标 ≤500 ms）")

            // 0x9207 has two params: [af?0xfffffffe:0xffffffff, target] where target=1
            // is SDRAM and target=0 is the card (libgphoto2 ptp_nikon_capture2).
            // The handle may arrive as:
            //  - an async 0x4002 ObjectAdded event (seen ~52 s after ACK on Z 30),
            //  - GetEvent (0x90C7) 0xC101 ObjectAddedInSDRAM [param = handle],
            //  - a new object in 100NZ_30,
            //  - or for SDRAM: 0xFFFF0001 (latest SDRAM) fallback.
            // libgphoto2 allows up to 70 s (NR processing can take >25 s). Never re-shoot.
            var handle = 0L
            var source = ""
            val pending = LinkedHashSet<Long>()
            var lastCardCheckMs = -1_000L
            var lastFallbackMs = -1_000L
            var sawCaptureComplete = false
            var nextProgressAt = 10_000L
            val waitStart = System.nanoTime()
            val maxWaitMs = 70_000L

            while (System.nanoTime() - waitStart < maxWaitMs * 1_000_000L && handle == 0L) {
                Thread.sleep(400)
                val elapsed = (System.nanoTime() - waitStart) / 1_000_000

                for (h in c.snapshotObjectAddedHandles()) if (h != 0L) pending.add(h)

                try {
                    val events = c.getNikonEvents(quiet = true)
                    val notable = events.filter { it.code != 0x4006 }
                    if (notable.isNotEmpty()) {
                        appendLog("G2 GetEvent：${events.joinToString("，") { nikonEventLabel(it) + ":" + it.handle }}")
                    }
                    if (events.any { it.code == 0xC102 }) sawCaptureComplete = true
                    val hit = events.firstOrNull { it.code == 0xC101 && it.handle != 0L }
                    if (hit != null) {
                        handle = hit.handle
                        source = "SDRAM 0xC101"
                        appendLog("G2 捕获对象：0xC101 ObjectAddedInSDRAM handle=$handle（ACK 后 ${elapsed} ms）")
                        break
                    }
                } catch (e: Exception) {
                    appendLog("G2 GetEvent 重试：${e.message}")
                }

                if (pending.isNotEmpty()) {
                    var jpegHandle = 0L
                    var jpegInfo: ObjectInfo? = null
                    var otherHandle = 0L
                    var otherInfo: ObjectInfo? = null
                    val it = pending.iterator()
                    while (it.hasNext()) {
                        val h = it.next()
                        try {
                            val info = c.getObjectInfo(h, quiet = true)
                            if (info.isDirectory()) {
                                it.remove()
                                continue
                            }
                            if (info.isJpeg()) {
                                jpegHandle = h
                                jpegInfo = info
                            } else if (otherHandle == 0L) {
                                otherHandle = h
                                otherInfo = info
                            }
                        } catch (e: Exception) {
                            // not ready yet; keep the handle for a later attempt
                        }
                    }
                    val chosenHandle = if (jpegHandle != 0L) jpegHandle else otherHandle
                    val chosenInfo = if (jpegHandle != 0L) jpegInfo else otherInfo
                    if (chosenHandle != 0L && chosenInfo != null) {
                        handle = chosenHandle
                        source = "ObjectAdded/卡目录"
                        appendLog("G2 新对象：handle=$chosenHandle，${chosenInfo.filename}，${chosenInfo.kind()}，${chosenInfo.imageWidth}x${chosenInfo.imageHeight}，${chosenInfo.compressedSize} bytes（ACK 后 ${elapsed} ms）")
                        break
                    }
                }

                if (folder != null && elapsed - lastCardCheckMs >= 1_200) {
                    lastCardCheckMs = elapsed
                    try {
                        val now = c.getObjectHandles(folder.storageId, folder.folderHandle, quiet = true)
                        val added = now.filter { it !in before }
                        if (added.isNotEmpty()) {
                            appendLog("G2 文件夹新句柄：${added.joinToString()}（ACK 后 ${elapsed} ms）")
                            pending.addAll(added)
                        }
                    } catch (e: Exception) {
                        // camera may still be writing; keep polling
                    }
                }

                if (targetSdram == 1 && sawCaptureComplete && elapsed >= 20_000 && elapsed - lastFallbackMs >= 5_000) {
                    lastFallbackMs = elapsed
                    try {
                        val info = c.getObjectInfo(0xFFFF0001L, quiet = true)
                        if (!info.isDirectory()) {
                            appendLog("G2 兜底句柄 0xFFFF0001 可读：${info.filename}，${info.kind()}，${info.imageWidth}x${info.imageHeight}，${info.compressedSize} bytes（ACK 后 ${elapsed} ms）")
                            handle = 0xFFFF0001L
                            source = "SDRAM 0xFFFF0001"
                            break
                        }
                    } catch (e: Exception) {
                        appendLog("G2 0xFFFF0001 尚不可用（${elapsed / 1000}s）：${e.message}")
                    }
                }

                if (elapsed >= nextProgressAt) {
                    appendLog("G2 等新对象：已等 ${elapsed / 1000}s / 70s，尚未出现；不会重发快门")
                    nextProgressAt += 10_000
                }
            }

            if (handle == 0L) {
                appendLog("G2 拍照：Capture ACK，但 70s 内未取得对象（已查 GetEvent 0xC101、异步 ObjectAdded、卡目录 diff${if (targetSdram == 1) "、0xFFFF0001" else ""}）；请检查相机屏幕/曝光时间/存储卡。")
                setStatus("G2 拍照：ACK ${ackMs} ms，但 70s 未取到对象")
                return@runTask
            }
            val readableAt = System.nanoTime()

            // GetObject(0x1009); 0x2009 means not-ready and is retried without re-shooting.
            var bytes: ByteArray? = null
            var lastErr: String? = null
            val objectDeadline = System.nanoTime() + 20_000_000_000L
            while (System.nanoTime() < objectDeadline && bytes == null) {
                try {
                    bytes = c.getObject(handle)
                } catch (e: PtpResponseException) {
                    lastErr = e.message
                    if (e.responseCode == 0x2009) {
                        appendLog("G2 GetObject 0x2009（相机仍在写入）：等待后重试，不重发快门")
                        Thread.sleep(400)
                        c.waitDeviceReady(1_500)
                    } else {
                        throw e
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: e.javaClass.simpleName
                    Thread.sleep(400)
                }
            }
            val rawBytes = bytes ?: throw PtpIpException("G2 GetObject 失败（handle=$handle，已等待 20 秒）：$lastErr")
            val jpeg = extractJpegPayload(rawBytes) ?: rawBytes
            val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                ?: throw PtpIpException("G2 GetObject 数据无法解码为 JPEG：raw=${rawBytes.size} bytes")
            runOnUiThread {
                thumbView.setImageBitmap(bmp)
                thumbView.visibility = View.VISIBLE
                if (remoteVisible) remoteImage?.setImageBitmap(bmp)
            }
            try {
                File(filesDir, "g2_last_capture.jpg").writeBytes(jpeg)
                appendLog("G2 已存本机证据：filesDir/g2_last_capture.jpg（${jpeg.size} bytes）")
            } catch (e: Exception) {
                appendLog("G2 写本地证据失败：${e.message}")
            }
            val readMs = (readableAt - (t0 + ackMs * 1_000_000L)) / 1_000_000
            appendLog("G2 拍照成功：handle=$handle（$source），GetObject raw=${rawBytes.size} bytes → JPEG ${jpeg.size} bytes，${bmp.width}x${bmp.height}")
            appendLog("G2 拍照时延：Capture ACK ${ackMs} ms；从 ACK 到对象句柄可读 ${readMs} ms；总 ${(System.nanoTime() - t0) / 1_000_000} ms")
            setStatus("G2 拍照完成：JPEG ${bmp.width}x${bmp.height}（ACK ${ackMs} ms）")
        }
    }

    private fun runG2ReadEv() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 读 EV 需要先连接。")
            return
        }
        runTask("G2 读 EV") {
            val desc = c.getDevicePropDesc(0x5010)
            val raw = c.getDevicePropValueRaw(0x5010)
            val value = decodePtpInt(raw, desc.dataType)
            appendLog(
                "G2 EV 描述符：code=0x%04X type=0x%04X getSet=%d current=%d form=%d".format(
                    desc.propertyCode, desc.dataType, desc.getSet, desc.current, desc.formFlag,
                ),
            )
            if (desc.enumValues.isNotEmpty()) {
                appendLog("G2 EV 枚举值（raw）：${desc.enumValues.joinToString(", ")}")
                appendLog("G2 EV 枚举值（按 1/1000 EV）≈ ${desc.enumValues.joinToString(", ") { "%.2f".format(Locale.US, it / 1000.0) }} EV")
            } else {
                appendLog("G2 EV 范围：min=${desc.min} max=${desc.max} step=${desc.step}")
            }
            appendLog(
                "G2 EV 当前：raw=$value（按 1/1000 EV ≈ ${"%.2f".format(Locale.US, value / 1000.0)} EV；raw bytes=${Le.hex(raw, 8)}；type=0x%04X）".format(desc.dataType),
            )
            if (desc.current != value) appendLog("G2 注意：描述符 current=${desc.current} 与 GetDevicePropValue=$value 不一致")
            setStatus("G2 EV 当前：$value（raw）")
        }
    }

    private fun runG2StepEv(steps: Int) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 EV 调整需要先连接。")
            return
        }
        runTask("G2 EV 调整") {
            val desc = c.getDevicePropDesc(0x5010)
            val cur = decodePtpInt(c.getDevicePropValueRaw(0x5010), desc.dataType)
            val enumValues = desc.enumValues.sorted()
            val target: Long
            if (enumValues.isNotEmpty()) {
                var idx = enumValues.indexOfFirst { it >= cur }
                if (idx < 0) idx = enumValues.lastIndex
                if (enumValues[idx] != cur && idx > 0 && cur - enumValues[idx - 1] < enumValues[idx] - cur) idx--
                target = enumValues[(idx + steps).coerceIn(0, enumValues.lastIndex)]
            } else {
                val step = desc.step?.takeIf { it > 0 } ?: 1000L
                var t = cur + steps * step
                desc.min?.let { t = maxOf(t, it) }
                desc.max?.let { t = minOf(t, it) }
                target = t
            }
            if (target == cur) {
                appendLog("G2 EV 已在范围边界（当前 $cur，枚举 ${enumValues.size} 档 / min=${desc.min} / max=${desc.max}），不写入。")
                return@runTask
            }
            appendLog(
                "G2 EV 写：$cur → $target（${if (enumValues.isNotEmpty()) "枚举相邻档" else "按 step"}；约 ${"%.3f".format(Locale.US, (target - cur) / 1000.0)} EV；type=0x%04X）".format(desc.dataType),
            )
            c.setDevicePropValue(0x5010, encodePtpInt(target, desc.dataType))
            val back = decodePtpInt(c.getDevicePropValueRaw(0x5010), desc.dataType)
            appendLog("G2 EV 读回：$back（目标 $target，约 ${"%.2f".format(Locale.US, back / 1000.0)} EV）→ ${if (back == target) "一致 ✅" else "不一致 ❌"}")
            if (back != target) throw PtpIpException("G2 EV 读回不一致：写 $target，读 $back")
            setStatus("G2 EV 完成：$cur → $back（raw）")
        }
    }

    private fun formatExposureValue(code: Int, raw: Long): String = when (code) {
        0x500D -> if (raw <= 0) raw.toString() else "%.4f s".format(Locale.US, raw / 10000.0)
        0x5007 -> "f/%.1f".format(Locale.US, raw / 100.0)
        0x500F -> "ISO $raw"
        else -> raw.toString()
    }

    private fun runG2ReadExposure() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 读曝光属性需要先连接。")
            return
        }
        runTask("G2 读曝光属性") {
            for ((code, label) in listOf(0x500F to "ISO", 0x500D to "快门", 0x5007 to "光圈")) {
                try {
                    val desc = c.getDevicePropDesc(code)
                    val value = decodePtpInt(c.getDevicePropValueRaw(code), desc.dataType)
                    val values = if (desc.enumValues.isNotEmpty()) {
                        "枚举(${desc.enumValues.size})=${desc.enumValues.joinToString(", ") { formatExposureValue(code, it) }}"
                    } else {
                        "范围 min=${desc.min} max=${desc.max} step=${desc.step}（raw；换算 ${desc.min?.let { formatExposureValue(code, it) }}..${desc.max?.let { formatExposureValue(code, it) }}）"
                    }
                    appendLog("G2 $label 0x%04X：type=0x%04X getSet=%d form=%d current=${value}（${formatExposureValue(code, value)}）$values".format(code, desc.dataType, desc.getSet, desc.formFlag))
                } catch (e: Exception) {
                    appendLog("G2 $label 0x%04X 读取失败：${e.message}".format(code))
                }
            }
        }
    }

    private fun runG2StepExposure(code: Int, label: String) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 $label 调整需要先连接。")
            return
        }
        runTask("G2 $label 下一档") {
            val desc = c.getDevicePropDesc(code)
            val cur = decodePtpInt(c.getDevicePropValueRaw(code), desc.dataType)
            if (desc.getSet == 0) {
                appendLog("G2 $label：描述符 getSet=0（只读），当前 ${formatExposureValue(code, cur)}。请切到允许修改该参数的拍摄模式。")
                return@runTask
            }
            val enums = desc.enumValues.sorted()
            var target: Long? = null
            if (enums.isNotEmpty()) {
                val idx = enums.indexOf(cur)
                if (idx >= 0) {
                    if (idx < enums.lastIndex) target = enums[idx + 1] else appendLog("G2 $label：已是枚举最后一档（${formatExposureValue(code, cur)}）。")
                } else {
                    target = enums.firstOrNull { it > cur }
                    if (target == null) appendLog("G2 $label：当前值 $cur 不在枚举中，且没有更大的档位。")
                }
            } else {
                val step = desc.step
                if (step != null && step > 0) {
                    var t = cur + step
                    desc.max?.let { if (t > it) t = it }
                    target = t
                } else {
                    appendLog("G2 $label：无枚举、无正 step，无法自动选下一档（form=${desc.formFlag} current=$cur）。")
                }
            }
            val t = target
            if (t == null || t == cur) return@runTask
            appendLog("G2 $label 写：${formatExposureValue(code, cur)}（raw=$cur）→ ${formatExposureValue(code, t)}（raw=$t）")
            c.setDevicePropValue(code, encodePtpInt(t, desc.dataType))
            val back = decodePtpInt(c.getDevicePropValueRaw(code), desc.dataType)
            appendLog("G2 $label 读回：${formatExposureValue(code, back)}（raw=$back）→ ${if (back == t) "一致 ✅" else "不一致 ❌"}")
            if (back != t) throw PtpIpException("G2 $label 读回不一致：写 $t，读 $back")
            setStatus("G2 $label 完成：${formatExposureValue(code, back)}（读回一致）")
        }
    }

    private fun runG2Stability() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 稳定性需要先连接；相机需在 P/A/S/M 照片模式，建议先延长自动关机。")
            return
        }
        runTask("G2 稳定性") {
            val totalMs = 10 * 60 * 1000L
            val start = System.nanoTime()
            if (!c.liveViewActive) {
                appendLog("G2 稳定性：StartLiveView…")
                c.startLiveView()
            }
            appendLog("G2 稳定性开始：目标 600 s；安静取帧，每 30 s 报一次；期间不要操作其他按钮。")

            var firstFrameMs = -1L
            var frames = 0
            var decodeFails = 0
            var errors = 0
            var outages = 0
            var restarts = 0
            var lastSuccessNs = -1L
            var maxGapMs = 0L
            var inOutage = false
            var lastErrorLogMs = -1L
            var lastRestartAttemptMs = -1L
            var restartFails = 0
            var windowStartNs = System.nanoTime()
            var windowFrames = 0
            var nextReportMs = 30_000L
            var lastUiMs = 0L
            var lastBytes = 0

            while (true) {
                val elapsed = (System.nanoTime() - start) / 1_000_000
                if (elapsed >= totalMs) break

                val jpeg: ByteArray
                try {
                    jpeg = c.getLiveViewFrame(quiet = true)
                } catch (e: Throwable) {
                    errors++
                    val now = System.nanoTime()
                    val gap = if (lastSuccessNs > 0) (now - lastSuccessNs) / 1_000_000 else elapsed
                    if (gap > 3_000 && !inOutage) {
                        inOutage = true
                        outages++
                        appendLog("G2 稳定性：${elapsed / 1000}s 取帧失败、已 ${gap} ms 无帧 → 第 $outages 次 >3s 冻结：${e.message}")
                    }
                    // On 0xA00B the camera has already ended live view; just re-enable it.
                    // Retry every ~5 s instead of giving up after a single StartLiveView.
                    if (elapsed - lastRestartAttemptMs >= 5_000) {
                        lastRestartAttemptMs = elapsed
                        if (c.liveViewActive) {
                            try { c.stopLiveView() } catch (_: Throwable) {}
                        }
                        try {
                            c.waitDeviceReady(1_000)
                            c.startLiveView()
                            restarts++
                            appendLog("G2 稳定性：重启取景成功（第 $restarts 次，${elapsed / 1000}s）")
                        } catch (e2: Throwable) {
                            restartFails++
                            if (restartFails <= 3 || restartFails % 5 == 0) {
                                appendLog("G2 稳定性：重启取景失败 #$restartFails（${elapsed / 1000}s）：${e2.message}")
                            }
                        }
                    }
                    if (elapsed - lastErrorLogMs >= 5_000) {
                        lastErrorLogMs = elapsed
                        appendLog("G2 稳定性：${elapsed / 1000}s 取帧失败（累计 $errors）：${e.message}")
                    }
                    Thread.sleep(300)
                    continue
                }

                val now = System.nanoTime()
                if (firstFrameMs < 0) {
                    firstFrameMs = (now - start) / 1_000_000
                    appendLog("G2 稳定性：首帧 ${firstFrameMs} ms（含 StartLiveView），JPEG ${jpeg.size} bytes")
                }
                val bmp = try {
                    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                } catch (t: Throwable) {
                    null
                }
                if (bmp == null) {
                    decodeFails++
                    if (decodeFails <= 5 || decodeFails % 50 == 0) appendLog("G2 稳定性：JPEG 解码失败 #$decodeFails（${jpeg.size} bytes）")
                } else {
                    if (inOutage) {
                        inOutage = false
                        appendLog("G2 稳定性：取景恢复（${elapsed / 1000}s）")
                    }
                    if (lastSuccessNs > 0) {
                        val gap = (now - lastSuccessNs) / 1_000_000
                        if (gap > maxGapMs) maxGapMs = gap
                    }
                    frames++
                    windowFrames++
                    lastSuccessNs = now
                    lastBytes = jpeg.size
                    val nowMs = now / 1_000_000
                    if (nowMs - lastUiMs >= 350) {
                        lastUiMs = nowMs
                        runOnUiThread {
                            thumbView.setImageBitmap(bmp)
                            thumbView.visibility = View.VISIBLE
                        }
                    }
                }

                val elapsed2 = (System.nanoTime() - start) / 1_000_000
                if (elapsed2 >= nextReportMs) {
                    val winSec = (System.nanoTime() - windowStartNs) / 1e9
                    val fps = if (winSec > 0) windowFrames / winSec else 0.0
                    appendLog("G2 稳定性 ${elapsed2 / 1000}s/600s：成功帧 $frames，近 30s $windowFrames 帧 ${"%.1f".format(Locale.US, fps)} fps；取帧失败 $errors，>3s 冻结 $outages，最长帧间隔 $maxGapMs ms，末帧 ${lastBytes} bytes")
                    windowFrames = 0
                    windowStartNs = System.nanoTime()
                    nextReportMs += 30_000
                    setStatus("G2 稳定性：${elapsed2 / 1000}s / 600s，$frames 帧，>3s 冻结 $outages 次")
                }
            }

            val dur = (System.nanoTime() - start) / 1e9
            val avg = if (dur > 0) frames / dur else 0.0
            appendLog("G2 稳定性汇总：%.1f s；成功帧 $frames；平均 %.1f fps；首帧 $firstFrameMs ms；取帧失败 $errors；JPEG 解码失败 $decodeFails；>3s 冻结 $outages 次；最长帧间隔 $maxGapMs ms；重启取景 $restarts 次（失败 $restartFails 次）；末帧 ${lastBytes} bytes".format(Locale.US, dur, avg))
            setStatus("G2 稳定性：%.1f fps，>3s 冻结 $outages 次".format(Locale.US, avg))
            try {
                c.stopLiveView()
                appendLog("G2 稳定性：已 EndLiveView 结束取景")
            } catch (e: Throwable) {
                appendLog("G2 稳定性结束：EndLiveView 失败：${e.message}")
            }
        }
    }

    private fun runG2CaptureBatch(count: Int = 30) {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G2 连拍需要先连接；相机需在 P/A/S/M 照片模式，存储卡有足够空间（30 对 JPG+NEF 约 0.9 GB）。")
            return
        }
        runTask("G2 连拍") {
            if (c.liveViewActive) {
                appendLog("G2 连拍：先 EndLiveView 停取景（0x9202）")
                c.stopLiveView()
                Thread.sleep(300)
            }
            c.waitDeviceReady(4_000)
            val folder = c.findLargestFolderHandles(2)
                ?: throw PtpIpException("G2 连拍找不到至少 2 项的文件夹")
            var seen = folder.handles.toSet()
            val startHandleCount = folder.handles.size
            val reportedHandles = HashSet<Long>()
            var duplicateAttributions = 0
            appendLog("G2 连拍开始：$count 次，写卡 0x9207 [0xffffffff, 0]；每张最多等 20s 新 JPEG；RAW+JPEG 会新增 30 对文件（约 0.9 GB），确认卡空间足够。开始文件夹 $startHandleCount 项。")

            val ackList = ArrayList<Long>()
            val fileList = ArrayList<Long>()
            val failList = ArrayList<String>()
            var success = 0
            var lastJpegHandle = 0L
            var lastJpegInfo: ObjectInfo? = null

            for (i in 1..count) {
                try {
                    c.waitDeviceReady(2_000)
                } catch (_: Throwable) {
                }
                // Never drop late ObjectAdded handles from the previous shot:
                // merge them into seen BEFORE clearing the async history.
                seen = seen + c.snapshotObjectAddedHandles()
                c.clearObjectAddedHistory()
                val t0 = System.nanoTime()
                try {
                    c.capture(0)
                } catch (e: Exception) {
                    failList.add("第 $i 次 Capture 失败：${e.message}")
                    appendLog("G2 连拍 $i/$count 失败：Capture 异常：${e.message}")
                    break
                }
                val ackEnd = System.nanoTime()
                val ackMs = (ackEnd - t0) / 1_000_000
                ackList.add(ackMs)

                var chosenHandle = 0L
                var chosenInfo: ObjectInfo? = null
                val deadline = System.nanoTime() + 20_000_000_000L
                var lastFolderPollMs = -1_000L
                while (System.nanoTime() < deadline && chosenHandle == 0L) {
                    Thread.sleep(150)
                    val candidates = LinkedHashSet<Long>()
                    for (h in c.snapshotObjectAddedHandles()) if (h !in seen) candidates.add(h)
                    val elapsedMs = (System.nanoTime() - t0) / 1_000_000
                    if (elapsedMs - lastFolderPollMs >= 500) {
                        lastFolderPollMs = elapsedMs
                        try {
                            for (h in c.getObjectHandles(folder.storageId, folder.folderHandle, quiet = true)) {
                                if (h !in seen) candidates.add(h)
                            }
                        } catch (_: Throwable) {
                        }
                    }
                    for (h in candidates) {
                        val info = try {
                            c.getObjectInfo(h, quiet = true)
                        } catch (_: Throwable) {
                            null
                        } ?: continue
                        // Any resolved handle belongs to this shot; remember it so the
                        // next shot cannot pick the old JPG/NEF again.
                        seen = seen + h
                        if (info.isDirectory()) continue
                        if (info.isJpeg()) {
                            chosenHandle = h
                            chosenInfo = info
                            break
                        }
                    }
                }

                if (chosenHandle == 0L || chosenInfo == null) {
                    val msg = "第 $i 次：ACK ${ackMs} ms 后 20s 未找到新 JPEG"
                    failList.add(msg)
                    appendLog("G2 连拍 $i/$count 失败：$msg")
                    break
                }
                val info = chosenInfo
                val fileMs = (System.nanoTime() - ackEnd) / 1_000_000
                fileList.add(fileMs)
                success++
                lastJpegHandle = chosenHandle
                lastJpegInfo = info
                if (!reportedHandles.add(chosenHandle)) duplicateAttributions++
                appendLog("G2 连拍 $i/$count：ACK ${ackMs} ms；新 JPEG 可读 ${fileMs} ms；${info.filename}，${info.kind()}，${info.imageWidth}x${info.imageHeight}，${info.compressedSize} bytes")

                // seen is MONOTONIC: add this shot's objects and any late events;
                // never replace it with a lagging folder snapshot.
                seen = seen + chosenHandle + c.snapshotObjectAddedHandles()
                val refreshed = try {
                    c.getObjectHandles(folder.storageId, folder.folderHandle, quiet = true)
                } catch (_: Throwable) {
                    null
                }
                if (refreshed != null) seen = seen + refreshed
                Thread.sleep(300)
            }

            val okRate = if (count > 0) 100.0 * success / count else 0.0
            val ackSorted = ackList.sorted()
            val fileSorted = fileList.sorted()
            appendLog("G2 连拍汇总：成功 $success/$count（${"%.1f".format(Locale.US, okRate)}%）；ACK n=${ackSorted.size} P50=${percentile(ackSorted, 50.0)} ms / P95=${percentile(ackSorted, 95.0)} ms / max=${ackSorted.lastOrNull()} ms；新 JPEG 可读 n=${fileSorted.size} P50=${percentile(fileSorted, 50.0)} ms / P95=${percentile(fileSorted, 95.0)} ms / max=${fileSorted.lastOrNull()} ms")
            if (failList.isNotEmpty()) appendLog("G2 连拍失败明细：${failList.joinToString("；")}")
            val overAck = ackList.count { it > 500 }
            val over3s = fileList.count { it > 3_000 }
            appendLog("G2 连拍门槛：成功率≥98% ${if (okRate >= 98.0) "✅" else "❌"}；ACK>500ms $overAck 次；新 JPEG>3s $over3s 次")
            try {
                val endHandles = c.getObjectHandles(folder.storageId, folder.folderHandle, quiet = true)
                val delta = endHandles.size - startHandleCount
                val expected = success * 2
                appendLog("G2 连拍完整性：文件夹 $startHandleCount → ${endHandles.size} 项（+$delta，预期 +$expected）；逐张 JPEG 句柄重复归属 $duplicateAttributions 次")
                if (delta != expected || duplicateAttributions > 0) appendLog("G2 连拍完整性警告：数量或归属与预期不一致，本轮的时延统计需谨慎对待")
            } catch (e: Exception) {
                appendLog("G2 连拍完整性检查失败：${e.message}")
            }
            setStatus("G2 连拍：$success/$count，失败 ${failList.size}")

            if (lastJpegHandle != 0L) {
                try {
                    c.waitDeviceReady(2_000)
                    val raw = c.getObject(lastJpegHandle)
                    val jpeg = extractJpegPayload(raw) ?: raw
                    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                    if (bmp != null) {
                        runOnUiThread {
                            thumbView.setImageBitmap(bmp)
                            thumbView.visibility = View.VISIBLE
                        }
                        File(filesDir, "g2_last_capture.jpg").writeBytes(jpeg)
                        appendLog("G2 连拍最后一张取回：handle=$lastJpegHandle，raw=${raw.size} bytes → JPEG ${jpeg.size} bytes，${bmp.width}x${bmp.height}；已存 g2_last_capture.jpg")
                    }
                } catch (e: Exception) {
                    appendLog("G2 连拍最后一张 GetObject 失败：${e.message}")
                }
            }
        }
    }

    private fun percentile(values: List<Long>, p: Double): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val rank = ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    private fun fmtMs(value: Long?): String = value?.let { "$it ms" } ?: "n/a"

    // ---------------------------------------------------------------------
    // Auto-reconnect (path A).  A lost session waits up to 120 s for the
    // camera Wi-Fi to come back, opens a new PTP session, then resumes an
    // unfinished G1d queue.  Manual "断开" cancels this.
    // ---------------------------------------------------------------------

    private fun onClientLost(c: PtpIpClient, reason: String) {
        runOnUiThread {
            if (client !== c) return@runOnUiThread
            client = null
            runCatching { c.close() }
            appendLog("连接丢失：$reason")
            if (!autoReconnectWanted || lastConnectMode != "A") {
                pendingAutoReconnect = false
                setStatus(if (lastConnectMode == "B") "连接断开（路径 B 需手动重连）" else "未连接")
                updateControls()
                return@runOnUiThread
            }
            pendingAutoReconnect = true
            setStatus("连接断开，自动重连中…")
            updateControls()
            maybeStartAutoReconnect()
        }
    }

    private fun maybeStartAutoReconnect() {
        synchronized(this) {
            if (!pendingAutoReconnect || reconnecting || busy || client?.sessionOpen == true ||
                !autoReconnectWanted || lastConnectMode != "A"
            ) return
            val gen = connectGeneration
            reconnecting = true
            appendLog("自动重连：等待相机 Wi‑Fi 恢复…（最多 120 秒；点“断开”可取消）")
            setStatus("自动重连中…")
            updateControls()
            val t = Thread({
                val startNs = System.nanoTime()
                val deadline = startNs + 120_000_000_000L
                var attempts = 0
                var nextWaitLogAt = 10_000L
                var ok = false
                try {
                    while (autoReconnectWanted && gen == connectGeneration && System.nanoTime() < deadline) {
                        if (busy) {
                            Thread.sleep(300)
                            continue
                        }
                        val wifi = currentWifiNetwork()
                        if (wifi == null) {
                            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
                            if (elapsedMs >= nextWaitLogAt) {
                                appendLog("自动重连：等待 Wi‑Fi 恢复（${elapsedMs / 1000}s / 120s）…")
                                nextWaitLogAt += 10_000
                            }
                            Thread.sleep(1000)
                            continue
                        }
                        attempts++
                        appendLog("自动重连：第 $attempts 次尝试连接 $lastHost:$lastPort…")
                        val c = PtpIpClient(wifi.socketFactory, "系统当前 Wi‑Fi 网络", ::appendLog)
                        c.onConnectionLost = { r -> onClientLost(c, r) }
                        try {
                            c.open(lastHost, lastPort)
                            if (!autoReconnectWanted || gen != connectGeneration) {
                                runCatching { c.close() }
                                break
                            }
                            client = c
                            lastConnectMode = "A"
                            ok = true
                            appendLog("自动重连成功：${c.cameraName.ifBlank { "Z 30" }}（第 $attempts 次，${(System.nanoTime() - startNs) / 1_000_000} ms）")
                            setStatus("已自动重连：${c.cameraName.ifBlank { "Z 30" }}")
                            break
                        } catch (e: Throwable) {
                            appendLog("自动重连尝试 $attempts 失败：${e.message ?: e.javaClass.simpleName}")
                            runCatching { c.close() }
                            Thread.sleep(1500)
                        }
                    }
                } catch (e: InterruptedException) {
                    // user cancelled / activity destroyed
                } finally {
                    reconnecting = false
                    pendingAutoReconnect = false
                    if (ok) {
                        updateControls()
                        val q = loadG1dQueue()
                        if (q != null && q.index < q.items.size) {
                            appendLog("自动继续 G1d 未完成队列：${q.index}/${q.items.size} 已处理…")
                            runOnUiThread { if (!busy) runG1dCollect(30) }
                        }
                    } else {
                        if (autoReconnectWanted && gen == connectGeneration) {
                            autoReconnectWanted = false
                            appendLog("自动重连未成功（已等 120 秒）；请检查相机 Wi‑Fi 后手动①重连（G1d 队列保留）。")
                            setStatus("自动重连失败；请手动①重连")
                        }
                        updateControls()
                    }
                }
            }, "ptpip-autoreconnect")
            t.isDaemon = true
            reconnectThread = t
            t.start()
        }
    }

    private fun disconnectFromUi() {
        if (busy) return
        autoReconnectWanted = false
        pendingAutoReconnect = false
        connectGeneration++
        reconnecting = false
        reconnectThread?.interrupt()
        releaseEverything(log = true)
        setStatus("未连接")
        updateControls()
    }

    private fun releaseEverything(log: Boolean) {
        val c = client
        client = null
        if (c != null) {
            if (log) appendLog("关闭 PTP 会话")
            runCatching { c.close() }
        }
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = networkCallback
        networkCallback = null
        heldNetwork = null
        if (cb != null && cm != null) {
            if (log) appendLog("释放应用内 Wi‑Fi 租约（unregisterNetworkCallback）")
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }

    private fun currentWifiNetwork(): Network? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return cm.activeNetwork
        }
        return cm.allNetworks.firstOrNull { network ->
            cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun acquireTransferWifiLock() {
        if (transferWifiLockHeld) return
        try {
            val wm = getSystemService(WifiManager::class.java) ?: return
            val lock = transferWifiLock ?: wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "NikonLink:transfer").also { transferWifiLock = it }
            lock.acquire()
            transferWifiLockHeld = true
            appendLog("Wi‑Fi 高性能锁：已获取（传输期间）")
        } catch (t: Throwable) {
            appendLog("Wi‑Fi 高性能锁获取失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun releaseTransferWifiLock() {
        if (!transferWifiLockHeld) return
        val lock = transferWifiLock
        try {
            lock?.release()
            appendLog("Wi‑Fi 高性能锁：已释放")
        } catch (t: Throwable) {
            appendLog("Wi‑Fi 高性能锁释放失败：${t.message ?: t.javaClass.simpleName}")
        } finally {
            transferWifiLockHeld = false
        }
    }

    // ---------------------------------------------------------------------
    // Formal home UI (v0.3 first usable slice)
    // ---------------------------------------------------------------------

    private fun switchUi(home: Boolean) {
        if (!::homeRoot.isInitialized || !::debugRoot.isInitialized) return
        browseThumbGeneration++
        val wasRemote = remoteVisible
        if (::remoteRoot.isInitialized) remoteRoot.visibility = View.GONE
        remoteVisible = false
        remoteLiveWanted = false
        remotePendingCapture = false
        remoteAutoResumeLive = false
        if (wasRemote) setStatus("已退出遥控取景")
        if (::inboxRoot.isInitialized) inboxRoot.visibility = View.GONE
        if (inboxVisible) {
            inboxThumbGeneration++
            inboxThumbs.clear()
            inboxImageViews.clear()
            inboxList.removeAllViews()
        }
        inboxVisible = false
        if (::settingsRoot.isInitialized) settingsRoot.visibility = View.GONE
        settingsVisible = false
        if (::browseRoot.isInitialized) browseRoot.visibility = View.GONE
        if (browseVisible) {
            // Free thumbnail bitmaps before a transfer so PSS stays low.
            browseThumbs.clear()
            browseImageViews.clear()
            browseCellRoots.clear()
            browseCellBadges.clear()
            browseGrid.removeAllViews()
        }
        browseVisible = false
        homeRoot.visibility = if (home) View.VISIBLE else View.GONE
        debugRoot.visibility = if (home) View.GONE else View.VISIBLE
        homeVisible = home
        if (home) homeRoot.scrollTo(0, 0)
        updateControls()
    }

    private fun roundedBg(fill: String, radiusDp: Int, stroke: String? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.parseColor(fill))
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
        }

    private fun homeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg("#FFFDF8", 24, "#E6E0D2")
        setPadding(dp(18), dp(16), dp(18), dp(16))
    }

    private fun homePrimaryButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            background = roundedBg("#DDFB67", 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
            setOnClickListener { onClick() }
        }

    private fun homeSecondaryButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            background = roundedBg("#ECE7DC", 16)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun homeLinkButton(label: String, color: String = "#3E4D2A", onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(color))
            background = null
            setPadding(dp(8), dp(6), dp(2), dp(6))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setOnClickListener { onClick() }
        }

    private fun buildHomeUi(): ScrollView {
        val ink = "#101113"
        val muted = "#77766F"
        val paper = "#F5F2EA"
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(paper))
            isFillViewport = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(30))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun eyebrow(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 11f
            letterSpacing = 0.12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, 0, 0, dp(4))
        }
        fun body(text: String, size: Float = 13f, color: String = "#4D5545"): TextView = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this).apply {
            text = "回片"
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        homeSettingsBtn = homeLinkButton("设置") { openSettingsPage() }
        topRow.addView(homeSettingsBtn)
        homeDebugBtn = homeLinkButton("调试页 →") { switchUi(false) }
        topRow.addView(homeDebugBtn)
        col.addView(topRow)

        col.addView(TextView(this).apply {
            text = "Z 30 · 本地直连"
            textSize = 11f
            letterSpacing = 0.12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#3E4D2A"))
            setPadding(0, dp(10), 0, 0)
        })
        col.addView(TextView(this).apply {
            text = "把刚拍的，\n收回来。"
            textSize = 31f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
            setLineSpacing(0f, 0.98f)
            setPadding(0, dp(6), 0, 0)
        })
        col.addView(TextView(this).apply {
            text = "无账号  ·  无云端  ·  断线可续"
            textSize = 13f
            setTextColor(Color.parseColor(muted))
            setPadding(0, dp(8), 0, dp(14))
        })

        // Connection card
        val connCard = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
        }
        homeConnBadge = TextView(this).apply {
            text = "● 未连接"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(muted))
        }
        connCard.addView(homeConnBadge)
        homeDeviceText = TextView(this).apply {
            text = "连接 Z 30"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
            setPadding(0, dp(8), 0, 0)
        }
        connCard.addView(homeDeviceText)
        homeStatusText = TextView(this).apply {
            text = "未连接"
            textSize = 13f
            setTextColor(Color.parseColor("#4D5545"))
            maxLines = 4
            setPadding(0, dp(5), 0, 0)
        }
        connCard.addView(homeStatusText)
        homeSteps = TextView(this).apply {
            text = "1  相机开机，进入 Wi‑Fi 连接（AP 模式）\n2  手机 Wi‑Fi 选择相机热点\n3  回到这里点“连接 Z 30”\n\n相机热点没有互联网，手机提示“无网络”属正常。"
            textSize = 13f
            setTextColor(Color.parseColor("#4D5545"))
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(0, dp(10), 0, 0)
        }
        connCard.addView(homeSteps)
        homeConnectBtn = homePrimaryButton("连接 Z 30") { connectManual() }
        connCard.addView(homeConnectBtn)
        homeDisconnectBtn = homeSecondaryButton("断开连接") { disconnectFromUi() }
        connCard.addView(homeDisconnectBtn)
        col.addView(connCard)

        // New content card
        val newCard = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        newCard.addView(eyebrow("新片"))
        homeNewTitle = TextView(this).apply {
            text = "连接后核对新片"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
        }
        newCard.addView(homeNewTitle)
        homeNewSub = TextView(this).apply {
            text = "只统计账本里没有、相机当前仍存在的文件。"
            textSize = 13f
            setTextColor(Color.parseColor(muted))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(6), 0, 0)
        }
        newCard.addView(homeNewSub)
        homeCollectBtn = homePrimaryButton("收新片（最新 30 张 JPEG）") { runG1dCollect(30) }
        newCard.addView(homeCollectBtn)
        homeRefreshBtn = homeSecondaryButton("刷新新片") { refreshHomeNew() }
        newCard.addView(homeRefreshBtn)
        homeBrowseBtn = homeSecondaryButton("浏览相机 / 选片 →") { openBrowsePage() }
        newCard.addView(homeBrowseBtn)
        col.addView(newCard)

        // Remote capture entry
        val remoteCard = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        remoteCard.addView(eyebrow("遥控拍摄"))
        remoteCard.addView(TextView(this).apply {
            text = "看着屏幕，按下快门。"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
        })
        remoteCard.addView(body("实时取景、拍照与曝光读数；相机需在 P/A/S/M 照片模式。").apply { setPadding(0, dp(6), 0, 0) })
        homeRemoteBtn = homeSecondaryButton("打开遥控拍摄 →") { openRemotePage() }
        remoteCard.addView(homeRemoteBtn)
        col.addView(remoteCard)

        // Imported / ledger card
        val libCard = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        libCard.addView(eyebrow("已导入"))
        homeLedgerText = TextView(this).apply {
            text = "已导入 0 项"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
        }
        libCard.addView(homeLedgerText)
        libCard.addView(body("JPEG 在 Pictures/NikonLink；NEF 在 App 收件箱；视频在 Movies/NikonLink。清理本地副本不会影响系统相册里的原片。").apply { setPadding(0, dp(6), 0, 0) })
        homeInboxBtn = homeSecondaryButton("查看收件箱 / 最近下载 →") { openInboxPage() }
        libCard.addView(homeInboxBtn)
        col.addView(libCard)

        // Advanced / debug entry
        val advCard = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        advCard.addView(eyebrow("高级"))
        advCard.addView(body("浏览与选片、遥控拍摄、NEF / 视频、续传与诊断工具当前在调试页。正式 UI 的选片页与遥控页会在下一版接入。"))
        advCard.addView(homeSecondaryButton("打开调试页 →") { switchUi(false) })
        col.addView(advCard)

        col.addView(TextView(this).apply {
            text = "回片 · 个人自用版 · 本地数据"
            textSize = 11f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(18), 0, 0)
        })
        return scroll
    }

    private fun fmtSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(Locale.US, bytes / 1073741824.0)
        bytes >= 1024L * 1024L -> "%.1f MiB".format(Locale.US, bytes / 1048576.0)
        else -> "$bytes B"
    }

    private fun refreshHomeUi() {
        if (!homeVisible || isFinishing || isDestroyed) return
        val c = client
        val connected = c?.sessionOpen == true
        val device = c?.cameraName?.takeIf { it.isNotBlank() } ?: "Z 30"
        val badge = homeConnBadge
        badge?.text = when {
            reconnecting -> "● 重连中"
            connected -> "● 已连接"
            else -> "● 未连接"
        }
        badge?.setTextColor(Color.parseColor(when {
            reconnecting -> "#8A5A13"
            connected -> "#4D6B24"
            else -> "#77766F"
        }))
        homeDeviceText?.text = if (connected) "已连接 · $device" else "连接 Z 30"
        val connecting = busy && !connected && !reconnecting
        homeSteps?.visibility = if (connected) View.GONE else View.VISIBLE
        homeConnectBtn?.visibility = if (connected) View.GONE else View.VISIBLE
        homeConnectBtn?.isEnabled = !busy && !reconnecting
        homeConnectBtn?.text = when {
            reconnecting -> "自动重连中…"
            connecting -> "正在连接…"
            else -> "连接 Z 30"
        }
        homeDisconnectBtn?.visibility = if (connected) View.VISIBLE else View.GONE
        homeDisconnectBtn?.isEnabled = !busy
        val st = statusText.text?.toString() ?: "未连接"
        homeStatusText?.text = when {
            reconnecting -> "连接断开，正在自动重连…"
            connecting -> "正在连接 Z 30…"
            connected && st.startsWith("已连接") -> "连接正常，可以开始收新片。"
            else -> st
        }
        val jc = homeJpegNew
        val pendingQ = loadG1dQueue()?.takeIf { it.index < it.items.size }
        val hasPendingQueue = pendingQ != null
        homeNewTitle?.text = when {
            !connected -> "连接后核对新片"
            hasPendingQueue -> "有未完成队列"
            homeScanning -> "正在核对新片…"
            jc < 0 -> "新片待核对"
            jc == 0 -> "没有新 JPEG"
            else -> "新片 $jc 张 JPEG"
        }
        homeNewSub?.text = when {
            !connected -> "只统计账本里没有、相机当前仍存在的文件。"
            hasPendingQueue && pendingQ != null -> "队列 ${pendingQ.index}/${pendingQ.items.size} 已处理；点“继续未完成队列”，或重连后会自动续传。"
            homeScanning || jc < 0 -> "正在读取相机目录（约 10–20 秒）…"
            else -> "JPEG ${homeJpegNew} 张 / ${fmtSize(homeJpegNewBytes)} · NEF ${homeNefNew} 张 · 视频 ${homeVideoNew} 个${if (homeVideoNew > 0) " / ${fmtSize(homeVideoNewBytes)}" else ""}\n本版先收最新 30 张 JPEG；NEF / 视频见调试页。"
        }
        val idleConnected = connected && !busy && !reconnecting
        homeCollectBtn?.isEnabled = idleConnected && (hasPendingQueue || jc != 0)
        homeCollectBtn?.text = when {
            hasPendingQueue -> "继续未完成队列"
            busy && connected && !homeScanning -> "正在处理，请稍候…"
            else -> "收新片（最新 30 张 JPEG）"
        }
        homeRefreshBtn?.isEnabled = idleConnected
        homeBrowseBtn?.isEnabled = idleConnected && homeScanItems.isNotEmpty() && !hasPendingQueue
        homeRemoteBtn?.isEnabled = idleConnected && !hasPendingQueue
        homeInboxBtn?.isEnabled = !busy
        homeDebugBtn?.isEnabled = true
        homeConnectBtn?.alpha = if (homeConnectBtn?.isEnabled == true) 1f else 0.5f
        homeCollectBtn?.alpha = if (homeCollectBtn?.isEnabled == true) 1f else 0.45f
        homeRefreshBtn?.alpha = if (homeRefreshBtn?.isEnabled == true) 1f else 0.45f
        homeBrowseBtn?.alpha = if (homeBrowseBtn?.isEnabled == true) 1f else 0.45f
        homeRemoteBtn?.alpha = if (homeRemoteBtn?.isEnabled == true) 1f else 0.45f
        homeInboxBtn?.alpha = if (homeInboxBtn?.isEnabled == true) 1f else 0.45f
        val (lc, lb) = g1LedgerTotals()
        homeLedgerText?.text = "已导入 $lc 项 · ${fmtSize(lb)}"
    }

    private fun refreshHomeNew() {
        if (busy || reconnecting || client?.sessionOpen != true) return
        homeScanClient = null
        autoScanNewIfNeeded()
    }

    private fun autoScanNewIfNeeded() {
        if (!homeVisible || busy || reconnecting) return
        val c = client ?: return
        if (!c.sessionOpen) return
        if (homeScanning) return
        val pendingQ = loadG1dQueue()
        if (pendingQ != null && pendingQ.index < pendingQ.items.size) return
        val ledgerCount = g1LedgerCount()
        if (homeScanClient === c && homeScanLedgerCount == ledgerCount) return
        homeScanning = true
        homeScanClient = c
        homeScanLedgerCount = ledgerCount
        runTask("核对新片") {
            try {
                val (folder, items) = scanLatestItems(c, Int.MAX_VALUE, false, setOf("JPEG", "NEF", "VIDEO"))
                val fresh = items.filter { !g1IsImported(it) }
                val jpegs = fresh.filter { it.kind() == "JPEG" }
                val nefs = fresh.filter { it.kind() == "NEF" }
                val videos = fresh.filter { it.kind() == "VIDEO" }
                homeJpegNew = jpegs.size
                homeJpegNewBytes = jpegs.sumOf { it.compressedSize }
                homeNefNew = nefs.size
                homeVideoNew = videos.size
                homeVideoNewBytes = videos.sumOf { it.compressedSize }
                homeNewHandles = fresh.map { it.handle }.toSet()
                homeScanItems = items
                appendLog("首页核对新片：JPEG ${jpegs.size} 张（${fmtSize(homeJpegNewBytes)}）/ NEF ${nefs.size} 张 / 视频 ${videos.size} 个；文件夹 ${folder.handles.size} 项；缓存 ${items.size} 项；账本 ${ledgerCount} 条")
            } catch (t: Throwable) {
                throw t
            } finally {
                homeScanning = false
                runOnUiThread { updateControls() }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Selection page (v0.4 first slice): browse cached scan, filter, multi-select.
    // ---------------------------------------------------------------------

    private fun buildBrowseUi(): LinearLayout {
        val ink = Color.parseColor("#101113")
        val muted = Color.parseColor("#77766F")
        val paper = Color.parseColor("#F5F2EA")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            visibility = View.GONE
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(homeLinkButton("← 返回") { switchUi(true) })
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        browseStatusText = TextView(this).apply {
            text = "● 未连接"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(muted)
        }
        topRow.addView(browseStatusText)
        header.addView(topRow)
        header.addView(TextView(this).apply {
            text = "选片"
            textSize = 27f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            setPadding(0, dp(6), 0, 0)
        })
        browseSummary = TextView(this).apply {
            text = "相机里 0 项 · 新片 0 项"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(4), 0, dp(4))
        }
        header.addView(browseSummary)
        root.addView(header)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in listOf("new" to "新片", "all" to "全部", "photo" to "照片", "video" to "视频", "raw" to "RAW")) {
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(13), dp(7), dp(13), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(8) }
                setOnClickListener { applyBrowseFilter(key) }
            }
            browseChips[key] = chip
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        root.addView(chipScroll)

        val listScroll = ScrollView(this).apply { isFillViewport = true }
        browseGridScroll = listScroll
        browseGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(8))
        }
        listScroll.addView(browseGrid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 0)
            setPadding(dp(16), dp(10), dp(16), dp(12))
        }
        browseSelText = TextView(this).apply {
            text = "已选 0 项"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            setPadding(0, 0, 0, dp(2))
        }
        bottom.addView(browseSelText)
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        browseMoreBtn = homeSecondaryButton("加载更多") { loadMoreBrowse() }
        browseMoreBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
        btnRow.addView(browseMoreBtn)
        browseRecvBtn = homePrimaryButton("接收所选") { receiveBrowseSelection() }
        browseRecvBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.7f)
        btnRow.addView(browseRecvBtn)
        bottom.addView(btnRow)
        root.addView(bottom)

        updateBrowseChips()
        return root
    }

    private fun updateBrowseChips() {
        for ((key, chip) in browseChips) {
            val selected = key == browseFilter
            chip.background = roundedBg(if (selected) "#101113" else "#ECE7DC", 14)
            chip.setTextColor(Color.parseColor(if (selected) "#FFFDF8" else "#4D5545"))
        }
    }

    private fun browseFilteredItems(): List<ObjectInfo> {
        val all = homeScanItems
        return when (browseFilter) {
            "new" -> all.filter { it.handle in homeNewHandles }
            "photo" -> all.filter { it.kind() == "JPEG" || it.kind() == "NEF" }
            "video" -> all.filter { it.kind() == "VIDEO" }
            "raw" -> all.filter { it.kind() == "NEF" }
            else -> all
        }
    }

    private fun applyBrowseFilter(key: String) {
        if (busy) return
        browseFilter = key
        browseShowCount = 60
        updateBrowseChips()
        rebuildBrowseList()
    }

    private fun rebuildBrowseList() {
        browseFiltered = browseFilteredItems()
        browseGrid.removeAllViews()
        browseCellRoots.clear()
        browseCellBadges.clear()
        browseImageViews.clear()
        val shown = browseFiltered.take(browseShowCount)
        var i = 0
        while (i < shown.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(6) }
            }
            var added = 0
            while (added < 3 && i < shown.size) {
                val cell = buildBrowseCell(shown[i])
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (added < 2) rightMargin = dp(6)
                })
                added++
                i++
            }
            while (added < 3) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                added++
            }
            browseGrid.addView(row)
        }
        if (browseFiltered.size > shown.size) {
            browseMoreBtn.visibility = View.VISIBLE
            browseMoreBtn.text = "更多（${browseFiltered.size - shown.size} 项）"
            browseMoreBtn.isEnabled = true
        } else {
            browseMoreBtn.visibility = View.GONE
        }
        startBrowseThumbLoader(shown)
        refreshBrowseUi()
    }

    private fun buildBrowseCell(info: ObjectInfo): LinearLayout {
        val handle = info.handle
        val selected = handle in browseSelected
        val isNew = handle in homeNewHandles
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(7))
            background = roundedBg(if (selected) "#F4F8DF" else "#FFFDF8", 16, if (selected) "#8FA51F" else "#E6E0D2")
            isClickable = isNew
            if (isNew) setOnClickListener { toggleBrowseSelection(info) }
        }
        browseCellRoots[handle] = cell
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val kind = info.kind()
        val (tag, tagBg, tagFg) = when (kind) {
            "JPEG" -> Triple("JPG", "#DDFB67", "#101113")
            "NEF" -> Triple("NEF", "#E9D7A8", "#4D3A12")
            "VIDEO" -> Triple("▶", "#2B2E2A", "#FFFDF8")
            else -> Triple("?", "#ECE7DC", "#4D5545")
        }
        top.addView(TextView(this).apply {
            text = tag
            textSize = 9f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(tagFg))
            background = roundedBg(tagBg, 6)
            setPadding(dp(5), dp(2), dp(5), dp(2))
        })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val selBadge = TextView(this).apply {
            text = if (selected) "●" else "○"
            textSize = 16f
            setTextColor(Color.parseColor(if (selected) "#3E4D2A" else "#9B988E"))
            visibility = if (isNew) View.VISIBLE else View.GONE
        }
        browseCellBadges[handle] = selBadge
        top.addView(selBadge)
        cell.addView(top)

        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor(if (kind == "VIDEO") "#2B2E2A" else "#ECE7DC"))
            contentDescription = info.filename
        }
        browseImageViews[handle] = iv
        cell.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(88)).apply { topMargin = dp(4) })
        browseThumbs[handle]?.let { iv.setImageBitmap(it) }

        cell.addView(TextView(this).apply {
            text = info.filename
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, 0)
        })
        val stateTag = if (handle in homeNewHandles) "新" else "已导入"
        cell.addView(TextView(this).apply {
            text = "${fmtSize(info.compressedSize)} · $stateTag"
            textSize = 9.5f
            setTextColor(Color.parseColor(if (handle in homeNewHandles) "#4D6B24" else "#77766F"))
            maxLines = 1
            setPadding(0, dp(1), 0, 0)
        })
        return cell
    }

    private fun toggleBrowseSelection(info: ObjectInfo) {
        if (busy) return
        if (info.handle !in homeNewHandles) return
        if (browseSelected.contains(info.handle)) browseSelected.remove(info.handle) else browseSelected.add(info.handle)
        updateBrowseCell(info.handle)
        refreshBrowseUi()
    }

    private fun updateBrowseCell(handle: Long) {
        val selected = handle in browseSelected
        browseCellRoots[handle]?.background = roundedBg(
            if (selected) "#F4F8DF" else "#FFFDF8", 16, if (selected) "#8FA51F" else "#E6E0D2",
        )
        val badge = browseCellBadges[handle]
        badge?.text = if (selected) "●" else "○"
        badge?.setTextColor(Color.parseColor(if (selected) "#3E4D2A" else "#9B988E"))
    }

    private fun startBrowseThumbLoader(shown: List<ObjectInfo>) {
        val gen = ++browseThumbGeneration
        val c = client ?: return
        val pending = shown.filter { it.kind() != "VIDEO" && !browseThumbs.containsKey(it.handle) }
        if (pending.isEmpty()) return
        Thread({
            for (info in pending) {
                if (browseThumbGeneration != gen) break
                try {
                    val bytes = c.getThumb(info.handle)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                    if (browseThumbGeneration != gen) break
                    browseThumbs[info.handle] = bmp
                    runOnUiThread {
                        if (browseThumbGeneration == gen) browseImageViews[info.handle]?.setImageBitmap(bmp)
                    }
                } catch (t: Throwable) {
                    // A missing/unsupported thumbnail must not break selection.
                }
            }
        }, "nl-thumbs").start()
    }

    private fun refreshBrowseUi() {
        if (!browseVisible) return
        val connected = client?.sessionOpen == true
        browseStatusText?.text = when {
            reconnecting -> "● 重连中"
            connected -> "● 已连接"
            else -> "● 未连接"
        }
        browseStatusText?.setTextColor(Color.parseColor(when {
            reconnecting -> "#8A5A13"
            connected -> "#4D6B24"
            else -> "#77766F"
        }))
        browseSummary?.text = "相机里 ${homeScanItems.size} 项 · 新片 ${homeNewHandles.size} 项 · 当前 ${browseFiltered.size} 项"
        val selectedItems = homeScanItems.filter { it.handle in browseSelected }
        val selBytes = selectedItems.sumOf { it.compressedSize }
        val videoCount = selectedItems.count { it.kind() == "VIDEO" }
        browseSelText?.text = if (selectedItems.isEmpty()) "已选 0 项"
        else "已选 ${selectedItems.size} 项 · ${fmtSize(selBytes)}${if (videoCount > 0) " · 含视频 $videoCount 个" else ""}"
        val recvEnabled = connected && !busy && selectedItems.isNotEmpty()
        browseRecvBtn?.isEnabled = recvEnabled
        browseRecvBtn?.alpha = if (recvEnabled) 1f else 0.38f
        browseRecvBtn?.text = if (selectedItems.isEmpty()) "接收所选" else "接收所选（${selectedItems.size} 项）"
        browseMoreBtn?.isEnabled = !busy
        browseMoreBtn?.alpha = if (!busy) 1f else 0.5f
    }

    private fun loadMoreBrowse() {
        if (busy) return
        browseShowCount += 60
        rebuildBrowseList()
    }

    private fun openBrowsePage() {
        if (busy || reconnecting || client?.sessionOpen != true) return
        if (homeScanItems.isEmpty()) {
            refreshHomeNew()
            return
        }
        browseSelected.clear()
        browseFilter = "new"
        browseShowCount = 60
        homeVisible = false
        homeRoot.visibility = View.GONE
        debugRoot.visibility = View.GONE
        browseRoot.visibility = View.VISIBLE
        browseVisible = true
        updateBrowseChips()
        rebuildBrowseList()
        browseGridScroll?.scrollTo(0, 0)
    }

    private fun receiveBrowseSelection() {
        if (busy || client?.sessionOpen != true) return
        val selected = homeScanItems.filter { it.handle in browseSelected }
        if (selected.isEmpty()) return
        val videoItems = selected.filter { it.kind() == "VIDEO" }
        if (videoItems.isEmpty()) {
            startSelectedQueue(selected)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("接收所选视频？")
            .setMessage("所选包含 ${videoItems.size} 个视频，共 ${fmtSize(videoItems.sumOf { it.compressedSize })}。\n视频文件较大、传输耗时较长；确认接收？")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认接收") { _, _ -> startSelectedQueue(selected) }
            .show()
    }

    private fun startSelectedQueue(items: List<ObjectInfo>) {
        if (busy || client?.sessionOpen != true) return
        val previous = loadG1dQueue()
        if (previous != null && previous.index < previous.items.size) {
            appendLog("选片页：已有未完成队列 ${previous.index}/${previous.items.size}，请先在首页继续")
            switchUi(true)
            return
        }
        val qItems = items.map { G1dItem(it.handle, it.compressedSize, it.filename, it.kind()) }
        if (qItems.isEmpty()) return
        clearG1dStateFiles()
        saveG1dQueue(qItems, 0)
        browseSelected.clear()
        appendLog("选片页：建立队列 ${qItems.size} 项 / ${qItems.sumOf { it.size }} bytes；开始接收")
        switchUi(true)
        runG1dCollect(0, setOf("JPEG"), "所选")
    }

    @Deprecated("Back closes the browse/debug overlay first")
    override fun onBackPressed() {
        when {
            remoteVisible -> switchUi(true)
            inboxVisible -> switchUi(true)
            settingsVisible -> switchUi(true)
            browseVisible -> switchUi(true)
            !homeVisible -> switchUi(true)
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------------
    // Remote capture page (v0.5 first slice): live view + shutter + exposure readout.
    // ---------------------------------------------------------------------

    private fun buildRemoteUi(): LinearLayout {
        val paper = "#F5F2EA"
        val muted = "#A7AA9F"
        val ink = "#101113"
        val signal = "#DDFB67"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(ink))
            visibility = View.GONE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(homeLinkButton("← 返回", paper) { switchUi(true) })
        top.addView(TextView(this).apply {
            text = "遥控拍摄"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(paper))
            setPadding(dp(6), 0, 0, 0)
        })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(TextView(this).apply {
            text = "Z 30"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(signal))
        })
        header.addView(top)
        remoteStatusText = TextView(this).apply {
            text = "准备取景…"
            textSize = 13f
            setTextColor(Color.parseColor("#C9CCBF"))
            maxLines = 3
            setPadding(0, dp(5), 0, 0)
        }
        header.addView(remoteStatusText)
        root.addView(header)

        val previewWrap = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        remoteImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "遥控取景画面"
        }
        previewWrap.addView(remoteImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        remotePreviewHint = TextView(this).apply {
            text = "正在启动取景…"
            textSize = 14f
            setTextColor(Color.parseColor("#C9CCBF"))
            gravity = Gravity.CENTER
        }
        previewWrap.addView(remotePreviewHint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(previewWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(290)))

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        remoteExposureText = TextView(this).apply {
            text = "ISO — · 快门 — · 光圈 — · EV —"
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(paper))
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        info.addView(remoteExposureText)
        remoteLiveInfo = TextView(this).apply {
            text = "等待第一帧…"
            textSize = 11f
            setTextColor(Color.parseColor(muted))
            setPadding(0, dp(4), 0, 0)
        }
        info.addView(remoteLiveInfo)
        root.addView(info)

        val shutterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        remoteShutterBtn = Button(this).apply {
            text = "拍照"
            isAllCaps = false
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
            background = roundedBg(signal, 46)
            setPadding(0, 0, 0, 0)
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
            setOnClickListener { remoteShutter() }
        }
        shutterRow.addView(remoteShutterBtn)
        root.addView(shutterRow)
        root.addView(TextView(this).apply {
            text = "拍照会先停止取景，写卡完成后自动恢复取景。"
            textSize = 11f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        })

        val retryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        remoteRetryBtn = Button(this).apply {
            text = "重新取景"
            isAllCaps = false
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(paper))
            background = roundedBg("#2B2E2A", 16)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            visibility = View.GONE
            setOnClickListener { if (!busy && client?.sessionOpen == true) startRemoteSession() }
        }
        retryRow.addView(remoteRetryBtn)
        root.addView(retryRow)

        root.addView(TextView(this).apply {
            text = "相机需在 P/A/S/M 照片模式。本页显示真实曝光读数；EV / ISO / 快门 / 光圈的调整仍在调试页。"
            textSize = 11.5f
            setTextColor(Color.parseColor(muted))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(dp(20), dp(14), dp(20), dp(16))
        })
        return root
    }

    private fun openRemotePage() {
        if (busy || reconnecting || client?.sessionOpen != true) return
        val q = loadG1dQueue()
        if (q != null && q.index < q.items.size) return
        homeVisible = false
        browseVisible = false
        browseRoot.visibility = View.GONE
        homeRoot.visibility = View.GONE
        debugRoot.visibility = View.GONE
        remoteRoot.visibility = View.VISIBLE
        remoteVisible = true
        remoteLiveWanted = false
        remotePendingCapture = false
        remoteAutoResumeLive = false
        remoteExposureText?.text = "ISO — · 快门 — · 光圈 — · EV —"
        remoteLiveInfo?.text = "启动取景…"
        remotePreviewHint?.visibility = View.VISIBLE
        remotePreviewHint?.text = "正在启动取景…"
        remoteStatusText?.text = "正在启动取景（首次约 2–10 秒）…"
        remoteImage?.setImageDrawable(null)
        updateControls()
        startRemoteSession()
    }

    private fun refreshRemoteControls() {
        if (!remoteVisible) return
        val connected = client?.sessionOpen == true
        val canShoot = connected && (remoteLiveWanted || (!busy && !remotePendingCapture))
        remoteShutterBtn?.isEnabled = canShoot
        remoteShutterBtn?.alpha = if (canShoot) 1f else 0.4f
        remoteRetryBtn?.visibility = if (!busy) View.VISIBLE else View.GONE
        remoteRetryBtn?.isEnabled = connected && !busy
        if (reconnecting) remoteStatusText?.text = "连接断开，正在自动重连…"
        if (!connected && !reconnecting) {
            remotePreviewHint?.visibility = View.VISIBLE
            remotePreviewHint?.text = "连接已断开"
        }
    }

    private fun startRemoteSession() {
        if (!remoteVisible || busy || reconnecting) return
        val c = client ?: return
        if (!c.sessionOpen) return
        remoteLiveWanted = true
        remotePendingCapture = false
        runTask("遥控取景") {
            try {
                // Exposure readout first; then one live loop until the user shoots/leaves.
                try {
                    val parts = ArrayList<String>()
                    for ((code, label) in listOf(0x500F to "ISO", 0x500D to "快门", 0x5007 to "光圈")) {
                        try {
                            val desc = c.getDevicePropDesc(code)
                            val value = decodePtpInt(c.getDevicePropValueRaw(code), desc.dataType)
                            parts.add(formatExposureValue(code, value))
                        } catch (e: Exception) {
                            // An unsupported readout must not prevent live view.
                        }
                    }
                    val evDesc = c.getDevicePropDesc(0x5010)
                    val ev = decodePtpInt(c.getDevicePropValueRaw(0x5010), evDesc.dataType)
                    val summary = (if (parts.isEmpty()) "" else parts.joinToString(" · ") + " · ") + "EV %+.2f".format(Locale.US, ev / 1000.0)
                    runOnUiThread { if (remoteVisible) remoteExposureText?.text = summary }
                } catch (e: Exception) {
                    runOnUiThread { if (remoteVisible) remoteExposureText?.text = "曝光读数不可用：${e.message ?: e.javaClass.simpleName}" }
                }
                if (!remoteLiveWanted || !remoteVisible) return@runTask
                runOnUiThread {
                    if (remoteVisible) {
                        remotePreviewHint?.visibility = View.VISIBLE
                        remotePreviewHint?.text = "正在启动取景…"
                        remoteLiveInfo?.text = "启动取景…"
                    }
                }
                appendLog("遥控取景：StartLiveView（相机需在 P/A/S/M 照片模式）")
                c.startLiveView()
                setStatus("取景中…")
                var frameCount = 0
                val t0 = System.nanoTime()
                var lastInfoAt = 0L
                while (remoteLiveWanted && remoteVisible && c.liveViewActive) {
                    val jpeg = c.getLiveViewFrame()
                    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: continue
                    frameCount++
                    val now = System.nanoTime()
                    runOnUiThread {
                        if (remoteVisible) {
                            remoteImage?.setImageBitmap(bmp)
                            remotePreviewHint?.visibility = View.GONE
                        }
                    }
                    if (now - lastInfoAt >= 500_000_000L) {
                        lastInfoAt = now
                        val sec = (now - t0) / 1e9
                        val fps = if (sec > 0) frameCount / sec else 0.0
                        val info = "${bmp.width}×${bmp.height} · 帧 $frameCount · ${"%.1f".format(Locale.US, fps)} fps"
                        runOnUiThread { if (remoteVisible) remoteLiveInfo?.text = info }
                    }
                }
                runOnUiThread { if (remoteVisible) remoteLiveInfo?.text = "取景已停止 · 帧 $frameCount" }
            } finally {
                remoteLiveWanted = false
                runCatching { if (c.liveViewActive) c.stopLiveView() }
            }
        }
    }

    private fun remoteShutter() {
        if (!remoteVisible) return
        if (busy) {
            if (remoteLiveWanted) {
                remotePendingCapture = true
                remoteLiveWanted = false
                remoteStatusText?.text = "正在停止取景并拍照…"
                appendLog("遥控：停止取景并拍照")
            }
            return
        }
        if (client?.sessionOpen != true) return
        remoteAutoResumeLive = true
        g2SdramCheck.isChecked = false
        remoteStatusText?.text = "已按快门，等待相机写卡…"
        runG2Capture()
    }

    // ---------------------------------------------------------------------
    // Inbox / recent receives page (v0.6 first slice)
    // ---------------------------------------------------------------------

    private fun inboxKey(e: G1HistoryEntry): String = "${e.ts}|${e.uri}|${e.filename}"

    private fun buildInboxUi(): LinearLayout {
        val ink = Color.parseColor("#101113")
        val muted = Color.parseColor("#77766F")
        val paper = Color.parseColor("#F5F2EA")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            visibility = View.GONE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(homeLinkButton("← 返回") { switchUi(true) })
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(TextView(this).apply {
            text = "本地记录"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(muted)
        })
        header.addView(topRow)
        header.addView(TextView(this).apply {
            text = "收件箱"
            textSize = 27f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            setPadding(0, dp(6), 0, 0)
        })
        header.addView(TextView(this).apply {
            text = "最近接收 · 最新在前 · 点按打开，右侧分享"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(4), 0, dp(2))
        })
        inboxSummary = TextView(this).apply {
            text = "已记录 0 项"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(4))
        }
        header.addView(inboxSummary)
        root.addView(header)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in listOf("all" to "全部", "photo" to "照片", "raw" to "RAW", "video" to "视频")) {
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(13), dp(7), dp(13), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(8) }
                setOnClickListener { applyInboxFilter(key) }
            }
            inboxChips[key] = chip
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        root.addView(chipScroll)

        val listScroll = ScrollView(this).apply { isFillViewport = true }
        inboxListScroll = listScroll
        inboxList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(8))
        }
        inboxEmpty = TextView(this).apply {
            text = "还没有接收记录。\n回到相机页连接并收新片后，这里会按时间列出。"
            textSize = 13f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(dp(16), dp(60), dp(16), dp(60))
        }
        inboxList.addView(inboxEmpty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        listScroll.addView(inboxList, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 0)
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        inboxMoreBtn = homeSecondaryButton("更多") { loadMoreInbox() }
        inboxMoreBtn.visibility = View.GONE
        bottom.addView(inboxMoreBtn)
        root.addView(bottom)
        updateInboxChips()
        return root
    }

    private fun updateInboxChips() {
        for ((key, chip) in inboxChips) {
            val selected = key == inboxFilter
            chip.background = roundedBg(if (selected) "#101113" else "#ECE7DC", 14)
            chip.setTextColor(Color.parseColor(if (selected) "#FFFDF8" else "#4D5545"))
        }
    }

    private fun inboxFilteredItems(): List<G1HistoryEntry> = when (inboxFilter) {
        "photo" -> inboxAll.filter { it.kind == "JPEG" || it.kind == "NEF" }
        "raw" -> inboxAll.filter { it.kind == "NEF" }
        "video" -> inboxAll.filter { it.kind == "VIDEO" }
        else -> inboxAll
    }

    private fun applyInboxFilter(key: String) {
        if (busy) return
        inboxFilter = key
        inboxShowCount = 40
        updateInboxChips()
        rebuildInboxList()
    }

    private fun rebuildInboxList() {
        inboxFiltered = inboxFilteredItems()
        inboxThumbGeneration++
        inboxImageViews.clear()
        inboxList.removeAllViews()
        if (inboxFiltered.isEmpty()) {
            inboxList.addView(inboxEmpty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            refreshInboxUi()
            return
        }
        val shown = inboxFiltered.take(inboxShowCount)
        for (e in shown) inboxList.addView(buildInboxRow(e))
        startInboxThumbLoader(shown)
        refreshInboxUi()
    }

    private fun buildInboxRow(e: G1HistoryEntry): LinearLayout {
        val key = inboxKey(e)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBg("#FFFDF8", 18, "#E6E0D2")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
            isClickable = true
            setOnClickListener { openHistoryItem(e) }
        }
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(62), dp(62))
            background = roundedBg(when (e.kind) { "VIDEO" -> "#2B2E2A"; "NEF" -> "#E9D7A8"; else -> "#ECE7DC" }, 12)
        }
        if (e.kind == "NEF" || !e.uri.startsWith("content://")) {
            frame.addView(TextView(this).apply {
                text = when (e.kind) { "NEF" -> "NEF"; "VIDEO" -> "▶"; "JPEG" -> "JPG"; else -> "?" }
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (e.kind == "VIDEO") "#FFFDF8" else "#4D3A12"))
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = e.filename
            }
            inboxImageViews[key] = iv
            frame.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            inboxThumbs[key]?.let { iv.setImageBitmap(it) }
        }
        row.addView(frame)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = e.filename
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        textCol.addView(TextView(this).apply {
            text = "${fmtSize(e.size)} · ${e.kind} · ${inboxDestination(e.kind)}"
            textSize = 11f
            setTextColor(Color.parseColor("#77766F"))
            setPadding(0, dp(3), 0, 0)
        })
        textCol.addView(TextView(this).apply {
            text = formatHistoryTime(e.ts)
            textSize = 11f
            setTextColor(Color.parseColor("#77766F"))
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(textCol)

        val shareBtn = Button(this).apply {
            text = "分享"
            isAllCaps = false
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            background = roundedBg("#ECE7DC", 12)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnClickListener { shareHistoryItem(e) }
        }
        row.addView(shareBtn)
        return row
    }

    private fun inboxDestination(kind: String): String = when (kind) {
        "NEF" -> "App 收件箱"
        "VIDEO" -> "Movies"
        else -> "系统相册"
    }

    private fun formatHistoryTime(ts: Long): String =
        if (ts <= 0) "此前导入" else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

    private fun startInboxThumbLoader(shown: List<G1HistoryEntry>) {
        val gen = ++inboxThumbGeneration
        val pending = shown.filter { it.kind != "NEF" && it.uri.startsWith("content://") && !inboxThumbs.containsKey(inboxKey(it)) }
        if (pending.isEmpty()) return
        Thread({
            for (e in pending) {
                if (inboxThumbGeneration != gen) break
                try {
                    val bmp = contentResolver.loadThumbnail(Uri.parse(e.uri), Size(160, 120), null)
                    if (inboxThumbGeneration != gen) break
                    inboxThumbs[inboxKey(e)] = bmp
                    runOnUiThread {
                        if (inboxThumbGeneration == gen) inboxImageViews[inboxKey(e)]?.setImageBitmap(bmp)
                    }
                } catch (t: Throwable) {
                    // Missing/deleted media or a provider refusing thumbs: keep the placeholder.
                }
            }
        }, "nl-inbox-thumbs").start()
    }

    private fun refreshInboxUi() {
        if (!inboxVisible) return
        inboxSummary?.text = "已记录 ${inboxAll.size} 项 · 当前 ${inboxFiltered.size} 项"
        val remaining = inboxFiltered.size - inboxShowCount
        if (remaining > 0) {
            inboxMoreBtn.visibility = View.VISIBLE
            inboxMoreBtn.text = "更多（$remaining 项）"
            inboxMoreBtn.isEnabled = !busy
            inboxMoreBtn.alpha = if (!busy) 1f else 0.5f
        } else {
            inboxMoreBtn.visibility = View.GONE
        }
    }

    private fun loadMoreInbox() {
        if (busy) return
        inboxShowCount += 40
        rebuildInboxList()
    }

    private fun openInboxPage() {
        if (busy) return
        syncHistoryWithLedger()
        inboxAll.clear()
        inboxAll.addAll(readG1History())
        inboxFilter = "all"
        inboxShowCount = 40
        homeVisible = false
        browseVisible = false
        homeRoot.visibility = View.GONE
        browseRoot.visibility = View.GONE
        debugRoot.visibility = View.GONE
        remoteRoot.visibility = View.GONE
        inboxRoot.visibility = View.VISIBLE
        inboxVisible = true
        updateInboxChips()
        rebuildInboxList()
        inboxListScroll?.scrollTo(0, 0)
    }

    /** Provider URI with real filename/size metadata; works for JPEG/NEF/video. */
    private fun inboxShareUri(e: G1HistoryEntry): Uri =
        Uri.Builder().scheme("content").authority(InboxProvider.AUTHORITY)
            .appendPath("item").appendPath(e.ts.toString()).appendPath(e.filename).build()

    /** Opening keeps the native MediaStore URI for JPEG/VIDEO; NEF stays on the provider. */
    private fun inboxViewUri(e: G1HistoryEntry): Uri =
        if (e.uri.startsWith("content://")) Uri.parse(e.uri) else inboxShareUri(e)

    private fun inboxMime(e: G1HistoryEntry): String = when (e.kind) {
        "JPEG" -> "image/jpeg"
        "NEF" -> "image/x-nikon-nef"
        "VIDEO" -> if (e.filename.substringAfterLast('.', "").equals("mp4", ignoreCase = true)) "video/mp4" else "video/quicktime"
        else -> "*/*"
    }

    private fun shareHistoryItem(e: G1HistoryEntry) {
        val uri = inboxShareUri(e)
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = inboxMime(e)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, e.filename)
                putExtra(Intent.EXTRA_TITLE, e.filename)
                clipData = ClipData.newUri(contentResolver, e.filename, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // MIUI's chooser preview reads the URI under its own grant; add the
            // grant + ClipData to the chooser too, not only to the target intent.
            val chooser = Intent.createChooser(send, "分享 ${e.filename}").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = send.clipData
            }
            startActivity(chooser)
        } catch (t: Throwable) {
            Toast.makeText(this, "分享失败：${t.message ?: t.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openHistoryItem(e: G1HistoryEntry) {
        val uri = inboxViewUri(e)
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, inboxMime(e))
                clipData = ClipData.newUri(contentResolver, e.filename, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "没有能打开 ${e.filename} 的应用", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------------
    // Settings page (v0.7 first slice): connection help, storage, about.
    // ---------------------------------------------------------------------

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }

    private fun buildSettingsUi(): LinearLayout {
        val ink = Color.parseColor("#101113")
        val muted = Color.parseColor("#77766F")
        val paper = Color.parseColor("#F5F2EA")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            visibility = View.GONE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(homeLinkButton("← 返回") { switchUi(true) })
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(TextView(this).apply {
            text = "本地 · 无账号"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(muted)
        })
        header.addView(topRow)
        header.addView(TextView(this).apply {
            text = "设置"
            textSize = 27f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            setPadding(0, dp(6), 0, 0)
        })
        header.addView(TextView(this).apply {
            text = "连接帮助、存储与关于"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(4), 0, dp(6))
        })
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(24))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun card(): LinearLayout = homeCard().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        fun small(text: String, color: String = "#4D5545"): TextView = TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(Color.parseColor(color))
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        fun eyebrow2(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 11f
            letterSpacing = 0.12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, 0, 0, dp(4))
        }

        // Connection card
        val connCard = card()
        connCard.addView(eyebrow2("连接"))
        settingsStatusText = TextView(this).apply {
            text = "未连接"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
        }
        connCard.addView(settingsStatusText)
        connCard.addView(small("回片通过相机自带 Wi‑Fi 直连。相机热点通常没有互联网，手机提示“无网络”属正常。").apply { setPadding(0, dp(6), 0, dp(4)) })
        connCard.addView(small(
            "1  相机开机 → 打开 Wi‑Fi 连接（AP 模式）\n" +
            "2  手机系统 Wi‑Fi 选择相机热点（SSID / 密码见相机屏幕）\n" +
            "3  回到首页点“连接 Z 30”；刚连上时若显示“正在等待相机 Wi‑Fi…”，等几秒即可\n" +
            "4  连接后首页会自动核对新片；断线后最多等 120 秒自动重连（路径 A，自动续 G1d 队列）",
        ).apply { setPadding(0, dp(8), 0, dp(4)) })
        connCard.addView(small("路径 B（App 内申请热点）、NEF / 视频、G2 调试与门槛工具在调试页。", "#77766F").apply { setPadding(0, dp(4), 0, dp(2)) })
        col.addView(connCard)

        // Storage card
        val storeCard = card()
        storeCard.addView(eyebrow2("存储"))
        settingsStorageText = TextView(this).apply {
            text = "已导入 0 项"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
        }
        storeCard.addView(settingsStorageText)
        settingsCountsText = TextView(this).apply {
            text = "JPEG 0 · NEF 0 · 视频 0"
            textSize = 13f
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, dp(5), 0, 0)
        }
        storeCard.addView(settingsCountsText)
        settingsStorageDetail = TextView(this).apply {
            text = "App 可用空间 —"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(3), 0, 0)
        }
        storeCard.addView(settingsStorageDetail)
        storeCard.addView(small("JPEG → 系统相册 Pictures/NikonLink；NEF → App 收件箱；视频 → Movies/NikonLink。\n清理 App 数据/卸载会删除 App 收件箱里的 NEF；系统相册里的原片由系统相册管理。").apply { setPadding(0, dp(8), 0, 0) })
        col.addView(storeCard)

        // About card
        val aboutCard = card()
        aboutCard.addView(eyebrow2("关于"))
        aboutCard.addView(TextView(this).apply {
            text = "回片 个人自用版"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
        })
        aboutCard.addView(small("版本 ${appVersionName()} · 本地直连 · 无账号 · 无云端 · 不收集数据。传输记录与接收历史只保存在本机。").apply { setPadding(0, dp(6), 0, 0) })
        aboutCard.addView(small("调试 / 门槛工具仍在调试页；正式错误态、清理与通知仍在继续完善。", "#77766F").apply { setPadding(0, dp(4), 0, 0) })
        aboutCard.addView(homeSecondaryButton("打开调试页 →") { switchUi(false) })
        col.addView(aboutCard)

        col.addView(TextView(this).apply {
            text = "回片 · 个人自用版"
            textSize = 11f
            setTextColor(muted)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        })
        return root
    }

    private fun refreshSettingsUi() {
        if (!settingsVisible) return
        val c = client
        val connected = c?.sessionOpen == true
        settingsStatusText?.text = when {
            reconnecting -> "正在重连…"
            connected -> "已连接 · ${c?.cameraName?.takeIf { it.isNotBlank() } ?: "Z 30"}"
            busy && client == null -> "正在连接…"
            else -> "未连接"
        }
        val (lc, lb) = g1LedgerTotals()
        settingsStorageText?.text = "已导入 $lc 项 · ${fmtSize(lb)}"
        val hist = readG1History()
        val jpg = hist.count { it.kind == "JPEG" }
        val nef = hist.count { it.kind == "NEF" }
        val video = hist.count { it.kind == "VIDEO" }
        settingsCountsText?.text = "JPEG $jpg · NEF $nef · 视频 $video · 历史 ${hist.size} 条"
        val inboxN = File(filesDir, "inbox").listFiles()?.count { it.isFile } ?: 0
        settingsStorageDetail?.text = "App 可用空间 ${fmtSize(filesDir.usableSpace)} · 收件箱 NEF $inboxN 个"
    }

    private fun openSettingsPage() {
        if (!busy) syncHistoryWithLedger()
        homeVisible = false
        browseVisible = false
        inboxVisible = false
        homeRoot.visibility = View.GONE
        browseRoot.visibility = View.GONE
        remoteRoot.visibility = View.GONE
        inboxRoot.visibility = View.GONE
        debugRoot.visibility = View.GONE
        settingsRoot.visibility = View.VISIBLE
        settingsVisible = true
        refreshSettingsUi()
    }

    // ---------------------------------------------------------------------
    // G1d quick speed benchmark (debug page): one JPEG, several read strategies.
    // Writes only a temp file; never touches album, inbox, ledger or queue.
    // ---------------------------------------------------------------------

    private data class SpeedVariant(val label: String, val chunk: Int, val fsync: Boolean, val whole: Boolean)

    private fun runG1dSpeedTest() {
        val c = client
        if (c == null || !c.sessionOpen || busy) {
            appendLog("G1 速度基准需要先连接（①或②）。")
            return
        }
        runTask("G1 速度基准") {
            val tmp = File(filesDir, "g1_speedtest.part")
            try {
                val (folder, jpegs) = scanLatestJpegs(c, 12, false)
                val info = jpegs.filter { it.compressedSize in 5_000_000L..20_000_000L }.maxByOrNull { it.compressedSize }
                    ?: jpegs.firstOrNull()
                if (info == null) {
                    appendLog("G1 速度基准：相机里没找到可用 JPEG")
                    return@runTask
                }
                appendLog("G1 速度基准：${info.filename} ${info.compressedSize} bytes（handle=${info.handle}，文件夹 ${folder.handles.size} 项）→ 临时文件 ${tmp.name}；不写相册/账本/队列")
                val variants = listOf(
                    SpeedVariant("A 1MiB + 每块 fsync（旧 G1d 路径）", 1 shl 20, true, false),
                    SpeedVariant("B 1MiB 无逐块 fsync（收尾 sync）", 1 shl 20, false, false),
                    SpeedVariant("C 2MiB 无逐块 fsync", 2 shl 20, false, false),
                    SpeedVariant("D 4MiB 无逐块 fsync", 4 shl 20, false, false),
                    SpeedVariant("E GetObject 整文件（收尾 sync）", 0, false, true),
                    SpeedVariant("F 1MiB + 每块 fsync（复测 A，检查波动）", 1 shl 20, true, false),
                )
                for (v in variants) {
                    tmp.delete()
                    var shortReads = 0
                    var chunks = 0
                    var got = 0L
                    val t0 = System.nanoTime()
                    RandomAccessFile(tmp, "rw").use { raf ->
                        if (v.whole) {
                            val bytes = c.getObject(info.handle)
                            got = bytes.size.toLong()
                            chunks = 1
                            raf.write(bytes)
                            raf.fd.sync()
                            if (got != info.compressedSize) {
                                appendLog("G1 速度基准 ${v.label}：GetObject 返回 $got != 请求 ${info.compressedSize} bytes（数据不一致，仅记录速率）")
                            }
                        } else {
                            var off = 0L
                            while (off < info.compressedSize) {
                                val want = minOf(v.chunk.toLong(), info.compressedSize - off).toInt()
                                val chunk = c.getPartialObject(info.handle, off, want)
                                if (chunk.isEmpty()) throw PtpIpException("速度基准：offset=$off 返回空数据")
                                if (chunk.size > want) throw PtpIpException("速度基准：返回 ${chunk.size} > 请求 $want")
                                if (chunk.size < want) shortReads++
                                raf.seek(off)
                                raf.write(chunk)
                                off += chunk.size
                                got += chunk.size
                                chunks++
                                if (v.fsync) raf.fd.sync()
                            }
                            raf.fd.sync()
                        }
                    }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    val mib = got / 1048576.0
                    val rate = if (ms > 0) mib / (ms / 1000.0) else 0.0
                    appendLog("G1 速度基准 ${v.label}：$got bytes，${ms} ms，${"%.2f".format(Locale.US, rate)} MiB/s，chunks=$chunks${if (shortReads > 0) "，短读 $shortReads 次" else ""}" + if (chunks > 0) "，均块 ${"%.0f".format(Locale.US, ms.toDouble() / chunks)} ms" else "")
                }
                appendLog("G1 速度基准完成（同一文件连续测；受 Wi‑Fi 瞬时波动影响）。看 C/D/E 是否明显快于 A/B；若 B≈A 则 fsync 不是瓶颈。")
                setStatus("G1 速度基准完成，见日志")
            } finally {
                runCatching { tmp.delete() }
            }
        }
    }

    companion object {
        private const val TAG = "NikonLinkG0"
        private const val REQUEST_WIFI_PERMISSION = 4201
    }
}
