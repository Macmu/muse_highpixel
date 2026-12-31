# v2.49 回归记录

版本：模块 v2.49（versionCode 60），内置 APK 1.16.17（versionCode 82）。

## 变更（复核整改第四批）
- YUV 平面在相机线程复制为独立 ByteBuffer，跨线程生命周期不再依赖 HardwareBuffer/helper 返回值。
- service.sh 写入 `persist.sys.muse_highpixel.assets_ok`，检查 POP 资源与调色盘 SDK jar 完整性；WebUI 增加「资源状态」展示。
- 清理废弃 `xpan_live_enable` 配置键、属性和文档条目，旧配置在升级/开机时清理。
- Gradle 支持 `keystore.properties` 条件 release 签名，缺失时仍回退 debug 签名。
- APK 1.16.17（versionCode 82，MD5 `781a6fca6b17838f7a86127f8ac8beb1`，3684475 bytes）编译通过。

## 验证
- `sh -n` 通过：service.sh、post-fs-data.sh、setconfig.sh、customize.sh；Gradle 编译通过；真机部署并软重启验证 `compat_ok=1`、`assets_ok=1` 与资源状态 UI。
