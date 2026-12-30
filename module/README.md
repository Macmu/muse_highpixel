# 高像素触发增强 + AI 灵感构图（muse_highpixel）

一个 KernelSU 模块同时提供两项功能：

1. **高像素触发增强**：Zygisk 向 `com.oplus.camera` 注入 `libmuse_photo_v2.so` 与 `libmuse_trigger139.so`，提高普通拍照自动触发 25MP 超清链路的几率，WebUI 可调 ISO 门限。
2. **AI 灵感构图**：模块内置 `AiCompositionOnly` LSPosed 模块 APK，位于 `system/app/AiCompositionOnly/`，开机由系统应用挂载生效；LSPosed 作用域仅勾选相机 `com.oplus.camera`。

当前模块版本 **v2.17**，内置 **AiCompositionOnly 1.13.20**。适配基准：OPPO Find X8 Ultra（PKU110），Android 17，相机 `com.oplus.camera` 7.006.430。

## 安装

在 KernelSU 管理器刷入 zip，然后执行一次软重启（`ksud soft-reboot`）使模块与 Zygisk/LSPosed 生效。

首次从零安装时，需要在 LSPosed 管理器启用「AI 灵感构图」，作用域勾选相机；若之前已经启用过同包名模块，配置会沿用。模块升级时 `customize.sh` 会自动保留已有的 WebUI 设置。

## WebUI

- **触发条件**：高像素增强开关、ISO 门限（2000–6400）。
- **灵感构图焦段**：
  - 优先原生：3x 以下由 1x 主摄放大（官方调优档 1x/23mm、1.22x/28mm、1.52x/35mm、2x/47mm）；3x–6x 由 3x 长焦放大（3x/70mm、3.7x/85mm）；6x 以上由 6x 潜望放大（6x/135mm、10x/224mm、13.43x/300mm）。
  - 优先官方：按整条官方优化焦段阶梯取最近一档。
- **云端上传精度**：标准 1024（精度优先）或省流 768（流量与耗时优先）。
- **灵感构图诊断**：焦段策略、目标焦段、实际焦段、镜头判定、物距、对焦保护与最近关键日志。

## 验证

    adb logcat | grep MuseHP
    adb shell su -c "ls -l /system/app/AiCompositionOnly/AiCompositionOnly.apk"

高像素日志应出现：

    pre-specialize fds: ... level=4800
    BOOST setting=1 (next decision config load)
    iso gate -> 4800, result=1

灵感构图日志位于 LSPosed verbose 日志：

    adb shell su -c "ls -t /data/adb/lspd/log/verbose_* | head -1 | xargs grep -E 'AiComposition.*(round start|lens snap|suggestion delivered|lens apply check|focus lens=)' | tail -80"

## 回归检查清单

| 场景 | 预期 |
| --- | --- |
| 冷启动相机立即点灵感构图 | 入口存在，可正常开始一轮 |
| 硬重启 / 软重启后 | 入口仍存在，策略属性保持，NoMount 规则 2 条 |
| 0.6x / 1x / 2x / 3x / 6x 起始 | 目标落在对应物理镜头档，不跨档抢焦段 |
| 约 20cm 近距离 | 主摄不能合焦时不直接提示移远，可切到可合焦的 3x 档 |
| 远距离 3x / 6x 场景 | `lens apply check` 的 target 与 zoom 接近，`lens=` 为 3X/6X |
| 快速退出再进入构图 | 新轮次可取代旧请求，不出现 previous request still active |
| 切换优先原生 / 优先官方 | 下次构图立即生效，重启后保持 |
| 切换 1024 / 768 上传精度 | 日志 canvas 尺寸随设置变化，重启后保持 |
| 约 4–10cm 极近距离 | 只有所有镜头均不能合焦时才提示移远 |

## NoMount 兼容

若安装了 NoMount 等隐藏挂载模块，`service.sh` 会在开机后自动把 `/odm/etc/camera/config` 的两个配置文件登记为 NoMount 映射规则，避免相机进程只看到原始只读配置。
