# v2.34 回归记录

版本：模块 v2.34（versionCode 45），内置 APK 1.16.6（versionCode 71）。
完整包 `muse_highpixel_v2.34_full.zip` 36550849 bytes，SHA256 `57f0528ee83248d69af1c94e6080d44d9d19aed0647834bf9326ebc25e332b29`。

## 变更
- 修正 POP 滤镜选中后选项框先收窄再恢复正常宽度的问题。`filter_retro_*_capsule_*_item_anim.json` 不再使用原先内缩的 197×69 胶囊，改为与静态 `PopCardDrawable` 完全一致的全尺寸胶囊（Lottie 坐标内按相同 inset、圆角、填充、描边计算），选中/未选中动画全程宽度不变。
- 18 个胶囊 Lottie 与 4 个底光/边框 Lottie（`filter_retro_item_selected_border_anim.json`、`filter_retro_hole_selected_border_anim.json`、`filter_retro_selected_bg_anim.json`、`filter_retro_ccd_selected_bg_anim.json`）统一输出深色胶囊或透明，避免旧边框残影、背景短时消失和文字被遮罩。
- 滤镜卡静态样式收敛：未选中 `#1F1F1F` 填充、`#303030` 约 1px 描边；选中 `#2D2926` 暖深填充、`#FF9F4A` 约 1.75px 细描边，替换上一版偏棕的 `#382E26` 填充和较粗描边。
- `PopCardDrawable` 与 Lottie 统一使用同一套颜色、描边宽度与内边距公式，静态卡片和动画切换无跳变。

## 验证
- APK 1.16.6（versionCode 71，3,684,475 bytes，MD5 `3b866e4ad370bf35b35b9f6ee49728be`）编译通过并部署，`module.prop` 为 v2.34（45）；软重启后 `persist.sys.muse_highpixel.compat_ok=1`。
- 模块与相机私有目录的 `filter_retro_basic_capsule_selected_item_anim.json` 均为 896 bytes，模块与 APK MD5 与仓库一致。
- 真机进入 POP 模式；screenrecord 录制从「基础」切到「Inst 胶片」的 2 秒过程并逐帧检查：选中框宽度全程保持一致，无收窄/回弹，背景胶囊全程存在，未出现旧选中卡片橙色边框残影或文字上下遮罩。
- POP 柔光隐藏灵感构图入口的逻辑保持有效；本次未改动 `AiCompositionModeGate`。
