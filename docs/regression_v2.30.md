# v2.30 回归记录

版本：模块 v2.30（versionCode 41），内置 APK 1.16.2（versionCode 67）。
完整包 `muse_highpixel_v2.30_full.zip` 43010725 bytes，SHA256 `3ccdac0cc2970480f0ecc6000155b95c6cb0962cd341abaf9390a37fca8c9c21`。

## 变更
- 「灵感构图焦段」说明从长段落改为结构化分档卡片。
- 优先原生：三行分别展示 1x 主摄（3x 以下，1x / 1.22x / 1.52x / 2x，最高 2.85x）、3x 长焦（3x – 6x，3x / 3.7x，最高 5.85x）、6x 潜望（6x 及以上，6x / 10x / 13.43x，最高 16x），底部说明不跨镜头硬跳与自动降档保护。
- 优先官方：展示官方优化阶梯 0.6x – 30x 就近取档，以及最近对焦保护始终生效，底部一句说明取向。

## 验证
- 内联脚本 `node --check` 通过；本地 Chromium 移动端截图检查 `scriptSyntax PASS`、`markupIntegrity PASS`、`consoleErrors 0`，分档卡片显示正常。
- 新版 WebUI 与 `module.prop` 已部署到设备，MD5 一致：`d3d152b658c761b51e707e523ba9f2a3`，版本 v2.30 / versionCode 41。
