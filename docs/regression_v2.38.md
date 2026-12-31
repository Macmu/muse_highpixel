# v2.38 回归记录

版本：模块 v2.38（versionCode 49），内置 APK 1.16.10（versionCode 75）。
完整包 `muse_highpixel_v2.38_full.zip` 43006936 bytes，SHA256 `33b24b54a870605130f18503c55ebf297d4bdca374836cab7dc90ba210e4adf0`。

## 变更
- `AiComposition` 增加 `logK`/`logV` 分级：初始化、已知 feed hook、失败与关键结果走精简档；逐帧探针、round start、focus guard、late result、lens apply check、tracker、point space、composition reset 等走详细档，避免默认日志刷屏。
- 清理 `PopHooks` 未使用的 `hideGuides`/`restoreGuides`/`hiddenGuides`/`guideGen` 字段方法与 `WeakReference`/`Iterator` 导入。
- `service.sh`、`post-fs-data.sh` 的旧配置清理 sed 扩展为同时删除 `# pop_sdr_style`、`# pop_high_pixel`、`# xpan_clean_enable` 注释行。

## 验证
- `sh -n module/service.sh module/post-fs-data.sh` 通过；APK 1.16.10（versionCode 75，3,684,475 bytes，MD5 `fe0ec9334d5d41752f18e72e5a4bdd6a`）编译通过并部署。
- 真机软重启后 `compat_ok=1`、`config_variant=cfg=.pop_tilt pb=.pop_tilt`、`.asset_stamp=v2.38:10157:1`；`config.prop` 已无三个废弃注释键。
- 横屏 POP 切换到人像模式：`ai_composition_switch_button`（辅助构图）与 `camera_menu_left_enter_button`（美颜已开启）恢复显示，说明 POP 隐藏与允许模式恢复逻辑正常。
