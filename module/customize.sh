#!/system/bin/sh
# Preserve WebUI settings across module upgrades and backfill newly added keys.
OLD=/data/adb/modules/muse_highpixel/config.prop
if [ -n "$MODPATH" ] && [ -f "$OLD" ]; then
  cp -f "$OLD" "$MODPATH/config.prop" 2>/dev/null
  sed -i -E '/^(pop_sdr_style|pop_high_pixel|xpan_clean_enable|xpan_live_enable)=/d' "$MODPATH/config.prop" 2>/dev/null
  ISO_RAW=$(grep '^iso_gate=' "$MODPATH/config.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
  case "$ISO_RAW" in
    ''|*[!0-9]*) ISO_NEW=4800 ;;
    *) ISO_NEW=$ISO_RAW; [ "$ISO_NEW" -lt 3200 ] && ISO_NEW=3200; [ "$ISO_NEW" -gt 6400 ] && ISO_NEW=6400 ;;
  esac
  if [ "$ISO_NEW" != "$ISO_RAW" ]; then
    if grep -q '^iso_gate=' "$MODPATH/config.prop" 2>/dev/null; then
      sed -i -E "s/^iso_gate=.*/iso_gate=$ISO_NEW/" "$MODPATH/config.prop" 2>/dev/null
    else
      echo "iso_gate=$ISO_NEW" >> "$MODPATH/config.prop"
    fi
  fi
  grep -q '^enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'enable=1' >> "$MODPATH/config.prop"
  grep -q '^zoom_mode=' "$MODPATH/config.prop" 2>/dev/null || echo 'zoom_mode=native' >> "$MODPATH/config.prop"
  grep -q '^ai_canvas=' "$MODPATH/config.prop" 2>/dev/null || echo 'ai_canvas=1024' >> "$MODPATH/config.prop"
  grep -q '^palette_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'palette_enable=1' >> "$MODPATH/config.prop"
  grep -q '^pop_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'pop_enable=1' >> "$MODPATH/config.prop"
  grep -q '^tilt_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'tilt_enable=1' >> "$MODPATH/config.prop"
  grep -q '^video_filter_4k60_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'video_filter_4k60_enable=1' >> "$MODPATH/config.prop"
  grep -q '^highpixel_effects_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'highpixel_effects_enable=1' >> "$MODPATH/config.prop"
  grep -q '^beauty_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'beauty_enable=1' >> "$MODPATH/config.prop"
  grep -q '^natural_enable=' "$MODPATH/config.prop" 2>/dev/null || echo 'natural_enable=1' >> "$MODPATH/config.prop"
  grep -q '^log_level=' "$MODPATH/config.prop" 2>/dev/null || echo 'log_level=1' >> "$MODPATH/config.prop"
  chmod 644 "$MODPATH/config.prop" 2>/dev/null
  ui_print "- 已保留现有 WebUI 设置并补齐新增开关默认值"
fi

# 清理系统包解析缓存：替换内置系统 APK 后，避免 PackageManager 继续显示旧版本。
rm -f /data/system/package_cache/*/AiCompositionOnly-* 2>/dev/null || true
