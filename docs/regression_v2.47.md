# v2.47 回归记录

版本：模块 v2.47（versionCode 58），内置 APK 1.16.15（versionCode 80）。

## 变更（复核整改第二批）
- `AiCompositionModeGate` 的 View 过滤加入 id 快速路径，减少全局 UI hook 在高频调用中的类名检查。
- `service.sh` 在关闭 POP 时清理 `files/pop_port` 与 `files/odm/.../pld_watermark` 并删除 `.asset_stamp`；启动时清理超过 24 小时的 `cache/muse_xpan_live`。
- WebUI 运行状态卡增加相册版本显示。
- 内置 APK 升级到 AiCompositionOnly 1.16.15（versionCode 80，MD5 `a0cdeb0889de1d770d52f37758a0e653`，3684471 bytes）。

## 验证
- `sh -n module/service.sh` 通过；APK 编译通过并部署，软重启后核对 `compat_ok=1`、`gallery_version` 与 WebUI 状态字段。
