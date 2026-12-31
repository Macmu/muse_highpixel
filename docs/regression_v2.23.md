# muse_highpixel v2.23 真机回归记录

设备：OPPO Find X8 Ultra `c751115e`，PKU110_17.0.2.300(CN01)，相机 7.006.430，模块 v2.23。
所有测试照片与临时缓存已在结束后清理，相机目录恢复测试前状态。

## 1. XPan 实际拍摄与清理 — 通过（修复后）

- 首次复测发现：`Storage.updateQuick` 回调早于文件重命名与延迟 5 秒的 `markPlain` 任务，且回调中 `mPath` 为空、MediaStore `_data` 查询被 scoped storage 隐藏，导致实拍只写 `.plain` 标记、不附加显影实况。
- 修复：
  - `CameraPicture` 路径解析增加 `mTitle` + `DCIM/Camera` 兜底，允许回调时文件尚未落盘。
  - 依据 `requestOrigin` 请求时间，将实况附加任务延后到 `PLAIN_AFTER_MS + 1.5s` 之后，确保同一条单线程队列中的 `markPlain` 先执行。
  - 实况附加成功后删除对应 `files/muse/xpan_live` 底图/plain 缓存；同时清理过期 `cache/muse_xpan_live` 临时文件。
- 修复后实拍：`IMG20261231172002.jpg` 成功写入，日志 `live photo saved: IMG20261231172002.jpg (4096x1516), clip 784x2160 video/hevc, 6682931 bytes`；对应 `.plain` 标记已删除，`cache/muse_xpan_live` 为空。

## 2. 哈苏超清 50MP（明亮场景） — 未复现 50MP

- 场景：桌面明亮橙色包装盒近景，哈苏超清模式提示“5000 万像素”。
- 结果：约 1.7 秒写成 `IMG20261231170958.heic`，实际内容为 JPEG 4096×3072（约 2.98MB）；等待 8 秒后无二次覆盖或延迟 50MP 回填。
- 结合室内多次复测，当前基线在该光照条件下稳定走 12.5MP JPEG 路径，未复现历史 8192×6144 HEIF 成片；需在户外强光环境继续验证，模块侧不额外干预原厂高像素降档策略。

## 3. POP 模式 — 通过

- 入口与实时预览正常（CC / NC 正片风格切换、POP 取景框），日志 `MusePOP POP hooks active (sdr=false highPixel=false)`、`APS fallback retroCamera -> common`、`sensor-mode repair` 正常。
- 拍摄后相机缓存先出现 `Pictures/.camera_cache/*_tmp.jpg`（1152×864），随后延迟落盘为 `DCIM/Camera/IMG*.heic` 8 张，单张约 12.0MB，HEIF 5888×4416（HEVC Main）。最终成片正常，注意导出延迟较长，测试时需等待后台处理完成。

## 4. 移轴模式 — 通过

- 更多菜单进入移轴，预览与拍摄正常；日志显示 `MuseTilt mask ... a=-4.712389 -> -3.1415925`、`capture algo=[..., aps_algo_tilt_shift, ...] fmt=35`。
- 成片 `IMG20261231170807.heic` 成功写入（最终稳定约 1.2MB）。

## 5. 相册调色盘 / 色彩风格 — 通过

- 相册打开最新照片 → 编辑 → “风格”：显示“双击调整色彩风格”、标准 / 清透 / 琥珀 / 和光 / 原生质感等色彩风格列表；调色盘与色彩风格入口正常。

## 6. 其余验证

- 冒烟脚本 `scripts/smoke_check.sh c751115e` 在 v2.23 上通过。
