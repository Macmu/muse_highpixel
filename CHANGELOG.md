# 更新日志

## v2.20 (versionCode 31) — 2026-12-31

### 稳定性与兼容门禁
- 启动阶段按 `ro.build.display.id` 匹配 `PKU110_17.0.2.300` 设置兼容标记 `persist.sys.muse_highpixel.compat_ok`，不匹配时清空 `system/odm` 叠加层并保持原厂相机配置。
- `FeaturePrefs` 全部扩展开关默认关闭，只有兼容基线通过且 `config.prop` 显式开启时才启用，避免版本漂移后误挂载。
- `service.sh` 增加 build id 与相机版本 `7.006.430` 校验（最多 30 秒等待 `dumpsys` 就绪后再判定），不匹配时跳过 POP / mode_data / 相册资源 staging。
- `post-fs-data.sh` 提前同步全部 `persist.sys.muse_highpixel.*` 属性，修复门禁判定前属性未就绪导致特性被误关的问题。
- 无 NoMount 时的 fallback 改为 `bind_existing`，仅在目标已存在时逐个绑定并记录日志，缺失目标不再整体失效。

### 影像功能修复
- 哈苏超清效果入口符号解析改为按调用关系识别真实 `BaseMode.e7`，移除硬编码旧符号；符号缓存升级为 v4。
- 新增 `VideoMode.getSupportFunction` 符号解析，全部录像滤镜钩子改为按 presenter 当前 mode 判定，不再依赖模式切换事件，直接进入录像模式时也生效。
- 录像是 4K/60fps 滤镜解锁保持原范围；4K120 恢复原厂滤镜入口与冲突策略，不再置灰、弹提示或拦截选择。
- 4K120 之前的问题已明确为不额外处理，保留原厂行为。

### 配置与包体
- 关闭 `highpixel_effects_enable` 但启用 POP / 移轴时，改用 `.pop.nohp` / `.tilt.nohp` / `.pop_tilt.nohp` 配置变体，只保留 POP / 移轴扩展，高像素恢复原厂“高像素”，避免哈苏超清配置残留。
- XPan 显影实况的快门音频编码结果按进程缓存，避免每张照片重复解码/编码。
- native 库执行 `llvm-strip --strip-unneeded` 精简符号体积。

### WebUI 与诊断
- 状态卡新增兼容基线、模块版本、配置变体、挂载方式展示。
- 新增“软重启”按钮（二次确认后调用 `/data/adb/ksu/bin/ksud soft-reboot`）。
- 明确各开关生效方式：POP / 移轴 / 哈苏超清 / 4K60 滤镜需软重启，XPan / ISO / 构图重开相机，相册调色盘重开相册。
