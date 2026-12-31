# v2.32 回归记录

版本：模块 v2.32（versionCode 43），内置 APK 1.16.4（versionCode 69）。
完整包 `muse_highpixel_v2.32_full.zip` 43004673 bytes，SHA256 `a866521f52bd464ebe973b1f371f962fefae9a24fa663dfdeb13ba84854650ef`。

## 变更
- 在相机 APK 资源表中定位到模式名字符串 `string/camera_hasselblad_super_definition`（0x7f110380）与快捷方式名 `string/camera_shortcut_hasselblad_super_definition`（0x7f1106f2），原中文值均为「哈苏超清」。
- `HighPixelEffectsHooks` 增加 Resources `getString`/`getText` 结果覆盖，`highpixel_effects_enable=1` 时返回「超清」；入口在 `ModuleEntry` 无条件安装，不依赖符号解析结果。
- WebUI、模块说明与配置注释同步改为「超清」。

## 验证
- APK 1.16.4（versionCode 69）编译通过并部署，软重启后相机日志出现 `[MuseHighPixelFx] mode name shortened to 超清`。
- 设备进入原哈苏超清模式后 uiautomator 实际文本为 `超清模式后置摄像头预览`、`超清点击关闭`、`超清`，同时仍显示 `5000 万像素`，模式门禁 `mode=highPixel` 正常。
- 新版 WebUI 与 `module.prop` 已部署到设备，相机进程已停止。
