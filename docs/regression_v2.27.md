# v2.27 回归记录

设备：OPPO Find X8 Ultra（PKU110 / PKU110_17.0.2.300），相机 7.006.430。
版本：模块 v2.27（versionCode 38），内置 APK 1.16.2（versionCode 67）。
完整包 `muse_highpixel_v2.27_full.zip` 43008197 bytes，SHA256 `5762147fde1c0bbbb3818375d3edb842c1973eb81c0da877affddd9191ca67e0`。

## 变更
- WebUI 新增「调试日志」卡片（关闭 / 精简 / 详细三档），保存时作为第 14 参数传给 `setconfig.sh`，状态卡继续显示实际 log_level。
- WebUI 新增「生效状态」行：`setconfig.sh` 检测 POP / 移轴 / 4K60 滤镜 / 哈苏超清效果开关变化时写入 `.need_reboot`，状态显示「待软重启」，`service.sh` 每次启动时清除标记并恢复「已生效」状态。
- `service.sh` 在 NoMount `nm module load` 失败、或回退 bind 挂载失败 / 目标缺失时，将 `compat_ok` 置 0，避免挂载半失效仍标记兼容。

## 验证
- 本地 `sh -n` 校验 `service.sh`、`post-fs-data.sh`、`setconfig.sh` 语法通过；WebUI 提取脚本 `node --check` 通过。
- 本地临时目录验证 `setconfig.sh`：仅修改 log_level 不写 `.need_reboot`，修改 pop_enable 写标记，输出包含 `log_level=`。
- 部署 v2.27 脚本与 WebUI 到设备并软重启：`compat_ok=1`、`log_level=1`、`nm module load ok`；手动预置的 `.need_reboot` 启动后被清除。
- 设备实测 `setconfig.sh`：仅把 log_level 改 2 时 `.need_reboot` 不存在且属性 `log_level=2`；pop_enable 改 0 时生成 `.need_reboot` 并输出 `pop_enable=0 log_level=1`；测试后恢复原配置、属性与标记状态。
- 回退挂载失败分支在无 NoMount 环境下触发，当前设备走 NoMount 正常路径，未实机模拟。
