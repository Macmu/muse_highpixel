# v2.61 回归记录

版本：模块 v2.61（versionCode 72），内置 APK 保持 1.16.22（versionCode 87）。

## 测试发现与整改
- 定位 PackageManager 仍显示 `local.jiege.aicomposition` 1.13.9/49 的原因：`/data/system/package_cache/48957ebb48d5086c448b143f7b48b7183c550325/AiCompositionOnly-16-2099262063` 为 2026-12-25 的旧解析缓存，即使系统侧实际 APK 已为 1.16.22/87 且哈希一致，`dumpsys package` 仍复用旧版本。移除该缓存文件并软重启后，PackageManager 恢复显示 87/1.16.22。
- `customize.sh` 安装/升级时自动清理本模块的旧 `package_cache` 条目，避免后续升级再次出现版本显示滞后。
- WebUI `save()` 成功校验补充 `enable`，与其余开关一致。

## 验证
- 真机 `/data/adb/modules/muse_highpixel/config.prop` 保持全开，无 `.need_reboot`，`module.prop` 为 v2.61/72。
- 删除旧缓存并软重启后 `dumpsys package local.jiege.aicomposition` 显示 `versionCode=87`、`versionName=1.16.22`；PackageManager 重新生成该缓存条目。
- 本地 `sh -n`、WebUI 内联脚本 `node --check`、`sh scripts/verify_release.sh v2.61` 通过。

## 真机实拍与相册复测（2027-01-01 21:40-21:52）
- 超清：模式胶囊显示「超清」，右上角效果入口打开影调/饱和度/柔光面板，并可在同一面板横向切换滤镜列表（标准/原生质感等）；实拍成片 8192×6144 JPEG（25.8 MB），确认 5000 万像素链路正常。
- 大师：显示大师模式与滤镜入口，灵感构图入口隐藏；实拍 HEIC 4096×3072（2.8 MB）。
- 夜景：显示夜景模式与手持/脚架入口，灵感构图入口隐藏；实拍 HEIC 4096×3072（2.5 MB）。
- POP：显示原厂胶囊滤镜（含柔光已开启状态），无灵感构图与美颜入口；实拍 HEIC 4096×3072，确认可通过快门正常产出照片。
- 4K60 视频滤镜：普通录像显示 4K·60，开启「和光」滤镜后日志确认 `filter_type=portra400_sdr_gen_a_1.bin,portra400_sdr_gen_d_1.bin`；录制得到约 3.0 秒、3840×2160、60fps 视频（21.5 MB）。
- 相册调色盘：对照片进入编辑→风格，显示「双击调整色彩风格」入口及标准/原生质感/清透等色彩风格，确认相册调色盘编辑入口正常。
- 测试结束后已删除全部测试照片/视频，视频滤镜恢复「原图」，相机恢复照片模式。
- 普通拍照回归：辅助构图入口正常显示，快门实拍 HEIC/JPG 4096×3072（2.3 MB），无崩溃，测试照片已清理。

## 自然模式 A/B 量化与稳定性复查
- 自然模式开启/关闭同场景 4096×3072 JPEG 对比：平均亮度 46.83→45.65（0-255），平均饱和度 40.22→41.29，RGB 平均绝对差约 2.3/255，约 4.4% 像素差异大于 8；画面无可见伪影，差异符合关闭 EnhanceNet AI 细节混合后的克制调校变化。
- 复测期间 `logcat -b crash` 无相机相关崩溃记录；Dropbox 仅有 21:29/21:32 两次主动软重启产生的 SYSTEM_RESTART 记录；`compat_ok=1`、`natural_ok=1`、`SunsetEnhance=1`，无 `.need_reboot`。

## 自然模式原生补丁内存核验
- 冷启动相机进程（`com.oplus.camera`）后读取 `/proc/<pid>/mem`：`libOPAlgoCamHybridRaw.so` 已加载，`TmcSunsetDetection::CheckSunset` 内比较点 vaddr `0xab66a0` 的实际指令已从原厂 `0x1a9fd7e8`（`cset w8, gt`）改写为 `0x2a1f03e8`（`mov w8, wzr`）。
- 说明 `libmuse_natural.so` 通过内置 APK 映射成功加载并完成补丁，落日分类器已实际失效，不只是属性层状态为 1。

## X9 美颜纹理包（fb_model）挂载核验
- 相机进程命名空间内 `/odm/etc/camera/fb_model` 共 153 个文件，包含 `.muse_highpixel_beauty` 标记；模块 `payload/beauty289` 的 60 个文件逐一与相机进程可见文件做 MD5 比对，60/60 全部一致。
- 除标记文件外无 0 字节纹理文件；`beauty_ok=1`、`.beauty_stock_ok=1`，确认 X9 美颜纹理合并覆盖已实际生效且保留原厂其余纹理。

## 调校、POP 资源与 XPan 缓存挂载核验
- 相机进程内 `/odm/etc/camera/conf_tuning_params.json` SHA256 为 `368f8b2145ee452008774d21c2874220db2b8746fdf0854c5a037072a4d74567`，与模块 `payload/natural/conf_tuning_params.json` 一致，确认自然模式调校已实际替换原厂文件（原厂为 `8ed3611d...`）。
- 相机内 `meishe_lut` 共 136 个文件，模块 23 个 POP LUT 逐一 MD5 匹配 23/23；原厂 `qing_tou.bin` 与 `hu_po.bin` 保留存在。
- 相机应用 `files/pop_port` 已暂存 `apk_resources/json/filter_retro_basic_capsule_selected_item_anim.json`、`pld_watermark/pld/pld.json`、23 个 `meishe_lut` 与 2 个 `setting_Retro` 文件。
- `/data/user/0/com.oplus.camera/cache/muse_xpan_live` 为空（0 个残留文件），确认 XPan 实况缓存清理正常。

## 发布后一致性与工具复核
- `scripts/verify_release.sh v2.61` 通过；更新后的 `scripts/smoke_check.sh` 真机 21 项检查全部 PASS（含模块/APK 版本、WebUI 主开关校验、包缓存清理逻辑、指纹状态与无待重启标记）。
- 仓库内面向发布文件无残留 v2.60/versionCode 71 引用；GitHub Actions `Release v2.61`（commit `577299f`）执行成功，Release 资产与本地 v2.61 完整包大小一致。
