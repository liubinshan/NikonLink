# v0.16 · 曝光模式改用正确的 PTP 属性 0x500E（2026-12-23）

## 用户确认（v0.15）

- JPEG 照片能正常显示（选片 `/ 照片` 都正常；v0.14 首屏看到的 27 张 RAW 只是最新批次，往下是新 JPEG）。
- `本次` 批次数量与首页 `上次接收` 数量一致（batch 修复生效）。
- 曝光模式显示 `—`。

## 原因：属性号读错了

- v0.14/v0.15 读了 `0x500A`，日志：`遥控：曝光模式 0x500A raw=32786 → —`。
- `32786 = 0x8012`，是 **Nikon FocusMode 的厂商值**；PTP 标准里 `0x500A = FocusMode`，`0x500E = ExposureProgramMode`。
  - 参考：[PTP 属性定义](https://github.com/darkgrade/darkgrade/blob/3099b028228439148582f82f6ef0b4ebae5c2176/apps/docs/slate/ptp-reference/property-definitions.mdx#1)（`FocusMode`=0x500a，`ExposureProgramMode`=0x500e）；[PIMA 15740-2000 §13.4.14](https://people.ece.cornell.edu/land/courses/ece4760/FinalProjects/f2012/jmv87/site/files/pima15740-2000.pdf#15)（`ExposureProgramMode` DevicePropCode=0x500E，0x0002 Automatic…）。
  - 因此之前的 `0x500A` 读到的是对焦模式，不是曝光程序；映射当然不成立。
- **v0.16**：改读 `0x500E`；日志 `遥控：曝光模式 0x500E raw=… → …`。
- 映射保持不变（标准 PTP）：1→M、3→A、4→S、2/5/6/7/39–43→P、8–38→SCN、其它→`—`。
  - 备注：39–43、8–38 是厂商/场景扩展；若这台 Z 30 返回别的 raw 值，日志会打出来，再按真实值补。
- 不再把 0x500A 当曝光模式；FocusMode 以后若要做自动对焦 UI，可单独读 0x500A（当前 AF 按钮仍提示未接入）。

## 请验证

1. 装 v0.16 → 连接 → 打开遥控（相机保持 P/A/S/M）；看参数条第一格：
   - 期望 `M`（若相机在 M）/ `P` / `A` / `S`；如果仍是 `—` 或 `SCN`，发我日志：
     `adb logcat -d -s NikonLinkG0 | grep -E '0x500E|曝光模式'`
2. 其它页面不用重测；JPEG 显示、批次数量已确认正常。

## 版本

- versionName 0.16 / versionCode 16；17 个 JVM 单测通过；`assembleDebug` 成功。


## APK

- SHA‑256 `70144c5b8795f504d4f3688f7ac2b1cd229b4b6cdf156bc17e550406355b073a`：v0.16（曝光模式改读 0x500E）。
