# v2.48 回归记录

版本：模块 v2.48（versionCode 59），内置 APK 1.16.16（versionCode 81）。

## 变更（复核整改第三批）
- `AiCompositionCloud` 拆分 `CLOUD_POOL`（worker）、`IPC_POOL`（云端阻塞调用）与 `CLOSE_POOL`（session 关闭），消除 worker 等待同池 callTask 的线程饥饿风险。
- `service.sh` fallback bind 记录成功目标到 `.bound_targets`，失败时 `umount -l` 回滚；NoMount 加载失败尝试 module unload；入口清理陈旧 `.bound_targets`。
- `mode_data.db` 删除重建前先备份到模块目录 `mode_data.db.bak`。
- `HighPixelEffectsHooks` 资源名解析移到首次 `Resources` hook 回调，使用当前 Resources 懒解析并记录解析结果日志。
- WebUI ISO 滑轨/chip 同步 `aria-pressed`，补充焦点样式。

## 验证
- `sh -n module/service.sh` 通过；APK 1.16.16（versionCode 81）编译通过并部署，软重启后启动相机验证资源 ID 解析日志与无异常。
