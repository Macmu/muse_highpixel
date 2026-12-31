# v2.26 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。
最终构建：AiCompositionOnly 1.16.2（versionCode 67），模块 v2.26（versionCode 37）。

## 构建与加载
- `assembleRelease` 通过：内置 APK 3,700,859 bytes，MD5 `59d309fe08d8c73b9a4db15532874b74`。
- 完整包 `muse_highpixel_v2.26_full.zip` 43,007,459 bytes，SHA256 `8d5b032575af3e144b2d9d986f86d2fe1d6f7808c1c5ecdba27fc8f7665b64bd`。
- 最终 1.16.2 APK 部署至 `/data/adb/modules/muse_highpixel/system/app/AiCompositionOnly/AiCompositionOnly.apk`，执行 `ksud soft-reboot` 软重启；重启后 `compat_ok=1`、`log_level=1`、NoMount 加载成功。
- 重启后相机进程 28117/29832 加载 1.16.2，日志出现 `capture_defer scoped`、`beauty model guard hooked=20`、`MuseXpanLive installed`、`MuseTilt installed`。
- POP 柔焦修复验证：1.16.2 启动日志不再出现 `soft-focus-temp failed: NoSuchFieldException mRequestEntities`；dexdump 确认 `mRequestEntities` 位于基类 `BaseProcessUnitSDK`、`mPreviewSDK` 位于 `FilterProcessUnitSDK`，父类字段遍历生效。

## 哈苏超清与 capture_defer 作用域
- 8 个配置变体已恢复 `capture_defer.support=1`，设备 `/odm/etc/camera/config/oplus_camera_config` 确认 `"Value": "1"`。
- 哈苏超清 50MP 直出：`IMG20261231191641.heic` 6144×8192、4,514,296 bytes；证明 `highPixel` 模式下运行时 `sa.d.b()` 返回 false 生效，未退回 12.5MP。
- 普通照片模式：`capture_defer=1` 恢复后 `IMG20261231191804.heic` 4096×3072、2,685,795 bytes，回落正常。
- 高像素效果真实关闭态：`setprop persist.sys.muse_highpixel.highpixel_effects_enable 0` 确认生效后进入 `highPixel` 并实拍，`IMG20261231195043.heic` 为 6144×8192、3,913,321 bytes，进程存活且无异常，验证 BeautyModel 门控关闭时仍能正常出片；测试后恢复为 1。

## 移轴横屏方向
- 竖屏对照：`mask 1440x1920 c=960.0,720.0 d=300.0 a=-4.712389->-4.712389 r=0`，竖屏保持原值。
- 横屏 90°（ROTATION_90）：`mask 1440x1920 ... a=-4.712389->-3.1415925 r=1`，±90° 未补偿态补 90° 生效；预览清晰带恢复为横向带，上下虚化、左右方向正确。
- 横屏 270°（ROTATION_270）：通过 `wm set-ignore-orientation-request true` + `wm user-rotation lock 3` 强制相机横向 270°，进入移轴后日志 `mask 1440x1920 ... a=-4.712389->-3.1415925 r=3`，270° 同样补 90° 生效；预览清晰带水平、上下虚化正常。测试后已恢复方向请求与锁定设置。
- 180° 已补偿态：270° 与 90° 间切换时相机仍下发 -4.712389（90° 模 180 状态），未在预览钩子取得 180° 角度样本；`isQuarterTurn` 对 180° 倍数返回 false 保持原值、对 ±90° 返回 true 补 90°，成片侧 `native/tiltshift/capture_bokeh.cpp` 已有相同双态判定。

## XPAN 显影实况
- `mode=xpan allowed=false`，灵感构图入口隐藏。
- 单张实拍：`IMG20261231195527.jpg`，日志 `capture ... without watermark`、`live photo saved (1516x4096), clip 2160x784 video/hevc, 6608840 bytes`。
- 连续两次实拍：XPAN 处理快门间隔内自动忽略后一次快门，第二张 `IMG20261231195549.jpg` 同样完成 `live photo saved (1516x4096), clip 2160x784 video/hevc, 6612557 bytes`；成片包含 `MotionPhoto` 数据；相机进程存活，无异常。
- 测试后 `/data/user/0/com.oplus.camera/files/muse/xpan_live` 为空目录，无残留临时文件。

## POP、灵感构图与日志
- POP 进入 `mode=retroCamera allowed=false`，切换胶片滤镜后预览正常、无异常，柔焦安装不再报错；APS fallback 与 sensor-mode repaired 日志正常。
- 灵感构图门禁：`common` allowed=true、`tiltShift` false、`retroCamera` false、`highPixel` false、`xpan` false；照片模式 uiautomator 可见 `辅助构图`，哈苏超清模式不可见。
- 默认 `log_level=1` 下无 FocusGuard 每 4 秒对焦明细与镜头表刷屏；`log_level=2` 才输出详细角度/对焦诊断。
- 测试产生的 8 张照片已删除；`persist.sys.muse_highpixel.log_level=1`、`highpixel_effects_enable=1`、模块 `config.prop` 的 `log_level=1` / `highpixel_effects_enable=1` 已恢复，旋转锁定设置恢复原值。
