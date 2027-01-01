# v2.58 回归记录

版本：模块 v2.58（versionCode 69），内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。

## 变更：修复自然模式保存双切换属性残留
- 问题：`setconfig.sh` 以 `.boot_flags` 中的开机值为旧值；自然模式开机为 1 时，先保存 `natural_enable=0` 会把 `natural_ok` 与 `SunsetEnhance` 清零，未重启又保存回 `natural_enable=1` 时旧值等于新值，`.need_reboot` 被清除但 `natural_ok` 仍为 0，导致正在运行的系统自然模式半失效且没有重启提示。
- 修复：目标值与开机挂载状态一致时，若 `natural=1`、`.natural_stock_ok=1` 且 `compat_ok=1`，恢复 `SunsetEnhance=1` 与 `natural_ok=1`；否则保持失败关闭（0）。
- 目标值与开机值不一致时仍清零 `natural_ok` / `SunsetEnhance`，待软重启后由 `service.sh` 统一发布。

## 验证
- 本地：`sh -n module/bin/setconfig.sh` 通过；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.58`。
- 模拟测试（临时模块副本 + 假 `setprop`/`getprop`，`.boot_flags` 自然模式为 1、`.natural_stock_ok=1`、`compat_ok=1`）：
  - 传入 `natural=0`：写入 `natural_ok=0`、`SunsetEnhance=0`，生成 `.need_reboot=1`；
  - 未重启再传入 `natural=1`：恢复 `SunsetEnhance=1`、`natural_ok=1`，`.need_reboot` 移除。
- 真机 v2.57（已安装验证）：自然开关切换为 0 并软重启后，`natural_enable=0`、`natural_ok=0`、`SunsetEnhance=0`，`/odm/etc/camera/conf_tuning_params.json` 恢复原厂 SHA256 `8ed3611deb...a270`，LSPosed 日志出现 `[MuseNatural] natural mode disabled; native sunset hook skipped`；随后已恢复 `natural_enable=1` 并确认挂载调校 SHA256 `368f8b21...74567`、`SunsetEnhance=1`。
- 真机：已将 v2.58 模块包安装至设备并保留 `natural_enable=1`（`module.prop` 为 v2.58 / 69，修正后的 `setconfig.sh` 已落盘）；尚未软重启，待方便时软重启完成 service 与属性复测。
