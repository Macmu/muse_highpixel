# v2.25 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。
运行状态：v2.25 APK 已由相机进程加载，`log_level=1` 默认日志收敛生效。

## 配置与脚本
- 编译构建：`assembleRelease` 通过，AiCompositionOnly 1.16.1（versionCode 66），模块 v2.25（versionCode 36）。
- WebUI 保存脚本：绝对路径实测 `setconfig.sh ... 0 0` 写入 `highpixel_effects_enable=0`、`log_level=0`，再恢复为 1/1；历史错误行清洗 sed 在设备验证输出 `highpixel_effects_enable=0` 与独立 `log_level=1`。
- 相机进程挂载命名空间内 `/odm/etc/camera/config/oplus_camera_config` 的 `com.oplus.camera.feature.capture_defer.support=0` 生效。

## 哈苏超清 50MP
- 实拍 `IMG20261231182222.heic`：5.9 秒内直接落盘 5,252,762 bytes HEIF，8192×6144，无 12.5MP quick JPEG 中间态；测试照片已清理。
- 实况开启 + 50MP：此前实测 `IMG20261231181808.jpg` 为 8192×6144 JPEG 25.1MB，包含 `MotionPhoto` 视频数据；测试照片已清理。

## 模式门禁与灵感构图
- 日志模式序列：`common` allowed=true，`commonVideo` allowed=false，`professional` allowed=false，`retroCamera` allowed=false，`highPixel` allowed=false，`tiltShift` allowed=false。
- 照片模式 uiautomator 可见 `辅助构图` / `ai_composition_switch_button`；视频、POP、移轴、大师、哈苏超清模式下不可见。

## POP / 移轴
- POP 模式进入正常，日志仍有 `sensor-mode repaired` 与 `APS fallback retroCamera -> common`；实拍 `IMG20261231182839.heic` 3.6 秒落盘 1,811,933 bytes HEIF，5888×4416，流程正常；测试照片已清理。
- 移轴模式横屏日志：`mask 1440x1920 ... a=-4.712389->-3.1415925 r=1`，角度补 90 度生效，灵感构图隐藏。

## 日志
- `log_level=1` 启动后无 FocusGuard 每 4 秒对焦明细、无 camera lenses 列表；临时切到 `log_level=2` 可看到移轴掩码等详细日志，测试后已恢复 1。
- 测试结束后相机进程已结束，相册文件数恢复基线 5851。
