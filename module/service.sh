#!/system/bin/sh
# NoMount hides KernelSU mounts from apps and would otherwise leave the camera
# reading the stock /odm config. Re-register the two config bind targets as
# NoMount rules after NoMount has loaded its LKM.
MODDIR=${0%/*}
MODE=$(grep '^zoom_mode=' "$MODDIR/config.prop" 2>/dev/null | cut -d= -f2)
case "$MODE" in official|native) setprop persist.sys.muse_highpixel.zoom_mode "$MODE" 2>/dev/null ;; esac
CANVAS=$(grep '^ai_canvas=' "$MODDIR/config.prop" 2>/dev/null | cut -d= -f2)
case "$CANVAS" in 768|1024) setprop persist.sys.muse_highpixel.ai_canvas "$CANVAS" 2>/dev/null ;; esac
NM=/data/adb/modules/nomount/bin/nm
[ -x "$NM" ] || exit 0

i=0
while [ "$i" -lt 30 ]; do
    "$NM" version >/dev/null 2>&1 && break
    sleep 1
    i=$((i + 1))
done

"$NM" rule add /odm/etc/camera/config/oplus_camera_config "$MODDIR/config/oplus_camera_config" >/dev/null 2>&1
"$NM" rule add /odm/etc/camera/config/camera_unit_feature_config.protobuf "$MODDIR/config/camera_unit_feature_config.protobuf" >/dev/null 2>&1
