# v2.51 回归记录

版本：模块 v2.51（versionCode 62），内置 APK 1.16.19（versionCode 84）。

## 变更（复核整改第六批）
- service.sh 增加 gallery_ok（17.31.17 为 1，否则 0）；WebUI 相册版本显示验证状态。
- XpanDevelopingVideo.encoderSize() 缓存编码尺寸查询结果。
- 新增 keystore.properties.example 与 README 发布签名说明。
- APK 1.16.19（versionCode 84，MD5 `1b31db5636242d715e65357a15d86c64`，3684475 bytes）。

## 验证
- Gradle 编译通过；sh -n service.sh 通过；部署真机软重启核对 gallery_ok=1、compat_ok=1、assets_ok=1。
