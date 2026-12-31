# 高像素触发增强 + AI 灵感构图 + 调色盘 / POP（muse_highpixel）

基于 `muse_highpixel` 唯一主干的增量整合模块（兼容 NoMount），适配 OPPO Find X8 Ultra（PKU110，Android 17，相机 `com.oplus.camera` `7.006.430`）：

1. **高像素触发增强**：Zygisk 向 `com.oplus.camera` 注入 `libmuse_photo_v2.so` 与 `libmuse_trigger139.so`，提高普通拍照自动触发 25MP 超清链路的几率，WebUI 可调 ISO 门限。
2. **AI 灵感构图**：内置 `AiCompositionOnly` 1.14.0 LSPosed 模块，支持原生/官方焦段策略、云端上传精度切换与诊断面板。
3. **相册调色盘 / 色彩风格（可独立开关）**：在 `com.coloros.gallery3d` 启用 ColorOS 色彩风格编辑（兼容 Gallery 17.24.80+ 融合管线与旧版 P010 管线），挂载 `x10_basictone` 资源与 `com.oplus.camera.unit.sdk.jar`，并支持大师照片无损透传与二次编辑。
4. **POP / 复古相机模式（可独立开关）**：移植 X9U 官方 `retro_camera_mode`，字段级增量合入 `oplus_camera_config` / `camera_unit_feature_config.protobuf` / `camera_unit_config`（保留全部灵感构图 4 个 VendorTag，零 GR 夹带），合并挂载官方 23 个 POP LUT（原厂 `qing_tou.bin` / `hu_po.bin` 优先不被覆盖）与 `setting_Retro` / `pld_watermark` / `apk_resources`，并按 ABI SHA256 守卫决定是否挂载 `libmsnativefilter.so`。

当前模块版本 **v2.18**（versionCode 29），内置 **AiCompositionOnly 1.14.0**（versionCode 61）。

## 安装与作用域

1. 在 KernelSU 管理器刷入 `muse_highpixel_v2.18_palette_pop.zip`，执行一次软重启（`ksud soft-reboot`）。
2. 在 LSPosed 管理器中确认「muse_highpixel 影像增强」(`local.jiege.aicomposition`) 作用域同时勾选：
   - `com.oplus.camera`（相机）
   - `com.coloros.gallery3d`（相册）
3. 模块升级时 `customize.sh` 自动保留原有 WebUI 设置并补齐新增开关默认值。

## 独立开关与恢复原厂

在 KernelSU WebUI（或 `config.prop`）可独立控制：
- `palette_enable=1/0`：关闭后不加载调色盘 Hook 与 native 桥接、清理暂存 SDK jar，恢复原厂相册。
- `pop_enable=1/0`：关闭后回退基线配置文件（保留高像素与 AI 灵感构图），跳过 POP 资源与 Hook。
- `pop_sdr_style=0/1`：默认 Ultra HDR，开启后切换 POP SDR 风格（含 P010 → JPEG 兼容）。
- `pop_high_pixel=0/1`：后置非人像 POP 使用普通模式高像素输出。
