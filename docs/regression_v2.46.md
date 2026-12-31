# v2.46 回归记录

版本：模块 v2.46（versionCode 57），内置 APK 1.16.14（versionCode 79）。

## 变更（复核整改第一批）
- P1-1：`service.sh` 在 NoMount 加载或 fallback bind 失败时调用 `abort_incompat`，清理 staged overlay、置 `compat_ok=0` 并退出，不再进入 POP 资源 staging 与 `mode_data.db` 修改。
- P1-3：`AiCompositionCloud` 将 YUV 帧处理拆为相机线程 `copyHwBufferToPlanes` 与云端 worker 的 `convertYuvPlanes` 像素转换；RGBA 仍走现有快速路径。
- P1-4：`HighPixelEffectsHooks` 超清模式名资源 ID 优先按资源名解析，硬编码 ID 仅作回退；`service.sh` 记录 `persist.sys.muse_highpixel.gallery_version`。
- P1-2：新增 `THIRD_PARTY_NOTICES.md`，README 不再声称全部为完整源码，标明 OEM/预编译资源边界。
- P2-1：云端线程池改为有界 `ThreadPoolExecutor(2,4,30s,queue=8,AbortPolicy)`，拒绝时丢弃并回收 bitmap/标记失败。
- P2-2：`FeaturePrefs` 的 `compat_ok` 默认改为 false；`post-fs-data.sh` 固定先写 0；`service.sh` 在 camera 版本与挂载均成功后才写 1。
- P2-3：service 轮询改为 2 秒间隔并缩短部分等待次数（相机版本 15 次/30s、NoMount 15 次/30s、app 30 次/60s、gallery 15 次/30s）。
- P2-4：`customize.sh` 和 `post-fs-data.sh` 对旧 `iso_gate<3200` 自动迁移写回 3200；`setconfig.sh` 改临时文件原子替换。
- P2-5：README Release 链接、LSPosed 作用域（相机+相册）、NoMount 流程、APK 版本说明同步修正。
- P2-6：Release workflow 移除 workflow_dispatch，仅 `v*` 标签触发，并校验 tag 与 `module.prop` 版本一致。
- P2-8：超清效果关闭时不为模式名安装全局 `Resources.getString/getText` hook。
- P3-1：WebUI 为 ISO 滑轨增加 `aria-label`，chip 增加 `role=button`、`tabindex`、`aria-pressed` 和 Enter/Space 键支持。
- P3-2：`setconfig.sh` 使用 `config.prop.tmp` 原子替换；`service.sh` 写入 `.boot_flags`，按开机基线计算 `.need_reboot`，改回原值会清除提示。
- P2-7：XPan 实况保存日志补充编码耗时（ms）。

## 验证
- `sh -n` 通过：`module/service.sh`、`module/post-fs-data.sh`、`module/bin/setconfig.sh`、`module/customize.sh`。
- `setconfig.sh` 独立回归：原子写入成功；pop 1→0 设置 `.need_reboot=1`，改回 1 后清除；输出字段正确。
- APK 1.16.14（versionCode 79，MD5 `cff9bf010d37ebb0bb8981c8b4eab6ea`）编译通过并部署；软重启后核对 `compat_ok=1`、`gallery_version`、`.boot_flags` 与模块日志。
