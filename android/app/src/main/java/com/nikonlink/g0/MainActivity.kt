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

    private lateinit var transferRoot: LinearLayout
    private var transferVisible = false
    private var transferContent: LinearLayout? = null
    private var transferListScroll: ScrollView? = null
    private var transferBottom: LinearLayout? = null
    private var transferCancelBtn: TextView? = null
    @Volatile private var g1dPauseRequested = false
    @Volatile private var g1dCancelRequested = false
    @Volatile private var g1dUserPaused = false
    @Volatile private var resumeQueueAfterConnect = false

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    // Formal home UI (first usable slice) layered over the debug page.
    private lateinit var debugRoot: ScrollView
    private lateinit var homeRoot: ScrollView
    private var homeVisible = true
    private lateinit var guideRoot: ScrollView
    private var guideVisible = false
    private var guideStatusText: TextView? = null
    private var guideConnectBtn: Button? = null
    private var guideHelpText: TextView? = null
    private var guideTargetText: TextView? = null
    private var guideTitle: TextView? = null
    private var guideSubtitle: TextView? = null
    private val guideStepTitles = ArrayList<TextView>()
    private val guideStepDescs = ArrayList<TextView>()
    private var guideModeAp: TextView? = null
    private var guideModeSta: TextView? = null
    private var guideMode = "ap"
    private var lastStaHost = ""
    private var lastStaPort = 15740
    private var homeModeText: TextView? = null
    private var homeTransportText: TextView? = null
    private var tabBar: LinearLayout? = null
    private var homeDisconnectLink: TextView? = null
    private var homeNewEyebrow: TextView? = null
    private var homeNewNote: TextView? = null
    private var homeBrowseLink: TextView? = null
    private var homeRemoteCard: View? = null
    private var homeBrowseCard: View? = null
    private var homeLastReceiveText: TextView? = null
    private var homeViewHistoryBtn: TextView? = null
    private var homeRefreshLink: TextView? = null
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
    private var homeSettingsBtn: View? = null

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
    private var inboxBanner: LinearLayout? = null
    private var inboxBannerTitle: TextView? = null
    private var inboxBannerSub: TextView? = null
    private var inboxSelText: TextView? = null
    private var inboxSelDetail: TextView? = null
    private var inboxShareBtn: Button? = null
    private var inboxManageBtn: TextView? = null
    private var inboxFootText: TextView? = null
    private val inboxSelected = LinkedHashSet<String>()
    private val inboxCardRoots = HashMap<String, LinearLayout>()
    private val inboxCardBadges = HashMap<String, TextView>()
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
    private var remoteShutterBtn: View? = null
    private var remoteRetryBtn: TextView? = null
    private var remoteConnBadge: TextView? = null
    private var remoteStateBadge: TextView? = null
    private var remoteDeviceText: TextView? = null
    private var remoteModeValue: TextView? = null
    private var remoteShutterValue: TextView? = null
    private var remoteApertureValue: TextView? = null
    private var remoteIsoValue: TextView? = null
    private var remoteEvValue: TextView? = null
    private var remoteWbValue: TextView? = null
    private var remoteLastThumb: ImageView? = null
    private var remoteLastThumbModified: Long = -1L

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
    private var browseSelectedTop: TextView? = null
    private var browseSelDetail: TextView? = null
    private var browseClearText: TextView? = null
    private var browseEntries: List<BrowseEntry> = emptyList()
    private val browseChips = HashMap<String, TextView>()
    private val browseCellRoots = HashMap<Long, View>()
    private val browseCellBadges = HashMap<Long, TextView>()
    private val browseImageViews = HashMap<Long, ImageView>()
    private val browseThumbs = ConcurrentHashMap<Long, Bitmap>()
    @Volatile private var browseThumbGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = FrameLayout(this)
        debugRoot = buildUi() as ScrollView
        homeRoot = buildHomeUi()
        guideRoot = buildGuideUi()
        browseRoot = buildBrowseUi()
        remoteRoot = buildRemoteUi()
        inboxRoot = buildInboxUi()
        settingsRoot = buildSettingsUi()
        transferRoot = buildTransferUi()
        tabBar = buildTabBar()
        container.addView(homeRoot)
        container.addView(browseRoot)
        container.addView(remoteRoot)
        container.addView(inboxRoot)
        container.addView(settingsRoot)
        container.addView(debugRoot)
        container.addView(transferRoot)
        container.addView(guideRoot)
        container.addView(tabBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ))
        loadConnSettings()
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
                remoteStatusText?.text = message
                if (guideVisible) refreshGuideUi()
            }
        }
    }

    private fun updateControls() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (guideVisible && client?.sessionOpen == true) {
                showTab("camera")
                return@runOnUiThread
            }
            if (homeVisible && client?.sessionOpen != true && !busy && !reconnecting && !pendingAutoReconnect && networkCallback == null) {
                showTab("camera")
                return@runOnUiThread
            }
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
            tabBar?.visibility = if (homeVisible) View.VISIBLE else View.GONE
            refreshHomeUi()
            if (guideVisible) refreshGuideUi()
            if (transferVisible) refreshTransferUi()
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
                val resumeQueue = resumeQueueAfterConnect && client?.sessionOpen == true
                resumeQueueAfterConnect = false
                if (transferLock) releaseTransferWifiLock()
                busy = false
                updateControls()
                maybeStartAutoReconnect()
                if (resumeQueue) {
                    val q = loadG1dQueue()
                    if (q != null && q.index < q.items.size) runOnUiThread { if (!busy) runG1dCollect(30) }
                }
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
        val rawHost = hostInput.text.toString().trim().ifBlank { "192.168.1.1" }
        val host = normalizeIpv4(rawHost) ?: rawHost
        if (host != rawHost) hostInput.setText(host)
        val port = portInput.text.toString().trim().toIntOrNull() ?: 15740
        val phoneIp = currentWifiIpv4()
        if (!isApHost(host, port) && phoneIp != null && !sameSubnet24(host, phoneIp)) {
            appendLog("提示：目标 $host 与手机当前 IP $phoneIp 不在同一网段；同路由器应填 ${phoneIp.substringBeforeLast('.')}.x（例如 192.168.31.x）")
        }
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
                    rememberConnection(host, port)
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
                runCatching { File(filesDir, "g1d_batch_start").writeText(System.currentTimeMillis().toString()) }
                val kindCounts = items.groupingBy { it.kind }.eachCount()
                appendLog("G1d 新队列：${items.size} 项未导入 ${if (gateTarget) "混合" else modeLabel}（${kindCounts.entries.joinToString(" / ") { "${it.key} ${it.value}" }}；最新优先），合计 ${"%.1f".format(Locale.US, items.sumOf { it.size } / 1048576.0)} MiB。")
            }

            g1dPauseRequested = false
            g1dCancelRequested = false
            g1dUserPaused = false
            runOnUiThread { openTransferPage() }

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
            fun stopForPause(): Boolean {
                if (!g1dPauseRequested) return false
                saveG1dQueue(items, index)
                if (g1dCancelRequested) {
                    clearG1dStateFiles()
                    clearG1dQueueFiles()
                    g1dPauseRequested = false
                    g1dCancelRequested = false
                    g1dUserPaused = false
                    appendLog("G1d 已取消：已保存的项保留；未完成队列已清空。")
                    setStatus("G1d 已取消")
                    runOnUiThread { if (transferVisible) switchUi(true) }
                } else {
                    g1dUserPaused = true
                    appendLog("G1d 已暂停（用户）：${index + 1}/${items.size}；.part=${g1dPartFile.length()}；进度保留")
                    setStatus("G1d 已暂停：进度已保留")
                    runOnUiThread { if (transferVisible) refreshTransferUi() }
                }
                return true
            }
            try {
                while (index < items.size) {
                    if (stopForPause()) return@runTask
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
                                runOnUiThread { if (transferVisible) refreshTransferUi() }
                                if (stopForPause()) return@runTask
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
                g1dUserPaused = false
                runOnUiThread { if (transferVisible) switchUi(true) }
            } catch (t: Throwable) {
                g1dUserPaused = true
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

    private fun hideAllPages() {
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
        if (::homeRoot.isInitialized) homeRoot.visibility = View.GONE
        homeVisible = false
        if (::transferRoot.isInitialized) transferRoot.visibility = View.GONE
        transferVisible = false
        if (::guideRoot.isInitialized) guideRoot.visibility = View.GONE
        guideVisible = false
        if (::debugRoot.isInitialized) debugRoot.visibility = View.GONE
        tabBar?.visibility = View.GONE
    }

    private fun showTab(tab: String) {
        if (!::homeRoot.isInitialized || !::guideRoot.isInitialized) return
        hideAllPages()
        when (tab) {
            "camera" -> {
                if (client?.sessionOpen == true) {
                    homeRoot.visibility = View.VISIBLE
                    homeVisible = true
                    homeRoot.scrollTo(0, 0)
                    tabBar?.visibility = View.VISIBLE
                } else {
                    guideRoot.visibility = View.VISIBLE
                    guideVisible = true
                }
            }
            "inbox" -> {
                syncHistoryWithLedger()
                inboxAll.clear()
                inboxAll.addAll(readG1History())
                inboxFilter = if (inboxLatestBatch().isNotEmpty()) "batch" else "all"
                inboxShowCount = 24
                inboxSelected.clear()
                inboxRoot.visibility = View.VISIBLE
                inboxVisible = true
                updateInboxChips()
                rebuildInboxList()
                inboxListScroll?.scrollTo(0, 0)
            }
            "settings" -> {
                if (!busy) syncHistoryWithLedger()
                settingsRoot.visibility = View.VISIBLE
                settingsVisible = true
                refreshSettingsUi()
            }
        }
        updateControls()
    }

    private fun switchUi(home: Boolean) {
        if (!::homeRoot.isInitialized || !::debugRoot.isInitialized) return
        if (home) {
            showTab("camera")
            return
        }
        hideAllPages()
        debugRoot.visibility = View.VISIBLE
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

    private fun iconView(resId: Int, tint: String, sizeDp: Int = 22): ImageView =
        ImageView(this).apply {
            setImageResource(resId)
            setColorFilter(Color.parseColor(tint))
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun roundIconButton(
        resId: Int,
        tint: String,
        bg: String,
        border: String? = null,
        sizeDp: Int = 42,
        onClick: () -> Unit,
    ): FrameLayout =
        FrameLayout(this).apply {
            background = roundedBg(bg, 100, border)
            isClickable = true
            setOnClickListener { onClick() }
            addView(iconView(resId, tint, 21), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun textAction(label: String, color: String = "#3E4D2A", size: Float = 13f, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = size
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(color))
            setPadding(dp(6), dp(6), dp(2), dp(6))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun pillLabel(label: String, bg: String, fg: String, size: Float = 11f): TextView =
        TextView(this).apply {
            text = label
            textSize = size
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(fg))
            background = roundedBg(bg, 100)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

    private fun ovalBg(fill: String, ring: String? = null, ringDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(fill))
            if (ring != null) setStroke(dp(ringDp), Color.parseColor(ring))
        }

    private val g0ConnFile get() = File(filesDir, "g0_conn.properties")

    private fun isApHost(host: String, port: Int): Boolean =
        host.trim() == "192.168.1.1" && port == 15740

    private fun normalizeIpv4(raw: String): String? {
        val parts = raw.trim().split('.')
        if (parts.size != 4) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        if (nums.any { it !in 0..255 }) return null
        return nums.joinToString(".")
    }

    private fun currentWifiIpv4(): String? = try {
        val net = currentWifiNetwork() ?: return null
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        cm.getLinkProperties(net)?.linkAddresses?.firstOrNull {
            it.address is java.net.Inet4Address && !it.address.isLoopbackAddress
        }?.address?.hostAddress
    } catch (_: Throwable) {
        null
    }

    private fun sameSubnet24(host: String, phone: String): Boolean {
        val a = normalizeIpv4(host) ?: return false
        val b = normalizeIpv4(phone) ?: return true
        return a.substringBeforeLast('.') == b.substringBeforeLast('.')
    }

    private fun loadConnSettings() {
        try {
            if (g0ConnFile.exists()) {
                val p = Properties()
                FileInputStream(g0ConnFile).use { p.load(it) }
                guideMode = p.getProperty("mode", "ap") ?: "ap"
                lastStaHost = p.getProperty("sta_host", "") ?: ""
                lastStaPort = p.getProperty("sta_port", "15740")?.toIntOrNull() ?: 15740
            }
        } catch (_: Throwable) {
        }
        if (guideMode == "sta" && lastStaHost.isNotBlank()) {
            hostInput.setText(lastStaHost)
            portInput.setText(lastStaPort.toString())
        } else {
            guideMode = "ap"
            hostInput.setText("192.168.1.1")
            portInput.setText("15740")
        }
        lastHost = hostInput.text.toString().trim().ifBlank { "192.168.1.1" }
        lastPort = portInput.text.toString().trim().toIntOrNull() ?: 15740
    }

    private fun persistConnSettings() {
        try {
            val p = Properties()
            p.setProperty("mode", guideMode)
            p.setProperty("sta_host", lastStaHost)
            p.setProperty("sta_port", lastStaPort.toString())
            FileOutputStream(g0ConnFile).use { p.store(it, "NikonLink G0 connection settings") }
        } catch (_: Throwable) {
        }
    }

    private fun rememberConnection(host: String, port: Int) {
        val sta = !isApHost(host, port)
        guideMode = if (sta) "sta" else "ap"
        lastHost = host
        lastPort = port
        if (sta) {
            val canonical = normalizeIpv4(host)
            lastStaHost = canonical ?: host
            lastStaPort = port
        }
        persistConnSettings()
        runOnUiThread { if (guideVisible) refreshGuideUi() }
    }

    private fun chooseGuideMode(mode: String) {
        if (busy || reconnecting) return
        if (mode == "sta") {
            if (lastStaHost.isBlank()) {
                showStaHostDialog()
                return
            }
            guideMode = "sta"
            hostInput.setText(lastStaHost)
            portInput.setText(lastStaPort.toString())
            lastHost = lastStaHost
            lastPort = lastStaPort
        } else {
            guideMode = "ap"
            hostInput.setText("192.168.1.1")
            portInput.setText("15740")
            lastHost = "192.168.1.1"
            lastPort = 15740
        }
        persistConnSettings()
        refreshGuideUi()
    }

    private fun guideConnect() {
        if (guideMode == "sta") {
            val raw = hostInput.text.toString().trim()
            val ip = normalizeIpv4(raw)
            val phone = currentWifiIpv4()
            if (ip == null || (phone != null && !sameSubnet24(ip, phone))) {
                showStaHostDialog(raw)
                return
            }
            hostInput.setText(ip)
            lastStaHost = ip
            lastStaPort = portInput.text.toString().trim().toIntOrNull() ?: 15740
        }
        connectManual()
    }

    private fun showStaHostDialog(prefill: String = "") {
        if (!::hostInput.isInitialized) return
        val edit = EditText(this).apply {
            hint = "192.168.31.128"
            setText(prefill.ifBlank { lastStaHost })
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val phoneIp = currentWifiIpv4()
        val phoneHint = phoneIp ?: "未知"
        AlertDialog.Builder(this)
            .setTitle("同路由器：输入相机 IP")
            .setMessage("手机当前 IP：$phoneHint（相机 IP 前三位必须与手机相同，如 ${phoneHint.substringBeforeLast('.')}.x）。\n\n相机先做：设定菜单 → 连接到计算机 → 网络设定 → 创建配置文件 → 搜索Wi‑Fi网络（基础结构模式）。\n相机 IP 在路由器后台的设备列表 / DHCP 客户端里看。")
            .setView(edit)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存并连接") { _, _ ->
                val ip = normalizeIpv4(edit.text.toString())
                if (ip == null) {
                    Toast.makeText(this, "IP 格式不对，例如 192.168.31.128", Toast.LENGTH_SHORT).show()
                    showStaHostDialog(edit.text.toString())
                    return@setPositiveButton
                }
                val phoneNow = currentWifiIpv4()
                if (phoneNow != null && !sameSubnet24(ip, phoneNow)) {
                    Toast.makeText(this, "相机 IP 要和手机同网段：手机是 $phoneNow，应填 ${phoneNow.substringBeforeLast('.')}.x；你填的是 $ip", Toast.LENGTH_LONG).show()
                    showStaHostDialog(edit.text.toString())
                    return@setPositiveButton
                }
                guideMode = "sta"
                lastStaHost = ip
                lastStaPort = 15740
                hostInput.setText(ip)
                portInput.setText("15740")
                lastHost = ip
                lastPort = 15740
                persistConnSettings()
                refreshGuideUi()
                updateControls()
                connectManual()
            }
            .show()
    }

    private fun buildGuideUi(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#101210"))
            isFillViewport = true
            visibility = View.GONE
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), 0)
        }
        scroll.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        })
        top.addView(TextView(this).apply {
            text = "回片"
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F5F2EA"))
            setPadding(dp(8), 0, 0, 0)
        })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(TextView(this).apply {
            text = "连接向导 · 1 / 3"
            textSize = 11f
            setTextColor(Color.parseColor("#AEB3A6"))
            letterSpacing = 0.04f
        })
        top.addView(textAction("设置", "#DDFB67", 11.5f) { openSettingsPage() })
        top.addView(textAction("调试", "#DDFB67", 11.5f) { switchUi(false) })
        col.addView(top)

        guideTitle = TextView(this).apply {
            text = "把 Z 30\n连到手机上"
            textSize = 38f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F7F5EE"))
            setLineSpacing(0f, 0.95f)
            setPadding(0, dp(22), 0, 0)
        }
        col.addView(guideTitle)
        guideSubtitle = TextView(this).apply {
            text = "不用注册，也不用数据线。连接只发生在你的手机和相机之间。"
            textSize = 13.5f
            setTextColor(Color.parseColor("#AEB3A6"))
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(0, dp(12), 0, 0)
        }
        col.addView(guideSubtitle)
        col.addView(ImageView(this).apply {
            setImageResource(R.drawable.guide_illustration)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, dp(4), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.parseColor("#F5F1E8"))
                cornerRadii = floatArrayOf(
                    dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), dp(28).toFloat(),
                    0f, 0f, 0f, 0f,
                )
            }
            setPadding(dp(22), dp(20), dp(22), dp(18))
        }
        col.addView(sheet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(-2) })
        sheet.addView(TextView(this).apply {
            text = "按相机屏幕操作"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
        })

        fun addStep(num: String, title: String, desc: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(12), 0, 0)
            }
            row.addView(TextView(this).apply {
                text = num
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#DDFB67"))
                gravity = Gravity.CENTER
                background = ovalBg("#101113")
            }, LinearLayout.LayoutParams(dp(26), dp(26)))
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            val stv = TextView(this).apply {
                text = title
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#101113"))
            }
            t.addView(stv)
            guideStepTitles.add(stv)
            val sdv = TextView(this).apply {
                text = desc
                textSize = 12.5f
                setTextColor(Color.parseColor("#4D5545"))
                setLineSpacing(dp(2).toFloat(), 1.0f)
                setPadding(0, dp(3), 0, 0)
            }
            t.addView(sdv)
            guideStepDescs.add(sdv)
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            sheet.addView(row)
        }
        addStep("1", "打开相机 Wi‑Fi 连接", "设定菜单 → 连接至智能设备 → Wi‑Fi 连接 → 建立 Wi‑Fi 连接")
        addStep("2", "用手机连接相机热点", "选择相机显示的 SSID，输入相机屏幕上的密码")
        addStep("3", "回到这里，点“开始查找”", "我们会自动识别 Z 30，无需输入 IP 地址")

        sheet.addView(TextView(this).apply {
            text = "✓  不需要账号；照片不会上传到任何云端。"
            textSize = 11.5f
            setTextColor(Color.parseColor("#5D6454"))
            setPadding(0, dp(14), 0, 0)
        })
        guideStatusText = TextView(this).apply {
            text = "先让手机连上相机 Wi‑Fi，再点下方按钮。"
            textSize = 12f
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, dp(6), 0, 0)
            maxLines = 3
        }
        sheet.addView(guideStatusText)
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        modeRow.addView(TextView(this).apply {
            text = "连接方式："
            textSize = 11f
            setTextColor(Color.parseColor("#5D6454"))
            setPadding(0, dp(5), dp(4), dp(5))
        })
        guideModeAp = TextView(this).apply {
            text = "相机热点"
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            isClickable = true
            setOnClickListener { chooseGuideMode("ap") }
        }
        modeRow.addView(guideModeAp)
        modeRow.addView(View(this), LinearLayout.LayoutParams(dp(6), 1))
        guideModeSta = TextView(this).apply {
            text = "同路由器"
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            isClickable = true
            setOnClickListener { chooseGuideMode("sta") }
        }
        modeRow.addView(guideModeSta)
        sheet.addView(modeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        guideConnectBtn = homePrimaryButton("开始查找 Z 30 →") { guideConnect() }.apply {
            textSize = 16f
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        sheet.addView(guideConnectBtn)
        sheet.addView(TextView(this).apply {
            text = "没有看到相机 Wi‑Fi？"
            textSize = 12f
            setTextColor(Color.parseColor("#5D6454"))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        val helpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }
        guideHelpText = textAction("查看连接帮助", "#3E4D2A", 12f) { openSettingsPage() }
        helpRow.addView(guideHelpText)
        helpRow.addView(TextView(this).apply { text = "·"; textSize = 12f; setTextColor(Color.parseColor("#9A9C90")); setPadding(dp(2), 0, dp(2), 0) })
        helpRow.addView(textAction("调试页 →", "#3E4D2A", 12f) { switchUi(false) })
        helpRow.addView(TextView(this).apply { text = "·"; textSize = 12f; setTextColor(Color.parseColor("#9A9C90")); setPadding(dp(2), 0, dp(2), 0) })
        helpRow.addView(textAction("退出 App", "#5D6454", 12f) { finish() })
        sheet.addView(helpRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        guideTargetText = TextView(this).apply {
            text = "当前目标 192.168.1.1:15740 · 改地址 / 调试页 →"
            textSize = 10.5f
            setTextColor(Color.parseColor("#8E9585"))
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
            isClickable = true
            setOnClickListener { switchUi(false) }
        }
        sheet.addView(guideTargetText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)))
        return scroll
    }

    private fun buildTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F7F4EC"))
            visibility = View.GONE
        }
        bar.addView(View(this).apply { setBackgroundColor(Color.parseColor("#E4DFD2")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(8))
        }
        fun tabItem(resId: Int, label: String, active: Boolean, onClick: () -> Unit): LinearLayout {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { onClick() }
                setPadding(0, dp(4), 0, dp(2))
            }
            item.addView(iconView(resId, if (active) "#101113" else "#77766F", 23), LinearLayout.LayoutParams(dp(23), dp(23)))
            item.addView(TextView(this).apply {
                text = label
                textSize = 11f
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(Color.parseColor(if (active) "#101113" else "#77766F"))
                setPadding(0, dp(3), 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (active) {
                item.addView(View(this).apply { background = ovalBg("#AFCB3F") }, LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(3) })
            } else {
                item.addView(View(this), LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(3) })
            }
            return item
        }
        row.addView(tabItem(R.drawable.ic_camera_tab, "相机", true) { showTab("camera") }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(tabItem(R.drawable.ic_inbox_tab, "收件箱", false) { openInboxPage() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(tabItem(R.drawable.ic_sliders, "设置", false) { openSettingsPage() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return bar
    }

    private fun buildHomeUi(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F3F0E7"))
            isFillViewport = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(94))
        }
        scroll.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Header: eyebrow + 相机 + round settings button
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = "NIKONLINK"
            textSize = 10f
            letterSpacing = 0.18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#5D6454"))
        })
        titleCol.addView(TextView(this).apply {
            text = "相机"
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            setPadding(0, dp(0), 0, 0)
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        homeSettingsBtn = roundIconButton(R.drawable.ic_sliders, "#101113", "#FFFDF8", "#E2DCCF", 43) { openSettingsPage() }
        header.addView(homeSettingsBtn)
        col.addView(header)

        // Dark connected device card
        val deviceCard = FrameLayout(this).apply {
            background = roundedBg("#1B2119", 26, "#2B3327")
            clipToOutline = true
            setPadding(dp(20), dp(16), dp(20), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).apply { topMargin = dp(14) }
        }
        deviceCard.addView(View(this).apply { background = ovalBg("#222A1D", "#3D4A2E", 2) }, FrameLayout.LayoutParams(dp(132), dp(132), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(-22) })
        deviceCard.addView(View(this).apply { background = ovalBg("#192015", "#DDFB67", 1) }, FrameLayout.LayoutParams(dp(94), dp(94), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(-3) })
        deviceCard.addView(View(this).apply { background = ovalBg("#283220") }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(16) })
        val dc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dcTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        homeConnBadge = pillLabel("● 已连接", "#DDFB67", "#101113", 11.5f)
        dcTop.addView(homeConnBadge)
        dcTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        homeModeText = TextView(this).apply {
            text = "相机 Wi‑Fi 直连  ›"
            textSize = 11f
            setTextColor(Color.parseColor("#B7BDAE"))
        }
        dcTop.addView(homeModeText)
        dc.addView(dcTop)
        homeDeviceText = TextView(this).apply {
            text = "Z 30"
            textSize = 46f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F7F4EA"))
            setPadding(0, dp(8), 0, 0)
            includeFontPadding = false
        }
        dc.addView(homeDeviceText)
        homeStatusText = TextView(this).apply {
            text = "固件 — · 已为此相机保存连接"
            textSize = 12f
            setTextColor(Color.parseColor("#B7BDAE"))
            maxLines = 2
            setPadding(0, dp(7), 0, 0)
        }
        dc.addView(homeStatusText)
        dc.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val dcBottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        homeTransportText = TextView(this).apply {
            text = "●  Wi‑Fi 直连 · 本地传输"
            textSize = 11f
            setTextColor(Color.parseColor("#AEB3A6"))
        }
        dcBottom.addView(homeTransportText)
        dcBottom.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        homeDisconnectLink = textAction("断开", "#C7CCBE", 11.5f) { disconnectFromUi() }
        dcBottom.addView(homeDisconnectLink)
        dc.addView(dcBottom)
        deviceCard.addView(dc, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.addView(deviceCard)

        // New content card
        val newCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 26)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        val newTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        homeNewEyebrow = TextView(this).apply {
            text = "● 新片到了"
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#4D6B24"))
        }
        newTop.addView(homeNewEyebrow)
        newTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        homeRefreshLink = textAction("刷新", "#5D6454", 11.5f) { refreshHomeNew() }
        newTop.addView(homeRefreshLink)
        newCard.addView(newTop)
        homeNewTitle = TextView(this).apply {
            text = "正在核对新片…"
            textSize = 27f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            setPadding(0, dp(2), 0, 0)
        }
        newCard.addView(homeNewTitle)
        homeNewSub = TextView(this).apply {
            text = "读取相机目录中…"
            textSize = 13f
            setTextColor(Color.parseColor("#4D5545"))
            setPadding(0, dp(4), 0, 0)
        }
        newCard.addView(homeNewSub)
        homeNewNote = TextView(this).apply {
            text = "视频与 RAW 默认不勾选；本次收最新 30 张 JPEG。"
            textSize = 11.5f
            setTextColor(Color.parseColor("#77766F"))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(4), 0, 0)
        }
        newCard.addView(homeNewNote)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        homeCollectBtn = homePrimaryButton("收新片  ↓") { runG1dCollect(30) }.apply {
            textSize = 15f
            setPadding(dp(18), dp(11), dp(18), dp(11))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46))
        }
        actions.addView(homeCollectBtn)
        homeBrowseLink = textAction("浏览相机 →", "#101113", 13f) { openBrowsePage() }
        actions.addView(homeBrowseLink, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        newCard.addView(actions)
        col.addView(newCard)

        // Two square entries: remote (dark) + browse (paper)
        val entries = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        fun entryCard(dark: Boolean, iconRes: Int, title: String, sub: String, onClick: () -> Unit): LinearLayout {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(if (dark) "#161B14" else "#ECE7DC", 24)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(0, dp(150), 1f)
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val iconBox = FrameLayout(this).apply {
                background = roundedBg(if (dark) "#DDFB67" else "#FFFDF8", 100)
                addView(iconView(iconRes, "#101113", 21), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
            }
            top.addView(iconBox, LinearLayout.LayoutParams(dp(40), dp(40)))
            top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            top.addView(iconView(R.drawable.ic_chevron_right, if (dark) "#8E9585" else "#5D6454", 18))
            card.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            card.addView(TextView(this).apply {
                text = title
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (dark) "#F7F4EA" else "#101113"))
            })
            card.addView(TextView(this).apply {
                text = sub
                textSize = 10.5f
                setTextColor(Color.parseColor(if (dark) "#B7BDAE" else "#5D6454"))
                setPadding(0, dp(3), 0, 0)
            })
            return card
        }
        val rc = entryCard(true, R.drawable.ic_target, "遥控拍摄", "实时取景 · 拍照 · 曝光读数") { openRemotePage() }
        homeRemoteCard = rc
        entries.addView(rc)
        entries.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        val bc = entryCard(false, R.drawable.ic_gallery, "浏览相机", "按日期选片 · 原片下载") { openBrowsePage() }
        homeBrowseCard = bc
        entries.addView(bc)
        col.addView(entries)

        // Last receive summary
        val lastRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(12), dp(2), 0)
        }
        homeLastReceiveText = TextView(this).apply {
            text = "上次接收  —"
            textSize = 11.5f
            setTextColor(Color.parseColor("#5D6454"))
        }
        lastRow.addView(homeLastReceiveText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        homeViewHistoryBtn = textAction("查看记录 →", "#3E4D2A", 11.5f) { openInboxPage() }
        lastRow.addView(homeViewHistoryBtn)
        col.addView(lastRow)
        return scroll
    }

    private fun fmtSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(Locale.US, bytes / 1073741824.0)
        bytes >= 1024L * 1024L -> "%.1f MiB".format(Locale.US, bytes / 1048576.0)
        else -> "$bytes B"
    }

    private fun refreshGuideUi() {
        if (!guideVisible || isFinishing || isDestroyed) return
        val connected = client?.sessionOpen == true
        val connecting = busy && !connected
        val sta = guideMode == "sta"
        guideTitle?.text = if (sta) "把 Z 30\n连到同一个 Wi‑Fi" else "把 Z 30\n连到手机上"
        guideSubtitle?.text = if (sta) {
            "手机和相机加入同一个路由器；连接仍只发生在你的手机和相机之间。"
        } else {
            "不用注册，也不用数据线。连接只发生在你的手机和相机之间。"
        }
        val titles = if (sta) {
            arrayOf("在相机上加入同一个 Wi‑Fi", "手机连接同一个路由器", "点“开始查找”")
        } else {
            arrayOf("打开相机 Wi‑Fi 连接", "用手机连接相机热点", "回到这里，点“开始查找”")
        }
        val descs = if (sta) {
            arrayOf(
                "设定菜单 → 连接到计算机 → 网络设定 → 创建配置文件 → 搜索Wi‑Fi网络（基础结构模式）",
                "选择与相机相同的 5 GHz SSID；相机和手机要在同一网段",
                "相机 IP 由路由器分配；可在下方改（当前目标）",
            )
        } else {
            arrayOf(
                "设定菜单 → 连接至智能设备 → Wi‑Fi 连接 → 建立 Wi‑Fi 连接",
                "选择相机显示的 SSID，输入相机屏幕上的密码",
                "我们会自动识别 Z 30，无需输入 IP 地址",
            )
        }
        for (i in 0 until minOf(3, guideStepTitles.size)) {
            guideStepTitles[i].text = titles[i]
            guideStepDescs.getOrNull(i)?.text = descs[i]
        }
        guideConnectBtn?.isEnabled = !busy && !reconnecting
        guideConnectBtn?.alpha = if (!busy && !reconnecting) 1f else 0.5f
        guideConnectBtn?.text = when {
            reconnecting -> "正在等待相机 Wi‑Fi…"
            connecting -> "正在查找 Z 30…"
            sta -> "连接同路由器的 Z 30 →"
            else -> "开始查找 Z 30 →"
        }
        guideModeAp?.background = if (!sta) roundedBg("#DDFB67", 100) else roundedBg("#1D211B", 100, "#353B31")
        guideModeAp?.setTextColor(Color.parseColor(if (!sta) "#101113" else "#C7CCBE"))
        guideModeSta?.background = if (sta) roundedBg("#DDFB67", 100) else roundedBg("#1D211B", 100, "#353B31")
        guideModeSta?.setTextColor(Color.parseColor(if (sta) "#101113" else "#C7CCBE"))
        val st = statusText.text?.toString().orEmpty().trim()
        val failed = !busy && !reconnecting && (st.contains("失败") || st.contains("超时") || st.contains("没有") || st.contains("错误"))
        guideStatusText?.text = when {
            reconnecting -> "连接断开，正在自动重连…"
            connecting -> st.takeIf { it.isNotBlank() } ?: if (sta) "正在查找同路由器的相机…" else "正在查找相机，请保持手机 Wi‑Fi 连接相机热点…"
            failed -> st
            sta -> "先让手机连上同一个路由器，再点下方按钮。"
            else -> "先让手机连上相机 Wi‑Fi，再点下方按钮。"
        }
        guideStatusText?.setTextColor(Color.parseColor(if (failed) "#9A4A1C" else "#4D5545"))
        val host = hostInput.text.toString().trim()
        val port = portInput.text.toString().trim().ifBlank { "15740" }
        guideTargetText?.text = if (sta) {
            "当前目标 ${host.ifBlank { "未设置相机 IP" }}:$port · 改相机 IP / 调试页 →"
        } else {
            "当前目标 ${host.ifBlank { "192.168.1.1" }}:$port · 改地址 / 调试页 →"
        }
    }

    private fun lastReceiveSummary(): String {
        val entries = readG1History()
        if (entries.isEmpty()) return "上次接收  —"
        val latest = entries.maxByOrNull { it.ts } ?: return "上次接收  —"
        if (latest.ts <= 0) return "上次接收  此前导入"
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        val whenText = if (dayFmt.format(Date(latest.ts)) == dayFmt.format(Date())) {
            "今天 ${timeFmt.format(Date(latest.ts))}"
        } else {
            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(latest.ts))
        }
        val batch = latestBatchOf(entries).size
        return "上次接收  $whenText · ${batch.coerceAtLeast(1)} 项"
    }

    private fun refreshHomeUi() {
        if (!homeVisible || isFinishing || isDestroyed) return
        val c = client
        val connected = c?.sessionOpen == true
        val di = c?.deviceInfo
        val model = di?.model?.trim()?.takeIf { it.isNotBlank() } ?: "Z 30"
        homeDeviceText?.text = model
        val fw = di?.deviceVersion?.trim()?.takeIf { it.isNotBlank() }
        homeStatusText?.text = if (fw != null) "固件 $fw · 已为此相机保存连接" else "已为此相机保存连接 · 本地传输"
        val staHome = guideMode == "sta" || !isApHost(lastHost, lastPort)
        homeModeText?.text = if (staHome) "同路由器连接  ›" else "相机 Wi‑Fi 直连  ›"
        homeTransportText?.text = if (staHome) "●  同路由器 · 本地传输" else "●  Wi‑Fi 直连 · 本地传输"
        homeDisconnectLink?.isEnabled = !busy
        homeDisconnectLink?.alpha = if (busy) 0.45f else 1f

        val jc = homeJpegNew
        val nc = homeNefNew
        val vc = homeVideoNew
        val pendingQ = loadG1dQueue()?.takeIf { it.index < it.items.size }
        val hasPendingQueue = pendingQ != null
        val scanning = homeScanning || jc < 0
        val totalNew = jc.coerceAtLeast(0) + nc.coerceAtLeast(0) + vc.coerceAtLeast(0)
        homeNewEyebrow?.text = when {
            hasPendingQueue -> "● 继续接收"
            scanning -> "● 正在核对"
            totalNew > 0 -> "● 新片到了"
            else -> "● 已是最新"
        }
        homeNewTitle?.text = when {
            hasPendingQueue -> "有未完成队列"
            scanning -> "正在核对新片…"
            totalNew == 0 -> "没有新片"
            else -> "$totalNew 项新内容"
        }
        homeNewSub?.text = when {
            hasPendingQueue && pendingQ != null -> "已处理 ${pendingQ.index}/${pendingQ.items.size} 项 · 剩 ${pendingQ.items.size - pendingQ.index} 项"
            scanning -> "正在读取相机目录（约 10–20 秒）…"
            totalNew == 0 -> "相机里没有尚未导入的内容"
            else -> "${jc.coerceAtLeast(0)} JPEG · ${nc.coerceAtLeast(0)} RAW · ${vc.coerceAtLeast(0)} 视频"
        }
        homeNewNote?.text = when {
            hasPendingQueue -> "已保存的项不会重下；重连后会自动续传。"
            scanning -> "只统计账本里没有、相机上仍存在的文件。"
            totalNew == 0 -> "可以去选片页按日期浏览相机里已有的照片。"
            vc > 0 -> "视频与 RAW 默认不勾选；视频仅在确认后接收。"
            else -> "视频与 RAW 默认不勾选；本次收最新 30 张 JPEG。"
        }

        val idleConnected = connected && !busy && !reconnecting
        homeCollectBtn?.isEnabled = idleConnected && (hasPendingQueue || jc > 0)
        homeCollectBtn?.text = when {
            hasPendingQueue -> "继续队列  ↓"
            busy && connected && !homeScanning -> "正在处理…"
            else -> "收新片  ↓"
        }
        homeCollectBtn?.alpha = if (homeCollectBtn?.isEnabled == true) 1f else 0.45f
        homeRefreshLink?.isEnabled = idleConnected && !homeScanning
        homeRefreshLink?.alpha = if (homeRefreshLink?.isEnabled == true) 1f else 0.45f
        homeBrowseLink?.isEnabled = idleConnected && homeScanItems.isNotEmpty() && !hasPendingQueue
        homeBrowseLink?.alpha = if (homeBrowseLink?.isEnabled == true) 1f else 0.45f
        homeRemoteCard?.isEnabled = idleConnected && !hasPendingQueue
        homeRemoteCard?.alpha = if (homeRemoteCard?.isEnabled == true) 1f else 0.5f
        homeBrowseCard?.isEnabled = idleConnected && homeScanItems.isNotEmpty() && !hasPendingQueue
        homeBrowseCard?.alpha = if (homeBrowseCard?.isEnabled == true) 1f else 0.5f
        homeViewHistoryBtn?.isEnabled = !busy
        homeViewHistoryBtn?.alpha = if (busy) 0.45f else 1f
        homeLastReceiveText?.text = lastReceiveSummary()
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

    private data class BrowseEntry(val key: String, val items: List<ObjectInfo>)

    private fun captureDayKey(info: ObjectInfo): String {
        val s = info.captureDate.take(8)
        return if (s.length == 8 && s.all { it.isDigit() }) s else ""
    }

    private fun formatBrowseDay(key: String): String {
        if (key.length != 8) return "日期未知"
        val y = key.substring(0, 4).toIntOrNull() ?: return "日期未知"
        val m = key.substring(4, 6).toIntOrNull() ?: return "日期未知"
        val d = key.substring(6, 8).toIntOrNull() ?: return "日期未知"
        val date = java.util.Calendar.getInstance().apply { set(y, m - 1, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val today = java.util.Calendar.getInstance()
        val yesterday = (today.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
        fun sameDay(a: java.util.Calendar, b: java.util.Calendar): Boolean =
            a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
                a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
        return when {
            sameDay(date, today) -> "$m 月 $d 日 · 今天"
            sameDay(date, yesterday) -> "$m 月 $d 日 · 昨天"
            date.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) -> "$m 月 $d 日"
            else -> "${y} 年 $m 月 $d 日"
        }
    }

    private fun makeBrowseEntries(items: List<ObjectInfo>): List<BrowseEntry> =
        items.groupBy { it.filename.substringBeforeLast('.').lowercase(Locale.US) }.values.map { g ->
            val sorted = g.sortedBy {
                when (it.kind()) {
                    "JPEG" -> 0
                    "NEF" -> 1
                    "VIDEO" -> 2
                    else -> 3
                }
            }
            BrowseEntry(sorted.first().filename.substringBeforeLast('.'), sorted)
        }

    private fun browseEntryPrimary(entry: BrowseEntry): ObjectInfo =
        entry.items.firstOrNull { it.kind() == "JPEG" } ?: entry.items.first()

    private fun browseEntryLabel(entry: BrowseEntry): String {
        val hasJpeg = entry.items.any { it.kind() == "JPEG" }
        val hasNef = entry.items.any { it.kind() == "NEF" }
        return when {
            hasJpeg && hasNef -> "JPEG + RAW"
            hasNef -> "RAW"
            entry.items.any { it.kind() == "VIDEO" } -> "MOV"
            hasJpeg -> "JPEG"
            else -> "FILE"
        }
    }

    private fun buildBrowseUi(): LinearLayout {
        val ink = Color.parseColor("#101113")
        val muted = Color.parseColor("#77766F")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F3F0E7"))
            visibility = View.GONE
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        header.addView(roundIconButton(R.drawable.ic_back, "#101113", "#FFFDF8", "#E2DCCF", 40) { switchUi(true) })
        header.addView(TextView(this).apply {
            text = "相机照片"
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        browseClearText = textAction("清空", "#5D6454", 12.5f) {
            if (!busy) {
                browseSelected.clear()
                rebuildBrowseList()
            }
        }
        header.addView(browseClearText)
        root.addView(header)

        val summaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(4))
        }
        browseSummary = TextView(this).apply {
            text = "Z 30 · 0 项"
            textSize = 12f
            setTextColor(Color.parseColor("#5D6454"))
        }
        summaryRow.addView(browseSummary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        browseSelectedTop = TextView(this).apply {
            text = "已选 0 项"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#3E4D2A"))
        }
        summaryRow.addView(browseSelectedTop)
        root.addView(summaryRow)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in listOf("new" to "新片", "all" to "全部", "photo" to "照片", "video" to "视频", "raw" to "RAW")) {
            val chip = TextView(this).apply {
                text = if (key == "new") "新片 0" else label
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(7) }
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
            setPadding(dp(14), dp(2), dp(14), dp(8))
        }
        listScroll.addView(browseGrid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        browseMoreBtn = Button(this).apply {
            text = "显示更多"
            isAllCaps = false
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#3E4D2A"))
            background = null
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnClickListener { loadMoreBrowse() }
        }

        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(4), dp(14), dp(14))
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#101113", 28)
            setPadding(dp(16), dp(12), dp(12), dp(12))
        }
        val bottomText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        browseSelText = TextView(this).apply {
            text = "已选 0 项"
            textSize = 15.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F7F4EA"))
        }
        bottomText.addView(browseSelText)
        browseSelDetail = TextView(this).apply {
            text = "点选照片，或直接接收新片"
            textSize = 10f
            setTextColor(Color.parseColor("#AEB3A6"))
            maxLines = 2
            setPadding(0, dp(3), 0, 0)
        }
        bottomText.addView(browseSelDetail)
        bottom.addView(bottomText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        browseRecvBtn = homePrimaryButton("接收所选  →") { receiveBrowseSelection() }.apply {
            textSize = 14f
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44))
        }
        bottom.addView(browseRecvBtn)
        bottomWrap.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bottomWrap)

        updateBrowseChips()
        return root
    }

    private fun updateBrowseChips() {
        val labels = mapOf("new" to "新片 ${homeNewHandles.size}", "all" to "全部", "photo" to "照片", "video" to "视频", "raw" to "RAW")
        for ((key, chip) in browseChips) {
            val selected = key == browseFilter
            chip.text = labels[key] ?: key
            chip.background = if (selected) {
                roundedBg("#101113", 100)
            } else {
                roundedBg("#F7F4EC", 100, "#DCD6C8")
            }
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
        browseEntries = makeBrowseEntries(browseFiltered)
        browseGrid.removeAllViews()
        browseCellRoots.clear()
        browseCellBadges.clear()
        browseImageViews.clear()
        val shown = browseEntries.take(browseShowCount)
        val shownItems = shown.flatMap { it.items }
        var i = 0
        while (i < shown.size) {
            val dayKey = captureDayKey(shown[i].items.first())
            val dayEntries = ArrayList<BrowseEntry>()
            while (i < shown.size && captureDayKey(shown[i].items.first()) == dayKey) {
                dayEntries.add(shown[i])
                i++
            }
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            head.addView(TextView(this).apply {
                text = formatBrowseDay(dayKey)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#101113"))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val newOnDay = dayEntries.count { e -> e.items.any { it.handle in homeNewHandles } }
            if (newOnDay > 0) {
                head.addView(TextView(this).apply {
                    text = "新片 $newOnDay 项"
                    textSize = 10.5f
                    setTextColor(Color.parseColor("#5D6454"))
                })
            }
            browseGrid.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            var j = 0
            while (j < dayEntries.size) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                }
                var added = 0
                while (added < 3 && j < dayEntries.size) {
                    val cell = buildBrowseCell(dayEntries[j])
                    row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (added < 2) rightMargin = dp(8)
                    })
                    added++
                    j++
                }
                while (added < 3) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { if (added < 2) rightMargin = dp(8) })
                    added++
                }
                browseGrid.addView(row)
            }
        }
        if (browseEntries.size > shown.size) {
            browseMoreBtn.visibility = View.VISIBLE
            browseMoreBtn.text = "显示更多（剩余 ${browseEntries.size - shown.size} 组）"
            browseMoreBtn.isEnabled = true
            browseGrid.addView(browseMoreBtn)
        } else {
            browseMoreBtn.visibility = View.GONE
        }
        startBrowseThumbLoader(shownItems)
        refreshBrowseUi()
    }

    private fun buildBrowseCell(entry: BrowseEntry): FrameLayout {
        val primary = browseEntryPrimary(entry)
        val isNew = entry.items.any { it.handle in homeNewHandles }
        val selected = entry.items.all { it.handle in browseSelected }
        val cell = FrameLayout(this).apply {
            background = roundedBg(if (selected) "#DDFB67" else "#F3F0E7", 21)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            isClickable = isNew
            if (isNew) setOnClickListener { toggleBrowseEntry(entry) }
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg(if (primary.kind() == "VIDEO") "#2B2E2A" else "#DDD8CB", 17)
            clipToOutline = true
            contentDescription = primary.filename
        }
        cell.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112)))
        entry.items.forEach { item ->
            browseImageViews[item.handle] = iv
            browseThumbs[item.handle]?.let { bmp -> if (browseThumbs[primary.handle] == null || item.handle == primary.handle) iv.setImageBitmap(bmp) }
        }
        browseCellRoots[primary.handle] = cell

        if (isNew) {
            val badge = TextView(this).apply {
                text = if (selected) "✓" else ""
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#101113"))
                background = if (selected) ovalBg("#DDFB67") else ovalBg("#66000000", "#FFFDF8", 1)
            }
            browseCellBadges[primary.handle] = badge
            cell.addView(badge, FrameLayout.LayoutParams(dp(27), dp(27), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(7)
                rightMargin = dp(7)
            })
        }

        if (entry.items.any { it.kind() == "VIDEO" }) {
            cell.addView(TextView(this).apply {
                text = "▶"
                textSize = 14f
                setTextColor(Color.parseColor("#FFFDF8"))
                gravity = Gravity.CENTER
                background = ovalBg("#66000000", "#FFFDF8", 1)
            }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER).apply { })
        }

        cell.addView(TextView(this).apply {
            text = browseEntryLabel(entry)
            textSize = 9f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFFDF8"))
            background = roundedBg("#CC101113", 8)
            setPadding(dp(7), dp(3), dp(7), dp(3))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = dp(8)
            bottomMargin = dp(8)
        })
        return cell
    }

    private fun toggleBrowseEntry(entry: BrowseEntry) {
        if (busy) return
        if (!entry.items.any { it.handle in homeNewHandles }) return
        val allSelected = entry.items.all { it.handle in browseSelected }
        for (item in entry.items) {
            if (allSelected) browseSelected.remove(item.handle) else browseSelected.add(item.handle)
        }
        updateBrowseCell(entry)
        refreshBrowseUi()
    }

    private fun updateBrowseCell(entry: BrowseEntry) {
        val primary = browseEntryPrimary(entry)
        val selected = entry.items.all { it.handle in browseSelected }
        browseCellRoots[primary.handle]?.background = roundedBg(if (selected) "#DDFB67" else "#F3F0E7", 21)
        val badge = browseCellBadges[primary.handle]
        if (badge != null) {
            badge.text = if (selected) "✓" else ""
            badge.background = if (selected) ovalBg("#DDFB67") else ovalBg("#66000000", "#FFFDF8", 1)
        }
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
        val model = client?.deviceInfo?.model?.trim()?.takeIf { it.isNotBlank() } ?: "Z 30"
        browseSummary?.text = "$model · ${homeScanItems.size} 项"
        browseChips["new"]?.text = "新片 ${homeNewHandles.size}"
        val selectedItems = homeScanItems.filter { it.handle in browseSelected }
        val selBytes = selectedItems.sumOf { it.compressedSize }
        val selGroups = selectedItems.groupBy { it.filename.substringBeforeLast('.').lowercase(Locale.US) }
        val selCount = selGroups.size
        browseSelectedTop?.text = if (selCount == 0) "已选 0 项" else "已选 $selCount 项 · 约 ${fmtSize(selBytes)}"
        browseSelText?.text = "已选 $selCount 项"
        browseSelDetail?.text = if (selCount == 0) {
            "点选照片，或直接接收新片"
        } else {
            val parts = ArrayList<String>()
            val jpegOnly = selGroups.values.count { g -> g.any { it.kind() == "JPEG" } && g.none { it.kind() == "NEF" } }
            val paired = selGroups.values.count { g -> g.any { it.kind() == "JPEG" } && g.any { it.kind() == "NEF" } }
            val nefOnly = selGroups.values.count { g -> g.none { it.kind() == "JPEG" } && g.any { it.kind() == "NEF" } }
            val videos = selGroups.values.count { g -> g.any { it.kind() == "VIDEO" } }
            if (jpegOnly > 0) parts.add("$jpegOnly 张 JPEG")
            if (paired > 0) parts.add("$paired 组 JPEG + RAW")
            if (nefOnly > 0) parts.add("$nefOnly 张 RAW")
            if (videos > 0) parts.add("$videos 个视频")
            parts.joinToString(" · ") + " · ${fmtSize(selBytes)}"
        }
        browseClearText?.isEnabled = selCount > 0 && !busy
        browseClearText?.alpha = if (selCount > 0 && !busy) 1f else 0.4f
        val recvEnabled = connected && !busy && selectedItems.isNotEmpty()
        browseRecvBtn?.isEnabled = recvEnabled
        browseRecvBtn?.alpha = if (recvEnabled) 1f else 0.38f
        browseRecvBtn?.text = if (selCount == 0) "接收所选  →" else "接收 $selCount 项  →"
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
        hideAllPages()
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
        runCatching { File(filesDir, "g1d_batch_start").writeText(System.currentTimeMillis().toString()) }
        browseSelected.clear()
        appendLog("选片页：建立队列 ${qItems.size} 项 / ${qItems.sumOf { it.size }} bytes；开始接收")
        switchUi(true)
        runG1dCollect(0, setOf("JPEG"), "所选")
    }

    @Deprecated("Back closes the browse/debug overlay first")
    override fun onBackPressed() {
        when {
            transferVisible -> switchUi(true)
            remoteVisible -> switchUi(true)
            inboxVisible -> switchUi(true)
            settingsVisible -> switchUi(true)
            browseVisible -> switchUi(true)
            guideVisible -> super.onBackPressed()
            !homeVisible -> switchUi(true)
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------------
    // Remote capture page (v0.5 first slice): live view + shutter + exposure readout.
    // ---------------------------------------------------------------------

    private fun formatShutterShort(raw: Long): String {
        if (raw <= 0) return "—"
        val sec = raw / 10000.0
        return if (sec >= 1.0) "%.1f s".format(Locale.US, sec) else "1/${Math.round(1.0 / sec)}"
    }

    private fun exposureModeShort(raw: Long): String = when (raw) {
        1L -> "M"
        3L -> "A"
        4L -> "S"
        2L, 5L, 6L, 7L, 39L, 40L, 41L, 42L, 43L -> "P"
        in 8L..38L -> "SCN"
        else -> "—"
    }

    private fun updateRemoteExposureTiles(iso: Long?, shutter: Long?, aperture: Long?, ev: Long?, mode: String?) {
        remoteModeValue?.text = mode ?: "—"
        remoteShutterValue?.text = if (shutter != null) formatShutterShort(shutter) else "—"
        remoteApertureValue?.text = if (aperture != null && aperture > 0) "F%.1f".format(Locale.US, aperture / 100.0) else "—"
        remoteIsoValue?.text = if (iso != null) iso.toString() else "—"
        remoteEvValue?.text = if (ev != null) "%+.1f".format(Locale.US, ev / 1000.0) else "—"
        remoteWbValue?.text = "—"
    }

    private fun resetRemoteTiles() {
        remoteModeValue?.text = "—"
        remoteShutterValue?.text = "—"
        remoteApertureValue?.text = "—"
        remoteIsoValue?.text = "—"
        remoteEvValue?.text = "—"
        remoteWbValue?.text = "—"
    }

    private fun refreshRemoteLastThumb() {
        val iv = remoteLastThumb ?: return
        val f = File(filesDir, "g2_last_capture.jpg")
        if (!f.exists()) {
            if (remoteLastThumbModified != -1L) {
                remoteLastThumbModified = -1L
                iv.setImageResource(R.drawable.ic_target)
                iv.setColorFilter(Color.parseColor("#DDFB67"))
            }
            return
        }
        val lm = f.lastModified()
        if (lm == remoteLastThumbModified) return
        remoteLastThumbModified = lm
        val bmp = BitmapFactory.decodeFile(f.absolutePath)
        if (bmp != null) {
            iv.clearColorFilter()
            iv.setImageBitmap(bmp)
        } else {
            iv.setImageResource(R.drawable.ic_target)
            iv.setColorFilter(Color.parseColor("#DDFB67"))
        }
    }

    private fun buildRemoteUi(): LinearLayout {
        val ink = "#101113"
        val paper = "#F5F2EA"
        val signal = "#DDFB67"
        val muted = "#A7AA9F"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(ink))
            visibility = View.GONE
        }

        // Top bar: round back / Z 30 + 遥控拍摄 / connected pill
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        header.addView(roundIconButton(R.drawable.ic_back, paper, "#1D211B", "#353B31", 42) { switchUi(true) })
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        remoteDeviceText = TextView(this).apply {
            text = "Z 30"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(paper))
            gravity = Gravity.CENTER
        }
        titleCol.addView(remoteDeviceText)
        titleCol.addView(TextView(this).apply {
            text = "遥控拍摄"
            textSize = 10.5f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        remoteConnBadge = TextView(this).apply {
            text = "● 已连接"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(signal))
            background = roundedBg("#1D211B", 100, "#353B31")
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        header.addView(remoteConnBadge)
        root.addView(header)

        // Rounded live-view card with overlays
        val previewWrap = FrameLayout(this).apply {
            background = roundedBg("#0C100B", 22, "#2B3327")
            clipToOutline = true
        }
        remoteImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "遥控取景画面"
        }
        previewWrap.addView(remoteImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        remotePreviewHint = TextView(this).apply {
            text = "正在启动取景…"
            textSize = 13f
            setTextColor(Color.parseColor("#C9CCBF"))
            gravity = Gravity.CENTER
        }
        previewWrap.addView(remotePreviewHint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        previewWrap.addView(TextView(this).apply {
            text = "实时取景"
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(paper))
            background = roundedBg("#66000000", 100)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(12)
            topMargin = dp(12)
        })
        remoteStateBadge = TextView(this).apply {
            text = "● 等待取景"
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(signal))
            background = roundedBg("#66000000", 100)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        previewWrap.addView(remoteStateBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(12)
            topMargin = dp(12)
        })
        remoteLiveInfo = TextView(this).apply {
            text = "640×424"
            textSize = 10.5f
            setTextColor(Color.parseColor("#F5F2EA"))
        }
        previewWrap.addView(remoteLiveInfo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = dp(12)
            bottomMargin = dp(12)
        })
        previewWrap.addView(TextView(this).apply {
            text = "本机预览"
            textSize = 10.5f
            setTextColor(Color.parseColor("#D7DACF"))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(12)
            bottomMargin = dp(12)
        })
        root.addView(previewWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
            topMargin = dp(2)
        })

        // Caption + retry
        val capRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(8), dp(18), dp(2))
        }
        remoteStatusText = TextView(this).apply {
            text = "实时取景仅在手机本地显示"
            textSize = 11f
            setTextColor(Color.parseColor(muted))
            maxLines = 2
        }
        capRow.addView(remoteStatusText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        remoteRetryBtn = textAction("重新取景", signal, 11.5f) {
            if (!busy && client?.sessionOpen == true) startRemoteSession()
        }.apply { visibility = View.GONE }
        capRow.addView(remoteRetryBtn)
        root.addView(capRow)

        // Mode toggle: 照片 active, 视频 not supported yet (truthful click hint)
        val modeWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(6), dp(18), 0)
        }
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg("#1D211B", 100)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        seg.addView(TextView(this).apply {
            text = "照片"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(ink))
            background = roundedBg("#F5F2EA", 100)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(8), dp(24), dp(8))
        })
        seg.addView(TextView(this).apply {
            text = "视频"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#8E9585"))
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(8), dp(24), dp(8))
            setOnClickListener {
                Toast.makeText(this@MainActivity, "录像暂未支持；当前只做照片遥控。", Toast.LENGTH_SHORT).show()
            }
        })
        modeWrap.addView(seg)
        root.addView(modeWrap)

        // Six parameter tiles
        val paramRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(10), dp(16), 0)
        }
        fun addTile(label: String, initial: String, lime: Boolean = false): TextView {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundedBg(if (lime) signal else "#1D211B", 15)
                setPadding(dp(3), dp(8), dp(3), dp(8))
            }
            box.addView(TextView(this).apply {
                text = label
                textSize = 8.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (lime) ink else "#9FA495"))
                gravity = Gravity.CENTER
                maxLines = 1
            })
            val value = TextView(this).apply {
                text = initial
                textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (lime) ink else paper))
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(2), 0, 0)
            }
            box.addView(value)
            paramRow.addView(box, LinearLayout.LayoutParams(0, dp(57), 1f).apply {
                if (paramRow.childCount > 0) leftMargin = dp(5)
            })
            return value
        }
        remoteModeValue = addTile("曝光模式", "—", lime = true)
        remoteShutterValue = addTile("快门", "—")
        remoteApertureValue = addTile("光圈", "—")
        remoteIsoValue = addTile("ISO", "—")
        remoteEvValue = addTile("补偿", "—")
        remoteWbValue = addTile("白平衡", "—")
        root.addView(paramRow)

        // Main controls: AF / white shutter ring / last capture
        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(10), dp(24), 0)
        }
        val afCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val afBtn = FrameLayout(this).apply {
            background = roundedBg("#1D211B", 100, "#353B31")
            isClickable = true
            setOnClickListener {
                Toast.makeText(this@MainActivity, "自动对焦按钮暂未接入；请在相机上按 AF 或半按快门。", Toast.LENGTH_LONG).show()
            }
            addView(TextView(this@MainActivity).apply {
                text = "AF"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(paper))
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        afCol.addView(afBtn, LinearLayout.LayoutParams(dp(64), dp(64)))
        afCol.addView(TextView(this).apply {
            text = "对焦"
            textSize = 10.5f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        ctrlRow.addView(afCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val shutterCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val shutter = FrameLayout(this).apply {
            background = ovalBg(ink, "#F7F4EA", 3)
            isClickable = true
            contentDescription = "拍照"
            setOnClickListener { remoteShutter() }
            addView(View(this@MainActivity).apply { background = ovalBg("#F7F4EA") }, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        }
        remoteShutterBtn = shutter
        shutterCol.addView(shutter, LinearLayout.LayoutParams(dp(92), dp(92)))
        shutterCol.addView(TextView(this).apply {
            text = "拍照"
            textSize = 10.5f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        })
        ctrlRow.addView(shutterCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))

        val recentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        remoteLastThumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg("#1D211B", 16, "#353B31")
            clipToOutline = true
            contentDescription = "最近拍摄"
            setOnClickListener { openInboxPage() }
        }
        remoteLastThumbModified = -1L
        remoteLastThumb?.setImageResource(R.drawable.ic_target)
        remoteLastThumb?.setColorFilter(Color.parseColor("#DDFB67"))
        recentCol.addView(remoteLastThumb, LinearLayout.LayoutParams(dp(58), dp(58)))
        recentCol.addView(TextView(this).apply {
            text = "最近拍摄"
            textSize = 10.5f
            setTextColor(Color.parseColor(muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        ctrlRow.addView(recentCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(ctrlRow)

        root.addView(TextView(this).apply {
            text = "保持相机开机 · 取景期间屏幕常亮   已开启"
            textSize = 10.5f
            setTextColor(Color.parseColor("#8E9585"))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "相机需在 P/A/S/M 照片模式。EV / ISO / 快门 / 光圈在此页只读；调整在调试页。"
            textSize = 10.5f
            setTextColor(Color.parseColor("#777D70"))
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(dp(24), dp(5), dp(24), dp(12))
        })
        return root
    }

    private fun openRemotePage() {
        if (busy || reconnecting || client?.sessionOpen != true) return
        val q = loadG1dQueue()
        if (q != null && q.index < q.items.size) return
        hideAllPages()
        remoteRoot.visibility = View.VISIBLE
        remoteVisible = true
        remoteLiveWanted = false
        remotePendingCapture = false
        remoteAutoResumeLive = false
        remoteDeviceText?.text = client?.deviceInfo?.model?.trim()?.takeIf { it.isNotBlank() } ?: "Z 30"
        remoteConnBadge?.text = "● 已连接"
        remoteConnBadge?.setTextColor(Color.parseColor("#DDFB67"))
        remoteStateBadge?.text = "● 等待取景"
        remoteStateBadge?.setTextColor(Color.parseColor("#DDFB67"))
        resetRemoteTiles()
        remoteLiveInfo?.text = "640×424"
        remotePreviewHint?.visibility = View.VISIBLE
        remotePreviewHint?.text = "正在启动取景…"
        remoteStatusText?.text = "正在启动取景（首次约 2–10 秒）…"
        remoteRetryBtn?.visibility = View.GONE
        remoteImage?.setImageDrawable(null)
        remoteLastThumbModified = -1L
        refreshRemoteLastThumb()
        updateControls()
        startRemoteSession()
    }

    private fun refreshRemoteControls() {
        if (!remoteVisible) return
        val connected = client?.sessionOpen == true
        val canShoot = connected && (remoteLiveWanted || (!busy && !remotePendingCapture))
        remoteShutterBtn?.isEnabled = canShoot
        remoteShutterBtn?.alpha = if (canShoot) 1f else 0.4f
        remoteConnBadge?.text = when {
            reconnecting -> "● 重连中"
            connected -> "● 已连接"
            else -> "● 未连接"
        }
        remoteConnBadge?.setTextColor(Color.parseColor(when {
            reconnecting -> "#E8C36A"
            connected -> "#DDFB67"
            else -> "#A7AA9F"
        }))
        remoteRetryBtn?.visibility = if (!busy) View.VISIBLE else View.GONE
        remoteRetryBtn?.isEnabled = connected && !busy
        remoteRetryBtn?.alpha = if (connected && !busy) 1f else 0.45f
        if (reconnecting) {
            remoteStatusText?.text = "连接断开，正在自动重连…"
            remoteStateBadge?.text = "● 重连中"
            remoteStateBadge?.setTextColor(Color.parseColor("#E8C36A"))
        }
        if (!connected && !reconnecting) {
            remotePreviewHint?.visibility = View.VISIBLE
            remotePreviewHint?.text = "连接已断开"
            remoteStateBadge?.text = "● 未连接"
            remoteStateBadge?.setTextColor(Color.parseColor("#A7AA9F"))
        }
        refreshRemoteLastThumb()
    }

    private fun startRemoteSession() {
        if (!remoteVisible || busy || reconnecting) return
        val c = client ?: return
        if (!c.sessionOpen) return
        remoteLiveWanted = true
        remotePendingCapture = false
        runTask("遥控取景") {
            try {
                // Read-only exposure readout first; then one live loop until the user shoots/leaves.
                try {
                    var iso: Long? = null
                    var shutter: Long? = null
                    var aperture: Long? = null
                    for (code in listOf(0x500F, 0x500D, 0x5007)) {
                        try {
                            val desc = c.getDevicePropDesc(code)
                            val value = decodePtpInt(c.getDevicePropValueRaw(code), desc.dataType)
                            when (code) {
                                0x500F -> iso = value
                                0x500D -> shutter = value
                                0x5007 -> aperture = value
                            }
                        } catch (e: Exception) {
                            // An unsupported readout must not prevent live view.
                        }
                    }
                    var ev: Long? = null
                    try {
                        val evDesc = c.getDevicePropDesc(0x5010)
                        ev = decodePtpInt(c.getDevicePropValueRaw(0x5010), evDesc.dataType)
                    } catch (_: Exception) {
                    }
                    var mode: String? = null
                    try {
                        // PTP: 0x500E = ExposureProgramMode; 0x500A is FocusMode (returns a
                        // Nikon vendor focus value on this Z 30, e.g. 0x8012).
                        val md = c.getDevicePropDesc(0x500E)
                        val rawMode = decodePtpInt(c.getDevicePropValueRaw(0x500E), md.dataType)
                        mode = exposureModeShort(rawMode)
                        appendLog("遥控：曝光模式 0x500E raw=$rawMode → $mode")
                    } catch (_: Exception) {
                    }
                    runOnUiThread { if (remoteVisible) updateRemoteExposureTiles(iso, shutter, aperture, ev, mode) }
                } catch (e: Exception) {
                    runOnUiThread { if (remoteVisible) resetRemoteTiles() }
                }
                if (!remoteLiveWanted || !remoteVisible) return@runTask
                runOnUiThread {
                    if (remoteVisible) {
                        remotePreviewHint?.visibility = View.VISIBLE
                        remotePreviewHint?.text = "正在启动取景…"
                        remoteLiveInfo?.text = "启动取景…"
                        remoteStateBadge?.text = "● 等待取景"
                    }
                }
                appendLog("遥控取景：StartLiveView（相机需在 P/A/S/M 照片模式）")
                c.startLiveView()
                runOnUiThread {
                    if (remoteVisible) {
                        remoteStateBadge?.text = "● 取景中"
                        remoteStateBadge?.setTextColor(Color.parseColor("#DDFB67"))
                    }
                }
                setStatus("取景中…")
                runOnUiThread { if (remoteVisible) remoteStatusText?.text = "实时取景仅在手机本地显示" }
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
                        val info = "${bmp.width}×${bmp.height} · ${"%.1f".format(Locale.US, fps)} fps"
                        runOnUiThread { if (remoteVisible) remoteLiveInfo?.text = info }
                    }
                }
                runOnUiThread {
                    if (remoteVisible) {
                        remoteStateBadge?.text = "● 取景停止"
                        remoteStatusText?.text = "取景已停止 · 帧 $frameCount"
                        remoteLiveInfo?.text = "640×424"
                    }
                }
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
        remoteStateBadge?.text = "● 拍摄中"
        remoteStateBadge?.setTextColor(Color.parseColor("#DDFB67"))
        runG2Capture()
    }

    private fun openTransferPage() {
        if (!::transferRoot.isInitialized) return
        hideAllPages()
        transferRoot.visibility = View.VISIBLE
        transferVisible = true
        transferListScroll?.scrollTo(0, 0)
        refreshTransferUi()
    }

    private fun transferKindShort(kind: String): String = when (kind) {
        "JPEG" -> "JPG"
        "NEF" -> "RAW"
        "VIDEO" -> "MOV"
        else -> "FILE"
    }

    private fun transferKindBg(kind: String): String = when (kind) {
        "JPEG" -> "#DED3B4"
        "NEF" -> "#C9D4B9"
        "VIDEO" -> "#1E2823"
        else -> "#ECE7DC"
    }

    private fun transferKindFg(kind: String): String = when (kind) {
        "VIDEO" -> "#F5F2EA"
        else -> "#3B3D2E"
    }

    private fun buildTransferUi(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F3F0E7"))
            visibility = View.GONE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        header.addView(roundIconButton(R.drawable.ic_back, "#101113", "#FFFDF8", "#E2DCCF", 40) { switchUi(true) })
        header.addView(TextView(this).apply {
            text = "传输"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        transferCancelBtn = textAction("取消", "#5D6454", 13f) { confirmCancelTransfer() }
        header.addView(transferCancelBtn)
        root.addView(header)

        transferListScroll = ScrollView(this).apply { isFillViewport = true }
        transferContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(2), dp(18), dp(16))
        }
        transferListScroll!!.addView(transferContent!!, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(transferListScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        transferBottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(14))
        }
        root.addView(transferBottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    private fun transferPillButton(label: String, bg: String, fg: String, border: String? = null, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(fg))
            background = roundedBg(bg, 18, border)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setOnClickListener { onClick() }
        }

    private fun refreshTransferUi() {
        if (!transferVisible || isFinishing || isDestroyed) return
        val content = transferContent ?: return
        val bottom = transferBottom ?: return
        val q = loadG1dQueue()
        val scrollY = transferListScroll?.scrollY ?: 0
        content.removeAllViews()
        bottom.removeAllViews()
        if (q == null || q.index >= q.items.size) {
            transferCancelBtn?.isEnabled = false
            transferCancelBtn?.alpha = 0.4f
            content.addView(TextView(this).apply {
                text = "没有进行中的传输。"
                textSize = 14f
                setTextColor(Color.parseColor("#5D6454"))
                setPadding(0, dp(40), 0, 0)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            bottom.addView(transferPillButton("返回相机", "#101113", "#F7F4EA") { switchUi(true) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
            return
        }
        transferCancelBtn?.isEnabled = true
        transferCancelBtn?.alpha = 1f
        val items = q.items
        val n = items.size
        val idx = q.index.coerceIn(0, n - 1)
        val total = items.sumOf { it.size }.coerceAtLeast(1L)
        val savedBytes = items.take(idx).sumOf { it.size }
        val cur = items[idx]
        val part = g1dPartFile.length().coerceIn(0L, cur.size)
        val progressBytes = (savedBytes + part).coerceAtMost(total)
        val pct = ((progressBytes.toDouble() / total) * 100.0).toInt().coerceIn(0, 100)
        val itemPct = if (cur.size > 0) ((part.toDouble() / cur.size) * 100.0).toInt().coerceIn(0, 100) else 0
        val connected = client?.sessionOpen == true
        val active = busy && connected
        val connecting = busy && !connected
        val autoReconnecting = reconnecting || pendingAutoReconnect
        val interrupted = !active && (!connected || connecting || autoReconnecting)
        val paused = !active && !interrupted

        // Eyebrow + hero
        content.addView(TextView(this).apply {
            text = if (active) "正在接收 · 请保持相机开机" else "已暂停 · 进度已保留"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#5D6454"))
            letterSpacing = 0.03f
            setPadding(dp(2), dp(6), 0, 0)
        })
        content.addView(TextView(this).apply {
            text = when {
                active -> "原片，正在回来"
                interrupted -> "连接断了一下，\n不用重来。"
                else -> "已暂停，\n进度已保留。"
            }
            textSize = 34f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            setLineSpacing(0f, 0.95f)
            setPadding(0, dp(6), 0, 0)
        })
        content.addView(TextView(this).apply {
            text = when {
                active -> "${n} 项中的第 ${idx + 1} 项。中途断开也不会从头再来。"
                interrupted -> "${idx} 项原片已经安全保存。重新连上 Z 30 后，从这里继续。"
                else -> "${idx} 项原片已经安全保存。点“继续传输”，从这里接着收。"
            }
            textSize = 12.5f
            setTextColor(Color.parseColor("#4D5545"))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(8), 0, 0)
        })

        if (interrupted) {
            val banner = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg("#FFF3D6", 20, "#EED9AB")
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            banner.addView(TextView(this).apply {
                text = "!"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#7A4E12"))
                gravity = Gravity.CENTER
                background = ovalBg("#F5D88F")
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            val bt = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
            }
            bt.addView(TextView(this).apply {
                text = if (autoReconnecting || connecting) "正在重新连接 Z 30" else "相机连接已断开"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#3D321F"))
            })
            bt.addView(TextView(this).apply {
                text = "可能是相机休眠、Wi‑Fi 切换或距离过远。确认相机仍开机，并确认手机仍连着 Z 30 的 Wi‑Fi。"
                textSize = 10.5f
                setTextColor(Color.parseColor("#6E5B38"))
                setLineSpacing(dp(2).toFloat(), 1.0f)
                setPadding(0, dp(3), 0, 0)
            })
            banner.addView(bt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            content.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        }

        // Progress card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 26)
            setPadding(dp(18), dp(16), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        val pctRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pctRow.addView(TextView(this).apply {
            text = "$pct%"
            textSize = 42f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            includeFontPadding = false
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        rightCol.addView(TextView(this).apply {
            text = if (active) "剩余 ${n - idx} 项" else "已保存 $idx / $n"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            gravity = Gravity.END
        })
        rightCol.addView(TextView(this).apply {
            text = when {
                active -> "连接稳定"
                interrupted -> "本地副本安全\n校验已通过"
                else -> "进度已保留\n可继续传输"
            }
            textSize = 10.5f
            setTextColor(Color.parseColor("#6B705F"))
            gravity = Gravity.END
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(3), 0, 0)
        })
        pctRow.addView(rightCol)
        card.addView(pctRow)

        val track = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg("#E9E3D6", 100)
            clipToOutline = true
        }
        val fillWeight = if (pct <= 0) 0f else pct.toFloat().coerceAtLeast(2f)
        track.addView(View(this).apply { background = roundedBg("#C7E24F", 100) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, fillWeight))
        track.addView(View(this), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100f - fillWeight).coerceAtLeast(0f)))
        card.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(7)).apply { topMargin = dp(12) })

        val bytesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        bytesRow.addView(TextView(this).apply {
            text = "${fmtSize(progressBytes)} / ${fmtSize(total)}"
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#3E4D2A"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bytesRow.addView(TextView(this).apply {
            text = "$idx 项已保存"
            textSize = 11f
            setTextColor(Color.parseColor("#5D6454"))
        })
        card.addView(bytesRow)
        content.addView(card)

        // Item list card
        val listCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 24)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        for (i in 0 until n) {
            val item = items[i]
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val thumb = FrameLayout(this).apply {
                background = roundedBg(transferKindBg(item.kind), 12)
                addView(TextView(this@MainActivity).apply {
                    text = transferKindShort(item.kind)
                    textSize = 9f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor(transferKindFg(item.kind)))
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            row.addView(thumb, LinearLayout.LayoutParams(dp(42), dp(42)))
            val tc = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
            }
            tc.addView(TextView(this).apply {
                text = item.filename
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#101113"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            tc.addView(TextView(this).apply {
                text = "${fmtSize(item.size)} · ${when (item.kind) { "NEF" -> "RAW"; "VIDEO" -> "视频"; else -> "JPEG" }}"
                textSize = 10f
                setTextColor(Color.parseColor("#77766F"))
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(tc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val statusCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            when {
                i < idx -> {
                    statusCol.addView(TextView(this).apply {
                        text = "✓ 已保存"
                        textSize = 11.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.parseColor("#4D6B24"))
                    })
                }
                i == idx -> {
                    statusCol.addView(TextView(this).apply {
                        text = if (active) "${itemPct}%" else "已暂停"
                        textSize = 12f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.parseColor(if (active) "#101113" else "#8A8B80"))
                    })
                    if (!active) {
                        statusCol.addView(TextView(this).apply {
                            text = "${fmtSize(part)} 已下载"
                            textSize = 9f
                            setTextColor(Color.parseColor("#8A8B80"))
                            setPadding(0, dp(2), 0, 0)
                        })
                    }
                }
                else -> {
                    row.alpha = if (interrupted || paused) 0.6f else 0.82f
                    statusCol.addView(TextView(this).apply {
                        text = "等待中"
                        textSize = 11f
                        setTextColor(Color.parseColor("#8A8B80"))
                    })
                }
            }
            row.addView(statusCol)
            listCard.addView(row)
            if (i < n - 1) {
                listCard.addView(View(this).apply { setBackgroundColor(Color.parseColor("#EFEADD")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    leftMargin = dp(64)
                    rightMargin = dp(12)
                })
            }
        }
        content.addView(listCard)

        content.addView(TextView(this).apply {
            text = "✓  每项传输完成后都会校验并写入相册 / 收件箱；未完成文件不会出现在相册里。"
            textSize = 10.5f
            setTextColor(Color.parseColor("#5D6454"))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(dp(2), dp(12), dp(2), 0)
        })

        // Bottom actions
        if (active) {
            val pauseLabel = if (g1dPauseRequested) "正在暂停…" else "暂停传输"
            val pauseBtn = transferPillButton(pauseLabel, "#FFFDF8", "#101113", "#DCD6C8") {
                if (!g1dPauseRequested && !busy) {
                    g1dPauseRequested = true
                    appendLog("G1d 暂停请求：当前块结束后暂停；进度保留")
                    refreshTransferUi()
                } else if (!g1dPauseRequested) {
                    g1dPauseRequested = true
                    appendLog("G1d 暂停请求：当前块结束后暂停；进度保留")
                    refreshTransferUi()
                }
            }
            pauseBtn.isEnabled = !g1dPauseRequested
            pauseBtn.alpha = if (g1dPauseRequested) 0.6f else 1f
            bottom.addView(pauseBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        } else if (interrupted) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val later = transferPillButton("稍后继续", "#FFFDF8", "#101113", "#DCD6C8") { switchUi(true) }
            row.addView(later, LinearLayout.LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(8) })
            val retryLabel = when {
                autoReconnecting || connecting -> "正在重连…"
                else -> "重新连接 Z 30"
            }
            val retry = transferPillButton(retryLabel, "#101113", "#F7F4EA") { transferRetryConnection() }
            retry.isEnabled = !autoReconnecting && !connecting && !busy && !reconnecting
            retry.alpha = if (retry.isEnabled) 1f else 0.55f
            row.addView(retry, LinearLayout.LayoutParams(0, dp(50), 1.45f))
            bottom.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val later = transferPillButton("稍后继续", "#FFFDF8", "#101113", "#DCD6C8") { switchUi(true) }
            row.addView(later, LinearLayout.LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(8) })
            val cont = transferPillButton("继续传输", "#101113", "#DDFB67") {
                if (!busy && client?.sessionOpen == true) runG1dCollect(30)
            }
            cont.isEnabled = !busy && connected
            cont.alpha = if (cont.isEnabled) 1f else 0.55f
            row.addView(cont, LinearLayout.LayoutParams(0, dp(50), 1.45f))
            bottom.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        transferListScroll?.post { transferListScroll?.scrollTo(0, scrollY) }
    }

    private fun transferRetryConnection() {
        if (busy) return
        if (client?.sessionOpen == true) {
            if (loadG1dQueue()?.let { it.index < it.items.size } == true) runG1dCollect(30)
            return
        }
        if (reconnecting) return
        if (currentWifiNetwork() == null) {
            Toast.makeText(this, "请先在系统 Wi‑Fi 里连接 Z 30 的热点，再点重新连接。", Toast.LENGTH_LONG).show()
            return
        }
        resumeQueueAfterConnect = true
        connectManual()
    }

    private fun confirmCancelTransfer() {
        val pending = loadG1dQueue()?.let { it.index < it.items.size } == true
        if (!pending) {
            switchUi(true)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("取消本次传输？")
            .setMessage("已保存的项会保留；未完成的队列和临时进度会清空，之后需要重新选择。")
            .setNegativeButton("继续传输", null)
            .setPositiveButton("取消传输") { _, _ ->
                if (busy) {
                    g1dCancelRequested = true
                    g1dPauseRequested = true
                    appendLog("G1d 取消请求：当前块结束后停止并清空未完成队列")
                } else {
                    autoReconnectWanted = false
                    pendingAutoReconnect = false
                    clearG1dQueueFiles()
                    clearG1dStateFiles()
                    g1dPauseRequested = false
                    g1dCancelRequested = false
                    g1dUserPaused = false
                    appendLog("G1d 已取消：已保存的项保留；未完成队列已清空。")
                    setStatus("G1d 已取消")
                    switchUi(true)
                }
            }
            .show()
    }


    // ---------------------------------------------------------------------
    // Inbox / recent receives page (v0.6 first slice)
    // ---------------------------------------------------------------------

    private fun inboxKey(e: G1HistoryEntry): String = "${e.ts}|${e.uri}|${e.filename}"

    private fun buildInboxUi(): LinearLayout {
        val ink = Color.parseColor("#101113")
        val muted = Color.parseColor("#77766F")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F3F0E7"))
            visibility = View.GONE
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        header.addView(roundIconButton(R.drawable.ic_back, "#101113", "#FFFDF8", "#E2DCCF", 40) { switchUi(true) })
        val hc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        hc.addView(TextView(this).apply {
            text = "最近接收"
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#5D6454"))
        })
        hc.addView(TextView(this).apply {
            text = "收件箱"
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
            includeFontPadding = false
        })
        header.addView(hc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inboxManageBtn = textAction("管理", "#3E4D2A", 13f) { showInboxManageDialog() }
        header.addView(inboxManageBtn)
        root.addView(header)

        // Saved banner (this session's latest batch)
        inboxBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#E9EFD9", 24, "#D7E2BF")
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val checkCircle = FrameLayout(this).apply {
            background = ovalBg("#101113")
            addView(iconView(R.drawable.ic_check, "#DDFB67", 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        inboxBanner!!.addView(checkCircle, LinearLayout.LayoutParams(dp(38), dp(38)))
        val bannerText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        inboxBannerTitle = TextView(this).apply {
            text = "本次 0 项已接收"
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
        }
        bannerText.addView(inboxBannerTitle)
        inboxBannerSub = TextView(this).apply {
            text = "相册「NikonLink」· 清理 App 数据不影响系统相册"
            textSize = 10.5f
            setTextColor(Color.parseColor("#4D5545"))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(3), 0, 0)
        }
        bannerText.addView(inboxBannerSub)
        inboxBanner!!.addView(bannerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(inboxBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
            topMargin = dp(12)
        })

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in listOf("batch" to "本次拍摄", "all" to "全部", "photo" to "照片", "video" to "视频")) {
            val chip = TextView(this).apply {
                text = label
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(7) }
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
            setPadding(dp(14), dp(2), dp(14), dp(6))
        }
        inboxEmpty = TextView(this).apply {
            text = "还没有接收记录。\n回到相机页连接并收新片后，这里会按时间列出。"
            textSize = 13f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(dp(16), dp(60), dp(16), dp(60))
        }
        listScroll.addView(inboxList, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        inboxMoreBtn = Button(this).apply {
            text = "显示更多"
            isAllCaps = false
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#3E4D2A"))
            background = null
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnClickListener { loadMoreInbox() }
            visibility = View.GONE
        }

        inboxFootText = TextView(this).apply {
            text = "本地副本 — · 清理 App 数据不影响系统相册原片"
            textSize = 10.5f
            setTextColor(Color.parseColor("#6B705F"))
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(dp(20), dp(4), dp(20), dp(2))
        }
        root.addView(inboxFootText)

        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(2), dp(14), dp(14))
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#101113", 28)
            setPadding(dp(16), dp(12), dp(12), dp(12))
        }
        val bottomText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inboxSelText = TextView(this).apply {
            text = "已选 0 项"
            textSize = 15.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F7F4EA"))
        }
        bottomText.addView(inboxSelText)
        inboxSelDetail = TextView(this).apply {
            text = "点按卡片打开；点右上角圆圈选择"
            textSize = 10f
            setTextColor(Color.parseColor("#AEB3A6"))
            maxLines = 2
            setPadding(0, dp(3), 0, 0)
        }
        bottomText.addView(inboxSelDetail)
        bottom.addView(bottomText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inboxShareBtn = homePrimaryButton("分享") { shareInboxSelection() }.apply {
            textSize = 14f
            setPadding(dp(22), dp(11), dp(22), dp(11))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44))
        }
        bottom.addView(inboxShareBtn)
        bottomWrap.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bottomWrap)

        updateInboxChips()
        return root
    }

    private fun readG1dBatchStart(): Long? =
        runCatching { File(filesDir, "g1d_batch_start").readText().trim().toLongOrNull() }.getOrNull()

    /** Entries from the current receive batch. Prefer persisted batch start; old data uses a contiguous 5-min cluster. */
    private fun latestBatchOf(entries: List<G1HistoryEntry>): List<G1HistoryEntry> {
        if (entries.isEmpty()) return emptyList()
        val start = readG1dBatchStart()
        if (start != null && start > 0) return entries.filter { it.ts >= start }
        val sorted = entries.filter { it.ts > 0 }.sortedByDescending { it.ts }
        if (sorted.isEmpty()) return emptyList()
        val batch = ArrayList<G1HistoryEntry>()
        var prev = sorted[0].ts
        batch.add(sorted[0])
        for (e in sorted.drop(1)) {
            if (prev - e.ts <= 300_000L) {
                batch.add(e)
                prev = e.ts
            } else break
        }
        return batch
    }

    private fun inboxLatestBatch(): List<G1HistoryEntry> = latestBatchOf(inboxAll)

    private fun updateInboxChips() {
        val batchCount = inboxLatestBatch().size
        val labels = mapOf("batch" to "本次拍摄 $batchCount", "all" to "全部", "photo" to "照片", "video" to "视频")
        for ((key, chip) in inboxChips) {
            val selected = key == inboxFilter
            chip.text = labels[key] ?: key
            chip.background = if (selected) {
                roundedBg("#101113", 100)
            } else {
                roundedBg("#F7F4EC", 100, "#DCD6C8")
            }
            chip.setTextColor(Color.parseColor(if (selected) "#FFFDF8" else "#4D5545"))
        }
    }

    private fun inboxFilteredItems(): List<G1HistoryEntry> = when (inboxFilter) {
        "batch" -> inboxLatestBatch()
        "photo" -> inboxAll.filter { it.kind == "JPEG" || it.kind == "NEF" }
        "raw" -> inboxAll.filter { it.kind == "NEF" }
        "video" -> inboxAll.filter { it.kind == "VIDEO" }
        else -> inboxAll
    }

    private fun applyInboxFilter(key: String) {
        if (busy) return
        if (key != inboxFilter) {
            inboxSelected.clear()
            inboxShowCount = 24
        }
        inboxFilter = key
        updateInboxChips()
        rebuildInboxList()
    }

    private fun rebuildInboxList() {
        inboxFiltered = inboxFilteredItems()
        inboxThumbGeneration++
        inboxImageViews.clear()
        inboxCardRoots.clear()
        inboxCardBadges.clear()
        inboxList.removeAllViews()
        if (inboxFiltered.isEmpty()) {
            inboxList.addView(inboxEmpty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            refreshInboxUi()
            return
        }
        val shown = inboxFiltered.take(inboxShowCount)
        var i = 0
        while (i < shown.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
            }
            var added = 0
            while (added < 2 && i < shown.size) {
                val card = buildInboxCard(shown[i])
                row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (added == 0) rightMargin = dp(10)
                })
                added++
                i++
            }
            while (added < 2) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                added++
            }
            inboxList.addView(row)
        }
        if (inboxFiltered.size > shown.size) {
            inboxMoreBtn.text = "显示更多（剩余 ${inboxFiltered.size - shown.size} 项）"
            inboxMoreBtn.visibility = View.VISIBLE
            inboxMoreBtn.isEnabled = !busy
            inboxList.addView(inboxMoreBtn)
        } else {
            inboxMoreBtn.visibility = View.GONE
        }
        startInboxThumbLoader(shown)
        refreshInboxUi()
    }

    private fun buildInboxCard(e: G1HistoryEntry): LinearLayout {
        val key = inboxKey(e)
        val selected = key in inboxSelected
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#FFFDF8", 20, if (selected) "#101113" else "#E6E0D2")
            clipToOutline = true
            isClickable = true
            setOnClickListener { openHistoryItem(e) }
            setOnLongClickListener {
                toggleInboxSelection(e)
                true
            }
        }
        inboxCardRoots[key] = card

        val imageFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(when (e.kind) { "VIDEO" -> "#1E2823"; "NEF" -> "#D8C7A2"; else -> "#ECE7DC" }))
        }
        imageFrame.addView(TextView(this).apply {
            text = when (e.kind) { "VIDEO" -> "▶"; "NEF" -> "NEF"; else -> "JPEG" }
            textSize = if (e.kind == "NEF") 24f else 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(when (e.kind) { "VIDEO" -> "#F5F2EA"; "NEF" -> "#5B4A2A"; else -> "#77766F" }))
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (e.kind != "NEF" && e.uri.startsWith("content://")) {
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = e.filename
            }
            inboxImageViews[key] = iv
            imageFrame.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            inboxThumbs[key]?.let { iv.setImageBitmap(it) }
        }
        imageFrame.addView(TextView(this).apply {
            text = when (e.kind) { "NEF" -> "NEF · RAW"; "VIDEO" -> "MOV"; "JPEG" -> "JPEG"; else -> "FILE" }
            textSize = 9f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFFDF8"))
            background = roundedBg("#CC101113", 8)
            setPadding(dp(7), dp(3), dp(7), dp(3))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = dp(8)
            bottomMargin = dp(8)
        })
        if (e.kind == "VIDEO") {
            imageFrame.addView(TextView(this).apply {
                text = "▶"
                textSize = 14f
                setTextColor(Color.parseColor("#FFFDF8"))
                gravity = Gravity.CENTER
                background = ovalBg("#66000000", "#FFFDF8", 1)
            }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        }
        val checkArea = FrameLayout(this).apply {
            isClickable = true
            contentDescription = "选择 ${e.filename}"
            setOnClickListener { toggleInboxSelection(e) }
        }
        val badge = TextView(this).apply {
            text = if (selected) "✓" else ""
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#101113"))
            background = if (selected) ovalBg("#DDFB67") else ovalBg("#66000000", "#FFFDF8", 1)
        }
        inboxCardBadges[key] = badge
        checkArea.addView(badge, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(5)
            rightMargin = dp(5)
        })
        imageFrame.addView(checkArea, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(2)
            rightMargin = dp(2)
        })
        card.addView(imageFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(154)))

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        info.addView(TextView(this).apply {
            text = e.filename
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101113"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        info.addView(TextView(this).apply {
            text = "${fmtSize(e.size)} · ${when (e.kind) { "NEF" -> "RAW"; "VIDEO" -> "视频"; else -> "JPEG" }}"
            textSize = 10f
            setTextColor(Color.parseColor("#77766F"))
            setPadding(0, dp(3), 0, 0)
        })
        info.addView(TextView(this).apply {
            text = "● 已保存到${inboxDestination(e.kind)}"
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#4D6B24"))
            maxLines = 1
            setPadding(0, dp(3), 0, 0)
        })
        card.addView(info)
        return card
    }

    private fun toggleInboxSelection(e: G1HistoryEntry) {
        val key = inboxKey(e)
        if (key in inboxSelected) inboxSelected.remove(key) else inboxSelected.add(key)
        updateInboxCard(e)
        refreshInboxUi()
    }

    private fun updateInboxCard(e: G1HistoryEntry) {
        val key = inboxKey(e)
        val selected = key in inboxSelected
        inboxCardRoots[key]?.background = roundedBg("#FFFDF8", 20, if (selected) "#101113" else "#E6E0D2")
        inboxCardBadges[key]?.let { badge ->
            badge.text = if (selected) "✓" else ""
            badge.background = if (selected) ovalBg("#DDFB67") else ovalBg("#66000000", "#FFFDF8", 1)
        }
    }

    private fun refreshInboxUi() {
        if (!inboxVisible) return
        val batch = inboxLatestBatch()
        inboxBanner?.visibility = if (batch.isEmpty()) View.GONE else View.VISIBLE
        inboxBannerTitle?.text = "本次 ${batch.size} 项已接收"
        val batchHasNef = batch.any { it.kind == "NEF" }
        inboxBannerSub?.text = if (batchHasNef) {
            "相册「NikonLink」+ App 收件箱 · 清理 App 数据不影响系统相册"
        } else {
            "相册「NikonLink」· 清理 App 数据不影响系统相册"
        }
        val selectedEntries = inboxAll.filter { inboxKey(it) in inboxSelected }
        val selectedBytes = selectedEntries.sumOf { it.size }
        inboxSelText?.text = "已选 ${selectedEntries.size} 项"
        inboxSelDetail?.text = if (selectedEntries.isEmpty()) {
            "点按卡片打开；点右上角圆圈选择"
        } else {
            "${inboxFiltered.size} 项中的 ${selectedEntries.size} 项 · ${fmtSize(selectedBytes)}"
        }
        val canShare = selectedEntries.isNotEmpty() && !busy
        inboxShareBtn?.isEnabled = canShare
        inboxShareBtn?.alpha = if (canShare) 1f else 0.38f
        inboxManageBtn?.isEnabled = !busy
        inboxManageBtn?.alpha = if (busy) 0.45f else 1f
        inboxFootText?.text = "本地副本 ${fmtSize(inboxAll.sumOf { it.size })} · 清理 App 数据不影响系统相册原片"
        inboxMoreBtn?.isEnabled = !busy
        inboxMoreBtn?.alpha = if (busy) 0.5f else 1f
        updateInboxChips()
    }

    private fun loadMoreInbox() {
        if (busy) return
        inboxShowCount += 24
        rebuildInboxList()
    }

    private fun showInboxManageDialog() {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle("收件箱管理")
            .setItems(arrayOf("全选当前列表", "清空选择")) { _, which ->
                when (which) {
                    0 -> {
                        inboxSelected.clear()
                        inboxFiltered.forEach { inboxSelected.add(inboxKey(it)) }
                        rebuildInboxList()
                    }
                    1 -> {
                        inboxSelected.clear()
                        rebuildInboxList()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun shareInboxSelection() {
        val selected = inboxAll.filter { inboxKey(it) in inboxSelected }
        if (selected.isEmpty()) return
        if (selected.size == 1) {
            shareHistoryItem(selected[0])
            return
        }
        try {
            val uris = ArrayList<Uri>()
            val clip = ClipData.newUri(contentResolver, selected[0].filename, inboxShareUri(selected[0]))
            uris.add(inboxShareUri(selected[0]))
            for (i in 1 until selected.size) {
                val uri = inboxShareUri(selected[i])
                uris.add(uri)
                clip.addItem(ClipData.Item(uri))
            }
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, "回片 · ${selected.size} 项")
                putExtra(Intent.EXTRA_TITLE, "回片 · ${selected.size} 项")
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "分享 ${selected.size} 项").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = clip
            }
            startActivity(chooser)
        } catch (t: Throwable) {
            Toast.makeText(this, "分享失败：${t.message ?: t.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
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

    private fun openInboxPage() {
        showTab("inbox")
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
        topRow.addView(textAction("调试页 →", "#3E4D2A", 12f) { switchUi(false) })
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
        showTab("settings")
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
