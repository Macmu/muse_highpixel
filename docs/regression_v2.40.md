# v2.40 回归记录

版本：模块 v2.40（versionCode 51），内置 APK 1.16.11（versionCode 76）。
完整包 `muse_highpixel_v2.40_full.zip` 43007452 bytes，SHA256 `03be81fe5e27a9a913664b068d6cf408d6f8d16fcdc033426379367107edb9e7`。

## 变更
- `module/bin/setconfig.sh` 在 `palette_enable=1` 且目标缺失时即时暂存旧版相册 SDK jar（`com.oplus.camera.unit.sdk.jar`，权限 root:root 0444），避免从关闭切到开启后必须软重启。
- WebUI 注入状态由单一 `muse` maps 判定扩展为“映射命中或最新 LSPosed 模块日志包含 `loading into com.oplus.camera`”，兼容只启用 LSPosed 的场景。
- WebUI 配置变体显示映射为中文文案（`POP + 移轴` 等）。
- README / module README 明确 4K120 滤镜保持原厂可选状态，不被模块置灰、弹提示或拦截；APK 版本不变（1.16.11 / 76）。

## 验证
- `sh -n module/bin/setconfig.sh` 通过；WebUI 内联脚本 `node --check` 与标签闭合检查通过。
- 真机软重启后 `module.prop` 为 v2.40（51）、`compat_ok=1`、`config_variant=cfg=.pop_tilt pb=.pop_tilt`、`.asset_stamp=v2.40:10157:1`。
- 相册旧版 SDK jar 存在：`/data/user/0/com.coloros.gallery3d/files/jiege_ipu/com.oplus.camera.unit.sdk.jar`，root:root 0444；APK MD5 `3a53d6fadeb4237ac61f66dc6f23e816`。
