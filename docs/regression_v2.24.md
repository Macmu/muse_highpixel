# v2.24 真机回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。

## 灵感构图入口模式门禁
- 照片（`common`）：显示“辅助构图”按钮。
- 人像（`portrait`）：显示。
- 视频（`commonVideo`）、大师（`professional`）、POP（`retroCamera`）、哈苏超清（`highPixel`）：隐藏。
- 从 POP/视频切回照片后按钮恢复显示。

## 哈苏超清 50MP
- 配置调整：`.hp` 的 `com.oplus.high.livephoto.picturesize=8192x6144`，`com.oplus.camera.feature.capture_defer.support=0`。
- 实拍 1：`IMG20261231175742.heic`，5,290,299 bytes，HEIF HEVC，8192x6144，约 5.7 秒直接落盘。
- 实拍 2：拍摄后 1 秒切回照片模式，`IMG20261231175830.heic`，5,296,822 bytes，HEIF，8192x6144，未再退回 12.5MP。
- 普通照片回归：`IMG20261231175855.heic`，1,815,458 bytes，HEIF，5888x4416。

## 说明
- 直接禁用 highPixel quick jpeg 的 hook 会造成高像素拍摄无输出，已回退。
- 测试产生的临时照片已从设备相册清理。
