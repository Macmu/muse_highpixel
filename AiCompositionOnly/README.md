# AiCompositionOnly（AI 灵感构图独立 LSPosed 模块）

从 [OmniCam-Opus-Oss](https://github.com/benbaobaoshigemi/OmniCam-Opus-Oss) 拆出的最小独立 LSPosed 模块，**仅保留 AI 灵感构图（云端推荐 + 陀螺仪姿态追踪）**。

## 特点
- 纯 LSPosed 模块，**无需 KernelSU、无需 `/odm` 挂载、无需 C++ 原生库**。
- 安装启用即生效，作用域仅需勾选 **相机 (`com.oplus.camera`)**。
- 通过 `smali-dexlib2` 在运行期自动定位 `AiCompositionHelper.feed` 方法，不再依赖原仓库庞大的 `Symbols` 框架。
- 构建时 Gradle 会自动调用 `tools/aibridge/build.py` 生成并打包 `app/src/main/assets/aiunit_bridge.dex`。

## 构建 APK（两种方式任选）

### 方式一：GitHub Actions 云端一键编译（推荐，免装环境）
1. 在 GitHub 新建一个仓库（可设为 Private），将本目录全部文件上传到 `main` 分支。
2. 进入仓库 **Actions** 页面，等待 `Build APK` 运行完成（也可手动点击 Run workflow）。
3. 在运行结果底部的 **Artifacts** 中下载 `AiCompositionOnly-APK`，解压即得 `.apk`。

### 方式二：本地构建
环境要求：JDK 17、Android SDK（API 35 + Build-Tools）、Python 3、Gradle 8.10+（或用 Android Studio 直接打开本目录）。

```bash
export ANDROID_SDK_ROOT=/path/to/Android/Sdk   # Windows PowerShell: $env:ANDROID_SDK_ROOT="..."
gradle assembleRelease
```

产物路径：`app/build/outputs/apk/release/app-release.apk`。

## 安装与使用
1. 安装 APK，打开 LSPosed 管理器启用 **AI 灵感构图**。
2. 确认作用域勾选了 **相机 (`com.oplus.camera`)**，强行停止相机后重新打开。
3. 在相机取景界面使用原厂灵感构图入口即可。

## 机型适配提示
- 本模块默认按 Find X9 Ultra（PMA110）主摄 1x 等效焦距 `23.0 mm` 计算姿态投影；若移植到其他机型，修改 `AiCompositionAttitude.java` 中的 `FOCAL_1X_MM` 后重新构建即可。
- 目标机型需自带 `com.oplus.ocs.camera.OplusAICompositionHelper` 及系统 AIUnit 云端能力 `cloud_ai_shot_suggestions`。

## 许可证说明
核心实现源自 `OmniCam-Opus-Oss`（GPL-3.0）。
