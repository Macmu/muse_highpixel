# v2.39 回归记录

版本：模块 v2.39（versionCode 50），内置 APK 1.16.11（versionCode 76）。
完整包 `muse_highpixel_v2.39_full.zip` 43006885 bytes，SHA256 `d6a59702d4a644d3ccf9f6d3aaae0ba83a245d27afe20dbf72fc4a3631227ee1`。

## 变更
- `AiCompositionModeGate` 允许模式由 `common/photo/portrait` 收敛为 `common/photo`，移除 `portrait`。
- 人像模式下灵感构图按钮通过既有 `setVisibility` / `onAttachedToWindow` / `setAlpha` 守卫隐藏，同时保持 `camera_menu_left_enter_button` 原生美颜入口不受影响；人像模式也不触发灵感构图引擎。

## 验证
- APK 1.16.11（versionCode 76，3,684,475 bytes，MD5 `3a53d6fadeb4237ac61f66dc6f23e816`）编译通过并部署，`module.prop` 为 v2.39（50）；软重启后 `persist.sys.muse_highpixel.compat_ok=1`。
- 真机人像模式 uiautomator：`ai_composition_switch_button` 与“辅助构图”为空；`camera_menu_left_enter_button` 存在且图标为“美颜已开启”。
- 相机日志：`[MuseAiGate] mode=portrait allowed=false`。
