# v2.57 回归记录

版本：模块 v2.57（versionCode 68），内置 APK 保持 AiCompositionOnly 1.16.22（versionCode 87）。

## 变更：自然模式与美颜状态提前发布
- `post-fs-data.sh` 已将自然调校 JSON 与美颜纹理暂存到 `$MODDIR/system/odm`；`service.sh` 只需完成兼容校验与 NoMount/fallback 挂载即可确认其生效，不再依赖 `/data/user/0/com.oplus.camera` 和相册目录解锁。
- `service.sh` 在 `compat verified; overlays active` 之后立即计算 `BEAUTY_OK` / `NATURAL_OK`，发布 `beauty_ok`、`natural_ok` 与 `persist.camera.hybridraw.SunsetEnhance`（`natural_ok=1` 时 1，否则 0）。
- 冷启动解锁较晚时，自然模式属性不再延迟最多 60+30 秒才可用；原生落日线程也无需长时间等待。
- `assets_ok` 仍在相机/相册应用资源暂存完成后单独汇总发布；日志新增 `overlay state beauty_ok=... natural_ok=...`。

## 验证
- 本地：`sh -n module/service.sh` 通过；`sh scripts/verify_release.sh` 输出 `verify_release ok: v2.57`；WebUI 内联脚本 `node --check` 通过。
- 真机：USB 真机在完成 v2.56 验证后断开，本版尚未部署真机复测；上机后需核对 `version=v2.57`、`compat_ok=1` 后不等待应用目录即出现 `natural_ok=1` 与 `SunsetEnhance=1`，以及 `service.log` 中 `overlay state natural_ok=1`。
