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

PALETTE_EN=$(read_flag palette_enable 1)
POP_EN=$(read_flag pop_enable 1)
TILT_EN=$(read_flag tilt_enable 1)
HP_FX_EN=$(read_flag highpixel_effects_enable 1)

: > "$LOG"
: > "$STATE"
echo "start palette=$PALETTE_EN pop=$POP_EN tilt=$TILT_EN hp_fx=$HP_FX_EN" >> "$LOG"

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
            umount -l "$T" >> "$LOG" 2>&1 && echo "peeled stale mount $T" >> "$LOG" || break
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
echo "abi algo=${ALGO_SHA:-none} bt=${BT_SHA:-none} ms=${MS_SHA:-none} stock_palette=$STOCK_NATIVE_PALETTE ms_ok=$MS_ABI_OK" >> "$LOG"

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

PB_TAG="$CFG_TAG"
if [ -z "$PB_TAG" ] && [ "$HP_FX_EN" = "1" ] && [ -f "$MODDIR/config/camera_unit_feature_config.protobuf.hp" ]; then
    PB_TAG=".hp"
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
echo "config_variant cfg=${CFG_TAG:-base} pb=${PB_TAG:-base}" >> "$LOG"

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
    echo "staged tilt MFNR preview_decision_config.json" >> "$LOG"
fi

label_tree "$ODM_STAGE/etc/camera" "u:object_r:vendor_configs_file:s0"

if [ "$POP_EN" = "1" ] && [ "$MS_ABI_OK" = "1" ] && [ -f "$MODDIR/payload/x8u-fix/libmsnativefilter.so" ]; then
    mkdir -p "$ODM_STAGE/lib64"
    cp -f "$MODDIR/payload/x8u-fix/libmsnativefilter.so" "$ODM_STAGE/lib64/libmsnativefilter.so"
    label_tree "$ODM_STAGE/lib64" "u:object_r:same_process_hal_file:s0"
    echo "staged libmsnativefilter.so into system/odm/lib64" >> "$LOG"
elif [ "$POP_EN" = "1" ]; then
    echo "libmsnativefilter.so skipped (unverified sha=${MS_SHA:-none}; retaining stock)" >> "$LOG"
fi

if [ "$TILT_EN" = "1" ] && [ ! -e "/odm/lib64/libCaptureBokeh.so" ] && [ -f "$MODDIR/payload/tilt/libCaptureBokeh.so" ]; then
    mkdir -p "$ODM_STAGE/lib64"
    cp -f "$MODDIR/payload/tilt/libCaptureBokeh.so" "$ODM_STAGE/lib64/libCaptureBokeh.so"
    label_tree "$ODM_STAGE/lib64" "u:object_r:same_process_hal_file:s0"
    echo "staged libCaptureBokeh.so into system/odm/lib64" >> "$LOG"
fi

# If NoMount is installed, let NoMount inject system/odm cleanly across all mount namespaces.
# Only fall back to manual bind mounts when NoMount is absent.
if [ -x "$NM" ]; then
    echo "nomount detected; system/odm staged for native VFS injection" >> "$LOG"
else
    echo "nomount absent; applying fallback bind mounts" >> "$LOG"
    for f in oplus_camera_config camera_unit_feature_config.protobuf camera_unit_config oplus_camera_preview_decision_config.json; do
        [ -f "$ODM_STAGE/etc/camera/config/$f" ] && [ -e "$CFG_DIR/$f" ] && \
            mount --bind "$ODM_STAGE/etc/camera/config/$f" "$CFG_DIR/$f" >> "$LOG" 2>&1 || true
    done
    [ -f "$ODM_STAGE/lib64/libmsnativefilter.so" ] && \
        mount --bind "$ODM_STAGE/lib64/libmsnativefilter.so" "/odm/lib64/libmsnativefilter.so" >> "$LOG" 2>&1 || true
fi

echo "done" >> "$LOG"
