# v2.61 回归记录

版本：模块 v2.61（versionCode 72），内置 APK 保持 1.16.22（versionCode 87）。

## 测试发现与整改
- 定位 PackageManager 仍显示 `local.jiege.aicomposition` 1.13.9/49 的原因：`/data/system/package_cache/48957ebb48d5086c448b143f7b48b7183c550325/AiCompositionOnly-16-2099262063` 为 2026-12-25 的旧解析缓存，即使系统侧实际 APK 已为 1.16.22/87 且哈希一致，`dumpsys package` 仍复用旧版本。移除该缓存文件并软重启后，PackageManager 恢复显示 87/1.16.22。
- `customize.sh` 安装/升级时自动清理本模块的旧 `package_cache` 条目，避免后续升级再次出现版本显示滞后。
- WebUI `save()` 成功校验补充 `enable`，与其余开关一致。

## 验证
- 真机 `/data/adb/modules/muse_highpixel/config.prop` 保持全开，无 `.need_reboot`，`module.prop` 为 v2.61/72。
- 删除旧缓存并软重启后 `dumpsys package local.jiege.aicomposition` 显示 `versionCode=87`、`versionName=1.16.22`；PackageManager 重新生成该缓存条目。
- 本地 `sh -n`、WebUI 内联脚本 `node --check`、`sh scripts/verify_release.sh v2.61` 通过。
