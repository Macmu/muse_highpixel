# X8 Ultra 影像能力补全（muse_highpixel）

基于 `muse_highpixel` 唯一主干的增量整合模块（原生兼容 NoMount VFS 注入），适配 OPPO Find X8 Ultra（`PKU110`，Android 17 `.300`，相机 `com.oplus.camera` `7.006.430`，相册 `com.coloros.gallery3d` `17.31.17`）：

1. **普通拍照 25MP 触发增强（原主干，独立于哈苏超清 50MP）**：Zygisk 注入 `libmuse_photo_v2.so` / `libmuse_trigger139.so`，只影响普通拍照低 ISO 场景的 25MP 触发决策，WebUI 可调启用开关与 ISO 门限（2000–6400），不影响哈苏超清 50MP 管线。
2. **AI 灵感构图（原主干）**：内置 `AiCompositionOnly` 1.15.0 LSPosed 模块，支持原生/官方焦段策略、云端上传精度切换与诊断面板。
3. **相册调色盘 / 色彩风格（`palette_enable`）**：在 `com.coloros.gallery3d` 启用 ColorOS 色彩风格编辑；`.300` 自动识别并保留原厂原生 `libBasicTonePhoto.so`（`PaletteSCLut`），`.104/.201` 自动回退内置 X10 桥接；支持大师照片无损透传与二次编辑。
4. **POP / 复古相机模式（`pop_enable`）**：移植 X9U 官方 `retro_camera_mode`，字段级增量合入配置（保留全部 4 个灵感构图 VendorTag，零 GR 夹带），合并挂载官方 23 个 POP LUT（原厂 `qing_tou.bin` / `hu_po.bin` 优先不覆盖）与 `setting_Retro` / `pld_watermark` / `apk_resources`，并按 ABI SHA256 守卫挂载 `libmsnativefilter.so`。
5. **官方移轴模式（`tilt_enable`）**：移植 X9U 官方 `tilt_shift_mode`（后置五摄 + `com.oplus.camera.feature.tilt.shift` + `mode_data.db` 一次性自动重建 + `TiltShiftPhotoMode` NV12 用例与 `aps_algo_tilt_shift` 成片注入），不破坏 `.300` 原厂加密决策配置与 25MP 高像素 Hook。
6. **普通录像 4K/60fps 滤镜解锁（`video_filter_4k60_enable`）**：解除普通录像（`commonVideo`）4K 与 60fps 下普通 `.bin` 滤镜的分辨率回落限制；高于 60fps（如 4K120）保持原厂冲突策略，不再额外置灰或拦截。
7. **XPan 显影实况照片 & 取景净化（`xpan_live_enable` / `xpan_clean_enable`）**：XPan 拍照自动合成带原厂快门声的 2.5s 负片显影实况照片（相机 XPAN 界面本身没有实况开关，开关在模块 WebUI）；可选开启取景净化去除遮罩羽化与显影动画（默认关闭以保留经典体验）。
8. **哈苏超清滤镜、调色盘与柔光（`highpixel_effects_enable`）**：X8U 的高像素模式与 X9 的哈苏超清是同一个 `highPixel` 模式；开启后把原厂 `com.oplus.camera.hasselblad.super.definition.support` 置 1，相机模式列表中“高像素”显示为“哈苏超清”（仍为 5000 万像素路径），并补齐普通滤镜、调色盘预览/成片与柔光入口。

当前模块版本 **v2.27**（versionCode 38），内置 **AiCompositionOnly 1.16.2**（versionCode 67）。适配基线：`PKU110_17.0.2.300` 与相机 `7.006.430`，不匹配时自动保持原厂配置并在日志/属性中标记（`persist.sys.muse_highpixel.compat_ok=0`）。

补充说明：
- 关闭 `highpixel_effects_enable` 时，若仍开启 POP 或移轴，protobuf 会切换到 `.pop.nohp` / `.tilt.nohp` / `.pop_tilt.nohp` 变体，POP / 移轴继续生效，高像素模式恢复原厂“高像素”定义，不会残留哈苏超清项。
- WebUI 运行状态卡会显示兼容基线、模块版本、当前配置变体、挂载方式（NoMount VFS / 无 NoMount 时的 bind 回退）、日志等级与生效状态（待软重启 / 已生效），提供调试日志三档选择，并提供带二次确认的软重启按钮。
- 没有 NoMount 时会回退到对已存在目标文件的 bind 挂载，缺失目标会写入 `bind.log` 并跳过。

## 安装与作用域

完整验收清单见 `docs/acceptance_v2.22.md`。

1. 在 KernelSU 管理器刷入 `muse_highpixel_v2.27_full.zip`，执行一次软重启（`ksud soft-reboot`）。
2. 在 LSPosed 管理器中确认「muse_highpixel 影像增强」(`local.jiege.aicomposition`) 作用域同时勾选：
   - `com.oplus.camera`（相机）
   - `com.coloros.gallery3d`（相册）
3. 模块升级时 `customize.sh` 自动保留现有 WebUI 设置并补齐新增开关默认值。

## 独立开关与恢复原厂

在 KernelSU WebUI（或 `config.prop`）可独立控制（全部关闭即恢复 `v2.17` 原厂基线）：
- `palette_enable=1/0`：相册调色盘 / 色彩风格
- `pop_enable=1/0`、`pop_sdr_style=0/1`、`pop_high_pixel=0/1`：POP 复古相机模式及其 SDR / 高像素子选项
- `tilt_enable=1/0`：官方移轴模式（切换后软重启自动同步 `mode_data.db`）
- `video_filter_4k60_enable=1/0`：普通录像 4K/60fps 滤镜解锁
- `xpan_live_enable=1/0`：XPan 显影实况照片
- `xpan_clean_enable=0/1`：XPan 取景净化（默认关闭）
- `highpixel_effects_enable=1/0`：哈苏超清滤镜 / 调色盘 / 柔光
- `log_level=0/1/2`：脚本日志等级，0 关闭、1 精简（默认）、2 详细
