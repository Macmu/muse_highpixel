# v2.44 回归记录

版本：模块 v2.44（versionCode 55），内置 APK 1.16.13（versionCode 78）。

## 变更
- WebUI「影像功能扩展」移除「XPan 显影实况照片」开关行，相关提示文案同步去掉 XPan 实况。
- `FeaturePrefs` 中 `xpanLive` 由兼容门禁直接决定，不再读取 `persist.sys.muse_highpixel.xpan_live_enable`。
- `service.sh` / `post-fs-data.sh` 固定同步 `xpan_live_enable=1`；`setconfig.sh` 固定写入 `xpan_live_enable=1`，旧缓存 WebUI 传入 0 也不会关闭。
- 内置 APK 升级到 1.16.13（versionCode 78）。

## 验证
- WebUI 不再包含 `xpanLiveEnable` 或 `state.xpanLive` 引用，保存时固定传 `xlive=1`。
- 源码静态检查确认 XPan 显影实况只受 `compat_ok` 门禁影响；新 APK 已部署并软重启，`compat_ok=1`。
