#!/system/bin/sh
# Restore stock behaviour when the module is removed: clear retired natural-mode props.
setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null || true
setprop persist.sys.muse_highpixel.natural_enable 0 2>/dev/null || true
setprop persist.sys.muse_highpixel.natural_ok 0 2>/dev/null || true
