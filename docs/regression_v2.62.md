# v2.62 回归记录

版本：模块 v2.62（versionCode 73），内置 APK 升级到 AiCompositionOnly 1.16.23（versionCode 88）。

## 测试发现
- 对大师模式实拍 HEIC 做相册调色盘编辑时，LSPosed 日志显示 `editing content://...: palette (master=false)`；检查文件扩展为 `master.mode.preset.info`、`watermark.device`、`private.emptyspace`，没有 `capture.mode` 与 `filter.info`。普通拍照/自然模式/超清成片同样不含 `master.mode.preset.info`，可据此区分大师成片。
- 原 `PaletteHooks.isMasterCapture` 只识别 `capture.mode` 以 `master` 开头的情况，导致新版大师 HEIC 未进入大师直通与 `_master.bin` 映射分支。

## 整改
- `PaletteHooks` 新增 `isMasterExtension`：`capture.mode` 命中 `master` 或 `master.mode.preset.info` 扩展存在且非空即判定为大师成片；编辑会话初始化与 `filter.info` 映射钩子共用该判断。
- 模块/APK 版本号升级：`v2.62 / 73`、`AiCompositionOnly 1.16.23 / 88`。
- 真机升级 v2.62 后 PackageManager 自动显示 `versionCode=88`、`versionName=1.16.23`，验证 `customize.sh` 旧包缓存清理在升级链路生效。

## 真机升级与运行验证
- 真机刷入 v2.62 并软重启后，PackageManager 显示 `versionCode=88`、`versionName=1.16.23`（旧包缓存自动清理生效），配置保留、无 `.need_reboot`。
- 重拍大师 HEIC 后进入相册编辑，LSPosed 日志确认 `editing content://...: palette (master=true)`；随后拍普通照片进入编辑，日志为 `palette (master=false)`，不会误判普通照片。
- 测试照片已删除，相机恢复照片模式。
- 补测大师成片调色盘完整编辑与保存：选择「清透」后保存生成 `IMG_20270101_222938.jpg`（8192×6144、约 8.0 MB），返回相册仍显示「大师」标签，无崩溃；测试原图与导出图已删除。
