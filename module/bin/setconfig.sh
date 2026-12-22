#!/system/bin/sh
MODDIR="${0%/bin/*}"
iso="$1"
en="$2"
case "$en" in 0|1) ;; *) en=1 ;; esac
case "$iso" in ''|*[!0-9]*) iso=6400 ;; esac
[ "$iso" -lt 2000 ] && iso=2000
[ "$iso" -gt 6400 ] && iso=6400
{
  echo "# enable=1 启用增强，0 关闭"
  echo "# ISO 门限上限，范围 2000-6400，越大越容易触发 25MP"
  echo "enable=$en"
  echo "iso_gate=$iso"
} > "$MODDIR/config.prop"
chmod 644 "$MODDIR/config.prop"
echo "enable=$en iso_gate=$iso"
