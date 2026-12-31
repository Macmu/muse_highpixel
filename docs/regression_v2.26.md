# v2.26 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。
状态：代码与 v2.26 完整包已生成；真机回归在 2026-12-31 19:29 后因设备 ADB 断开而中断，未完成项如下明确标注。

## 构建与加载
- `assembleRelease` 通过：AiCompositionOnly 1.16.2（versionCode 67），内置 APK 3,700,859 bytes，MD5 `59d309fe08d8c73b9a4db15532874b74`。
- 完整包 `muse_highpixel_v2.26_full.zip` 43,007,459 bytes，SHA256 `8d5b032575af3e144b2d9d986f86d2fe1d6f7808c1c5ecdba27fc8f7665b64bd`。
- 软重启 `ksud soft-reboot` 成功，`compat_ok=1`、`log_level=1`、NoMount 加载成功；1.16.1 预构建由相机进程 10434 加载，日志出现 `capture_defer scoped: disabled only in highPixel mode`、`beauty model guard hooked=20`、`MuseXpanLive installed`。
- 1.16.2 最终 APK 尚未部署到设备（设备已断开）。

## 已完成真机验证（1.16.1 预构建，最终 1.16.2 代码除 POP 父类字段修复与版本号外一致）
- 配置变体挂载后 `/odm/etc/camera/config/oplus_camera_config` 中 `capture_defer.support` 为 `"1"`。
- 哈苏超清 50MP 直出：进入 `highPixel` 模式（日志 `mode=highPixel`）拍照，`IMG20261231191641.heic` 为 6144×8192、4,514,296 bytes，证明运行时 `sa.d.b()` 门控置 false 生效，未退回 12.5MP。
- 普通照片模式：`capture_defer=1` 恢复后拍照，`IMG20261231191804.heic` 为 4096×3072、2,685,795 bytes，流程正常。
- 默认 `log_level=1` 下无 FocusGuard 每 4 秒对焦明细刷屏。
- POP 回归缺陷发现与修复：1.16.1 在相机启动日志出现 `[MusePOP] soft-focus-temp failed: java.lang.NoSuchFieldException: No field mRequestEntities in class FilterProcessUnitSDK`；经 dexdump 确认 `mRequestEntities` 声明在父类 `BaseProcessUnitSDK`，`mPreviewSDK` 在 `FilterProcessUnitSDK`。1.16.2 已将字段查找改为沿父类遍历，静态确认可命中，待真机复测日志不再报错。

## 未完成真机验证
- 移轴横屏 90°/180° 两态实拍（含 270° 反向横屏与双向切换）：代码点已按经验规则实现（±90° 补 90°，180° 倍数保持），尚未拿到 1.16.2 的 `mask WxH ... a=->... r=` 对照日志与成片。
- XPan 显影实况单拍与快速连拍：队列上限、取消、FIFO 匹配、位图提前回收与目录匹配尚未实拍验证。
- `highpixel_effects_enable=0` 真实属性关闭态：此前仅修改了 `config.prop` 行，未同步 `persist.sys.muse_highpixel.highpixel_effects_enable`，相机实际仍按开启态运行，该测试无效，需重做。
- POP 模式进入、柔焦与普通预览在 1.16.2 下的无报错回归。
- 灵感构图模式门禁与基本触发在 1.16.2 下的回归。

## 设备恢复连接后待处理
- 部署最终 1.16.2 APK（`/data/adb/modules/muse_highpixel/system/app/AiCompositionOnly/AiCompositionOnly.apk`）并软重启加载。
- 恢复设备测试期间临时改动：`config.prop` 的 `log_level` 回 1、`persist.sys.muse_highpixel.log_level=1`、`persist.sys.muse_highpixel.highpixel_effects_enable=1`，系统旋转锁定恢复 `accelerometer_rotation=0`、`user_rotation=1`。
- 清理本轮在 `/sdcard/DCIM/Camera/` 产生的测试照片（19:16、19:18、19:24、19:25、19:28 等）。
