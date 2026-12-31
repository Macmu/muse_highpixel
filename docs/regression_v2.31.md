# v2.31 回归记录

版本：模块 v2.31（versionCode 42），内置 APK 1.16.3（versionCode 68）。
完整包 `muse_highpixel_v2.31_full.zip` 43004477 bytes，SHA256 `f76b0a98944b168c433727b20c249d0f520b186b25cadeba8318094d85a88d7a`。

## 变更
- 确认 XPan 取景净化不是官方功能，删除 `XpanCleanHooks.java`、模块入口安装、符号解析以及 `xpan_clean_enable` 配置与 WebUI 开关；XPan 恢复官方取景框与显影动画。
- 同步删除「影像功能扩展」中两个非官方手工选项：POP SDR 风格（`pop_sdr_style`）与 POP 后置高像素输出（`pop_high_pixel`），并移除对应 `PopHooks` 钩子和属性。
- 保留官方功能开关（调色盘、POP、移轴、4K60 滤镜、哈苏超清效果）与 XPan 显影实况照片模块功能。
- `setconfig.sh` 参数精简为 11 项，WebUI 保存调用同步调整；`post-fs-data.sh`、`service.sh`、`customize.sh` 自动移除旧配置中的废弃键。

## 验证
- Java release 构建通过：AiCompositionOnly 1.16.3（versionCode 68），APK 3,684,475 bytes，MD5 `f9c5ac9f1d4c13490679c79d509071a0`。
- 部署脚本、WebUI、APK 到设备并软重启：`compat_ok=1`，`nm module load ok`；旧配置中 `pop_sdr_style`、`pop_high_pixel`、`xpan_clean_enable` 三个有效键已清除。
- 相机进程日志加载 1.16.3：`[MusePOP] POP hooks active` 不再带 sdr/highPixel 字段，`[MuseXpanLive] installed` 正常，不再出现 `MuseXpanClean` 日志。
- 设备实测新 `setconfig.sh` 11 参数保存输出正常，配置中不含废弃键；WebUI 内联脚本语法与页面渲染检查通过。
