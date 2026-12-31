#!/system/bin/sh
MODDIR="${0%/bin/*}"
CFG="$MODDIR/config.prop"

read_cur() {
  grep "^$1=" "$CFG" 2>/dev/null | head -n 1 | cut -d= -f2
}

iso="$1"
en="$2"
mode="$3"
canvas="$4"
palette="${5:-$(read_cur palette_enable)}"
pop="${6:-$(read_cur pop_enable)}"
pop_sdr="${7:-$(read_cur pop_sdr_style)}"
pop_hp="${8:-$(read_cur pop_high_pixel)}"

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

{
  echo "# enable=1 启用高像素增强，0 关闭"
  echo "# ISO 门限上限，范围 2000-6400，越大越容易触发 25MP"
  echo "# zoom_mode=native 按原生镜头分档，official 按整条官方焦段阶梯最近匹配"
  echo "# ai_canvas=1024 构图精度优先，768 省流提速优先"
  echo "# palette_enable=1 启用相册调色盘/色彩风格，0 关闭恢复原厂"
  echo "# pop_enable=1 启用 POP 复古相机模式，0 关闭恢复原厂"
  echo "# pop_sdr_style=0 默认 Ultra HDR，1 切换 POP SDR 风格"
  echo "# pop_high_pixel=0 关闭，1 后置非人像 POP 输出高像素"
  echo "enable=$en"
  echo "iso_gate=$iso"
  echo "zoom_mode=$mode"
  echo "ai_canvas=$canvas"
  echo "palette_enable=$palette"
  echo "pop_enable=$pop"
  echo "pop_sdr_style=$pop_sdr"
  echo "pop_high_pixel=$pop_hp"
} > "$CFG"
chmod 644 "$CFG"

setprop persist.sys.muse_highpixel.zoom_mode "$mode" 2>/dev/null
setprop persist.sys.muse_highpixel.ai_canvas "$canvas" 2>/dev/null
setprop persist.sys.muse_highpixel.palette_enable "$palette" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_enable "$pop" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_sdr_style "$pop_sdr" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_high_pixel "$pop_hp" 2>/dev/null

echo "enable=$en iso_gate=$iso zoom_mode=$mode ai_canvas=$canvas palette_enable=$palette pop_enable=$pop pop_sdr_style=$pop_sdr pop_high_pixel=$pop_hp"
