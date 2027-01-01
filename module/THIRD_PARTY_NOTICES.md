# 第三方资源与二进制说明

本仓库的自研 Java/LSPosed、WebUI、脚本与部分构建脚本按根目录 `LICENSE`（GPL-3.0）发布。以下内容目前是预编译二进制或来自设备/OEM 的资源，仓库中没有对应的完整源码或再分发授权说明，发布者需要自行确认权利与 GPL 义务：

- `module/zygisk/arm64-v8a.so`：Zygisk 注入库（预编译）。
- `module/lib/libmuse_photo_v2.so`、`module/lib/libmuse_trigger139.so`：高像素触发增强原生库（预编译）。
- `module/payload/x8u-fix/libmsnativefilter.so`、`module/payload/tilt/libCaptureBokeh.so`：从目标设备/固件提取或移植的原生库。
- `module/payload/ipu/com.oplus.camera.unit.sdk.jar`：OPPO/ColorOS 相机 SDK jar。
- `module/payload/beauty289/`：从参考模块带入的 X9 脸部美颜纹理（fb_model，60 个文件）；仅替换纹理，不包含 native 代码、AI 网络或 shader。
- `module/payload/natural/conf_tuning_params.json`：基于 X8 Ultra 原厂 `conf_tuning_params.json` 按参考模块 NaturalConfig 规则生成的调校副本（仅改写 EnhanceNet 权重字段）。
- `module/payload/meishe_lut/`、`module/payload/setting_Retro/`、`module/payload/pld_watermark/`、`module/payload/apk_resources/`、`module/payload/tilt/oplus_camera_preview_decision_config.json`、`module/config/` 中的 OEM 配置与资源：来自 X8 Ultra / X9U / X10 固件或相机 APK。
- `AiCompositionOnly/app/src/main/assets/aiunit_bridge.dex` 由 `AiCompositionOnly/tools/aibridge/build.py` 生成，不纳入 Git。

处理建议：
1. 为自研原生库补齐可复现的源码与构建脚本；
2. 对 OEM jar、LUT、配置、图片等确认是否允许公开再分发；如不允许，应改为安装时从用户设备提取或不随仓库/Release 分发；
3. 在 Release 说明中明确哪些文件是第三方/OEM 资产，并附上适用的许可或 NOTICE；
4. 确认 GPL-3.0 覆盖范围仅限自研部分，还是包含上述二进制。
