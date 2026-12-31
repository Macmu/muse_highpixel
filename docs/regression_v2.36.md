# v2.36 回归记录

版本：模块 v2.36（versionCode 47），内置 APK 1.16.8（versionCode 73）。
完整包 `muse_highpixel_v2.36_full.zip` 43006140 bytes，SHA256 `5517112f14db35ae711bb30833e018118ab137e7cc564f43c82d54a8e8646092`。

## 变更
- 按用户要求恢复 POP 滤镜原厂每个滤镜各自的 Lottie 胶囊图标与光效。
- 从 v2.32 基线恢复 `module/payload/apk_resources/json/filter_retro_*.json` 共 22 个资源文件（18 个胶囊选中/未选中动画 + 4 个底光/边框动画），文件大小恢复原厂数据（如 `filter_retro_basic_capsule_selected_item_anim.json` 755,994 bytes）。
- 移除 `PopHooks` 中 `installPopFilterCardStyle`、`PopCardDrawable`、`isPopCardSelected` 及相关 Resources 导入与安装调用，静态卡片恢复相机原生 `filter_retro_*_normal/selected` drawable。
- 保留 `AiCompositionModeGate` 的 POP 柔光隐藏灵感构图入口与 POP 左下角隐藏 `camera_menu_left_enter_button` 修复。

## 验证
- APK 1.16.8（versionCode 73，3,684,475 bytes，MD5 `884fc87aa3408a8fc1459b45acfdb0e3`）编译通过并部署，`module.prop` 为 v2.36（47）；软重启后 `persist.sys.muse_highpixel.compat_ok=1`，APK MD5 与仓库一致。
- 模块与相机私有目录 `filter_retro_basic_capsule_selected_item_anim.json` 均为 755,994 bytes；相机日志无 `[MusePOP] POP filter card style hook installed`，仅有 `[MusePOP] POP hooks active`。
- 真机 POP 模式截图：选中「CC 胶片」显示原厂蓝色光效胶囊，未选中「NC 胶片」「NH 胶片」恢复各自原厂暗色/彩色光晕；左下角无美颜按钮，`macro_switch_button` 微距按钮保留。
