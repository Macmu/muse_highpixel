#!/system/bin/sh
# Preserve WebUI settings across module upgrades. KernelSU extracts a fresh module
# directory, so without this the bundled default config.prop would replace user choices.
OLD=/data/adb/modules/muse_highpixel/config.prop
if [ -n "$MODPATH" ] && [ -f "$OLD" ]; then
  cp -f "$OLD" "$MODPATH/config.prop" 2>/dev/null
  chmod 644 "$MODPATH/config.prop" 2>/dev/null
  ui_print "- 已保留现有 WebUI 设置"
fi
