# v2.37 回归记录

版本：模块 v2.37（versionCode 48），内置 APK 1.16.9（versionCode 74）。
完整包 `muse_highpixel_v2.37_full.zip` 43007741 bytes，SHA256 `26d335f34851c89489767fc157e9bb48124b6899a2e14564afbf180e664d9c2d`。

## 变更
- 仓库治理：`.gitignore` 增加 `dist/*_full.zip`、`dist/archive/`、`porting/`；全部历史完整包从索引移除但保留本地文件，后续发版不再提交 zip（既有历史对象仍留在 `.git`，未做破坏性重写）。
- 兼容性与状态：
  - `service.sh` 相机版本读取为空时 `COMPAT_OK=0`，删除“版本未知按兼容处理”的分支；
  - `post-fs-data.sh` 写入 `persist.sys.muse_highpixel.config_variant`，`service.sh` 不兼容时清空；
  - WebUI 配置变体改读该属性；灵感构图诊断从 `modules_*.log` 读取并在缺失时回退 `verbose_*.log`；模块日志 grep 纳入 `MuseAiGate`；新增 `钩子状态` 汇总行。
- 开机 IO 与运行时开销：
  - `service.sh` 的 POP 资源暂存用 `v2.37:<uid>:<pop_enable>` 戳记 `.asset_stamp` 跳过未变更资源；`chown`/`chmod`/`restorecon` 只在真正暂存时执行；
  - 两处逐文件 `find -exec chmod` 改为 `chmod -R u=rwX,go=rX`；
  - `AiCompositionCloud` 使用共享缓存线程池承载 worker、会话关闭和 IPC 调用线程，并按 `logLevel` 区分精简/详细日志；
  - `AiCompositionModeGate` 保留 `setVisibility`、`onAttachedToWindow` 与带 id 快速过滤的 `setAlpha` 守卫（试验移除 `setAlpha` 后，POP 柔光关闭面板会复现灵感构图按钮，已恢复）。
- UI：提高对比度与标签/说明字号；开关输入可聚焦并加 `aria-label`；Toast 加安全区偏移；保存增加 700ms 防连点；配置变体与诊断读取修正。

## 验证
- `sh -n module/service.sh module/post-fs-data.sh` 通过；WebUI 内联脚本 `node --check` 通过，标签数量配对。
- 真机软重启后 `persist.sys.muse_highpixel.compat_ok=1`、`config_variant=cfg=.pop_tilt pb=.pop_tilt`、`.asset_stamp=v2.37:10157:1`；`service.log` 与 `bind.log` 无错误。
- APK 1.16.9（versionCode 74，3,684,475 bytes，MD5 `5fbe6a45f0eaa2e63a122b719e58e2c4`）部署后 MD5 与仓库一致。
- 横屏 POP → 柔光选择「柔光」→ 返回关闭面板：uiautomator 无 `辅助构图` / `ai_composition_switch_button`，无 `camera_menu_left_enter_button` / `美颜已关闭`。
- WebUI 钩子状态正则在真机最新 `modules_*.log` 上实测：POP✓ 移轴✓ 4K60✓ XPan✓ 超清✓ 调色盘✓ 灵感✓ 门控✓。
