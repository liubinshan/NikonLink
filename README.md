<div align="center">

<img src="docs/poc/assets/huipian-icon-full.png" width="132" alt="回片 App 图标">

# 回片

NikonLink · Android 个人影像伴侣

[![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white&style=flat-square)](#安装与使用)
[![Kotlin](https://img.shields.io/badge/Kotlin-native-7F52FF?logo=kotlin&logoColor=white&style=flat-square)](#技术栈与实现)
[![Local only](https://img.shields.io/badge/local--only-no%20cloud-101113?style=flat-square)](#隐私与数据)
[![Version](https://img.shields.io/badge/version-0.19-DDFB67?labelColor=101113&style=flat-square)](android/README.md)

**收新片 · 选片 · 遥控拍摄 · 收件箱/分享** —— 全部通过相机自带 Wi‑Fi 在手机本地完成。

<img src="docs/assets/wireframes/02-home.png" width="160" alt="首页设计示意"> <img src="docs/assets/wireframes/04-camera-gallery.png" width="160" alt="选片设计示意"> <img src="docs/assets/wireframes/03-remote.png" width="160" alt="遥控设计示意">

<sub>上排为 v0.2 设计示意；**v0.14 已按 01–06 示意图重做正式 UI**（引导 / 首页 / 选片 / 遥控 / 传输 / 收件箱），v0.15 按首轮真机截图修整（Tab 居中 / 本次数量 / 曝光模式 / 镜头环），实机以 APK 为准。设计稿见 [设计文档](docs/NikonLink-设计文档-v0.2.pdf)；落地说明见 [UI-v0.14](docs/poc/UI-v0.14-按示意图重做正式UI.md)、[UI-v0.15 截图修整](docs/poc/UI-v0.15-截图对照与修整.md) 与 [UI-v0.16](docs/poc/UI-v0.16-曝光模式属性修正.md)。</sub>

</div>

> **独立第三方项目，非尼康官方产品**，与 Nikon 无任何关联或背书。Nikon、Z 30、SnapBridge 等为其各自权利人的商标。本项目为个人自用工具，按现状提供，不保证适配其他机型或固件。

## 这是什么

**回片**（仓库代号 **NikonLink**）是一个为 **Nikon Z 30** 做的 Android 个人影像伴侣：手机连上相机自带 Wi‑Fi 热点后，通过 **PTP/IP over TCP** 把相机里的照片收回来，并在手机上完成选片、遥控拍摄和最近接收管理。没有账号、没有云端、没有遥测。

它解决的是一个小而具体的问题：**拍完想马上把照片拿到手机，而不是等回家再导卡；偶尔还想用手机当取景器按快门。**

> 应用桌面名从 v0.13 起为 **回片**；项目代号仍为 NikonLink，包名仍为 `com.nikonlink.g0`。相册目录 `Pictures/NikonLink`、`Movies/NikonLink` 保持不变，可覆盖安装、保留既有数据。

## 功能

| 模块 | 已实现 |
|---|---|
| **相机首页** | 连接 Z 30（路径 A：手机系统 Wi‑Fi 已连相机热点；3 次连接自动重试、等 Wi‑Fi 最多 10 s）；自动核对新片（JPEG / NEF / 视频数量）；`收新片（最新 30 张 JPEG）`；刷新；进入选片 / 遥控 / 收件箱 / 设置 / 调试页 |
| **收新片** | 1/4 MiB 分块 `GetPartialObject`（v0.11 起默认 4 MiB）；`.part` 偏移续传；持久队列跨进程续传；自动重连后自动续队列；断线保留进度 |
| **选片** | 新片 / 全部 / 照片 / 视频 / RAW 筛选；按拍摄日分组、3 列圆角缩略图、图内勾选、JPEG+RAW 成组；`已选 N 项` 吸底栏；视频二次确认；`接收所选` 走同一传输队列 |
| **遥控拍摄** | 深色取景卡：实时 LiveView 640×424、帧率、真实曝光读数（ISO / 快门 / 光圈 / EV / 曝光模式）；白色快门环 → 停取景 → 写卡拍照 → 自动恢复取景；AF / 视频暂未支持会明确提示 |
| **传输** | 独立进度页：百分比 / 进度条 / 逐项状态（已保存 / 接收中 / 已暂停 / 等待中）；`暂停传输`；断线显示 `连接断了一下，不用重来` + `重新连接 Z 30`；恢复从 `.part` 续传；`取消` 清空未完成队列（已保存项保留） |
| **收件箱 / 最近下载** | 双列卡片（缩略图 / 类型 / 大小 / 已保存）；`本次拍摄 / 全部 / 照片 / 视频` 筛选（本次批次由 `g1d_batch_start` 持久记录）；点按打开；右上圈 / 长按多选 → 系统分享（JPEG/NEF/视频，走自建只读 `InboxProvider`）；`管理` 全选当前 / 清空 |
| **设置** | 连接帮助 4 步、存储统计（账本 / 历史 / 可用空间 / 收件箱 NEF）、关于 |
| **调试页** | 保留 G0/G1/G2 门槛工具、队列/账本操作、PSS 采样、速度基准（1/2/4 MiB、GetObject）、日志 |

**三种文件的落点**

- **JPEG → 系统相册** `Pictures/NikonLink`（MediaStore，`IS_PENDING` 完成后再对其他应用可见）
- **NEF → App 收件箱** `files/inbox/`（不进系统相册；可在收件箱里打开/分享；清除 App 数据会删除）
- **视频 → Movies/NikonLink**（MediaStore；**只在显式确认后**才下载）

## 实测快照（截至 2026-12-22）

测试环境：Nikon Z 30（固件 C 1.20，`Z_30…`）+ 小米 M2012K11AC（Android 13），相机 Wi‑Fi AP。**这些是一台相机 + 一台手机上的实测，不是对其他机型/固件的兼容性承诺。**

| 项 | 结果 |
|---|---|
| 累计导入 | **116 项 / 2.62 GB**：83 JPG + 31 NEF + 2 MOV；账本 / 历史 / 磁盘一致 |
| JPEG 队列 | 4 MiB 分块：**2.04–2.24 MiB/s**（单张 8–10 MB 约 3.5–5.6 s）；平均受相机 Wi‑Fi 上限约束（约 2.2–2.5 MiB/s） |
| NEF | 28 张：P50 **12,481 ms** / P95 **19,184 ms**；平均 1.59 MiB/s（1 MiB 块时期） |
| 大视频 | `DSC_0344.MOV` 989 MiB：1/1 成功、14m09s、1.17 MiB/s；`ftyp` 校验通过 |
| 内存峰值 | 正式 UI 下 **91.4–108.4 MiB**（< 150 MiB） |
| 10 分钟空闲 / 锁屏后台 | 锁屏 10 分钟：**21/21 keepalive OK、0 失败**；解锁后 `onResume：已连接`，无需重连 |
| 取景稳定性 | 600 s / 11,810 帧 / 19.7 fps；正式遥控页真机 19.5 fps；0 冻结 |
| 拍照 | 30 次连拍 30/30；写卡 ACK P50 41 / P95 173 ms；新 JPEG 可读 P50 713 / P95 799 ms |
| 基本曝光 | EV / ISO / 快门 / 光圈写入并读回一致（A 档可写光圈） |
| 续传 | 队列级（16/30→续 14 张）、`.part` 偏移级（1 MiB）、自动重连后自动续队列，均真机通过 |

**未验证 / 不宣称通过**：重连 P95 多轮（只有 1 次真实样本 29.6 s，不据此宣称 ≤20 s）；SHA 与相机侧独立哈希的外部比对；其他 Z 型号 / 固件 / 手机 ROM；4 MiB 块下的中断续传专项样本（按 `.part` 偏移逻辑与块大小无关）。完整记录见 [最终验收](docs/poc/最终验收-2026-12-22.md) 与 [android/README.md](android/README.md)。

## 安装与使用

**要求**：Android 13+（minSdk 31）；Nikon Z 30 并开启相机 Wi‑Fi 连接（AP 模式）。当前只在这台 Z 30 / Android 13 手机上验证。

1. 下载仓库内 APK：[`android/artifacts/NikonLink-G0-debug.apk`](android/artifacts/NikonLink-G0-debug.apk)
   - debug 签名、应用显示名 **回片**、versionName 0.13；SHA‑256 `e4897c153ee6e3976b2daf8853612c969f2658996fb5ae68944823264af98455`（完整校验见 [android/README.md](android/README.md#快速开始)）。
   - 也可以发到手机点击安装，或 `adb install -r android/artifacts/NikonLink-G0-debug.apk`。小米手机需允许“通过 USB 安装应用”并确认弹窗。
   - **不是 Google Play 发布版**；首次安装/换签名可能需要先卸载旧包（会清 App 数据，但不会删系统相册里的照片）。
2. 相机：退出 SnapBridge → 打开 Wi‑Fi 连接 → 记住屏幕上的 SSID / 密码。长期间取景/空闲请把 **c3 待机定时器设为“无限制”**（否则约 65 s 后会退出 LiveView）。
3. 手机系统 Wi‑Fi 连接相机热点（无互联网是正常的）→ 打开 **回片** → 点 **连接 Z 30**。刚连上 Wi‑Fi 时若显示“正在等待相机 Wi‑Fi…”，等几秒；遇到瞬时 `EPERM` 会自动重试最多 3 次。
4. 连接后首页自动核对新片（约 10–20 s）→ 点 **收新片（最新 30 张 JPEG）** 或 **浏览相机 / 选片**。
5. 遥控拍摄：相机拨盘切到 **P / A / S / M** 拍照模式 → 首页 **打开遥控拍摄** → 看实时取景 → 按 **拍照**。返回即停 LiveView。
6. **收件箱**里点卡片打开；点右上角圆圈或长按可多选，再点底部 `分享` 走系统分享面板；NEF 由 App 的只读 `InboxProvider` 提供。

> **路径 B**（App 内申请加入相机热点）与全部门槛/诊断工具在 **调试页**（设置 → 调试页）。当前正式首页只走路径 A（先在系统 Wi‑Fi 里连相机热点）。

## 已知边界

- **只测了 Nikon Z 30（C 1.20）+ Android 13 小米**；协议虽然有公开资料依据，但不保证其他 Nikon 机型可用。
- **没有**：录像、触摸对焦、变焦、横屏取景；遥控页的 EV / ISO / 快门 / 光圈**只读**（调整仍在调试页）；7 天保留/清理/删除 NEF；批量分享；通知 / 前台服务；iOS；英文界面。
- **没有“永不掉线的后台传输”**：传输在前台进行；锁屏/后台目前实测能保持连接（10 分钟 21/21 keepalive），但不同 ROM 可能杀后台；断线后的承诺是“可恢复”（队列 + `.part` + 自动重连）。
- **速度上限在相机**：Z 30 的 Wi‑Fi/PTP 数据速率实测约 2.2–2.5 MiB/s；4 MiB 分块已把应用层开销压到很小，再快只能改善 Wi‑Fi 环境或接受硬件限制。
- 重连 P95、SHA 外部比对未验证；4 MiB 块下中断续传未单独做样本；旧 `g1_history` 回填时间为文件/MediaStore 修改时间估算。
- UI 为单 Activity + 原生 View（无 Compose/AndroidX）；debug 构建；未上架、未做 release 签名/Play 政策。
- 首次打开会做全目录核对；期间首页按钮禁用 10–20 秒；收件箱/选片缩略图按需加载，NEF 用占位。

## 技术栈与实现

- **纯 Kotlin + Android SDK**（minSdk 31 / targetSdk 35，JDK 17+）；**无 AndroidX、无 Compose、无第三方运行时依赖**；仅 JUnit 单测。
- 单 `MainActivity` + 五个叠加页面（首页 / 选片 / 遥控 / 收件箱 / 设置）+ 调试页；状态与队列都在本机。
- **PTP/IP 客户端**（`ptp/PtpIpClient.kt`）：TCP 15740 command + event 双通道；`InitCommandRequest/Ack` → `OpenSession`；30 s `GetDeviceInfo` keepalive；断线回调与自动重连。
- 主要 PTP 操作：`0x1001/1004/1007/1008/100A/101B`（设备/目录/对象信息/缩略图/分块下载）、`0x1009 GetObject`、`0x9201/0x9202/0x9203`（LiveView）、`0x9207`（拍照，`[af?, target=0]` 写卡）、`0x90C7`（Nikon GetEvent）、`0x5010/500F/500D/5007` + `0x1014–1016`（曝光属性读写）。
- **传输引擎**：4 MiB 分块 → 随机访问 `.part` → 8 MiB 批量 `fsync` → 长度/SHA‑256/类型头/解码校验 → MediaStore（JPEG/视频，`IS_PENDING`）或 `files/inbox`（NEF）→ 去重账本 → 接收历史；`.part` 偏移续传 + 持久队列自动续传。
- **本地数据**：`files/g1_imported.properties`（SHA/对象去重账本）、`files/g1_history.tsv`（有序接收历史）、`g1d_queue.tsv` / `g1d_state.properties` / `g1d_current.part`（队列与断点）。
- **收件箱分享**：`InboxProvider`（只读，`content://com.nikonlink.g0.inbox/item/<ts>/<filename>`）供系统分享面板读取真实文件名/大小与文件内容；NEF 不走 `file://`。
- **图标**：自适应图标（墨底 + 暖纸照片 + lime 镜头徽标），见 [docs/poc/assets](docs/poc/assets/)。

```mermaid
flowchart LR
  U[用户] --> APP[回片 Android App]
  subgraph APP[单 Activity · 原生 View]
    H[首页] --> S[选片]
    H --> R[遥控拍摄]
    H --> I[收件箱 / 分享]
    H --> E[G1d 传输引擎]
    S --> E
    E --> P[PtpIpClient]
    R --> P
    E --> L[(MediaStore / files/inbox<br/>账本 / 历史 / 队列)]
  end
  P <-->|PTP/IP · TCP 15740<br/>command + event| C[(Nikon Z 30<br/>Wi‑Fi AP)]
  L --> ALB[Pictures/NikonLink]
  L --> MOV[Movies/NikonLink]
  L --> NEF[files/inbox]
```

## 从源码构建

```bash
# 需要 JDK 17+（已在 JDK 21 验证）与 Android SDK Platform 35
cd android
./gradlew :app:testDebugUnitTest   # 17 个 JVM 测试（帧 / 数据集 / 回环伪相机）
./gradlew :app:assembleDebug       # -> app/build/outputs/apk/debug/app-debug.apk
```

- 也可用 Android Studio 打开 **`android/` 目录**（不是仓库根目录）。
- `gradle.properties` 里 `android.useAndroidX=false`；`android/local.properties` 已被 `.gitignore` 忽略，需自己写 `sdk.dir=...`。
- 详细开发/调试/门槛按钮说明：[android/README.md](android/README.md)。源码快照：[android/NikonLink-G0-source.zip](android/NikonLink-G0-source.zip)。

## 仓库结构

```text
android/        Android 工程（Gradle 8.9 / AGP 8.6.1）
  app/src/main/java/com/nikonlink/g0/    MainActivity + ptp/ + InboxProvider
  artifacts/                            可直接侧载的 debug APK
  README.md                             开发/调试/门槛按钮说明
docs/          设计文档 v0.1/v0.2（PDF/HTML/MD）与 assets
  poc/         真机记录、UI 迭代、最终验收、图标资源
research/      协议 / 产品 / 架构调研底稿
scripts/       文档生成脚本
```

## 文档

- **设计文档 v0.2**：[PDF](docs/NikonLink-设计文档-v0.2.pdf) · [HTML](docs/NikonLink-设计文档-v0.2.html) · [Markdown](docs/NikonLink-设计文档-v0.2.md)
- **最终验收（2026-12-22）**：[docs/poc/最终验收-2026-12-22.md](docs/poc/最终验收-2026-12-22.md)
- **开发与验证记录**：[docs/DEVLOG-2026-12-22.md](docs/DEVLOG-2026-12-22.md) · [docs/poc/](docs/poc/)（G0/G1/G2、UI v0.3–v0.13）
- **更名与图标**：[docs/poc/UI-v0.13-更名回片与图标.md](docs/poc/UI-v0.13-更名回片与图标.md)
- **v0.14 按示意图重做 UI**：[docs/poc/UI-v0.14-按示意图重做正式UI.md](docs/poc/UI-v0.14-按示意图重做正式UI.md)（落地范围、与示意图差异、真机检查清单）
- **v0.15 首轮截图对照与修整**：[docs/poc/UI-v0.15-截图对照与修整.md](docs/poc/UI-v0.15-截图对照与修整.md)（Tab 居中、本次批次计数、镜头环）
- **v0.16 曝光模式属性修正**：[docs/poc/UI-v0.16-曝光模式属性修正.md](docs/poc/UI-v0.16-曝光模式属性修正.md)（0x500A 是 FocusMode；改为 0x500E ExposureProgramMode）
- **v0.17 引导页出口与调试入口**：[docs/poc/UI-v0.17-引导页出口与调试入口.md](docs/poc/UI-v0.17-引导页出口与调试入口.md)（引导页右上 `设置/调试`、底部 `调试页/退出`、当前目标显示）
- **v0.18 同路由器 STA 正式入口**：[docs/poc/UI-v0.18-同路由器STA正式入口.md](docs/poc/UI-v0.18-同路由器STA正式入口.md)（路由模式基准：4MiB 2.65 最佳 / GetObject 更慢；持久 host、模式切换、重连）
- **v0.19 相机 IP 网段校验**：[docs/poc/UI-v0.19-相机IP网段校验.md](docs/poc/UI-v0.19-相机IP网段校验.md)（手机 IP 提示 + 同 /24 校验 + 前导 0 规范化；修复 `192.168.13.128` 输错）
- **Wi‑Fi 同路由器提速分析**：[docs/poc/WiFi-同路由器提速分析-2026-12-23.md](docs/poc/WiFi-同路由器提速分析-2026-12-23.md)（54Mbps 瓶颈、5GHz/STA 可行性、**17:24 同路由器实测 2.48 MiB/s 成功**） · **详版操作步骤**：[同路由器调试步骤-详版-v0.17](docs/poc/同路由器调试步骤-详版-v0.17.md)
- **开发/构建说明**：[android/README.md](android/README.md)
- **研究底稿**：[research/protocol.md](research/protocol.md) · [research/product.md](research/product.md) · [research/architecture.md](research/architecture.md)

## 隐私与数据

- **无账号、无云端、无统计/遥测**；不请求也不是为了联网上传——`INTERNET` 权限只用于局域网连相机 TCP 15740。
- 照片/视频由 App 写入系统相册（MediaStore）；**NEF 只在 App 私有目录** `files/inbox`；账本与接收历史也是 App 私有文件。
- 分享/打开通过系统 Intent（`ACTION_SEND` / `ACTION_VIEW`）与只读 `InboxProvider`，不托管到任何服务器。
- 卸载 App 或清除 App 数据会删除 **App 收件箱 NEF**、账本、历史与队列；**不会删除系统相册/Movies 里的照片和视频**（它们由系统相册管理）。

## 许可

仓库目前**未附 LICENSE**（默认保留所有权利）。如果希望别人能自由使用/修改，建议在公开前加一个 **MIT** 或 **Apache‑2.0** 许可证；在添加之前，请把它当作个人项目阅读与参考；需要授权请联系作者。

## English (short)

**Huipian / NikonLink** is a personal, local-only Android companion for the **Nikon Z 30**: connect to the camera's Wi‑Fi AP over PTP/IP, pull new JPEGs into MediaStore (NEF into a private inbox, videos into Movies), browse & multi-select photos, shoot with live view + shutter, and open/share recent receives. No account, no cloud, no telemetry. Tested only with a Z 30 (firmware C 1.20) on Android 13. Independent project; not affiliated with or endorsed by Nikon. Debug APK in [`android/artifacts/`](android/artifacts/); build from `android/` with the Gradle wrapper. License not yet chosen.
