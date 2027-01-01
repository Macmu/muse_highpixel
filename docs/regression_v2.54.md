# v2.54 回归记录

版本：模块 v2.54（versionCode 65），内置 APK 保持 AiCompositionOnly 1.16.20（versionCode 85）。

## 变更：拍照自然模式
- 新增 `module/payload/natural/conf_tuning_params.json`：基于 X8U 原厂 `conf_tuning_params.json`（SHA256 `8ed3611deb9f08d708be1072f07f7eaa236038ba49a7b99ddc34b71a7bf8a270`），按参考实现 NaturalConfig 规则将 `EnhanceNetParamsSet` 内 7 组拍照场景的 `BlendWeight` / `MaskWeight` 共 49 个字段清零；其余字段（含色调、HDR、TMC、Noise、Fusion 等）保持原厂值。
- `post-fs-data.sh` 新增 `natural_enable`（默认 1）：启用前校验原厂 JSON SHA256，通过后暂存至 `$ODM_STAGE/etc/camera/conf_tuning_params.json`，并写 `.natural_stock_ok=1`；不匹配时保持原厂并记录日志。
- `service.sh` 同步 `natural_enable`，无 NoMount 时对目标文件执行 bind 回退；新增 `persist.sys.muse_highpixel.natural_enable` / `natural_ok`，并接入 `assets_ok`。
- `setconfig.sh` 增加第 13 个 `natural_enable` 参数，纳入 `.need_reboot` / `.boot_flags` 与输出校验；`customize.sh` 升级时自动补默认值。
- WebUI 影像功能扩展新增「拍照自然模式」开关（需软重启），运行状态卡新增「自然模式」；`scripts/verify_release.sh` 校验自然调校 JSON 存在且 AI 权重全部为零。
- 说明：X8U 原厂 JSON 无参考实现的 `usmStrength*` / `lceStrength*` / `highZoomLceContrastParam` / `hightZoom200MLceParm` / `EnhanceNetJDDGANParamsSet`；`soften`、`sunset_off`、`gan_off` 需原生 Hook，未在本版实现。

## 验证
- 本地：`sh -n` 通过；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.54`；WebUI 脚本 `node --check` 通过；本机模拟 `setconfig.sh` 传 13 参数成功写入 `natural_enable=0` 并置 `.need_reboot`。
- 真机 `192.168.1.100:45067`（PKU110_17.0.2.300 / 相机 7.006.430）：`ksud module install` 安装后软重启，`version=v2.54`、`versionCode=65`；`config.prop` 含 `natural_enable=1`；属性 `compat_ok=1`、`assets_ok=1`、`beauty_enable=1`、`beauty_ok=1`、`natural_enable=1`、`natural_ok=1`；`.boot_flags=1 1 1 1 1 1`；`/odm/etc/camera/conf_tuning_params.json` SHA256 `368f8b2145ee452008774d21c2874220db2b8746fdf0854c5a037072a4d74567` 与 payload 一致；`bind.log` 含 `staged natural conf_tuning_params.json`，`service.log` 含 `natural_ok=1`。
- 真机启动 `com.oplus.camera/.Camera`，进程存活、普通拍照界面正常，无 `FATAL EXCEPTION`。
