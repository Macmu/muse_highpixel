# v2.56 回归记录

版本：模块 v2.56（versionCode 67），内置 APK 升级至 AiCompositionOnly 1.16.22（versionCode 87）。

## 变更：多视角复核整改
- 自然模式落日属性 fail-closed：`post-fs-data.sh` 每次开机先置 `persist.camera.hybridraw.SunsetEnhance=0`；`service.sh` 只在兼容校验、NoMount/回退 bind 挂载与自然调校 JSON 指纹校验全部成功后，于结尾置 1，失败/不匹配保持 0。
- `setconfig.sh` 切换 `natural_enable` 时同步清零 `natural_ok` 与 `SunsetEnhance`；新增 `module/uninstall.sh`，卸载时将 `SunsetEnhance` 置 0 恢复原厂落日增强。
- NoMount 美颜纹理暂存路径先合并原厂 `/odm/etc/camera/fb_model`，再覆盖 `beauty289` 的 60 个纹理，避免目录叠加隐藏原厂文件；fallback bind 路径保持原行为。
- `FeaturePrefs` 新增 `naturalRequested()`，自然模式原生库加载不再要求 `natural_ok`；原生线程等待 `natural_ok` 后再打补丁，消除相机在 service 完成前启动时的竞态；`naturalEnabled()` 仍要求 `natural_ok`。
- `NaturalHooks` 加载失败时在 LSPosed 日志输出具体异常；WebUI LSPosed 日志过滤补充 `MuseNatural`。
- `libmuse_natural.so`：按文件名精确匹配 `libOPAlgoCamHybridRaw.so`；工作线程 250ms 轮询 5 秒后切换到 1Hz，最多约 2 分钟，命中补丁或永久不匹配即退出；`workerStarted` 使用原子标记。
- `service.sh` 清理废弃键补充 `xpan_live_enable`；`verify_release.sh` 增加 `uninstall.sh` 语法检查、原生库不依赖 `libc++_shared.so` 与卸载属性恢复检查。

## 验证
- 本地：`sh -n` 通过（service/post-fs-data/setconfig/uninstall/customize）；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.56`；WebUI 内联脚本 `node --check` 通过。
- APK：`unzip -tq` 无错误；`lib/arm64-v8a/libmuse_natural.so` 为 11096 bytes，未压缩存储且 4KB 对齐，ELF NEEDED 仅 `liblog.so`、`libdl.so`、`libm.so`、`libc.so`，`llvm-nm -D` 仅导出 `native_init` 与 `Java_local_jiege_aicomposition_natural_NaturalNative_applySunsetOff`。
- 脚本模拟：临时模块副本执行 `setconfig.sh ... natural=0`，输出 `natural_enable=0`，属性写入 `natural_enable=0`、`natural_ok=0`、`SunsetEnhance=0`，并生成 `.need_reboot=1`。
- 真机：本机环境（云主机）无法连接真机 `192.168.1.100:45067`，本版尚未完成部署与真机复测；上机后需核对 `version=v2.56`、`natural_enable=1`、`natural_ok=1`、`SunsetEnhance=1`，及 logcat `MuseNatural: sunset classifier off`，并 A/B 对比普通拍照与落日场景。
