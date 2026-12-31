# v2.42 回归记录

版本：模块 v2.42（versionCode 53），内置 APK 保持 1.16.12（versionCode 77）。

## 变更
- `webroot/index.html` 中 `.gate` 改为水平居中并 `text-align:center`，使 ISO 门限数值 `4800 ISO` 与「ISO 门限上限」标签居中显示在滑轨上方。

## 验证
- 静态检查确认 `.gate` 仅用于 ISO 门限面板，居中样式不影响其他面板。
- WebUI 文件已部署到设备，重开 WebUI 后生效；无需重启相机或软重启。
