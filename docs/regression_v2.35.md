# v2.35 回归记录

版本：模块 v2.35（versionCode 46），内置 APK 1.16.7（versionCode 72）。
完整包 `muse_highpixel_v2.35_full.zip` 36551476 bytes，SHA256 `b59cb48b536a9a45e5d1b061c49ca40585474a1bc9f65929a1ea13831c484d39`。

## 变更
- POP 模式下左下角偶发出现美颜图标并覆盖微距图标。定位到 `camera_menu_left_enter_button`（2131296569，内部 `blur_container` / `icon` 描述为“美颜已关闭”）与 `macro_switch_button`（2131297339，描述为“微距已开启”）共用同一左下角区域 [134,1946][260,2072]；POP 页不应显示美颜入口。
- `AiCompositionModeGate` 新增 `legacyLeftButtonId`（`camera_menu_left_enter_button`）解析与独立处理：
  - `View.setVisibility`：activeMode 为 `retroCamera` 时任何非 GONE 请求改为 GONE；
  - `View.onAttachedToWindow` 与 `View.setAlpha`：POP 模式下同步隐藏；
  - 切进 POP 时 `walkHideLegacyLeft` 遍历并隐藏已存在的按钮，切换回允许模式时沿用既有 `hiddenByUs` 恢复流程。
- 不影响 `macro_switch_button` 微距按钮，也不影响照片/人像模式原生美颜入口。

## 验证
- APK 1.16.7（versionCode 72，3,684,475 bytes，MD5 `5434bf68eef903276a47ec2cafb9628b`）编译通过并部署，`module.prop` 为 v2.35（46）；软重启后 `persist.sys.muse_highpixel.compat_ok=1`，APK MD5 与仓库一致。
- 日志确认 `[MuseAiGate] resolved ids ai=2131296382 guide=2131296574 left=2131296569`。
- 真机 POP 模式 uiautomator 检查：`camera_menu_left_enter_button` 与“美颜已关闭”不再出现；`macro_switch_button`（微距已开启）仍存在，左下角截图只显示橙色微距花朵图标。
- POP 柔光选择后再次检查：`辅助构图` / `ai_composition_switch_button` 为空，美颜按钮为空，微距按钮仍在。
