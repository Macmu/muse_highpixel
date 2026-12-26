#!/system/bin/sh
MODDIR="${0%/bin/*}"
iso="$1"
en="$2"
mode="$3"
case "$en" in 0|1) ;; *) en=1 ;; esac
case "$mode" in official|native) ;; *) mode=native ;; esac
case "$iso" in ''|*[!0-9]*) iso=6400 ;; esac
[ "$iso" -lt 2000 ] && iso=2000
[ "$iso" -gt 6400 ] && iso=6400
{
  echo "# enable=1 启用增强，0 关闭"
  echo "# ISO 门限上限，范围 2000-6400，越大越容易触发 25MP"
  echo "# zoom_mode=native 按原生镜头分档，official 按整条官方焦段阶梯最近匹配"
  echo "enable=$en"
  echo "iso_gate=$iso"
  echo "zoom_mode=$mode"
} > "$MODDIR/config.prop"
chmod 644 "$MODDIR/config.prop"
setprop persist.sys.muse_highpixel.zoom_mode "$mode" 2>/dev/null
echo "enable=$en iso_gate=$iso zoom_mode=$mode"
