# v0.13 · 更名「回片」+ 新自适应图标（2026-12-22）

## 一、名字：NikonLink → **回片**

- 应用显示名 / 桌面标签：**回片**。
- 为什么是“回片”：呼应首页“把刚拍的，收回来。”——把相机里的照片收回来、选出要的、必要时用手机遥控拍；两个字短、好认，也贴合“暖纸 + 暗房 + 取景器”的气质，不再像调试工具。
- 项目代号仍是 NikonLink（仓库/文档/日志 tag `NikonLinkG0` 不变）。
- **包名 `com.nikonlink.g0` 不变**，可覆盖安装、保留数据/账本/收件箱/连接设置；数据路径 `Pictures/NikonLink`、`Movies/NikonLink` 保持兼容，不搬迁已有照片。
- UI 文案改动：桌面 label、首页左上标题、首页页脚、设置页“关于/连接说明/页脚”、调试页标题；日志与系统路径里的 NikonLink 不变。

## 二、图标

设计：深墨底 + 暖纸照片卡（lime 太阳、山景、纸面）+ lime 镜头徽标。深色呼应取景器/暗房，暖纸回应相册/纸面，lime 是主按钮/快门色。
- 自适应图标（API 26+，当前 minSdk 31）：
  - `res/drawable/ic_launcher_background.xml`：`#101113` + 右上 `#1F241A` 大圆；
  - `res/drawable/ic_launcher_foreground.xml`：纸卡（`#F5F2EA`，10dp 圆角）+ 镂空在卡内（clip-path）的太阳/两层山 + lime 镜头环；全部收在 66dp 安全区附近；
  - `res/mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml`；
  - `res/mipmap-xxxhdpi/ic_launcher.png`、`ic_launcher_round.png`：432×432 legacy fallback。
- 预览图：
  - ![full](assets/huipian-icon-full.png)
  - ![square mask](assets/huipian-icon-square-mask.png)
  - ![circle mask](assets/huipian-icon-circle-mask.png)
- 已在圆形/圆角方形遮罩下检查：纸卡四角、镜头环均未被裁切。
- Manifest 增加 `android:icon="@mipmap/ic_launcher"`、`android:roundIcon="@mipmap/ic_launcher_round"`、`strings.xml app_name=回片`。

## 三、版本 / 验证

- versionName **0.13** / versionCode **13**；包名 `com.nikonlink.g0`（未变）。
- aapt2 校验：`application-label:'回片'`、versionCode 13、versionName 0.13、application-icon → `mipmap-anydpi-v26/ic_launcher.xml`。
- 17 个 JVM 单测通过（UP-TO-DATE 未改逻辑）。

### 真机步骤
1. 装新 APK（覆盖安装 v0.12 即可；如桌面旧图标/旧名字缓存，等一会/重启桌面或卸载重装；覆盖安装会保留数据）。
2. 桌面应显示 **回片** + 新图标（墨底暖纸照片 + lime 镜头）。
3. 打开：首页左上 `回片`；页脚 `回片 · 个人自用版 · 本地数据`；设置 → 关于 `回片 个人自用版`、版本 0.13；调试页标题 `回片 · G0 调试页`。
4. 确认账本/收件箱/相册/连接仍正常（包名与数据路径未变）。
5. 发我桌面截图（图标 + 名称）和首页截图；若图标被裁切/显示 old 默认绿机器人，请告我机型/launcher 情况。

## 四、边界 / 后续

- 没有做启动图标动画、主题图标（Monochrome/Themed icon）；没有改 applicationId/签名，所以不能改包名去旧装。
- 若想要其他名字，例如“片匣/拾光/小暗房”，只需替换 label 与 6 处 UI 文案；但会改当前记录与截图。
- 旧“NikonLink”路径仍保留，不会因改名破坏 116 项已导入数据。


## APK

- SHA‑256 `b05dbfd368256270e2326b1afa335f9fd9a24c5ea53eaf6abc965fb915ae1e93`：v0.13（更名回片 + 新自适应图标；包名不变）。
