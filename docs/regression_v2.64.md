# v2.64 回归记录

版本：模块 v2.64（versionCode 75），内置 APK AiCompositionOnly 1.16.25（versionCode 90）。

## 改动
- 移除拍照自然模式全部代码与资源：Java 自然模式 Hook / 偏好字段、原生落日补丁库 `libmuse_natural.so`、`native/natural` 源码、`module/payload/natural/conf_tuning_params.json`、WebUI 开关与状态行、`setconfig.sh` 参数、`.boot_flags` 字段、`post-fs-data.sh`/`service.sh` 调校暂存与 SunsetEnhance 发布逻辑。
- 升级/卸载清理：删除旧 `config.prop` 的 `natural_enable` 行；清理 `persist.sys.muse_highpixel.natural_enable`/`natural_ok` 并复位 `persist.camera.hybridraw.SunsetEnhance=0`；保留旧 `/odm/etc/camera/conf_tuning_params.json` NoMount/bind 清理路径，恢复原厂调校。
- 内置 APK 升级到 AiCompositionOnly 1.16.25（versionCode 90）。

## 本地构建与校验
- `sh -n` 检查全部模块脚本与 `smoke_check.sh` 通过；WebUI 内联脚本 `node --check` 通过。
- 清理构建 `./gradlew :app:clean :app:assembleRelease` 成功；APK 为 `1.16.25 / 90`，包内无 `libmuse_natural.so`，`assets/native_init` 仅保留 gallery/capture 两个库。
- `sh scripts/verify_release.sh v2.64` 通过；完整包 `dist/muse_highpixel_v2.64_full.zip` 大小 `44050163` bytes，SHA256 `0b79ff6c9b097fbfda1cf391b4770d4952ac789414f7176b38c3dbb59fae093b`。

## 真机升级与运行验证
- 真机刷入 v2.64 并软重启后，模块显示 `v2.64 / 75`，PackageManager 显示 `1.16.25 / 90`。
- 升级保留原 WebUI 配置且旧 `natural_enable` 键已删除；`persist.sys.muse_highpixel.natural_enable=0`、`natural_ok=0`、`persist.camera.hybridraw.SunsetEnhance=0`。
- `/odm/etc/camera/conf_tuning_params.json` 为原厂哈希 `8ed3611deb9f08d708be1072f07f7eaa236038ba49a7b99ddc34b71a7bf8a270`，未暂存自然模式调校；模块目录无 `libmuse_natural.so`、`payload/natural` 与相关遗留文件，WebUI 无 natural 引用。
- `scripts/smoke_check.sh` 全部 22 项通过；相机可正常启动进入照片模式，无 FATAL 或 `MuseNatural` 相关异常日志。
