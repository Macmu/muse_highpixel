#!/system/bin/sh
# Sync module properties, load system/odm rules via NoMount, and stage app-private resources
# for ColorOS Gallery Palette and POP Retro Camera.
MODDIR=${0%/*}
LOG="$MODDIR/service.log"

read_cfg() {
    val=$(grep "^$1=" "$MODDIR/config.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
    if [ -n "$val" ]; then echo "$val"; else echo "$2"; fi
}

MODE=$(read_cfg zoom_mode native)
case "$MODE" in official|native) setprop persist.sys.muse_highpixel.zoom_mode "$MODE" 2>/dev/null ;; esac
CANVAS=$(read_cfg ai_canvas 1024)
case "$CANVAS" in 768|1024) setprop persist.sys.muse_highpixel.ai_canvas "$CANVAS" 2>/dev/null ;; esac

PALETTE_EN=$(read_cfg palette_enable 1)
case "$PALETTE_EN" in 0|1) ;; *) PALETTE_EN=1 ;; esac
POP_EN=$(read_cfg pop_enable 1)
case "$POP_EN" in 0|1) ;; *) POP_EN=1 ;; esac
POP_SDR=$(read_cfg pop_sdr_style 0)
case "$POP_SDR" in 0|1) ;; *) POP_SDR=0 ;; esac
POP_HP=$(read_cfg pop_high_pixel 0)
case "$POP_HP" in 0|1) ;; *) POP_HP=0 ;; esac

setprop persist.sys.muse_highpixel.palette_enable "$PALETTE_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_enable "$POP_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_sdr_style "$POP_SDR" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_high_pixel "$POP_HP" 2>/dev/null

: > "$LOG"
echo "service start palette=$PALETTE_EN pop=$POP_EN sdr=$POP_SDR hp=$POP_HP" >> "$LOG"

# 1. Ensure NoMount has loaded all staged system/odm and system/app rules cleanly
NM=/data/adb/modules/nomount/bin/nm
if [ -x "$NM" ]; then
    i=0
    while [ "$i" -lt 30 ]; do
        "$NM" version >/dev/null 2>&1 && break
        sleep 1
        i=$((i + 1))
    done
    "$NM" module load "$MODDIR" >> "$LOG" 2>&1 && echo "nm module load ok" >> "$LOG"
fi

# 2. Wait briefly for /data/user/0 after boot decrypt
APP=/data/user/0/com.oplus.camera
GALLERY=/data/user/0/com.coloros.gallery3d
w=0
while [ ! -d "$APP" ] && [ "$w" -lt 60 ]; do
    sleep 1
    w=$((w + 1))
done

# 3. Stage POP camera assets (only when pop_enable=1)
if [ -d "$APP" ]; then
    APP_UID=$(stat -c %u "$APP" 2>/dev/null)
    ASSET_DIR="$APP/files/pop_port"
    PLD_APP="$APP/files/odm/etc/camera/pld_watermark"
    if [ "$POP_EN" = "1" ] && [ -n "$APP_UID" ]; then
        mkdir -p "$ASSET_DIR/setting_Retro" "$ASSET_DIR/meishe_lut" "$ASSET_DIR/pld_watermark" "$ASSET_DIR/apk_resources" "$PLD_APP" 2>>"$LOG"
        [ -d "$MODDIR/payload/setting_Retro" ] && cp -af "$MODDIR/payload/setting_Retro/." "$ASSET_DIR/setting_Retro/" 2>>"$LOG"
        [ -d "$MODDIR/payload/meishe_lut" ] && cp -af "$MODDIR/payload/meishe_lut/." "$ASSET_DIR/meishe_lut/" 2>>"$LOG"
        [ -d "$MODDIR/payload/pld_watermark" ] && cp -af "$MODDIR/payload/pld_watermark/." "$ASSET_DIR/pld_watermark/" 2>>"$LOG"
        [ -d "$MODDIR/payload/pld_watermark" ] && cp -af "$MODDIR/payload/pld_watermark/." "$PLD_APP/" 2>>"$LOG"
        [ -d "$MODDIR/payload/apk_resources" ] && cp -af "$MODDIR/payload/apk_resources/." "$ASSET_DIR/apk_resources/" 2>>"$LOG"
        chown -R "$APP_UID:$APP_UID" "$ASSET_DIR" "$APP/files/odm" 2>>"$LOG"
        find "$ASSET_DIR" "$PLD_APP" -type d -exec chmod 0755 {} \; 2>/dev/null
        find "$ASSET_DIR" "$PLD_APP" -type f -exec chmod 0644 {} \; 2>/dev/null
        restorecon -R "$ASSET_DIR" "$APP/files/odm" 2>/dev/null || true
        echo "pop assets staged uid=$APP_UID" >> "$LOG"
        [ -f "$MODDIR/system/odm/lib64/libmsnativefilter.so" ] && setprop debug.aura.fisheye_compat 1 2>/dev/null
    fi
fi

# 4. Stage Gallery camera unit SDK jar (only when palette_enable=1)
w=0
while [ ! -d "$GALLERY" ] && [ "$w" -lt 30 ]; do
    sleep 1
    w=$((w + 1))
done

if [ -d "$GALLERY" ]; then
    GALLERY_UID=$(stat -c %u "$GALLERY" 2>/dev/null)
    IPU_OUT="$GALLERY/files/jiege_ipu"
    JAR_SRC="$MODDIR/payload/ipu/com.oplus.camera.unit.sdk.jar"
    JAR_DST="$IPU_OUT/com.oplus.camera.unit.sdk.jar"
    if [ "$PALETTE_EN" = "1" ] && [ -f "$JAR_SRC" ] && [ -n "$GALLERY_UID" ]; then
        mkdir -p "$IPU_OUT" 2>>"$LOG"
        cmp -s "$JAR_SRC" "$JAR_DST" 2>/dev/null || cp -f "$JAR_SRC" "$JAR_DST" 2>>"$LOG"
        chown "$GALLERY_UID:$GALLERY_UID" "$IPU_OUT" 2>>"$LOG"
        chmod 0711 "$IPU_OUT" 2>>"$LOG"
        chown 0:0 "$JAR_DST" 2>>"$LOG"
        chmod 0444 "$JAR_DST" 2>>"$LOG"
        restorecon "$IPU_OUT" 2>>"$LOG" 2>/dev/null || true
        DIR_CTX=$(ls -dZ "$IPU_OUT" 2>/dev/null | awk '{print $1}')
        [ -n "$DIR_CTX" ] && chcon "$DIR_CTX" "$JAR_DST" 2>>"$LOG"
        echo "gallery sdk jar staged uid=$GALLERY_UID ctx=$DIR_CTX" >> "$LOG"
    elif [ "$PALETTE_EN" = "0" ] && [ -f "$JAR_DST" ]; then
        rm -f "$JAR_DST" 2>/dev/null
        echo "gallery sdk jar cleaned (palette disabled)" >> "$LOG"
    fi
fi

echo "service done" >> "$LOG"
