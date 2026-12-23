# NikonLink G0 · Android 调试骨架

配套 [设计文档 v0.2](../docs/NikonLink-设计文档-v0.2.md) 与 [G0 执行计划](../docs/NikonLink-Phase0-G0执行计划.md)。

这是 **G0 专用** 的最小可运行工程，只验证一件事：

> 手机加入 Z 30 的 Wi‑Fi 热点 → 两条 TCP 到 `15740` → Init 握手 → OpenSession → GetDeviceInfo / GetStorageIDs / GetObjectHandles / GetObjectInfo / GetThumb → 屏幕显示第一张缩略图。

**不包含**：正式 Compose UI、正式设计系统、前台服务、完整重连、录像、BLE、iOS。调试页已串起 G0 → G1（下载/续传/去重）→ G2 遥控探针（取景/拍照/EV）；仍是最朴素的 Android View，不引入 Compose/AndroidX。

## 在 Android Studio 里打开（推荐）

1. **File → Open**，选择本仓库的 **`android/` 目录**（不是仓库根目录 `NikonLink/`）。等 Gradle Sync 完成。
2. 需要较新的 Android Studio（支持 AGP 8.6.1，建议 2024.2 Ladybug 或更新）。Gradle 用本项目自带的 wrapper（8.9）；Gradle JDK 在 `Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK` 选 **Embedded JDK 21**（或任意 JDK 17+）。
3. SDK 路径已写在 `android/local.properties`（`/Users/liubinshan/Library/Android/sdk`）。若 Android Studio 提示找不到 SDK：`Settings → Languages & Frameworks → Android SDK` 指向同一目录，并确保装了 **Android 15 (API 35)** 平台。
4. Sync 后顶部设备栏选中已连接的手机，Run Configuration 选 **`app`**（没有的话：`Add Configuration → Android App`，Module 选 `app`，Launch 选 `Default Activity`），点 **Run**。
   - 若之前装过命令行版的 `com.nikonlink.g0`，Android Studio 这次会用本机 debug keystore 重新签名，可能提示 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`；先 `adb uninstall com.nikonlink.g0` 再 Run 即可。
   - 小米提示 `INSTALL_FAILED_USER_RESTRICTED`：在手机开发者选项/安全设置里允许“USB 安装 / 通过 USB 安装应用”，解锁屏幕并点手机上的安装确认。
5. **跑测试**：在 Project 视图里展开 `app/src/test/java/com/nikonlink/g0/ptp/`，打开测试类点类名旁的绿色 ▶；或打开 Gradle 工具窗 → `app → Tasks → verification → testDebugUnitTest`。
   - 应有 **17 个测试通过**（6 帧 + 5 数据集 + 6 回环伪相机）。
   - HTML 报告生成在 `app/build/reports/tests/testDebugUnitTest/index.html`。
6. 调试协议时：在 `PtpIpClient` 里打断点，看 `InitCommandAck` 的 payload 解码、`readOperationResult` 的 data 阶段；**Logcat** 过滤 tag **`NikonLinkG0`** 可看同一份日志，也可以直接在调试页长按复制。

> 提示：`android/local.properties`、`.gradle/`、`app/build/` 都在 `.gitignore` 里，不会被提交；Android Studio 会自己重建 `.idea/`。

## 快速开始

环境：JDK 17+（已在 JDK 21 上验证）、Android SDK Platform 35、Build Tools 34.0.0 或更高；**Android 12（API 31）以上真机**。

```bash
cd android
./gradlew :app:testDebugUnitTest     # 17 个 JVM 测试；含回环伪相机端到端测试
./gradlew :app:assembleDebug         # 产出 app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

- 如果 `ANDROID_HOME` 未设置，在 `android/local.properties` 写 `sdk.dir=...`（该文件不提交）。
- 小米/部分国产 ROM 若提示 `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`：在手机上允许“USB 安装/通过 USB 安装应用”，并确认屏幕上的安装弹窗（手机锁屏时收不到确认）。也可以直接把 APK 发到手机点击安装。
- **v0.13 起应用显示名 = 回片**（项目代号仍 NikonLink；包名 `com.nikonlink.g0` 与数据路径不变）。新自适应图标见 [UI-v0.13 更名回片与图标](../docs/poc/UI-v0.13-更名回片与图标.md)。
- **v0.14 按设计稿 01–06 重做正式 UI**（连接引导 / 首页 / 选片 / 遥控 / 传输 / 收件箱；底部三 Tab）；详见 [UI-v0.14 按示意图重做正式UI](../docs/poc/UI-v0.14-按示意图重做正式UI.md)。
- **v0.15 首轮截图修整**：底部 Tab 文字居中、`本次 N 项` 改持久 batch 起点（修复 30 张只显示 25 的 120 s 截断 bug）、设备卡镜头环内收；详见 [UI-v0.15 截图对照与修整](../docs/poc/UI-v0.15-截图对照与修整.md)。
- **v0.16 曝光模式属性修正**：0x500A 是 FocusMode（Z 30 返回 0x8012），曝光程序应读 **0x500E ExposureProgramMode**；详见 [UI-v0.16 曝光模式属性修正](../docs/poc/UI-v0.16-曝光模式属性修正.md)。
- **v0.17 引导页出口**：引导页右上 `设置/调试`、底部 `查看连接帮助 · 调试页 → · 退出 App`、显示当前 host 目标；设置页顶部也加 `调试页 →`；详见 [UI-v0.17 引导页出口与调试入口](../docs/poc/UI-v0.17-引导页出口与调试入口.md)。
- **v0.18 同路由器 STA 正式入口**：路由模式基准 4MiB 2.65 最佳（GetObject 2.47 更慢）；持久化 `mode/sta_host`，引导页 `相机热点 / 同路由器` 切换，首页“同路由器连接”标识；详见 [UI-v0.18 同路由器 STA 正式入口](../docs/poc/UI-v0.18-同路由器STA正式入口.md)。
- **v0.19 相机 IP 网段校验**：同路由器弹窗显示手机 IP、校验前三位一致、拒绝跨网段输入并重开弹窗；`192.168.013.128` 规范为 `192.168.31.128`；详见 [UI-v0.19 相机IP网段校验](../docs/poc/UI-v0.19-相机IP网段校验.md)。
- 仓库里的 [android/artifacts/NikonLink-G0-debug.apk](artifacts/NikonLink-G0-debug.apk) 是本次构建的 APK，可直接侧载试用（debug 签名；换机/重建后签名不同需先卸载）。SHA‑256：`e4897c153ee6e3976b2daf8853612c969f2658996fb5ae68944823264af98455`。
- 本工程 `compileSdk/targetSdk = 35`（本机 SDK 可用版本）；正式版再按设计升到 target 36。

### 实机步骤

1. 相机：Z 30 C 1.20 → 开 `Wi‑Fi 连接`（记下 SSID/密码）→ `c3` 电源关闭延迟调 10 分钟 → 先退出 SnapBridge。
2. 装 APK，打开 **NikonLink G0**。
3. **路径 A（先跑这个）**：手机系统设置里手动连上相机热点 → 回 App → 点 **① 连接：系统 Wi‑Fi 已连好相机**。
   - 默认 host `192.168.1.1`、port `15740`；如果相机网关不同，在页面上改。
4. **路径 B（应用内加入）**：填 SSID/密码 → 点 **② 应用内加入相机 Wi‑Fi 并连接** → 系统弹确认 → 允许。
5. 看到连接成功（日志里出现 `OpenSession OK`、相机型号）后，点 **③ 列目录 + 第一张缩略图**。
6. **G0 会话内复测（不断开）**：
   - 先通过 **① 或 ②** 连上相机并点③拿到缩略图；**保持连接，不要点断开**。
   - 点 **④ G0 会话内复测 10 次（先连接；不断开）**。它复用当前 PTP + Wi‑Fi 会话，每轮做 `GetDeviceInfo → 目录递归 → 首张缩略图`；不关闭 TCP，不释放 Wi‑Fi，因此不会触发“断开后相机关热点”。约 10 秒。
   - 日志汇总：成功 n/10；每轮 `DeviceInfo+首图` P50/P95；`目录+首图` P50/P95；会话保持连接。
   - **为什么不是 10 次冷连接**：两次真机复测都证明 **Z 30 在 PTP 断开后就会关闭 Wi‑Fi 热点**——2026-12-21 路径 A 第 2 次 TCP 超时、第 3 次起 `network 115 EPERM`；2026-12-22 应用内 Wi‑Fi 租约下第 1 轮成功（OpenSession 107 ms、首图 344 ms），关闭后第 2 次 TCP 超时、约 6 秒后 `onLost`。即使 App 持有 `WifiNetworkSpecifier` 租约也一样。**冷连接需要相机重新开 Wi‑Fi**，无法自动连续做。
   - 已有的冷连接成功样本（OpenSession）：**107 / 127 / 150 / 153 ms**（4 次手工连接）；如需更多可以每次让相机重新开 Wi‑Fi 后手工点①。自动复测提供的是“会话内重复读取”的稳定性数据。
7. **10 分钟空闲**：保持刚才的连接、停在调试页 10 分钟（建议插电），**不要断开**；新版会在连接期间**持续保持屏幕常亮**，并每 **30 秒**发一次 `GetDeviceInfo` 保活（日志里会看到 `keepalive OK（30 s GetDeviceInfo）`）。10 分钟后再点③看是否仍有缩略图、有无 event 断线。把日志和结果记到 [G0 执行计划](../docs/NikonLink-Phase0-G0执行计划.md) 的验收表。
   - 2026-12-22 14:18 的首次 10 分钟测试在约 3 分 26 秒出现 `event reader EOF`（当时没有持续亮屏、也没有心跳）。
   - **2026-12-22 14:28–14:38 复测：20/20 次心跳 OK，持续到连接后 10 分 01 秒，无 EOF/onLost**；14:40:17 与 14:40:44 两次③成功。**G0 通过**。
8. **G1 首版（下载第一张 JPEG）**：保持连接（已点③）→ 点 **⑤ G1：下载第一张 JPEG → 校验 → 相册**。
   - 目标：第一张 JPEG `DSC_0001.JPG`，7,284,271 bytes；用 `GetPartialObject(0x101B)` 按 **1 MiB** 分块（7 块：6×1,048,576 + 992,815）。
   - 日志：`GetPartialObject #n：offset=… / 7284271` → `G1 下载完成：… bytes，用时 … ms，平均 … MiB/s` → `G1 SHA-256：…` → `G1 JPEG 检查：magic=OK，EOI=OK，解码尺寸=5568x3712` → `G1 已写入系统相册：content://…（Pictures/NikonLink/DSC_0001.JPG）`。
   - **2026-12-22 14:52 真机首跑成功**：`DSC_0001.JPG` 7,284,271 bytes，7 块（6×1,048,576 + 992,815），4,403 ms，**1.58 MiB/s**；SHA‑256 `36b0ad93…`；JPEG magic/EOI + 5568×3712 检查通过；已写入 `Pictures/NikonLink/DSC_0001.JPG`（MediaStore `content://media/external/images/media/1000000436`）；adb pull 后独立重算 SHA 一致，EXIF 显示 NIKON Z 30 / Ver.01.20。
   - 吞吐 1.58 MiB/s（≈1.65 MB/s）低于设计目标 ≥2.0 MB/s，但高于 <1.0 MB/s 的 No-Go 线；可后续试 2–4 MiB 块。
   - 完整记录见 [G1-2026-12-22-首张JPEG下载.md](../docs/poc/G1-2026-12-22-首张JPEG下载.md)。
9. **G1b：`.part` 断点续传测试**（2026-12-22 新加，待真机验证）：
   - 先保持连接（点③后即可；不要断开）。可选勾选 **“用 2 MiB 块（吞吐试验；默认 1 MiB）”**。
   - 点 **⑥ G1 中断测试：下 2 块后停** → 日志出现 `G1 新任务…`、两次 `G1 分块：offset=…`，然后 `G1 中断测试：… 现在点⑤从 .part 续传`。此时没有校验、没有写相册；`.part` 为 2,097,152 bytes（勾 2 MiB 则 4,194,304）。
   - 直接点 **⑤** → 日志会先出现 `G1 发现 .part：… 已保存 2097152 bytes`，再出现 `G1 续传：从 offset=2097152 开始`；只下载剩余块，最后 SHA 仍应为 `36b0ad93…`，并写入相册，随后 `G1 已清理 .part 与状态文件`。
   - **杀进程恢复**：⑥ 后强制停止 App（相机会因 PTP 断开而关 Wi‑Fi）→ 在相机上重开 Wi‑Fi → ①/② 重连 → 点⑤；App 启动时会打印 `发现未完成的 G1 下载…`，从 `.part` 的长度继续。
   - **⑦ 重置 G1 临时文件**：删除 `.part` 和状态文件；要重来或 `.part` 损坏时使用。
   - **2026-12-22 15:10 真机通过**：1 MiB 全量 4,003 ms / 1.74 MiB/s；⑥→⑤（1 MiB 块）从 offset 2,097,152 续传 5 块、2,609 ms、1.90 MiB/s、SHA 仍 `36b0ad93…`；再测 2 MiB 块：⑥ 停 4,194,304，⑤ 续 2 块、2,100 ms、1.40 MiB/s、SHA 一致。两次续传均写入相册并成功清理 `.part`/状态。
   - 当轮发现（后由 G1c 解决）：成功下载/续传各写一张相册 → 曾有 4 个同名副本（MediaStore 自动改名）；现在去重账本已挡住新增。
   - 杀进程恢复在本轮之后已真机通过（见 G1c 结果）。
   - 2 MiB 块没有更快（1.40 MiB/s），建议保持默认 1 MiB。
10. **G1c 去重账本（2026-12-22 真机通过）**：
   - 先手动删掉相册旧测试图，让相册从干净状态开始；账本为空时第一次⑤正常下载并记账。
   - 连接并点③ → 点⑤ 一次：下载并写入相册，日志多出 `G1 已记入去重账本：obj=689504257/7284271 + SHA‑256`。
   - **再点一次⑤**：扫描到同一对象后直接命中账本：`G1 去重：对象已在导入账本…跳过下载与相册写入（0 重复）`；**不应出现 `0x101B` 下载**，相册不新增文件。
   - 若同一内容经不同对象出现，会在校验 SHA 后命中 `sha:` 账本并跳过相册写入（下载已发生）。
   - **⑧ 清空导入去重账本**：删掉账本（测试用）；再点⑤会重新下载并写相册（先删相册旧图，避免重复）。
   - 账本与 `.part`/状态都在 `filesDir`；状态只在成功入库后才写入账本。
   - **2026-12-22 15:17 真机通过**：首次⑤写入 `…1000000534` 并记账；第二次⑤命中对象账本，无 `0x101B`、相册不增加；⑧ 清账本成功。
   - **跨进程续传通过（15:18–15:19）**：⑥ 停 2 块 → 进程结束 → 重启后日志 `发现未完成的 G1 下载… .part 已保存 2097152 / 7284271 bytes` → 重连 → ⑤ 从 `offset=2097152` 续 5 块（3,598 ms / 1.37 MiB/s）→ SHA 仍 `36b0ad93…` → 写相册 `…1000000536`。adb 确认相册只剩 1 个 `DSC_0001.JPG`。
11. **G1d 浏览 / 收新片队列（2026-12-22 真机通过；含 G1e/G1f 扩展）**：
   - 脚本只做 JPEG；NEF/视频后续。详见 [G1d 记录](../docs/poc/G1d-2026-12-22-收新片队列.md)。
   - 连接后点 **`G1d 浏览最新 30 张 JPEG`**：列出 100NZ_30 最新 30 张 JPEG（倒序），标 `[新片]` / `[已导入]`。当前应是 G2 连拍新增的 DSC_0313–DSC_0342，共 30 张 `[新片]`（179.0 MiB）。
   - 点 **`G1d 收新片：最新 30 张未导入 JPEG`**：建持久队列（`g1d_queue.tsv` + index），独立 `.part`/状态；顺序下载 30 张（1 MiB 块；勾选 2 MiB 则 2 MiB）；每张 SHA/JPEG 校验 → MediaStore → 账本 → 下一张。约 2–3 分钟。
   - 失败/杀进程：队列与 `.part` 保留，重开 App 有提示；重连后再点同一按钮 → **`G1d 续用未完成队列…`** → **`G1d 续传 … 已保存 N / total bytes`**。
   - 完成后：`G1d 收新片完成：实际下载 30 张…本次网络 187676489 bytes…P50/P90`；G1d 浏览全部 `[已导入]`；账本 1→31。
   - **G1d 已真机通过（16:40–16:44）**：浏览确认 30 张 [新片]（179.2 MiB）；下载 1–16 张后**用户主动关闭相机 Wi‑Fi 测试续传**（PTP EOF，不是 MIUI 自动切网）；手动重连后队列从 16/30 续上并完成 14 张；30/30 成功，相册 31 个 JPG、账本 31 条、无重复；单张 P50 3201/P90 3336 ms，平均 ~1.91 MiB/s。失败点在 `.part=0`，仅验证队列级续传；文件内偏移续传 G1b 已证。**无需关闭 WLAN 助理。**
   - **自动重连已真机通过（16:56）**：`G1d 收新片 3 张` 第 2 张 DSC_0307 下到 1,048,576 bytes 时关相机 Wi‑Fi → EOF → 自动等待/尝试 4 次（含一次 EPERM）→ **29.6 s 后自动重连成功** → 自动继续队列（1/3）→ `.part=1048576` 续传 → 下完剩余 2 张；全程无需手动①/点 G1d。文件内偏移续传也随之真机通过。最终相册 37 个 JPG / 238,360,335 bytes、账本 37 条、临时文件清空。路径 B 仍手动。
   - **完成后不要再点收新片**（会继续收更老的未导入 JPEG）；`G1d 清空队列 / .part` 只清队列，保留账本与相册。
   - **G1e 真机通过（17:09–17:24）**：统计 JPEG 302 / NEF 57 / VIDEO 0；`G1d 收 NEF 2 张` 通过（`files/inbox`，TIFF 头）；随后用户录 `DSC_0343.MOV` 186,384,431 bytes，`G1d 收视频 1 个` 通过（Movies，ftyp 头，1.47 MiB/s）；`G1 门槛混合队列` 27 项（1 JPEG + 26 NEF）/603,958,948 bytes 完成；**最终账本 67 项 / 1,075,727,360 bytes（1.0018 GiB），≥50 项且 ≥1 GiB：是**。adb：相册 38 JPG / 249,413,584 + inbox 28 NEF / 639,929,345 + Movies 1 MOV / 186,384,431。NEF P50 12,481 / P95 19,184 ms，平均 1.59 MiB/s。
   - **G1f 真机通过（17:41–17:58，APK `585a4fad…`）**：`DSC_0344.MOV` **1,037,371,428 bytes（989.3 MiB）** → 1/1，990 块，848.5 s（14m09s），1.17 MiB/s；ftyp 通过 → `content://media/external/video/media/1000000576`。**PSS 峰值 148,037 KB（144.6 MiB；起始 107.4 MiB）；<150 MiB：是**。最终 **账本 68 项 / 2,113,098,788 bytes（1.968 GiB）**；adb：相册 38 JPG / 249,413,584 + inbox 28 NEF / 639,929,345 + Movies 2 MOV / 1,223,755,859。旧 DSC_0343 已不在相机卡上，但 Movies 与账本保留；无 0 字节/重复。
   - **G1 主门槛全部达成**（>200 MB 视频、PSS<150 MiB）。剩余环境项：重连 P95 多次采样（目前单次 29.6 s）、锁屏/切后台、当前 APK 的 10min 空闲 10/10 复测、SHA 外部比对。下一步：正式 UI。
12. **G2 遥控探针（2026-12-22 开测：取景已通过；拍照/EV 已修，待重测）**：
   - 相机：镜头装好、SD 卡可写、拨盘 **P 或 A**（S/M 也可；M 时 EV 可能锁定）；`c3` 调长自动关机。连接并点③确认链路。
   - **真机进度**：取景两轮均通过（15:29：首帧 141 ms、18.3 fps；15:40：首帧 202 ms、23.6 fps，640×424、10/10 帧）；**EV 读写通过**（15:40:31，0→333，`← 0x1016 OK` 34 ms，读回 333 一致；枚举 31 档 −5000…5000）。**拍照仍待完成**：`0x9207` ACK 39/54 ms，但 15 s/20 s 内没有对象；第二轮对象在 ACK 后 **52.6 秒**才作为异步 `0x4002 ObjectAdded` 出现（两个 handle），已改 70 s 等待 + 异步 ObjectAdded + `0xFFFF0001` 兜底 + 减少 GetEvent 噪音。
   - **重测 1：取景** → 确认拨盘已在 **P/A/S/M 拍照模式** → `G2 取景 10 帧`。若仍报 `0xA004`，确认模式/是否在回放；测完 `G2 停止取景`。
   - **EV 已通过**：`G2 读 EV` 会打印 31 个枚举 raw 值；`G2 EV +1 步` 已见 `← 0x1016 OK（34 ms）` 和读回 333 一致。当前相机 EV 停在 +0.33 EV，可点 `−1 步` 复位；请对照相机屏幕确认显示 +0.3 EV。
   - **第三轮结果（15:47）**：拍照前 `100NZ_30` 已是 **306 项**（上一轮 304）→ 第二轮确实有 2 个新对象落卡；但第三轮 `0x9207 [0xffffffff,1]` ACK 586 ms 后 70 s 内无任何 `ObjectAdded`/卡目录变化，`0xFFFF0001` 一直 `0x2009`。SDRAM 路径不稳定，改默认写卡。
   - **新版拍照（默认写卡 target=0）**：`0x9207` 参数 `[af?0xfffffffe:0xffffffff, target]`，**target=1=SDRAM，0=卡**。默认 `[0xffffffff,0]`；界面新增 `G2 拍照用 SDRAM（target=1）` 复选框（**默认不勾 = 写卡**）。
   - **重测顺序**：① 连接 → 点 **`G2 查看末尾 6 个对象`**（GetObjectInfo）确认上一轮新增的 2 个对象（JPEG/NEF）与 306 计数；② 点 **`G2 拍照`**（不勾 SDRAM）→ 最多等 70 秒。期望：`Capture ACK` → 异步 `event: 0x4002 ObjectAdded` 或 `G2 文件夹新句柄` → `G2 新对象：handle=… DSC_…JPG …`（RAW+JPEG 时优先 JPEG）→ `GetObject raw=…` → `G2 拍照成功…` → `filesDir/g2_last_capture.jpg`。
   - 轮询已安静：GetEvent/GetObjectHandles 每次请求不再刷屏，只打印非 `0x4006` 事件与结果。若写卡 target=0 仍失败，再勾 SDRAM 试一次，并告诉我相机屏幕/快门/ISO/是否 RAW+JPEG。
   - **判断**：首帧 ≤2 s、平均 ≥8 fps、Capture ACK ≤500 ms、EV 写回一致均已过；拍照只差“新对象可读”。10 分钟取景稳定性还没测。
   - 注意：拍照结果暂不写相册，只显示并保存到 `filesDir/g2_last_capture.jpg`；录像/触摸对焦/ISO/快门/光圈还没做。取景中不要点⑤/⑥等批量操作。
   - **2026-12-22 15:53 写卡拍照通过（单次）**：`0x9207 [0xffffffff, 0]` → ACK 36 ms；约 726 ms 后异步 `0x4002 ObjectAdded`（JPG 689504568 / NEF 152633656）；选 **DSC_0312.JPG**（5,895,264 bytes，5568×3712）→ `GetObject 0x1009` 4,345 ms → 存 `filesDir/g2_last_capture.jpg`；ACK→对象可读 1.05 s。adb 拉出独立校验：NIKON Z 30 / Ver.01.20 / 5568×3712，SHA‑256 `259b819e…`。**相机是 RAW+JPEG（每拍 2 个对象）**，代码优先取 JPEG。`0xFFFF0001` 在 Z 30 上不可用（0x2009）；target=1 的 SDRAM 路径不稳定，默认已改为 **target=0 写卡**。
   - **G2 基本项全部通过（2026-12-22 16:31）**：取景 10 分钟稳定（11,810 帧 / 19.7 fps / 0 冻结）；基本曝光 EV/ISO/快门/光圈全部写回读；30 次连拍 30/30，ACK P50 41/P95 173/max 275 ms，按原始事件重算新 JPEG 时延 P50 713/P95 799/max 838 ms。逐张归属 bug（重复 0313/0334）已修：seen 单调只增 + 完整性校验；下一版 APK 含修复。
13. **G2 门槛补测（2026-12-22 新加，待真机）**：
   - **`G2 取景稳定性 10 分钟`**：**先设 Z30 菜单「自定义设定菜单 → c3 电源关闭延迟 → 待机定时器 → 无限制」**（已确认上一轮约 65 s 时相机屏幕熄灭 → 自动退出取景 → `0x9203` 返回 `0xA00B NotLiveView`）；Z30 的 c3 没有单独的 Live view 子项（那是其他机型）。也可检查「设定菜单 → 省电（照片模式）」。连接 + 拨盘 P/A/S/M → 点按钮 → 期间不要操作，等 600 s。安静取帧，每 30 s 报一次成功帧数/近 30s fps/失败/>3s 冻结/最长帧间隔；结束打印汇总并 `EndLiveView`。
   - **第五轮稳定性结果（15:59–16:09，未通过）**：前 60 s 正常（30 s 672 帧 22.6 fps；60 s 1379 帧 23.5 fps；最长间隔 156 ms）；约 65 s 起 `0x9203` 返回 **`0xA00B`（Nikon NotLiveView）**；`EndLiveView` OK，`StartLiveView` 返回 `0xA004`；之后到 600 s 一直 `0xA00B`、2,210 次失败；平均 2.5 fps、1 次 >3s 冻结。`GetDeviceInfo` keepalive 始终 OK。→ 极可能是 Live view 显示器关闭延迟自动退出取景；**下一版在 `0xA00B` 时标记取景已结束，并每 5 s 重试 `StartLiveView` 恢复**。
   - **曝光已通过（15:58–15:59）**：ISO 400→500（28 档枚举），快门 0.0100→0.0125→0.0166 s（52 档枚举），光圈 f/1.7→f/1.8（P 档 getSet=0；A 档 getSet=1 后成功）；全部 `0x1016 OK` 并读回一致。EV 也已通过。**基本曝光门槛满足**。
   - `G2 读曝光属性` 仍可查看描述符：ISO `0x500F` UINT16 28 档（100…51200）；快门 `0x500D` UINT32 52 档（raw=秒×10000）；光圈 `0x5007` UINT16 21 档（f/1.7…f/16，P 档只读、A 档可写）。
   - 注意：这些按钮与 G2 拍照共用同一会话；取景稳定性期间 `busy`，其他按钮禁用。曝光属性写入前请确认相机允许该参数（`getSet=1`），只读时日志会提示切模式。
14. **G2 最后一项：30 次连拍（2026-12-22 新加，待真机）**：
   - **`G2 连拍 30 次`** 按钮：写卡 `0x9207 [0xffffffff,0]`；每张最多等 20 s 新 JPEG；测 **成功率、ACK P50/P95、ACK→新 JPEG 可读 P50/P95**；会新增 30 对 JPG+NEF（约 0.9 GB），请确认存储卡空间。
   - 开始后约 1–2 分钟；任一张 20 s 没新 JPEG 会记失败并提前结束（30 次要 30/30 才 ≥98%）。最后一张会 `GetObject` 取回并更新 `g2_last_capture.jpg`。
   - 判定：成功率≥98%、ACK ≤500 ms、新 JPEG ≤3 s。结果日志会打印 P50/P95/max 与超线次数。
   - **首轮结果（16:31，30/30 成功）**：ACK P50 41/P95 173/max 275 ms；30 个 JPG + 30 个 NEF 句柄；但逐张归属有 bug（第 2 次重复 DSC_0313、第 23 次重复 DSC_0334；漏报 0331/0335）→ 修复 seen；**按原始 `0x4002` 事件时间重算新 JPEG P50 713/P95 799/max 838 ms**，全部 <3 s。**G2 基本项通过**（若想拿修复后的干净汇总可选再跑一次；非必须）。
   - 详细记录见 [G2-2026-12-22-遥控探针.md](../docs/poc/G2-2026-12-22-遥控探针.md)。

### 期望日志（成功时大致长这样）

```
[client] 打开 command TCP：192.168.1.1:15740（系统当前 Wi‑Fi 网络）
[client] InitCommandAck：connectionNumber=1，cameraName="NIKON Z 30"，payload=...
[client] InitEventAck OK；event reader 已启动
[client] → 0x1002 OpenSession
[client] ← 0x1002 OK（… ms，data=无）
[client] OpenSession OK（transaction=0）
[client] 相机：NIKON CORPORATION NIKON Z 30 / 固件 C 1.20 / 序列号 …
[client] → 0x1004 GetStorageIDs
...
[client] GetObjectHandles：N 项；取前 24 项尝试
[client]   handle=… DSC_0001.JPG JPEG img=… size=… thumb=…
[client] GetThumb OK：…，… bytes，JPEG magic 存在
[client] 第一张缩略图：DSC_0001.JPG W×H
```

全部原始日志都可以在调试页长按选择复制。

## 代码结构

```
android/
  app/src/main/java/com/nikonlink/g0/
    MainActivity.kt              # 单页调试 UI：手动/应用内加入 Wi‑Fi、连接、列目录、缩略图、日志
    ptp/
      PtpIpFrame.kt              # PTP/IP 帧 [u32 length][u32 type][payload]，小端；含边界检查
      PtpDataset.kt              # ISO 15740 DeviceInfo / ObjectInfo / StorageIDs / ObjectHandles 解析
      PtpIpClient.kt             # command+event 双 TCP、Init 握手、OpenSession、Get* 读路径、Probe 回复
  app/src/test/java/com/nikonlink/g0/ptp/
    PtpIpFrameTest.kt            # 6 个帧编解码/边界/截断测试
    PtpDatasetTest.kt            # 4 个数据集/字符串测试
    PtpIpClientTest.kt           # 6 个真实 TCP 回环 + 伪相机端到端测试
    TestDatasets.kt              # 测试用数据集构造
```

### 已实现的协议细节

- 双 TCP（`15740`）：command 通道串行事务；event 通道常读并回复 `ProbeRequest(13)` → `ProbeResponse(14)`。
- `InitCommandRequest(1)`：16 字节随机 GUID + `NikonLink G0`（UTF‑16LE + NUL）+ 协议版本 `0x00010000`。
- `InitCommandAck(2)`：`connectionNumber` 在 payload offset 0（帧 offset 8），cameraName 从 payload offset 20（帧 offset 28）按 UTF‑16LE 解码；若解出为空，会再尝试 offset 4 并保留 raw payload 日志。
- `InitEventRequest(3)` → `InitEventAck(4)`；`OpenSession(0x1002)`：transaction 0、参数 `[1]`、DataPhaseInfo=1。
- data-in：`OperationRequest(6)` → `StartData(9)`（TotalLength）→ `Data(10)` / `EndData(12)` → `OperationResponse(7)`。
- 只读操作：`0x1001 GetDeviceInfo`、`0x1004 GetStorageIDs`、`0x1007 GetObjectHandles`、`0x1008 GetObjectInfo`、`0x100A GetThumb`。
- **目录递归**：真机实测 Z 30 的 `GetObjectHandles(storage, 0, 0xFFFFFFFF)` 只返回根下的 `DCIM` 文件夹；现在会识别 Association（`0x3001`）并继续 `GetObjectHandles(storage, 0, folderHandle)` 展开（如 `DCIM → 100NIKON → JPEG`），最多检查 60 个非文件夹对象后尝试缩略图。
- 不使用 SnapBridge 身份；不修改相机；不实现删除/格式化。

### 已做的验证

```text
:app:testDebugUnitTest  BUILD SUCCESSFUL
  PtpIpFrameTest     6 tests
  PtpDatasetTest     4 tests
  PtpIpClientTest    6 tests  （真实 ServerSocket 回环：握手、OpenSession、GetDeviceInfo、
                                读目录、对象信息、缩略图、Probe 回复、跳过无缩略图对象、
                                2.5 MB / 1 MiB 分块 GetPartialObject 下载、任意 offset 读取、
                                取景帧（含 vendor 头剥离）/拍照/文件夹 handles、
                                GetEvent 0xC101 SDRAM handle + GetObject）
:app:assembleDebug      BUILD SUCCESSFUL   → app-debug.apk（~2.3 MB）
```

**G0 已通过（2026-12-22）**：功能链路、10/10 会话内复测、20/20 心跳维持 10 分钟、空闲后③两次成功；冷连接 4 次手工样本 107–153 ms。**10 次自动冷连接不可行**——Z 30 在 PTP 断开后关闭 Wi‑Fi 热点（路径 A 和应用内租约均验证）；G0 门槛据此调整。下一阶段：G1（`GetPartialObject` 下载、校验、相册）。

**真机 G0 第一轮（2026-12-21 23:34，小米 M2012K11AC / Android 13，Z 30 固件 V1.20，路径 A）已完成到目录层：**

- 成功：Wi‑Fi 加入（系统 Wi‑Fi）、两条 TCP、`InitCommandAck`（cameraName=`Z_30_8315098`）、`InitEventAck`、`OpenSession`、`GetDeviceInfo`（531 B，95 个 operations，含 `GetPartialObject`）、`GetStorageIDs`（`[65537]`）。
- 首次失败点：`GetObjectHandles(..., 0xFFFFFFFF)` 只返回 **1 项 `DCIM`（文件夹，0x3001）**；旧代码只看这一层，所以没有缩略图。**已修复为递归文件夹**，并用 `root → DCIM → 100NIKON → JPEG` 的伪相机回环测试覆盖；12 个测试全部通过。
- **第二轮（23:39，递归修复后）：G0 功能链路通过**。`DCIM → 100NZ_30` 下 **304 项**；第一张 `DSC_0001.JPG` 5568×3712，7,284,271 bytes，`thumb=7905`，`GetThumb` 31 ms，UI 显示 160×120；OpenSession 127 ms。
- **2026-12-22 14:10 路径 B 复测**：应用内 Wi‑Fi 租约首次成功（onAvailable），第 1 轮成功（OpenSession 107 ms、首图 344 ms）；关闭 PTP 后第 2 次 TCP 超时，随后 `onLost`。**结论：Z 30 在 PTP 断开后关 Wi‑Fi，即使 App 持有租约也无法避免**；④ 已改为“复用当前会话的 10 轮会话内复测（不断开）”。
- **2026-12-22 14:18 会话内复测：10/10 成功**；每轮 `DeviceInfo+首图` P50 270 ms / P95 296 ms；`目录+首图` P50 230 ms / P95 258 ms。首次 10 分钟空闲在约 3 分 26 秒出现 `event reader EOF`（当时无持续亮屏/心跳）。已加**连接期间持续亮屏** + **30 秒 `GetDeviceInfo` 保活**。
- **2026-12-22 14:28–14:38 空闲复测**：20/20 次 `keepalive OK`，持续到连接后 **10 分 01 秒**，无 EOF/onLost。**10 分钟空闲通过**；14:40:17 与 14:40:44 两次③均成功（160×120）。**G0 通过**。
- 完整环境、结果与关键原始日志：[G0-2026-12-21-真机记录.md](../docs/poc/G0-2026-12-21-真机记录.md)。

如果真机返回的字节与文档假设不同，日志里会保留 raw payload 与错误 ResponseCode，按 G0 计划第 4 节排查。

> 首次用 `adb install` 时被小米的 USB 安装确认拦截（`INSTALL_FAILED_USER_RESTRICTED`）；之后通过 Android Studio Run 安装成功并完成 G0 真机验证。如你遇到同样提示：在手机上允许“USB 安装/通过 USB 安装应用”，解锁并确认弹窗。

## 已知边界 / 下一步

- `WifiNetworkSpecifier` 只按 WPA2‑PSK 构建（`setWpa2Passphrase`）；Z 30 符合。其他安全类型请用路径 A。
- 路径 B 需要 Android 13+ 的 `NEARBY_WIFI_DEVICES` 或 Android 12 的精确位置权限（仅 Wi‑Fi 用）；拒绝后用路径 A。
- 若相机网关不是 `192.168.1.1`，在页面改 host；仍失败时看日志里 TCP 错误与是否选对了 Wi‑Fi 网络。
- 若 `GetThumb` 失败，先按 G0 排查表换一张 JPEG/看 ObjectInfo 的 thumbSize。
- 调试页不处理旋转/后台；这些属于 Phase 1。`.part` 状态在 App 强制停止后保留（filesDir），但连接需重新建立。
- 自动复测现在是 **同一会话内 10 轮 `DeviceInfo → 目录 → 首图`**，不重建 TCP；不是冷连接。10 分钟空闲仍需单独做；**连接期间 App 会持续保持屏幕常亮并每 30 秒发 `GetDeviceInfo` 心跳**（2026-12-22 加）。
- **重要相机行为（两次实测）**：只要 PTP 会话断开（关闭 sockets），Z 30 就会关闭 Wi‑Fi 热点——路径 A 和应用内 Wi‑Fi 租约都如此。**“断开 / 释放相机 Wi‑Fi”应视为结束整个会话**；重连需要在相机上重新开启 Wi‑Fi。正式版应尽量保持会话，不要在拍摄/传输间隙断开；后台被系统断开后，重连也可能需要用户去相机菜单重开 Wi‑Fi。
- 因此设计文档 7.1 的“10 次冷连接”在 Z 30 上无法自动连续测；建议 G0 以“多次手工冷连接成功 + 10 轮会话内复测 + 10 分钟空闲”判定。若要测 `CloseSession 0x1003`/同 TCP 重开会话，需另行实现并确认 Z 30 支持。
- **G1 首张 JPEG 已真机通过**（2026-12-22 14:52）：`DSC_0001.JPG` 7,284,271 bytes，7 块、4,403 ms、1.58 MiB/s；SHA‑256 `36b0ad93…`，adb pull 后独立重算一致；已写入 `Pictures/NikonLink/DSC_0001.JPG`。
- **G1b 已真机通过**：`.part` 续传 1 MiB/2 MiB 都通过；1 MiB 全量 4,003 ms / 1.74 MiB/s，1 MiB 续传 2,609 ms / 1.90 MiB/s，2 MiB 续传 2,100 ms / 1.40 MiB/s，SHA 一致；相册 4 副本问题后由 G1c 解决。
- **G1c 去重账本与跨进程续传已真机通过**（15:17–15:19）：第二次⑤命中对象账本，无 `0x101B` 下载、相册不增加；⑥→杀进程→重启→重连→⑤ 从 2,097,152 续 5 块；adb 确认相册只剩 1 个 `DSC_0001.JPG`。
- G1 单文件链路（下载/校验/相册/续传/杀进程恢复/去重）已全部通过；仍缺：多文件队列、NEF/视频、50 项/≥1 GB 稳定性统计、G1 P50/P90。
- **G2 取景两轮通过**：15:29 首帧 141 ms / 18.3 fps；15:40 首帧 202 ms / 23.6 fps（640×424、10/10 帧）；前两次 `0xA004` 确认为未切拍照模式。
- **G2 EV 读写通过（15:40）**：`0x5010` 枚举 −5000…5000（31 档）；写 0→333，`← 0x1016 OK` 34 ms，读回 333 一致。
- **G2 写卡拍照通过（单次，15:53）**：target=0 ACK 36 ms；JPG+NEF 双写，优先取 JPG `DSC_0312.JPG` 5,895,264 bytes，ACK→可读 1.05 s；adb 独立校验 SHA `259b819e…`。G2 门槛仍差：10 分钟稳定性、30 次成功率、ISO/快门/光圈之一可写回读（新加补测按钮）。
- G1 单文件链路全部通过；仍缺多文件队列/NEF/视频/50 项统计；G2 10 分钟稳定性与 ISO/快门/光圈未做。

## 正式 UI v0.3 首页（2026-12-22 新加，待真机）

启动默认进入**正式首页**；右上 `调试页 →` 进入原 G0/G1/G2 调试页，调试页顶部 `← 返回正式首页`。首页：连接卡（路径 A `连接 Z 30` + 三步引导）→ 新片卡（连接后自动扫全目录显示 JPEG/NEF/视频新片数；`刷新新片`；`收新片（最新 30 张 JPEG）` 走 G1d 队列；有未完成队列时显示“有未完成队列 / 继续未完成队列”，跳过自动扫描避免挡自动续传）→ 已导入卡 → 高级/调试入口。详细范围、已知边界、测试步骤见 [UI-v0.3 首页](../docs/poc/UI-v0.3-首页.md)。

- 当前只做首页第一版；正式选片页、遥控页、收件箱、设置尚未做（仍在调试页 / 后续）。
- 首页只收最新 30 张 JPEG；NEF/视频在调试页。
- 连接后自动核对约 10–20 秒，期间按钮禁用（为了让新片数真实）。
- 18:16 真机截图确认：数字正确（264 JPEG / 29 NEF / 视频 0；已导入 68 项），自动核对约 15 s；修复了“Wi‑Fi 未就绪时直接走默认路由失败”（现在等最多 10 s）和连接后重复状态文案；新片说明缩短一行。详见 UI 记录。
- 仍需再测：首页点 `收新片（最新 30 张 JPEG）` 全流程、旧队列“继续未完成队列”、正式首页下 PSS。

