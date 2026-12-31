#!/system/bin/sh
MODDIR="${0%/bin/*}"
CFG="$MODDIR/config.prop"

read_cur() {
  grep "^$1=" "$CFG" 2>/dev/null | head -n 1 | cut -d= -f2
}

old_pop=$(read_cur pop_enable)
old_tilt=$(read_cur tilt_enable)
old_vid4k=$(read_cur video_filter_4k60_enable)
old_hp_fx=$(read_cur highpixel_effects_enable)

iso="$1"
en="$2"
mode="$3"
canvas="$4"
palette="${5:-$(read_cur palette_enable)}"
pop="${6:-$(read_cur pop_enable)}"
pop_sdr="${7:-$(read_cur pop_sdr_style)}"
pop_hp="${8:-$(read_cur pop_high_pixel)}"
tilt="${9:-$(read_cur tilt_enable)}"
vid4k="${10:-$(read_cur video_filter_4k60_enable)}"
xpan_live="${11:-$(read_cur xpan_live_enable)}"
xpan_clean="${12:-$(read_cur xpan_clean_enable)}"
hp_fx="${13:-$(read_cur highpixel_effects_enable)}"
log_level="${14:-$(read_cur log_level)}"

case "$en" in 0|1) ;; *) en=1 ;; esac
case "$mode" in official|native) ;; *) mode=native ;; esac
case "$canvas" in 768|1024) ;; *) canvas=1024 ;; esac
case "$iso" in ''|*[!0-9]*) iso=4800 ;; esac
[ "$iso" -lt 2000 ] && iso=2000
[ "$iso" -gt 6400 ] && iso=6400
case "$palette" in 0|1) ;; *) palette=1 ;; esac
case "$pop" in 0|1) ;; *) pop=1 ;; esac
case "$pop_sdr" in 0|1) ;; *) pop_sdr=0 ;; esac
case "$pop_hp" in 0|1) ;; *) pop_hp=0 ;; esac
case "$tilt" in 0|1) ;; *) tilt=1 ;; esac
case "$vid4k" in 0|1) ;; *) vid4k=1 ;; esac
case "$xpan_live" in 0|1) ;; *) xpan_live=1 ;; esac
case "$xpan_clean" in 0|1) ;; *) xpan_clean=0 ;; esac
case "$hp_fx" in 0|1) ;; *) hp_fx=1 ;; esac
case "$log_level" in 0|1|2) ;; *) log_level=1 ;; esac

{
  echo "# enable=1 启用高像素增强，0 关闭"
  echo "# ISO 门限上限，范围 2000-6400，越大越容易触发 25MP"
  echo "# zoom_mode=native 按原生镜头分档，official 按整条官方焦段阶梯最近匹配"
  echo "# ai_canvas=1024 构图精度优先，768 省流提速优先"
  echo "# palette_enable=1 启用相册调色盘/色彩风格，0 关闭恢复原厂"
  echo "# pop_enable=1 启用 POP 复古相机模式，0 关闭恢复原厂"
  echo "# pop_sdr_style=0 默认 Ultra HDR，1 切换 POP SDR 风格"
  echo "# pop_high_pixel=0 关闭，1 后置非人像 POP 输出高像素"
  echo "# tilt_enable=1 启用官方移轴模式 (tilt_shift_mode)，0 关闭恢复原厂"
  echo "# video_filter_4k60_enable=1 解锁普通录像 4K/60fps 滤镜，0 关闭"
  echo "# xpan_live_enable=1 启用 XPan 显影实况照片，0 关闭"
  echo "# xpan_clean_enable=0 保留经典 XPan 取景框与显影动画，1 开启取景净化"
  echo "# highpixel_effects_enable=1 启用哈苏超清滤镜/调色盘/柔光，0 关闭"
  echo "# log_level=0 关闭脚本日志，1 精简（默认），2 详细"
  echo "enable=$en"
  echo "iso_gate=$iso"
  echo "zoom_mode=$mode"
  echo "ai_canvas=$canvas"
  echo "palette_enable=$palette"
  echo "pop_enable=$pop"
  echo "pop_sdr_style=$pop_sdr"
  echo "pop_high_pixel=$pop_hp"
  echo "tilt_enable=$tilt"
  echo "video_filter_4k60_enable=$vid4k"
  echo "xpan_live_enable=$xpan_live"
  echo "xpan_clean_enable=$xpan_clean"
  echo "highpixel_effects_enable=$hp_fx"
  echo "log_level=$log_level"
} > "$CFG"
chmod 644 "$CFG"

# Restart-required config switches: mark pending soft reboot only when an active value changes.
if [ -n "$old_pop" ] && { [ "$old_pop" != "$pop" ] || [ "$old_tilt" != "$tilt" ] || [ "$old_vid4k" != "$vid4k" ] || [ "$old_hp_fx" != "$hp_fx" ]; }; then
  echo 1 > "$MODDIR/.need_reboot"
fi

setprop persist.sys.muse_highpixel.zoom_mode "$mode" 2>/dev/null
setprop persist.sys.muse_highpixel.ai_canvas "$canvas" 2>/dev/null
setprop persist.sys.muse_highpixel.palette_enable "$palette" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_enable "$pop" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_sdr_style "$pop_sdr" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_high_pixel "$pop_hp" 2>/dev/null
setprop persist.sys.muse_highpixel.tilt_enable "$tilt" 2>/dev/null
setprop persist.sys.muse_highpixel.video_filter_4k60_enable "$vid4k" 2>/dev/null
setprop persist.sys.muse_highpixel.xpan_live_enable "$xpan_live" 2>/dev/null
setprop persist.sys.muse_highpixel.xpan_clean_enable "$xpan_clean" 2>/dev/null
setprop persist.sys.muse_highpixel.highpixel_effects_enable "$hp_fx" 2>/dev/null
setprop persist.sys.muse_highpixel.log_level "$log_level" 2>/dev/null

echo "enable=$en iso_gate=$iso zoom_mode=$mode ai_canvas=$canvas palette_enable=$palette pop_enable=$pop pop_sdr_style=$pop_sdr pop_high_pixel=$pop_hp tilt_enable=$tilt video_filter_4k60_enable=$vid4k xpan_live_enable=$xpan_live xpan_clean_enable=$xpan_clean highpixel_effects_enable=$hp_fx log_level=$log_level"
