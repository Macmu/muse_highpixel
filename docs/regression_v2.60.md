# v2.60 回归记录

版本：模块 v2.60（versionCode 71），内置 APK 保持 1.16.22（versionCode 87）。

## 测试发现与整改
- 测试员巡检发现 `customize.sh` 升级保留旧 `config.prop` 时，仅回填了 `iso_gate` 与后续新增的影像开关，未回填早期就存在的 `enable`、`zoom_mode`、`ai_canvas` 三个基础键。本次补充三者默认值回填。
- `WebUI save()` 成功判断此前只校验 `iso/zoom/canvas/hpFx/beauty/natural/log`，未覆盖 `palette/pop/tilt/video_filter_4k60`；本次补齐四项一致性校验。
- 本版仅改动升级脚本与 WebUI 校验，未重构相机 Hook，内置 APK 保持不变。

## 验证
- 本地：`sh -n module/customize.sh`、WebUI 内联脚本 `node --check`、`sh scripts/verify_release.sh v2.60` 通过。
- 真机 v2.59 测试背景：WebUI 7 开关全关/全开保存与重开回显、ISO 6400 / 优先官方 / 详细日志保存、非法参数 clamp、`.need_reboot` 与 `natural_ok`/`SunsetEnhance` 恢复、多行模块日志显示均通过。
- 真机模式巡检：超清、移轴、POP、XPAN、人像入口与 Hook 加载正常，无崩溃；移轴实拍 4096×3072；XPAN 实拍与临时目录清理正常；人像模式隐藏灵感构图、普通拍照允许；自然模式关闭/开启软重启后调校哈希、`natural_ok`、`SunsetEnhance` 状态均符合预期。
- 现场配置已恢复全开，无 `.need_reboot`，测试照片与临时文件已清理。
