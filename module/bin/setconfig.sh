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
old_beauty=$(read_cur beauty_enable)
old_natural=$(read_cur natural_enable)
BOOT_FLAGS_FILE="$MODDIR/.boot_flags"
if [ -f "$BOOT_FLAGS_FILE" ]; then
  read BOOT_POP BOOT_TILT BOOT_VID4K BOOT_HP_FX BOOT_BEAUTY BOOT_NATURAL < "$BOOT_FLAGS_FILE" 2>/dev/null || true
  [ -n "$BOOT_POP" ] && old_pop="$BOOT_POP"
  [ -n "$BOOT_TILT" ] && old_tilt="$BOOT_TILT"
  [ -n "$BOOT_VID4K" ] && old_vid4k="$BOOT_VID4K"
  [ -n "$BOOT_HP_FX" ] && old_hp_fx="$BOOT_HP_FX"
  [ -n "$BOOT_BEAUTY" ] && old_beauty="$BOOT_BEAUTY"
  [ -n "$BOOT_NATURAL" ] && old_natural="$BOOT_NATURAL"
fi

iso="$1"
en="$2"
mode="$3"
canvas="$4"
palette="${5:-$(read_cur palette_enable)}"
pop="${6:-$(read_cur pop_enable)}"
tilt="${7:-$(read_cur tilt_enable)}"
vid4k="${8:-$(read_cur video_filter_4k60_enable)}"
# 第 9 位参数为旧版 XPan 开关占位，固定忽略（功能始终开启）
hp_fx="${10:-$(read_cur highpixel_effects_enable)}"
log_level="${11:-$(read_cur log_level)}"
beauty="${12:-$(read_cur beauty_enable)}"
natural="${13:-$(read_cur natural_enable)}"

case "$en" in 0|1) ;; *) en=1 ;; esac
case "$mode" in official|native) ;; *) mode=native ;; esac
case "$canvas" in 768|1024) ;; *) canvas=1024 ;; esac
case "$iso" in ''|*[!0-9]*) iso=4800 ;; esac
[ "$iso" -lt 3200 ] && iso=3200
[ "$iso" -gt 6400 ] && iso=6400
case "$palette" in 0|1) ;; *) palette=1 ;; esac
case "$pop" in 0|1) ;; *) pop=1 ;; esac
case "$tilt" in 0|1) ;; *) tilt=1 ;; esac
case "$vid4k" in 0|1) ;; *) vid4k=1 ;; esac
case "$hp_fx" in 0|1) ;; *) hp_fx=1 ;; esac
case "$log_level" in 0|1|2) ;; *) log_level=1 ;; esac
case "$beauty" in 0|1) ;; *) beauty=1 ;; esac
case "$natural" in 0|1) ;; *) natural=1 ;; esac

{
  echo "# enable=1 启用高像素增强，0 关闭"
  echo "# ISO 门限上限，范围 3200-6400，越大越容易触发 25MP"
  echo "# zoom_mode=native 按原生镜头分档，official 按整条官方焦段阶梯最近匹配"
  echo "# ai_canvas=1024 构图精度优先，768 省流提速优先"
  echo "# palette_enable=1 启用相册调色盘/色彩风格，0 关闭恢复原厂"
  echo "# pop_enable=1 启用 POP 复古相机模式，0 关闭恢复原厂"
  echo "# tilt_enable=1 启用官方移轴模式 (tilt_shift_mode)，0 关闭恢复原厂"
  echo "# video_filter_4k60_enable=1 解锁普通录像 4K/60fps 滤镜，0 关闭"
  echo "# highpixel_effects_enable=1 启用超清滤镜/调色盘/柔光，0 关闭"
  echo "# beauty_enable=1 启用 X9 美颜纹理包 (fb_model)，0 关闭恢复原厂美颜纹理"
  echo "# natural_enable=1 启用拍照自然模式（关闭 EnhanceNet AI 细节混合），0 关闭恢复原厂调校"
  echo "# log_level=0 关闭脚本日志，1 精简（默认），2 详细"
  echo "enable=$en"
  echo "iso_gate=$iso"
  echo "zoom_mode=$mode"
  echo "ai_canvas=$canvas"
  echo "palette_enable=$palette"
  echo "pop_enable=$pop"
  echo "tilt_enable=$tilt"
  echo "video_filter_4k60_enable=$vid4k"
  echo "highpixel_effects_enable=$hp_fx"
  echo "beauty_enable=$beauty"
  echo "natural_enable=$natural"
  echo "log_level=$log_level"
} > "$CFG.tmp" || { rm -f "$CFG.tmp"; echo "write failed" >&2; exit 1; }
chmod 644 "$CFG.tmp"
mv -f "$CFG.tmp" "$CFG"

# 旧版相册（<17.24.80）的调色盘回退 jar：开启调色盘时立即补齐，避免必须软重启才能生效
if [ "$palette" = "1" ]; then
  GALLERY=/data/user/0/com.coloros.gallery3d
  JAR_SRC="$MODDIR/payload/ipu/com.oplus.camera.unit.sdk.jar"
  JAR_DST="$GALLERY/files/jiege_ipu/com.oplus.camera.unit.sdk.jar"
  if [ -f "$JAR_SRC" ] && [ -d "$GALLERY" ] && [ ! -f "$JAR_DST" ]; then
    GALLERY_UID=$(stat -c %u "$GALLERY" 2>/dev/null)
    mkdir -p "$GALLERY/files/jiege_ipu" 2>/dev/null
    cp -f "$JAR_SRC" "$JAR_DST" 2>/dev/null
    if [ -n "$GALLERY_UID" ]; then
      chown "$GALLERY_UID:$GALLERY_UID" "$GALLERY/files/jiege_ipu" 2>/dev/null
    fi
    chmod 0711 "$GALLERY/files/jiege_ipu" 2>/dev/null
    chown 0:0 "$JAR_DST" 2>/dev/null
    chmod 0444 "$JAR_DST" 2>/dev/null
    restorecon "$GALLERY/files/jiege_ipu" 2>/dev/null || true
  fi
fi

if [ -n "$old_pop" ] && { [ "$old_pop" != "$pop" ] || [ "$old_tilt" != "$tilt" ] || [ "$old_vid4k" != "$vid4k" ] || [ "$old_hp_fx" != "$hp_fx" ] || [ "$old_beauty" != "$beauty" ] || [ "$old_natural" != "$natural" ]; }; then
  echo 1 > "$MODDIR/.need_reboot"
else
  rm -f "$MODDIR/.need_reboot" 2>/dev/null
fi

setprop persist.sys.muse_highpixel.zoom_mode "$mode" 2>/dev/null
setprop persist.sys.muse_highpixel.ai_canvas "$canvas" 2>/dev/null
setprop persist.sys.muse_highpixel.palette_enable "$palette" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_enable "$pop" 2>/dev/null
setprop persist.sys.muse_highpixel.tilt_enable "$tilt" 2>/dev/null
setprop persist.sys.muse_highpixel.video_filter_4k60_enable "$vid4k" 2>/dev/null
setprop persist.sys.muse_highpixel.highpixel_effects_enable "$hp_fx" 2>/dev/null
setprop persist.sys.muse_highpixel.beauty_enable "$beauty" 2>/dev/null
setprop persist.sys.muse_highpixel.natural_enable "$natural" 2>/dev/null
if [ "$old_natural" != "$natural" ]; then
  # Target differs from the boot-time overlay: keep hook and sunset prop off until reboot.
  setprop persist.sys.muse_highpixel.natural_ok 0 2>/dev/null
  setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null
elif [ "$natural" = "1" ] && [ "$(cat "$MODDIR/.natural_stock_ok" 2>/dev/null)" = "1" ] && [ "$(getprop persist.sys.muse_highpixel.compat_ok 2>/dev/null)" = "1" ]; then
  # Back to the boot-time natural state (e.g. off then on again before reboot): restore props.
  setprop persist.camera.hybridraw.SunsetEnhance 1 2>/dev/null
  setprop persist.sys.muse_highpixel.natural_ok 1 2>/dev/null
else
  setprop persist.sys.muse_highpixel.natural_ok 0 2>/dev/null
  setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null
fi
setprop persist.sys.muse_highpixel.log_level "$log_level" 2>/dev/null

echo "enable=$en iso_gate=$iso zoom_mode=$mode ai_canvas=$canvas palette_enable=$palette pop_enable=$pop tilt_enable=$tilt video_filter_4k60_enable=$vid4k highpixel_effects_enable=$hp_fx beauty_enable=$beauty natural_enable=$natural log_level=$log_level"
