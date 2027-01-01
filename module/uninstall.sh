#!/system/bin/sh
# Restore stock behaviour when the module is removed: natural mode used a persistent camera prop.
setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null || true
