# v2.28 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。
版本：模块 v2.28（versionCode 39），内置 APK 1.16.2（versionCode 67）。
完整包 `muse_highpixel_v2.28_full.zip` 43008531 bytes，SHA256 `0dc94b9d13b6653761eceea990a1a10f6b179d0ec6ecb292f3ff081aba218842`。

## 变更
- WebUI 增加 `prefers-color-scheme: light/dark` 自动主题，无需手动切换。
- 暗色底改为 `#000000`，亮色底改为 `#ffffff`，与两块 `meta name="theme-color"`（按亮暗媒体查询）保持一致，`html`/`body` 使用同一纯色底并补齐顶部安全区，状态栏区域与页面底色连成一体。
- 所有组件颜色改为 CSS 变量，补齐亮色主题卡片、次级底色、边框、文字、开关、滑块、标签、日志区、按钮与 Toast 的配色；日志/代码块保持等宽和对比度。
- 页面底部按钮卡片、功能卡片等结构保持不变，仅调整主题样式。

## 验证
- 提取 `<script>` 经 `node --check` 校验通过；`theme-color` 与 `prefers-color-scheme: light` 媒体查询均存在。
- 部署新 `webroot/index.html` 与 `module.prop` 到设备模块目录，本地与设备 MD5 一致：`a2a16e90a022bb18fdf3df877e0a0be9`，版本显示 `v2.28 (versionCode 39)`。
- 本次未改动脚本与 APK，无需软重启 APK 进程；刷新 KernelSU WebUI 即可看到亮暗自动切换。
