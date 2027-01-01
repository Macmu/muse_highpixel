# muse_highpixel

面向 **OPPO Find X8 Ultra（PKU110 / Android 17 / 相机 7.006.430）** 的 KernelSU 单模块整合项目，同时包含高像素触发增强与 AI 灵感构图增强。仓库包含自研部分源码；第三方 OEM 资源与预编译二进制的范围见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

> 仅供学习、研究与个人设备备份使用。刷机、Root、LSPosed 与系统注入均存在风险，请自行备份并承担后果。项目与 OPPO / ColorOS 官方无关。

## 仓库内容

| 路径 | 说明 |
| --- | --- |
| [`Releases`](https://github.com/Macmu/muse_highpixel/releases) | 可下载的 KernelSU 模块完整包与 APK（发布资产不纳入 Git；当前版本 v2.58 / versionCode 69） |
| [`module/`](module/) | 模块展开目录：`module.prop`、挂载脚本、Zygisk 库、WebUI、相机配置与内置 LSPosed APK |
| [`AiCompositionOnly/`](AiCompositionOnly/) | 内置 LSPosed 模块自研源码（当前版本 1.16.22 / versionCode 87） |
| [`CHANGELOG.md`](CHANGELOG.md) | 版本更新日志 |

## 功能

### 1. 高像素触发增强

- Zygisk 向 `com.oplus.camera` 注入 `libmuse_photo_v2.so` 与 `libmuse_trigger139.so`。
- 提高普通拍照自动进入 25MP 超清链路的几率。
- KernelSU WebUI 可开关增强并调整 ISO 门限（3200–6400）；门限越高越容易触发。
- `post-fs-data.sh` 生成 `system/odm` 配置树；主路径由 `service.sh` 交给 NoMount 以 VFS 模块方式加载，缺少 NoMount 时再延迟到 `service.sh` 完成相机版本校验后执行 bind 回退挂载。

### 2. AI 灵感构图（AiCompositionOnly）

- 恢复并驱动新版 ColorOS 相机中被隐藏的「灵感构图」入口，走系统 AIUnit 云端构图链路（`cloud_ai_shot_suggestions`）。
- 保留原生取景、原生焦段建议与原生提示；对云端返回的极端焦段按官方 `zb.u` 规则限制，避免异常跳变。
- `FocusGuard` 读取 `LENS_FOCUS_DISTANCE`、AF 状态与当前物理镜头，按各镜头最近对焦距离判断当前镜头能否合焦；长焦对不上焦时保持可用镜头完成构图，并在确实影响焦段时追加说明文案。
- 当前镜头无法合焦时中止本轮并调用原生提示资源 `ai_composition_macro_tips`。
- 冷启动时优先直接挂接当前固件已知的预览帧入口 `zb.v#g`，避免全 APK dex 扫描造成的数秒空窗；其他固件回退到动态扫描。
- 云端建议解析、重试、会话重建与陀螺仪姿态跟踪。
- 兼容 NoMount：`service.sh` 校验相机版本后加载整个 staged 模块，由 NoMount 提供 `/odm/etc/camera` 配置与资源映射；无 NoMount 时使用兼容性 bind 回退。
- 完整功能说明、开关生效方式与兼容门禁见 [`module/README.md`](module/README.md)。


## 安装

1. 从 [Releases](https://github.com/Macmu/muse_highpixel/releases) 下载 `muse_highpixel_v2.55_full.zip` 放入手机，在 KernelSU 管理器中选择「安装模块」并刷入。
2. 执行一次软重启：`adb shell su -c "ksud soft-reboot"`。
3. 在 LSPosed 管理器中启用「AI 灵感构图」（`local.jiege.aicomposition`），作用域勾选相机 `com.oplus.camera` 和相册 `com.coloros.gallery3d`。
4. 若之前已启用同包名模块，配置通常会沿用；首次安装后若相机仍无入口，确认系统应用挂载与 LSPosed 模块已加载，重启相机或软重启一次。

## 发布签名

正式发布时在仓库根目录放置 `keystore.properties`（格式见 `keystore.properties.example`，不要提交到 Git）。存在该文件时 `AiCompositionOnly` 的 release 构建会自动使用其中的 keystore；缺失时仍回退 debug 签名以兼容旧测试安装。

## 验证

```bash
adb logcat | grep MuseHP
adb shell su -c "ls -l /system/app/AiCompositionOnly/AiCompositionOnly.apk"
adb shell su -c "ls -t /data/adb/lspd/log/verbose_* | head -1 | xargs grep -E 'AiComposition' | tail -40"
```

高像素日志应出现类似：

```text
pre-specialize fds: ... level=4800
BOOST setting=1 (next decision config load)
iso gate -> 4800, result=1
```

灵感构图日志中应出现：

```text
[AiComposition] known feed method hooked: zb.v#g (11 args)
[AiComposition] suggestion delivered
```

## 从源码构建 AiCompositionOnly

环境要求：JDK 17、Android SDK（API 35 + Build-Tools）、Python 3。

```bash
cd AiCompositionOnly
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/android-sdk
./gradlew assembleRelease
```

产物位于 `AiCompositionOnly/app/build/outputs/apk/release/app-release.apk`。构建前 `tools/aibridge/build.py` 会自动生成桥接 dex。仓库内的 GitHub Actions 工作流也支持在 Actions 页面手动触发编译 APK。

更新源码后的 APK 可直接替换 `module/system/app/AiCompositionOnly/AiCompositionOnly.apk`，重新打包 `module/` 目录即可得到新的 KernelSU 模块。

## 适配说明

- 高像素增强与模块挂载目标为 Find X8 Ultra 的相机配置，其他机型不可直接套用。
- 灵感构图依赖相机自带的 `com.oplus.ocs.camera.OplusAICompositionHelper` 与系统云端 AIUnit 服务，非 OPPO / 缺少对应服务的机型无法使用。
- `FocusGuard` 的镜头最近对焦距离与 `FeedFinder` 的快速入口按当前固件实测结果编写；升级相机版本后若失效，会回退到动态扫描与通用保护逻辑，建议查看 LSPosed 日志确认。

## 致谢与许可

AiCompositionOnly 的核心思路源自 [OmniCam-Opus-Oss](https://github.com/benbaobaoshigemi/OmniCam-Opus-Oss)（GPL-3.0）。本项目遵循 **GPL-3.0**，详见 [`LICENSE`](LICENSE)。