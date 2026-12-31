# v2.29 回归记录

版本：模块 v2.29（versionCode 40），内置 APK 1.16.2（versionCode 67）。
完整包 `muse_highpixel_v2.29_full.zip` 43010460 bytes，SHA256 `26478c0fda762b3d616e66b3c566ae905b6fffd9a2fc48f439929d47870a4b08`。

## WebUI 视觉重构
- 统一卡片圆角 20px、分区图标、标题/说明层级、间距与按钮圆角；保留亮暗自动主题和状态栏同色纯色底。
- 运行状态改为双列状态块，减少首屏纵向占用；设置项改为标题 + 说明两层结构，并在 POP、移轴、4K60、哈苏超清项增加「需软重启」标签。
- ISO 控制改为独立子面板，选择器改为分段式控件；操作区拆分主按钮、双列重开按钮和软重启按钮。
- 灵感构图诊断、模块与钩子日志、相机增强日志改为折叠卡片，减少默认页面长度；保留全部原有控件 ID 与保存逻辑。
- 页面主内容限制 560px 并居中，兼容平板/桌面查看。

## 验证
- `node --check` 校验内联脚本通过；全部 45 个页面 ID 与 JS 引用一致，CSS 括号配对。
- 本地 Chromium 渲染检查：`scriptSyntax PASS`、`markupIntegrity PASS`、`consoleErrors 0`、`brokenImages 0`；分别截取亮色与暗色移动端整页检查显示正常。
- 新版 `webroot/index.html` 与 `module.prop` 已部署到设备，本地与设备 MD5 一致：`d8b6d90e3da456d10b2a5799349ee428`，版本 v2.29 / versionCode 40。
