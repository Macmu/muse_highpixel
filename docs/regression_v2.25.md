# v2.25 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。

## 已验证
- 编译构建：`assembleRelease` 通过，AiCompositionOnly 1.16.1（versionCode 66），模块 v2.25（versionCode 36）。
- WebUI 保存脚本：绝对路径实测 `setconfig.sh ... 0 0` 写入 `highpixel_effects_enable=0`、`log_level=0`，再恢复为 1/1；历史错误行清洗 sed 在设备验证输出 `highpixel_effects_enable=0` 与独立 `log_level=1`。
- 哈苏超清 + 实况：开启实况后实拍 `IMG20261231181808.jpg`，3.8 秒落盘，8192×6144 JPEG 25,155,917 bytes，包含 `MotionPhoto` 与 `ftyp` 视频数据；测试照片已清理。
- v2.24 运行时基线回归：LSPosed 全量钩子安装成功，无相机崩溃/ANR；哈苏超清与普通照片流程正常。

## 待软重启加载 v2.25 后复测
- 新 APK 与 NoMount 配置已写入 `/data/adb/modules/muse_highpixel/`；由于 LSPosed/NoMount 在运行时缓存旧模块代码与挂载快照，模式门禁、POP 限定、移轴角度和日志收敛需要在设备下一次软重启后复测。
