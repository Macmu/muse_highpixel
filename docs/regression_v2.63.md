# v2.63 回归记录

版本：模块 v2.63（versionCode 74），内置 APK AiCompositionOnly 1.16.24（versionCode 89）。

## 改动
- 按当前适配基线移除 `capture.mode=master` 旧判断，`PaletteHooks` 仅通过当前相机写出非空的 `master.mode.preset.info` 扩展识别大师成片。
- `getExtensionData("filter.info")` 映射分支与编辑会话 `masterPhoto` 初始化统一改用该字段。

## 验证
- 本地构建、`verify_release.sh v2.63`、WebUI 语法及真机冒烟检查通过。
## 真机升级与运行验证
- 真机刷入 v2.63 并软重启后，PackageManager 显示 `versionCode=89`、`versionName=1.16.24`，配置保留、无 `.need_reboot`。
- 大师 HEIC 实拍后进入相册编辑，LSPosed 日志确认 `palette (master=true)`；普通照片编辑日志为 `palette (master=false)`，确认已彻底移除 `capture.mode` 旧判断且不会误判普通照片。
- 测试照片已删除，相机已恢复照片模式。
