# v0.10 · 照片传输提速（第一轮）+ 速度基准（2026-12-22）

背景：用户反馈照片传输“有点慢”。近期日志：3 张 JPEG 平均 1.81 MiB/s（单张 4.1–6.4 s）；30 张时 1.91 MiB/s；NEF 1.59 MiB/s；1 GB 视频 1.17 MiB/s。

## 一、先定位：不是单一原因

从 21:43:45–49 的 8 个 1 MiB 块（DSC_0251.JPG）日志拆时间：
- 每块：请求 → StartData ~29–58 ms → 数据 ~322–485 ms → OK 3–6 ms → 下一块请求前 16–25 ms。
- 8 块合计约 4.07 s（另 192 ms 收尾：SHA/JPEG/写相册/账本）。
- 数据在途 ~3.42 s（约占 84%）→ 约 **2.25 MiB/s 是当前链路的数据速率（相机/Wi‑Fi）**。
- 每块协议往返（StartData+OK+间隙）约 350–400 ms（约占 10%）+ 收尾 ~190 ms（约 5%）。
- 结论：**主要瓶颈是 Z 30 的 Wi‑Fi/PTP 数据速率，约 2.0–2.3 MiB/s 的“天花板”大概率在相机侧**；应用层能省的是分块往返、fsync、状态采样等 10–20%。
- 历史：2 MiB 分块曾测 1.40 MiB/s（未更快；当时仅恢复段样本，不能定论）。所以先不盲目改默认块大小。

## 二、本轮已做的优化（v0.10）

1. **fsync 批量化**：G1d 里原来每 1 MiB `raf.fd.sync()`；现在每 **8 MiB** 或每项结束才 `sync()`。进程被杀时 page cache 中的数据仍在、`.part` 长度可用于续传；代价仅是异常掉电时最多丢最近 <8 MiB 的落盘持久性（不是网络重传，重连后仍按 `.part` 长度续）。
2. **PSS 采样降频**：原来每 1 MiB 调 `ActivityManager.getProcessMemoryInfo()`；改为第 1 块、每 8 块、每项末、开始/结束采样（仍能抓到峰值；峰值记账保持）。
3. **Wi‑Fi 高性能锁**：G1d 收新片 / 速度基准期间 `WifiManager.createWifiLock(WIFI_MODE_FULL_HIGH_PERF, "NikonLink:transfer")`，结束释放；日志 `Wi‑Fi 高性能锁：已获取/已释放`。
4. **socket 接收缓冲 1 MiB**：`PtpIpClient.newConnectedSocket()` 里在 connect 前 `receiveBufferSize = 1 MiB`（best-effort，失败忽略）。
5. **调试页新增速度基准按钮**（下面）。

没有改默认块大小（仍 1 MiB；调试页 2 MiB 复选框仍在）；没有改 SHA/校验/账本/队列/重连逻辑。

## 三、速度基准（需真机跑一次；约 30–60 s）

调试页 G1d 区最后（`G1d 清空队列` 下方）新按钮：

**`G1d 速度基准：1MiB(+fsync) / 1MiB / 2MiB / 4MiB / GetObject（临时文件，不写相册/账本，约 30–60 s）`**

它选最新 12 张 JPEG 中最大的一张（5–20 MB），只写 `files/g1_speedtest.part`，结束删除；不写相册、收件箱、账本、队列。依次测：
- **A** 1 MiB + 每块 fsync（旧 G1d 路径）
- **B** 1 MiB，无逐块 fsync（收尾 sync）
- **C** 2 MiB，无逐块 fsync
- **D** 4 MiB，无逐块 fsync
- **E** `GetObject(0x1009)` 整文件（收尾 sync）
- **F** A 复测（检查 Wi‑Fi 波动）

日志会打印每项：`G1 速度基准 …：bytes，ms，X MiB/s，chunks=…（短读 N 次），均块 … ms`。

### 怎么读结果
- 若 **C/D** 明显快于 A/B 且短读 0 → 把默认块改 2/4 MiB（下一版）。
- 若 **E** 明显快 → 下一版把 JPEG/NEF 的下载改成 GetObject 整文件快路径（视频仍分块；会多占 ~10–25 MB 内存，需复测 PSS）。
- 若 **B≈A** → fsync 不是主要瓶颈；若 A–F 都在 ~2.0–2.3 MiB/s → 数据速率就是相机/Wi‑Fi 上限，只能接受或改环境（离相机近、减少 2.4 GHz 干扰）。
- 若 D/E 反而慢或短读 → 保持 1 MiB。

## 四、另有待验证

- 本轮优化后的真实队列速度：可跑一次首页 `收新片（最新 30 张 JPEG）` 或调试 `G1d 收新片 3 张`；看 `G1d 收新片完成` 平均 MiB/s 与 `G1d 内存峰值 PSS`。
- 速度基准和真实队列日志请一起发我；我根据结果决定下一版默认路径。
- v0.10 versionName 0.10 / versionCode 10；APK 仍是 debug 签名，可直接覆盖安装（同签名）。


## APK

- SHA‑256 `897e952da3a5f5063c764603c89eb8ce5bfa8399ee88b2f03d29c6e9cb29c2f6`：v0.10（8 MiB 批量 fsync / PSS 降频 / Wi‑Fi 高性能锁 / 1 MiB 接收缓冲 / 速度基准按钮）。


## 基准结果与后续（v0.11）

23:08 基准：A 2.00 / B 1.81 / C 2.06 / **D 4MiB 2.17** / E GetObject 2.16 / F 2.07 MiB/s。→ fsync 非瓶颈、数据上限 ~2.2 MiB/s；选 4 MiB。真实 3 张队列 1.96 MiB/s（PSS 106.9 MiB）。详见 [UI-v0.11 传输基准结果与4MiB默认](UI-v0.11-传输基准结果与4MiB默认.md)。
