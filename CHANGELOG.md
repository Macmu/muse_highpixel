# 更新日志

## v2.65 (versionCode 76) — 2027-01-02

### 精简遗留兼容与开机 I/O
- 移除当前 `.300` 基线不用的 X10 调色盘回退：删除 `payload/x10_basictone`、`payload/ipu/com.oplus.camera.unit.sdk.jar`、`libmuse_gallery_compat.so` / `libmuse_capture_compat.so` / `libmuse_palette_x10.so` / `libsharebuffer.so` 与 `assets/native_init`，删除 `PaletteHooks` Legacy Gallery 分支与重复哈希校验。
- 相册版本改为兼容门禁：`service.sh` 仅在相册为 `17.31.17` 时开放 `palette_enable`，不匹配时置 0 并记录日志；兼容基线常量集中到 `module/bin/compat.sh`；移除旧相册 jar 暂存与旧 jar 文件清理。
- 开机脚本不再计算 `libAlgoInterface.so`（60.5 MB）与 `libBasicTonePhoto.so` 的 SHA256，仅保留 POP 原生库 ABI 守卫哈希。
- `fb_model` 合并目录支持跨重启缓存：按模块版本与原厂指纹生成 stamp，命中时直接复用已合并目录，避免每次开机删除/重写约 124 MB；版本或指纹变化时重建。
- 内置 APK 升级到 AiCompositionOnly 1.16.26（versionCode 91）。


## v2.64 (versionCode 75) — 2027-01-01

### 移除拍照自然模式
- 删除自然模式全部实现：`AiCompositionOnly` 中的 `NaturalHooks` / `NaturalNative`、`libmuse_natural.so`、`native/natural` 源码、`module/payload/natural/conf_tuning_params.json`、原生日落 Hook 与相关资源打包项。
- 移除 `natural_enable` 配置键、WebUI 开关与状态行、`setconfig.sh` 参数、`.boot_flags` 字段、`post-fs-data.sh` / `service.sh` 的调校暂存与 SunsetEnhance 发布逻辑。
- 保留升级/卸载清理：旧 `config.prop` 中的 `natural_enable` 行自动删除；清理遗留 `natural_enable` / `natural_ok` 属性并将 `persist.camera.hybridraw.SunsetEnhance` 复位为 0，同时保留旧 NoMount/bind overlay 路径清理，恢复原厂落日增强与原厂调校。
- 内置 APK 升级到 AiCompositionOnly 1.16.25（versionCode 90）。


## v2.63 (versionCode 74) — 2027-01-01

### 大师成片识别收敛为当前相机字段
- 移除 `capture.mode=master` 旧判断，仅以当前相机保存的 `master.mode.preset.info` 扩展识别大师成片，不再保留不适用于当前基线的旧字段分支。
- `filter.info` 映射与编辑会话初始化统一使用新字段，普通照片/超清/自然模式无该扩展不会误判。
- 内置 APK 升级到 AiCompositionOnly 1.16.24（versionCode 89）。


## v2.62 (versionCode 73) — 2027-01-01

### 修复大师 HEIC 在相册调色盘中的身份识别
- 新版相册/相机保存的大师 HEIC 不再携带 `capture.mode=master`，仅保留 `master.mode.preset.info` 扩展；此前 `PaletteHooks` 只检查 `capture.mode`，导致编辑大师照片时 `masterPhoto=false`，大师 HDR 直通与 `_master.bin` 滤镜映射未生效。
- 新增 `master.mode.preset.info` 扩展回退识别，普通照片/超清/HDR 照片无该扩展，不会误判。
- WebUI、KernelSU 配置和其余模式下保持原行为；模块升级时继续通过 `customize.sh` 清理旧 PackageManager 包解析缓存。
- 内置 APK 升级到 AiCompositionOnly 1.16.23（versionCode 88）。


## v2.61 (versionCode 72) — 2027-01-01

### 测试整改：系统包缓存清理与 WebUI 主开关校验
- `customize.sh` 在安装/升级时清理 `/data/system/package_cache/*/AiCompositionOnly-*` 旧解析缓存，修复替换内置系统 APK 后 PackageManager 仍显示旧版本号（例如 1.13.9/49）的问题；重启后版本显示与实际 APK 一致。
- WebUI `save()` 成功校验补充主开关 `enable`，确保返回配置与界面所有开关一致。
- 内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.60 (versionCode 71) — 2027-01-01

### 测试整改：旧配置升级回填与 WebUI 保存校验补全
- `customize.sh` 升级保留旧 `config.prop` 时，补齐此前遗漏的 `enable=1`、`zoom_mode=native`、`ai_canvas=1024` 三个字段默认值，避免很旧配置缺少基础键时依赖运行时空值回落。
- WebUI `save()` 成功校验补充 `palette_enable`、`pop_enable`、`tilt_enable`、`video_filter_4k60_enable` 四项，确保返回结果与全部影像开关一致后才提示保存成功。
- 内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.59 (versionCode 70) — 2027-01-01

### 修复 WebUI 多行命令只取最后一行导致配置回显与开关状态失效
- KernelSU 3.3.2 的同步 `ksu.exec` 仅返回 stdout 最后一个非空行；此前 `cat config.prop` 只拿到 `log_level=1`，页面重开后所有影像功能开关回落到默认开启，看起来像保存无效并会再次保存覆盖已有关闭状态。
- WebUI `sh()` 将命令输出统一经 `tr '\n' '\r'` 折成单行，再在 JS 中还原换行；配置回显、模块版本、诊断与模块日志等多行输出均恢复正常。
- 内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.58 (versionCode 69) — 2027-01-01

### 修复自然模式保存后立刻切回原状态时的属性残留
- `setconfig.sh` 不再只在 `natural_enable` 与开机值不同时单向清零 `natural_ok` / `SunsetEnhance`；当目标值恢复到当前开机挂载状态时（例如关闭自然模式后未重启又切回开启），根据 `.natural_stock_ok` 与 `compat_ok` 恢复 `natural_ok=1` 与 `SunsetEnhance=1`，并正确清除 `.need_reboot`。
- 关闭目标状态或因兼容/指纹不匹配时依旧保持失败关闭（`natural_ok=0`、`SunsetEnhance=0`）。
- 内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.57 (versionCode 68) — 2027-01-01

### 启动时序优化：自然模式与美颜状态提前发布
- `service.sh` 在确认兼容性、NoMount/fallback 挂载成功后，立即根据 `.natural_stock_ok` / `.beauty_stock_ok` 发布 `natural_ok`、`beauty_ok` 与 `SunsetEnhance`，不再等待相机/相册应用目录解锁（最多 60+30 秒）。
- 消除冷启动解锁较晚时自然模式生效滞后及原生线程长时间等待的问题；`assets_ok` 仍在应用资源暂存完成后单独汇总发布。
- 内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.56 (versionCode 67) — 2027-01-01

### 多视角复核整改：自然模式状态机、资源合并与能耗收口
- 自然模式落日属性改为 fail-closed：`post-fs-data.sh` 每次开机先将 `persist.camera.hybridraw.SunsetEnhance` 置 0，仅当 `service.sh` 完成兼容校验、NoMount/bind 挂载与自然调校 JSON 指纹校验并确认 `natural_ok=1` 后才置 1；原厂调校不匹配或回退挂载失败时保持 0。
- `setconfig.sh` 切换 `natural_enable` 时立即清零 `natural_ok` 与 `SunsetEnhance`，避免待软重启期间原生 Hook 被跳过但仍残留落日增强关闭状态；新增 `uninstall.sh` 在卸载时恢复 `SunsetEnhance=0`。
- X9 美颜纹理包在 NoMount 暂存路径也先合并原厂 `fb_model` 再覆盖 60 个 payload 文件，避免目录覆盖隐藏原厂纹理；回退 bind 路径保持同样行为。
- 原生落日 Hook 改为按文件名精确匹配 `libOPAlgoCamHybridRaw.so`，工作线程先 250ms 轮询 5 秒、再 1Hz 轮询最多约 2 分钟，命中补丁或发现永久不匹配即退出，避免原 180 秒 5Hz 无效唤醒；`workerStarted` 改为原子保护。
- 内置 LSPosed 入口加载自然模式库失败时输出具体异常；自然模式请求不依赖 `natural_ok` 才启动原生库，由原生侧等待 `natural_ok` 生效，消除开机服务尚未完成时的竞态；WebUI 调试日志过滤补充 `MuseNatural`。
- 清理脚本兼容与发布校验：`service.sh` 同步清理废弃键 `xpan_live_enable`；`verify_release.sh` 增加卸载脚本语法检查、原生库不含 `libc++_shared.so` 与卸载属性恢复检查。
- 内置 APK 升级到 AiCompositionOnly 1.16.22（versionCode 87）。


## v2.55 (versionCode 66) — 2027-01-01

### 拍照自然模式：原生日落特调关闭
- 新增 `native/natural` 原生库 `libmuse_natural.so`，由相机进程的 Xposed 入口加载并启动后台工作线程等待 `libOPAlgoCamHybridRaw.so`；仅在自然模式开启且兼容校验通过时生效。
- 在 `libOPAlgoCamHybridRaw.so` 的 `TmcSunsetDetection::CheckSunset` 中定位唯一的 0.6 阈值比较，将 `cset wN, gt` 改写为 `mov wN, wzr`，使 AI 落日分类器恒不命中；定位不唯一或缺失时保持原厂。
- 模块启动脚本在自然模式开启时将 `persist.camera.hybridraw.SunsetEnhance` 置为 `1`，关闭时恢复为 `0`，跳过落日场景的橙黄饱和度增强；不再额外 Hook `__system_property_get`。
- `soften`（guided-filter eps）与 `gan_off`（Stage2 超长焦 AI 超分）所需的参考符号/常量在 X8U 原厂库中不存在，本版不实现，避免误改其它算法路径。
- 内置 APK 升级到 AiCompositionOnly 1.16.21（versionCode 86）。


## v2.54 (versionCode 65) — 2027-01-01

### 拍照自然模式（Experimental）
- 参考 OmniCam NaturalConfig 的字段处理规则，基于 X8U 原厂 `/odm/etc/camera/conf_tuning_params.json` 生成 `module/payload/natural/conf_tuning_params.json`：将 `EnhanceNetParamsSet` 下 7 组拍照场景的 `BlendWeight` / `MaskWeight` 共 49 个字段清零，关闭普通拍照 EnhanceNet AI 细节混合。
- `post-fs-data.sh` 新增 `natural_enable`（默认 1）：启用前校验原厂调校 JSON SHA256（`8ed3611d...`），通过后经 NoMount 将调校副本暂存到 `system/odm/etc/camera/conf_tuning_params.json`；指纹不匹配时保持原厂并记录日志。
- `service.sh` 无 NoMount 回退路径新增该文件的 bind 挂载；新增 `persist.sys.muse_highpixel.natural_enable` / `natural_ok`，并在 `assets_ok` 中反映资源缺失。
- WebUI 影像功能扩展新增「拍照自然模式」开关（需软重启），运行状态卡新增「自然模式」；`setconfig.sh` 支持第 13 个 `natural_enable` 参数并纳入 `.need_reboot` / `.boot_flags`；`customize.sh` 自动补默认值 1。
- X8 Ultra 原厂 JSON 不含 X9 Ultra 参考实现的 `usmStrength*`、`lceStrength*`、`highZoomLceContrastParam`、`hightZoom200MLceParm` 及 `EnhanceNetJDDGANParamsSet`，本版未伪造这些字段；`soften`（guided-filter eps）、`sunset_off` 与 `gan_off` 需要原生 Hook，尚未在 X8U 上实现。
- 内置 APK 保持 AiCompositionOnly 1.16.20（versionCode 85）。


## v2.53 (versionCode 64) — 2027-01-01

### X9 美颜纹理包移植
- 合入参考模块 `beauty289` 的 60 个 X9 `fb_model` 脸部美颜纹理到 `module/payload/beauty289/`；仅替换纹理，不包含 native 代码、AI 网络或 shader。
- `post-fs-data.sh` 增加 `beauty_enable`：启用前校验原厂 `libFaceBeautyPre.so`、`libOPAlgoCamFaceBeautyCap.so` 与 `fb_model/100_pre.bin` SHA256；通过后经 NoMount 将纹理合入 `system/odm/etc/camera/fb_model`。
- `service.sh` 在无 NoMount 回退路径下合成原厂+`beauty289` 的 `merged/fb_model` 并 bind 挂载；失败时回滚并记录日志；新增 `persist.sys.muse_highpixel.beauty_ok`。
- WebUI 影像功能扩展新增「X9 美颜纹理包」开关（需软重启），`setconfig.sh` 支持第 12 个 `beauty_enable` 参数并纳入 `.need_reboot` 与 `.boot_flags`；`customize.sh` 自动补默认值 1。
- `THIRD_PARTY_NOTICES.md` 与 README 补充 `payload/beauty289` 来源和无再分发授权提示。


## v2.52 (versionCode 63) — 2027-01-01

### 复核整改第七批：RGBA 线程减负、DB 备份保护与 CI 构建检查
- 灵感构图 RGBA 路径的黑帧扫描从相机回调线程移到云端 worker；相机线程只保留硬件包装/缩放拷贝。
- `mode_data.db` 删除重建前备份失败时不再删除原数据库，改为保留现状并写日志。
- 新增 `scripts/verify_release.sh` 并接入 Release workflow；新增 CI workflow，在 push/PR 上检查脚本/APK 完整性并从源码编译 release APK。
- 内置 APK 升级到 AiCompositionOnly 1.16.20（versionCode 85）。


## v2.51 (versionCode 62) — 2027-01-01

### 复核整改第六批：相册兼容标识、XPan 编码缓存与签名说明
- `service.sh` 增加 `gallery_ok`：相册版本为 `17.31.17` 时为 1，否则为 0；WebUI 相册版本旁显示已验证/未验证状态。
- `XpanDevelopingVideo.encoderSize()` 缓存 MediaCodecList 编码尺寸查询结果，避免每次 XPan 拍摄重复遍历编码器。
- 新增 `keystore.properties.example` 与 README「发布签名」说明。
- 内置 APK 升级到 AiCompositionOnly 1.16.19（versionCode 84）。


## v2.50 (versionCode 61) — 2027-01-01

### 复核整改第五批：XPan 编码性能与当前验收清单
- `XpanDevelopingVideo.Renderer` 缓存 GL uniform/attrib location，减少每帧 `glGetUniformLocation/glGetAttribLocation` 查询；GL 错误检查只在首帧执行一次，减少每帧 GPU 同步开销。
- 新增 `docs/acceptance_v2.50.md` 当前验收清单；`module/README.md` 更新验收引用并补充相册版本/资源状态说明。
- 内置 APK 升级到 AiCompositionOnly 1.16.18（versionCode 83）。


## v2.49 (versionCode 60) — 2027-01-01

### 复核整改第四批：YUV 生命周期、资源状态与发布签名准备
- `AiCompositionCloud.copyYuvPlanes()` 在相机线程将 helper 返回的 YUV 平面复制为独立 ByteBuffer，worker 不再依赖相机 HardwareBuffer 生命周期。
- `service.sh` 增加 `assets_ok` 状态：POP 资源不完整、相机/相册应用目录不可用或调色盘 SDK jar 缺失时置 0；WebUI 运行状态卡新增「资源状态」。
- 删除废弃 `xpan_live_enable` 配置键及属性写入：`customize.sh`、`post-fs-data.sh`、`setconfig.sh`、`service.sh`、默认 `config.prop`、README 同步清理；旧配置中的该键在开机/升级时移除。
- `build.gradle.kts` 支持根目录 `keystore.properties` 存在时自动使用 release 签名；未提供时保持 debug 签名兼容旧安装。
- 内置 APK 升级到 AiCompositionOnly 1.16.17（versionCode 82）。


## v2.48 (versionCode 59) — 2027-01-01

### 复核整改第三批：云端 IPC 隔离、挂载回滚与资源解析时机
- `AiCompositionCloud` 拆分执行器：worker 使用有界 `CLOUD_POOL`，阻塞云端 IPC 使用独立 `IPC_POOL`，session 关闭使用独立单线程 `CLOSE_POOL`，避免 worker 等待同一池任务造成饥饿；队列满时回收 bitmap 并返回失败。
- `service.sh` fallback bind 记录已成功目标到 `.bound_targets`，挂载失败时逆序 `umount -l` 回滚并删除 staged overlay；NoMount 加载失败时尝试 `module unload`。
- `mode_data.db` 重建前先备份到 `module/mode_data.db.bak`（权限 600）。
- `HighPixelEffectsHooks` 模式名资源 ID 改为首次 `Resources.getString/getText` 回调时用当前 `Resources` 懒解析资源名，避免应用上下文尚未创建时退回硬编码 ID。
- WebUI ISO chip/slider 同步更新 `aria-pressed`，chip 增加 `:focus-visible` 焦点样式。
- 内置 APK 升级到 AiCompositionOnly 1.16.16（versionCode 81）。


## v2.47 (versionCode 58) — 2026-12-31

### 复核整改第二批：交互性能、资源清理与状态展示
- `AiCompositionModeGate` 的全局 `setVisibility`/`setAlpha`/`onAttachedToWindow` 过滤增加 id 快速路径，非目标 View 不再执行类名判断，降低相机 UI 高频调用开销。
- 关闭 POP 后 `service.sh` 清理已复制的 `files/pop_port` 与 `files/odm/.../pld_watermark` 资源，并删除 `.asset_stamp`，避免长期占用应用存储。
- `service.sh` 清理超过 24 小时的 `cache/muse_xpan_live` 残留文件。
- WebUI 运行状态卡新增「相册版本」显示（读取 `persist.sys.muse_highpixel.gallery_version`）。
- 内置 APK 升级到 AiCompositionOnly 1.16.15（versionCode 80）。


## v2.46 (versionCode 57) — 2026-12-31

### 复核整改第一批：稳定性、兼容门禁、性能与交付
- 修复 `service.sh` 兼容门禁失败路径：NoMount 加载或回退挂载失败后立即停止并清理 staged overlay，不再继续改动 POP 资源和相机 `mode_data.db`。
- `FeaturePrefs` 的 `compat_ok` 改为默认关闭；`post-fs-data.sh` 固定先写 0，只有 `service.sh` 校验相机版本与挂载成功后才写 1；新增 `persist.sys.muse_highpixel.gallery_version` 记录相册版本。
- 灵感构图 YUV 帧处理拆分为相机线程复制平面、云端工作线程做像素转换，避免逐像素转码阻塞预览回调；云端线程池改为有界（2–4 线程、队列 8），队列满时丢弃新帧并计入失败。
- 超清模式名资源 ID 改为优先按资源名解析，仅保留原 ID 作为回退；关闭超清效果时不再安装全局 `Resources` 名称 hook。
- ISO 旧配置低于 3200 时在安装升级和 `post-fs-data.sh` 阶段自动迁移写回；`setconfig.sh` 改为临时文件 + 原子替换，并按开机基线计算 `.need_reboot`，改回原值可清除待重启提示。
- 下载文档改指 GitHub Releases；修正 README 的 LSPosed 作用域（相机 + 相册）和 NoMount 流程说明；新增 `THIRD_PARTY_NOTICES.md` 说明预编译/OEM 资源边界。
- Release workflow 限定仅 `v*` 标签触发，并在打包前校验标签与 `module.prop` 版本一致。
- WebUI 为 ISO 滑轨补充 `aria-label`，chip 补充 `role=button`、`tabindex`、`aria-pressed` 与 Enter/Space 操作。
- 内置 APK 升级到 AiCompositionOnly 1.16.14（versionCode 79）。


## v2.45 (versionCode 56) — 2026-12-31

### 同步 XPan 显影实况固定开启后的说明文案
- `module.prop` 描述改为「XPan 实况（固定开启）」，并改为「其余功能独立开关可还原」。
- README 的开关与恢复原厂说明补充「除固定开启的 XPan 显影实况外」。
- 内置 APK 保持 AiCompositionOnly 1.16.13（versionCode 78），无功能代码改动。


## v2.44 (versionCode 55) — 2026-12-31

### XPan 显影实况改为固定开启，WebUI 移除开关
- WebUI「影像功能扩展」移除「XPan 显影实况照片」一行，不再显示该开关；相关生效提示同步清理。
- `FeaturePrefs` 中 XPan 显影实况只受兼容门禁控制，不再读取开关属性；`service.sh` / `post-fs-data.sh` 固定同步 `xpan_live_enable=1`，旧配置中的 0 也会被忽略。
- `setconfig.sh` 固定写入 `xpan_live_enable=1`，旧缓存 WebUI 传 0 也不会关闭功能。
- 内置 APK 升级到 AiCompositionOnly 1.16.13（versionCode 78）。


## v2.43 (versionCode 54) — 2026-12-31

### ISO 滑轨下限收敛到 3200，均衡档居中
- 移除 3200 以下的 ISO 门限设置，滑轨范围改为 3200–6400（原厂保守档 3200、均衡档 4800、激进档 6400）。
- 4800 恰好位于滑轨中点，刻度改为 `3200 原厂`、`4800`、`6400` 三档并与滑轨对齐。
- `setconfig.sh` 与 WebUI 对低于 3200 的旧配置统一收敛到 3200。


## v2.42 (versionCode 53) — 2026-12-31

### WebUI ISO 数值居中
- ISO 门限面板上方的数值与标签改为相对整个滑轨水平居中，修正此前 `4800 ISO` 读数贴在左侧、视觉重心偏左的问题。


## v2.41 (versionCode 52) — 2026-12-31

### 横屏移轴缩放时方向闪烁修复
- 原因：相机在双指缩放时会持续更新移轴角度，手指夹角轻微抖动使 `rotateAngle` 在 90° 上下浮动；原实现用 `±0.5°` 硬阈值判断是否补偿，跨过阈值时输出角度瞬间相差 90°，导致上下模糊/左右模糊来回跳变。
- `TiltShiftHooks` 改为带迟滞的状态锁：处于 90° 邻域时持续补偿，角度明确离开到 0/180° 邻域才切回；横屏旋转变化时重置状态。缩放抖动不再造成方向闪烁。
- 保持冷启动横屏约 90°（补偿）与方向切换后约 180°（不补偿）两种原有正确行为。

### 验证
- APK 1.16.12（versionCode 77，MD5 `38c77c57f0c7f88301963c1afa45f96e`）编译通过并部署，软重启后 `compat_ok=1`。
- 角度抖动模拟：围绕 90° 的 ±0.4° 抖动下旧阈值多次在补偿/不补偿间切换，新迟滞逻辑保持恒定补偿；180° 邻域保持不补偿。


## v2.40 (versionCode 51) — 2026-12-31

### 收尾优化
- 旧版相册（<17.24.80）调色盘 SDK jar：`setconfig.sh` 在开启 `palette_enable=1` 时立即补齐 `files/jiege_ipu/com.oplus.camera.unit.sdk.jar`，不再需要等软重启后由 `service.sh` 暂存。
- WebUI 注入状态判定同时参考 Zygisk `muse` 库映射与 LSPosed 最新模块日志中的 `loading into com.oplus.camera`，避免只开 LSPosed 时误报“未注入”。
- WebUI 配置变体由原始 `cfg=.pop_tilt pb=.pop_tilt` 转为可读文案（如 `POP + 移轴`）。
- 文案修正：4K120 滤镜保持原厂可选状态，模块不额外置灰、弹提示或拦截；原 APK 1.16.11（versionCode 76）保持不变。

### 验证
- `sh -n module/bin/setconfig.sh`、WebUI `node --check` 通过；真机软重启后 `compat_ok=1`、`.asset_stamp=v2.40:10157:1`，相册 SDK jar 存在且权限为 root:root 0444。


## v2.39 (versionCode 50) — 2026-12-31

### 人像模式移除灵感构图入口
- `AiCompositionModeGate` 的允许模式收敛为普通拍照（`common` / `photo`），移除 `portrait`；人像模式不再显示“辅助构图/灵感构图”按钮，AI 构图引擎在人像模式也不接收帧或发起云端请求。
- `AiCompositionModeGate.installCamera` 继续在人像模式隐藏 `ai_composition_switch_button` / guide 按钮，但保留原生美颜入口与虚化等能力。

### 验证
- 真机部署 APK 1.16.11（versionCode 76，MD5 `3a53d6fadeb4237ac61f66dc6f23e816`）并软重启，`compat_ok=1`。
- 人像模式 uiautomator 不再出现 `辅助构图` / `ai_composition_switch_button`，`camera_menu_left_enter_button`（美颜已开启）仍正常显示；日志确认 `mode=portrait allowed=false`。
- 普通拍照仍保留原允许分支（`common` / `photo`）。


## v2.38 (versionCode 49) — 2026-12-31

### 日志、死代码与配置清理
- `AiComposition` 的逐帧探针、round start、focus guard、tracker、lens apply check 等过程日志改为仅在详细档输出；精简档保留初始化、明确失败与关键结果，降低默认日志量与写入开销。
- 删除 `PopHooks` 中已不再调用的 `hideGuides` / `restoreGuides` / `hiddenGuides` / `guideGen` 及相关导入，减少无效字段和死代码。
- `service.sh` / `post-fs-data.sh` 清理旧版本遗留的 `pop_sdr_style`、`pop_high_pixel`、`xpan_clean_enable` 注释行；真机旧 `config.prop` 已清理干净。

### 验证
- 真机软重启后 `compat_ok=1`、`config_variant=cfg=.pop_tilt pb=.pop_tilt`、`.asset_stamp=v2.38:10157:1`，旧配置注释清理完成，`service.log` 无错误。
- 模式往返回归：横屏 POP 切到人像后，“辅助构图”与 `camera_menu_left_enter_button`（美颜已开启）正常恢复显示。
- 模块 v2.38（versionCode 49），内置 APK 1.16.10（versionCode 75），APK MD5 `fe0ec9334d5d41752f18e72e5a4bdd6a`。


## v2.37 (versionCode 48) — 2026-12-31

### 工程与兼容性
- 发布完整包不再纳入 Git 跟踪：`.gitignore` 忽略 `dist/*_full.zip`、`dist/archive/` 与 `porting/`，减少后续每次发版的仓库膨胀。
- `service.sh` 收紧兼容判断：系统 Build 匹配但 30 秒内读不到相机版本时，`compat_ok` 保持 0 并跳过覆盖加载，不再当作兼容继续注入。
- `post-fs-data.sh` 将生效配置变体写入 `persist.sys.muse_highpixel.config_variant`，WebUI 不再依赖可能被日志等级关闭的 `bind.log` 读取配置变体。
- `post-fs-data.sh` / `service.sh` 改用 `chmod -R u=rwX,go=rX` 替代逐文件 `find -exec chmod`；POP 资源暂存增加模块版本/UID 戳记 `.asset_stamp`，版本未变时跳过约 12MB 的重复复制、chown 与 restorecon。
- 灵感构图云端链路改为共享缓存线程池，并按 `log_level` 分级输出：精简档仅保留失败/关键日志，详细档才输出每次尝试与焦段处理过程。

### WebUI
- 提升亮暗主题次要文字对比度与标签/说明最小字号，降低亮色下小字发灰问题。
- 开关改为可聚焦的透明覆盖输入并补充 `aria-label`，Toast 适配底部安全区，保存按钮增加 700ms 防连点禁用。
- 灵感构图诊断改读最新 `modules_*.log`（无则回退 `verbose_*.log`），新增“钩子状态”汇总行，模块日志包含 `MuseAiGate`。

### 验证
- `service.sh`、`post-fs-data.sh` 通过 `sh -n`；WebUI 内联脚本通过 `node --check` 与标签闭合检查。
- 真机软重启后 `compat_ok=1`，`config_variant=cfg=.pop_tilt pb=.pop_tilt`，`.asset_stamp=v2.37:10157:1`；APK MD5 `5fbe6a45f0eaa2e63a122b719e58e2c4` 与仓库一致。
- POP 柔光选择后关闭面板复测：灵感构图与美颜按钮均未出现（保留带快速 id 过滤的 `setAlpha` 守卫，避免移除后按钮借透明度动画复现）。
- WebUI 钩子状态正则对真实模块日志匹配：POP/移轴/4K60/XPan/超清/调色盘/灵感/门控均命中。


## v2.36 (versionCode 47) — 2026-12-31

### 恢复 POP 滤镜原厂 Lottie 胶囊
- 按用户要求恢复每个滤镜各自的原厂 Lottie 胶囊动画与光效资源，撤回 v2.33–v2.34 的扁平深色胶囊替换。
- 恢复 `module/payload/apk_resources/json` 下全部 22 个 `filter_retro_*.json` 为原厂版本（胶囊选中/未选中动画 18 个、底光/边框光效 4 个）。
- 移除 `PopHooks` 中 `PopCardDrawable` 与 `Resources.getDrawable` 的资源替换 hook，静态卡片恢复相机原生 `filter_retro_*_normal/selected` 图片。
- 保留 v2.33 的 POP 柔光隐藏灵感构图入口修复与 v2.35 的 POP 左下角美颜按钮隐藏修复。

### 验证
- 真机软重启后 `compat_ok=1`，模块与相机私有目录的 `filter_retro_basic_capsule_selected_item_anim.json` 恢复为 755,994 bytes 原厂资源；日志无 `POP filter card style hook installed`。
- POP 模式截图确认选中 CC 胶片为蓝色光效胶囊，NC/NH 等未选中项恢复各自的暗色/彩色光晕；左下角无美颜按钮、微距按钮保留。
- 模块 v2.36（versionCode 47），内置 APK 1.16.8（versionCode 73）。


## v2.35 (versionCode 46) — 2026-12-31

### POP 左下角美颜按钮串页修复
- POP（retroCamera）模式下强制隐藏 `camera_menu_left_enter_button`（相机原生“美颜”左下角入口），避免其偶发恢复显示并覆盖同位置的 `macro_switch_button` 微距按钮。
- 在 `AiCompositionModeGate` 增加独立的左下角控件识别与处理：`setVisibility`、`onAttachedToWindow`、`setAlpha` 三个路径在 POP 模式下一律置为 GONE，并在切换进 POP 时遍历视图树立即隐藏；切回照片/人像等允许模式时按原逻辑恢复，不影响这些模式的美颜入口。

### 验证
- 真机软重启后 `compat_ok=1`，日志显示 `left=2131296569` 已解析；POP 模式 uiautomator 中不再出现 `camera_menu_left_enter_button` / `美颜已关闭`，`macro_switch_button`（微距已开启）保留且左下角显示正常。
- POP 柔光选择后仍不出现“辅助构图”按钮，微距按钮保持可见。
- 模块 v2.35（versionCode 46），内置 APK 1.16.7（versionCode 72）。


## v2.34 (versionCode 45) — 2026-12-31

### POP 滤镜卡选中动画与样式收尾
- 修正选中滤镜时选项框先收窄再恢复的问题：胶囊 Lottie 改为与静态卡片完全同尺寸、同圆角、同底色的完整胶囊，不再使用内缩的 197×69 形状；切换全程宽度保持一致。
- 选中/未选中过渡动画中不再出现旧边框残影、背景短时消失或遮住文字的情况；18 个胶囊 Lottie 与 4 个底光/边框 Lottie 统一输出与静态卡片一致的深色胶囊或透明。
- 滤镜卡样式改为更克制的深色胶囊：未选中 `#1F1F1F` 底 + 1px `#303030` 细边；选中 `#2D2926` 暖深底 + 1.75px `#FF9F4A` 细描边，降低棕底厚边带来的突兀感。

### 验证
- 真机软重启后 `compat_ok=1`，录制 POP 滤镜切换过程逐帧检查：选中框全程等宽，无收窄、无背景消失、文字清晰无上下遮罩。
- 模块 v2.34（versionCode 45），内置 APK 1.16.6（versionCode 71）；POP 柔光下隐藏灵感构图入口的修复保留。


## v2.33 (versionCode 44) — 2026-12-31

### POP 滤镜卡样式统一
- 相机自带的 18 张 `filter_retro_*_normal/selected` 金属光泽背景图改为统一的简洁胶囊：未选中深灰底 `#242424`、细灰描边；选中暖深底 `#382E26`、琥珀描边 `#FF9F4A`，不再按滤镜显示不同光斑/渐变。
- 对应 18 个胶囊 Lottie 与 4 个选中底光/边框/CCD 光效 Lottie 同步改为同色胶囊或透明，点击切换时不再闪出金色光效。

### POP 柔光下隐藏灵感构图入口
- 修复 POP 模式选择柔光（弱/中/强）后灵感构图按钮重新出现的问题。
- `AiCompositionModeGate` 除继续拦截 `setVisibility` 外，新增 `onAttachedToWindow` 与 `setAlpha` 守卫，对后创建界面中默认可见的 `ai_composition_switch_button` 立即隐藏；照片/人像等允许模式保持放行。

### 验证
- 真机软重启后 `compat_ok=1`，POP 滤镜卡变为统一的深色胶囊与琥珀选中描边，无金属渐变/光斑。
- POP 柔光选「中」「弱」后界面均不再出现「辅助构图」或 `ai_composition_switch_button`。
- 模块 v2.33（versionCode 44），内置 APK 1.16.5（versionCode 70）。


## v2.32 (versionCode 43) — 2026-12-31

### 相机模式改名
- 将高像素模式显示名从「哈苏超清」缩短为「超清」，同时覆盖模式名与快捷方式名两处官方字符串资源。
- 改名通过 `Resources.getString/getText` 钩子实现，仅在 `highpixel_effects_enable=1` 时生效，不修改相机 APK 本体。
- WebUI 卡片、说明文字与配置注释同步改为「超清」。

### 验证
- 真机进入该模式后界面文本显示「超清」，仍为 5000 万像素模式，日志与门禁正常。

## v2.31 (versionCode 42) — 2026-12-31

### 清理非官方手工选项
- 确认 XPan「取景净化」不是官方功能，删除 `XpanCleanHooks` 及相关符号、配置键、属性与 WebUI 开关；XPan 取景框羽化与负片显影动画全部恢复官方原样。
- 删除「影像功能扩展」中两个非官方手工口：POP SDR 风格、POP 后置高像素输出，以及对应的 `PopHooks` 钩子与属性；POP 保持官方默认风格与输出路径。
- 保留官方功能开关（相册调色盘、POP、移轴、4K60 滤镜、哈苏超清效果）与 XPan 显影实况照片模块功能。
- `setconfig.sh` 保存参数精简为 11 项；升级后旧 `config.prop` 中的废弃键由启动脚本自动清理。

### 验证
- APK 1.16.3（versionCode 68）编译通过并部署，软重启后 `compat_ok=1`；相机日志确认 POP/XPanLive 钩子正常且无取景净化钩子。
- 旧配置键清理与新保存脚本在设备实测通过。

## v2.30 (versionCode 41) — 2026-12-31

### 灵感构图焦段说明重构
- 长段落拆为结构化分档卡片：优先原生按 1x 主摄 / 3x 长焦 / 6x 潜望三行展示适用区间、调优档与最高数码变焦。
- 优先官方改为官方阶梯与最近对焦保护两行说明，减少扫读负担。
- 底部仅保留跨档不硬跳、对焦失败自动降档与构图取向的简短说明。

### 验证
- 脚本语法与本地 Chromium 移动端渲染检查通过；新版 WebUI 已部署到设备并核对 MD5。

## v2.29 (versionCode 40) — 2026-12-31

### WebUI 视觉重构
- 建立统一设计体系：卡片 20px 圆角、分区图标、标题与说明两级层次、12px 卡片间距、按钮/标签/状态块统一样式。
- 运行状态改为双列状态块；功能设置项补充标题与说明层级，并为 POP、移轴、4K60、哈苏超清增加「需软重启」标签。
- ISO 门限独立子面板，所有选择题改为分段式控件；操作区拆分保存主按钮、重开相机/相册双列次按钮和软重启警示按钮。
- 诊断与三组日志改为折叠卡片，默认页面更紧凑；完整保留原有控件 ID、保存与状态刷新逻辑。
- 亮暗自动主题与纯色状态栏一体底保持不变，页面限宽 560px 居中适配平板/桌面。

### 验证
- 内联脚本语法、HTML 结构、ID 完整性检查通过；本地 Chromium 亮暗主题移动端截图无控制台错误。
- 新版 WebUI 与 `module.prop` 已部署到设备并核对 MD5。

## v2.28 (versionCode 39) — 2026-12-31

### WebUI 亮暗自动主题
- WebUI 通过 `prefers-color-scheme: light/dark` 自动跟随系统亮暗模式，无需手动切换。
- 亮色底 `#ffffff`、暗色底 `#000000`，同步 `meta name="theme-color"`（亮暗分别声明）与 `html`/`body` 纯色底；增加 `viewport-fit=cover` 顶部安全区内边距，状态栏与页面底色连成一体。
- 全部颜色收敛到 CSS 变量，补齐浅色主题下的卡片、边框、开关、滑杆、标签、日志区和 Toast 配色。

### 验证
- WebUI 内联脚本 `node --check` 通过；新版 `webroot/index.html` 与 `module.prop` 已部署到设备，MD5 与仓库一致。

## v2.27 (versionCode 38) — 2026-12-31

### WebUI 与状态提示
- WebUI 新增「调试日志」三档选择（关闭 / 精简 / 详细），保存时把 `log_level` 作为第 14 参数传给 `setconfig.sh`，状态卡实时显示日志等级。
- WebUI 新增「生效状态」：修改 POP、移轴、4K60 滤镜或哈苏超清效果开关后由 `setconfig.sh` 写入 `.need_reboot`，界面显示「待软重启」；`service.sh` 启动后清除标记恢复「已生效」。
- `setconfig.sh` 仅在配置类开关实际变化时写标记，仅改 ISO / 日志等级等无需重启项不会误报。

### 兼容状态
- `service.sh` 在 NoMount `nm module load` 失败、或回退 bind 挂载失败与目标缺失时将 `compat_ok` 置 0，不再出现挂载失败仍显示兼容的状态。

### 验证
- 脚本语法与 WebUI 脚本语法校验通过；设备软重启后 `compat_ok=1`、NoMount 加载正常，预置 `.need_reboot` 启动后清除。
- 设备实测 `setconfig.sh` 日志等级切换与 `.need_reboot` 标记生成均符合预期，测试后配置与属性已恢复。

## v2.26 (versionCode 37) — 2026-12-31

### 移轴横屏方向
- `TiltShiftHooks` 将横屏补偿从“所有角度补 90 度”改为双状态判定：`rotateAngle` 模 180° 为 90°（±90°）时补 90°，为 0°（180° 倍数，App 已补偿）时保持不变；横屏 90°/270° 均适用，斜向角度保持原值。
- 显示旋转读取增加 250ms 缓存，减少逐帧取 DisplayManager 的开销。

### XPan 显影实况
- 移除全局 `requestedAt/requestedWall/composedFor/largestArea` 单例状态，改为逐次快门的 `CaptureContext` 队列（上限 8，60 秒过期，取消标记），避免快速连拍互相覆盖和错配。
- 保存任务限制在途数量（最多 2 个），队列满时丢弃并回收 clean 位图；压缩完成 `src.jpg` 前提前回收原始 ARGB 位图，降低连拍峰值内存。
- 拍摄落盘按 `mDate` FIFO 匹配未附加上下文；`cleanPhoto` 优先使用精确 `ctx.wall` 的 clean/plain 目录，失败再回退窗口扫描；已完成路径去重。

### 热路径与功耗
- `FeaturePrefs` 改为 1 秒 TTL 的不可变快照缓存，一次读取全部 `persist.sys.muse_highpixel.*` 属性，预览与滤镜钩子不再每帧反射 `SystemProperties`。
- 灵感构图预览探针 `yb.o3.M2` 仅在照片/人像白名单模式运行；`M` 字段按 presenter 变化缓存，`CompositionStateMachine` 仅在会话活动时逐帧更新；`FocusGuard` 新增 400ms 新鲜度门控的预览帧回退入口，reader 仅在构图会话期间记录。
- POP 柔焦 `FilterIpuAdapter.drawFrame` 与 `FilterProcessUnitSDK.drawPreview` 增加 POP 上下文门控；柔焦字段与方法反射结果缓存复用，字段查找补齐父类遍历（修复 `mRequestEntities` 声明在 `BaseProcessUnitSDK` 导致 `soft-focus-temp` 安装失败的问题）。

### 哈苏超清 50MP 与效果门控
- 8 个 `oplus_camera_config*` 变体恢复 `capture_defer.support=1`，由 `HighPixelEffectsHooks` 在运行时 hook `sa.d.b()`，仅当当前模式为 `highPixel` 时返回 false，普通照片/人像/录像/POP 模式保留原厂延迟拍照路径。
- `hookBeautyModel` 仅在所有 `highpixel_effects_enable=1` 时执行 `highPixel -> common` 重映射；关闭时先走原厂调用，仅当原厂调用抛异常才使用 common 参数回退调用，避免关闭开关后仍残留高像素美颜效果。

### 验证状态
- 最终 APK 1.16.2（versionCode 67）已部署并通过软重启由相机进程加载；POP 柔焦 `soft-focus-temp` 不再报字段缺失。
- 已验证：`capture_defer=1` 配置下哈苏超清直出 `8192×6144` 50MP，普通照片回落 `4096×3072` 正常；`highpixel_effects_enable=0` 真实属性态进入哈苏超清正常出 50MP 无异常。
- 已验证：移轴竖屏保持原角度，横屏 ROTATION_90 与 ROTATION_270 均得到 `a=-4.712389->-3.1415925`（r=1/r=3）补偿 90°，预览恢复上下虚化；180° 已补偿态由 `isQuarterTurn` 判定保持，未取得该状态实机角度样本。
- 已验证：XPAN 单拍与连续第二拍均完成 `live photo saved (1516x4096)`、内含 MotionPhoto，临时缓存清空；POP 胶片滤镜切换与预览无异常；照片模式显示灵感构图、高像素/POP/移轴/XPAN 均隐藏。
- 测试照片已清理，相关属性与旋转设置已恢复。

## v2.25 (versionCode 36) — 2026-12-31

### 配置与兼容门禁修复
- 修复 `setconfig.sh` 将 `log_level` 误拼到 `highpixel_effects_enable` 行导致关闭哈苏超清开关被回落到 1 的问题；`post-fs-data.sh` 和 `service.sh` 启动时会自动清洗历史错误行。
- WebUI 保存校验新增 `highpixel_effects_enable` 回写检查，并明确普通拍照 25MP 触发增强独立于哈苏超清 50MP 的文案；保留 Zygisk 25MP 原生增强主干不变。
- 相机版本兼容门禁前移：无 NoMount 时的回退 bind 挂载从 `post-fs-data.sh` 移到 `service.sh`，通过 `7.006.430` 校验后才执行；版本不匹配时删除已暂存的 `system/odm` 覆盖，不再出现覆盖生效但钩子关闭的半失效状态。

### 影像管线归位
- 灵感构图底层增加模式门禁：`runCompositionStreaming`、云端结果回注和镜头回查只允许照片/人像白名单模式；切换离开白名单模式会取消在途请求并释放相机失败回调。
- POP 兼容钩子限定到 POP 上下文：闪光灯配置桥接、传感器模式回退缓存、柔焦 `getLightFlowStep` 温度回退、快门几何修正、seamless blur 空值兜底不再全局作用于其他模式。
- 移轴横屏方向修正从仅 90 度竖条扩展为所有清晰带角度补 90 度，修复斜向移轴预览与成片方向不一致。
- 相机调色盘默认配方回退限定到已支持的调色盘滤镜名单，避免无调色数据的滤镜也显示调色盘控件。
- 所有 `oplus_camera_config*` 变体统一下发 `capture_defer.support=0`，高像素 50MP 路径不因关闭哈苏超清效果或切换 POP/移轴配置而回到延迟合成。

### 稳定性与日志
- 钩子诊断日志接入 `log_level`：默认精简等级不再输出 FocusGuard 每 4 秒对焦明细、镜头表、移轴掩码细节、XPan 例行回调和 POP 传感器修复明细；详细日志需 `log_level=2`。
- `customize.sh` 升级保留配置时补齐 `log_level` 默认值。

### 真机验证
- WebUI 保存脚本实测写入 `highpixel_effects_enable=0` / `log_level=1` 可被正确解析；历史错误行清洗命令在设备验证通过。
- 哈苏超清直接出片：拍摄后 5.9 秒落盘 5,252,762 bytes HEIF 8192×6144，无 12.5MP quick JPEG 中间态。
- 哈苏超清开启实况实拍：成片 `8192×6144` JPEG 约 25.1MB，包含 `MotionPhoto` 与视频数据，50MP 与实况可共存。
- 灵感构图门禁：照片可见按钮，视频/大师/POP/哈苏超清/移轴均隐藏；日志模式与 allowed 状态匹配。
- POP 实拍 5888×4416 HEIF 正常；移轴横屏角度映射日志正常。
- 默认 `log_level=1` 下无 FocusGuard 对焦明细刷屏；测试后相册恢复基线。

## v2.24 (versionCode 35) — 2026-12-31

### 灵感构图入口模式门禁
- 新增 `AiCompositionModeGate`：仅在照片/人像模式允许灵感构图入口显示，视频、大师、POP、哈苏超清等模式强制隐藏；切换模式后按白名单恢复/隐藏，修复旧 POP 隔离逻辑离开 POP 时无条件恢复按钮导致的跨模式误显。
- 真机验证模式日志与 UI：照片/人像显示，视频/大师/POP/哈苏超清隐藏，从 POP/视频切回照片自动恢复。

### 哈苏超清 50MP 落盘修复
- 将 `.hp` 配置的 `com.oplus.high.livephoto.picturesize` 调整为 8192x6144，使哈苏超清拍照请求规格为 50MP。
- 关闭 `.hp` 配置的 `com.oplus.camera.feature.capture_defer.support`，避免高像素成片先写 12.5MP quick JPEG 后转后台延迟合成、切模式即中断只留 12.5MP 的问题；关闭后哈苏超清直接写出 8192x6144 HEIF（实拍约 5.3MB，5.7 秒落盘）。
- 实测拍摄后立即切回照片模式，成片仍为 8192x6144 HEIF；普通照片模式回归正常（5888x4416 HEIF）。
- 弃用直接禁用 highPixel quick jpeg 的 hook（会导致高像素拍摄无输出），已回退。

## v2.23 (versionCode 34) — 2026-12-31

### XPan 实况修复
- 修复 `Storage.updateQuick` 回调时 `mPath` 为空、MediaStore `_data` 不可见导致 XPan 实况静默不附加的问题：增加 `mTitle` + `DCIM/Camera` 路径兜底。
- 修复实况附加与延迟 `markPlain` 任务在同一单线程队列中的时序竞争：附加任务延后到 `PLAIN_AFTER_MS + 1.5s` 之后执行。
- 实拍验证 `live photo saved (4096x1516, clip 784x2160 HEVC)`，成片后清理对应 `xpan_live` plain/底图缓存与过期临时编码文件。

### 回归结果
- XPan：通过（修复后）。
- POP：通过（最终成片 HEIF 5888×4416 / 约 12MB，后台落盘延迟较长）。
- 移轴：通过（`aps_algo_tilt_shift` 生效，成片正常）。
- 相册调色盘 / 色彩风格：通过（风格列表与双击调色入口正常）。
- 哈苏超清 50MP：明亮室内盒体场景仍落盘 4096×3072 JPEG（约 2.98MB），50MP HEIF 未复现，待户外强光复测。

## v2.22 (versionCode 33) — 2026-12-31

### 日志分级
- `config.prop` 新增 `log_level=0/1/2`（关闭 / 精简默认 / 详细）。
- `post-fs-data.sh` 与 `service.sh` 接入日志等级：默认精简只写启动摘要、兼容门禁、配置变体、告警与完成结果；详细模式额外输出 abi 哈希、staged、bound、pop assets 等例行信息；关闭模式不写脚本日志。
- WebUI 状态卡新增“日志等级”显示。

### 验收收口
- 新增 `docs/acceptance_v2.22.md`，固化安装门禁、配置矩阵、影像功能、日志等级、自动化检查与回退流程。
- 冒烟脚本升级为 v2.22，新增日志等级与精简日志校验。

## v2.21 (versionCode 32) — 2026-12-31

### XPan 稳定性
- XPan 显影实况的快门音频编码结果按进程缓存，避免每次拍摄重复解码/编码 Ogg 快门声。
- XPan 显影实况成功写入后清理对应的 `muse/xpan_live` 高像素底图缓存目录，避免 50MP 级临时图长期占用应用私有存储。
- 附带清理 `muse_xpan_live` 中超过保留时限的临时编码文件。

### WebUI 诊断
- 新增“模块与钩子日志”卡片，汇总 `bind.log`、`service.log` 以及 LSPosed 中 Muse 系列钩子日志，便于直接判断挂载、兼容门禁与各扩展是否生效。
- 修正录像滤镜说明文案，与 4K120 保持原厂策略一致。

### 评估与验证
- 哈苏超清 50MP 落盘评估：在室内场景连续两次拍摄，文件在约 1.1–1.3 秒内直接稳定写入为 4096×3072 JPEG（约 2.78MB，扩展名 `.heic`），18 秒内未出现延迟覆盖或二次回填；此前 50MP HEIF 8192×6144 成片在当前场景未复现，判断与原厂高像素算法在暗光/室内条件下的降档或保存链路有关，模块侧未做额外干预。
- Zygisk 依赖确认：模块 `zygisk/arm64-v8a.so` 依赖的 `libc++_shared.so` 由系统 `/odm/lib64/libc++_shared.so` 提供，相机进程已正常映射 `libmuse_photo_v2.so` / `libmuse_trigger139.so`，无需额外打包 1.2MB 运行时库。
- payload 重复文件仅约 1.2MB 且分属不同目标目录，继续保留以兼容 `.104/.201` 固件调色盘回退；native 库保持 strip 后的精简版本。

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
