# Nikon Z30 连接协议与第三方接入可行性调研

> **交付物**：`research/protocol.md`（共享任务 `task-1`）
> **调研日期**：2026-12-21（Asia/Shanghai）；所有 URL 的访问日期均为 2026-12-21，另有说明除外。
> **性质**：桌面公开资料调研（官方手册/官方 SDK 网站/官方商店说明/公开仓库与文档）。**未接触 Z30 真机，未下载或接受 Nikon SDK 许可，未做任何协议抓包/逆向操作。** 本文不是法律意见。
> **配套**：给设计文档用的技术可行性依据；正文用 `〔A〕`=官方一手、`〔B〕`=可复核的第三方实测/源码、`〔C〕`=可信二手或未充分验证的第三方声明、`〔D〕`=推断/待实测。级差说明见 §1。

---

## 0. 结论摘要（TL;DR）

1. **最可行的主路径是「相机 Wi-Fi AP 热点 + PTP/IP（TCP 15740）」，且已有 Android 第三方在 Z30 上实机跑通读目录、下载、删除。** 〔B〕`z-sync` 在 Z30 + Android 12+ 上验证了这条链路；AeroShutter、ZENCHE、N-Link、libgphoto2 等提供交叉旁证。**这是 v1 应押注的路径。**
2. **Nikon 没有可用于手机的官方连接 SDK。** Remote Module SDK 最新 2.2.0（2026-12-15）已支持 Z30（自 2.0.0，2026-03-31），但只提供 Windows 11 / macOS 26、15、14 的 64 位运行库与文档，**没有 iOS/Android 运行时**；官方定位是「连接计算机的相机」。〔A〕
3. **蓝牙（BLE 智能设备模式）可行，但不是 Z30 上已证实可用的配网捷径。** BLE 配对、时钟、GPS 注入已在 Z50II / Z8 / Z7II 等机型被第三方跑通（NSG、furble、snapbridge-id-extractor、N-Link），**但需要同时完成传统蓝牙（BR/EDR）bonding**；公开资料没有任何 Z30 的 BLE 实机证据。BLE 下发 Wi-Fi 凭据（特征 `0x2004`）只在较新 Z 机型的第三方代码/声明中出现，Z30 **待实测**。
4. **遥控拍摄/实时取景建议只做 PoC 目标，不当 v1 前提。** 官方 SnapBridge 对 Z30 明确支持「遥控拍摄（静态/视频）」；官方 NX Tether（USB）也明确把 Z30 列入支持实时取景的机型；**但第三方通过 PTP/IP 的 `0x9201/0x9202/0x9203` 在 Z30 上尚未见公开验证**。〔A/B/C 混合，见 §5.3〕
5. **最大风险不是「能不能连」，而是：协议无公开文档且随固件变化、法律/许可灰区、手机后台与「无外网相机热点」的系统限制、以及 2.4 GHz 低功率 Wi-Fi 的速度上限。** Z30 官方 `C 1.20` 固件（2025-07-05）的更新项里就包含修复配对/Wi-Fi 连接相关的卡死问题；1.11 改过无线连接默认加密密钥与密码——**说明固件更新会动连接行为**。〔A〕
6. **明确的冲突/纠偏**（与任务提示的假设相比）：
   - 「Wi-Fi Direct」：尼康官方 Z30 规格与手册**没有** Wi-Fi Direct 认证/描述；实际是**相机自建 AP（softAP）**、手机作为 STA 加入。不要依赖 Android Wi-Fi P2P API。〔A/D〕
   - 「MAID 协议」：MAID 是**桌面 SDK 的本地 API（命令规范，MAID 3.0）**，不是无线协议，也不提供手机运行时。〔B/C〕
   - **Z30 在亚洲/中国区大概率只有 2.4 GHz 802.11b/g/n**（官方参考指南按地区列明），但尼康中国产品页却写 `b/g/n/a/ac` + 5 GHz，**官方两份资料自相矛盾**，必须真机实测。〔A，冲突〕
   - 提示里的「BLE 配网 / 读取 Wi-Fi 凭据」在 Z30 上**不是既有事实**：官方流程是相机屏幕显示 SSID/密码、用户手动输入；开放实现能自动读凭据的证据只出现在较新机型。
7. **建议路线**：**Android 先行**；v1 = Wi-Fi AP + PTP/IP 的「浏览 / 原图下载 / 简单删除」+ 30 s 心跳/重连/续传；实时取景与遥控作为第二阶段 PoC 决定是否进 v1；BLE 配对、GPS 注入、BLE 凭据下发后置且**不阻塞 v1**；iOS 以 Wi-Fi AP + 手动加入（或 `NEHotspotConfiguration` 需 entitlement）验证；**不做** DeviceID 复用、绕过配对/主机注册、改固件等规避性动作。
8. **Go/No-Go**：先完成 **G0（PTP/IP 会话 + 列目录，1 周内）** 和 **G1（连续下载门槛，第 2 周）**。G1 不过则不要立项做产品；G2（实时取景/遥控）不过则**砍功能而非砍项目**；G3（BLE）不过则退化为「手动 Wi-Fi 模式」。具体数值门槛见 §7。

---

## 1. 证据分级与调研方法

| 级别 | 含义 | 本报告中的例子 |
|---|---|---|
| **A — 官方一手** | 尼康官方手册/产品页/固件说明/SDK 网站及许可文本；Apple 官方文档与审核指南；CIPA/ISO 标准原文；法条原文 | Z30 参考指南、SnapBridge 在线帮助、sdk.nikonimaging.com、NX Tether 帮助、Apple 审核指南 |
| **B — 第三方可复核实测/源码** | 公开仓库、代码、可复核的实机日志/测试记录；可复现的说法 | z-sync 的 Z30 实测、libgphoto2 的 Z30 支持记录、NSG 的 BLE 实测文档 |
| **C — 可信二手 / 未充分验证的第三方声明** | 有来源但未经独立复核、或只声称未给日志、或机型不匹配 | ZENCHE 的 Wi-Fi PTP/IP（作者注明仍待真机验证）、N-Link 的 BLE 凭据声明、媒体文章、价格站参数 |
| **D — 推断 / 待实测** | 由证据推出、未经 Z30 确认，是 PoC 要回答的问题 | SnapBridge 内部走 PTP/IP；Z30 的 5 GHz 开关；Z30 的 BLE 配对流程 |

**方法**：优先取官方原始页面并记录变更日期（SDK 信息页 2026-12-15；SnapBridge 在线帮助页标注版本 2.14.0 / 2026-10-01 发布；Z30 参考指南含 C 1.20 固件说明）。第三方仓库以 **默认分支 README、docs/、关键源码** 为准，并区分「作者实测」「作者声称」「仅实现」「仅他人引用」。
**局限**：① 无真机；② 没有 SDK 文档（未接受许可，只读了申请流程中展示的许可文本）；③ 尼康中国产品页/美国产品页对当前 IP 返回 404/403，只能引用官方手册与搜索索引摘要；④ 第三方实测以 Android 为主，iOS 公开实测最少；⑤ 法律部分不是法律意见。

---

## 2. Z30 官方无线能力（规格事实）

### 2.1 官方技术规格

来源：Z30 参考指南（简体中文）「技术规格」<https://onlinemanual.nikonimglib.com/z30/zh-cn/15-08.html>〔A〕。

| 项目 | 官方值（按地区） |
|---|---|
| Wi-Fi 标准 | **亚洲（含中国）、非洲、欧洲、玻利维亚、大洋洲：IEEE 802.11b/g/n**；美国/加拿大/墨西哥：802.11b/g/n/a/ac；美洲其他国家：802.11b/g/n/a |
| Wi-Fi 频段 | 亚洲等：2412–2462 MHz（**信道 11，2.4 GHz**）；美/加/墨：2412–2462 + 5180–5825 MHz；美洲其他：2412–2462 + 5180–5805 MHz |
| Wi-Fi 最大 EIRP | 2.4 GHz：4.5 dBm；5 GHz：6.8 dBm（美洲国家） |
| Wi-Fi 验证/加密 | 开放、WPA2-PSK；密码/SSID/信道可在相机菜单查看/设置（`Wi-Fi连接设定`） |
| 蓝牙 | Bluetooth 技术规格 **4.2 版**；2402–2480 MHz；蓝牙 EIRP −1.0 dBm，BLE EIRP −2.5 dBm（同时列出 Bluetooth 与 Bluetooth Low Energy 频段） |
| USB | Type-C USB 接口（SuperSpeed USB）；建议连接内置 USB 端口 |
| 内置 GPS | **规格表没有内置 GPS/卫星定位项**；位置数据来自手机（见 §3.5） |
| Wi-Fi Direct | **官方规格与手册未见 Wi-Fi Direct 字样**；实际为相机作为 AP 的「直接无线连接（访问点模式）」 |
| ML-L7 无线遥控 | 支持（蓝牙连接另购 ML-L7；与智能手机/计算机连接会互斥断开，见手册 09-06-14） |

**地区矛盾（重要）**：尼康中国 Z30 产品页（<https://www.nikon.com.cn/sc_CN/product/mirrorless/z-30>）的搜索索引摘要写「标准：IEEE 802.11b/g/n/a/ac；操作频率 2412–2472 MHz（13 个频道）和 5150–5850 MHz；5 GHz 频段 6.8 dBm」，与上面的参考指南（亚洲仅 b/g/n、2412–2462 MHz）**不一致**。尼康美国产品页也写明按地区不同（亚洲 b/g/n）。结论：**不能假定国行 Z30 有 5 GHz**；这是 PoC 首日必须用手机 Wi-Fi 扫描/相机菜单实测的项目（见 §8-01）。〔A，冲突；D〕

> 另：日本规格页写 a/ac（<https://nij.nikon.com/products/lineup/mirrorless/z30/spec.html>，搜索摘要）；各地 SKU 可能按法规启用频段。请不要用「Z30 有 5 GHz」做容量/延迟承诺。

### 2.2 Z30 的无线菜单与官方使用路径

来源：Z30 参考指南「连接至智能设备」<https://onlinemanual.nikonimglib.com/z30/zh-cn/10-03.html>、「连接至智能设备」菜单 <https://onlinemanual.nikonimglib.com/z30/zh-cn/09-06-26.html>、「通过 Wi‑Fi 连接至计算机」<https://onlinemanual.nikonimglib.com/z30/zh-cn/10-02.html>〔A〕。

- **SnapBridge 路径**：设置菜单 → `连接至智能设备` → `配对(Bluetooth)` → `开始配对`（首次配对）；或 `Wi-Fi连接` → `建立Wi-Fi连接`（Wi-Fi 模式，无需蓝牙）。相机屏幕显示 SSID 与密码。
- **Wi-Fi 连接的相关菜单**：`Wi-Fi连接`（建立/关闭）、`Wi-Fi连接设定`（SSID、验证/加密：开放或 WPA2-PSK-AES、密码、通道 自动/手动、当前设定、重设）、`选择以上传（Bluetooth）`、`照相机关闭时上传`、`位置数据（智能设备）`。
- **Wi-Fi 连接至计算机**：Z30 支持两种模式——**访问点模式**（相机作 AP，电脑连相机）与**基础结构模式**（相机加入现有 Wi-Fi 路由器，在同一局域网内）。两者都需 `Wireless Transmitter Utility` 配对与验证码。**这与 SnapBridge 的 Wi-Fi STA 是两回事**（SnapBridge 表里 Z30 的 STA 为「不支持」，见 §3.2）。
- **USB-C**：官方说明用附送 USB 线连接计算机，以 `尼康工坊`/Nikon Transfer 2 导图；也支持 Webcam Utility（UVC）。〔A〕

---

## 3. SnapBridge 与 Z30：实际连接/传输机制与官方功能

### 3.1 SnapBridge 的总体机制（官方帮助 + 第三方交叉）

SnapBridge 是**双通道体系**：**蓝牙（BLE 智能设备模式）负责配对、低功耗控制、时钟、位置、部分自动传输；Wi-Fi（相机 AP 或 STA）负责大文件与需要 Wi-Fi 的功能。**〔A 官方功能说明 + B 第三方协议证据；具体内部实现属于 D（推断）〕

- 官方帮助把连接方式分为：`蓝牙配对`、`直接 Wi-Fi 连接（Wi-Fi AP 模式）`、`通过现有网络连接（Wi-Fi STA 模式）`。Z30 **只支持前两者**（STA 不支持）。
- 第三方在 Z30 的 `连接至智能设备 → Wi-Fi连接 → 建立Wi-Fi连接` 页面建立相机热点后，用 **PTP/IP（TCP 15740）** 成功完成会话、列目录、下载与删除（z-sync，见 §5）。z-sync 的步骤要求停在相机 Wi-Fi 显示 SSID/密码的页面。
- **合理推断〔D〕**：SnapBridge 的 Wi-Fi 传输也使用与 PTP/IP 兼容的通道（否则无法解释第三方对同一相机热点端口的会话成功）。**官方从未公开说明 SnapBridge 的协议栈细节**，不要把「SnapBridge 就是标准 PTP/IP」写成官方事实。相机暴露 15740 端口这一点已被第三方独立实现（z-sync、AeroShutter、ZENCHE、N-Link、libgphoto2 生态）证实。

### 3.2 Z30 的 SnapBridge 功能矩阵（官方帮助）

来源：SnapBridge 在线帮助「兼容的照相机」<https://nikonimglib.com/snbr/onlinehelp/cn/compatible_cameras_44.html>（页面标注帮助版本 v2.14.0，2026-10-01 delivery）〔A〕。

| 功能 | Z30 |
|---|---|
| 蓝牙（配对） | ✅ |
| Wi-Fi：从蓝牙（配对）切换至 Wi-Fi | ✅ |
| Wi-Fi AP 模式（相机热点，不用蓝牙配对） | ✅ |
| Wi-Fi STA 模式（现有网络接入点） | ❌ |
| 自动下载（拍摄时上传）：JPEG | ✅ |
| 自动下载：HEIF | ❌ |
| 遥控拍摄：静态 | ✅ |
| 遥控拍摄：视频录制 | ✅ |
| NEF/NRW（RAW）上传 | ✅ |
| 800 万像素照片上传 | ❌ |
| 蓝牙遥控 | ✅ |
| 时钟同步 | ✅ |
| 位置数据（手机 → 相机） | ✅ |
| 固件下载及传输 | ✅ |
| 简易拍摄设定功能 | ✅ |

**Wi-Fi AP 模式下不可用的功能**（官方帮助「直接 Wi-Fi 连接（Wi-Fi AP 模式）」<https://nikonimglib.com/snbr/onlinehelp/cn/direct_wifi_connection_5.html>）〔A〕：**自动下载所拍照片、时钟同步、位置数据嵌入/手动下载、昵称、蓝牙遥控、相机固件下载及传输**。Wi-Fi AP 模式仍可**手动下载所选照片、遥控拍摄**等；需要上述功能时要先退出 AP 模式、用蓝牙配对并连接。→ 这决定了「哪些功能必须做 BLE、哪些可以纯 Wi-Fi 做」的官方边界。

### 3.3 配对与连接流程（官方步骤要点）

来源：Z30 手册 10-03；SnapBridge 帮助「蓝牙配对」<https://nikonimglib.com/snbr/onlinehelp/cn/bluetooth_pairing_4.html>；「直接 Wi-Fi 连接」页〔A〕。

- **蓝牙配对**：相机 `连接至智能设备 > 配对(Bluetooth) > 开始配对`；SnapBridge 选 `连接至照相机` → 选型号 → 选相机名 → **相机/手机显示同一验证码**，手机点 `配对`、相机按 `J`；确认后配对完成。官方提示：按钮间隔太久会失败；iOS 失败要退出 SnapBridge 并在系统设置「忽略」相机后重来。
- **Wi-Fi 模式（AP）**：SnapBridge 中选 `Wi-Fi AP 模式连接` → 相机 `Wi-Fi连接 > 建立Wi-Fi连接` 显示 SSID/密码 → 手机在系统 Wi‑Fi 设置选相机 SSID 输密码 → 回 SnapBridge 等连接成功；之后相机显示「连接已完成」。iOS 会跳转系统设置，Android 由应用引导。
- **Wi-Fi STA**：Z30 不支持，可忽略。
- 官方并未公开「SnapBridge 自动从 BLE 获取 Wi-Fi 凭据」的细节；官方教程写的是**用户读取相机屏幕上的 SSID/密码并输入**。

### 3.4 自动传输、遥控与位置（官方行为细节）

- **自动下载只适用于 JPEG/HEIF**；RAW/TIFF 不自动下载。若图像品质为 RAW+JPEG 则只下载 JPEG 副本。视频不自动下载。8MP 只适用于支持机型（Z30 不支持，故 Z30 的「选择下载尺寸」为 2MP 或原始尺寸）。〔A〕来源：SnapBridge 帮助「使用即时取景进行遥控拍摄」<https://nikonimglib.com/snbr/onlinehelp/cn/remote_photography_with_live_view_17.html>、`remote_video_recording_with_live_view_19.html`、`auto_download_49.html`。
- **遥控拍摄**：「使用即时取景进行遥控拍摄」称通过 **Wi‑Fi 连接**遥控；Z30 支持静态与视频；遥控菜单可改 P/A/S/M、快门/光圈/ISO/曝光补偿/WB、点按对焦、电动变焦、自拍、即时取景开关；可把拍摄瞬间的缩略图/照片下载到手机；下载尺寸可选 2MP/8MP/原始。Wi‑Fi 连接时部分功能不可用（自动下载、时钟、位置、蓝牙遥控、固件等）。〔A〕
- **位置数据**：Z30 无内置 GPS；SnapBridge `自动链接 > 位置数据` 用手机定位。`链接模式` 选「前台」= 手机保存位置日志，下载后把位置写进照片；选「后台」= 手机位置上传到相机，相机拍摄时嵌入。**位置日志只存最近 7 天**；位置数据不写入视频；可「手动下载位置数据」。**AP 模式下不可用**。〔A〕来源：<https://nikonimglib.com/snbr/onlinehelp/cn/embedding_location_data_in_pictures_27.html>
- **固件更新**：手机联网下载固件 → 提示切 Wi‑Fi 传给相机 → 相机确认安装；需蓝牙配对连接、电池 ≥80%、插卡。〔A〕来源：<https://nikonimglib.com/snbr/onlinehelp/cn/downloading_new_firmware_to_the_camera_33.html>
- **自动下载的稳定性条件**：前台链接模式、相机电量 >20%、待机定时器不要太短、避免相机回放/润饰；手机省电会中断。〔A〕`auto_download_49.html`
- **蓝牙自动上传的默认尺寸**：相机 `选择以上传（Bluetooth）→ 自动选择以上传` 即使选过其他尺寸/格式，也以 **200 万像素 JPEG** 上传；视频模式拍的照片不自动上传（Z30 手册 09-06-26）。〔A〕

### 3.5 SnapBridge 机制中「合理推断 vs 官方事实」的边界

| 说法 | 判断 | 依据 |
|---|---|---|
| 蓝牙配对后可用全部 SnapBridge 功能（除机型不支持项） | 官方事实 | 官方帮助「无线连接至照相机」 |
| Wi-Fi AP 模式下自动下载/位置/固件/蓝牙遥控不可用 | 官方事实 | 官方帮助「直接 Wi-Fi 连接」 |
| 自动下载只给 JPEG/HEIF（Z30 约 2MP 自动上传） | 官方事实 | 官方帮助 + Z30 手册 |
| SnapBridge 的 Wi-Fi 数据通道是 PTP/IP 15740 | **合理推断**（非官方确认） | z-sync 在同一相机菜单入口用 PTP/IP 成功；AeroShutter/ZENCHE/N-Link 亦按 PTP/IP 实现 |
| SnapBridge 通过 BLE 特征 `0x2004` 读 SSID/密码并自动入网 | **未证实**（仅较新机型第三方代码/声明） | N-Link BleManager；NSG 文档未覆盖；Z30 无证据 |
| SnapBridge 同时只允许 1 台手机/1 个数据客户端连相机 | 第三方说法〔C〕，合理 | AeroShutter README「Only one client can talk to the camera at a time」；Z30 手册 ML-L7 与手机互斥；待测 |
| SnapBridge 依赖「蓝牙 + Wi-Fi 同时」才能拍照时自动传原图 | 官方事实（自动下载需蓝牙配对；AP 模式不支持自动下载） | §3.2 |

---

## 4. Nikon 官方 SDK：版本、支持平台、许可

来源：Nikon Imaging SDK 信息/FAQ 页 <https://sdk.nikonimaging.com/information/en/>（页面更新时间 2026-12-15）；SDK 下载申请页 <https://sdk.nikonimaging.com/apply/index>（POST 后的选择页/许可页，见下）〔A〕。

### 4.1 产品线与当前版本

| SDK | 当前版本 / 更新 | 用途 | Z30 支持 |
|---|---|---|---|
| **Remote Module SDK**（Z-series，统一版） | **v2.2.0，2026-12-15**（新增 Z70）；v2.1.0 加 Z5IIC；v2.0.0 起统一 Z 系列 | 相机远程控制库（Library Programs）+ 命令 API 规范；改快门/光圈/ISO、释放快门等 | **支持**（2.0.0 起列表含 Z30） |
| 旧「Camera remote control Module SDK」（按机型，D 系列等） | 2024-05-15 等 | 同上，旧世代 | Z30 不在旧列表（新统一版才包含全部 Z） |
| **NEF/NRW Image SDK** | **2026-12-10**（新增 Z70） | 打开 NEF/NRW RAW 图像（Library + 文件格式信息）；不负责连接相机 | 支持（2022-07-13 加 Z30） |

- 统一 Remote Module SDK 的 **Z30 支持来自 2026-03-31 的 2.0.0 说明**：「The Remote Module SDK Ver. 2.0.0 supports the Z9, Z8, Z6III, Z7II, Z6II, Z7, Z6, Z5II, Z5, Zf, Z50II, Z50, **Z30**, Zfc, and ZR.」〔A〕
- 2026-03-31 起：支持 macOS Sequoia 15、结束 macOS Monterey 12 与 Windows 10 支持。2026-10-13：加 macOS Tahoe 26、结束 macOS Ventura 13。〔A〕
- 更新节奏约每季度/新机发布后；无通知服务（FAQ Q7），可能停止分发停售硬件 SDK（Q10）。

### 4.2 平台与运行时（是否可用于 iOS/Android）

**SDK 申请页中 Z-series v2.2.0 的列表写明**〔A〕：

- 运行环境：**Windows 和 Mac 均为 64-bit OS 才可运行（32-bit 非支持）**；「対象 OS：**Windows 11、macOS 26、macOS 15、macOS 14**」；更新日 2026-12-15。
- **没有 iOS、iPadOS、Android、HarmonyOS 运行时**。SDK 是桌面原生库（Windows DLL / macOS framework 等，具体文件组成见 SDK 文档）。
- 第三方交叉印证〔B〕：ZENCHE README 写明「尼康未在本次 SDK 中提供 iOS/iPadOS、Android 或 HarmonyOS 运行库，因此移动端继续使用各平台原生后端」；其 macOS/Windows 包才接 Remote SDK/Image SDK。
- **结论：用官方 SDK 做「手机 App」不可行。** 只有「桌面伴侣程序（macOS/Windows）或 macOS 桥接」场景才可能用官方 SDK。若做 iOS/Android 直连，只能走公开标准/第三方协议路线。

### 4.3 能力与定位（官方页面原文可确认的部分）

- 官方描述：「用于将连接至**计算机**的尼康数码单反/微单相机的远程控制功能集成到应用软件中的库程序与命令 API 规范」；可修改快门速度、光圈、ISO，控制快门释放等。〔A〕
- FAQ（<https://sdk.nikonimaging.com/information/en/>）〔A〕：
  - 提供 2 种 SDK：Camera Remote SDK（远程控制）与 Image SDK（打开 RAW）。
  - **免费**（在许可协议范围内）；**不提供技术支持、无技术支持联系方式**。
  - 「SDK 支持所有可通过 **NX Tether 或 Camera Control Pro 2** 远程控制的相机」。
  - **不支持同时控制多台相机**；不支持第三方镜头/配件；**可以边录视频边控制**（旧机型可能不支持，见 SDK 内文档）。
  - 更新/缺陷修复无明确计划；可能停发。
- **是否支持 Wi‑Fi 网络连接**：公开页面只写「连接至计算机」，没有承诺 Wi‑Fi 或手机连接；第三方 ZENCHE 的 bridge 代码注释显示其 macOS 端 Remote SDK 通过 **USB 异步发现相机**（`EnumDevices`/回调），且其连接管理在 SDK 枚举后把会话交给自己的 USB/PTP 后端。**把「Remote SDK 只适合 USB 桌面联机」当作工作假设〔D〕；SDK 文档内是否写明 Wi‑Fi 能力需拿到文档确认（本次未下载 SDK）。**
- 第三方观察〔C〕：ZENCHE 的 `NikonSDKBridge.cpp` 使用 `InitializeSDK`、`EnumDevices` 等 C 回调接口与 `Nkfl_Entry`（Image SDK）；与旧 MAID 风格不同，说明 2.x 是一套新 API。这不构成官方文档证据。

### 4.4 MAID 是什么、能不能当接入方式

- **MAID = Modular Acquisition Interface Definition**（尼康相机控制的本地 API/命令规范）。见 `nikon-sdk-binding` npm 包内 `Maid3.h` 头注释：「MODULAR ACQUISITION INTERFACE DEFINITION (MAID) … definitions and typedefs for the Nikon MAID 3.0 interface standard software API」<https://cdn.jsdelivr.net/npm/nikon-sdk-binding@1.4.5/lib/Maid3.h>〔B〕。
- 官方 SDK 更新记录里明确提到过「**The MAID specification document** has updated because of the changing the DateSet of LiveViewObject…」（2020-09-29，Z 50 remote SDK 说明）<https://sdk.nikonimaging.com/information/en/>〔A〕。→ MAID 是该代 SDK 随附的**命令 API 规范文档**。
- **它不是无线协议，也不是手机 SDK**：MAID 运行在 Windows/macOS 的桌面库中，经 USB/PTP 控制相机。**不要把它当成 Z30 的 Wi‑Fi/BLE 接入路径。**〔A/B〕
- 参考：老版 Nikon SDK（MAID 3）的 .NET 包装 `NikonCSWrapper` 可看出 API 形态（`kNkMAIDCapability_*`、`GetLiveViewImage`）<https://github.com/1TTT9/NikonCSWrapper>〔C〕。

### 4.5 许可要点（申请流程中展示的日文许可；务必让法务读原文）

来源：`https://sdk.nikonimaging.com/apply/index` → 选择 Remote control / Z-series v2.2.0 → 许可页（本次**只读到文本，没有勾选同意，也没有下载 SDK**）。页面标注：**Revision date: 2025-05-15；Remote-SDK-JP-Web-01**。以下为要点翻译/摘录，非法律意见：

- **第 2 条（许可）**：授予不可转让、免费、非独占的使用权——为开发「開発ソフトウェア（开发软件）」而使用/复制 SDK；把 SDK 编入开发软件；**在 SDK 被嵌入开发软件的条件下**，复制/使用 SDK 并让第三方使用开发软件。→ 以「嵌入自家应用」的方式分发是许可框架内的，**不是**允许单独再分发 SDK。
- **第 2.3 条**：**未经 Nikon 事先书面同意，不得修改 SDK**。
- **第 2.4 条**：**未经 Nikon 事先书面同意，不得对 SDK 进行逆向工程、解密、反编译、反汇编、生成二次著作物**，也不得让第三方做。→ 接受 SDK 许可后，协议层面明确禁止 RE（这与「不使用 SDK、走公开协议」是两条不同风险线）。
- **第 4 条**：SDK 的一切知识产权归 Nikon；未明示许可的权利保留。
- **第 5 条**：按现状提供、不保证不侵权、不承担损害、不提供技术支持。
- **第 7 条（保密）**：SDK 及相关数据、技术信息、资料、商业秘密、know-how 等均为「秘密信息」，须保密、不得向第三方披露（法定义务等例外）。→ **SDK 内的命令文档/协议细节不得公开贴出**；本报告未引用 SDK 文档。
- **第 10 条**：未经书面同意不得转让权利义务/地位。
- **第 12–13 条**：日本法为准据法；东京地裁专属第一审管辖。
- **NEF/NRW Image SDK 许可**另有条款：其第 2.5 条还限制「使用 NEF 处理技术制造/销售软件开发软件以外的软件」等。它与连接无关，但说明 NEF 解码同样受独立许可约束。`https://sdk.nikonimaging.com/apply/` 流程〔A〕
- 官方 FAQ：「使用 SDK 免费（在许可协议范围内）」；「所有限制在下载前展示的许可协议中」；「不提供技术支持」〔A〕。

### 4.6 对项目的直接含义

1. **手机上不用考虑官方 SDK**：无运行时；Desktop-only 的 OS 列表与第三方交叉印证。
2. **如果要做 macOS/Windows 桌面伴侣/导出 NEF 后处理**：可用官方 SDK，但接受上述许可（禁 RE、保密、不得修改）；且不能把其文档内容公开。
3. **手机上做直连 → 只能走 PTP/IP（或 BLE）第三路线**，与 SDK 许可无关但受其他法律/合同风险约束（§6）。
4. **不要做「反编译 SnapBridge/固件」**：SnapBridge 固件/Nikon 固件许可与 SDK 许可都含禁止逆向条款；公开社区的逆向结果（如 NSG、furble）可作为「风险信息」，但把其代码/文档直接搬进产品前需评估许可与法律风险。

---

## 5. 第三方接入路径与公开实现

### 5.1 路径总览（按优先级/风险）

| # | 路径 | 已验证到哪一步 | 平台 | 证据等级 | 主要前提/限制 | 风险 |
|---|---|---|---|---|---|---|
| P1 | **相机 Wi-Fi AP + PTP/IP（TCP 15740）** | **Z30 上列目录/缩略图/原图下载/删除/断点续传**（z-sync，小米/一加实机）；AeroShutter/ZENCHE/N-Link/libgphoto2 交叉 | Android 已实测；iOS 有实现但无 Z30 公开实测 | **B** | 用户先在 Z30 菜单建立 Wi-Fi；手机加入相机热点（WPA2-PSK）；相机无外网；相机待机 30 s 可能关热点；一台数据客户端 | 低-中：公开标准 + 逆向；固件变动；法律灰区 |
| P2 | **BLE 智能设备配对 + 时钟/位置注入（GEO/TIME）** | Z50II、Z8、Z7II 等已跑通（NSG/furble 逆向）；Z30 未验证 | Android（完整）、iOS（源码可编译，作者自签） | **B（非 Z30）** | 需 **BLE + 传统蓝牙 BR/EDR bonding**；相机菜单进入配对模式；手机须支持双模；Z30 支持 BLE 但经典蓝牙能力未证实 | 中：经典蓝牙/系统配对、Android 扫描与后台、Z30 未知 |
| P3 | **BLE 下发 Wi-Fi 凭据（0x2004）/BLE 唤醒 Wi-Fi** | 较新 Z 机型有 N-Link 代码与声明；有设备需 BLE GATT 激活才开 15740 | Android | **C** | 读 `0x2004` 配置特征（101 字节：flags + SSID 32 + 密码 64 + security + IP）；有的机型为 LsSec 加密；Z30 未知 | 中：未证实、可能加密、或需要写 `0x2005` 完成建立 |
| P4 | **Wi-Fi Direct / P2P（Android Wi-Fi P2P API）** | **无官方依据**；Z30 实际是相机 AP；第三方也无 P2P 用法 | — | **D** | 不应依赖 | — |
| P5 | **USB-C PTP（Android USB Host）** | Z30 在 libgphoto2（USB）可 capture-and-download；NX Tether 官方支持 Z30 live view；N-Link 的 USB 通道；ZENCHE 的 Z30 USB 档案（未逐项实机验证） | Android 可用；**iOS 无通用厂商 PTP 控制 API**（ZENCHE 结论；Apple ImageCapture 仅文件导入类能力） | **B/A** | 需数据线、OTG；手机须支持 USB Host；相机 USB 模式（PTP/MTP）；与 Wi-Fi 互斥须确认 | 低：标准 PTP；iOS 不可用；线材/供电 |
| P6 | **Wi-Fi STA（SnapBridge 的现有网络模式）** | 官方表：Z30 **不支持** SnapBridge STA；但 Z30 的「连接到计算机」基础结构模式是官方功能，且 N-Link 源码注释有 Z30 STA 真机调试记录（2026-10-18） | — | **A（官方不支持 SnapBridge STA）/ C（第三方疑似可用）** | 需相机加入同一 LAN；可能需「主机注册」（`0x952B/0x935A`）；需路由器/手机热点；AP 隔离关闭 | 中：复杂、非主流路径、未经 Z30 公开验证 |
| P7 | **固件更新 / 写 NFC / 修改相机** | 无公开第三方安全路径 | — | — | **不建议** | 高（变砖、许可、封堵） |

### 5.2 开源项目逐个看（实现、依赖、平台、证据、许可）

> 星标/时间为 2026-12-21 GitHub API 的元数据（部分为网页结果）。星标只表示关注度，不表示质量或 Z30 验证。

#### 5.2.1 `tejasChg/z-sync` — **Z30 专属、最强 Z30 实测证据**〔B〕

- 仓库：<https://github.com/tejasChg/z-sync>；仓库元数据：MIT、Kotlin、0 stars、2026-10-25 创建/推送（早期项目）；README 称 v0.1.40 为首个正式版。
- **定位**：Android 12+，只做「把 Z30 的照片/视频原样传进手机相册」——不遥控、不调参。README 明确「适用机型：尼康 Z30；其它尼康 Wi-Fi 机型理论上一样，未验证」。
- **实测机器**：小米 15（HyperOS / Android 16）完整可用；一加 9RT（ColorOS / Android 14）只能前台用（后台被系统冻结并销毁 socket）。作者试过改「无限制/允许完全后台行为」无效。ColorOS 的问题有日志分析（`docs/solution/coloros-background-drop.md`）。
- **连接机制**：`WifiNetworkSpecifier` 申请加入相机热点（无外网；系统会要求用户确认一次），网络仅绑定给应用（默认路由仍可走蜂窝）；然后到 `192.168.1.1:15740` 建**两条 TCP**（command + event）。主机取 DHCP 网关，回退 192.168.1.1；连接超时 5 s；command 读超时 30 s；event 不设读超时（否则事件读线程会在会话 30 s 后死掉）。命令通道一次一个事务，`TCP_NODELAY`。来源：`docs/architecture/architecture.md`、README。
- **用到的 PTP 操作**：`OpenSession(0x1002)`、`GetStorageIDs(0x1004)`、`GetObjectHandles(0x1007)`（递归文件夹）、`GetObjectInfo(0x1008)`、`GetThumb(0x100A)`、`GetPartialObject(0x101B)`（1 MiB 分块、可续传）、`DeleteObject(0x100B)`、`GetDeviceInfo(0x1001)` 作 30 s 心跳。`GetObjectHandle` 前需 `GetStorageIDs`。来源：README + `shared/src/main/kotlin/app/zsync/ptp/PtpCatalog.kt` 等。
- **吞吐实测**：README「一张 30 MB 的 RAW 大概二三十秒」→ 约 **1.0–1.5 MB/s**。
- **可靠性经验**：① 相机热点「没有保持常开」选项；自定义设定 c3 待机定时器默认约 30 s，屏幕关闭后热点会断（`docs/backlog/task-tracker.md`、`docs/bugs/bugs.md`）；② 30 s 心跳 `GET_DEVICE_INFO`；③ PTP 失败先在同一个 `Network` 上重试/重建会话（1/2/4 s 退避），**不能**把 PTP 错误直接当 Wi-Fi 掉线去释放网络租约；④ 只有 Android `onLost` 才重新获取网络；⑤ `GetPartialObject` 小块落临时文件，安全偏移续传，完整后写 MediaStore；⑥ 删除集合在空闲心跳时 flush（避免频繁触发相机回放页）。来源：`docs/architecture/connection-reliability.md`、`docs/solution/Nikon Z30 Keep-Alive.md`。
- **已知限制**：ColorOS 后台无解；相机热点关了要手动重开；RAW 只解 NEF 内嵌 JPEG 预览（不真正解 RAW）；一次读整个目录在几千张时首次慢（0.1.18 日志：942 个句柄读文件信息耗时约 41 s → 后续可能已优化，见 bug 记录）；只有暗色 UI。README。
- **许可**：MIT（仓库 API `license: MIT`）。可参考算法，但注意其代码与文档是他人著作权，需保留声明；直接复用需评估。
- **证据强度**：**B+**（Z30 真机、作者公开日志/缺陷记录、可复现命令；非同行评审）。

#### 5.2.2 `subhashraveendran/aero-shutter` — PTP/IP 的 Go 实现 + Capacitor 移动端〔B/C〕

- 仓库：<https://github.com/subhashraveendran/aero-shutter>；MIT；7 stars；Go TUI + Capacitor（React/TS）的 iOS/Android companion；v? 2026-07 创建/push 2026-07-24。
- **实现**：纯 Go PTP/IP；标准 InitCommand/InitEvent 双连接；事务 `GetDeviceInfo/GetStorageIDs/GetObjectHandles/GetObjectInfo/GetThumb/GetPartialObject` + Nikon 厂商操作（大缩略图 `0x90C4`、传输队列）；4 MiB 分块；`TCP_NODELAY`；`ObjectAdded` 事件驱动导入；读取相机「Send to smart device」队列；设备发现用 DHCP 网关 + `192.168.1.1` + 子网扫描。
- **相机 profile**：`internal/camera/profile.go` 只内置 D5300/D5500/D5600/D7100/D7200/D500/D750/D850/**Z50/Z6/Z7**；**没有 Z30 profile**，Z30 走 `GenericProfile`（`SupportsPartialObject=false`，可能退化为非续传下载）。README 的「Z-series」不是 Z30 实测证明。
- **移动端**：iOS/Android companion 有原生 TCP + Wi-Fi 绑定插件；但 README/仓库没有 Z30 或 iOS 真机测试记录。其「**announces the same fixed initiator GUID and friendly-name that Nikon's own app uses**」是作者声明，**未独立验证，且可能触及伪装/身份问题**——不要照搬。
- **许可**：MIT。
- **证据强度**：B（代码可查、D5300 等机型验证），对 Z30 只有 C。

#### 5.2.3 `Tauber01/ZENCHE`（前身/内部名 `NikonLink`）— 规模最大、功能最全的参考实现〔B/C〕

- 仓库：<https://github.com/Tauber01/ZENCHE>；**MIT**；152 stars；主语言 Swift；v1.5.15（2026-08-22 push）；原生 macOS/Windows/Android/HarmonyOS/iOS。
- **与 Z30 相关**：README「Nikon EXPEED 6」列表含 **Z30**，USB Product ID `0x0452`（Nikon VID `0x04b0`）；`docs/PTPIP_PROTOCOL.md` 给出 PTP/IP 包结构、握手、事务相位、Nikon 厂商 opcode（LiveView 0x9201/0x9202/0x9203，录像 0x920a/0x920b）、参数属性码（ISO 0x500f，光圈 0x5007，快门 0x500d 等）——**这些是作者的实现/文档，不是官方规范**。
- **平台边界**：iOS/iPadOS「公开 API 不向普通应用开放 Nikon 厂商 USB/PTP 控制，因此不能通过 iPhone 或 iPad 调 Nikon 机身参数或下载 USB 原片」；iOS 走 Wi-Fi PTP/IP（及 FTP/HTTP/WebDAV 收件箱）。Android/HarmonyOS/macOS/Windows 有 USB 实现（部分「待扩大真机验收」）。
- **官方 SDK 的使用方式**：macOS/Windows 安装包构建时接入 **Nikon Remote SDK 2.0.0 + Nikon Image SDK 1.46.0**；Remote SDK 枚举后释放会话，交给自有 USB/PTP 后端；Image SDK 仅用于 NEF/NRW 处理环境。移动端没有官方运行库。→ 与其用 SDK 连接，不如说这是「桌面端合规使用 SDK + 自研 PTP 后端」的混合案例。
- **关键限制**：v1.5.15 release 的「仍需真机验证」明确列出「**真实 Nikon、Sony、Canon 相机的连接、Probe、快门、实时取景、参数、机内存储和大文件传输；伪相机与静态契约不能替代厂商固件行为**」；`PTPIP_PROTOCOL.md` 也写「Nikon/Sony/Canon 的跨端互操作仍统一标记 `TBC-awaiting-hardware`」。**所以 ZENCHE 的 Wi-Fi 路径对 Z30 只能算实现级证据，不是 Z30 实测。**
- **对设计的参考价值最高**：PTP/IP 状态机、双通道、会话代际、Wi-Fi 精确路由/绑定、心跳与退避、断点续传、写时复制等都有详细文档；其失败模式清单可直接变成验收用例。**引用其文档时标注为第三方实现文档。**
- **证据强度**：B（大规模工程 + 测试）但 Z30 Wi-Fi **C**；USB Z30 档案来自配置列表（未必逐项实机）。

#### 5.2.4 `Wan-1230/N-link` — 三通道（BLE + Wi-Fi + USB）Android 实现，含 Z30 代码注释〔B/C〕

- 仓库：<https://github.com/Wan-1230/N-link>；**MIT**；v3.5.0；Android 10+（Kotlin）。README 目标机型写 Z50II/Z6III/Z8/Z9/Zf 等（EXPEED 7），**没有把 Z30 列在主支持列表**。
- **与 Z30 相关**：源码注释多处写明「2026-10-18 Z30 真机日志」「Z30 实测」（`StaDirectRead.kt`、`TransferManager.kt`、`StaDirectAlbum.kt`）；`BleManager.kt` 含 Z30 型号识别。→ 作者确实在 Z30 上调试过，至少包括 STA 直读/内嵌 JPEG 缩略图/句柄行为，但**没有对外发布 Z30 支持声明或验收报告**。
- **BLE 通道（最有信息量）**：`BleManager.kt` 的 UUID 表（service `0000de00-…`；`0x2000` AUTHENTICATION、`0x2001` POWER_CONTROL、`0x2002` CLIENT_DEVICE_NAME、`0x2003` SERVER_DEVICE_NAME、`0x2004` CONNECTION_CONFIGURATION、`0x2005` CONNECTION_ESTABLISHMENT、`0x2006` CURRENT_TIME、`0x2007` LOCATION_INFORMATION、`0x2008` LSS_CONTROL_POINT、`0x2009` LSS_FEATURE、`0x200A` CABLE_ATTACHMENT、`0x2087` REMOTE_PAIR 等）。凭据解析代码：`0x2004` 读 101 字节 = flags(1) + SSID(32) + password(64) + security(1) + IP(4, LE)，`port=15740`；并注明「WiFi config is LsSec encrypted; use camera WiFi scan or manual SSID」。`0x2005` 写 `0x01/0x02` 表示 Wi‑Fi 已连接/建立（注释）。
- **`nikon-conn-kit/docs/PROTOCOL.md`**：记录了 PTP/IP 包格式、命令/事件双连接、`OpenSession`、主机注册（`0x952B` 预备 → 用户确认 → `0x935A` 确认，参数 0x2001）、mDNS `_ptp._tcp`、AP `192.168.1.1`、STA 主机注册门控、USB PTP 的 ZLP 等；并明确说「部分 Z 机型经 **BLE GATT 激活**后才开放 15740；本方案不引入 BLE，要求用户在相机菜单『连接至智能设备 / 连接到 PC』中自开 Wi-Fi」。
- **STA 说明**：README 称「尼康相机在 STA 模式下有『信任主机』门控：首次使用必须先注册一次，否则 PTP/IP 握手会被拒绝（fail_reason=1）；需先用 AP 模式连接并点『STA 主机注册』」。这是较新机型的经验，**Z30 的 SnapBridge 官方 STA 为不支持**；Z30 的「连接到计算机」基础结构模式是否同样可被第三方使用，是待测项。
- **证据强度**：B（代码质量/测试/实机日志量可观）但对 Z30 为 C；BLE 凭据下发的通用性未公开验证。

#### 5.2.5 `HowenXu/nsg` + `HowenXu/snapbridge-id-extractor` — BLE 智能设备协议的最完整公开文档〔B，非 Z30〕

- `nsg`：<https://github.com/HowenXu/nsg>；**AGPL-3.0**；Kotlin/Android + iOS（源码）+ Kotlin PoC + ESP32。
  - README：Android 端「完整可用」，**在 Z7 II 上验证**；「理论上支持所有带 SnapBridge 智能设备模式的 Z 相机」。iOS：源码，需 Xcode 个人签名；ESP32：原版 ESP32（需 Classic）+ GNSS。
  - `doc/nikon-z-gps.md`（35 KB）：逆向后的完整参考——BLE 服务 `0000de00-…`、`PAIR 0x2000`、`NOT1 0x2008`、`ID 0x2002`、`TIME 0x2006`、`GEO 0x2007`；17 字节、4 阶段 Blowfish 握手（固定 key + 8 组 salt；本文不复制）；**配对后必须完成传统蓝牙（BR/EDR）bonding**（相机暴露另一个 classic BD-ADDR，需 `startDiscovery`/`createBond`，数字 passkey 确认）；重连须用 manufacturer data `0x0399` + device id；BLE 地址每次开机随机。
  - 测试/验证：**Z50 II、Z8** 全流程；GPS payload 与坐标转换在 **Z6 III** 上交叉；NSG Android 在 **Z7 II** 实测。
  - 关键限制：「GEO 特征在 classic bond 之前不接受写入」「当相机熄屏时 BLE 重连约需 22–30 秒」「相机不能同时用两台手机」等（skyblond 文/README）。
  - **对 Z30 的适用性完全未验证**；且 Z30 是否支持 Bluetooth Classic 未在官方规格中说明（规格只写 Bluetooth 4.2 / BLE）。
- `snapbridge-id-extractor`：<https://github.com/HowenXu/snapbridge-id-extractor>；**AGPL-3.0**；通过逆向 SnapBridge APK 的 `new Random(firstInstallTime).nextBytes(8)` 反推 8 字节 DeviceID；用途：相机已与 SnapBridge 配对后，第三方 App 不想删配对记录就复用该 DeviceID 连接。**技术可行，但这是「复用 SnapBridge 的配对身份」——不建议纳入本产品；有绕过配对/身份的风险，且依赖 SnapBridge 安装时间。**
- `skyblond.info` 协议文：<https://skyblond.info/archives/1115.html>（2026-08-01）〔B/C〕；同作者更易读的中文协议说明，含 17 字节消息、Blowfish、传统蓝牙配对、TIME/GEO payload、每 15–30 s 更新等。
- **证据强度**：B（协议文档详细、有 3 款 Z 机型验证），**Z30 = D**。

#### 5.2.6 `gkoh/furble` — BLE 遥控器（ML-L7 型）与「Smart mode 不可用」的证据〔B〕

- 仓库：<https://github.com/gkoh/furble>；**MIT**；270 stars；ESP32 固件（C）。
- Nikon 支持：`Nikon (Remote)`（ML-L7 型遥控，快门）、`Nikon (Smart)`（SnapBridge 型）。README 说「支持 ML-L7 的相机应该可用，用『Connection to remote』菜单；已在 COOLPIX B600 测试；Z6 III 也有支持」。
- `lib/furble/NikonSmart.h` 注释：「Currently non-functional due to requirement on **Bluetooth Classic** to exchange secrets.」→ **BLE-only 硬件（如 ESP32-S3、nRF52）无法完成 SnapBridge 式配对**；进一步佐证 NSG 的「需经典蓝牙 bonding」结论。
- `NikonRemote`/`NikonSmart` 都非 Z30 验证。适合作为 BLE 协议研究的交叉参考。

#### 5.2.7 `gphoto/libgphoto2`（及 gphoto2）— 最成熟的开放 PTP 实现〔B/A 级生态〕

- 仓库：<https://github.com/gphoto/libgphoto2>；LGPL（2.1-or-later）；`camlibs/ptp2/library.c` 的 `{"Nikon:Z30", 0x04b0, 0x0452, PTP_CAP|PTP_CAP_PREVIEW}`（约第 1865 行）→ 识别为 Nikon Z30、USB PTP 类相机、支持拍摄+预览；`ptp.h` 有完整的 PTP/PTP-IP 与 Nikon 厂商 opcode 定义（含 `0x9201/0x9202/0x9203`）。
- **加入时间**：libgphoto2 **2.5.31** 的新 ID 列表含 Nikon Z30、Z8（release notes；Debian sources 2.5.33 可见该行）。
- **实机证据**：issue #889 <https://github.com/gphoto/libgphoto2/issues/889> 报告 Z30（Raspberry Pi Zero 2W，libgphoto2 2.5.27）`gphoto2 --capture-image-and-download` 成功，`gphoto2 --auto-detect` 显示 Z30；维护者称「Z 系列按类支持，已经可用」。PR #750 评论（2022-07-20）：「I've tried with the Z30 and it works fine with the `nikon_z6_capture_settings`」→ 加入 ID。
- **Wi-Fi**：libgphoto2 有通用 PTP/IP 支持（`ptp_ptpip_*`、`GP_PORT_PTPIP`），但本次没有找到「Z30 通过 Wi-Fi PTP/IP 被 libgphoto2 成功连接」的公开记录。**其 Z30 实测是 USB**。`library.c` 里「Nikon Wifi support」检测（`PTP_OC_NIKON_GetProfileAllData` 支持则标注）不等于 Z30 的 Wi-Fi 已验证。
- **NX Tether 官方佐证**：<https://nikonimglib.com/nx_tether/onlinehelp/en/02_checking_with_live_view_9.html> 当前版「Cameras that support live view: … **Z30** …」；「not support: Z5, Z50, Zfc」。→ **Z30 的 USB 实时取景有官方软件支持**（旧版快照曾把 Z30 列在 not support，本次以当前页为准）。这提高了 Z30 USB 调试能力可信度，但不等于第三方能拿到相同能力。
- **证据强度**：B+（Z30 USB 方向多份独立报告 + 官方软件）；Wi-Fi 方向 C/D。

#### 5.2.8 其他市场/生态信号（不作为技术依据）

- **ZRelay**（App Store：<https://apps.apple.com/us/app/zrelay-camera-transfer/id6813536628>）为商业第三方 iOS/Android 传图应用，商店描述明确支持 Z30 等老机型；说明 iOS 上存在可行路径（但闭源，无法核实协议）。
- **ZPill** <https://github.com/jaminxx-aha/ZPill>：Flutter，iOS/Android/HarmonyOS 共用，「蓝牙配对唤醒相机 WiFi（或 USB 线直连），经 PTP 完成……」，主验证机型 Zf。
- **pictune** <https://github.com/LameGz/pictune>：Z30 & Android 离线摄影伴侣（Wi‑Fi/USB-C 传图、滤镜等）。
- 中文媒体盘点（2026-08）：<https://post.smzdm.com/p/az83408r/>：三个月内 7 个第三方传图 App；总结的痛点与本文一致（SnapBridge 自动同步只有 2MP 小图、稳定性差、系统更新易翻车；老机型 5GHz 需 STA）；也指出个人开发者维护风险、权限安全风险。
- **结论**：第三方生态已存在且活跃（ZENCHE、N-Link、ZRelay、ZPill…），说明「可行」；但也意味着**同质化竞争 + 尼康可能改变协议 + 商店/法律风险**。差异点不应是「能传图」（已有人做），而应是体验、可靠性、是否做 official 不做的事（如 BLE 定位、遥控）等。

### 5.3 公开的协议细节与证据等级（实现参考，不要当官方规范）

#### A. PTP/IP 传输层（标准 + 社区实现）〔A（标准）+ B（实现细节）〕

- 规范：**CIPA DC-005-2005「Picture Transfer Protocol over TCP/IP networks（PTP-IP）」**（草案 DC-X005-2005 <https://www.cipa.jp/std/documents/e/DC-X005.pdf>；CIPA 公告 <https://cipa.jp/e/std/draft.html>）。它定义一个把 ISO 15740 PTP 跑在 TCP/IP 上的传输层；不是「Nikon 私有协议」。
- 端口：**TCP 15740**（z-sync 实测；ZENCHE/N-Link/AeroShutter 同）；两条 TCP（command/data + event）均连同一端口。
- 帧：`[u32 length][u32 type][payload]`，小端；type 1 InitCommandRequest、2 InitCommandAck、3 InitEventRequest、4 InitEventAck、5 InitFail、6 OperationRequest、7 OperationResponse、8 Event、9 StartData、10 Data、11 Cancel、12 EndData、13 ProbeRequest、14 ProbeResponse（z-sync 与 ZENCHE 文档一致）。
- 会话：InitCommand → InitEvent → `OpenSession(0x1002)`（参数常为 1）→ `GetDeviceInfo(0x1001)` → 业务操作；命令通道一次一个事务；event 通道持续读事件 + 处理 Probe。
- 常用操作：0x1001 GetDeviceInfo、0x1002 OpenSession、0x1004 GetStorageIDs、0x1005 GetStorageInfo、0x1007 GetObjectHandles、0x1008 GetObjectInfo、0x1009 GetObject、0x100A GetThumb、0x100B DeleteObject、0x1014 GetDevicePropDesc、0x1015 GetDevicePropValue、0x1016 SetDevicePropValue、0x101B GetPartialObject。
- **Nikon 厂商操作（来自 libgphoto2 `ptp.h`/ZENCHE/N-Link 文档，需按机型实测）**：
  - 实时取景 `0x9201` StartLiveView / `0x9202` EndLiveView / `0x9203` GetLiveViewImage（返回 JPEG 帧）；
  - 拍照 `0x9207`（InitiateCaptureRecInMedia）等；相机就绪/事件轮询 `0x90C8`/`0x90C7`；
  - 分段读扩展 `0x9431`（N-Link 文档，部分机型可用；标准 `0x101B` 优先）；
  - 主机注册 `0x952B`（预备）/ `0x935A`（确认）；**仅 STA/PC 主机配对语境**，Z30 未验证；
  - 注意：ZENCHE 文档提到 Nikon LiveView 帧是 JPEG，**不是视频流/H.264**；音频不包含（其外录方案为 Motion-JPEG 无声 AVI）。

#### B. BLE 智能设备模式（社区逆向，Z50II/Z8/Z7II 验证）〔B（社区）；Z30 = D〕

- 服务 `0000de00-3dd4-4255-8d62-6dc7b9bd5561`；特征见 §5.2.4 的 UUID 表（NSG + N-Link 一致）。配对 `0x2000` 写 17 字节（stage 1–4），相机指示返回；成功在 `0x2008` 收到 `01 00`（部分机型不返回，NSG 称不阻塞流程）；写客户端名称到 `0x2002`（NSG 说最长 32 字节 ASCII、末字节 0；N-Link/skyblond 同）；`0x2006` 写 TIME（10 字节），`0x2007` 写 GEO（41 字节）。
- 配对后**必须用传统蓝牙（BR/EDR）与相机完成 bonding**：相机 classic 地址与 BLE 地址不同；需要先断开 BLE GATT，再 classic discovery + createBond + passkey。**这是整个 BLE 路线最大的不确定性**（iOS 的 CoreBluetooth 无法主动发起 Classic bonding；Android 可用但厂商 ROM 行为不同；ESP32 必须原版芯片）。
- **DeviceID 反推**：snapbridge-id-extractor 公开了算法（见 §5.2.5）。**本报告不建议**任何形式复用 SnapBridge 的 DeviceID 或绕过配对记录。
- **Wi‑Fi 凭据特征**：N-Link 的 `0x2004` 解析（见 §5.2.4）是唯一公开源码证据；作者代码注明有的机型配置是 LsSec 加密；**Z30 未知**。NSG 文档没有涉及 `0x2004`。
- 公开文档还提示：**部分 Z 机型要先经 BLE GATT 激活，15740 端口才开放**（N-Link PROTOCOL.md「NikonLink 实测」）；而 z-sync 在 Z30 上**没有用 BLE** 也能连上 15740（只要相机菜单开启 Wi-Fi）→ **Z30 不属于必须 BLE 激活的机型**（至少作者的小米/一加环境如此）。〔B/C〕

#### C. 固件与「会不会被封堵」

- **没有检索到尼康公开封堵 PTP/IP 第三方客户端、或对第三方传图 App 采取法律行动的案例**（截至 2026-12-21）。这**不等于** Nikon 允许或将来不会改。
- 相反，Z30 固件更新记录显示连接行为会被调整：**C 1.11** 改了无线连接时显示的「加密密钥」与恢复默认设置后的密码默认值；**C 1.20** 修复「在 `配对(Bluetooth)` 或 `Wi-Fi连接` 开启状态下，以特定方式打开显示器时相机可能停止响应」的问题；**C 1.00→1.10** 增加了 ML-L7 支持、电动变焦、EN-EL25a、iOS NX MobileAir 等。〔A〕<https://downloadcenter.nikonimglib.com/en/download/fw/556.html>
- 第三方经验：z-sync 记录相机 `待机定时器` 默认 ~30 s 会关热点；没有「热点保持常开」；相机热点无外网。→ **固件/设置变化是本项目持续运维成本的主要来源**。
- 建议：**把「协议兼容性回归」当作每次相机固件发布后的必做测试**；在应用内展示「已验证固件版本」；对未验证版本提示风险；不要自动更新相机固件。

---

## 6. 法律、许可与商店合规风险（非法律意见）

> 上线前请让熟悉中国/欧盟/美国法的律师复核；以下只列风险与降低建议。

### 6.1 合同/著作权/商业秘密

| 风险 | 事实依据 | 评价与建议 |
|---|---|---|
| **固件许可禁止逆向** | Nikon 固件下载许可：「不得反编译、逆向工程、反汇编或以其他方式还原为人类可感知形式，**除法律允许外**」；不得修改/创作派生作品 <https://downloadcenter.nikonimglib.com/en/fw/ex_agreement.html>〔A〕 | 约束的是「固件 SOFTWARE」；**没有**一般性禁止独立实现互操作协议。但反编译固件/仿制其代码风险高。建议：**只依据公开标准、公开协议描述与对服务的黑盒测试**，不复制 Nikon 固件/应用代码。 |
| **SDK 许可禁止逆向 + 保密** | 见 §4.5（Remote-SDK-JP-Web-01，2025-05-15） | 若安装/同意 SDK：① 不得反编译 SDK；② SDK 文档是保密信息，不能公开引用/贴出；③ 不得修改 SDK。**建议：手机 PoC 不接触 SDK；桌面端若用，单独隔离法务审阅。** |
| **SnapBridge 安卓 APK 逆向** | SDK/snapbridge-id-extractor、NSG 都基于对 SnapBridge APK 的逆向（`snapbridge.backend.D6`）〔B〕 | 这是「公开社区成果」，但把其结论直接商用存在著作权/商业秘密风险。建议**不照搬**，尤其在公开文档里不要贴 SDK/APK 反编译代码。 |
| **AGPL 传染** | NSG、snapbridge-id-extractor 均为 **AGPL-3.0** | 若复制其代码进 App，整个 App 及网络服务可能须以 AGPL 开源。建议**只读其协议事实、独立重写**；若用须接受 AGPL。MIT 的 ZENCHE/z-sync/aero-shutter 可参考但保留署名；libgphoto2 为 LGPL。 |
| **绕过保护措施（anti-circumvention）** | 美国 DMCA §1201(f) 的互操作例外、欧盟 2009/24/EC 第 6 条的反编译例外都**有限条件**（必要、信息不可得、限于互操作等）；中国法下有《反不正当竞争法》/商业秘密等 | **不建议**：反推 DeviceID 复用 SnapBridge 配对、绕过 STA 主机注册/验证码、修改固件、伪造官方身份。**建议**：用户主动配对/自开 Wi-Fi、只用相机官方菜单允许的操作；不做「绕过」。 |
| **商标/宣传** | Apple 审核指南 5.2.1「不得未经许可使用受保护的第三方商标…」；5.2.2（第三方服务须获许可）<https://developer.apple.com/app-store/review/guidelines/>〔A〕 | 应用名**不要**用「Nikon」「SnapBridge」「Z30」作主标；图标/界面不要用尼康 Logo、官方字体/素材；描述可用「compatible with Nikon Z30」的说明性表述并加免责声明「非尼康官方」；上线前查中国/美国商标与 Apple 5.2 风险。 |
| **隐私/权限** | 需要照片/存储、附近设备/蓝牙、位置（Wi-Fi 扫描可能要求）、本地网络（iOS `NSLocalNetworkUsageDescription`；Android 本地网络权限趋势）；Apple 审核 2.5.1（只用公开 API）、2.5.4（后台服务须正当） | 只申请必要权限，写明用途；位置仅用于 GPS 写入时取；不上传照片/日志默认关闭；隐私政策 + 数据安全表。 |

### 6.2 平台商店

- **iOS App Store**：2.5.1 要求只用公开 API（不能越狱/私有 API/绕过系统限制）；2.5.4 后台服务须与用途匹配；5.2.1 无授权勿用第三方商标/版权素材。另需 `NEHotspotConfiguration`（Hotspot Configuration entitlement，`com.apple.developer.networking.HotspotConfiguration`；<https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager>）才能由 App 主动加入相机 Wi-Fi；否则用户必须去系统设置手动加入。iOS 本地网络访问会弹权限（TN3179）。
- **Android/Google Play**：`WifiNetworkSpecifier` + 无外网热点需要将 socket 绑定到相机 `Network`（z-sync 已证明可行），但 Android 13+ 的附近 Wi‑Fi/位置权限、前台服务类型（`connectedDevice`/`dataSync`）与 Play 政策需要核对；国产 ROM 后台冻结（ColorOS 等）无法从应用层解决——**产品承诺要写清楚**。
- **Apple 审核的另一风险**：应用访问相机「私有协议」不是被明文禁止的（只用公开 API 的 TCP/BLE 即可），但审核可能要求解释用途、提供演示设备/视频。**建议提前准备 Review Notes** 与「不修改相机、不绕过保护」的说明。

### 6.3 不建议的行为清单（红线）

1. 不反编译/修改 Nikon 固件或 SnapBridge APK 并复用其代码/密钥。
2. 不提取、复用 SnapBridge 的 DeviceID 来「霸占」已配对相机；不伪造 Nikon 应用身份/GUID。
3. 不绕过配对验证码、STA 主机注册或相机的访问控制。
4. 不做相机固件写入、NEF 篡改、越狱相关功能。
5. 不把 SDK 文档/许可内容公开贴出；不在移动端使用（不存在的）官方运行库。
6. 不承诺「官方支持」「永久可用」；明确「非官方、可能与固件更新不兼容」。

---

## 7. 推荐技术验证顺序与 PoC 量化验收门槛

> 下面是**建议值**（用于对齐产品预期，不是官方指标）。每项都要有**可重复的脚本/日志**与原始数据存档（含机型、固件 C 版本、手机型号/系统、镜头、SD 卡、网络环境）。
> 默认测试机：Z30（先确认 `C 1.20`，若可再找 `C 1.11`），一张空卡 + 至少 100 张混合 JPEG/NEF，Android 至少 2 家 ROM（如小米/三星或 Pixel）+ iPhone 1 台（USB-C 款优先）。

### 7.1 验证顺序（每周一个 Gate）

| 阶段 | 内容 | 产出 | 通过即进入下一步 |
|---|---|---|---|
| **W0 基线/规范** | 确认固件、地区/频段（2.4 还是 5 GHz）、Wi-Fi 菜单路径、抓包（Wireshark 看 TCP 15740 握手）；写「已证实/推断/待测」清单 | 设备/固件矩阵、抓包文件 | — |
| **W1 = P0：Wi-Fi AP + PTP/IP 只读** | 用 Android（先不写正式 UI）手写 socket：InitCommand/InitEvent → OpenSession → GetDeviceInfo → GetStorageIDs → GetObjectHandles → GetObjectInfo → GetThumb；显示第一张缩略图 | `poc/day1` 脚本 + 抓包 | **G0**：Z30 上 1 周内可稳定完成会话与列目录 → Go；否则 No-Go/换路线 |
| **W2 = P1：原图下载/续传/稳定性** | GetPartialObject 分块（1 MiB 起）下载 30 张 JPEG + 10 张 NEF；断点续传；30 s 心跳；10 分钟空闲；掉线重连；后台（FGS）与切网测试 | 吞吐/失败率报表 | **G1**：见 §7.2 传输门槛 → Go v1「传图」；否则停 |
| **W3 = P2：遥控/实时取景** | `0x9201/0x9203/0x9202` 取帧，测帧率/首帧/延迟；`0x9207` 拍照；参数读写（ISO/光圈/快门/WB/P-A-S-M）、对焦；对照 SnapBridge 与 NX Tether 行为 | 帧率/延迟/成功率数据 | **G2**：达标 → 进 v1；不达标 → v1 只做传图（Scope cut），不否决项目 |
| **W4 = P3：BLE 配对/位置/凭据** | 先确认 Z30 是否可被第三方 BLE 配对（4 阶段握手）；是否必须经典蓝牙；GEO/TIME 写入与 EXIF 验证；`0x2004` 读 Wi-Fi 凭据是否可用、是否加密 | BLE 配对成功率/耗时/耗电 | **G3**：达标 → 作为 v1.x；不达标 → 永久 Wi-Fi 手动模式，不阻塞 |
| **W5 = P4：iOS + 合规** | iOS：手动加入相机热点 vs `NEHotspotConfiguration`；本地网络权限弹窗；前后台行为；App Store 审核材料；法务/许可审查（SDK 是否接触、AGPL/MIT、商标） | iOS PoC + 合规清单 | **G4**：iOS 达标且合规 → 双端；否则 Android 先行，iOS 后置 |

### 7.2 量化验收门槛（建议）

> 记法：P50/P95 = 中位数/95 分位；「冷启动」= 用户点「连接」到「目录首屏可交互」，**不含**用户在系统 Wi-Fi 弹窗里停留的时间。

| 类别 | 指标（定义） | 建议门槛 | 测量方式 |
|---|---|---|---|
| **配对/冷启动** | 冷启动到目录首屏可交互（AP 已开、密码已存、Android） | **P50 ≤ 10 s，P95 ≤ 20 s**；首次入网（含系统确认）另记，不设硬门槛 | 20 次冷启动；录屏 + 客户端时间戳 |
| | Wi-Fi join 成功 → TCP 双通道 + OpenSession 完成 | **P50 ≤ 3 s，P95 ≤ 6 s**（与 z-sync 的「连接 1–2 秒」一致） | 抓包时间戳 |
| | 首次会话到首张缩略图 | ≤ 3 s | 20 次 |
| **重连** | 相机热点关闭再打开 / 相机休眠唤醒后，30 s 内恢复会话 | **成功率 ≥ 95%（≥19/20），P95 恢复时间 ≤ 20 s** | 20 次循环，脚本注入 |
| | 单次断线探测延迟（应用能显示「已断开」） | **≤ 6 s**（心跳 30 s 反而太慢；用 TCP/网络回调+更高频心跳） | 断网实验 + 日志时间戳 |
| | PTP 会话重建（同一 Network，不重连 Wi-Fi） | 1 s 内恢复 ≥ 80%；3 次 1/2/4 s 退避后 ≥ 99% | 故障注入 |
| **空闲保活** | 前台空闲 10 分钟（30 s 心跳） | **10/10 不断；≥ 3 轮** | 自动跑 |
| | 前台空闲 30 分钟 | 2/2 不断（相机 `c3 待机定时器` 调 10 min/无限；记录相机设置） | 自动跑 |
| **吞吐** | 大文件持续吞吐（2.4 GHz） | **JPEG ≥ 2.0 MB/s；NEF ≥ 1.5 MB/s**（30 MB NEF：**P50 ≤ 20 s，P95 ≤ 30 s**；对照 z-sync 实测 20–30 s） | 10 个文件×3 轮；排除首包/末包 |
| | 若国行确可 5 GHz（W0 确认） | ≥ 4.0 MB/s；否则按上一条 2.4 GHz | 同上 |
| | 连续传输稳定性 | **50 个文件 / ≥ 1 GB：成功率 ≥ 98%，不可恢复断线 ≤ 1 次；断点续传后字节/SHA-256 一致 100%** | 自动批次；比对大小+SHA-256 |
| | 大文件（单个 > 200 MB 视频） | 成功 ≥ 95%；内存峰值不随文件线性增长（< 150 MB） | 30 分钟录屏+内存采样 |
| **遥控/取景**（若做） | 实时取景首帧 | ≤ 2.0 s | 20 次 |
| | 实时取景帧率（Z30 原生 JPEG 帧尺寸下） | **平均 ≥ 8 fps；帧间隔 P95 ≤ 250 ms；连续 10 分钟掉线 ≤ 1**；若 < 5 fps 则砍掉该功能 | 客户端时间戳 + 录屏 |
| | 端到端延迟（相机屏幕→手机显示） | **P95 ≤ 400 ms**（高速相机拍摄对比）；做不到则明示「非实时」 | 240 fps 手机拍两台屏幕 |
| | 拍照：按下快门→确认→可下载 | ACK ≤ 500 ms；快门后 3 s 内可取得新文件；30 次成功率 ≥ 98% | 自动脚本 |
| | 参数：改 ISO/光圈/快门/WB 后读回 + EXIF 校验 | 每次 ≤ 500 ms；10/10 一致；P/S/A/M 均可 | 自动脚本 |
| **BLE**（若做） | 冷配对成功率/耗时（相机在配对模式） | **≥ 90%（≥9/10）；≤ 60 s（含用户确认）** | 10 次重配 |
| | 重连（相机熄屏/唤醒后） | ≥ 95%；P95 ≤ 10 s（熄屏可能 22–30 s，需单列） | 20 次 |
| | 位置写入 | 拍照后 EXIF 有 GPS，10/10；坐标误差 ≤ 10 m（室外）；时钟误差 ≤ 1 s | 对照手机 GPS/EXIF 工具 |
| | 待机耗电 | 12 h 后台 BLE 保活耗电 **≤ 8%**（4000 mAh 参考机）；若 > 15% 重新设计 | 电池统计 |
| | Wi-Fi 凭据读取（0x2004） | 能读且非加密 → 可做「一键入网」；读不到/加密 → 退回「手动输入相机屏幕密码」 | 读特征原始字节（不公开） |
| **后台/切网** | Android（FGS + 通知）：切后台 5 分钟 / 10 分钟传输不中断 | 2 台参考机（如小米 + Pixel/三星）各 **3/3 通过**；ColorOS 另记为「不支持」不算失败 | 录屏+日志 |
| | Android：相机 Wi-Fi 无外网 + 蜂窝默认路由并存 | socket 绑定相机网络，传输 10/10 继续；其他应用仍能走蜂窝 | 飞行模式/双网实验 |
| | iOS：前台连续传输 10 分钟 | 不断；后台挂起后回前台能恢复/明确提示「已断开」；**不承诺后台长传** | 真机 |
| | iOS：手动加入相机热点 → 连接 | P50 ≤ 15 s，P95 ≤ 25 s（不含用户在 Settings 的停留） | 20 次 |
| **Android USB**（可选） | 传输吞吐 / live view / 拍照 | ≥ 15 MB/s；live view ≥ 10 fps；抓拍成功 ≥ 98%（若加入） | 真机 |
| **总体** | 30 分钟 soak（含 3 次相机休眠唤醒、2 次切网、1 次进程重启） | 无崩溃、无数据损坏/丢失、无假「已连接」；自动恢复 ≥ 95% | 自动跑 + 日志 |
| | 跨固件/跨机型 | 至少 **2 个 Z30 固件版本（C 1.20 + 1.11 若可得）**、**3 家 Android ROM + 2 台 iPhone**、**200 次会话**；无数据损坏 | 汇总报告 |

### 7.3 Go / No-Go 决策点

- **G0（W1 末，必须）**：Z30 在 `C 1.20` 上能建立 PTP/IP 会话、列目录、取缩略图，连续 10 次 ≥ 9 次成功。
  - **Go**：进入 W2。
  - **No-Go**：若连不上/极不稳定 → 暂停产品，只做技术预研或转桌面/U盘/读卡器方案；不要因为「别人说能」硬做。
- **G1（W2 末，必须）**：满足 §7.2 的吞吐 + 50 文件/1 GB 稳定性 + 重连/保活门槛。
  - **Go**：立项 v1（「Z30 无线传图 + 浏览 + 简单管理」）。
  - **No-Go**：若 P50 吞吐 < 1.0 MB/s 或失败率 > 5% 或反复假死 → 传图价值不足，停止或改造（例如只做「选片/日程整理」等轻量功能）。
- **G2（W3 末，范围决策）**：实时取景/遥控是否达标（≥ 8 fps、≤ 400 ms、稳定性）。
  - 达标 → v1 包含基础遥控（快门 + 曝光参数）；否则 v1 **只保传图**，把遥控留到 v1.x 或删掉。
- **G3（W4 末，范围决策）**：BLE 配对/位置/凭据是否达标。
  - 达标 → v1.x 提供「蓝牙保活 + 地理位置 + 一键 Wi-Fi」，这是对 SnapBridge 的差异化；
  - 不达标 → 提供**Wi-Fi 手动模式**（用户读相机屏幕 SSID/密码），并诚实说明。
- **G4（W5 末，发布决策）**：iOS 实机 + 商店/法务/商标/许可通过。
  - 通过 → 双端发布；否则 **Android 先行**（TestFlight/侧载的 iOS 仅内测），不阻塞 Android。
- **最终 Go**：文档化所有「已验证固件版本」；建立固件发布后的回归流程；准备下架/回滚预案（若 Nikon 改变协议）。
- **默认推荐**：**现在就可以进入 G0**（成本低、1 周、决定性）；**不要先做官方 SDK/桌面桥/全功能 UI**。v1 范围建议以「稳定传图 + 浏览 + 断点续传 + 好用的选片」为最小可交付，把 BLE 与实时取景当作增量。

---

## 8. 待实测清单（按优先级；每条写清假设与验证方法）

> 状态：`TBD` 均未由本报告验证；`已证实` 指有公开 Z30 实测证据。

| # | 待验证问题（假设） | 为什么重要 | 验证方法 | 优先级 |
|---|---|---|---|---|
| 01 | 国行 Z30 的 Wi-Fi 是 2.4 GHz b/g/n 还是也支持 5 GHz？官方两份资料冲突 | 决定吞吐/延迟上限；影响容量承诺 | 相机 `Wi-Fi连接设定` 看通道/频段；手机 Wi-Fi 扫描；抓包看 802.11 频段；对照 Z30 `C 1.20` | **P0** |
| 02 | `连接至智能设备 → Wi-Fi连接 → 建立Wi-Fi连接` 后，无需 BLE 即可连 `192.168.1.1:15740`（z-sync 已证） | v1 的基石 | 复现 z-sync 步骤 + Wireshark | 已证实（B），仍需自测 |
| 03 | Z30 的 PTP/IP 会话对 `OpenSession` 会话号、事务号、`GetDeviceInfo` 的容忍度；`GetPartialObject` 的块大小上限（1/2/4 MiB） | 决定稳定性与速度 | 变参扫描；观察错误码/超时 | P0 |
| 04 | `0x9201/0x9203/0x9202` 是否返回 SDR 实时取景 JPEG；帧尺寸/帧率/延迟 | 是否能做实时取景与遥控 | 发厂商 opcode；录屏测帧率；与 NX Tether（USB）对比 | P0 |
| 05 | 拍照 `0x9207` 与参数写（`0x1016`）在 Z30 上的效果；哪些属性可写；对焦/半按/录像 `0x920a/b` | 遥控范围 | 逐个 opcode，读取 EXIF/相机屏幕确认 | P1 |
| 06 | 相机 30 s 待机定时器（c3）与 `节能` 对热点的影响；应用保活是否能阻止热点关闭 | 后台/空闲稳定性 | c3=30s/10min/无限 三组；App 发 30 s 心跳 vs 不发 | P0 |
| 07 | Android 各 ROM（小米/ColorOS/三星/原生）的后台保活与 Wi-Fi 租约释放 | 决定「后台传图」承诺 | 按 z-sync 的 ColorOS 日志方法复现；FGS、电池白名单 | P0 |
| 08 | 相机热点无外网时，Android 默认路由/蜂窝并存下的 socket 绑定；iOS 是否会被 Wi-Fi Assist 切走 | 真实使用场景核心 | 双网测试；`Network.getSocketFactory`；iOS 真机 | P0 |
| 09 | `NEHotspotConfigurationManager` 加入相机无外网 AP 在 iOS 上的行为与 entitlement 申请成本 | iOS 一键入网体验 | 申请 entitlement/测试；或改用手动加入 | P1 |
| 10 | iOS 能否通过公开 API 做 Z30 的 USB PTP 控制/取景（`ImageCapture` 是否够用） | iOS 是否需要 USB 路线 | iOS API 调研/实测；预计不行（ZENCHE 结论） | P1 |
| 11 | Z30 的 BLE 配对是否同 Z50II/Z8 一样需要**经典蓝牙 bonding**；Z30 是否支持 BR/EDR | 决定 BLE 路线是否值得 | BLE 抓包（nRF Connect）；尝试配对；看是否出现 classic 地址；Android `createBond` | P1 |
| 12 | `0x2004` 在 Z30 上是否可读 Wi-Fi 凭据、是否 LsSec 加密 | 是否可做「一键配网」 | 读特征原始长度/结构（不公开凭据）；用 N-Link 的解析验证 | P2 |
| 13 | Z30 的「连接到计算机」基础结构模式（STA）能否被第三方 PTP/IP 使用？是否需 `0x952B/0x935A` 主机注册？ | 可能的 5 GHz/局域网替代路线；N-Link 有 Z30 STA 注释 | 官方 WTU 流程 + 抓包；N-Link demo | P2 |
| 14 | 第三方 Wi-Fi 连接时，SnapBridge/其他 App 能否共存；相机一次允许多少客户端；和 ML-L7 互斥 | 体验与冲突 | 同时连两台手机；连 ML-L7；观察错误码 | P2 |
| 15 | NEF 的获取方式：`GetObject` vs `GetPartialObject` 大文件；是否要真解 NEF（官方 SDK 不可用于手机；可用嵌入 JPEG 预览） | RAW 体验 | 下载 50 MB NEF；提取内嵌 JPEG；第三方解码库评估 | P1 |
| 16 | `C 1.20` 与旧固件（1.11）行为差异；升级后协议是否变化 | 固件兼容性 | 两台机/降级难易评估；官方更新记录持续跟踪 | P2 |
| 17 | Z30 是否支持 802.11n 的 40 MHz？实际 link rate / RSSI / 距离曲线 | 设定现实吞吐预期 | Wi-Fi 分析仪；不同距离吞吐 | P2 |
| 18 | 相机 USB-C 到 iPhone（USB-C 款）是否只能由「照片」导入；第三方 App 能拿到哪些 PTP 能力 | iOS USB 路线 | 真机测试 + Apple 文档 | P2 |

**已证实（可复用，不必重测）**：AP 模式 + PTP/IP 的会话/列目录/缩略图/分块下载/删除/续传（z-sync Z30）；Z30 的 SnapBridge 功能矩阵（官方）；Z30 支持 NX Tether USB live view（官方）；Z30 的 USB PTP 可被 libgphoto2 拍照下载（社区报告）；Z30 无内置 GPS、位置靠手机（官方）；Z30 不支持 SnapBridge STA（官方）；SnapBridge AP 模式不支持自动下载/位置/固件等（官方）。

---

## 9. 对设计文档的建议（一页纸）

1. **产品定位**：先做「**Z30 的无线相册/传图 + 选片**」；把「BLE 定位/遥控」作为差异化 v1.x，别把全部赌注押在未验证的实时取景上。
2. **推荐架构（Android 优先）**：
   - 网络层：`WifiNetworkSpecifier`/`requestNetwork` 申请相机 AP（无外网、绑定 socket 到该 `Network`）；`ConnectivityManager` 回调区分 `onLost` 与 PTP 错误；PTP 失败不释放网络租约。
   - 传输层：两条 TCP（command/event）→ InitCommand/InitEvent → OpenSession → 业务；命令串行 gate；30 s 心跳 `GetDeviceInfo`；事件通道常读；重连退避 1/2/4 s；`0x1004/0x1007/0x1008/0x100A/0x101B/0x100B`。
   - 数据层：1 MiB 分块 `GetPartialObject`；临时文件 + 安全偏移；完整后进 MediaStore；文件名+大小+拍摄时间去重；NEF 先用内嵌 JPEG 预览。
   - 前台服务 + 常驻通知保活；电池白名单引导；ColorOS 等 ROM 明确「仅前台」。
   - Wi-Fi 凭据：v1 让用户照相机屏幕输入（与官方一致）；`0x2004` 自动读取作为 v1.x 优化。
   - BLE：只在 W4 验证通过后接入；定位/时钟走 `0x2007/0x2006`；**不做 DeviceID 复用**。
   - 实时取景：Nikon vendor `0x9201/0x9203`，10 fps 目标；失败则砍。
   - USB：Android 可选高速通道（`UsbManager` + PTP 容器）；iOS 不做 USB 控制。
3. **不要做**：Wi-Fi Direct/P2P API、固件更新、NEF 写入、snapbridge 配对身份复用、SDK 反编译、把 SDK 文档放公开仓库。
4. **合规清单**：独立实现/只读公开资料；保留第三方 MIT/LGPL/AGPL 归属；App 名不用 Nikon 商标、写明非官方；隐私政策 + 权限最小化；上线前法律/商标审查；SDK 若用，单独走许可与保密。
5. **持续运维**：固件发布后回归；应用内标注已验证固件；灰度与快速回滚；不承诺「永久兼容」。

---

## 10. 来源清单（访问日期：2026-12-21）

### A. 尼康官方

| 来源 | URL | 用途 |
|---|---|---|
| Z30 参考指南 · 技术规格（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/15-08.html> | Wi-Fi/蓝牙/频段/USB、地区差异 |
| Z30 参考指南 · 连接至智能设备（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/10-03.html> | SnapBridge 功能/蓝牙配对/Wi-Fi 模式 |
| Z30 参考指南 · 连接至智能设备菜单（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/09-06-26.html> | Wi-Fi 设定、位置数据、自动上传 |
| Z30 参考指南 · 通过 Wi‑Fi 连接至计算机（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/10-02.html> | 访问点模式/基础结构模式（STA） |
| Z30 参考指南 · 通过 USB 连接至计算机（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/11-01.html> | USB 导图、Nikon Transfer 2 |
| Z30 参考指南 · 无线遥控（ML-L7）选项（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/09-06-14.html> | ML-L7/蓝牙互斥 |
| Z30 参考指南 · 蓝牙和 Wi‑Fi（无线局域网络）（zh-cn） | <https://onlinemanual.nikonimglib.com/z30/zh-cn/15-15.html> | 2.4 GHz、安全提示 |
| Z30 固件 1.20（Download Center） | <https://downloadcenter.nikonimglib.com/en/download/fw/556.html> | 固件版本/变更（1.11 密钥/密码；1.20 配对/Wi-Fi 修复） |
| Z30 产品页（尼康中国） | <https://www.nikon.com.cn/sc_CN/product/mirrorless/z-30> | 频段说法（与手册冲突；本环境 404，仅搜索索引） |
| Z30 产品页（Nikon USA） | <https://www.nikonusa.com/p/z-30/1749/overview> | 地区相关标准（本环境 403，搜索索引） |
| SnapBridge 在线帮助 · 兼容的照相机 | <https://nikonimglib.com/snbr/onlinehelp/cn/compatible_cameras_44.html> | Z30 功能矩阵（v2.14.0，2026-10-01） |
| SnapBridge 帮助 · 无线连接至照相机 | <https://nikonimglib.com/snbr/onlinehelp/cn/about_the_wireless_connection_3.html> | 三种连接方式 |
| SnapBridge 帮助 · 蓝牙配对 | <https://nikonimglib.com/snbr/onlinehelp/cn/bluetooth_pairing_4.html> | 配对流程/验证码 |
| SnapBridge 帮助 · 直接 Wi‑Fi 连接（AP 模式） | <https://nikonimglib.com/snbr/onlinehelp/cn/direct_wifi_connection_5.html> | AP 流程/不可用功能 |
| SnapBridge 帮助 · 即时取景遥控拍摄 | <https://nikonimglib.com/snbr/onlinehelp/cn/remote_photography_with_live_view_17.html> | 遥控/自动下载尺寸/RAW 说明 |
| SnapBridge 帮助 · 即时取景遥控视频 | <https://nikonimglib.com/snbr/onlinehelp/cn/remote_video_recording_with_live_view_19.html> | 视频遥控 |
| SnapBridge 帮助 · 将位置数据嵌入照片 | <https://nikonimglib.com/snbr/onlinehelp/cn/embedding_location_data_in_pictures_27.html> | 位置/AP 模式限制/7 天日志 |
| SnapBridge 帮助 · 将新固件下载到照相机 | <https://nikonimglib.com/snbr/onlinehelp/cn/downloading_new_firmware_to_the_camera_33.html> | 固件流程 |
| SnapBridge 帮助 · 自动下载故障排除 | <https://nikonimglib.com/snbr/onlinehelp/cn/auto_download_49.html> | 自动下载限制 |
| NX Tether 帮助 · 实时取景兼容相机 | <https://nikonimglib.com/nx_tether/onlinehelp/en/02_checking_with_live_view_9.html> | Z30 支持 USB live view |
| Nikon SDK 信息/FAQ | <https://sdk.nikonimaging.com/information/en/> | 版本/支持机型/OS/FAQ（2026-12-15） |
| Nikon SDK 申请入口 | <https://sdk.nikonimaging.com/apply/index> | 流程/许可入口 |
| Nikon SDK 使用许可（Remote，Rev 2025-05-15，Remote-SDK-JP-Web-01） | 经 `apply/index` → 选择分类 → Z-series v2.2.0 → 许可页 | 反编译/修改/保密/管辖条款（未同意、未下载） |
| Nikon 固件许可协议 | <https://downloadcenter.nikonimglib.com/en/fw/ex_agreement.html> | 固件禁止逆向（“except as may be permitted by law”） |
| Z30 手册 10-03 + SnapBridge 帮助（见上） | — | 连接与功能依据 |

### B. 标准/平台/法规

| 来源 | URL | 用途 |
|---|---|---|
| CIPA DC-005-2005（PTP-IP；草案 DC-X005-2005） | <https://www.cipa.jp/std/documents/e/DC-X005.pdf>；<https://cipa.jp/e/std/draft.html> | PTP/IP 标准依据 |
| Apple App Review Guidelines（2.5.1 / 2.5.4 / 5.2.1） | <https://developer.apple.com/app-store/review/guidelines/> | 公开 API、后台、第三方 IP |
| NEHotspotConfigurationManager | <https://developer.apple.com/documentation/networkextension/nehotspotconfigurationmanager> | iOS 加入相机 Wi-Fi 的 API/权限 |
| Apple TN3179 本地网络隐私 | <https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy> | iOS 本地网络权限 |
| Apple 开发者论坛（Hotspot entitlement） | <https://developer.apple.com/forums/thread/798257> | `com.apple.developer.networking.HotspotConfiguration` |
| EU Software Directive 2009/24/EC Art.6 | <https://www.legislation.gov.uk/eudr/2009/24/article/6/adopted/data.xht> | 反编译互操作例外（有限） |
| 美国 17 U.S.C. §1201(f) | <https://www.law.cornell.edu/uscode/text/17/1201> | 反规避互操作例外（有限） |
| Android `WifiNetworkSpecifier` | <https://developer.android.com/reference/android/net/wifi/WifiNetworkSpecifier> | 申请相机热点网络 |

### C. 第三方仓库/文章（按证据强度）

| 来源 | URL | 用途/等级 |
|---|---|---|
| z-sync | <https://github.com/tejasChg/z-sync>；`docs/architecture/connection-reliability.md`、`docs/solution/Nikon%20Z30%20Keep-Alive.md`、`docs/release/v0.1.40.md`、`docs/bugs/2026-10-25.md` | **Z30 实测 B** |
| AeroShutter | <https://github.com/subhashraveendran/aero-shutter>；`internal/camera/profile.go`、`mobile/README.md` | PTP/IP 实现；Z30 无 profile（C） |
| ZENCHE | <https://github.com/Tauber01/ZENCHE>；`docs/PTPIP_PROTOCOL.md`、`docs/TECHNICAL_APPROACH.md`、`docs/releases/v1.5.15.md` | 工程实现/限制（B；Z30 Wi-Fi C） |
| N-Link | <https://github.com/Wan-1230/N-link>；`nikon-conn-kit/docs/PROTOCOL.md`、`BleManager.kt`、`StaDirectRead.kt` | BLE/Wi-Fi/USB 实现；Z30 代码注释（B/C） |
| NSG | <https://github.com/HowenXu/nsg>；`doc/nikon-z-gps.md`、`android/README.md`、`esp32/README.md` | BLE 智能设备协议（B；非 Z30） |
| snapbridge-id-extractor | <https://github.com/HowenXu/snapbridge-id-extractor> | DeviceID 反推（AGPL；不建议） |
| furble | <https://github.com/gkoh/furble>；`lib/furble/NikonSmart.h` | BLE-only 不可用/ML-L7（B） |
| libgphoto2 | <https://github.com/gphoto/libgphoto2>；`camlibs/ptp2/library.c`、`ptp.h`；issue #889；PR #750；releases | Z30 USB PTP（B+） |
| skyblond 协议文 | <https://skyblond.info/archives/1115.html> | BLE 协议通俗版（B/C） |
| smzdm 第三方 App 盘点 | <https://post.smzdm.com/p/az83408r/> | 市场/风险上下文（C） |
| ZRelay（App Store） | <https://apps.apple.com/us/app/zrelay-camera-transfer/id6813536628> | 商业第三方 App 存在（C） |
| ZPill / pictune | <https://github.com/jaminxx-aha/ZPill>；<https://github.com/LameGz/pictune> | 生态旁证（C） |
| `nikon-conn-kit` 参考列表 | 见其 `docs/PROTOCOL.md` §5（`mmattes/ptpip`、`sboisson/wireshark-ptpip`、`big-watermalon/NikonLink` 等） | 进一步查证线索 |

---

## 11. 事实—推断—待测 一览（便于设计文档直接引用）

**已证实（官方）**
- Z30 Wi-Fi：亚洲 b/g/n 2.4 GHz（信道 11）、WPA2-PSK；Bluetooth 4.2；USB-C SuperSpeed；无内置 GPS；无 Wi-Fi Direct 描述。来源：Z30 参考指南 15-08。
- Z30 的 SnapBridge 功能矩阵（§3.2），包括不支持 STA、800 万像素上传；AP 模式不可用功能清单（§3.2）。
- SnapBridge 自动下载仅 JPEG/HEIF；RAW 不自动下载；遥控支持 Z30 静态/视频；位置数据用手机；固件经手机下载再 Wi-Fi 传给相机。
- Remote Module SDK 2.2.0（2026-12-15）支持 Z30；OS 仅 Windows 11 / macOS 26/15/14 64-bit；无 iOS/Android；免费、无支持、申请制。
- SDK 许可：禁逆向/禁改/保密/日本法；固件许可：禁逆向（法律允许除外）。
- Z30 固件 C 1.20 最新（2025-07-05）；1.11 改无线默认密钥/密码；1.20 修配对/Wi-Fi 场景卡死。
- NX Tether 官方支持 Z30 USB 实时取景。
- Apple 审核指南 2.5.1/2.5.4/5.2.1；iOS 需要 Hotspot Configuration entitlement；本地网络权限提示。
- CIPA DC-005-2005 = PTP-IP 标准。

**已证实（第三方 Z30 实测）**
- Z30 相机热点（`Wi-Fi连接 → 建立Wi-Fi连接`）→ 手机加入 → `192.168.1.1:15740` 双 TCP PTP/IP → 列目录/缩略图/`GetPartialObject` 分块下载/删除；30 MB RAW 20–30 s；30 s 心跳；断点续传；ColorOS 后台失败、小米可保活；c3 待机 ~30 s 关热点。来源：z-sync。
- Z30 USB PTP 可被 libgphoto2 识别（VID 0x04b0 / PID 0x0452）并拍照下载（issue #889、PR #750）；2.5.31 起有 ID。来源：libgphoto2。

**合理推断（D，待实测）**
- SnapBridge 的 Wi-Fi 传输通道与 PTP/IP 兼容（官方未明说）。
- Z30 的 `0x9201/0x9202/0x9203` 实时取景与 `0x9207` 拍照可经 Wi-Fi 第三方实现。
- Z30 的 BLE 协议与 Z50II/Z8 同族、也需经典蓝牙 bonding。
- Z30 的 `0x2004` 可读 Wi-Fi 凭据、或 BLE 能唤醒/开启热点。
- Z30 的「连接到计算机」STA 模式可被第三方 PTP/IP 使用（N-Link 有 Z30 代码注释，但无公开验证）。
- SnapBridge 仅允许一个活动数据客户端（AeroShutter 声称；待测）。
- Remote Module SDK 仅 USB/桌面；不支持 Wi-Fi/手机（公开文案未提 Wi-Fi；ZENCHE 的 bridge 为 USB 枚举）。

**明确不建议 / 不做**
- DeviceID 反推/复用 SnapBridge 配对身份、绕过配对验证/主机注册、改固件或 APK 逆向复用、Wi-Fi Direct/P2P 依赖、固件更新、把 SDK 文档公开、在移动端用官方 SDK。

---

*本报告为第一版（2026-12-21），仅基于公开资料；所有「待实测」项在拿到 Z30 真机后应逐条回填证据、日期与固件版本。*
