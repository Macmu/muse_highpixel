#!/system/bin/sh
MODDIR=${0%/*}
LOG="$MODDIR/bind.log"
CFG_DIR="/odm/etc/camera/config"

bind_one() {
    NAME="$1"
    SRC="$MODDIR/config/$NAME"
    TGT="$CFG_DIR/$NAME"
    [ -f "$SRC" ] || return 0
    [ -e "$TGT" ] || { echo "target missing $TGT" >> "$LOG"; return 0; }

    chown root:root "$SRC" 2>/dev/null
    chmod 0644 "$SRC" 2>/dev/null
    chcon u:object_r:vendor_configs_file:s0 "$SRC" 2>/dev/null

    if grep -q " $TGT " /proc/mounts 2>/dev/null; then
        echo "already mounted $TGT" >> "$LOG"
        return 0
    fi

    if mount --bind "$SRC" "$TGT" >> "$LOG" 2>&1; then
        echo "file bind ok $TGT" >> "$LOG"
    else
        echo "file bind FAIL $TGT" >> "$LOG"
    fi
}

: > "$LOG"
bind_one "camera_unit_feature_config.protobuf"
bind_one "oplus_camera_config"
