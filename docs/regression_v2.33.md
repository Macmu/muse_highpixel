# v2.33 回归记录

版本：模块 v2.33（versionCode 44），内置 APK 1.16.5（versionCode 70）。
完整包 `muse_highpixel_v2.33_full.zip` 36551764 bytes，SHA256 `d25d587c96985fe522349be33e80f10e6e586f7f973158f1a2b06f8d86b4a6d2`。

## 变更
- POP 滤镜卡静态背景：相机资源 `filter_retro_*_normal/selected`（2131232020–2131232038，跳过 2032 `filter_retro_item_back_icon`）在 `PopHooks.installPopFilterCardStyle` 中通过 `Resources.getDrawable` 钩子替换为自绘 `PopCardDrawable`。未选中填充 `#242424`、描边 `#3A3A3A`；选中填充 `#382E26`、描边 `#FF9F4A`，均为扁平胶囊，不再显示原厂按滤镜区分的金属渐变/光斑。
- POP 滤镜卡动画：18 个 `filter_retro_*_capsule_*_item_anim.json` 改为同色简洁胶囊 Lottie；`filter_retro_item_selected_border_anim.json`、`filter_retro_hole_selected_border_anim.json`、`filter_retro_selected_bg_anim.json`、`filter_retro_ccd_selected_bg_anim.json` 改为透明无效 Lottie，点击切换不再闪出金色/白色光效。
- POP 柔光下灵感构图入口：`AiCompositionModeGate` 在原有 `View.setVisibility` 拦截外，增加 `View.onAttachedToWindow` 与 `View.setAlpha` 后的守卫；对非允许模式中后创建/重新显示的 `ai_composition_switch_button`、`camera_menu_right_enter_button_ai_capture_guide` 与 `AICompositionEnterButton` 立即置为 GONE，允许模式（common/photo/portrait）继续放行。

## 验证
- APK 1.16.5（versionCode 70，3,684,475 bytes，MD5 `e7878faec0352dc285d0771ce625a20b`）编译通过并部署，`module.prop` 为 v2.33（44）；软重启后 `persist.sys.muse_highpixel.compat_ok=1`。
- 模块与相机私有目录的 `filter_retro_basic_capsule_selected_item_anim.json` 均为 941 bytes；相机启动日志出现 `[MusePOP] POP filter card style hook installed`。
- 真机进入 POP 模式：滤镜卡显示统一的深灰未选中胶囊与暖深+琥珀描边的选中胶囊，原金色/银蓝金属光泽消失。
- 真机 POP 模式打开柔光并选择「柔光」后出现无/弱/中/强档位，分别切到「中」「弱」，uiautomator 均未发现 `辅助构图` 或 `ai_composition_switch_button`。
- 照片/人像允许分支仍按 `ALLOWED` 放行；本次仅验证 POP 柔光场景与新按钮守卫日志。
