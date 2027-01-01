# v2.55 回归记录

版本：模块 v2.55（versionCode 66），内置 APK 升级至 AiCompositionOnly 1.16.21（versionCode 86）。

## 变更：拍照自然模式关闭落日特调
- 新增 `native/natural/` 原生库 `libmuse_natural.so`：仅依赖 `liblog.so`、`libdl.so`、`libm.so`、`libc.so`，不依赖 `libc++_shared.so`，编译体积约 9 KB。
- 由相机进程的 Xposed 入口加载（`System.loadLibrary` / APK 内 `lib/arm64-v8a/libmuse_natural.so` / 模块目录回退），在自然模式开启且兼容校验通过时启动后台工作线程，轮询等待 `libOPAlgoCamHybridRaw.so` 并调用 JNI `applySunsetOff()`。
- 在 `libOPAlgoCamHybridRaw.so` 的 `TmcSunsetDetection::CheckSunset` 中解析 ELF 动态符号，定位唯一的 0.6 阈值比较（`mov/movk 0x3f19999a` 后接 `fcmp` 与 `cset wN, gt`），将 `cset wN, gt` 改写为 `mov wN, wzr`；命中数不为 1 时保持原厂不写内存。设备实测补丁位置 `+0xab66a0 (w8)`。
- `post-fs-data.sh` 与 `service.sh` 在自然模式开启时将 `persist.camera.hybridraw.SunsetEnhance` 置为 `1`，关闭或兼容失败时置为 `0`，跳过落日场景的橙黄饱和度增强；不再 Hook `__system_property_get`。
- `soften` 与 `gan_off` 所需参考符号/常量在 X8U 原厂库中不存在，本版不实现，避免误改其它算法路径。
- `scripts/verify_release.sh` 新增原生库与 APK 内库、`assets/native_init` 校验。

## 验证
- 本地：`sh -n` 通过；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.55`；`unzip -tq` APK 无错误；APK 内 `lib/arm64-v8a/libmuse_natural.so` 为 9048 bytes，ELF NEEDED 仅 `liblog.so`、`libdl.so`、`libm.so`、`libc.so`，导出仅 `native_init` 与 `Java_local_jiege_aicomposition_natural_NaturalNative_applySunsetOff`。
- 真机 `c751115e`（PKU110_17.0.2.300 / 相机 7.006.430）：`ksud module install` 安装 `muse_highpixel_v2.55_full.zip` 后软重启，`version=v2.55`、`versionCode=66`；属性 `natural_enable=1`、`natural_ok=1`、`compat_ok=1`、`persist.camera.hybridraw.SunsetEnhance=1`；设备端 `libmuse_natural.so` 为 9048 bytes，APK 为 3700945 bytes。
- 真机启动 `com.oplus.camera/.Camera`：LSPosed 日志出现 `[MuseNatural] native sunset hook requested`，logcat 出现 `MuseNatural: sunset comparison at +0xab66a0 (w8)` 与 `MuseNatural: sunset classifier off`；相机进程存活、界面正常、无 `FATAL EXCEPTION`。
