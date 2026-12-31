# v2.53 回归记录

版本：模块 v2.53（versionCode 64），内置 APK 保持 AiCompositionOnly 1.16.20（versionCode 85）。

## 变更：X9 美颜纹理包移植
- 合入参考模块 `beauty289` 的 60 个 X9 `fb_model` 脸部美颜纹理到 `module/payload/beauty289/`；仅替换纹理，不替换 native 库、AI 网络或 shader。
- `post-fs-data.sh` 新增 `beauty_enable`（默认 1）：启用前校验原厂 `libFaceBeautyPre.so`、`libOPAlgoCamFaceBeautyCap.so` 与 `fb_model/100_pre.bin` 的 SHA256，通过后将纹理合入 `$ODM_STAGE/etc/camera/fb_model` 并写入 `.beauty_stock_ok=1`；不匹配时保持原厂纹理并记录日志。
- `service.sh` 无 NoMount 回退路径下把原厂与 `beauty289` 合成到 `merged/fb_model` 后 bind 挂载到 `/odm/etc/camera/fb_model`，失败时回滚；新增 `persist.sys.muse_highpixel.beauty_ok`，美颜纹理不完整时 `assets_ok=0`。
- WebUI 影像功能扩展新增「X9 美颜纹理包」开关（需软重启），运行状态卡新增「美颜纹理」；`setconfig.sh` 支持第 12 个 `beauty_enable` 参数并纳入 `.need_reboot` / `.boot_flags`；`customize.sh` 自动补默认值 1。
- `THIRD_PARTY_NOTICES.md`、`module/README.md`、`README.md`、`CHANGELOG.md` 同步更新。

## 验证
- `sh -n` 通过：service.sh、post-fs-data.sh、setconfig.sh、customize.sh、scripts/verify_release.sh；`scripts/verify_release.sh` 通过（含 beauty289 文件数校验）。
- 当前目标真机 `c751115e` 未连接 ADB，待连接后执行部署、软重启并核对：`config.prop` 中 `beauty_enable=1`、`beauty_ok=1`、`assets_ok=1`，`/odm/etc/camera/fb_model/.muse_highpixel_beauty` 存在，相机人像美颜预览与成片正常。
