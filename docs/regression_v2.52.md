# v2.52 回归记录

版本：模块 v2.52（versionCode 63），内置 APK 1.16.20（versionCode 85）。

## 变更（复核整改第七批）
- RGBA 路径 isNearlyBlack 移到云端 worker，相机回调线程只保留 wrap/scale/copy。
- mode_data.db 备份失败时不删除原数据库。
- 新增 scripts/verify_release.sh、CI workflow（shell/APK 检查 + 源码编译 release APK）；Release workflow 调用 verify_release.sh。
- APK 1.16.20（versionCode 85，MD5 `631021ce1e44026e4f8fb14193ec1d63`，3684475 bytes）。

## 验证
- Gradle 编译通过；verify_release.sh 本地通过；部署真机软重启核对 compat_ok=1、assets_ok=1、gallery_ok=1。
