#!/bin/sh
# muse_highpixel 真机冒烟检查（只读，不重启、不改配置）
# 用法: scripts/smoke_check.sh [设备序列号]
DEV="${1:-c751115e}"
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
MOD=/data/adb/modules/muse_highpixel
WANT_VER=$(grep '^version=' "$ROOT/module/module.prop" | head -1 | cut -d= -f2)
WANT_APK_VER=$(grep -oE 'versionName = "[^"]+"' "$ROOT/AiCompositionOnly/app/build.gradle.kts" | head -1 | sed -E 's/.*"([^"]+)"/\1/')
fail=0
run() { enc=$(printf '%s' "$1" | base64 | tr -d '\n'); adb -s "$DEV" shell "echo $enc | base64 -d | su -c sh" 2>/dev/null | tr -d '\r'; }
check() {
    name="$1"; got="$2"; want="$3"
    if [ "$got" = "$want" ]; then
        echo "PASS  $name: $got"
    else
        echo "FAIL  $name: got [$got] want [$want]"
        fail=1
    fi
}
check "boot completed" "$(run 'getprop sys.boot_completed')" "1"
check "compat gate" "$(run 'getprop persist.sys.muse_highpixel.compat_ok')" "1"
check "module version" "$(run "grep '^version=' $MOD/module.prop" | cut -d= -f2)" "$WANT_VER"
check "installed APK version" "$(run "dumpsys package local.jiege.aicomposition | grep -m1 'versionName=' | cut -d= -f2")" "$WANT_APK_VER"
variant="$(run "grep 'config_variant ' $MOD/bind.log | tail -1")"
case "$variant" in
    *"cfg=.pop_tilt pb=.pop_tilt hp_fx=1"*) echo "PASS  config variant: $variant" ;;
    *) echo "FAIL  config variant: $variant"; fail=1 ;;
esac
check "camera config staged" "$(run '[ -f /odm/etc/camera/config/camera_unit_feature_config.protobuf ] && echo yes')" "yes"
check "nohp variants present" "$(run "ls $MOD/config/camera_unit_feature_config.protobuf.*.nohp 2>/dev/null | wc -l")" "3"
cache="$(run 'cat /data/user/0/com.oplus.camera/cache/muse_hp_symbols_camera_v4.json 2>/dev/null')"
case "$cache" in
    *'"e7"'*) echo "PASS  symbol effectEntry=e7" ;;
    *) echo "FAIL  symbol cache missing e7"; fail=1 ;;
esac
case "$cache" in
    *getSupportFunction*) echo "PASS  symbol VideoMode.getSupportFunction" ;;
    *) echo "FAIL  symbol cache missing getSupportFunction"; fail=1 ;;
esac
check "webui soft reboot" "$(run "grep -q 'ksud soft-reboot' $MOD/webroot/index.html && echo yes")" "yes"
check "webui diagnostics" "$(run "grep -q 'updateStaticStatus' $MOD/webroot/index.html && echo yes")" "yes"
check "webui save checks master enable" "$(run "grep -q \"out.indexOf('enable=' + en)\" $MOD/webroot/index.html && echo yes")" "yes"
check "log level default" "$(run 'getprop persist.sys.muse_highpixel.log_level')" "1"
case "$(run "cat $MOD/bind.log")" in
    *"config_variant cfg=.pop_tilt pb=.pop_tilt hp_fx=1"*) echo "PASS  bind log concise variant" ;;
    *) echo "FAIL  bind log missing config_variant"; fail=1 ;;
esac
case "$(run "cat $MOD/bind.log")" in
    *"abi algo="*) echo "FAIL  concise log still has abi line"; fail=1 ;;
    *) echo "PASS  concise log hides abi line" ;;
esac
check "webui module log panel" "$(run "grep -q 'loadModLog' $MOD/webroot/index.html && echo yes")" "yes"
check "customize clears stale package cache" "$(grep -q 'package_cache' "$ROOT/module/customize.sh" && echo yes)" "yes"
check "beauty stock fingerprint ok" "$(run "cat $MOD/.beauty_stock_ok 2>/dev/null")" "1"
check "beauty staging cache stamp" "$(run "[ -f $MOD/.cache_beauty_fb_model.stamp ] && echo yes")" "yes"
check "gallery compat gate" "$(run 'getprop persist.sys.muse_highpixel.gallery_ok')" "1"
check "retired x10/ipu payloads removed" "$(run "if [ -e $MOD/payload/x10_basictone ] || [ -e $MOD/payload/ipu ]; then echo no; else echo yes; fi")" "yes"
check "legacy gallery jar cleaned" "$(run "if [ -f /data/user/0/com.coloros.gallery3d/files/jiege_ipu/com.oplus.camera.unit.sdk.jar ]; then echo no; else echo yes; fi")" "yes"
check "natural files removed" "$(run "if [ -e $MOD/lib/libmuse_natural.so ] || [ -e $MOD/payload/natural ]; then echo no; else echo yes; fi")" "yes"
check "retired natural props cleared" "$(run 'echo $(getprop persist.sys.muse_highpixel.natural_enable)/$(getprop persist.sys.muse_highpixel.natural_ok)/$(getprop persist.camera.hybridraw.SunsetEnhance)')" "0/0/0"
check "no pending reboot flag" "$(run "[ -f $MOD/.need_reboot ] && echo yes || echo no")" "no"
check "regression doc for current version" "$([ -f "$ROOT/docs/regression_${WANT_VER}.md" ] && echo yes)" "yes"
exit "$fail"
