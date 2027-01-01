#!/system/bin/sh
# Sync module properties, load system/odm rules via NoMount, stage app-private resources,
# and ensure mode_data.db stays in sync with tilt_enable.
MODDIR=${0%/*}
LOG="$MODDIR/service.log"

if grep -qE '^highpixel_effects_enable=[01][[:space:]]+log_level=' "$MODDIR/config.prop" 2>/dev/null; then
    sed -i -E 's/^(highpixel_effects_enable=[01])[[:space:]].*$/\1/' "$MODDIR/config.prop" 2>/dev/null
fi
# Remove retired non-official manual options from older config.prop.
sed -i -E '/^#? *(pop_sdr_style|pop_high_pixel|xpan_clean_enable|xpan_live_enable)=/d' "$MODDIR/config.prop" 2>/dev/null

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
TILT_EN=$(read_cfg tilt_enable 1)
case "$TILT_EN" in 0|1) ;; *) TILT_EN=1 ;; esac
VID4K_EN=$(read_cfg video_filter_4k60_enable 1)
case "$VID4K_EN" in 0|1) ;; *) VID4K_EN=1 ;; esac
HP_FX=$(read_cfg highpixel_effects_enable 1)
case "$HP_FX" in 0|1) ;; *) HP_FX=1 ;; esac
BEAUTY_EN=$(read_cfg beauty_enable 1)
case "$BEAUTY_EN" in 0|1) ;; *) BEAUTY_EN=1 ;; esac
NATURAL_EN=$(read_cfg natural_enable 1)
case "$NATURAL_EN" in 0|1) ;; *) NATURAL_EN=1 ;; esac
LOG_LEVEL=$(read_cfg log_level 1)
case "$LOG_LEVEL" in 0|1|2) ;; *) LOG_LEVEL=1 ;; esac
logk() { [ "$LOG_LEVEL" = "0" ] && return 0; echo "$*" >> "$LOG"; }
logv() { [ "$LOG_LEVEL" = "2" ] || return 0; echo "$*" >> "$LOG"; }

setprop persist.sys.muse_highpixel.palette_enable "$PALETTE_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.pop_enable "$POP_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.tilt_enable "$TILT_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.video_filter_4k60_enable "$VID4K_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.highpixel_effects_enable "$HP_FX" 2>/dev/null
setprop persist.sys.muse_highpixel.beauty_enable "$BEAUTY_EN" 2>/dev/null
setprop persist.sys.muse_highpixel.natural_enable "$NATURAL_EN" 2>/dev/null
# Fail closed until compat and natural tuning staging both pass near the end of this script.
setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null
setprop persist.sys.muse_highpixel.log_level "$LOG_LEVEL" 2>/dev/null
echo "$POP_EN $TILT_EN $VID4K_EN $HP_FX $BEAUTY_EN $NATURAL_EN" > "$MODDIR/.boot_flags" 2>/dev/null

: > "$LOG"
rm -f "$MODDIR/.need_reboot" 2>/dev/null
logk "service start palette=$PALETTE_EN pop=$POP_EN tilt=$TILT_EN vid4k=$VID4K_EN hp_fx=$HP_FX beauty=$BEAUTY_EN natural=$NATURAL_EN log_level=$LOG_LEVEL"

BUILD_ID=$(getprop ro.build.display.id 2>/dev/null)
BUILD_OK=0
case "$BUILD_ID" in
    *PKU110_17.0.2.300*) BUILD_OK=1 ;;
esac
CAM_VER=""
i=0
while [ -z "$CAM_VER" ] && [ "$i" -lt 15 ]; do
    CAM_VER=$(dumpsys package com.oplus.camera 2>/dev/null | grep -m1 'versionName=' | cut -d= -f2 | tr -d ' \r')
    [ -n "$CAM_VER" ] && break
    sleep 2
    i=$((i + 1))
done
COMPAT_OK=0
if [ "$BUILD_OK" = "1" ]; then
    if [ -z "$CAM_VER" ]; then
        COMPAT_OK=0
        logk "compat camera version unavailable; keeping stock overlays disabled"
    elif [ "$CAM_VER" = "7.006.430" ]; then
        COMPAT_OK=1
    fi
fi
# Fail closed: keep compat_ok=0 until camera version AND overlay mount both succeed.
setprop persist.sys.muse_highpixel.compat_ok 0 2>/dev/null
logk "compat build=${BUILD_ID:-unknown} camera=${CAM_VER:-unknown} ok=$COMPAT_OK"
BOUND_TARGETS_FILE="$MODDIR/.bound_targets"
rollback_bound_targets() {
    [ -f "$BOUND_TARGETS_FILE" ] || return 0
    while IFS= read -r dst; do
        [ -n "$dst" ] || continue
        umount -l "$dst" >> "$LOG" 2>&1 || true
        logk "rolled back bind $dst"
    done < "$BOUND_TARGETS_FILE"
    rm -f "$BOUND_TARGETS_FILE" 2>/dev/null
}
abort_incompat() {
    logk "$1; rolling back overlays and skipping feature staging"
    rollback_bound_targets
    rm -rf "$MODDIR/system/odm" 2>/dev/null
    rm -f "$MODDIR/.mount_fail" 2>/dev/null
    setprop persist.sys.muse_highpixel.compat_ok 0 2>/dev/null
    setprop persist.sys.muse_highpixel.assets_ok 0 2>/dev/null
    setprop persist.sys.muse_highpixel.beauty_ok 0 2>/dev/null
    setprop persist.sys.muse_highpixel.natural_ok 0 2>/dev/null
    setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null
    setprop persist.sys.muse_highpixel.config_variant "" 2>/dev/null
    logk "service done"
    exit 0
}
rm -f "$BOUND_TARGETS_FILE" 2>/dev/null
if [ "$COMPAT_OK" != "1" ]; then
    abort_incompat "compat mismatch"
fi

GALLERY_VER=$(dumpsys package com.coloros.gallery3d 2>/dev/null | grep -m1 'versionName=' | cut -d= -f2 | tr -d ' \r')
GALLERY_OK=0
[ "$GALLERY_VER" = "17.31.17" ] && GALLERY_OK=1
setprop persist.sys.muse_highpixel.gallery_version "${GALLERY_VER:-unknown}" 2>/dev/null
setprop persist.sys.muse_highpixel.gallery_ok "$GALLERY_OK" 2>/dev/null
logk "gallery=${GALLERY_VER:-unknown} ok=$GALLERY_OK"

# 1. Apply staged system/odm only after camera version compatibility is verified.
NM=/data/adb/modules/nomount/bin/nm
if [ -x "$NM" ]; then
    i=0
    while [ "$i" -lt 15 ]; do
        "$NM" version >/dev/null 2>&1 && break
        sleep 2
        i=$((i + 1))
    done
    if "$NM" module load "$MODDIR" >> "$LOG" 2>&1; then
        logk "nm module load ok"
    else
        "$NM" module unload "$MODDIR" >/dev/null 2>&1 || true
        abort_incompat "nm module load failed"
    fi
else
    ODM_STAGE="$MODDIR/system/odm"
    CFG_DIR="/odm/etc/camera/config"
    MOUNT_FAIL_FILE="$MODDIR/.mount_fail"
    rm -f "$MOUNT_FAIL_FILE"
    : > "$BOUND_TARGETS_FILE"
    bind_existing() {
        src="$1"; dst="$2"
        [ -f "$src" ] || return 0
        if [ -e "$dst" ]; then
            if mount --bind "$src" "$dst" >> "$LOG" 2>&1; then
                echo "$dst" >> "$BOUND_TARGETS_FILE"
                logk "bound $dst"
            else
                logk "bind failed $dst"
                echo 1 > "$MOUNT_FAIL_FILE"
            fi
        else
            logk "fallback skipped missing target $dst (requires NoMount)"
            echo 1 > "$MOUNT_FAIL_FILE"
        fi
    }
    logk "nomount absent; applying fallback bind mounts after compat check"
    for f in oplus_camera_config camera_unit_feature_config.protobuf camera_unit_config oplus_camera_preview_decision_config.json; do
        bind_existing "$ODM_STAGE/etc/camera/config/$f" "$CFG_DIR/$f"
    done
    if [ "$NATURAL_EN" = "1" ] && [ "$(cat "$MODDIR/.natural_stock_ok" 2>/dev/null)" = "1" ]; then
        bind_existing "$ODM_STAGE/etc/camera/conf_tuning_params.json" "/odm/etc/camera/conf_tuning_params.json"
    fi
    bind_existing "$ODM_STAGE/lib64/libmsnativefilter.so" "/odm/lib64/libmsnativefilter.so"
    bind_existing "$ODM_STAGE/lib64/libCaptureBokeh.so" "/odm/lib64/libCaptureBokeh.so"
    for sub in meishe_lut basictone/setting_Retro basictone; do
        [ -d "$ODM_STAGE/etc/camera/$sub" ] || continue
        find "$ODM_STAGE/etc/camera/$sub" -type f | while read -r f; do
            rel="${f#$ODM_STAGE/etc/camera/$sub/}"
            bind_existing "$f" "/odm/etc/camera/$sub/$rel"
        done
    done
    if [ "$BEAUTY_EN" = "1" ] && [ -d "$MODDIR/payload/beauty289" ] && [ "$(cat "$MODDIR/.beauty_stock_ok" 2>/dev/null)" = "1" ]; then
        MERGED_BEAUTY="$MODDIR/merged/fb_model"
        rm -rf "$MERGED_BEAUTY" 2>/dev/null
        mkdir -p "$MERGED_BEAUTY" 2>>"$LOG"
        cp -a /odm/etc/camera/fb_model/. "$MERGED_BEAUTY/" 2>>"$LOG"
        cp -a "$MODDIR/payload/beauty289/." "$MERGED_BEAUTY/" 2>>"$LOG"
        touch "$MERGED_BEAUTY/.muse_highpixel_beauty"
        chown -R root:root "$MERGED_BEAUTY" 2>/dev/null
        chmod -R u=rwX,go=rX "$MERGED_BEAUTY" 2>/dev/null
        chcon -R u:object_r:vendor_configs_file:s0 "$MERGED_BEAUTY" 2>/dev/null
        if mount --bind "$MERGED_BEAUTY" "/odm/etc/camera/fb_model" >> "$LOG" 2>&1; then
            echo "/odm/etc/camera/fb_model" >> "$BOUND_TARGETS_FILE"
            logk "bound beauty289 fb_model"
        else
            logk "bind failed beauty289 fb_model"
            echo 1 > "$MOUNT_FAIL_FILE"
        fi
    fi
    if [ -f "$MOUNT_FAIL_FILE" ]; then
        abort_incompat "fallback mount failed or missing target"
    fi
    rm -f "$MOUNT_FAIL_FILE" "$BOUND_TARGETS_FILE"
fi
setprop persist.sys.muse_highpixel.compat_ok 1 2>/dev/null
logk "compat verified; overlays active"
ASSETS_OK=1

# Natural/beauty overlays are already mounted; publish their state before waiting for app-private dirs.
BEAUTY_OK=0
if [ "$BEAUTY_EN" = "1" ] && [ "$(cat "$MODDIR/.beauty_stock_ok" 2>/dev/null)" = "1" ]; then
    BEAUTY_OK=1
elif [ "$BEAUTY_EN" = "1" ]; then
    ASSETS_OK=0
    logk "beauty289 requested but stock fingerprint mismatch; keeping stock textures"
fi
NATURAL_OK=0
if [ "$NATURAL_EN" = "1" ] && [ "$(cat "$MODDIR/.natural_stock_ok" 2>/dev/null)" = "1" ]; then
    NATURAL_OK=1
elif [ "$NATURAL_EN" = "1" ]; then
    ASSETS_OK=0
    logk "natural requested but stock fingerprint mismatch; keeping stock tuning"
fi
setprop persist.sys.muse_highpixel.beauty_ok "$BEAUTY_OK" 2>/dev/null
if [ "$NATURAL_OK" = "1" ]; then
    setprop persist.camera.hybridraw.SunsetEnhance 1 2>/dev/null
else
    setprop persist.camera.hybridraw.SunsetEnhance 0 2>/dev/null
fi
setprop persist.sys.muse_highpixel.natural_ok "$NATURAL_OK" 2>/dev/null
logk "overlay state beauty_ok=$BEAUTY_OK natural_ok=$NATURAL_OK"

# 2. Wait briefly for /data/user/0 after boot decrypt
APP=/data/user/0/com.oplus.camera
GALLERY=/data/user/0/com.coloros.gallery3d
w=0
while [ ! -d "$APP" ] && [ "$w" -lt 30 ]; do
    sleep 2
    w=$((w + 1))
done

# 3. Stage POP camera assets & sync mode_data.db for tilt_enable
if [ -d "$APP" ]; then
    APP_UID=$(stat -c %u "$APP" 2>/dev/null)
    ASSET_DIR="$APP/files/pop_port"
    PLD_APP="$APP/files/odm/etc/camera/pld_watermark"
    ASSET_STAMP_FILE="$MODDIR/.asset_stamp"
    MOD_VER=$(grep '^version=' "$MODDIR/module.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
    ASSET_STAMP="${MOD_VER:-unknown}:$APP_UID:$POP_EN"
    if [ "$POP_EN" = "1" ] && [ -n "$APP_UID" ]; then
        if [ "$(cat "$ASSET_STAMP_FILE" 2>/dev/null)" = "$ASSET_STAMP" ] \
                && [ -f "$ASSET_DIR/apk_resources/json/filter_retro_basic_capsule_selected_item_anim.json" ] \
                && [ -f "$ASSET_DIR/pld_watermark/pld/pld.json" ]; then
            logv "pop assets already staged stamp=$ASSET_STAMP"
        else
            mkdir -p "$ASSET_DIR/setting_Retro" "$ASSET_DIR/meishe_lut" "$ASSET_DIR/pld_watermark" "$ASSET_DIR/apk_resources" "$PLD_APP" 2>>"$LOG"
            [ -d "$MODDIR/payload/setting_Retro" ] && cp -af "$MODDIR/payload/setting_Retro/." "$ASSET_DIR/setting_Retro/" 2>>"$LOG"
            [ -d "$MODDIR/payload/meishe_lut" ] && cp -af "$MODDIR/payload/meishe_lut/." "$ASSET_DIR/meishe_lut/" 2>>"$LOG"
            [ -d "$MODDIR/payload/pld_watermark" ] && cp -af "$MODDIR/payload/pld_watermark/." "$ASSET_DIR/pld_watermark/" 2>>"$LOG"
            [ -d "$MODDIR/payload/pld_watermark" ] && cp -af "$MODDIR/payload/pld_watermark/." "$PLD_APP/" 2>>"$LOG"
            [ -d "$MODDIR/payload/apk_resources" ] && cp -af "$MODDIR/payload/apk_resources/." "$ASSET_DIR/apk_resources/" 2>>"$LOG"
            chown -R "$APP_UID:$APP_UID" "$ASSET_DIR" "$APP/files/odm" 2>>"$LOG"
            chmod -R u=rwX,go=rX "$ASSET_DIR" "$PLD_APP" 2>/dev/null
            restorecon -R "$ASSET_DIR" "$APP/files/odm" 2>/dev/null || true
            echo "$ASSET_STAMP" > "$ASSET_STAMP_FILE"
            logv "pop assets staged uid=$APP_UID stamp=$ASSET_STAMP"
        fi
        [ -f "$MODDIR/system/odm/lib64/libmsnativefilter.so" ] && setprop debug.aura.fisheye_compat 1 2>/dev/null
    elif [ "$POP_EN" = "0" ]; then
        if [ -d "$ASSET_DIR" ] || [ -d "$PLD_APP" ]; then
            rm -rf "$ASSET_DIR" "$PLD_APP" 2>/dev/null
            logk "pop disabled; cleaned staged pop assets"
        fi
        rm -f "$ASSET_STAMP_FILE" 2>/dev/null
    fi
    if [ "$POP_EN" = "1" ]; then
        if [ ! -f "$ASSET_DIR/apk_resources/json/filter_retro_basic_capsule_selected_item_anim.json" ] || [ ! -f "$ASSET_DIR/pld_watermark/pld/pld.json" ]; then
            ASSETS_OK=0
            logk "pop assets incomplete"
        fi
    fi
    XPAN_CACHE="$APP/cache/muse_xpan_live"
    if [ -d "$XPAN_CACHE" ]; then
        find "$XPAN_CACHE" -type f -mmin +1440 -delete 2>/dev/null || true
    fi

    # One-shot mode_data.db rebuild when tilt_enable state mismatches DB content
    MODE_DB="$APP/databases/mode_data.db"
    TILT_STATE_FILE="$MODDIR/.tilt_db_state"
    LAST_TILT_STATE=$(cat "$TILT_STATE_FILE" 2>/dev/null || echo "")
    if [ -f "$MODE_DB" ]; then
        HAS_TILT=0
        grep -a -q "tiltShift" "$MODE_DB" 2>/dev/null && HAS_TILT=1
        if [ "$TILT_EN" = "1" ] && [ "$HAS_TILT" = "0" ] && [ "$LAST_TILT_STATE" != "1" ]; then
            am force-stop com.oplus.camera >/dev/null 2>&1 || true
            if cp -f "$MODE_DB" "$MODDIR/mode_data.db.bak" 2>/dev/null; then
                chmod 600 "$MODDIR/mode_data.db.bak" 2>/dev/null || true
                rm -f "$MODE_DB" "${MODE_DB}-wal" "${MODE_DB}-shm" "${MODE_DB}-journal" 2>>"$LOG"
                echo "1" > "$TILT_STATE_FILE"
                logk "mode_data.db reset once to register tiltShift"
            else
                logk "mode_data.db backup failed; keeping existing db"
            fi
        elif [ "$TILT_EN" = "0" ] && [ "$HAS_TILT" = "1" ] && [ "$LAST_TILT_STATE" != "0" ]; then
            am force-stop com.oplus.camera >/dev/null 2>&1 || true
            if cp -f "$MODE_DB" "$MODDIR/mode_data.db.bak" 2>/dev/null; then
                chmod 600 "$MODDIR/mode_data.db.bak" 2>/dev/null || true
                rm -f "$MODE_DB" "${MODE_DB}-wal" "${MODE_DB}-shm" "${MODE_DB}-journal" 2>>"$LOG"
                echo "0" > "$TILT_STATE_FILE"
                logk "mode_data.db reset once to remove tiltShift"
            else
                logk "mode_data.db backup failed; keeping existing db"
            fi
        else
            logv "mode_data.db ok (tilt_en=$TILT_EN has_tilt=$HAS_TILT)"
        fi
    fi
else
    ASSETS_OK=0
    logk "camera app dir unavailable; assets not staged"
fi

# 4. Stage Gallery camera unit SDK jar (only when palette_enable=1)
w=0
while [ ! -d "$GALLERY" ] && [ "$w" -lt 15 ]; do
    sleep 2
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
        logv "gallery sdk jar staged uid=$GALLERY_UID ctx=$DIR_CTX"
    elif [ "$PALETTE_EN" = "0" ] && [ -f "$JAR_DST" ]; then
        rm -f "$JAR_DST" 2>/dev/null
        logk "gallery sdk jar cleaned (palette disabled)"
    fi
    if [ "$PALETTE_EN" = "1" ] && [ ! -f "$JAR_DST" ]; then
        ASSETS_OK=0
        logk "gallery palette sdk jar missing"
    fi
else
    if [ "$PALETTE_EN" = "1" ]; then
        ASSETS_OK=0
        logk "gallery app dir unavailable; palette jar not staged"
    fi
fi
setprop persist.sys.muse_highpixel.assets_ok "$ASSETS_OK" 2>/dev/null
logk "assets_ok=$ASSETS_OK beauty_ok=$BEAUTY_OK natural_ok=$NATURAL_OK"
logk "service done"
