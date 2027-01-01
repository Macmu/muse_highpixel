# X8 Ultra 影像能力补全（muse_highpixel）

> 仓库包含自研部分源码；第三方 OEM 资源、LUT、jar 与预编译二进制的来源/授权边界见 [`../THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

基于 `muse_highpixel` 唯一主干的增量整合模块（原生兼容 NoMount VFS 注入），适配 OPPO Find X8 Ultra（`PKU110`，Android 17 `.300`，相机 `com.oplus.camera` `7.006.430`，相册 `com.coloros.gallery3d` `17.31.17`）：

1. **普通拍照 25MP 触发增强（原主干，独立于哈苏超清 50MP）**：Zygisk 注入 `libmuse_photo_v2.so` / `libmuse_trigger139.so`，只影响普通拍照低 ISO 场景的 25MP 触发决策，WebUI 可调启用开关与 ISO 门限（3200–6400），不影响哈苏超清 50MP 管线。
2. **AI 灵感构图（原主干）**：内置 `AiCompositionOnly` 1.16.22 LSPosed 模块，支持原生/官方焦段策略、云端上传精度切换与诊断面板。
3. **相册调色盘 / 色彩风格（`palette_enable`）**：在 `com.coloros.gallery3d` 启用 ColorOS 色彩风格编辑；`.300` 自动识别并保留原厂原生 `libBasicTonePhoto.so`（`PaletteSCLut`），`.104/.201` 自动回退内置 X10 桥接；支持大师照片无损透传与二次编辑。
4. **POP / 复古相机模式（`pop_enable`）**：移植 X9U 官方 `retro_camera_mode`，字段级增量合入配置（保留全部 4 个灵感构图 VendorTag，零 GR 夹带），合并挂载官方 23 个 POP LUT（原厂 `qing_tou.bin` / `hu_po.bin` 优先不覆盖）与 `setting_Retro` / `pld_watermark` / `apk_resources`，并按 ABI SHA256 守卫挂载 `libmsnativefilter.so`。
5. **官方移轴模式（`tilt_enable`）**：移植 X9U 官方 `tilt_shift_mode`（后置五摄 + `com.oplus.camera.feature.tilt.shift` + `mode_data.db` 一次性自动重建 + `TiltShiftPhotoMode` NV12 用例与 `aps_algo_tilt_shift` 成片注入），不破坏 `.300` 原厂加密决策配置与 25MP 高像素 Hook。
6. **普通录像 4K/60fps 滤镜解锁（`video_filter_4k60_enable`）**：解除普通录像（`commonVideo`）4K 与 60fps 下普通 `.bin` 滤镜的分辨率回落限制；4K120 的滤镜选项保持原厂可选状态，模块不额外置灰、弹提示或拦截。
7. **XPan 显影实况照片（固定开启）**：XPan 拍照自动合成带原厂快门声的 2.5s 负片显影实况照片；相机 XPAN 界面本身没有实况开关，WebUI 不提供开关，模块内固定启用；取景框与显影动画保持官方原样。
8. **超清滤镜、调色盘与柔光（`highpixel_effects_enable`）**：X8U 的高像素模式与 X9 的哈苏超清是同一个 `highPixel` 模式；开启后把原厂 `com.oplus.camera.hasselblad.super.definition.support` 置 1，相机模式列表中“高像素”显示为“超清”（仍为 5000 万像素路径），并补齐普通滤镜、调色盘预览/成片与柔光入口。
9. **X9 美颜纹理包（`beauty_enable`）**：通过 NoMount VFS 或 fallback bind 合并挂载 X9 `fb_model` 脸部美颜纹理（60 个文件）；仅替换纹理，不替换 native 库、AI 网络或 shader。启用前校验 X8U 原厂 `libFaceBeautyPre.so`、`libOPAlgoCamFaceBeautyCap.so` 与 `fb_model/100_pre.bin` 的 SHA256，不匹配时自动保持原厂纹理并记录日志。
10. **拍照自然模式（`natural_enable`）**：参考 OmniCam 自然模式思路，基于 X8U 原厂 `/odm/etc/camera/conf_tuning_params.json` 生成调校副本，将 `EnhanceNetParamsSet` 内全部 `BlendWeight` / `MaskWeight` 置 0，关闭普通拍照 EnhanceNet AI 细节混合；同时通过原生日落 Hook 关闭 AI 落日分类与 SunsetEnhance 饱和度增强；不改变原厂色调、HDR、白平衡与镜头策略。启用前校验原厂调校 JSON 的 SHA256，不匹配时保持原厂并记录日志；需软重启生效。

当前模块版本 **v2.61**（versionCode 72），内置 **AiCompositionOnly 1.16.22**（versionCode 87）。适配基线：`PKU110_17.0.2.300` 与相机 `7.006.430`，不匹配时自动保持原厂配置并在日志/属性中标记（`persist.sys.muse_highpixel.compat_ok=0`）。

补充说明：
- 关闭 `highpixel_effects_enable` 时，若仍开启 POP 或移轴，protobuf 会切换到 `.pop.nohp` / `.tilt.nohp` / `.pop_tilt.nohp` 变体，POP / 移轴继续生效，高像素模式恢复原厂“高像素”定义，不会残留超清项。
- WebUI 运行状态卡会显示兼容基线、相册版本、资源状态、模块版本、当前配置变体、挂载方式（NoMount VFS / 无 NoMount 时的 bind 回退）、日志等级与生效状态（待软重启 / 已生效），提供调试日志三档选择，并提供带二次确认的软重启按钮。
- 没有 NoMount 时会回退到对已存在目标文件的 bind 挂载，缺失目标会写入 `bind.log` 并跳过。
- 自然模式通过 `persist.camera.hybridraw.SunsetEnhance` 控制落日增强，卸载模块时 `uninstall.sh` 会自动置 0 恢复；若直接禁用模块且此前开启自然模式，可执行 `setprop persist.camera.hybridraw.SunsetEnhance 0` 后重启相机恢复原厂落日增强。

## 安装与作用域

当前版本验收与回归记录见 `docs/regression_v2.61.md`。

1. 在 KernelSU 管理器刷入 `muse_highpixel_v2.61_full.zip`，执行一次软重启（`ksud soft-reboot`）。
2. 在 LSPosed 管理器中确认「muse_highpixel 影像增强」(`local.jiege.aicomposition`) 作用域同时勾选：
   - `com.oplus.camera`（相机）
   - `com.coloros.gallery3d`（相册）
3. 模块升级时 `customize.sh` 自动保留现有 WebUI 设置并补齐新增开关默认值。

## 开关与恢复原厂

在 KernelSU WebUI（或 `config.prop`）可独立控制（除固定开启的 XPan 显影实况外，关闭其余开关即恢复 `v2.17` 原厂基线）：
- `palette_enable=1/0`：相册调色盘 / 色彩风格
- `pop_enable=1/0`：POP 复古相机模式（保持官方默认输出与风格）
- `tilt_enable=1/0`：官方移轴模式（切换后软重启自动同步 `mode_data.db`）
- `video_filter_4k60_enable=1/0`：普通录像 4K/60fps 滤镜解锁
- XPan 显影实况照片固定开启，不再保留独立配置键或 WebUI 开关
- `highpixel_effects_enable=1/0`：哈苏超清滤镜 / 调色盘 / 柔光
- `beauty_enable=1/0`：X9 美颜纹理包（fb_model，仅换纹理；需软重启）
- `natural_enable=1/0`：拍照自然模式（关闭 EnhanceNet AI 细节混合与落日特调；需软重启）
- `log_level=0/1/2`：脚本日志等级，0 关闭、1 精简（默认）、2 详细
