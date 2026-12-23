# 高像素触发增强 + AI 灵感构图（muse_highpixel v1.4）

一个 KernelSU 模块同时提供两项功能：

1. **高像素触发增强**：Zygisk 向 `com.oplus.camera` 注入 `libmuse_photo_v2.so` 与 `libmuse_trigger139.so`，提高普通拍照自动触发 25MP 超清链路的几率，WebUI 可调 ISO 门限。
2. **AI 灵感构图**：模块内置 `AiCompositionOnly-1.11.3.apk`，位于 `system/app/AiCompositionOnly/`，开机由系统应用挂载生效；LSPosed 作用域仅勾选相机 `com.oplus.camera`。

## 安装
在 KernelSU 管理器刷入 zip，然后执行一次软重启（`ksud soft-reboot`）使模块与 Zygisk/LSPosed 生效。

首次从零安装时，需要在 LSPosed 管理器启用「AI 灵感构图」，作用域勾选相机；若之前已经启用过同包名模块，配置会沿用。

## 界面
KernelSU 模块 WebUI 可调高像素增强开关与 ISO 门限（2000–6400）。

## 验证
    adb logcat | grep MuseHP
    adb shell su -c "ls -l /system/app/AiCompositionOnly/AiCompositionOnly.apk"

高像素日志应出现：
    pre-specialize fds: ... level=4800
    BOOST setting=1 (next decision config load)
    iso gate -> 4800, result=1

灵感构图日志：
    adb logcat | grep AiComposition

## NoMount 兼容

若安装了 NoMount 等隐藏挂载模块，`service.sh` 会在开机后自动把 `/odm/etc/camera/config` 的两个配置文件登记为 NoMount 映射规则，避免相机进程只看到原始只读配置。
