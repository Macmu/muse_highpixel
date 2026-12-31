# muse_highpixel v2.22 验收清单

适配基线：OPPO Find X8 Ultra `PKU110_17.0.2.300(CN01)`，相机 `7.006.430`，相册 `17.31.17`。
测试设备：`c751115e`。越狱模式只允许 `ksud soft-reboot`，禁止整机重启。

## 1. 安装与门禁

- [ ] 刷入完整包后执行 `adb -s c751115e shell "su -c '/data/adb/ksu/bin/ksud soft-reboot'"`，等待开机完成
- [ ] `getprop persist.sys.muse_highpixel.compat_ok` 为 `1`
- [ ] `bind.log` 精简模式下包含 `start`、`compat`、`config_variant ... hp_fx=1`、`done`，不包含 `abi` / `staged` 等详细行
- [ ] `service.log` 包含 `service start`、`compat ... ok=1`、`nm module load ok`、`service done`
- [ ] WebUI 状态卡显示：兼容基线已匹配、模块版本 v2.22、配置变体 `cfg=.pop_tilt pb=.pop_tilt hp_fx=1`、挂载方式 NoMount VFS、日志等级精简

## 2. 配置矩阵与回退

- [ ] 默认配置下 `/odm/etc/camera/config/camera_unit_feature_config.protobuf` 为 `.pop_tilt`（60697 字节）
- [ ] 关闭 `highpixel_effects_enable` 并软重启：`config_variant` 变为 `pb=.pop_tilt.nohp`；相机“更多”显示“高像素”而非“哈苏超清”，POP 与移轴仍在
- [ ] 重新开启 `highpixel_effects_enable` 并软重启：恢复 `.pop_tilt`，显示“哈苏超清”
- [ ] 无 NoMount 环境（可选）：`persist.sys.muse_highpixel.nomount_fallback=1`，已有目标 bind 成功，缺失目标写入 `bind.log`

## 3. 影像功能

- [ ] 哈苏超清：模式胶囊显示“哈苏超清”，右上角效果入口可打开滤镜/调色盘/柔光面板
- [ ] 哈苏超清 50MP：明亮环境下拍摄，记录起始到稳定的文件大小、格式、分辨率与耗时；室内降档时记录为 4096×3072 JPEG
- [ ] 普通拍照：ISO 门限与 25MP 触发链路正常
- [ ] POP：更多菜单出现 POP，成片与 LUT / 水印资源生效
- [ ] 移轴：更多菜单出现移轴，横屏成片为上下模糊、中间横带清晰
- [ ] 录像滤镜：4K60 可选择并生效；4K120 保持原厂入口与冲突策略，不置灰、不弹不支持提示、不拦截
- [ ] XPan：拍照后自动附带 2.5s 显影实况；拍完后 `files/muse/xpan_live` 对应缓存目录已清理；`cache/muse_xpan_live` 无过期残留
- [ ] 相册调色盘：相册中色彩风格编辑入口可用

## 4. 诊断与日志等级

- [ ] `config.prop` 中 `log_level` 支持 `0/1/2`，默认 `1`
- [ ] `log_level=1`：脚本日志只保留关键结果与告警；`log_level=2` 额外输出 abi、staged、bound 等详细行；`log_level=0` 不写脚本日志
- [ ] WebUI “模块与钩子日志”可显示 `bind.log`、`service.log` 与 LSPosed Muse 钩子日志
- [ ] WebUI 软重启按钮有二次确认并能触发软重启

## 5. 自动化检查

```bash
scripts/smoke_check.sh c751115e
```

要求全部 PASS，退出码为 0。

## 6. 回退

1. KernelSU 管理中关闭模块或刷回归档包 `dist/archive/muse_highpixel_v2.21_full.zip`。
2. 执行一次 `ksud soft-reboot`。
3. 确认 `system/odm` 叠加层移除，相机恢复原厂配置。
