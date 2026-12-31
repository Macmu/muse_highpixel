#!/system/bin/sh
MODDIR=${0%/*}
LOG="$MODDIR/bind.log"
STATE="$MODDIR/mounted_rules.list"
CFG_DIR="/odm/etc/camera/config"
NM="/data/adb/modules/nomount/bin/nm"

read_flag() {
    val=$(grep "^$1=" "$MODDIR/config.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
    case "$val" in 0|1) echo "$val" ;; *) echo "$2" ;; esac
}

set_prop() {
    setprop "$1" "$2" 2>/dev/null || true
}

PALETTE_EN=$(read_flag palette_enable 1)
POP_EN=$(read_flag pop_enable 1)
TILT_EN=$(read_flag tilt_enable 1)
HP_FX_EN=$(read_flag highpixel_effects_enable 1)
LOG_LEVEL=$(read_flag log_level 1)
case "$LOG_LEVEL" in 0|1|2) ;; *) LOG_LEVEL=1 ;; esac
logk() { [ "$LOG_LEVEL" = "0" ] && return 0; echo "$*" >> "$LOG"; }
logv() { [ "$LOG_LEVEL" = "2" ] || return 0; echo "$*" >> "$LOG"; }
POP_SDR=$(read_flag pop_sdr_style 0)
POP_HP=$(read_flag pop_high_pixel 0)
VID4K_EN=$(read_flag video_filter_4k60_enable 1)
XPAN_LIVE=$(read_flag xpan_live_enable 1)
XPAN_CLEAN=$(read_flag xpan_clean_enable 0)
ZOOM_MODE=$(grep "^zoom_mode=" "$MODDIR/config.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
case "$ZOOM_MODE" in official|native) ;; *) ZOOM_MODE=native ;; esac
AI_CANVAS=$(grep "^ai_canvas=" "$MODDIR/config.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
case "$AI_CANVAS" in 768|1024) ;; *) AI_CANVAS=1024 ;; esac

# Sync feature props early so camera/gallery hooks see config.prop values even before service.sh.
set_prop persist.sys.muse_highpixel.zoom_mode "$ZOOM_MODE"
set_prop persist.sys.muse_highpixel.ai_canvas "$AI_CANVAS"
set_prop persist.sys.muse_highpixel.palette_enable "$PALETTE_EN"
set_prop persist.sys.muse_highpixel.pop_enable "$POP_EN"
set_prop persist.sys.muse_highpixel.pop_sdr_style "$POP_SDR"
set_prop persist.sys.muse_highpixel.pop_high_pixel "$POP_HP"
set_prop persist.sys.muse_highpixel.tilt_enable "$TILT_EN"
set_prop persist.sys.muse_highpixel.video_filter_4k60_enable "$VID4K_EN"
set_prop persist.sys.muse_highpixel.xpan_live_enable "$XPAN_LIVE"
set_prop persist.sys.muse_highpixel.xpan_clean_enable "$XPAN_CLEAN"
set_prop persist.sys.muse_highpixel.highpixel_effects_enable "$HP_FX_EN"
set_prop persist.sys.muse_highpixel.log_level "$LOG_LEVEL"

: > "$LOG"
: > "$STATE"
logk "start palette=$PALETTE_EN pop=$POP_EN tilt=$TILT_EN hp_fx=$HP_FX_EN log_level=$LOG_LEVEL"

BUILD_ID=$(getprop ro.build.display.id 2>/dev/null)
COMPAT_OK=0
case "$BUILD_ID" in
    *PKU110_17.0.2.300*) COMPAT_OK=1 ;;
esac
set_prop persist.sys.muse_highpixel.compat_ok "$COMPAT_OK"
logk "compat build=${BUILD_ID:-unknown} ok=$COMPAT_OK"

# Purge stale NoMount rules and peel stale //deleted bind mounts across ksud soft-reboot
TARGETS="
$CFG_DIR/oplus_camera_config
$CFG_DIR/camera_unit_feature_config.protobuf
$CFG_DIR/camera_unit_config
$CFG_DIR/oplus_camera_preview_decision_config.json
/odm/etc/camera/meishe_lut
/odm/etc/camera/basictone
/odm/lib64/libmsnativefilter.so
/odm/lib64/libCaptureBokeh.so
"

if [ -x "$NM" ]; then
    for T in $TARGETS; do
        "$NM" rule del "$T" >/dev/null 2>&1 || true
    done
    "$NM" rule list 2>/dev/null | grep '/data/adb/modules/muse_highpixel/' | awk '{print $1}' | while read -r VP; do
        [ -n "$VP" ] || continue
        case "$VP" in
            /system/app/AiCompositionOnly*) ;;
            *) "$NM" rule del "$VP" >/dev/null 2>&1 || true ;;
        esac
    done
fi

for T in $TARGETS; do
    n=0
    while [ "$n" -lt 6 ]; do
        if awk -v t="$T" '$5==t && ($4 ~ /\/\/deleted/ || $4 ~ /\/muse_highpixel\//) {found=1} END {exit !found}' /proc/self/mountinfo 2>/dev/null; then
            umount -l "$T" >> "$LOG" 2>&1 && logv "peeled stale mount $T" || break
            n=$((n + 1))
        else
            break
        fi
    done
done

label_tree() {
    DIR="$1"
    CTX="${2:-u:object_r:vendor_configs_file:s0}"
    chown -R root:root "$DIR" 2>/dev/null
    find "$DIR" -type d -exec chmod 0755 {} \; 2>/dev/null
    find "$DIR" -type f -exec chmod 0644 {} \; 2>/dev/null
    chcon -R "$CTX" "$DIR" 2>/dev/null
}

# Detect stock firmware fingerprints before mounting anything
ALGO_SHA=$(sha256sum /odm/lib64/libAlgoInterface.so 2>/dev/null | cut -d' ' -f1)
BT_SHA=$(sha256sum /odm/lib64/libBasicTonePhoto.so 2>/dev/null | cut -d' ' -f1)
MS_SHA=$(sha256sum /odm/lib64/libmsnativefilter.so 2>/dev/null | cut -d' ' -f1)
STOCK_NATIVE_PALETTE=0
[ "$BT_SHA" = "baf6499d7bc2dc2bc30ba2c45ba7071a26c5b7622a40cfdea59f25fa191cc612" ] && STOCK_NATIVE_PALETTE=1
MS_ABI_OK=0
case "$MS_SHA" in
    7ce658e8b983d62c6a9da89c717f7565efd4d95bc097d009383c04da4ee51e4d|\
    efa5b5d4fbe32fcfd4b8891777dd7024cdc7063202b5a6583726b5cf667acad4|\
    1468143a7fd647170e4083abe9857e61d2a6fe9179e9fad008578c8417d592dd)
        MS_ABI_OK=1
        ;;
esac
logv "abi algo=${ALGO_SHA:-none} bt=${BT_SHA:-none} ms=${MS_SHA:-none} stock_palette=$STOCK_NATIVE_PALETTE ms_ok=$MS_ABI_OK"

if [ "$COMPAT_OK" != "1" ]; then
    rm -rf "$MODDIR/system/odm"
    logk "compat mismatch; keeping stock camera config and disabling feature overlays"
    logk "done"
    exit 0
fi

# Build clean $MODDIR/system/odm tree for NoMount native VFS injection (preserves OEM stock files)
ODM_STAGE="$MODDIR/system/odm"
rm -rf "$ODM_STAGE"
mkdir -p "$ODM_STAGE/etc/camera/config"

# Select config matrix variant for (POP_EN, TILT_EN, HP_FX_EN)
CFG_TAG=""
if [ "$POP_EN" = "1" ] && [ "$TILT_EN" = "1" ]; then
    CFG_TAG=".pop_tilt"
elif [ "$POP_EN" = "1" ]; then
    CFG_TAG=".pop"
elif [ "$TILT_EN" = "1" ]; then
    CFG_TAG=".tilt"
fi

# Feature protobuf: .pop/.tilt variants include X9 highpixel effect overrides; when hpFx is off
# use the nohp variants so POP/tilt stay active while highPixel keeps the stock X8U definition.
PB_TAG=""
if [ "$HP_FX_EN" = "1" ]; then
    if [ -n "$CFG_TAG" ]; then
        PB_TAG="$CFG_TAG"
    elif [ -f "$MODDIR/config/camera_unit_feature_config.protobuf.hp" ]; then
        PB_TAG=".hp"
    fi
elif [ -n "$CFG_TAG" ]; then
    if [ -f "$MODDIR/config/camera_unit_feature_config.protobuf$CFG_TAG.nohp" ]; then
        PB_TAG="$CFG_TAG.nohp"
    else
        logk "missing $CFG_TAG.nohp variant; falling back to base protobuf"
    fi
fi

HP_CFG_SUFFIX=""
if [ "$HP_FX_EN" = "1" ] && [ -f "$MODDIR/config/oplus_camera_config$CFG_TAG.hp" ]; then
    HP_CFG_SUFFIX=".hp"
fi
if [ -f "$MODDIR/config/oplus_camera_config$CFG_TAG$HP_CFG_SUFFIX" ]; then
    cp -f "$MODDIR/config/oplus_camera_config$CFG_TAG$HP_CFG_SUFFIX" "$ODM_STAGE/etc/camera/config/oplus_camera_config"
elif [ -n "$CFG_TAG" ] && [ -f "$MODDIR/config/oplus_camera_config$CFG_TAG" ]; then
    cp -f "$MODDIR/config/oplus_camera_config$CFG_TAG" "$ODM_STAGE/etc/camera/config/oplus_camera_config"
else
    cp -f "$MODDIR/config/oplus_camera_config" "$ODM_STAGE/etc/camera/config/oplus_camera_config"
fi

if [ -n "$PB_TAG" ] && [ -f "$MODDIR/config/camera_unit_feature_config.protobuf$PB_TAG" ]; then
    cp -f "$MODDIR/config/camera_unit_feature_config.protobuf$PB_TAG" "$ODM_STAGE/etc/camera/config/camera_unit_feature_config.protobuf"
else
    cp -f "$MODDIR/config/camera_unit_feature_config.protobuf" "$ODM_STAGE/etc/camera/config/camera_unit_feature_config.protobuf"
fi

if [ -n "$CFG_TAG" ] && [ -f "$MODDIR/config/camera_unit_config$CFG_TAG" ]; then
    cp -f "$MODDIR/config/camera_unit_config$CFG_TAG" "$ODM_STAGE/etc/camera/config/camera_unit_config"
fi
logk "config_variant cfg=${CFG_TAG:-base} pb=${PB_TAG:-base} hp_fx=$HP_FX_EN"

if [ "$POP_EN" = "1" ] && [ -d "$MODDIR/payload/meishe_lut" ]; then
    mkdir -p "$ODM_STAGE/etc/camera/meishe_lut"
    for f in "$MODDIR/payload/meishe_lut"/*; do
        [ -f "$f" ] || continue
        bn="${f##*/}"
        # Stock-wins: never stage a LUT that already exists in stock /odm/etc/camera/meishe_lut
        [ -e "/odm/etc/camera/meishe_lut/$bn" ] || cp -f "$f" "$ODM_STAGE/etc/camera/meishe_lut/$bn"
    done
fi

if [ "$POP_EN" = "1" ] && [ -d "$MODDIR/payload/setting_Retro" ]; then
    mkdir -p "$ODM_STAGE/etc/camera/basictone/setting_Retro"
    cp -af "$MODDIR/payload/setting_Retro/." "$ODM_STAGE/etc/camera/basictone/setting_Retro/"
fi

if [ "$PALETTE_EN" = "1" ] && [ "$STOCK_NATIVE_PALETTE" = "0" ] && [ -d "$MODDIR/payload/x10_basictone" ]; then
    find "$MODDIR/payload/x10_basictone" -type f | while read -r f; do
        rel="${f#$MODDIR/payload/x10_basictone/}"
        if [ ! -e "/odm/etc/camera/basictone/$rel" ]; then
            mkdir -p "$ODM_STAGE/etc/camera/basictone/${rel%/*}"
            cp -f "$f" "$ODM_STAGE/etc/camera/basictone/$rel"
        fi
    done
fi

if [ "$TILT_EN" = "1" ] && [ -f "$MODDIR/payload/tilt/oplus_camera_preview_decision_config.json" ]; then
    cp -f "$MODDIR/payload/tilt/oplus_camera_preview_decision_config.json" "$ODM_STAGE/etc/camera/config/oplus_camera_preview_decision_config.json"
    logv "staged tilt MFNR preview_decision_config.json"
fi

label_tree "$ODM_STAGE/etc/camera" "u:object_r:vendor_configs_file:s0"

if [ "$POP_EN" = "1" ] && [ "$MS_ABI_OK" = "1" ] && [ -f "$MODDIR/payload/x8u-fix/libmsnativefilter.so" ]; then
    mkdir -p "$ODM_STAGE/lib64"
    cp -f "$MODDIR/payload/x8u-fix/libmsnativefilter.so" "$ODM_STAGE/lib64/libmsnativefilter.so"
    label_tree "$ODM_STAGE/lib64" "u:object_r:same_process_hal_file:s0"
    logv "staged libmsnativefilter.so into system/odm/lib64"
elif [ "$POP_EN" = "1" ]; then
    logk "libmsnativefilter.so skipped (unverified sha=${MS_SHA:-none}; retaining stock)"
fi

if [ "$TILT_EN" = "1" ] && [ ! -e "/odm/lib64/libCaptureBokeh.so" ] && [ -f "$MODDIR/payload/tilt/libCaptureBokeh.so" ]; then
    mkdir -p "$ODM_STAGE/lib64"
    cp -f "$MODDIR/payload/tilt/libCaptureBokeh.so" "$ODM_STAGE/lib64/libCaptureBokeh.so"
    label_tree "$ODM_STAGE/lib64" "u:object_r:same_process_hal_file:s0"
    logv "staged libCaptureBokeh.so into system/odm/lib64"
fi

# If NoMount is installed, let NoMount inject system/odm cleanly across all mount namespaces.
# Only fall back to manual bind mounts when NoMount is absent.
if [ -x "$NM" ]; then
    logv "nomount detected; system/odm staged for native VFS injection"
else
    logk "nomount absent; applying fallback bind mounts"
    set_prop persist.sys.muse_highpixel.nomount_fallback 1
    bind_existing() {
        src="$1"; dst="$2"
        [ -f "$src" ] || return 0
        if [ -e "$dst" ]; then
            mount --bind "$src" "$dst" >> "$LOG" 2>&1 && logk "bound $dst" || true
        else
            logk "fallback skipped missing target $dst (requires NoMount)"
        fi
    }
    for f in oplus_camera_config camera_unit_feature_config.protobuf camera_unit_config oplus_camera_preview_decision_config.json; do
        bind_existing "$ODM_STAGE/etc/camera/config/$f" "$CFG_DIR/$f"
    done
    bind_existing "$ODM_STAGE/lib64/libmsnativefilter.so" "/odm/lib64/libmsnativefilter.so"
    bind_existing "$ODM_STAGE/lib64/libCaptureBokeh.so" "/odm/lib64/libCaptureBokeh.so"
    for sub in meishe_lut basictone/setting_Retro basictone; do
        [ -d "$ODM_STAGE/etc/camera/$sub" ] || continue
        find "$ODM_STAGE/etc/camera/$sub" -type f | while read -r f; do
            rel="${f#$ODM_STAGE/etc/camera/$sub/}"
            bind_existing "$f" "/odm/etc/camera/$sub/$rel"
        done
    done
fi

logk "done"
