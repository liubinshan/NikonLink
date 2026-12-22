# NikonLink Phase 0 · G0 执行计划（单人 · 5 个工作日）

> 配套 [设计文档 v0.2](NikonLink-设计文档-v0.2.md) 第 7.1 / 8.3 节。
> 目标只有一句话：**用最小代码证明“手机能通过 Z 30 的 Wi‑Fi 热点连上 PTP/IP，OpenSession 成功，能列出目录并拿到第一张缩略图”。**
> 日期建议：2026-12-22 起；每天 1 条记录；第 5 个工作日结束必须做去/留决定，不自然滑进 UI 开发。
>
> **已提供可构建骨架**：[`android/`](../android/README.md)（纯 Kotlin `ptpip` + 单页调试 UI，12 个 JVM 测试通过；[debug APK](../android/artifacts/NikonLink-G0-debug.apk) 可侧载）。**真机 G0 功能链已通过**（见 [真机记录](poc/G0-2026-12-21-真机记录.md)）；调试页已加 **④ G0 自动复测 10 次** 按钮，用来补齐重复性数据。

## 0. 开始前先确认

- [ ] 相机：Z 30，固件 **C 1.20**（`设定菜单 → 固件版本`）；电量 > 50%；使用一张**可格式化的测试卡**。
- [ ] 手机：Android 12 及以上，开启开发者选项/USB 调试；能装 debug APK。
- [ ] 工具：Android Studio（Kotlin + Compose 空模板即可）、`adb`、可选 Wireshark（抓 `15740` 端口）。
- [ ] 相机准备：
  - [ ] 先退出 SnapBridge（包括后台）；相机 Bluetooth 若开着，可先关闭配对连接，只保留 Wi‑Fi。
  - [ ] `设定菜单 → 连接至智能设备 → Wi‑Fi 连接 → 建立 Wi‑Fi 连接`；记下 SSID 与密码。
  - [ ] `Wi‑Fi连接设定`：确认安全方式为 **WPA2‑PSK**，信道先固定（如自动/指定一个干净信道）。
  - [ ] 自定义设定 `c3：电源关闭延迟` 调到 10 分钟（G0 期间避免相机 30 秒休眠）；拍摄/传完后可调回。
  - [ ] 格式化测试卡，放入 30–50 张 JPEG、5–10 张 NEF、1 个短视频、1 个 >200 MB 视频；先不需要 >4 GB。
- [ ] 手机准备：清掉自动加入相机热点的旧配置；关闭 VPN；确认手机支持 2.4 GHz。
- [ ] 研究方向：先看 [research/protocol.md](../research/protocol.md) §3、§5.3、§7；再看 [Z‑Sync](https://github.com/tejasChg/z-sync) 的 README 与连接记录（MIT；作为**参考**，不要照抄未读懂的部分）。

> **G0 不做**：正式 UI、Room/数据库、前台服务、MediaStore 入库、文件下载队列、BLE、iOS、广告/上架。
> **G0 不碰**：相机删除/格式化、固件更新、SnapBridge 的 DeviceID/GUID、修改 App/固件。

## 1. 最小工程（已在 `android/` 中实现）

骨架已建好：`android/app/src/main/java/com/nikonlink/g0/`（`MainActivity.kt` + `ptp/`）；直接按 [android/README.md](../android/README.md) 构建、安装，按下面 5 天节奏跑即可。代码结构是：

```
app/                       # 单 Activity：按钮 + 日志文本 + 第一张缩略图 Image
ptpip/                     # 纯 Kotlin，无 Android import（可 JVM 单测）
  Frame.kt                 # [u32 length][u32 type][payload]，小端
  PtpIpClient.kt           # 两条 TCP + 握手 + 命令/事件
  Datasets.kt              # 先只解析 GetDeviceInfo / GetObjectInfo 需要的字段
  Operations.kt            # 0x1001、0x1002、0x1004、0x1007、0x1008、0x100A ...
```

**日志优先**：每一步打印/保存 `时间、阶段、耗时、结果、ResponseCode、原始长度`。遇到异常，先看是不是地址/网络问题，再看字节。

**不要复用 SnapBridge 身份**：每次安装随机 16 字节 Initiator GUID；InitiatorName 用 `"NikonLink G0"`。不伪造官方客户端。

## 2. 五天安排（全职；业余按 2–3 周顺延）

### Day 1（约 6 小时）：手动 Wi‑Fi + 最小握手

**目标**：先用系统 Wi‑Fi 手动连相机，证明 PTP 能通；把“协议问题”和“Android 网络问题”分开。

1. 手机系统 Wi‑Fi 连接 Z 30 热点（输入相机屏幕密码）。
2. 写 `Frame.kt`：大端/小端先写单测；PTP/IP 帧是 **小端** `[u32 length][u32 type][payload]`。
3. 连 `192.168.1.1:15740` 两条 TCP（若网关不同，先用手机网络信息确认相机网关；Z‑Sync 记录为 `192.168.1.1`）。
4. command 通道发 `InitCommandRequest`，读 `InitCommandAck`；event 通道发 `InitEventRequest`，读 `InitEventAck`；**在发命令前启动 event reader**。
5. command 通道发 `OpenSession`（operation `0x1002`，transaction 0，参数 `[1]`），读 `0x2001`。
6. 发 `GetDeviceInfo`（`0x1001`），**至少打印返回的 camera name / serial / firmware 字段**（解析不了就存 hex，但先看到 `Z 30` 字样）。

**Day 1 通过**：终端/日志里看到 `InitCommandAck`、`InitEventAck`、`OpenSession OK`、`GetDeviceInfo` 有响应；两次连续成功。

### Day 2（约 6 小时）：目录

1. `GetStorageIDs (0x1004)` → 取一个 storageID。
2. `GetObjectHandles (0x1007)`：参数 `[storageID, 0, 0xFFFFFFFF]`；打印 count，确认不是空。
3. 取前 20 个 handle，对每个 `GetObjectInfo (0x1008)`：先只解析/打印文件名、大小、格式码、拍摄时间；如果解析失败，先把数据集 hex 存下来对照公开文档/Z‑Sync 的字段定义。
4. 处理超时（command 10–30 s）、短读/粘包、错误 ResponseCode；把失败打印清楚。
5. **可选的快速确认**：`GetThumb (0x100A)` 对某个 JPEG handle 取缩略图，打印返回长度与 JPEG magic `FF D8`。

**Day 2 通过**：拿到 ≥20 个目录条目的真实信息，至少一个 JPEG 的 handle 可以进入 Day 3。

### Day 3（约 6 小时）：第一张缩略图 + 最小错误恢复

1. 对 JPEG handle 调 `GetThumb`，把数据交给 `BitmapFactory.decodeByteArray`，在调试页显示第一张缩略图。
2. 如果失败：换一张确定有缩略图的 JPEG；确认 handle 来自当前会话；检查数据阶段长度与是否把 `type 10/12` 的 payload 偏移处理对。仍不行就回退 `GetPartialObject` 取原图（仅 G0 兜底）。
3. 实现最基本的“关 socket → 重开 → OpenSession”重试（先不追求优雅）——验证 10 次冷连接是否稳定。
4. 记录：首次会话到首张缩略图的耗时；两次失败的原因。

**Day 3 通过**：屏幕上出现第一张 Z 30 照片缩略图；10 次冷连接（系统 Wi‑Fi 下）≥9 次成功。

### Day 4（约 6–7 小时）：应用内加入相机 Wi‑Fi（真正的 v1 入口）

1. 改走 `WifiNetworkSpecifier`：`setSsid(ssid).setWpa2Passphrase(password)`；`NetworkRequest` **移除 INTERNET 能力**；`requestNetwork` 等待 `onAvailable(Network)`。
2. **两条 socket 都用 `network.getSocketFactory().createSocket(...)`**；**不要** `bindProcessToNetwork`。
3. 保留 `NetworkCallback`，直到你主动结束；PTP 报错先别释放网络。确认系统权限弹窗/拒绝流程。
4. 用应用内加入重复“10 次冷连接”；记录成功数与耗时（不含系统弹窗停留）。
5. 做一次“关闭相机 Wi‑Fi 热点 → 恢复”的实验，确认你能检测并重连；记录耗时。空闲 10 分钟一次，观察相机是否休眠、热点是否关闭。

**Day 4 通过**：应用内入网 → 握手 → 列表 → 缩略图完整跑通；10 次冷连接 ≥9 次成功；知道 10 分钟空闲会发生什么。

### Day 5（约 4–5 小时）：复测 + 决定性判断

1. 重复 10 次冷连接，记录 P50 / P95；读一下 [7.1 G0 门槛](NikonLink-设计文档-v0.2.md#sec-7-1) 并填写下表。
2. 清理/提交代码：至少能 `git commit`（如果不使用 git，打包一个 zip）；写一段 10 行的结论。
3. 判断：**G0 过 → 进入 G1**（下载 1 张 JPEG、`.part`、校验、MediaStore）；**没过 → 不写 UI**，先按第 4 节排查，最多再给 2–3 个工作日。

## 3. 验收记录模板

| 日期 | 尝试 | 入网方式（系统/应用内） | 到 TCP 时间 | 到 OpenSession | 到缩略图 | 结果/错误 | 备注 |
|---|---|---|---|---|---|---|---|
|  | 1 |  |  |  |  |  |  |
|  | 2 |  |  |  |  |  |  |
|  | 3 |  |  |  |  |  |  |
| … | … | … | … | … | … | … | … |

**G0 通过线（建议；见设计文档 7.1）**

- [ ] 应用内加入 Wi‑Fi → PTP 握手 → OpenSession → 列目录 → 第一张缩略图，完整跑通。
- [ ] 10 次冷连接 ≥9 次成功；冷启动到目录首屏可交互 **P50 ≤10 秒 / P95 ≤20 秒**（不含系统弹窗停留）。
- [ ] Wi‑Fi 已入网到 OpenSession 完成 **P50 ≤3 秒 / P95 ≤6 秒**；首张缩略图 ≤3 秒。
- [ ] 连续 10 分钟空闲不假死；相机不卡死、不自动关热点（或你知道如何应对）。
- [ ] 你知道第 4 项的一个失败样本长什么样（例如关热点/相机休眠），并能把它写进日志。

> 如果第 5 个工作日仍拿不到第一张缩略图：**先不要写正式 UI**。把失败点写清楚（哪一步、什么 ResponseCode、Wi‑Fi 还是 PTP），再看第 4 节。若 2–3 个额外工作日仍无法跨过，考虑先用 Z‑Sync/NX MobileAir 组合，或把项目当学习实验继续，不必觉得失败。

## 4. 卡住时的排查顺序

1. **连不上相机热点**：相机 Wi‑Fi 是否仍处于“建立 Wi‑Fi 连接”画面？手机是否支持 2.4 GHz？先忘记旧网络再连；确认没开 VPN；相机是否已因待机休眠（c3 调长）。
2. **已连热点但 TCP 连不上**：确认手机得到的网关（通常是 `192.168.1.1`）；确认端口 `15740`；此时先手动系统 Wi‑Fi 验证，避免 `WifiNetworkSpecifier` 干扰；抓包确认 SYN 是否发出/有响应。
3. **TCP 通但握手失败**：核对帧头是否含自身 8 字节（`length` 包含 header）；是否小端；InitiatorName 是否 UTF‑16LE 且以 NUL 结尾；协议版本是否 `0x00010000`；先收 `InitCommandAck` 再开 event 通道。
4. **OpenSession 失败**：确认 transaction=0、参数 `[1]`、DataPhaseInfo=1；若返回“session already open”，关 socket 重来；确认 event channel 已建立。
5. **GetObjectHandles 为空**：先 `GetStorageIDs`，用真实 storageID；参数 `[storageID, 0, 0xFFFFFFFF]`；检查是否还有第二个存储；确认返回是 data-in，而不是直接 type 7 错误。
6. **GetThumb 失败**：换一张 JPEG；确认 handle 未过期；先取 `GetObjectInfo` 看格式；若缩略图不可用，回到 `GetPartialObject`（1 MiB）取原图作为 G0 最后手段。
7. **只有应用内加入不稳定**：先退回系统 Wi‑Fi 手动加入（v0.2 已接受引导式连接），把 `WifiNetworkSpecifier` 作为 Day 4 的增强项单独攻克；不要在 G0 因网络封装卡死。
8. **相机莫名重启/卡死**：停止测试，关相机重开；不要频繁发 `SetDevicePropValue` 或录像命令（G0 不需要）。记录固件/现象。

## 5. 参考：G0 会用到的协议顺序（实现前对照 research/protocol.md）

```
[Wi‑Fi] 手机加入 Z 30 热点（SSID/密码）
[TCP]   建立 command 连接  →  InitCommandRequest(type 1) → InitCommandAck(type 2)
[TCP]   建立 event 连接    →  InitEventRequest(type 3)   → InitEventAck(type 4)
[CMD]   OpenSession        →  0x1002, tx=0, [1]           → 0x2001
[CMD]   GetDeviceInfo      →  0x1001                      → data-in → 0x2001
[CMD]   GetStorageIDs      →  0x1004                      → data-in → 0x2001
[CMD]   GetObjectHandles   →  0x1007 [storageID,0,0xFFFFFFFF] → data-in → 0x2001
[CMD]   GetObjectInfo      →  0x1008 [handle]             → data-in → 0x2001
[CMD]   GetThumb           →  0x100A [handle]             → data-in (JPEG) → 0x2001
```

- 帧：小端 `[u32 length][u32 type][payload]`；length 含 8 字节头。
- command 通道一次只发一个事务；event 通道持续读；Probe 13/14 可先只记录、按需回复 type 14。
- 更细的字段偏移、data-out、异常码与实测注意点，以 [research/protocol.md](../research/protocol.md) 和公开 CIPA DC‑005 标准为准；不要只凭任何二手代码里的“magic number”。
- 客户端使用自己的随机 16 字节 GUID 与名称；不读取/反推 SnapBridge DeviceID。

## 6. G0 结束后的第一个决定

- **通过**：进入 G1——只下载一张 JPEG 到 `.part` → 校验长度/SHA → 存 App 目录 → 写 MediaStore；然后再做 20–50 张与断网续传。
- **没通过**：不要开始 Compose 大 UI。带着记录找问题；或直接改用现成工具（Z‑Sync + SnapBridge / NX MobileAir）。你已确认：**G2 的录像/触摸对焦失败不算失败**；只有取景/拍照/基本曝光失败才需要退路。
