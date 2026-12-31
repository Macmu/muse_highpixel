# v2.50 回归记录

版本：模块 v2.50（versionCode 61），内置 APK 1.16.18（versionCode 83）。

## 变更（复核整改第五批）
- `XpanDevelopingVideo.Renderer` 缓存 GL uniform/attrib location，去掉每帧 location 查询；GL 错误检查仅首帧一次，降低每帧 GPU 同步。
- 新增 `docs/acceptance_v2.50.md`；module README 更新验收清单引用及运行状态字段说明。
- APK 1.16.18（versionCode 83，MD5 `63926525d7baa3bfb46c23ca3be88442`，3684471 bytes）编译通过。

## 验证
- Gradle 编译通过；APK 部署真机并软重启，核对 compat_ok=1、assets_ok=1、无异常日志。
