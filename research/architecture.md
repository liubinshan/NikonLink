# NikonLink 技术调研：移动端相机连接架构与平台约束

> **交付物**：`research/architecture.md`（共享任务 `task-3`）
> **调研日期**：2026-12-21（Asia/Shanghai）｜所有 URL 访问日期均为 2026-12-21。
> **任务**：为尼康 Z30 的 SnapBridge 替代 App 提供技术架构与平台策略依据。
> **配套**：协议侧细节见 [`research/protocol.md`](./protocol.md)，用户痛点与 MVP 范围见 [`research/product.md`](./product.md)。本文不重复协议逆向细节，只保留架构决策所需的最小事实。
>
> **局限（先声明）**：本调研是公开资料 + 官方文档核查，**没有 Z30 真机、没有 iOS/Android 实测、没有网络抓包**。凡涉及 Z30 固件行为、相机事件、后台存活、厂商 ROM 的结论，均需真机 PoC 复核；文中逐条标了证据等级。

## 证据标记

| 标记 | 含义 |
|---|---|
| **【事实·平台】** | 来自 Android / Apple 官方文档，或 CIPA 标准原文 |
| **【事实·官方】** | 来自尼康官方手册 / 产品页 / SDK 信息页 |
| **【证据·开源】** | 来自公开仓库的源码 / 文档 / 作者自述实测；可复核，但不是官方规范 |
| **【证据·社区】** | 第三方公开日志、开发者论坛（含 Apple DTS 回复）等，弱于官方文档 |
| **【推断】** | 本报告基于上述证据的判断，未经 Z30 实机验证 |
| **【建议】** | 本报告给出的工程选择，不是既成事实 |

> Android 官方文档直连 `developer.android.com` 在本次网络环境超时，内容经官方镜像 `developer.android.google.cn` 核对（同一文档、同一路径）；下面给的是规范 URL。Apple 文档取自 `developer.apple.com`（`.md` 文本与文档 JSON）。尼康手册为 `onlinemanual.nikonimglib.com`。

---

## 0. 结论摘要（给决策者）

1. **v1 押注「相机 Wi-Fi 热点（AP）+ PTP/IP（TCP 15740）」，Android 先行、iOS 紧随。** 这是唯一被 Z30 实机第三方实现（`tejasChg/z-sync`，Android 12+）跑通过「读目录 / 下载 / 删除」的路径；Nikon 没有手机 SDK，Wi-Fi Direct 不是 Z30 的能力，BLE 配网在 Z30 上没有被公开验证。**不要**把 BLE、STA、实时取景作为 v1 的前提。
2. **推荐技术栈：原生 UI（Jetpack Compose + SwiftUI）+ 共享 Rust 内核（sans-I/O 的 PTP/IP 协议、事务与传输状态机），平台层负责 socket、Wi-Fi 绑定、权限、后台与相册。** 备选是 **KMP（`commonMain` 共享同一内核，原生 UI）**——两者架构边界相同，可按团队语言能力切换。Flutter / React Native 不作为首选：关键路径上的 Wi-Fi 绑定、BLE、后台、相册都必须原生插件，二进制 PTP/RAW 再走一层桥只会增加风险。**若第一阶段只做 Android，就先用原生 Kotlin 把单端做深，不要提前搭跨端框架。**
3. **最大约束不是 PTP 协议，而是「相机热点没有互联网」与「移动 OS 的后台语义」：**
   - Android：`WifiNetworkSpecifier` 得到的是**仅本应用可用的无互联网网络**，必须用 `Network.getSocketFactory()` 逐 socket 绑定（**不要** `bindProcessToNetwork`）；PTP 失败不能释放 Wi-Fi 租约；Android 12+ 的「本地网络 + 互联网并存」是**可选**能力，需运行时检测；Android 17（target 37+）新增 `ACCESS_LOCAL_NETWORK` 运行时权限。
   - iOS：`NEHotspotConfiguration.joinOnce = true` 会在**进入后台 >15 秒 / 设备休眠**时断开热点；任意 TCP（PTP/IP）**不能**在 App 挂起后继续；`URLSession` 后台会话只支持 HTTP/HTTPS，救不了 PTP。**结论：iOS 只能承诺「前台传输 + 自动断点续传」，不能承诺后台传完。**
   - Android 也不能承诺后台：官方的前台服务 + `connectedDevice|dataSync` 只能提高存活率；ColorOS 等厂商 ROM 会在进程被冻结时由 `netd` 直接销毁 socket（社区实测日志）。产品文案必须写「保持 App 在前台完成传输」，并做「回来就续传」。
4. **最低版本建议**：**Android minSdk 31（Android 12）、targetSdk 36**（先不进 Android 17 的本地网络权限强制；v1.1 再升 37 并加 `ACCESS_LOCAL_NETWORK`）；**iOS 最低 17.0**（Local Network / addOnly 等技术下限是 iOS 14，17 是为了收敛测试矩阵；若覆盖优先可降到 16）。当前新机已是 iOS 26/27 代际、Android 16/17 代际，需按最新系统验证。
5. **传输可靠性 = 1 MiB 分块 `GetPartialObject` + `.part` 临时文件 + 安全偏移续传 + 大小校验 + 可选 SHA-256 + 原子入库。** 单条命令通道严格串行；v1 不并发多会话，先用「读一块/写一块」流水线把单链路打满；Z30 上「多 TCP 会话」无公开证据，留作 v2 实验。分块不要一上来用 4 MiB（多份 Nikon 实现记录到更大的请求会让机身掉 Wi-Fi）。
6. **本地优先、不落云。** 相机 Wi-Fi 密码放 Keychain / Android Keystore；每次安装生成独立 PTP Initiator GUID，**不复用 SnapBridge 的配对身份**；日志脱敏、崩溃上报默认关闭或显式 opt-in；不上传照片、不建账号、不要求位置权限（除非未来做 GPS 标记）。
7. **需要先做的验证（Go/No-Go）**：① Z30 上 Android `WifiNetworkSpecifier` 本地网络租约与逐 socket 绑定在目标机型（含小米/一加/OPPO）是否稳定；② Z30 的 PTP/IP 事件通道 / Probe / 心跳哪种可用；③ 1 MiB 分块连续下载 50 张 RAW+视频 + 断网续传；④ iOS `NEHotspotConfiguration` + Local Network 提示 + 前台传输；⑤ 系统相册对 NEF 的接受度（见 §9）。

---

## 1. 范围与方法

**在范围内**：Android / iOS 的 Wi-Fi 入网与并网、后台/前台服务、BLE 后台、相册与媒体权限；跨平台技术栈评估；连接状态机、双 TCP、PTP/IP、重连、断点续传、去重、校验、并发与相机限流；模块边界、数据模型、任务队列、隐私安全与可观测性；架构风险与「官方 SDK 上不了手机」的备选路线。

**不在范围内**：PTP/IP 包格式的逐字节定义与 Z30 固件逆向（见 [`protocol.md`](./protocol.md)）；产品定位、竞品与定价（见 [`product.md`](./product.md)）；Nikon SDK 许可法律意见。

**方法**：逐条读官方文档并记录适用范围（API level / iOS 版本 / targetSdk 条件）；读 4 组公开实现（ZENCHE、两份 z-sync、aero-shutter、libgphoto2）的 README、架构文档与关键源码；读 Z30 官方参考指南的「连接至智能设备」「通过 Wi-Fi 连接至计算机」两页；对照 `protocol.md` 的结论。所有「建议」都可由「事实」和「推断」回溯。

---

## 2. Z30 与产品边界（架构的输入事实）

### 2.1 Z30 的官方连接方式

- **【事实·官方】Wi-Fi 模式（连接至智能设备）**：相机建立自己的 Wi-Fi，屏幕显示 **SSID 与密码**；官方明确写「In Wi-Fi mode, the camera connects directly to the smart device via Wi-Fi, **no Bluetooth pairing required**」。这是 v1 的入口。([Z30 手册·连接至智能设备](https://onlinemanual.nikonimglib.com/z30/en/10-03.html))
- **【事实·官方】蓝牙配对模式**：SnapBridge 用 BLE/蓝牙配对后可自动传图，但 Z30 的 Wi-Fi 模式不要求蓝牙。**BLE 配网/自动开 Wi-Fi 不是 v1 的必要条件。**
- **【事实·官方】「通过 Wi-Fi 连接至计算机」**：Z30 支持访问点模式与**基础结构（infrastructure）模式**（相机加入路由器）；该菜单同时有 Auto upload 等面向电脑的选项。([Z30 手册·连接至计算机](https://onlinemanual.nikonimglib.com/z30/en/09-06-27.html)) → **【推断】** 技术上存在「手机与相机同路由（STA）」的可能，但 SnapBridge 的 Z30 功能表把 Wi-Fi STA 标为不支持，第三方也无公开 Z30 STA 实测；STA 只作为 v2 实验，不能作为 v1 前提，更不能承诺。
- **【事实·官方】相机热点不会常开**：Z30 没有「保持 Wi-Fi 常开」选项；连接在相机端结束或相机关机后，热点会关闭（社区实现一致观察到）。([z-sync README](https://github.com/tejasChg/z-sync#已知限制))
- **【证据·开源】单客户端**：同一时刻只应有一个客户端（SnapBridge 或本 App）占用相机；aero-shutter 明确提示「Only one client can talk to the camera at a time — close Nikon's mobile app」。([aero-shutter README](https://github.com/subhashraveendran/aero-shutter#connecting-to-the-camera))
- **【事实·官方】无手机 SDK**：Nikon Remote Module SDK 2.x 支持 Z30，但运行库与文档只列 Windows 11 / macOS（NEF/NRW Image SDK 同）；官方定位是连接计算机。([Nikon SDK Information](http://sdk.nikonimaging.com/information/en)；[protocol.md §4](./protocol.md)) → 移动端只能走 PTP/IP 自行实现。

### 2.2 架构必须接受的 6 个现实

1. **相机热点无互联网**（Android 官方原文：the resulting network is not intended to provide internet access；iOS 亦如此）。
2. **手机只有一个 Wi-Fi 射频**：连相机 AP 就要离开原来的 Wi-Fi；能否同时保留蜂窝 / 是否与主 Wi-Fi 并存，由 OS 与机型决定（见 §3.2、§4.3）。
3. **相机是低速嵌入式设备**：一个 PTP 事务的响应可能是几百 ms～数秒；大块读取、频繁目录读取、并发会话都可能让它 `DeviceBusy` 甚至关热点（见 §6）。
4. **后台不可控**：iOS 挂起即断 socket；Android 官方 FGS 只提高存活率，厂商冻结器可以绕过（见 §3.5、§4.4、§6.2）。
5. **权限是两层**：系统 Wi-Fi 加入授权 + 本地网络访问授权（iOS 14+；Android 17 target 37+）。二者都可能拒绝或事后撤销。
6. **「替代 SnapBridge」不意味着官方能力全集**：Nikon 明确「不承诺永久兼容」；Z30 固件（如 C 1.20）会改无线连接行为。要有一个可降级的验证/回退策略（见 §9）。

### 2.3 建议的 v1 范围（架构视角）

| 能力 | v1 | 说明 |
|---|---|---|
| 相机 Wi-Fi AP 入网（App 内申请 + 系统确认） | ✅ | Android `WifiNetworkSpecifier`；iOS `NEHotspotConfiguration` + 手动回退 |
| PTP/IP 握手、OpenSession、列目录、缩略图、原片下载 | ✅ | 1 MiB 分块；见 §7 |
| MediaStore / Photos 入库（JPEG/HEVC 视频） | ✅ | 原子写入、去重；NEF 见风险 R9 |
| 后台传输 | ⚠️ 尽力而为 | Android FGS + 恢复；iOS 前台 only（文案不承诺后台） |
| BLE 配对、自动开 Wi-Fi、相机遥控/实时取景 | ❌（v2 PoC） | 未经 Z30 验证，独立 Gate |
| 相机内删除 | ❌（或独立危险入口） | 不可逆；需要二次确认与保护位判断 |
| 云端 / 账号 / 社交 | ❌ | 「不落云」是产品与安全前提 |

---

## 3. Android 平台约束

### 3.1 怎么加入相机热点：四种 API 的取舍

| API | 适用性 | 关键限制 | 结论 |
|---|---|---|---|
| **`WifiNetworkSpecifier` + `ConnectivityManager.requestNetwork()`**（API 29+） | 一个 App 申请加入一个特定 AP | 系统弹窗需用户选网/允许；网络**仅发起 App 可用**、无互联网、不是系统默认网络；Android ≤11 会断开主 Wi-Fi；12+ 的「本地网络 + 互联网并存」是可选项 | **v1 主路径** |
| `WifiNetworkSuggestion`（API 29+） | 给系统「推荐」可上网网络，系统全局自动连 | 面向互联网型网络；对无互联网的相机热点不合适；成为全局网络并影响其他 App | 不用 |
| `WifiManager.startLocalOnlyHotspot()`（API 26+） | **手机当 AP**，相机来加入 | 角色反过来；热点共享给其他 App（要自己加密数据）；Z30 能否作为 STA 加入手机热点未验证 | 备用/不采用 |
| 跳系统 Wi-Fi 设置（或 `ACTION_WIFI_ADD_NETWORKS`，API 30+） | 用户手动加入 | 无 API 弹窗，体验割裂；仍需后续处理路由/权限；iOS 也是这个自然回退 | **回退路径** |

**规范事实（`WifiNetworkSpecifier`）**
- 引入于 Android 10（API 29）；`requestNetwork` 会查找匹配网络、弹系统对话框让用户选择；用户拒绝或连接失败回调 `onUnavailable()`。([WifiNetworkSpecifier.Builder](https://developer.android.com/reference/android/net/wifi/WifiNetworkSpecifier.Builder#build())；[Wi-Fi bootstrap](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap))
- 请求构造必须**去掉 `NET_CAPABILITY_INTERNET`**（官方示例 `removeCapability(...)`），否则无互联网的相机 AP 不匹配。
- **首次需要用户批准**；批准后系统按「App + 该 AP」记住，同一 App 对同一 AP 的再次请求可跳过弹窗；用户忘记网络后授权失效。([Wi-Fi bootstrap](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap))
- 该网络「`not intended to provide internet access, can't be used by the system, and can't be used by any app except the configuring app`」；**只有本 App 能用**。([Wi-Fi infrastructure overview](https://developer.android.com/develop/connectivity/wifi/wifi-infrastructure))
- 请求「live until released via `unregisterNetworkCallback` or the calling application exits, at which point the system may let go of the network at any time」。([ConnectivityManager.requestNetwork](https://developer.android.com/reference/android/net/ConnectivityManager#requestNetwork(android.net.NetworkRequest,%20android.net.ConnectivityManager.NetworkCallback))) → **保活的关键是「进程活着 + 回调登记着」**；进程死了租约就没了。

**建议（Android 入网）**
- 用 `setSsid(ssid)` + `setWpa2Passphrase(password)`（Z30 手册在「通过 Wi-Fi 连接至计算机」的访问点模式列出 OPEN / WPA2-PSK-AES；「连接至智能设备」的 Wi-Fi 模式由相机屏幕显示 SSID 与密码。按相机实际安全类型选择；若遇到 WPA3 再加 `setWpa3Passphrase`）。
- 用 `requestNetwork(request, callback, timeoutMs)` 做有界等待（例如 30–45 s），收到 `onAvailable(Network)` 后再开始 PTP；不要只信 `onLinkPropertiesChanged`。
- **持有同一个 `NetworkCallback` 直到用户明确断开 / 会话结束 / 该网络 `onLost`**；不要 PTP 一报错就 `unregisterNetworkCallback`（这是 `tejasChg/z-sync` 明确记录的踩坑：释放租约 → 相机失联 → 相机关热点）。([connection-reliability.md](https://github.com/tejasChg/z-sync/blob/master/docs/architecture/connection-reliability.md))
- 不要调用 `bindProcessToNetwork`（见 §3.2）。
- 网络丢失时保留 `TransferTask` 的已写偏移，按 §7.6 的恢复阶梯重试；认证失败只清对应 SSID 的密码；超时/其他错误不清密码。

### 3.2 路由：相机 IP 的 socket 必须显式绑定

**事实**
- Android 10+ 下，`WifiNetworkSpecifier` 得到的网络不会成为系统默认路由；蜂窝/其他 Wi-Fi 仍可能是默认网络。普通 socket 访问 `192.168.1.1` 可能走错出口（`No route to host` / 超时）。必须使用返回的 `Network` 上的 socket 工厂/绑定。([ConnectivityManager.requestNetwork](https://developer.android.com/reference/android/net/ConnectivityManager#requestNetwork(android.net.NetworkRequest,%20android.net.ConnectivityManager.NetworkCallback))；[Network](https://developer.android.com/reference/android/net/Network))
- **`bindProcessToNetwork` 会把整个进程（含崩溃上报、更新检查、图片上传等）都绑到相机热点**；官方明确说「preferred」是逐 socket 绑定：`Network.getSocketFactory().createSocket()` / `Network.bindSocket()` / `Network.openConnection()`。([ConnectivityManager.bindProcessToNetwork](https://developer.android.com/reference/android/net/ConnectivityManager#bindProcessToNetwork(android.net.Network)))
- **本地网络 + 互联网并存**：Android 12 引入 STA/STA 并发；「concurrent local-only and internet connection」是**可选**功能，设备是否支持用 `WifiManager.isStaConcurrencyForLocalOnlyConnectionsSupported()`（API 31）查询。Android 11 及更低：连接 IoT 设备会断开主 Wi-Fi，导致失去互联网（除非还有蜂窝）。([STA/STA concurrency](https://source.android.com/docs/core/connect/wifi-sta-sta-concurrency)；[WifiManager](https://developer.android.com/reference/android/net/wifi/WifiManager#isStaConcurrencyForLocalOnlyConnectionsSupported()))
- `WifiNetworkSpecifier` 的「local-only connection」在支持并发的设备上可变为第二条并发连接，主连接继续给有互联网的网络用（官方 API 文档）。([WifiNetworkSpecifier](https://developer.android.com/reference/android/net/wifi/WifiNetworkSpecifier))

**建议**
- 用 `Network.getSocketFactory()` 创建 **command 与 event 两条 socket**；不要用默认 `SocketFactory`；不要 `bindProcessToNetwork`。
- 如果必须用 `HttpURLConnection` / 自定义 HTTP（未来），用 `Network.openConnection(URL)` 或 `Network.bindSocket()`；OKHttp 可通过自定义 `SocketFactory` / `Dns` 绑定，需实测。
- 启动时检测 `isStaConcurrencyForLocalOnlyConnectionsSupported()`，把「连相机时是否还能用蜂窝上网」当作**能力提示**而不是承诺；Android 12 以下（如果支持）应提示「连接相机期间原 Wi-Fi 会断，蜂窝仍可用（若有）」。
- 网络丢失只以 **`NetworkCallback.onLost(network)` 精确匹配当前 Network** 为准；不要用「PTP 超时」推断 Wi-Fi 丢失；旧回调的代际必须校验（见 §7.2）。
- 实测要点：小米/一加/OPPO 上默认路由、VPN、双 Wi-Fi、省电模式会改变行为；需要真机矩阵（§9）。

### 3.3 权限与 targetSdk 的三条时间线

| 事项 | 官方事实 | 我们的做法 |
|---|---|---|
| **Wi-Fi 相关权限** | target 33+ 且「管理 Wi-Fi 连接」的应用应申请 `NEARBY_WIFI_DEVICES`（可声明 `neverForLocation`）；Android 13 以下仍需 `ACCESS_FINE_LOCATION`（官方建议 `maxSdkVersion="32"` 保留兼容）；官方权限指南**目前仍列 `getScanResults()/startScan()` 需要 `ACCESS_FINE_LOCATION`（即使 target 33+）**。([Wi-Fi 权限指南](https://developer.android.com/develop/connectivity/wifi/wifi-permissions)) | 不主动扫描附近 SSID（SSID 从相机屏幕输入）；声明 `NEARBY_WIFI_DEVICES` + `ACCESS_FINE_LOCATION`(maxSdk 32)；`requestNetwork` 另需 `CHANGE_NETWORK_STATE`（`requestNetwork` 文档明确要求）与 `ACCESS_NETWORK_STATE`（监听回调）。 |
| **Android 14 前台服务类型** | target 34+ 必须为每个 FGS 声明类型与对应权限。`connectedDevice`（需 `FOREGROUND_SERVICE_CONNECTED_DEVICE`；运行时前置条件之一：声明 `CHANGE_NETWORK_STATE` 等，或持有 `BLUETOOTH_CONNECT` 等）；`dataSync`（需 `FOREGROUND_SERVICE_DATA_SYNC`，无运行时前置条件）。([FGS types](https://developer.android.com/develop/background-work/services/fgs/service-types)) | 声明 `connectedDevice|dataSync`，申请 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`CHANGE_NETWORK_STATE`、`CHANGE_WIFI_STATE`（满足 connectedDevice 前置条件）；`POST_NOTIFICATIONS`。 |
| **Android 15 6 小时上限** | target 35+：`dataSync` 与 `mediaProcessing` 合计各 **6 小时 / 24 小时**；超时回调 `Service.onTimeout(int,int)`，几秒内不 `stopSelf()` 会崩溃；App 回前台计时重置；不能在 `BOOT_COMPLETED` 里启动 `dataSync` FGS。([FGS timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout)；[FGS types](https://developer.android.com/develop/background-work/services/fgs/service-types)) | 实现 `onTimeout`：停止传输、保留 `.part`、通知用户「回来继续」；不自动重开 `dataSync`。**不要**把相机监听做成 `BOOT_COMPLETED` 自启（也不在 v1 做开机自启）。单次会话传输通常 < 6 h，但长视频/大批量要有上限意识。 |
| **Android 15 后台网络限制** | App 在「valid process lifecycle」之外发起网络请求会得到 `UnknownHostException` 或 socket `IOException`；应让请求生命周期感知，或改用 WorkManager/前台服务。([Android 15 行为变更](https://developer.android.com/about/versions/15/behavior-changes-all)) | 所有 socket 统管在 `SessionOrchestrator`（进程级），Activity 销毁不等于断开；后台传输必须由 FGS 持有；无任务时允许系统回收。 |
| **Android 17 本地网络权限（重要）** | **target 37+** 强制执行 `ACCESS_LOCAL_NETWORK`（属于 `NEARBY_DEVICES` 权限组）；访问本地网络的 TCP/UDP（含到相机 IP 的 outgoing TCP）都需要它；被拒时 TCP 常表现为**超时**；target ≤36 时 `INTERNET` 隐式授予本地网络访问，且官方明确「不要对低 targetSdk 声明/请求它」；Android 16 的 opt-in 方案已废弃。([Local network permission](https://developer.android.com/privacy-and-security/local-network-permission)；[Android 17 行为变更](https://developer.android.com/about/versions/17/behavior-changes-17)) | **v1 targetSdk 36**（在 Play 允许的前提下），避免提前强制；**v1.1 计划升 37**：manifest 加 `ACCESS_LOCAL_NETWORK`，首次进入连接流程前解释用途并 `requestPermissions`，处理拒绝/撤销（引导系统设置）；在 Android 17 真机上测试。 |

**其它建议**：`INTERNET`、`ACCESS_WIFI_STATE`、`ACCESS_NETWORK_STATE`、`CHANGE_NETWORK_STATE`、`NEARBY_WIFI_DEVICES` 是 Wi-Fi AP 路径的最小集合；**不要**为了「扫热点」去申请精确位置（除非真要做列表）；`BLUETOOTH_SCAN/CONNECT`（`neverForLocation`）只在做 BLE 时加；`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 属于引导用权限，Google Play 对该权限有政策限制，若走 Play 需先确认政策并优先用系统设置页引导。`allowBackup="false"`；凭据不随备份迁移。

### 3.4 后台：官方能给的与不能给的

- **事实**：Android 12+ 限制从后台启动前台服务（除豁免）；应在用户可见时启动。([FGS background start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start))
- **事实**：`dataSync` FGS 的替代方案包括 WorkManager / **User-Initiated Data Transfer Job（UIDT，Android 14+）**。UIDT 需要通知、必须在 App 可见时调度、系统可在热/省电/超时/低内存时停止，但不受 App Standby 配额影响；官方建议持久化传输状态，因为 `onStopJob()` 不一定被调用。([UIDT](https://developer.android.com/develop/background-work/background-tasks/uidt)；[data transfer options](https://developer.android.com/develop/background-work/background-tasks/data-transfer-options))
- **推断**：UIDT 面向互联网文件传输，对「必须绑定到相机 `Network` 的 PTP/IP socket」并不天然适配（Job 运行时还要自己恢复 NetworkLease；且调度时机不可控）。**v1 不要把 UIDT 作为主路径**；用 FGS 承载用户已启动的传输，配 `onTimeout` 与恢复。若未来要「App 关闭后仍下载」，再评估 UIDT + 重新获取相机网络的组合（需真机验证，且 iOS 无对等能力，双端体验不一致）。
- **事实（社区实测，非官方保证）**：`tejasChg/z-sync` 在 **小米 15 / HyperOS（Android 16）** 上把省电策略设为「无限制」+ 允许通知后，切后台十几分钟连接不断、可后台传图；在 **一加 9RT / ColorOS（Android 14）** 上，即使有 `connectedDevice` FGS + 电池优化白名单 + 厂商「完全允许后台行为」，切后台几秒后 `OplusHansManager` 冻结进程，`netd` 立即销毁该 UID 的 2 条 PTP socket，相机随后关热点；应用层无解。([coloros-background-drop.md](https://github.com/tejasChg/z-sync/blob/master/docs/solution/coloros-background-drop.md))
- **建议**：
  - 连接/传输期间：启动 `connectedDevice|dataSync` FGS，常驻通知（显示进度/停止按钮）；Activity 只做展示，不拥有连接。
  - 启动 FGS 必须来自用户动作（点「连接」/「开始传输」）；不要 BOOT 自启。
  - 显式提供「后台传输」引导页：Android 电池优化白名单；小米/OPPO/vivo 的省电与自启动设置；检测 `PowerManager.isIgnoringBatteryOptimizations` 并显示状态。**文案写「部分机型仍可能仅支持前台；断开会自动续传」**。
  - 进入后台时：把已写偏移落盘、记录状态；回前台立即做一次心跳/Probe 并刷新 UI（不要等 30 s 心跳）。
  - 前台时可加 `FLAG_KEEP_SCREEN_ON` 的「传输中保持屏幕常亮」选项，默认开；让用户明确「建议留在此页」。
  - 通知权限被拒也允许连接（FGS 仍能在任务管理器出现；通知栏可能不显示）——需实测，不要因此阻止核心功能。
  - 不把「后台上传/云同步」纳入 v1 承诺。

### 3.5 相册 / 媒体权限

- **事实**：Android 10+ 对**自己写入**的 MediaStore 媒体无需存储权限；访问其他 App 的媒体才需要 `READ_MEDIA_IMAGES/VIDEO`。([MediaStore 指南](https://developer.android.com/training/data-storage/shared/media))
- **事实**：`READ_MEDIA_IMAGES/VIDEO` 在 Google Play 有使用场景限制，官方推荐 Photo Picker。([MediaStore 指南](https://developer.android.com/training/data-storage/shared/media)；[Photo picker](https://developer.android.com/training/data-storage/shared/photopicker))
- **事实**：Photo Picker 无需存储权限；标准版在 Android 11+ 随 Google System Updates 提供，并通过 Google Play services 回退到更低版本（低版本可回退 `ACTION_OPEN_DOCUMENT`）；嵌入版需 Android 14+。([Photo picker](https://developer.android.com/training/data-storage/shared/photopicker))
- **事实**：Android 14 的「Selected Photos Access」引入 `READ_MEDIA_VISUAL_USER_SELECTED`，仅当 App 需要读用户媒体并自建图库选择器时相关；仅「添加」文件的应用**不应**再申请存储权限。([Android 14 partial access](https://developer.android.com/about/versions/14/changes/partial-photo-video-access))
- **事实**：需要未脱敏 EXIF 位置信息时，还需 `ACCESS_MEDIA_LOCATION`（运行时）。([MediaStore 指南](https://developer.android.com/training/data-storage/shared/media))
- **建议**：
  - v1 **不申请 `READ_MEDIA_IMAGES/VIDEO`**。App 自己的原片副本存应用私有目录；入库用 MediaStore 插入自己创建的条目（`RELATIVE_PATH=Pictures/NikonLink`、`Movies/NikonLink`），不请求存储权限。
  - 写 MediaStore 时用 `IS_PENDING=1`，写完整/校验后 `IS_PENDING=0`；失败/取消要删除 pending 行（避免系统相册出现半张图）；
  - **去重**：用 MediaStore 查询 `RELATIVE_PATH + DISPLAY_NAME`（同目录同名）或自有 DB；「同名不同大小」不要覆盖，自动重命名（e.g. `DSC_0001 (1).NEF`）或提示用户；
  - 若未来要「从手机选择图片上传到相机」或「浏览系统相册」→ 用 **Photo Picker**（不需要权限）；坚决不为浏览而申请 `READ_MEDIA_*`；
  - `NEF` 是否进 `MediaStore.Images`：Android MediaProvider 对图片 MIME 的限制因厂商/版本而异；`tejasChg/z-sync` 在 Z30 + Android 12+ 上把 NEF 写进 `Pictures/Z-Sync`（作者实测）；仍建议按「JPEG/视频进相册；RAW 至少进 App 库 + Download/文件」双保险，并在目标机型上验证；
  - 不请求 `ACCESS_MEDIA_LOCATION` 除非要读原始 EXIF GPS（本 App 自己写的文件可用自带 EXIF）。

---

## 4. iOS 平台约束

### 4.1 加入相机热点：`NEHotspotConfiguration`

- **【事实·平台】能力**：`NEHotspotConfigurationManager.apply(_:completionHandler:)`（iOS 11+）在用户批准后添加/更新 Wi-Fi 配置并尝试加入；需在 Xcode 启用 **Hotspot Configuration** capability（`com.apple.developer.networking.HotspotConfiguration` entitlement）。App 只能删除自己添加的配置；卸载时系统会删除本 App 添加的网络配置及其 keychain 条目。([NEHotspotConfigurationManager](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager)；[Hotspot Configuration Entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.networking.hotspotconfiguration))
- **【事实·平台】必须在前台**：错误 `applicationIsNotInForeground` 表示 App 不在前台（其他错误：`userDenied`、`alreadyAssociated`、`pending`、`invalidSSID` 等）。([NEHotspotConfigurationError](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationerror))
- **【事实·平台】`apply` 成功 ≠ 已加入**：成功只表示 Wi-Fi 层配置已应用；要用 `NEHotspotNetwork.fetchCurrent` 查当前网络；加入后 TCP/IP 可能仍在配置，应使用会等待连通性的 API（`NWConnection`、`URLSession` 的 `waitsForConnectivity`）。([apply 文档](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager/apply(_:completionhandler:)))
- **【事实·平台】`joinOnce` 的致命语义**：`joinOnce = true` 时，配置和连接只在 App 处于前台时有效；以下任一情况会断开并删除配置：**App 在后台超过 15 秒**、**设备休眠**、App 崩溃/退出/卸载、App 连到别的 Wi-Fi、用户连到别的 Wi-Fi。([joinOnce](https://developer.apple.com/documentation/networkextension/nehotspotconfiguration/joinonce))
  → **只要产品要「切后台/锁屏后还能续传」，就不能用 `joinOnce=true`。** 用默认的 `joinOnce=false`（配置持久化），但这意味着系统之后可能自动回到相机热点，必须提供「忘记相机」并调用 `removeConfiguration(forSSID:)`；也要向用户解释「这个 Wi-Fi 会被记住」。
- **【事实·平台】读当前 SSID 有门槛**：`NEHotspotNetwork.fetchCurrent` 仅当 App 满足以下之一才返回非 nil：有精确位置授权；用 `NEHotspotConfiguration` 配置了当前网络；有活跃 VPN 配置；有活跃 `NEDNSSettingsManager` 配置。且需 `com.apple.developer.networking.wifi-info` entitlement。([fetchCurrent](https://developer.apple.com/documentation/networkextension/nehotspotnetwork/fetchcurrent(completionhandler:)))
- **【推断】iOS 没有给普通 App 枚举附近 SSID 的公开 API**（`NEHotspotHelper` 需特殊授权且不是给这种用途）。SSID/密码从相机屏幕输入；`NEHotspotConfiguration` 支持 `ssidPrefix` 初始化，但 Z30 给的是明确 SSID，v1 用精确 SSID。
- **【建议】**：
  - 用 `NEHotspotConfiguration(ssid:passphrase:isWEP:false)`；`joinOnce=false`；`apply` 在主线程、用户点「连接」后调用；成功/`alreadyAssociated` 后**轮询/探测**：等 `fetchCurrent` 的 SSID 匹配 + TCP 到相机 15740 可连，再进入 PTP；
  - 若用户拒绝/系统拒绝/超时 → 给「到系统设置手动加入相机 Wi-Fi」的回退按钮（打开 `UIApplication.openSettingsURLString`），并说明回到 App 后点「重新检测」；
  - 「忘记相机」：调用 `removeConfiguration(forSSID:)`（只能删自己加的），清 Keychain 里的密码与配对记录；提示用户到系统设置中确认；
  - **不要**在 App 启动时自动申请加入（`applicationIsNotInForeground` 且体验差）；只在用户主动操作后申请；
  - 需要实测：相机热点 SSID 在 iOS 的命名（Z30 官方说明为 `NIKON...` 前缀），加入后是否会弹「无互联网」提示、是否自动回退蜂窝、Local Network 弹窗顺序（§4.2）。

### 4.2 Local Network 隐私权限（iOS 14+）

- **【事实·平台】** iOS 14 起，首次访问本地网络时弹系统授权；用户可在 Settings → Privacy & Security → Local Network 修改；系统记录决定。`Info.plist` 必须加 `NSLocalNetworkUsageDescription`。([TN3179](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy))
- **【事实·平台】** 本地网络 = 与广播型接口（Wi-Fi、以太网，**不含蜂窝/VPN**）关联的 IP 网络。**向本地地址发起 outgoing TCP** 需要本地网络权限（表：Making an outgoing TCP connection – yes；Listening/accepting incoming TCP – no）。实现位于网络栈深处，对 BSD sockets、Network.framework、URLSession 等一律生效。([TN3179](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy))
- **【事实·平台】** 首次触发时，系统可能在用户回应前就**先拒绝**这次操作 → 要用支持「等待连通性」的 API（Network framework，或 `URLSession` + `waitsForConnectivity`），否则加合理重试。**App 在后台且本地网络权限未决定时，系统会静默拒绝且不弹窗**。模拟器不支持本地网络隐私，必须真机测。([TN3179](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy))
- **【事实·平台】** 只在用 Bonjour 注册/浏览时需要在 `Info.plist` 里加 `NSBonjourServices`；我们的 PTP/IP 是直连 IP，不需要 Bonjour（若未来做 mDNS 发现再加）。
- **【建议】**：
  - 在连接页先展示一句解释（「需要访问本地网络才能连接相机 Wi-Fi，照片不会上传」），再触发第一次 TCP；让系统弹窗出现得不突兀。
  - 用 `NWConnection` 或 `NWParameters` 连接；处理 `.waiting`、`.failed` 与超时；本地网络被拒时给出「去设置 → 隐私与安全性 → 本地网络」的引导，而不是笼统「连接失败」。
  - 权限被拒后仍允许用户到系统设置打开；回前台时重新探测。
  - **不要把** `NEHotspotConfiguration` 加入成功当成 Local Network 已授权；这是两道独立授权。
  - 不要用 `NSAllowsArbitraryLoads` 解决 ATS（raw TCP 不走 ATS）；若未来有 HTTP 接口，用 `NSAllowsLocalNetworking` 定向放行。ZENCHE 的 `NSAllowsArbitraryLoads=true` 是反面示例。([ATS / NSAllowsLocalNetworking](https://developer.apple.com/documentation/bundleresources/information-property-list/nsapptransportsecurity/nsallowslocalnetworking))

### 4.3 接口与「连相机时还能不能上网」

- **【事实·平台】** iOS 没有 Android 那种「把某个 socket 绑到某个 `Network`」的公开 API；**系统拥有路由**。`NWParameters.requiredInterfaceType` 可以要求某条 Network.framework 连接走指定接口（`.wifi` / `.cellular`）。([requiredInterfaceType](https://developer.apple.com/documentation/network/nwparameters/requiredinterfacetype))
- **【证据·社区】** Apple DTS 在开发者论坛确认：用 Network framework 的 `requiredInterfaceType = .cellular` 可以让连接走蜂窝，即使已连 Wi-Fi。([Apple 论坛 763205](https://developer.apple.com/forums/thread/763205))；另有 DTS 回复确认可在连无外网硬件 Wi-Fi 时用 `requiredInterfaceType` 指定网络。([Apple 论坛 782041](https://developer.apple.com/forums/thread/782041))
- **【事实·官方】** Apple 的 **Connectivity Assist**（原 Wi-Fi Assist）会在 Wi-Fi 慢或不可用时用蜂窝改善连接，是系统级行为，用户可按网络关闭。([Apple Support 127686](https://support.apple.com/en-us/127686))
- **【推断】** 因此 iOS 上「连相机时仍能联网」只能**尽力而为**：相机热点无外网时，系统可能用蜂窝；App 无法像 Android 那样强保证。若确需自己的更新检查/日志上传在相机连接期间走蜂窝，可用 Network.framework 单独建立 `.cellular` 的连接、或把这类请求推迟到离开相机网络之后；`URLSession` 没有 per-request 的接口选择（未找到官方等价 API）。
- **【建议】**：相机 socket 用 `NWParameters` + `requiredInterfaceType = .wifi`，避免 Wi-Fi Assist 把相机地址（或同名解析）送到蜂窝；其他网络请求不绑接口、等系统决定；产品文案不承诺「连相机时一定还能上网」。

### 4.4 后台：PTP/IP 不能靠 `URLSession` 续命

- **【事实·平台】** App 进入后台后很快被挂起：`applicationDidEnterBackground` 只有约 5 秒；`beginBackgroundTask` 可延长**有限**时间（用 `backgroundTimeRemaining` 查剩余；超时未结束会被终止）；更长的后台工作要用 BackgroundTasks（`BGTaskScheduler`，系统调度、可自由决定是否/何时运行）。([Extending background execution time](https://developer.apple.com/documentation/uikit/extending-your-app-s-background-execution-time)；[Background execution sequence](https://developer.apple.com/documentation/uikit/about-the-background-execution-sequence)；[BGTaskScheduler](https://developer.apple.com/documentation/backgroundtasks/bgtaskscheduler))
- **【事实·平台】** `URLSessionConfiguration.background(withIdentifier:)` 让系统在独立进程完成 **HTTP/HTTPS** 上传/下载；App 被挂起或正常终止后仍可继续；系统正常终止后可用同一 identifier 重建并查询状态；**用户从多任务界面强杀会取消全部后台传输且不会自动重启**。([background(withIdentifier:)](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/background(withidentifier:))；[waitsForConnectivity](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/waitsforconnectivity))
- **【推断】** Z30 的 PTP/IP 是自定义 TCP（15740），**不是 HTTP**，所以后台 URLSession 帮不上忙；`BGProcessingTask` 是系统调度、不可预测，不能用于「用户在等」的下载；`BGTaskScheduler` 也不保证网络是相机热点。**结论：iOS 上任何 PTP 传输都只能在 App 处于前台（或 `beginBackgroundTask` 的几十秒宽限）内进行。**
- **【事实·平台】Wi-Fi 配置 vs 连接**：`joinOnce=false` 让配置持久化（`joinOnce=true` 的 15 秒后台断开见 §4.1）；即使 Wi-Fi 仍连着，App 挂起后 socket 也会失效。回前台需 Probe 并可能重开 PTP。
- **【证据·开源】** `tejasChg/z-sync` 的 iOS 侧没有后台模式；aero-shutter 的 iOS 插件也注明「iOS 不能像 Android 一样分路由」；ZENCHE 的 iOS `Info.plist` 没有 `UIBackgroundModes`，Wi-Fi 入网交给系统设置。均与上述判断一致。
- **【建议】**：
  - 产品文案：**「请保持 App 在前台完成传输；切走/锁屏后会自动暂停，回来从已传字节继续。」** 用 `beginBackgroundTask` 在切后台时争取时间把当前块写完、落盘、发本地通知（可选），到期前主动关闭 socket 保存偏移；回前台立即恢复。
  - 不要用后台模式伪装长保活（如滥用 `audio`/`voip`）——审核风险大。
  - 可考虑用 **Live Activity / 进度通知** 提升「回来继续」的可感知性（ActivityKit 只是展示，不承诺后台执行）；是否要在 iOS 26 上借 Live Activity 获得额外后台特权（官方仅对 CoreBluetooth 明示）**不作为设计依赖**。
  - 把「回前台恢复」做成一级体验：`scenePhase == .active` → 立即 Probe（不等心跳）→ 失败则进入恢复阶梯 → 任务自动续传并刷新。
  - **若 App 被强杀**：未完成的任务保持 `.part`；下次启动显示「上次有 N 个未完成，继续？」用户确认后继续（不静默重连）。

### 4.5 BLE 后台（v2 才相关，先写清边界）

- **【事实·平台】** 默认情况下 App 进后台/挂起后 Core Bluetooth 任务被禁用；声明 `UIBackgroundModes` 的 `bluetooth-central` 后可在后台发现、连接、交互；但**后台扫描必须显式提供 service UUIDs**，`CBCentralManagerScanOptionAllowDuplicatesKey` 被忽略；所有 App 都在后台时扫描间隔会变长。([scanForPeripherals](https://developer.apple.com/documentation/corebluetooth/cbcentralmanager/scanforperipherals(withservices:options:))；[Core Bluetooth Background Processing](https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html))
- **【事实·平台】** 状态 preservation & restoration 要用 `CBCentralManagerOptionRestoreIdentifierKey` 并在 `centralManager(_:willRestoreState:)` 恢复；系统会在有 pending 请求且事件发生时**在后台重启 App**。但用户强杀、蓝牙电源切换等不会重启；**iOS 26 起，用户强杀后只有使用 AccessorySetupKit 设置蓝牙配件的 App 才会被重新拉起**。([CBCentralManagerOptionRestoreIdentifierKey](https://developer.apple.com/documentation/corebluetooth/cbcentralmanageroptionrestoreidentifierkey)；[TN3115](https://developer.apple.com/documentation/technotes/tn3115-bluetooth-state-restoration-app-relaunch-rules))
- **【事实·平台】** iOS 26+：若 App 已有实例化 `CBManager` 并在进后台前启动 Live Activity，可在后台使用与前台相同的 BLE 特权（如不指定 service UUID 扫描等）。([Core Bluetooth](https://developer.apple.com/documentation/corebluetooth))
- **【建议】**：BLE 在 v1 不参与传输；如果 v2 做配对/唤醒 Wi-Fi，只做「短事件」（发现、配对、写 Wi-Fi 凭据），不做 BLE 大文件传输；要设计状态恢复 + restore identifier，并在 iOS 26/27 上重测强杀行为；**不要**把「后台自动连相机」当承诺。`NSBluetoothAlwaysUsageDescription` 必须写清楚。

### 4.6 照片库（PhotoKit）

- **【事实·平台】** iOS 14+ 提供 **Add Photos Only**（`PHAccessLevel.addOnly`）与 limited library（`.limited` 用于 `.readWrite`）。仅添加时用 `NSPhotoLibraryAddUsageDescription`；需要读/改相册时才用 `NSPhotoLibraryUsageDescription`。应只为所需级别请求授权。([Delivering an Enhanced Privacy Experience](https://developer.apple.com/documentation/photokit/delivering-an-enhanced-privacy-experience-in-your-photos-app)；[PHAccessLevel.addOnly](https://developer.apple.com/documentation/photos/phaccesslevel/addonly)；[requestAuthorization(for:handler:)](https://developer.apple.com/documentation/photos/phphotolibrary/requestauthorization(for:handler:)))
- **【事实·平台】** limited library 下，App 只能访问用户选中的资产；App 通过 `PHAssetCreationRequest` 创建的新资产会自动加入 limited 选择；无法创建/获取用户相簿。可禁止系统自动弹 limited 选择器并自行用 `presentLimitedLibraryPicker`。([Delivering an Enhanced Privacy Experience](https://developer.apple.com/documentation/photokit/delivering-an-enhanced-privacy-experience-in-your-photos-app))
- **【事实·平台】** 旧 API（`authorizationStatus()` / `requestAuthorization(_:)`）不会返回 `.limited`，判断 limited 必须用带 `PHAccessLevel` 的 API。([同上](https://developer.apple.com/documentation/photokit/delivering-an-enhanced-privacy-experience-in-your-photos-app))
- **【推断】** `addOnly` 模式下 App **不能读回**刚保存的资产；若自己的图库 UI 要展示已传照片，必须保留 App 私有副本（或只展示应用内库）。建议：**原片始终进 App 私有库；系统相册作为可选导出副本**。
- **【推断】NEF 进系统相册需验证**：Apple 的 RAW 支持列表按 iOS 版本/机型列出；`PHAssetCreationRequest` 对 `.photo` 资源接受度取决于 UTI 与系统解码。不能承诺「NEF 一定进系统相册」。建议 JPEG / HEIC / MOV / MP4 走 `PHPhotoLibrary` 添加；NEF 先保存到 App 文件库，提供「存储到文件 / 分享」；若目标 iOS 版本经真机验证接受 NEF，再加入相册。
- **【建议】**：
  - v1 只请求 `.addOnly` + `NSPhotoLibraryAddUsageDescription`；不请求读权限（不需要 limited 处理）。
  - 保存用 `PHPhotoLibrary.performChanges` + `PHAssetCreationRequest`（图片用原 JPEG/HEIC 数据、保留原 EXIF；视频用原文件资源），失败要能重试；**不要**用 `UIImageWriteToSavedPhotosAlbum`（会重编码，丢失原片与 EXIF）。
  - 保存前先做大小校验/哈希（可选）；保存成功后记 `localIdentifier`（可选，仅作展示/深链，不依赖读回）。
  - 权限被拒/受限时给明确引导（设置 → 照片 → 仅添加/完整访问）；在 `scenePhase` 回前台重新检查。
  - 若未来做「从系统相册选图」→ 用 `PHPickerViewController`（无需照片权限）；不要为选择而请求 `.readWrite`。
  - 需要 `PHPhotoLibraryPreventAutomaticLimitedAccessAlert` 仅当使用 `.readWrite` 时考虑；v1 不需要。

---

## 5. 技术栈评估与推荐

### 5.1 评估维度（按本项目权重）

| 维度 | 权重 | 理由 |
|---|---:|---|
| 平台能力保真（Wi-Fi 绑定 / 本地网络 / BLE / 后台 / 相册） | 35% | 这些是成败点，且都只能走原生 API |
| 二进制 I/O 与吞吐（双 TCP、RAW/视频、分块、恢复） | 20% | PTP/IP 长连接 + 大文件；不能靠 base64/JS 桥 |
| 双端交付速度与团队可维护性 | 20% | 小团队、两套 UI、测试矩阵 |
| 逻辑复用与测试（协议/状态机/队列） | 15% | PTP/恢复逻辑复杂、必须可单测 |
| 生态/招聘/长期风险 | 10% | 相机固件演进、插件维护 |

### 5.2 选项对照

| 方案 | 平台保真 | I/O 吞吐 | 逻辑复用 | 双端 UI 成本 | 关键代价 |
|---|---|---|---|---|---|
| **原生双端 + 共享 C++/Rust core** | 最高 | 最高 | 中高（协议/队列/模型；需 FFI） | 高（两套 UI） | 3 种语言 + FFI；Rust 团队门槛 |
| **KMP（commonMain + 原生 UI）** | 高（仍需 expect/actual 平台层） | 高（JVM/Native；传输仍走平台 I/O） | 高（含 DB/模型/队列） | 中（Compose + SwiftUI；也可试 Compose iOS） | Kotlin/Native + Swift 互操作调试；iOS 包体/构建链 |
| **Flutter** | 中低（Wi-Fi/BLE/FGS/相册/本地网络都要插件或 platform channel） | 中（Dart socket 可行；大文件/二进制要仔细设计；FFI 可用） | 高（UI+逻辑） | 低 | 关键路径是「自己写原生插件」；插件质量与 Android 17/iOS 26 跟进风险 |
| **React Native** | 低-中（同上，且原生模块更多） | 中低（JSI 可缓解；桥/序列化仍是额外层） | 高（JS） | 低 | 后台/长连接/二进制模块维护成本最高；团队需 RN + 双端原生 |

### 5.3 推荐：原生双端 + 共享 Rust 内核

**决定**：**推荐**；Android 与 iOS 的 UI 用各自原生（Compose / SwiftUI），PTP/IP 协议与传输内核用 **Rust** 实现，经 UniFFI（或等价手写 C ABI）暴露给两端。平台层拥有：socket、Wi-Fi 入网与租约、本地网络权限、FGS/后台、通知、相册、Keychain/Keystore、崩溃/日志。

**为什么不是「只做原生、不共享」**：PTP/IP 事务、分块续传、错误分类、去重/校验、会话代际这些状态机最容易被两端写歪；ZENCHE 为 5 个平台各写了一遍 PTP/IP（README 自述五端同构实现），维护成本真实存在。把**与 OS 无关**的部分收敛成一份可单测内核，是收益最大的共享。

**为什么不是「全部共享」**：我们分析的所有关键风险（Android `Network.getSocketFactory()`、Wi-Fi 租约、`onLost`、FGS；iOS `NWConnection.waiting`、`NEHotspotConfiguration`、Local Network、`scenePhase`、PhotoKit）都绑定平台 API，**不可能由跨平台 UI 框架替我们解决**。因此共享边界必须诚实：**sans-I/O 内核 + 平台 I/O 适配器**，不要把 socket/Wi-Fi 硬塞进 Rust。

**为什么 Rust 而不是 C++**：新写内核无历史 C++ 依赖；Rust 的内存安全、`Result` 错误模型、`cargo test` 与 UniFFI 生态对本项目（高并发 socket/状态机/字节解析）更合适。**若团队已有成熟的 C++ 代码/人力**，C++ core + Objective-C++ / JNI 也可行，但要把「所有权、异常、线程模型」设计清楚，成本通常更高。**若复用 libgphoto2，不要直接链进 App**（LGPL + 桌面模型 + 事件轮询，见 §6.5）。

**什么时候不该选它**：团队完全不愿意维护 Rust/FFI，或必须在 8–12 周内双端上线且只有 1–2 人 → 选下面的备选。此时推荐方案仍可作为目标边界，后续再迁移。

### 5.4 备选：KMP（`commonMain` 共享内核 + 原生 UI）

**决定**：**备选**，适用于「团队以 Kotlin 为主、希望降低 FFI 门槛、或先 Android 后 iOS」。
- `commonMain`：PTP/IP 编解码、PTP 数据集、事务状态机（sans-I/O）、传输任务模型、偏移/校验/去重、错误与恢复策略、SQL 模型（SQLDelight）——**与推荐方案的 Rust 边界一一对应**。
- `androidMain`：`WifiNetworkSpecifier` + `Network.getSocketFactory()` 的 socket 适配、FGS、MediaStore、Keystore。
- `iosMain`：Swift 侧实现 `NWConnection` 适配（Kotlin/Native 的 POSIX socket 难以表达 `NWConnection.waiting`/接口绑定；传输适配建议放 Swift，不硬塞 common），`NEHotspotConfiguration`、PhotoKit、Keychain。
- UI：Android Compose；iOS SwiftUI（不把 Compose Multiplatform 作为 v1 依赖，先降低 iOS 风险）。
- 代价：Kotlin/Native 与 Swift 的 interop（callback/flow/异常）、iOS 包体、构建链和调试成本；Android 与 iOS 两端仍需各写一套平台适配器，**「共享」的边界并不比 Rust 方案更宽**。

**选型建议（决策规则）**：
- 团队有系统工程/FFI 经验、且把「协议与恢复内核的正确性/可测试性」放第一 → **原生 + Rust**。
- 团队是 Android/Kotlin 班底、iOS 人手少、希望用同一语言快速迭代 → **KMP**。
- 只做 Android 首发 → **原生 Kotlin**，协议层单独模块，先不要搭跨端框架；iOS 立项时再决定共享内核。
- **不要**以 Flutter/RN 作为 v1 起点。如果团队已有强烈的 Flutter/RN 经验，必须做到：① Wi-Fi 绑定/BLE/FGS/相册/本地网络全部原生插件并逐项真机验证；② PTP/IP 二进制与大文件传输不走 JS/Dart 桥、不 base64；③ 接受 Android 17 / iOS 26 新权限与后台行为的插件跟进风险。`aero-shutter` 就是一个「Capacitor + 原生 TCP + Wi-Fi 插件 + PTP 客户端在 TypeScript 复刻」的实证：UI 跨端省了，但最难的传输和平台适配仍然两端原生重写，还多了一层 base64 桥（作者自述每连接专用线程、8 KiB 读取、base64 事件；Android 侧 256 KiB 读后 base64 过桥）。([TcpSocketPlugin.kt](https://github.com/subhashraveendran/aero-shutter/blob/main/mobile/plugins/tcp-socket/android/src/main/java/com/aeroshutter/tcpsocket/TcpSocketPlugin.kt)) 【证据·开源】

### 5.5 共享内核的边界（推荐与备选共用）

| 放进共享内核（Rust / commonMain） | 留在平台层（Swift / Kotlin） |
|---|---|
| PTP/IP 帧编解码、PTP 数据集解析、`GetPartialObject`/`GetObjectInfo` 等操作编码 | socket 创建与读写（`Network.getSocketFactory()` / `NWConnection`） |
| 事务 ID、数据阶段、超时/取消、错误分类、会话代际的**纯状态机** | Wi-Fi 入网、租约、`onLost`、本地网络权限、系统设置跳转 |
| 传输计划：分块、偏移、重试、退避、断点恢复决策 | FGS、通知、`beginBackgroundTask`、`scenePhase` |
| 校验、哈希（SHA-256）、去重键、导入状态机 | MediaStore / PhotoKit 写入与权限 |
| 协议层测试向量、伪相机场景（纯逻辑） | BLE、Keychain/Keystore、OSLog/Logcat、崩溃 SDK |

**建议的 FFI 形态**：内核为 **sans-I/O** —— 输入「收到的字节 / 平台事件 / 时间」，输出「要发送的字节 / 计划动作 / 需平台执行的结果 / 新状态」。平台适配器只做字节搬运与系统 API。这样可在一台机器上用回环伪相机把所有故障场景跑完（§7.10），不依赖真机与平台 UI。少暴露细粒度类型；接口按「会话、任务、事件」三个门面设计。

---

## 6. 开源实现经验

### 6.1 项目速览

| 项目 | 技术栈 / 平台 | 对架构的启示 | 局限 |
|---|---|---|---|
| **[ZENCHE](https://github.com/Tauber01/ZENCHE)**（5 端原生；Swift/Java/C#/ArkTS） | 五端各自实现 PTP/IP；双 TCP；BLE 遥控；聚焦控制与监控 | 最完整的工程化参考：会话代际/所有权、事务 gate、event Probe 心跳、指数退避、Android socket 绑定、Apple `NWConnection.waiting` 处理、回前台立即 Probe、12s 握手 deadline、Nikon/Canon/Sony 分发；README 逐条写明「哪些是实测、哪些仍待真机」 | 五端重复实现；Wi-Fi 入网交给系统设置；PTP/IP 下载是整包 `GetObject`（`commandWithData` 返回 `byte[]`，最长 512 MB，不续传）；iOS `NSAllowsArbitraryLoads=true` 是反面示例；部分细节仅作者自述、非 Z30 实测 |
| **[z-sync（tejasChg，Z30 专属）](https://github.com/tejasChg/z-sync)** | Android 12+，Kotlin + Compose；`shared` JVM 模块（纯状态机/封包/排序，可 Mac 单测） | **Z30 最强实证**：`WifiNetworkSpecifier` 申请热点、不 `bindProcessToNetwork`、不因 PTP 失败释放租约；网络租约 vs PTP 会话分层；1 MiB `GetPartialObject` + `.part` + 安全偏移续传；MediaStore 入库 + 大小/MIME/目录去重；FGS `connectedDevice`；30 s `GetDeviceInfo` 心跳；60 s 未连上 → 找不到相机；颜色/密码错误分离；ColorOS 后台失败日志 | Android only；事件通道只读不派发（新照片靠重读列表）；`GetObject` 仍用于整文件读；`shared` 还是 JVM 模块不是 KMP；ColorOS 后台无解 |
| **[z-sync（freefrank，Z6III）](https://github.com/freefrank/z-sync)** | Android 10+，Kotlin；BLE 配对（未真机验证）+ AP/STA | 4 条并行 TCP 会话（相机接受才加，拒绝则持久化上限并降回 1）；1 MiB 块 + 4 缓冲流水线；`GetPartialObject 0x101B` 被拒 → 回退 Nikon `0x9431`；`DeviceBusy` 250ms×40 重试；断线从最后写入字节续传；失败 3 次转人工；同目录同名+同大小去重、重名不同文件改名；历史 SQLite 用「文件名+大小+拍摄时间」而非 handle；`GetLssImage 0x9522` 2MP/8MP 缩略；BLE 自动开 Wi-Fi | 仅 Z6III 实测；BLE 未真机验证；无内容哈希；Android only |
| **[aero-shutter](https://github.com/subhashraveendran/aero-shutter)** | Go TUI + Capacitor（React/TS）+ 原生 TCP 插件（Android/iOS）；PTP/IP 在 TS 侧复刻 | 1 MiB/4 MiB 分块、`.part` 续传、SQLite 去重、事件 `ObjectAdded`、固定 Nikon 兼容 GUID、Android 上「Wi-Fi 绑定 socket + 默认 socket 竞速」、iOS `requiredInterfaceType=.wifi`；明确 iOS 无分路由 | Capacitor 桥 base64 开销；两种实现（Go/TS）漂移；固定 GUID 是「伪装 Nikon App 身份」，不建议新项目效仿；作者称手机端仅 Android 实机更多，iOS 分发有限 |
| **[libgphoto2](https://github.com/gphoto/libgphoto2)** | C；Linux/macOS（README：主要 Unix-like，不提供 Windows 支持） | PTP 操作与 Nikon 兼容行为的「事实参考库」；`camlibs/ptp2/ptpip.c` 可对照报文；Nikon Z 支持列表；Z30 支持历史见发布说明 | LGPL；PTP/IP 事件处理是同步轮询（源码注释「Event handling not finished」），不适合移动端长连接/后台；无 iOS/Android 构建；`PTPIP.TXT` 是早期逆向，别当现行标准 |

### 6.2 连接状态机：必须拆开的四组状态

从 `tejasChg/z-sync` 的 [connection-reliability.md](https://github.com/tejasChg/z-sync/blob/master/docs/architecture/connection-reliability.md) 与 ZENCHE `PTPIP_PROTOCOL.md` §9 抽出的共识：

1. **网络租约（Wi-Fi）≠ PTP 会话**。PTP 操作失败只进入「重开 PTP 会话」；**只有 Android `onLost`、用户取消、App 明确结束会话**才释放网络租约。教训：PTP 失败 → `release()` → 注销 `requestNetwork` → 系统断相机热点 → 相机也关热点 → 页面闪回连接页。
2. **UI 意图 ≠ 已连接**。`Ready` 必须表示「网络租约可用 + 双 TCP 已就绪 + `OpenSession` 成功 + 健康屏障通过」，不能只表示「Wi-Fi 连上了」。
3. **每次尝试要有 generation / attempt token**。旧的重连循环、旧超时、旧回调不得关闭新会话；`disconnect()`、取消、恢复都要幂等。ZENCHE 用 session generation + `PTPIPSessionOwnership`；z-sync 用「带 generation token 的恢复循环」。
4. **错误要分类**：Wi-Fi 认证失败（清密码）、找不到热点（超时，不清密码）、`onLost`（重获网络）、PTP `SessionNotOpen`/`InvalidTransactionID`（重开 PTP，不释放租约）、`DeviceBusy`（退避重试）、对象消失（重读列表）、存储满（暂停队列）、用户取消（停止一切）。**不要把所有 `IOException` 都显示成「连接失败」。**

### 6.3 双 TCP 与重连：细节经验

- **两条 TCP 都要**：command/data（发起方驱动、事务串行）与 event（相机主动事件 + 心跳/Probe）。两条流不能由多个 reader 竞争同一包；event 通道要**常驻 reader**，持续消费 `Event`（type 8）与 `ProbeRequest`（13，需回 14）。(ZENCHE `PTPIP_PROTOCOL.md` §1、§9；CIPA DC-X005)
- **不要给 event socket 设置会让读线程退出的读超时**。z-sync（Z30）记录：事件连接若设 30 s 读超时，会在每次会话 30 s 后把事件读线程杀掉；其做法是 event 不设读超时、command 30 s 读超时。ZENCHE 则用「空闲超时 → 继续读」的循环，真正 FIN/IOException 才判死。→ **超时应区分「空闲」与「断链」**。
- **心跳**：ZENCHE 在 event 通道发 `ProbeRequest`（13）等 `ProbeResponse`（14），5 s 周期 / 3 s 超时，连续 3 次失败判离线；并注明「5s/3s 是产品策略偏离，不是 CIPA 规定值」。z-sync（Z30）用命令通道每 30 s 发 `GetDeviceInfo` 当心跳（并注明相机能容忍 30 s 静默；传图忙时不发）。→ **Z30 上两者都要测**：优先 event Probe（不与业务事务争用）；若 Z30 不响应 type 13/14，则退回 `GetDeviceInfo`（低优先级、仅在空闲时发）。
- **断线检测**：事件读线程的 FIN/异常、命令通道失败、心跳连续失败、Android `onLost`、iOS `NWPathMonitor`（只监听 `.wifi` 时）都要汇入同一恢复器；`NWConnection.waiting` 是可恢复状态，不要与 `.failed` 混为一谈，让 12 s 握手 deadline 与取消裁决终局。ZENCHE 的实践：握手有 deadline；事务有 deadline；deadline 后**退休该连接/session generation**，别让迟到响应留在流里被下一事务误读。
- **重连退避**：ZENCHE 1/2/4/8/16 s，封顶 30 s；z-sync（tejasChg）同一网络重开 PTP 等 1/2/4 s；freefrank 的自适应更复杂（相机不在时等待可拉长到 15 min）。→ 建议：**同网络重开 PTP：1/2/4 s；重新获取 Wi-Fi：1/2/4/8/16 s 封顶 30 s；用户动作立即重置为 0；手动断开不自动重连。** 退避期间 UI 显示「正在重连（第 n 次）+ 取消」。
- **回前台立即 Probe**：iOS 后台挂起定时器与网络回调，死链可能要等一个心跳周期才暴露；ZENCHE 在 `resumeAfterForeground()` 立即做一次互斥 Probe。→ 必做。
- **事务 gate**：一个 command 连接同时只能有一个完整事务（从分配 transactionID、发 OperationRequest、全部 data phase 到收 response）。注意 Swift actor / Kotlin coroutine 的 `await` 可重入：gate 必须覆盖整个事务，不是只包发请求。ZENCHE 的 `PTPIPSession` 用命令 gate + epoch。→ 实现为一个串行执行器/带所有权租约的 mutex；取消时正确归还 lease。

### 6.4 下载、去重、恢复：各家的做法与差别

| 主题 | 证据 | 建议 |
|---|---|---|
| 分块 | Z30 z-sync：1 MiB `GetPartialObject`；freefrank：1 MiB（注释：更大请求会让部分 Nikon 掉 Wi-Fi）；aero：4 MiB；ZENCHE：整包 `GetObject`（≤512 MB 内存） | **默认 1 MiB**，可按相机/固件回退到 512 KiB；不要整包入内存；可配置上限；测 `GetPartialObject 0x101B`，若被拒尝试 Nikon `0x9431`（需 Z30 验证） |
| 续传 | Z30 z-sync：`.part` + 安全偏移，`GetPartialObject(handle, offset, len)`；aero：`.part`，若偏移 > 总大小则重来；freefrank：`partials` 记录 written、以磁盘实际大小校对 | **以「已成功写入并落盘的偏移」为安全偏移**；重启后取 `min(DB 记录, 文件实际大小)`；对不上就从前一个安全块边界重来；整文件完成才算成功 |
| 原子性 | Z30 z-sync：写 `.part` → 大小校验 → 提交 MediaStore；aero：`.part` → rename | `.part` 在 App 私有目录；完成后校验/哈希 → 写 MediaStore（`IS_PENDING`）/Photos → 标记完成；失败/取消清理，不让半成品进相册 |
| 校验 | z-sync 两家：**仅大小校验**；aero：大小 + 未做哈希（Roadmap）；ZENCHE 桌面导入：SHA-256 清单 | 大小必须校验；**SHA-256 默认对「原片」在完成时计算并入库**（成本是一次整读）；若用户选择省电可只对大文件/RAW 做；哈希同时可用于导出校验、备份、重下判定 |
| 去重 | Z30 z-sync：MediaStore 大小+MIME+目录；freefrank：SQLite 历史 key = 文件名+大小+拍摄时间 + 目的目录同名同大小；重名不同文件改名；aero：SQLite `handle+name+size` | **不能用 handle 作唯一身份**（跨会话重编号）；用「相机身份（序列号/型号）+ 文件名 + 大小 + 拍摄时间（原始字符串）」稳定键；目的端再以「目录+文件名+大小」复核；同名不同大小不覆盖 |
| 句柄复用 | freefrank：缓存 `ObjectInfo` 跨会话，下载前 `lookup` 校验文件名/拍摄时间，变了就清缓存 | 列表缓存可跨会话，但下载前必须复核 handle 指向；`ObjectInfo` 只作短期缓存 |
| 失败策略 | Z30 z-sync：同网络重试 PTP；freefrank：普通失败 3 次后转人工、`DeviceBusy` 单独退避、存储满停队列；z-sync（Z30）重连上限 3 次 | 每文件最多 3 次（连接类失败不计/按恢复阶梯）；`DeviceBusy` 退避（250 ms 起、上限约 10 s）；存储满 → 暂停整个队列；永久错误（对象不存在、格式不支持）不重试 |
| 并发 | freefrank：最多 4 条会话（相机接受才加；加会话把主连接弄断则永久降为 1）；ZENCHE：单会话、命令串行；Z30 z-sync：单会话 | **v1 单会话**；用「读一块 → 写一块」的 2–4 缓冲流水线提升单链路吞吐；**不要在同一 command 连接并发事务**；v2 再按 freefrank 的方法做「2 条会话 + 自动降级」 |
| 相机限流 | Z30 z-sync：30 s 心跳、命令超时 30 s；freefrank：DeviceBusy 250 ms×40；aero：TCP keepalive/窗口/TCP_NODELAY；ZENCHE：会话级 gate、deadline | 长操作串行；Live View 与下载不要同时跑（如开取景则先暂停）；一次只读目录的一个分页/一个对象；节流（例如每块之间让出）；连续 DeviceBusy 时退避而不是重试风暴；失败时先停 Live View；热/低电时降速 |
| 事件驱动 | freefrank：`ObjectAdded` 0x4002；aero：`ObjectAdded`；ZENCHE：event reader 持续消费但业务事件未派发；Z30 z-sync：事件只读不解析 | v1 可「连接/回前台/手动刷新」时重读；v2 在 Z30 验证后订阅 `ObjectAdded` 并防抖；不要依赖事件作为唯一发现手段 |

### 6.5 libgphoto2 的定位

- **【证据·开源】许可**：LGPL-2.1-or-later；链接/分发要遵守 LGPL 义务（动态链接、提供可替换库等；静态链接到 iOS App 需谨慎）。([COPYING](https://github.com/gphoto/libgphoto2/blob/master/COPYING))
- **【证据·开源】平台**：README 称设计运行于大多数 Unix-like 平台，**Microsoft 平台暂不支持**；没有 iOS/Android 的官方构建/支持。
- **【证据·开源】实现**：`camlibs/ptp2/ptpip.c` 的 PTP/IP 是单会话、同步、轮询式：`ptp_ptpip_check_event()` 在收发命令时顺带查事件；文件头注释「Event handling not finished」。这与移动端需要「常驻 event reader + 并发恢复」不匹配。
- **【建议】**：把 libgphoto2 当**协议行为参考与测试 oracle**（尤其 Nikon 属性和 PTP 错误码），不要作为 App 依赖；如需复用其 C 代码，单独做许可与架构评估。ZENCHE 的 macOS 端用 libgphoto2 也说明它适合作桌面/桥接，不适合直接塞进手机。

### 6.6 要避开的坑（来自各仓库的教训）

- ❌ 把 Wi-Fi 租约的生命周期绑在 PTP 会话上（一报错就释放）。
- ❌ 给 event socket 设短读超时 / 把空闲超时当断线。
- ❌ 在同一 command 连接并发发事务（乱序响应、transactionID 不匹配）。
- ❌ 用 handle 作去重键；用文件名作唯一键（相机可能重名/重用）。
- ❌ 把整张 RAW/视频读进内存；把 4 MiB 当默认块大小。
- ❌ `bindProcessToNetwork` 把整个进程的网络绑到相机热点（后台日志/更新/上传全断）。
- ❌ 用 SnapBridge 的固定 GUID/配对身份冒充官方 App；用 `NSAllowsArbitraryLoads` 放行全部明文。
- ❌ 把「前台服务」当后台保活保证；不做恢复与偏移持久化。
- ❌ 只在模拟器测试 iOS 本地网络；只在有 SIM 的机器测试 Android 多网。

---

## 7. 建议的 App 逻辑架构

### 7.1 模块边界

```
┌──────────────────────────── UI 层（Compose / SwiftUI）────────────────────────────┐
│  ConnectJourney   Library/Gallery   Transfers   Settings/Diagnostics              │
└───────────────────────────────┬───────────────────────────────────────────────────┘
                                │ 意图 / 状态（StateFlow / @Observable）
┌──────────────────────────── App 层（原生，平台可共享语义）────────────────────────┐
│  ConnectionCoordinator   TransferQueue   LibraryRepository   CredentialsStore     │
│  DiagnosticsService      SessionOrchestrator（唯一持有 socket 生命周期）           │
└───────┬──────────────────────────────┬────────────────────────────┬────────────────┘
        │ 纯状态机/字节                   │ 平台 I/O                   │ 系统能力
┌───────▼──────────────────┐  ┌──────────▼─────────────┐  ┌──────────▼─────────────┐
│ 共享内核（Rust / KMP）   │  │ 平台适配层（Swift/Kotlin）│  │ 系统服务               │
│  PTP/IP codec & PTP ops  │  │  CameraNetwork          │  │ WifiNetworkSpecifier / │
│  transaction/session FSM │  │  Transport (dual socket)│  │ NEHotspotConfiguration │
│  transfer planner/resume │  │  BackgroundHost         │  │ FGS / BGTask / notices │
│  verify/hash/dedupe keys │  │  PhotoExporter          │  │ MediaStore / PhotoKit  │
│  error taxonomy          │  │  SecureStore / Logger   │  │ Keychain / Keystore    │
└──────────────────────────┘  └─────────────────────────┘  └────────────────────────┘
```

**边界规则**
- `SessionOrchestrator` 是全进程唯一的 socket / PTP 会话所有者；Activity/View 不直接持 socket。
- `ConnectionCoordinator` 是连接状态的唯一来源：接收「用户意图、网络回调、PTP 结果、传输结果」，决定下一步；不直接碰 socket。
- `TransferQueue` 不直接发 PTP；它向 `SessionOrchestrator` 申请带优先级的命令执行权。**所有 PTP 命令共用一条串行通道**。
- `CameraNetwork` 封装「租约」：申请、`Network` 对象、回调、`onLost`、释放；对上层只暴露「租约状态」与「socket 工厂 / 连接参数」。iOS 的等价物是 `NEHotspotConfiguration` + `NWConnection` 工厂（`requiredInterfaceType = .wifi`）。
- `LibraryRepository` 负责「导入记录/媒体索引」；`PhotoExporter` 只负责写系统相册/文件；两者组合为原子的「入库」步骤。
- 共享内核不调用平台 API，也不做定时器/socket；它由平台驱动（`tick`、`on_bytes`、`on_event`）。

### 7.2 连接状态机（两层 + 一个 generation）

**A. 网络租约（Wi-Fi）**
`None → Requesting → Available(Network) → Lost → Requesting …`；用户取消/结束 → `None`；认证失败 → `AuthFailed`（清该 SSID 密码）。

**B. PTP 会话**
`Closed → Opening → Open → Recovering → Failed`；任何 PTP 错误不直接改租约。

**C. UI 派生状态**（单一状态给界面）：
`Idle → Discovering（可选，只展示引导）→ JoiningNetwork（系统弹窗）→ WaitingNetwork → OpeningSession → Ready → ReconnectingNetwork / RecoveringSession → NeedsUser（重试用尽/权限被拒/密码错）→ Disconnected / Failed`

建议的恢复阶梯（对齐 `tejasChg/z-sync`）：

| 级别 | 触发 | 动作 | 租约 |
|---|---|---|---|
| 0 重试 | 读类 PTP 操作失败（无副作用） | 同会话稍后重试 1 次（仅读；`DeleteObject` 不盲目重放） | 保留 |
| 1 重开 PTP | 会话失效（`SessionNotOpen` 0x2003 / `InvalidTransactionID` 0x2004 / `SessionAlreadyOpen` 0x201E、socket 断、心跳 3 次失败） | 停 Live View；关闭两 TCP；等 1 s（再 2/4 s），在**同一 `Network`** 上重新握手 + `OpenSession`；恢复队列（从安全偏移） | 保留 |
| 2 重获网络 | Android `onLost` / iOS 路径丢失 | 标记 session 失效；暂停队列；按已存 SSID 重新申请租约；成功后重开 PTP；指数退避 1/2/4/8/16 s 封顶 30 s；有上限（例如 3–5 次或 60 s 无进展） | 重新申请 |
| 3 交给人 | 重试用尽、权限被拒、密码错、网络长期不可用 | 保留页面与队列摘要；显示「继续连接 / 取消」+ 可读原因 + 排查步骤；取消才清理 | 视情况 |

**Generation / 所有权规则（必须写进接口）**
- 每次 `connect()`、`reconnect` 调度、`disconnect()`、用户取消都会递增 `attemptId` / `generation`。所有异步回调（握手、读、超时、网络回调、Probe、发送完成）在改动状态或关闭资源前校验自己仍属于当前 generation；旧 attempt 的清理必须是无害 no-op。
- 计时器 watchdog 也绑定 generation（例如 12 s 握手 deadline），到期不直接 throw 到共享流，而是**退休当前 session**（关闭其 socket），使所有等待真正返回。
- `disconnect()` 幂等；用户手动断开后不自动重连；取消时先取消队列、再关 socket、最后释放租约。
- 心跳与重连互斥（同一时刻只有一轮恢复）；`probeIfIdle` 式 in-flight 门禁避免叠加 Probe。

**用户旅程要点**
- 首次：说明（相机菜单 → Wi-Fi 连接 → 建立）→ 输入相机密码 → Android 系统选网/允许 / iOS 系统弹「加入网络」→ Local Network 提示 → 进入「正在连接」→ 就绪。
- 密码错：仅当系统明确报告认证失败才标错并清除保存的密码；**超时/找不到热点不清密码**。
- 相机热点关闭：Android 回到「等待相机热点」（期间可重试/取消）；不显示「密码错误」。
- 回到前台：立即 Probe + 重绘状态；如果租约还在而 PTP 死了 → 级别 1；如果 `onLost` → 级别 2。

### 7.3 PTP 会话与事务引擎（共享内核）

- 握手：`InitCommandRequest` → `InitCommandAck`（取 connectionNumber、CameraName）→ event TCP → `InitEventRequest` → `InitEventAck` → 启动 event reader → `OpenSession`（0x1002，transaction 0，参数 1）→ 成功后 transactionID 从 1 递增。细节见 [`protocol.md`](./protocol.md)。
- **事务状态机**：`Idle → SendingRequest → DataIn(StartData/Data/EndData) → ReadingResponse` 或 `DataOut`；每步校验 transactionID / responseCode；超时/取消 → 退休该会话（不要复用旧流）。完整事务持有 session gate。
- **数据阶段**：data-in 支持 `TotalLength == UINT64_MAX` 的流式未知长度；否则累计长度必须等于声明值；单包上限（例如 64 MiB）与累计上限（例如 512 MB/单对象）按内核常量；**GetPartialObject 分块让单次读取保持小（1 MiB）**。若相机把大对象放在单个 EndData 包里，要支持流式分块入盘而不是整包入内存（ZENCHE 文档指出其 64 MiB 单包限制对 >64 MiB 对象的兼容问题）。
- **错误分类**：传输错误（超时/EOF/取消）→ 会话级别恢复；PTP `SessionNotOpen`/`InvalidTransactionID`/`SessionAlreadyOpen` → 会话失效；`DeviceBusy`(0x2019) → 退避；`AccessDenied`/`OperationNotSupported` → 能力/降级（如 `GetPartialObject` → `0x9431`）；`InvalidObjectHandle`(0x2009) → 对象不存在/句柄过期（重读列表）；其余 → 文件级失败。**不把 PTP 错误码等同于 Wi-Fi 丢失。**
- **能力协商**：`GetDeviceInfo`（0x1001）取 Manufacturer/Model/Serial/Operations；用 `Operations` 判断 `GetPartialObject`、`GetLssImage` 等是否可用；按相机缓存 capabilities（带固件/型号）；断连不清 capabilities，可重新探测。厂商识别失败可回退 CameraName 启发式，但会话失效类错误不得被吞（ZENCHE 的教训）。
- **事件分发**：event reader 常驻；`Event` 8 → 分配（`ObjectAdded` 0x4002 等）；`ProbeRequest` 13 → 立刻回 `ProbeResponse` 14；`ProbeResponse` 14 → 记心跳成功；未知事件记日志（脱敏）不崩溃。
- **请求优先级**：一条 command 通道，按优先级调度：当前预览 → 用户下载 → 可见缩略图 → 预取；Probe/心跳不得占业务事务（在 event 通道）；List 请求可分页，避免一次 `GetObjectHandles` 全量读（Z30 照片多时首次加载慢）。
- **取消**：取消下载 = 取消队列任务 + （若需要）取消当前事务；**不要**在别的线程越过互斥锁直接关正在读的 socket；应让 owner 关闭/中断（ZENCHE 记录：Android 需把连接中的局部 socket 纳入 generation 才能从 UI 线程非阻塞关闭，打断阻塞 connect/read）。

### 7.4 下载与校验流水线

```
选片 → 生成 TransferTask（持久化）
  → 校验 handle 仍指向预期对象（GetObjectInfo：名称/大小/拍摄时间；不符 → 清缓存重读）
  → 检查剩余空间（总量 + 余量）
  → 打开/创建 .part（App 私有 tmp）
  → 循环：
        offset = 已落盘安全偏移
        n = GetPartialObject(handle, offset, min(1 MiB, size-offset))
        write + flush（可选 fsync）
        checkpoint: bytes_done = offset + n
        （网络/会话错误 → 保留 .part，进入恢复；恢复后从 bytes_done 继续）
  → 完整：校验总大小 == size
  → （默认）SHA-256 整文件 → 校验/记录
  → 原子提交：写入 MediaStore（IS_PENDING）/ Photos → 清 pending → 更新 imported_file → state=DONE
  → 失败：记录错误码/尝试次数；3 次后标 FAILED（可手动重试）
```

- **安全偏移**：`bytes_done` 只在字节写入输出且 `flush` 后更新；重启后取 `min(bytes_done, 文件实际大小)`；若文件实际大小 > 记录，截断到记录；若 < 记录，退到实际大小（或上一个完整块边界）。
- **分块大小**：初始 1 MiB；可 profile 覆盖；对 `DeviceBusy` 或掉线可自适应降为 512 KiB；不要超过 4 MiB（经验证据）。如果相机 `GetPartialObject` 不支持 → 回退整包或不支持（v1 对 Z30 应是支持的，需实测）。
- **大小未知的流式数据**（`GetObject`）：如果使用整包/未知长度，边读边写 `.part`，按实际结束判定；但仍要校验（与 ObjectInfo 的 size 比较）。
- **哈希**：整文件完成后后台计算（可暂停/取消），不要阻塞 UI；对 RAW/视频优先。记录算法与值；导出/备份可复核。**若做「断点续传后哈希」，必须从头算完整文件**（不能拼接中途哈希），除非每块有相机侧哈希（PTP 没有）。
- **提交原子性**：Android 用 `IS_PENDING`；iOS 在 `PHPhotoLibrary.performChanges` 中创建；失败可重试。**App 私有原片**先落库再导出，避免系统相册失败导致原始数据丢失。
- **命名与目录**：可配置模板 `Pictures/NikonLink/YYYY/MM-DD/` 等；保留原始文件名；重名冲突不覆盖（自动后缀或询问）。日期来自相机 `CaptureDate` 的原始本地时间（无时区），不要用 UTC 重新解释（`tejasChg/z-sync` 架构文档记录了此坑）。
- **RAW+JPEG 配对**：同一基名/拍摄时间；UI 可按「一次快门」聚合；下载任务各自独立（不要强绑定成功/失败）；`GetLssImage` 的 2MP/8MP 是可选能力（Z30 未验证），不要把它当默认路径。
- **预览**：缩略图 `GetThumb`（小、快）→ 详情/大图按需 `GetPartialObject` 或本地库预览；RAW 用 NEF 内嵌 JPEG（`tejasChg/z-sync` 的 `EmbeddedJpeg` 思路），不要在手机上解码 NEF。

### 7.5 任务队列

**Task 类型**：`ListPage`、`Thumbnail(handle, priority)`、`Original(handle, size)`、`Preview(handle)`、`Export/Commit`（本地，不占 PTP）、`Hash`（本地，可延迟）、`DeleteObject`（若做，独立危险队列）。

**状态**：`QUEUED → RUNNING → (PAUSED) → DONE | FAILED | CANCELLED`。持久化字段：`id, camera_id, stable_key, handle, filename, size, bytes_done, state, attempts, error_code, temp_path, created_at, updated_at`。

**调度**
- 优先级（高→低）：当前查看的预览（本地或 PTP）→ 用户点选的下载（按点击顺序）→ 可见缩略图 → 预取缩略图。
- 串行：所有 PTP 请求经一个命令 gate；下载块之间可以穿插一个高优先级小请求（如当前预览/缩略图），但需在块边界让出（不要打断事务）。
- 并发：**单会话 + 读/写流水线**；`POOL=2–4` 个 1 MiB 缓冲（一个在收、一个在写），网络读与磁盘写分离；磁盘慢时反压（不要无限缓冲）。v1 不做多会话。
- 恢复：连接恢复后，队列从 `RUNNING` 转 `PAUSED` → 按原优先级继续；当前任务从安全偏移继续；不重下已完成文件。
- 取消：单任务取消 / 全部取消；取消时等待当前块边界或断开；UI 不假装已完成。
- 失败：`DeviceBusy` → 退避后自动重试（不占总失败次数或单独计数）；`NoSpace` → 停整个队列并提示；`ObjectGone` → 重读列表并标失败；重复失败 3 次 → `FAILED`（手动重试）。
- 分批加载目录：先读存储/目录树与最近 N 项；再向后分页；缩略图按可见页请求（每页 10–20 个）；避免一次性 `GetObjectHandles` + 全部 `GetObjectInfo`（Z30 照片多时很慢，`tejasChg` README 明确指出）。

### 7.6 本地数据模型与存储

**建议：SQLite（Android Room / iOS GRDB 或 SQLite.swift；若 KMP 则 SQLDelight）+ App 私有文件目录 + 系统相册。** 不把原片放 DB；DB 存元数据与任务。

| 表 | 关键字段 | 说明 |
|---|---|---|
| `camera` | `id`(PK), `model`, `serial`, `ssid`, `last_seen_at`, `capabilities_json`, `fw_version` | 相机身份；序列号来自 PTP DeviceInfo；ssid 用于记住热点；`capabilities_json` 缓存（GetPartialObject 支持、事件/Probe 支持、分块大小、是否接受多会话等） |
| `media_object` | `PK(camera_id, handle)`, `stable_key`, `filename`, `size`, `format`, `capture_time_raw`, `storage_id`, `width`, `height`, `thumb_state`, `last_seen_at` | 目录缓存；handle 只在本次/近期会话有效；`capture_time_raw` 保留原字符串 |
| `transfer_task` | `id`(PK), `camera_id`, `stable_key`, `handle`, `filename`, `size`, `bytes_done`, `state`, `attempts`, `error_code`, `temp_path`, `created_at`, `updated_at` | 崩溃/断开后的恢复依据；进度高频更新可节流（每块/每 0.5–1 s） |
| `imported_file` | `stable_key`(PK), `camera_id`, `local_path`, `export_uri` / `photos_local_id`, `export_kind`, `size`, `sha256`, `imported_at`, `dest_name` | 去重与「已保存」；SHA-256 可空（未校验） |
| `settings` | key/value（含用户偏好、上次 SSID） | 不存密码；密码进 SecureStore |
| `schema_migrations` | version | 迁移 |

- **稳定键**：`sha256(cameraSerial || '\0' || filename || '\0' || size || '\0' || capture_time_raw)`，截断或存 hex；**不要包含 handle/storage_id**。若相机无序列号（待验证），用 `model + ssid` 作相机身份并允许用户重命名。
- **去重判定**：`stable_key` 命中 `imported_file` → 已保存；否则查目的端（MediaStore/Photos/文件）同目录同名同大小 → 视为已存在并补登记；同名不同大小 → 不覆盖，自动改名或提示；无 `stable_key` 但有同大小同名文件 → 仍走人工确认（保守）。
- **文件目录**（App 私有）：
  - `Library/Originals/<cameraId>/<YYYY>/<MM-DD>/<filename>`（用户可选保留/不保留；至少保留到导出成功）
  - `Library/Temp/<taskId>.part`（可清理；启动/恢复时扫描）
  - `Library/Thumbs/<hash>.jpg`（LRU；可重建；不备份）
  - `Library/Logs/`（环形/保留 7 天或最多 N 个文件；脱敏）
- **导出副本**：Android MediaStore（Pictures/Movies）或 SAF 目录；iOS PHPhotoLibrary（addOnly）或「存储到文件」。导出与 App 库分离；删除 App 库不影响已导出的相册副本（除非用户确认）。
- **时间**：PTP CaptureDate 是相机本地时间（无时区）。保留 raw；分组按 raw 的年月日；写入 MediaStore `DATE_TAKEN` / Photos 时按手机本地时区解释或使用拍摄日期字段（需实测一致）；不要转 UTC 再转回。
- **密码与 GUID**：Keychain（`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` 或 `WhenUnlockedThisDeviceOnly`，`kSecAttrSynchronizable=false`）/ Android Keystore 加密的存储（AES-GCM；EncryptedSharedPreferences 或自建 + DataStore）。`allowBackup=false`。GUID 为安装级随机 16 字节，重装会变（可接受：重新连接/重新授权）。
- **容量**：导入前检查剩余空间（`size + 预留`）；低空间暂停；提供清理缓存/旧副本入口。

### 7.7 错误→用户文案映射（避免「玄学」）

| 场景 | 内部原因 | 用户文案 / 行动 |
|---|---|---|
| Wi-Fi 被拒 / 取消 | `userDenied` / `onUnavailable` | 「你取消了加入相机 Wi-Fi。重新连接」→ 重试按钮 |
| 认证失败 | `invalidWPAPassphrase` / auth fail | 「Wi-Fi 密码不对，请对照相机屏幕重输」；只清该 SSID 密码 |
| 找不到热点 | 超时 / 扫描无结果 | 「没找到相机热点。相机菜单 → 连接至智能设备 → Wi-Fi 连接 → 建立，确认屏幕上的 SSID」 |
| 本地网络被拒（iOS / Android 17+） | Local Network denied / permission denied | 「需要允许访问本地网络」+ 去设置步骤；不是「密码错」 |
| PTP 会话建立失败 | 握手超时/拒绝 | 「已连上相机 Wi-Fi，但相机没有响应；可能被 SnapBridge 占用。关闭其他相机 App 后重试」 |
| 传输中断 | socket / 心跳失败 | 「连接中断，正在重连…已保存 x MB，会从断点继续」；重试用尽给「继续连接」 |
| 相机忙碌 | DeviceBusy / 拍摄后写卡 | 「相机正在处理，稍等自动继续」；退避，不重复按快门 |
| 存储满 | 手机空间不足 | 「手机存储空间不足，已暂停」；清理后继续 |
| 相册写入失败 | PhotoKit/MediaStore error | 「已保存到 App 相册，但未能写入系统相册」+ 重试导出 |
| 任务被系统冻结 | 后台被杀（ColorOS 等） | 回前台：「上次传输被系统中断；已保存 x MB，点继续」；引导设置 |

### 7.8 可测试性与伪相机

- **共享内核**：`cargo test` / `commonTest` 覆盖：编解码往返、分包/粘包/畸形包、事务 ID、数据阶段长度（含 `UINT64_MAX`）、超时/取消、generation 淘汰、恢复阶梯、安全偏移、去重键、错误分类。
- **本地伪相机**（loopback TCP，脚本驱动）：握手、`OpenSession`、`GetDeviceInfo`、列目录、`GetThumb`、`GetPartialObject` 分块、`DeviceBusy`、`SessionNotOpen`、延迟、半包、FIN、半开、断网（延迟/丢弃响应）、重启、多客户端拒绝、`ObjectAdded` 事件、Probe 13/14。用场景文件驱动，断言「最终文件字节一致 / 无重复 / 续传偏移正确 / 无泄漏 socket」。
- **故障注入**：传输到 37% 时断 TCP；写入一半时杀 App；网络 `onLost`；权限拒绝；超时；`GetPartialObject` 返回 0 字节；`ObjectInfo` 句柄被复用；同名不同大小；存储满。
- **平台适配层**：用 fake transport 在 JVM/Swift 单测；真机做「网络回调/权限/相册」集成测试。ZENCHE 有 `android-ptpip-harness` / `apple-ptpip-harness` / `windows-ptpip-harness` 的先例，可借鉴。
- **真机矩阵（建议）**：Android 12 / 14 / 16 / 17（Pixel、三星、小米 HyperOS、一加/OPPO ColorOS）；iOS 17 / 26 / 27（至少一台）；Z30 当前固件 + 一张格式化卡 + 不少于 200 张混合文件（JPEG/NEF/MOV）；覆盖前台/后台/锁屏/来电/切换 Wi-Fi/相机关机/VPN/省电模式/低电量/飞行模式/通知拒绝/权限撤销。
- **观测点**：每个恢复级别、每个失败阶段都能在诊断日志里用时间戳还原；测试断言 UI 状态、租约、会话、队列四者一致（无「UI 显示已连接但无 socket」）。

---

## 8. 隐私、安全与可观测性

### 8.1 原则

- **不落云**：无账号、无云端图片/元数据上传；相机 Wi-Fi 密码、照片、EXIF 的位置/GPS 都不离开设备。更新检查、可选的日志/崩溃上报是唯二例外，需默认关闭或明确 opt-in，并在 UI/隐私政策里写清楚。
- **最小权限**：Android v1 不需要位置、不需要读取相册；iOS 不需要位置、不需要读相册（仅 `addOnly`）。不申请 `PHPhotoLibrary.readWrite`、`READ_MEDIA_*`。
- **威胁模型（诚实版）**：PTP/IP **明文、无应用层认证**；相机 AP 的 WPA2-PSK 是唯一无线层保护；同网段的攻击者可能连接相机或嗅探（取决于网络）。因此：优先 AP 直连；STA 仅限可信家庭/工作室网络，且 UI 提示；下载后校验、校验和/哈希只用于完整性而非身份认证；不要把 PTP/IP 当安全通道，不要向相机发送任何账号令牌或隐私数据。
- **身份校验**：配对/首次连接成功后保存 `model + serial`；后续 `OpenSession` 后比对本机记录，若不符（同名热点被别的相机占用）提示「这不是上次那台相机」；`DeviceInfo` 的 Serial 是否 Z30 返回、是否稳定需实测。
- **不冒充**：不复用 SnapBridge 的固定 GUID / 配对身份；每次安装生成自己的 GUID。我们不依赖「让相机以为是官方 App」来跳过授权；若某能力只能靠冒充实现，则不作为 v1 能力。

### 8.2 凭据与密钥

| 项 | Android | iOS |
|---|---|---|
| 相机 Wi-Fi 密码 | Keystore 保护的 AES-GCM（EncryptedSharedPreferences / 自建 + DataStore）；不写日志；不进备份 | Keychain `kSecClassGenericPassword`；`ThisDeviceOnly`；`kSecAttrSynchronizable=false` |
| PTP Initiator GUID | 内部存储（随机 16 B；不算秘密但按敏感处理） | 同左（Keychain 或 UserDefaults；建议 Keychain 以免备份迁移） |
| 上次 SSID/型号/序列号 | 普通偏好存储 | 普通偏好存储（避免用 iCloud 同步） |
| 导出/日志 | 不含密码、完整 GUID、GPS、照片内容；SSID 与文件名可选脱敏/哈希 | 同左 |

- Android：`allowBackup="false"`；如需 `dataExtractionRules` / `fullBackupContent` 明确排除敏感文件；不要在 WebView/JS bridge 暴露凭据。
- iOS：Keychain 条目用 `kSecAttrAccessibleWhenUnlockedThisDeviceOnly`（或 AfterFirstUnlock，视后台需要；v1 前台 only 时 `WhenUnlockedThisDeviceOnly` 足够）；不打开 `kSecAttrSynchronizable`；不需要单独 entitlement。
- 加密库选择：Android 的 `androidx.security:security-crypto` 需评估维护状态（社区有弃用讨论）；若不确定，直接用 Keystore + AES-GCM 自建轻量封装（注意 IV/版本/迁移）。
- **忘记相机**：清密码、GUID 之外的相机记录、已保存的导出索引（是否删 App 库照片需二次确认）；Android 释放租约并提示到系统 Wi-Fi 设置忘记该网络；iOS `removeConfiguration(forSSID:)`。**App 不删除用户已保存到系统相册的照片**。

### 8.3 日志、崩溃与可观测性

- **本地诊断日志**：结构化（`ts, level, tag, event, fields`），环形文件（例如 7 天 / 最多 20 MB / 5 个文件）；Android Logcat 只输出 warning 以上；iOS 用 `OSLog` + `privacy: .private` 标敏感字段；`DiagnosticLogger` 统一脱敏。
- **脱敏清单**：Wi-Fi 密码（只记长度）、GUID（只记前 4 位或哈希）、SSID（默认部分掩码，如 `NIKON Z 30_****`）、相机序列号（后 4 位）、完整文件名/GPS/EXIF（默认不记；用户导出诊断包时预览并确认）、URL query/token。**绝不记录** PTP 文件内容、缩略图、照片、`Authorization`、Keychain 数据。
- **崩溃/错误上报**：默认**不接入**第三方 SDK；提供「导出诊断包」（文本/JSON + 可选最近日志）由用户通过系统分享发送。若产品决定接入 Crashlytics/Sentry：关闭自动 PII（`sendDefaultPii=false`）、关闭自动截图/面包屑中的文件名、加隐私声明与数据保留策略；并在设置里提供关闭开关。iOS 需按 App Store 要求维护隐私清单（`PrivacyInfo.xcprivacy`）与追踪声明（上架前复核）。
- **可观测指标（本地聚合，不上云）**：`connect_attempts/success`、`time_to_lease`、`time_to_ready`、`failure_stage`、`ptp_open_ms`、`first_thumb_ms`、`transfer_bytes/s`、`resume_count`、`device_busy_count`、`lease_lost_count`、`ptp_recover_level`、`background_killed`（上次在前台状态/未完成任务）、`export_fail`。诊断页可查看并导出（不含内容）。
- **会话 ID**：每次 App 进程启动生成随机短 ID，附在日志；不要用设备指纹/IMEI/IDFA；iOS 不申请 ATT；Android 不做广告 ID。
- **「可解释性」作为一等需求**（与产品机会 A 对齐）：连接页实时显示阶段（正在申请相机 Wi-Fi / 已连上，等待相机响应 / 相机忙…），错误页给出下一步动作与一键重试；「复制诊断信息」按钮。这比云端监控更重要。

---

## 9. 风险登记与备选路线

### 9.1 风险表

| # | 风险 | 证据/概率 | 影响 | 缓解 / 验证 |
|---|---|---|---|---|
| R1 | Z30 的 PTP/IP 能力与第三方实现有差异（事件/Probe、`GetPartialObject`、`GetLssImage`、属性） | 中高；ZENCHE 明确不能称规范值；Z30 z-sync 已验证 `GetPartialObject`、未用 Probe/事件 | 断连/无法续传/功能缺失 | 第 1 周 spike：握手→OpenSession→列目录→1 MiB 分块→断点续传；Probe/GetDeviceInfo 两种心跳都测；能力按固件缓存 |
| R2 | iOS 无法后台传输 | 高（无解） | 大文件必须前台；用户预期 | 文案「请保持前台」；切后台宽限保存偏移；回前台续传；Live Activity/通知提升感知；不承诺后台 |
| R3 | Android 厂商冻结/杀 socket（ColorOS 等） | 高（有日志实证） | 后台传输中断、相机热点关闭 | 前台服务 + 电池白名单引导；前台优先；恢复阶梯；将「后台」标为「尽力而为」；实测机型写清楚 |
| R4 | Android 17 本地网络权限 | 确定（target 37+） | 未授权时 TCP 超时；权限弹窗接受率 | target 36 起步；v1.1 升 37 前加 `ACCESS_LOCAL_NETWORK` + 解释 + 拒绝引导；Android 17 真机测试 |
| R5 | iOS Hotspot Configuration entitlement / App Review | 中 | 无法 App 内加入热点 | 正确启用 capability；准备审核说明；回退到系统设置手动加入；真机测 `apply` |
| R6 | BLE 配对/自动开 Wi-Fi 不可用或脆弱（SnapBridge 专有协议） | 高（Z30 无公开验证） | 无法做「蓝牙后台自动同步」 | 不阻塞 v1；Wi-Fi 模式无 BLE 即可用；BLE 仅 v2 PoC；失败则产品退回「手动 Wi-Fi」；不复用官方身份 |
| R7 | STA（同路由）模式不可用/不安全 | 中（Z30 手册有 computer 模式，但 SnapBridge Z30 STA 标不支持） | 无法「手机与相机同路由高速传」 | v1 不做；v2 验证；STA 仅可信网络；不做默认 |
| R8 | 官方 SDK 不能上手机 | 确定（只有 Win/macOS） | 无法复用官方 RAW/遥控能力 | 自研 PTP/IP（本方案）；可选桌面桥（见 §9.2）；Apple 平台不承诺 NEF 解码，用内嵌 JPEG 预览 |
| R9 | iOS 系统相册不接受 NEF / EXIF 保留不完整 | 中 | RAW 体验断裂 | 真机验证；NEF 至少落 App 文件库 + 文件导出；JPEG/HEVC 走 `PHAssetCreationRequest` 原数据；不做重编码 |
| R10 | Android MediaStore 对 NEF 的行为因厂商而异 | 中 | NEF 不在相册显示 | App 库 + Download 兜底；`tejasChg` Z30 实测写 `Pictures/Z-Sync` 可作参考；目标机型验证 |
| R11 | 相机只有单客户端；SnapBridge 后台占着 | 高 | 连接失败/被踢 | 连接前提示关闭 SnapBridge；检测 `DeviceBusy`/`SessionAlreadyOpen`；错误文案明确 |
| R12 | 相机固件更新改变行为 | 中 | 回归 | 记录已验证固件；启动时提示不兼容风险；回归清单；灰度/回滚；不在 v1 声明「永久兼容」 |
| R13 | 大文件/长视频、发热、低电 | 中 | 中断、相机降速/关机 | 分块 + 退避；暂停 Live View；低电/高温提示；队列可暂停；测 4K 片段 |
| R14 | 存储/时钟/去重正确性 | 中 | 重名覆盖、重复/漏传 | 稳定键 + 目的端校验；同名不同大小不覆盖；保留 raw 拍摄时间；测试边界（午夜/时区/无日期） |
| R15 | 权限/隐私政策、应用商店合规 | 中 | 被拒/下架 | 最小权限；隐私政策；不冒充 Nikon 商标；不抓包/不逆官方 SDK；BLE 协议来自公开资料时评估合规（见 protocol.md） |
| R16 | 范围蔓延（远程/实时取景/编辑） | 高 | 延期 | v1 只做「浏览—传输—入库—恢复」；其他各自设 Gate（与 `protocol.md`、`product.md` 对齐） |

### 9.2 「官方 SDK 上不了手机」时的路线

1. **主路线（本方案）**：自研 PTP/IP + 原生平台适配。证据：Z30 上 `tejasChg/z-sync` 已跑通；ZENCHE、aero-shutter、libgphoto2 交叉验证。这是唯一能同时覆盖 Android+iOS 的路线。
2. **桌面桥（可选增强，不是替代）**：macOS/Windows 用 Nikon Remote Module SDK 2.x（支持 Z30）+ NEF/NRW Image SDK；手机通过可信局域网与桥通信（ZENCHE 已有「可信局域网 Mac 相机桥」）。
   - 优点：可拿到官方 RAW 解码/参数/遥控/监看；手机端可只做 UI。
   - 缺点：要求用户开电脑；桥与手机的发现/配对/安全（TLS、一次性配对码）复杂；iOS 后台仍断；不能称为「替代 SnapBridge 的纯手机 App」。
   - 适合：v2 的「RAW 显影/专业遥控」增值；或作为 v1 高风险能力的验证探针。
3. **读卡器 / USB-C 导入（兜底）**：Android 可做 USB/PTP（ZENCHE Android 有 USB Host 实现），iPhone 15+ 可读卡器导入「文件」；可靠但非无线，作为「大卡批量导入」的备选。
4. **相机推送（FTP/HTTP/WebDAV 接收端）**：相机「连接至计算机」可自动上传；手机在前台起本地接收服务（ZENCHE 的 FTP/PASV、HTTP/WebDAV 收件箱证明可行）。
   - 需要相机与手机在同一可信路由（STA），Z30 的 FTP/上传能力与iOS 前台/后台限制需验证；iOS 进后台会停服务；不是 v1 主路径。
5. **BLE 自动传图（实验）**：freefrank z-sync 在 Z6III 上做了 SnapBridge BLE 逆向（未真机验证），Z30 无公开证据；只作为 v2 探索，不作为承诺。
6. **不做**：反编译官方 SDK、复用 SnapBridge 的 DeviceID/配对凭据、改相机固件、绕过配对、诱导用户降级固件等（合规红线，见 protocol.md）。

### 9.3 落地前的 Go/No-Go 验证（建议 2 周内）

| Gate | 验证内容 | 通过标准 |
|---|---|---|
| G0（第 1 周） | Android 单端：`WifiNetworkSpecifier`（真机，含小米/OPPO）→ 逐 socket 绑定 → PTP/IP 握手 → OpenSession → 列目录 | 10 次连接 ≥ 8 次成功；有错误分类与可读错误；`onLost` 后能重获租约；不释放租约的 PTP 重开通过 |
| G1（第 2 周） | 连续下载 50 张（含 NEF/视频）+ 断网续传 + 杀进程恢复；1 MiB 分块；大小/哈希校验；MediaStore 入库去重 | 无坏文件/重复；断点续传偏移正确；`DeviceBusy` 可恢复；相机热点不因我们的请求关闭 |
| G2（第 2–3 周） | iOS 单端：`NEHotspotConfiguration` + Local Network + 前台下载 + 回前台恢复 | 真机完成一次 20 张下载并入库；Local Network 被拒/允许两条路径文案正确；`joinOnce=false` 下「忘记相机」正确 |
| G3（可选，v2） | BLE 配对/自动开 Wi-Fi；实时取景/遥控；STA | 独立 Gate；不过就砍功能，不阻塞 v1 |

**最小可行架构落地顺序**：共享内核协议层（编解码 + 伪相机单测）→ Android `CameraNetwork` + 单会话传输 → 队列/恢复/入库 → iOS 同一内核 + 平台适配 → 后台与可观测性 → v2 能力。先做「一条真机链路 + 可恢复」，不要先写 UI。

---

## 10. 最低版本、权限与配置清单（v1 草案）

### 10.1 版本

| 项 | 建议 | 说明 |
|---|---|---|
| Android `minSdk` | **31（Android 12）** | `WifiNetworkSpecifier` 实际自 API 29 可用；31 起有 `isStaConcurrencyForLocalOnlyConnectionsSupported` 与新的蓝牙权限模型；Android 12 之前（10/11）「连相机热点会断主 Wi-Fi」且有历史权限包袱，v1 直接放弃，降低测试面。若业务要求可降到 29/30，但要补测并写明限制。 |
| Android `targetSdk` / `compileSdk` | **36**（v1）；计划 37 | v1 规避 Android 17 `ACCESS_LOCAL_NETWORK` 强制；升 37 前完成权限接入与测试（官方：target ≤36 时不要声明/请求该权限）。以 Google Play 当期目标 API 要求为准（本稿未核验 2026 年 Play 截止日期）。 |
| iOS 最低 | **17.0** | 技术下限 iOS 14（Local Network 权限、PhotoKit `.addOnly`、SwiftUI）；17 为收敛测试矩阵；如覆盖优先可到 16。iOS 11+ 才有 `NEHotspotConfiguration`。当前新机在 iOS 26/27 代际。 |
| Xcode / Swift | 以本机 App Store 要求为准 | Swift Concurrency；iOS 26+ 的 Live Activity / AccessController 变化需回归。 |
| 凭据 | Android Keystore；iOS Keychain | 见 §8.2。 |

### 10.2 Android manifest 关键项（草案）

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.CHANGE_NETWORK_STATE" />
<uses-permission android:name="android.permission.CHANGE_WIFI_STATE" />
<uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES"
    android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"
    android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<!-- 仅做 BLE 时（v2）：BLUETOOTH_SCAN(neverForLocation), BLUETOOTH_CONNECT；旧版 BLUETOOTH/ADMIN maxSdk=30 -->
<!-- 使用 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 前先确认 Play 政策；v1 优先用设置页引导 -->
<application android:allowBackup="false" ...>
  <service android:name=".session.CameraSessionService"
      android:exported="false"
      android:foregroundServiceType="connectedDevice|dataSync" />
</application>
```

- `targetSdk 37` 时再加 `<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />` 并在连接前运行时请求；**target 36 时不要声明/请求**（官方明确说明）。
- 如果只做相机热点路径、不做 Wi-Fi 扫描：不调用 `startScan/getScanResults`，不申请位置（BLUETOOTH 旧版除外）。

### 10.3 iOS Info.plist 关键项（草案）

| Key | 用途 | 备注 |
|---|---|---|
| `NSLocalNetworkUsageDescription` | Local Network 权限弹窗文案 | 必填（首次 TCP 到相机 IP 触发） |
| `NSPhotoLibraryAddUsageDescription` | 仅添加保存到相册 | v1 用 `.addOnly` |
| `NSBluetoothAlwaysUsageDescription` | v2 BLE 时 | v1 不用 BLE 可不加；加则必须写用途 |
| `NSLocationWhenInUseUsageDescription` | GPS 标记/读未脱敏 EXIF 时 | v1 不需要；`fetchCurrent` 可因「本 App 配置了当前网络」满足，不必位置 |
| `NSBonjourServices` | 仅用 Bonjour 时 | 直连 IP 不需要 |
| `UIBackgroundModes` | 仅 `bluetooth-central`（v2）/ `processing`（若做实验） | **不要**为了让 PTP 后台跑而虚报模式；没有任意 TCP 的后台模式 |
| `NSAppTransportSecurity` | 仅 HTTP 接口需要 | `NSAllowsLocalNetworking` 定向放行；**不要** `NSAllowsArbitraryLoads=true` |
| Xcode Capability | **Hotspot Configuration** | 需在 App ID/Provisioning 中启用；`com.apple.developer.networking.wifi-info`（读当前 SSID 时）；v1 最好也启用，便于校验 SSID；确认 Apple 开发者账号可启用 |
| Info.plist / Privacy | 隐私政策；iOS 隐私清单 | 上架前按当前 App Store 要求补齐 |

### 10.4 验收清单（架构侧）

- [ ] 任一时刻只有一个 `NetworkLease` 与一个 PTP session；重复点击不产生双租约/双 socket（generation 测试）。
- [ ] PTP 读失败不释放租约；`onLost` 才释放；手动断开不重连；旧 attempt 不能关新会话。
- [ ] 1 MiB 分块、`.part`、安全偏移；断网/杀进程/回前台后续传；最终文件大小与 SHA-256 正确。
- [ ] 目的端去重（同名同大小跳过；同名不同大小改名）；不重复入相册。
- [ ] MediaStore `IS_PENDING` 清理；iOS `.addOnly` 不请求读权限；NEF 行为符合验证结论。
- [ ] 本地网络被拒、Wi-Fi 被拒、认证失败、相机忙、SnapBridge 占用各有可读文案与下一步。
- [ ] 后台：Android FGS 通知显示进度/停止；`onTimeout` 正确收尾；iOS 切后台保存偏移，回前台立即 Probe。
- [ ] 日志不含密码/完整 GUID/GPS/图片内容；诊断包可预览；无云端上传（除用户主动）。
- [ ] 目标机型矩阵：小米/一加/OPPO（ColorOS）后台行为记录在案；iOS 17/最新真机通过。

---

## 11. 参考来源（访问日期 2026-12-21）

### Android 官方
- [WifiNetworkSpecifier](https://developer.android.com/reference/android/net/wifi/WifiNetworkSpecifier) · [Builder](https://developer.android.com/reference/android/net/wifi/WifiNetworkSpecifier.Builder) · [WifiManager](https://developer.android.com/reference/android/net/wifi/WifiManager) · [WifiNetworkSuggestion](https://developer.android.com/reference/android/net/wifi/WifiNetworkSuggestion)
- [Wi-Fi infrastructure overview](https://developer.android.com/develop/connectivity/wifi/wifi-infrastructure) · [Wi-Fi Network Request API for P2P connectivity](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap)
- [Wi-Fi STA/STA concurrency（AOSP）](https://source.android.com/docs/core/connect/wifi-sta-sta-concurrency)
- [ConnectivityManager](https://developer.android.com/reference/android/net/ConnectivityManager) · [Network](https://developer.android.com/reference/android/net/Network) · [Wi-Fi permissions](https://developer.android.com/develop/connectivity/wifi/wifi-permissions) · [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types) · [FGS timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout) · [FGS background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
- [User-initiated data transfer](https://developer.android.com/develop/background-work/background-tasks/uidt) · [Data transfer background task options](https://developer.android.com/develop/background-work/background-tasks/data-transfer-options)
- [Android 15 behavior changes (background network restrictions)](https://developer.android.com/about/versions/15/behavior-changes-all)
- [Local network permission (Android 17)](https://developer.android.com/privacy-and-security/local-network-permission) · [Android 17 behavior changes (target 37)](https://developer.android.com/about/versions/17/behavior-changes-17)
- [MediaStore guide](https://developer.android.com/training/data-storage/shared/media) · [Photo picker](https://developer.android.com/training/data-storage/shared/photopicker) · [Android 14 partial photo/video access](https://developer.android.com/about/versions/14/changes/partial-photo-video-access)

### Apple 官方 / 开发者
- [NEHotspotConfiguration](https://developer.apple.com/documentation/networkextension/nehotspotconfiguration) · [joinOnce](https://developer.apple.com/documentation/networkextension/nehotspotconfiguration/joinonce) · [NEHotspotConfigurationManager](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager) · [apply(_:completionHandler:)](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager/apply(_:completionhandler:)) · [NEHotspotNetwork.fetchCurrent](https://developer.apple.com/documentation/networkextension/nehotspotnetwork/fetchcurrent(completionhandler:)) · [NEHotspotConfigurationError](https://developer.apple.com/documentation/networkextension/nehotspotconfigurationerror) · [Hotspot Configuration Entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.networking.hotspotconfiguration)
- [TN3179: Understanding local network privacy](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy)
- [TN3115: Bluetooth State Restoration app relaunch rules](https://developer.apple.com/documentation/technotes/tn3115-bluetooth-state-restoration-app-relaunch-rules)
- [Core Bluetooth](https://developer.apple.com/documentation/corebluetooth) · [scanForPeripherals](https://developer.apple.com/documentation/corebluetooth/cbcentralmanager/scanforperipherals(withservices:options:)) · [CBCentralManagerOptionRestoreIdentifierKey](https://developer.apple.com/documentation/corebluetooth/cbcentralmanageroptionrestoreidentifierkey)
- [URLSessionConfiguration.background(withIdentifier:)](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/background(withidentifier:)) · [waitsForConnectivity](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/waitsforconnectivity)
- [Extending your app's background execution time](https://developer.apple.com/documentation/uikit/extending-your-app-s-background-execution-time) · [About the background execution sequence](https://developer.apple.com/documentation/uikit/about-the-background-execution-sequence) · [BGTaskScheduler](https://developer.apple.com/documentation/backgroundtasks/bgtaskscheduler)
- [NWParameters.requiredInterfaceType](https://developer.apple.com/documentation/network/nwparameters/requiredinterfacetype) · [NSAllowsLocalNetworking](https://developer.apple.com/documentation/bundleresources/information-property-list/nsapptransportsecurity/nsallowslocalnetworking)
- [Delivering an Enhanced Privacy Experience in Your Photos App](https://developer.apple.com/documentation/photokit/delivering-an-enhanced-privacy-experience-in-your-photos-app) · [requestAuthorization(for:handler:)](https://developer.apple.com/documentation/photos/phphotolibrary/requestauthorization(for:handler:)) · [PHAccessLevel.addOnly](https://developer.apple.com/documentation/photos/phaccesslevel/addonly)
- [Apple Support: About Connectivity Assist](https://support.apple.com/en-us/127686) · Apple Developer Forums（DTS 回复）：[Using Cellular Data While Connected to Wifi](https://developer.apple.com/forums/thread/655183)、[Use cellular data while connected to hardware Wi-Fi](https://developer.apple.com/forums/thread/782041)、[Making a request strictly over cellular](https://developer.apple.com/forums/thread/763205)

### 尼康官方
- [Z30 Reference Guide · Connecting to smart devices](https://onlinemanual.nikonimglib.com/z30/en/10-03.html) · [Connect to computer](https://onlinemanual.nikonimglib.com/z30/en/09-06-27.html) · [Z30 Reference Guide 首页](https://onlinemanual.nikonimglib.com/z30/en/)
- [Nikon SDK Information](http://sdk.nikonimaging.com/information/en)（Remote Module SDK 2.x 支持 Z30；Windows/macOS）

### 标准
- [CIPA DC-X005（PTP-IP）](https://www.cipa.jp/std/documents/e/DC-X005.pdf) · ISO/PIMA 15740（PTP）

### 开源实现
- [Tauber01/ZENCHE](https://github.com/Tauber01/ZENCHE) — [README](https://github.com/Tauber01/ZENCHE/blob/main/README.md) · [docs/PTPIP_PROTOCOL.md](https://github.com/Tauber01/ZENCHE/blob/main/docs/PTPIP_PROTOCOL.md) · [RemoteCaptureServices.swift](https://github.com/Tauber01/ZENCHE/blob/main/native/ios/NikonLink/Connectivity/RemoteCaptureServices.swift) · [PtpIpCamera.java](https://github.com/Tauber01/ZENCHE/blob/main/native/android/app/src/main/java/com/tauber/nikonlink/PtpIpCamera.java)
- [tejasChg/z-sync（Z30）](https://github.com/tejasChg/z-sync) — [README](https://github.com/tejasChg/z-sync/blob/master/README.md) · [architecture.md](https://github.com/tejasChg/z-sync/blob/master/docs/architecture/architecture.md) · [connection-reliability.md](https://github.com/tejasChg/z-sync/blob/master/docs/architecture/connection-reliability.md) · [coloros-background-drop.md](https://github.com/tejasChg/z-sync/blob/master/docs/solution/coloros-background-drop.md)
- [freefrank/z-sync](https://github.com/freefrank/z-sync) — [README](https://github.com/freefrank/z-sync/blob/main/README.md)
- [subhashraveendran/aero-shutter](https://github.com/subhashraveendran/aero-shutter) — [README](https://github.com/subhashraveendran/aero-shutter/blob/main/README.md) · [TcpSocketPlugin.kt](https://github.com/subhashraveendran/aero-shutter/blob/main/mobile/plugins/tcp-socket/android/src/main/java/com/aeroshutter/tcpsocket/TcpSocketPlugin.kt) · [TcpSocketPlugin.swift](https://github.com/subhashraveendran/aero-shutter/blob/main/mobile/plugins/tcp-socket/ios/Plugin/TcpSocketPlugin.swift) · [importer.go](https://github.com/subhashraveendran/aero-shutter/blob/main/internal/importer/importer.go)
- [gphoto/libgphoto2](https://github.com/gphoto/libgphoto2) — [camlibs/ptp2/ptpip.c](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/ptpip.c) · [PTPIP.TXT](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/PTPIP.TXT) · [PTPIP.html](https://github.com/gphoto/libgphoto2/blob/master/camlibs/ptp2/ptpip.html) · [COPYING (LGPL-2.1)](https://github.com/gphoto/libgphoto2/blob/master/COPYING)

### 本仓库配套调研
- [`research/protocol.md`](./protocol.md)：Z30 协议、SnapBridge 机制、官方 SDK 平台与法律边界；[`research/product.md`](./product.md)：用户痛点、竞品、MVP 范围与指标。

---

> **下一步建议**：本文作为架构决策基线；请 lead 将其与 `protocol.md` 的 Go/No-Go 门槛、`product.md` 的 MVP 范围合并成一份实现计划。最优先的两个真机验证是 **G0（Android AP → PTP/IP → 列目录）** 与 **G1（1 MiB 分块 + 断点续传 + MediaStore 去重）**；iOS 前台链路与 Android 17 本地网络权限作为紧随其后的 Gate。
