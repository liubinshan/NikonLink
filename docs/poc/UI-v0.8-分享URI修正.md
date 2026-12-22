# 正式 UI v0.8 · 分享 URI 改为自建 provider + 设置页确认（2026-12-22）

状态：**代码完成、编译通过；待真机**。设置页已真机截图确认（20:19），收件箱顶部 3 条已由用户确认；本轮的 provider 分享 URI 尚未验证。

## 一、20:19–20:20 真机确认

### 设置页（20:19 截图）
- `设置` 标题/副题正常；本次显示 `未连接`（说明离线/未连接时设置页仍可打开），连接帮助 4 步、无互联网提示、路径 B/调试说明清晰。
- 存储：`已导入 71 项 · 2.01 GB`、`JPEG 40 · NEF 29 · 视频 2 · 历史 71 条`、`App 可用空间 197.61 GB · 收件箱 NEF 29 个` 正确。
- 关于：`NikonLink 个人自用版`、`版本 0.6`、本地/无账号/无云端说明；`打开调试页 →` 在底部（可滚动）。
- 未验证：连接状态显示（截图是“未连接”）；可连上后再看 `已连接 · Z_30_8315098`。

### 收件箱（20:20 分享面板）
- 用户确认 **收件箱最上方正是刚收的 3 条** → 时间倒序/回填时间正确。
- 分享 `DSC_0297.JPG` 仍出现 MIUI 分享面板（微信/蓝牙/笔记/打印）；但 v0.7 的 chooser 授权/ClipData/EXTRA_TITLE 修补**没有改变预览卡**：仍是通用 `?` + `1000000577`。

## 二、v0.8 修正：分享全部走自建 provider URI

原因：之前 JPEG/视频分享直接用 MediaStore `content://media/external/images/media/1000000577`；MIUI 分享面板在预览时拿到的是 URI 末段数字，显示成 ID（授权/标题没有改变它）。

现在：
- `shareHistoryItem()` 对**所有类型**使用自建 URI：
  `content://com.nikonlink.g0.inbox/item/<ts>/<filename>`（`Uri.Builder.appendPath` 自动编码文件名）。
- `InboxProvider` 扩展：
  - `/item/<ts>/<filename>`：从 `files/g1_history.tsv` 解析条目（ts+filename 匹配）→ 读 kind/size/original URI；
  - `query`：返回 `DISPLAY_NAME=真实文件名`、`SIZE=历史大小`；
  - `getType`：JPEG→image/jpeg、NEF→image/x-nikon-nef、视频→video/quicktime 或 video/mp4；
  - `openFile`：original URI 为 `content://`（MediaStore）→ `contentResolver.openFileDescriptor(original, "r")` 返回 FD；`file://`（NEF）→ 直接打开 inbox 文件；
  - 旧的 `/nef/<filename>` 仍保留兼容；路径受限、只读。
- `ACTION_SEND` 仍带 `EXTRA_STREAM`、`ClipData`、`EXTRA_TITLE/SUBJECT`、`FLAG_GRANT_READ_URI_PERMISSION`；chooser 也带授权 + ClipData。
- `ACTION_VIEW`（点按打开）：JPEG/视频继续用原生 MediaStore URI；NEF 用 provider `/item/...`。
- 预期：MIUI 预览卡至少显示真实文件名 `DSC_0297.JPG`（因为 URI 末段是文件名，query 也返回 DISPLAY_NAME）；若系统能读 provider 缩略图，则显示图片；目标 App（微信等）通过 provider 读原图。

### 待复测 / 失败排查
- 若分享面板打开失败/目标 App 收不到图：发 logcat（`NikonLinkG0`）与目标 App 提示；可能原因：`openFile` 内再 `openFileDescriptor(MediaStore URI)` 被 MIUI 拦截、或 provider `query` 缺少目标 App 需要的列（已提供 DISPLAY_NAME/SIZE）。
- 若仍显示数字但能收到图：说明 MIUI 预览只是表面问题；可接受或改用系统相册分享。
- 若 `点按打开` NEF/视频异常，也请一起反馈。

## 三、真机测试

1. 装 v0.8 → 收件箱 → 分享 `DSC_0297.JPG`：看标题/预览卡是否显示 `DSC_0297.JPG`/缩略图；选微信发给文件传输助手，确认收到的是图片。
2. 分享一条 NEF（`DSC_0315.NEF` 等）与视频：看是否出现面板；微信/其他 App 是否接受（NEF 受目标 App 类型支持限制，能拉起面板即可）。
3. 点按一条 JPEG 行 → 图库；点 NEF 行 → 无应用 Toast；返回。
4. 设置页已确认，无需再重点测；可顺手看连接状态显示（连上后应为 `已连接 · Z_30_8315098`）。
5. 报结果：分享预览截图 + 微信是否收到。

## 四、边界 / 后续

- 分享预览/实际接收仍待验证；provider 用 history 解析，若手删了 history 行或文件，会 `FileNotFoundException`（收件箱会提示/失败）。
- `versionName` 仍为 0.6；APK build 版本 v0.8。
- 旧 NEF 重名 `(1)` 的情况仍未覆盖；当前无重名。
- 下一步：G1 环境项（重连 P95、多轮、锁屏/后台、10min 空闲）与正式 UI 下 PSS 复测；之后是清理/保留策略与正式错误态。


## APK

- SHA‑256 `adbb743771c284d0d7564d727408ad159e677e6e54b191192e8389b0ca2b2b56`：v0.8（全部分享改走 InboxProvider `/item/<ts>/<filename>` URI；设置页已确认）。


## 真机确认（v0.8 通过）

用户反馈：provider URI 下 MIUI 分享预览正常；**微信实际收到图片**；NEF/视频分享面板拉起正常；点 JPEG 进图库、点 NEF Toast 都正常。→ v0.8 收件箱/分享/设置全部通过。
