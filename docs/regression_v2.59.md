# v2.59 回归记录

版本：模块 v2.59（versionCode 70），内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。

## 变更：修复 WebUI 多行命令只取最后一行
- 根因：KernelSU v3.3.2 的同步 `ksu.exec` 只返回 stdout 最后一个非空行（`cz3.l` 从行列表末尾取首个非空行）。此前 `sh('cat config.prop')` 只得到 `log_level=1`，`loadConfig()` 全部回落到默认值（所有开关视为开启）；保存后重新打开 WebUI 会显示全部开启，并可能在下次保存时把已关闭项改回开启。
- 修复：`sh()` 将命令输出通过 `tr '\n' '\036'` 将换行折叠为 ASCII RS，再在 JS 中把 `\x1e` 还原为换行。不能使用 `\r`，因为 Java `BufferedReader.readLine` 同样把 CR 当行结束符，仍只返回最后一行。
- 附带恢复：模块版本、诊断日志、模块与钩子日志等多行输出读取正常。

## 验证
- 本地：WebUI 内联脚本 `node --check` 通过；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.59`。
- 真机 `c751115e`（KernelSU v3.3.2，PKU110）：安装 v2.59 并软重启后，将 `palette_enable` 与 `beauty_enable` 保存为 0，重新关闭并打开 WebUI，页面正确回显为关闭（此前会回显为开启）；随后恢复全部开关为 1 并软重启，`palette_enable=1`、`beauty_enable=1`、`natural_enable=1`、`beauty_ok=1`、`natural_ok=1`、`SunsetEnhance=1` 均正常。
- 真机日志确认修复后的 `index.html` MD5 为 `ea108308ffaa5d10ea262bf2eadf0738`。
