# v2.65 回归记录

版本：模块 v2.65（versionCode 76），内置 APK AiCompositionOnly 1.16.26（versionCode 91）。

## 改动
- 删除 X10/旧相册调色盘回退资源与代码：`payload/x10_basictone`、`payload/ipu/com.oplus.camera.unit.sdk.jar`、3 个 palette compat native 库、`libsharebuffer.so`、`assets/native_init` 与 `PaletteHooks` Legacy Gallery 分支。
- 兼容基线常量集中到 `module/bin/compat.sh`；相册版本 `17.31.17` 纳入调色盘门禁，不匹配时 `service.sh` 将 `palette_enable` 置 0 并记录日志。
- 移除开机对 `libAlgoInterface.so`（60.5 MB）与 `libBasicTonePhoto.so` 的 SHA256 计算，仅保留 `libmsnativefilter.so` ABI 守卫哈希。
- `fb_model` 合并目录增加跨重启缓存：模块版本 + 三项原厂指纹 stamp 匹配时直接复用，避免每次开机删除并重写约 124 MB。
- 修复 `scripts/verify_release.sh` 中 `! grep/unzip` 在 `set -e` 下不中止脚本的校验漏洞，改为显式断言函数。
- 内置 APK 升级到 AiCompositionOnly 1.16.26（versionCode 91）。

## 本地构建与校验
- 全部模块 shell 脚本 `sh -n` 通过；WebUI 内联 JS `node --check` 通过。
- 清理构建 `./gradlew :app:clean :app:assembleRelease` 成功；APK 为 `1.16.26 / 91`，大小约 3.03 MB，包内已无 palette compat 库和 `assets/native_init`。
- `sh scripts/verify_release.sh v2.65` 通过；完整包 `dist/muse_highpixel_v2.65_full.zip` 大小 `19854868` bytes，SHA256 `fa33e591cc4982c9511fb02445d0f0852fa0f40f8334944b171f0f6b4d67eec7`（较 v2.64 约 44.05 MB 缩小约 55%）。

## 真机升级与运行验证
- 真机刷入 v2.65 并软重启后，模块显示 `v2.65 / 76`，PackageManager 显示 `1.16.26 / 91`，原 WebUI 配置保留。
- 首次开机日志 `staged beauty289 fb_model textures`；再次软重启日志 `reused cached beauty289 fb_model`，staged 与 `/odm/etc/camera/fb_model` 均为 153 个文件，`beauty_ok=1`、`assets_ok=1`。
- 旧相册 SDK jar 已清理，`/data/user/0/com.coloros.gallery3d/files/jiege_ipu` 不存在；`system/odm` 中无 `x10_basictone`/`ipu` 冗余；`gallery_ok=1`、`palette_enable=1`。
- 元数据/兼容清理后的相册调度日志：`using stock fused SDK and stock .300 native palette engine`；大师 HEIC 编辑仍为 `palette (master=true)`。
- `scripts/smoke_check.sh` 全部 26 项通过；相机可在照片模式正常启动。
- WebUI 设置脚本 12 参数调用校验通过：输出字段完整、无 natural 残留，未产生 `.need_reboot`。

## 后续影像补充实测
- 大师 HEIC 源文件 3072×4096（约 2.54 MB）→ 调色盘保存为 6144×8192 JPG（约 6.70 MB）。
- 普通照片 HEIC 源文件 3072×4096（约 2.28 MB）→ 调色盘保存为 4416×5888 JPG（约 4.50 MB）。
- 两类照片保存后均由相册流程替换原文件；导出分辨率均高于源文件，判断为 ColorOS 编辑器导出/画质流程行为，暂不修改模块调色盘链路，后续如需固定原尺寸导出应作为独立需求评估。
